package com.Nevkythera.NevBuddyWear.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 对话流日志抓取器（诊断服务端卡死专用）。
 *
 * 背景：官方服务端存在缺陷——agent 已完成但对话流（SSE）不推终态、刷新拿到的缓存也是旧的，
 * 官方安卓/Windows 客户端同样中招。要定位服务端到底推了什么、缺了什么帧，必须有现场日志。
 *
 * 设计要点：
 * - 三档等级：[LEVEL_OFF]（默认，关闭不抓取）、[LEVEL_WARN_ERROR]（仅警告+错误）、
 *   [LEVEL_ALL]（全部输出，含每一帧 SSE 摘要）。
 * - 按天分片落盘到 `filesDir/logs/flow-yyyy-MM-dd.log`，单文件与总量都有上限，自动滚动裁剪。
 * - 导出 zip 到外部文件目录 `exports/`，含全部对话流日志 + 崩溃日志 + 同步诊断 + 清单。
 * - 只记流程、绝不抛异常——诊断不能反过来影响同步与对话本身。
 */
internal object FlowLogger {
    /** 抓取等级：与设置 UI 选项一一对应。 */
    const val LEVEL_OFF = 0
    const val LEVEL_WARN_ERROR = 1
    const val LEVEL_ALL = 2

    /** 事件等级：数值越大越严重，用于分流。 */
    const val DEBUG = 10
    const val INFO = 20
    const val WARN = 30
    const val ERROR = 40

    private const val PREFS_NAME = "nevbuddy_prefs"
    private const val KEY_LEVEL = "flow_log_level"
    private const val LOG_DIR = "logs"
    private const val EXPORT_DIR = "exports"
    private const val MAX_FILE_BYTES = 1024 * 1024          // 单文件 1MB
    private const val MAX_TOTAL_BYTES = 6 * 1024 * 1024     // 总量 6MB
    private const val MAX_FILES = 8

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private val zipFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault())

    @Volatile private var app: Context? = null
    @Volatile private var level: Int = LEVEL_OFF

    /** 在 CrashLogger.install 里最早注入，保证 data 层随时可写；并从偏好恢复等级。 */
    fun attach(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        level = runCatching {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_LEVEL, LEVEL_OFF)
        }.getOrDefault(LEVEL_OFF)
    }

    /** 设置抓取等级并持久化。 */
    fun setLevel(value: Int) {
        level = value.coerceIn(LEVEL_OFF, LEVEL_ALL)
        app?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putInt(KEY_LEVEL, level)?.apply()
    }

    fun currentLevel(): Int = level

    fun levelName(value: Int): String = when (value) {
        LEVEL_WARN_ERROR -> "仅警告和错误"
        LEVEL_ALL -> "全部输出"
        else -> "关闭"
    }

    fun d(tag: String, msg: String) = write(DEBUG, tag, msg)
    fun i(tag: String, msg: String) = write(INFO, tag, msg)
    fun w(tag: String, msg: String) = write(WARN, tag, msg)
    fun e(tag: String, msg: String) = write(ERROR, tag, msg)

    private fun accepts(eventLevel: Int): Boolean = when (level) {
        LEVEL_ALL -> true
        LEVEL_WARN_ERROR -> eventLevel >= WARN
        else -> false
    }

    private fun write(eventLevel: Int, tag: String, msg: String) {
        if (!accepts(eventLevel)) return
        val ctx = app ?: return
        val letter = when (eventLevel) {
            DEBUG -> "D"; INFO -> "I"; WARN -> "W"; ERROR -> "E"; else -> "?"
        }
        val stamp = stamp(timeFormat)
        val line = "[$stamp] [$letter/$tag] $msg\n"
        runCatching {
            synchronized(this) {
                val dir = File(ctx.filesDir, LOG_DIR).apply { if (!exists()) mkdirs() }
                val file = File(dir, "flow-${stamp(dayFormat)}.log")
                file.appendText(line)
                trim(dir)
            }
        }
    }

    /** 滚动裁剪：按修改时间保留最近 [MAX_FILES] 个，单文件超限裁到尾部一半。 */
    private fun trim(dir: File) {
        val files = dir.listFiles { f -> f.name.startsWith("flow-") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEachIndexed { idx, f ->
            total += f.length()
            if (idx >= MAX_FILES || total > MAX_TOTAL_BYTES) f.delete()
        }
        files.firstOrNull()?.let { newest ->
            if (newest.length() > MAX_FILE_BYTES) {
                runCatching { newest.writeText(newest.readText().takeLast(MAX_FILE_BYTES / 2)) }
            }
        }
    }

    /**
     * 导出 zip 到手表共享存储根目录 `/sdcard/NevBuddy/`，返回生成的文件；失败返回 null。
     * 放公共目录而非应用私有目录，方便用户用文件管理器 / adb pull 直接取走。
     */
    fun exportZip(): File? {
        val ctx = app ?: return null
        return runCatching {
            // 优先公共存储 /sdcard/NevBuddy，失败回退到应用外部文件目录。
            val sdcard = android.os.Environment.getExternalStorageDirectory()
            val exportDir = File(sdcard, "NevBuddy").let { dir ->
                if (runCatching { dir.mkdirs(); dir.canWrite() }.getOrDefault(false)) dir
                else File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, EXPORT_DIR)
                    .apply { if (!exists()) mkdirs() }
            }
            val zip = File(exportDir, "nevbuddy-logs-${stamp(zipFormat)}.zip")
            ZipOutputStream(zip.outputStream()).use { out ->
                fun add(file: File) {
                    if (!file.exists()) return
                    runCatching {
                        out.putNextEntry(ZipEntry(file.name))
                        file.inputStream().use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
                File(ctx.filesDir, LOG_DIR)
                    .listFiles { f -> f.name.endsWith(".log") }
                    ?.sortedBy { it.name }
                    ?.forEach { add(it) }
                add(File(ctx.filesDir, "crash-last.log"))
                add(File(ctx.filesDir, "sync-diagnostics.log"))
                out.putNextEntry(ZipEntry("README.txt"))
                out.write(buildString {
                    append("NevBuddy 对话流日志导出\n")
                    append("导出时间: ${stamp(timeFormat)}\n")
                    append("抓取等级: ${levelName(level)} (0=关闭, 1=仅警告和错误, 2=全部)\n")
                    append("设备: ${android.os.Build.MODEL}\n")
                    append("提示: flow-*.log 为对话流日志；发送时自动抓取，含每帧 SSE 摘要与轮询状态。\n")
                }.toByteArray(Charsets.UTF_8))
                out.closeEntry()
            }
            zip
        }.getOrNull()
    }

    /** 当前全部日志的纯文本（按文件名/时间正序），供复制到剪贴板。 */
    fun readAllText(): String? {
        val ctx = app ?: return null
        return runCatching {
            val files = File(ctx.filesDir, LOG_DIR)
                .listFiles { f -> f.name.endsWith(".log") }
                ?.sortedBy { it.name }.orEmpty()
            buildString {
                append("抓取等级: ${levelName(level)}\n")
                files.forEach { append(it.readText()) }
            }.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun clear() {
        val ctx = app ?: return
        runCatching {
            File(ctx.filesDir, LOG_DIR).listFiles { f -> f.name.endsWith(".log") }
                ?.forEach { it.delete() }
        }
    }

    private fun stamp(fmt: SimpleDateFormat): String = synchronized(fmt) { fmt.format(Date()) }
}
