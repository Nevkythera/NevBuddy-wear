package com.Nevkythera.NevBuddyWear.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 同步链路诊断日志（与 [com.Nevkythera.NevBuddyWear.presentation.CrashLogger] 同属诊断体系）。
 *
 * 冷启动快路径（云盘 JSONL 直下 + session/resume）过去一旦失败就被静默吞掉、回退到
 * session/load 全量回放，无从判断是哪一步、为什么降级。这里把链路每一步追加落盘到
 * `sync-diagnostics.log`，无 adb 时从「关于」页复制取回，用来快速锁定降级原因。
 *
 * 只记录流程、绝不抛异常——诊断不能反过来影响同步本身。
 */
internal object SyncDiagnostics {
    private const val FILE_NAME = "sync-diagnostics.log"
    private const val MAX_BYTES = 512 * 1024

    private val stampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
    @Volatile private var app: Context? = null

    /** 在 CrashLogger.install 里最早注入，保证 data 层随时可写。 */
    fun attach(context: Context) {
        app = context.applicationContext
    }

    fun log(tag: String, message: String) {
        // 同步镜像到分级日志抓取器：所有现有 ACP / resume / snapshot 诊断点，
        // 打开「全部输出」后一并进入对话流日志，用于还原服务端卡死现场。
        FlowLogger.i(tag, message)
        val ctx = app ?: return
        val stamp = synchronized(stampFormat) { stampFormat.format(Date()) }
        val line = "[$stamp] [$tag] $message\n"
        runCatching {
            synchronized(this) {
                val file = File(ctx.filesDir, FILE_NAME)
                file.appendText(line)
                if (file.length() > MAX_BYTES) {
                    file.writeText(file.readText().takeLast(MAX_BYTES / 2))
                }
            }
        }
    }

    fun read(): String? = runCatching {
        app?.let { ctx ->
            File(ctx.filesDir, FILE_NAME).takeIf { it.exists() }?.readText()
        }
    }.getOrNull()

    fun clear() {
        runCatching { app?.let { File(it.filesDir, FILE_NAME).writeText("") } }
    }
}
