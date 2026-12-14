package com.Nevkythera.NevBuddyWear.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 云端会话消息的本地磁盘缓存（从 CloudBuddy 的 SessionStore 云端缓存部分移植、简化）。
 *
 * 用途：打开任务时先秒显这份缓存，再后台增量补云端新内容。避免「重进会话先空白/转圈、
 * 云端回放完才刷出来」的观感，也避免回放期间空态叠在背景上像「背景变黑」。
 *
 * 每条消息序列化 role/text/credits/requestId：credits 必须持久化，否则本地秒开的
 * 早期轮次全部丢失积分（只有最新一轮经实时流补回）；requestId 保存以便积分归属不串位。
 * 写盘走单线程队列 + 原子替换（先写 .tmp 再 rename），进程被杀最多丢最后一次改动，
 * 绝不会留下半截 JSON 把整段历史读废。
 */
internal class MessageCache(
    private val dir: File,
    private val maxMessages: Int = 400,
    private val maxText: Int = 16_000,
    private val io: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "wb-message-cache").apply { isDaemon = true }
    },
) {
    private val cache = HashMap<String, MutableList<ChatMessage>>()
    private val generations = HashMap<String, Int>()

    /** 每个会话缓存对应的服务端版本戳（updatedAt），用于判断缓存是否为最新。 */
    private val stamps = HashMap<String, Long>()

    @Synchronized
    fun messages(conversationId: String): List<ChatMessage> = loaded(conversationId).toList()

    @Synchronized
    fun stamp(conversationId: String): Long {
        // 与 messages() 同样先触发磁盘懒加载，否则新实例的 stamp() 恒为 0，
        // 缓存「是否最新」判断会失效（单测「版本戳持久化往返」覆盖了这一点）。
        loaded(conversationId)
        return stamps[conversationId] ?: 0L
    }

    /** 记录这份缓存对应的服务端版本；仅内存，缓存内容落盘时一并带上。 */
    @Synchronized
    fun setStamp(conversationId: String, value: Long) {
        stamps[conversationId] = value
        persist(conversationId)
    }

    /**
     * 整份写入一份云端快照。
     *
     * 累积「只增不减」：回放偶尔只拿到部分历史（竞态/超时边缘），快照就成了上次的
     * 子集，照写会让缓存越变越少。谁更全用谁——快照覆盖缓存就写快照，缓存覆盖
     * 快照就保留缓存，内容分叉（极少见）以云端快照为准。
     */
    @Synchronized
    fun replace(conversationId: String, incoming: List<ChatMessage>) {
        if (incoming.isEmpty()) return
        val fresh = incoming.map { it.copy(text = it.text.take(maxText)) }
        val existing = loaded(conversationId)
        val merged = when {
            existing.isEmpty() -> fresh.toMutableList()
            covers(fresh, existing) -> fresh.toMutableList()
            covers(existing, fresh) -> existing
            else -> fresh.toMutableList()
        }
        // 积分是附加元数据：正文版式取舍（fresh/existing）用 role|text 判等，不含 credits。
        // 云端快照常只有最近一轮带 credits，整版覆盖会抹掉历史轮已结算的积分——
        // 按正文指纹从缓存回填，保证「秒开后历史轮积分仍在」。
        carryCreditsOver(existing, merged)
        carryCreditsOver(fresh, merged)
        trim(merged)
        if (sameContent(existing, merged)) return
        cache[conversationId] = merged
        persist(conversationId)
    }

    @Synchronized
    fun clear(conversationId: String) {
        cache.remove(conversationId)
        stamps.remove(conversationId)
        generations[conversationId] = (generations[conversationId] ?: 0) + 1
        runCatching { fileOf(conversationId).delete() }
    }

    @Synchronized
    fun clearAll() {
        val keys = cache.keys.toList()
        cache.clear()
        stamps.clear()
        keys.forEach { generations[it] = (generations[it] ?: 0) + 1 }
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    /** 等所有排队的写盘做完（单测用）。 */
    fun flush() {
        runCatching { io.submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS) }
    }

    // ---------- 内部 ----------

    private fun loaded(conversationId: String): MutableList<ChatMessage> =
        cache.getOrPut(conversationId) { readFile(conversationId).toMutableList() }

    private fun persist(conversationId: String) {
        val snapshot = cache[conversationId]?.toList() ?: return
        val stamp = stamps[conversationId] ?: 0L
        val gen = generations.getOrDefault(conversationId, 0)
        io.execute {
            val current = synchronized(this) { generations.getOrDefault(conversationId, 0) }
            if (current == gen) writeFile(conversationId, snapshot, stamp)
        }
    }

    private fun readFile(conversationId: String): List<ChatMessage> {
        val file = fileOf(conversationId)
        if (!file.isFile) return emptyList()
        val root = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("messages") ?: return emptyList()
        val stamp = root.optLong("stamp", 0L)
        stamps[conversationId] = stamp
        val out = ArrayList<ChatMessage>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val role = runCatching { ChatRole.valueOf(item.optString("r")) }.getOrNull() ?: continue
            // credits / requestId 一并读回：缺了它们本地秒开时早期轮次积分全丢。
            val credits = if (item.has("c") && !item.isNull("c")) item.optDouble("c") else null
            val requestId = item.optString("q").takeIf { it.isNotBlank() }
            out += ChatMessage(role, item.optString("t"), credits, requestId)
        }
        return out
    }

    private fun writeFile(conversationId: String, messages: List<ChatMessage>, stamp: Long) {
        runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val array = JSONArray()
            for (m in messages) {
                val row = JSONObject().put("r", m.role.name).put("t", m.text)
                m.credits?.let { row.put("c", it) }
                m.requestId?.let { row.put("q", it) }
                array.put(row)
            }
            val json = JSONObject()
                .put("v", VERSION)
                .put("id", conversationId)
                .put("stamp", stamp)
                .put("updatedAt", System.currentTimeMillis())
                .put("messages", array)
                .toString()
            val target = fileOf(conversationId)
            val temp = File(dir, target.name + ".tmp")
            temp.writeText(json)
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) temp.delete()
            }
        }
    }

    /** full 是否完整包含 part 的全部消息（按内容判等，弱化 id 不稳定的问题）。 */
    private fun covers(full: List<ChatMessage>, part: List<ChatMessage>): Boolean {
        if (full.size < part.size) return false
        val keys = full.map(::messageFingerprint).toHashSet()
        return part.all { messageFingerprint(it) in keys }
    }

    /** 两份缓存内容是否逐条一致。 */
    private fun sameContent(a: List<ChatMessage>, b: List<ChatMessage>): Boolean =
        a.size == b.size && a.indices.all { messageFingerprint(a[it]) == messageFingerprint(b[it]) }

    /** 只留最近 [maxMessages] 条，且头部对齐到一条 USER（不留半轮）。 */
    private fun trim(list: MutableList<ChatMessage>) {
        while (list.size > maxMessages) {
            val firstUser = list.indexOfFirst { it.role == ChatRole.USER }
            val cut = (firstUser + 1 until list.size)
                .firstOrNull { list[it].role == ChatRole.USER }
                ?: break
            list.subList(0, cut).clear()
        }
        while (list.size > maxMessages) list.removeAt(0)
        while (list.size > 1 && list.first().role != ChatRole.USER) list.removeAt(0)
    }

    private fun fileOf(conversationId: String): File {
        val safe = conversationId
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(48)
            .ifBlank { "session" }
        return File(dir, "$safe-${shortHash(conversationId)}.json")
    }

    private fun shortHash(conversationId: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(conversationId.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val VERSION = 1
    }
}
