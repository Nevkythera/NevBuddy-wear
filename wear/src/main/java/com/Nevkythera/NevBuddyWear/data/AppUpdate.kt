package com.Nevkythera.NevBuddyWear.data

import com.Nevkythera.NevBuddyWear.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.security.MessageDigest

enum class UpdateChannel { STABLE, PRERELEASE }

internal data class AppRelease(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

internal object AppUpdates {
    // 提取 v?X.Y.Z 主版本号，忽略 -beta1 / -preview 等预发布后缀，便于比较带后缀的 tag。
    private val versionPattern = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)")
    fun isNewer(remote: String, current: String): Boolean {
        fun parse(v: String) = versionPattern.find(v)?.groupValues?.drop(1)?.map { it.toLongOrNull() ?: return null }
        val a = parse(remote) ?: return false
        val b = parse(current) ?: return false
        return a.zip(b).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: false
    }

    /**
     * 解析一个 release。
     * @param allowPrerelease 预览版通道为 true：接受 prerelease（仍拒绝 draft）；正式版通道为 false：拒绝 prerelease。
     */
    fun parseRelease(raw: String, current: String, allowPrerelease: Boolean = false): AppRelease? {
        val root = JSONObject(raw)
        if (root.optBoolean("draft")) return null
        if (!allowPrerelease && root.optBoolean("prerelease")) return null
        val tag = root.getString("tag_name")
        if (!isNewer(tag, current)) return null
        val name = "NevBuddy-${if (tag.startsWith("v")) tag else "v$tag"}-release.apk"
        val assets = root.getJSONArray("assets")
        val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name") == name }
            ?: error("新版本尚未上传正式版安装包")
        val url = asset.getString("browser_download_url")
        check(url.startsWith("https://github.com/${BuildConfig.UPDATE_REPOSITORY}/releases/download/")) { "更新地址不属于项目仓库" }
        val digest = asset.optString("digest").removePrefix("sha256:").lowercase()
        check(Regex("[0-9a-f]{64}").matches(digest)) { "更新包缺少 SHA-256 校验信息" }
        val size = asset.getLong("size")
        check(size in 1..100L*1024*1024) { "更新包大小异常" }
        return AppRelease(tag.removePrefix("v"), root.optString("body").ifBlank { "此版本未提供更新说明" }, url, size, digest)
    }

    /**
     * 检测更新。正式版通道用 /releases/latest（GitHub 语义只返回最新正式版）；
     * 预览版通道用 /releases 列表，取第一个 prerelease 且非 draft 的 release。
     */
    fun latest(current: String, channel: UpdateChannel = UpdateChannel.STABLE): AppRelease? {
        val urlPath = if (channel == UpdateChannel.PRERELEASE) "releases" else "releases/latest"
        val conn = connection("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/$urlPath")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        return try {
            val code = conn.responseCode
            check(code == 200) { if (code == 404) "更新源尚未发布版本" else "检测更新失败：HTTP $code" }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (channel == UpdateChannel.PRERELEASE) {
                val arr = JSONArray(body)
                val candidates = (0 until arr.length()).map { arr.getJSONObject(it) }
                    .filter { it.optBoolean("prerelease") && !it.optBoolean("draft") }
                val json = candidates.firstOrNull() ?: return null
                parseRelease(json.toString(), current, allowPrerelease = true)
            } else {
                parseRelease(body, current, allowPrerelease = false)
            }
        } finally { conn.disconnect() }
    }

    fun download(release: AppRelease, target: File, progress: (Long) -> Unit, checkActive: () -> Unit): File {
        val part = File(target.parentFile, target.name + ".part")
        target.parentFile!!.mkdirs()
        val conn = connection(release.url)
        try {
            check(conn.responseCode == 200) { "下载失败：HTTP ${conn.responseCode}" }
            val hash = MessageDigest.getInstance("SHA-256")
            var count = 0L
            conn.inputStream.use { input -> part.outputStream().use { output ->
                val buffer = ByteArray(32*1024)
                var next = 0L
                while (true) {
                    checkActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    count += read
                    check(count <= release.size) { "安装包大小与发布信息不符" }
                    hash.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    if (count >= next) { progress(count); next = count + 64*1024 }
                }
            } }
            check(count == release.size) { "安装包下载不完整，请重试" }
            check(hash.digest().joinToString("") { "%02x".format(it) } == release.sha256) { "安装包校验失败，请重试" }
            java.nio.file.Files.move(part.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            progress(count)
            return target
        } finally { conn.disconnect(); part.delete() }
    }

    private fun connection(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 30000
        useCaches = false
        setRequestProperty("User-Agent", "NevBuddy/${BuildConfig.VERSION_NAME}")
    }
}
