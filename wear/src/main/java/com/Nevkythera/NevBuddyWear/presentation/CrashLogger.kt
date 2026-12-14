package com.Nevkythera.NevBuddyWear.presentation

import android.content.Context
import com.Nevkythera.NevBuddyWear.data.FlowLogger
import com.Nevkythera.NevBuddyWear.data.SyncDiagnostics
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断体系总入口：
 * - 全局未捕获异常捕获：把 FATAL 堆栈落盘到 [logFile]，便于在无 adb 环境取回崩溃现场。
 *
 * 只捕获「主线程/子线程未捕获」的崩溃——这类异常正是导致应用闪退的元凶。
 * 写盘失败静默（崩溃处理里绝不再抛异常）。写完后仍委托给系统默认 handler，
 * 保证 logcat 正常打印、系统崩溃对话框照常弹出。
 */
internal object CrashLogger {
    @Volatile private var installed = false

    /** 崩溃堆栈落盘位置：应用私有目录，无需任何权限，用户可通过 bugreport/文件管理取出。 */
    fun logFile(context: Context): File = File(context.applicationContext.filesDir, "crash-last.log")

    /** 读取最近一次崩溃堆栈；没有则返回 null。供诊断入口或ADB取回。 */
    fun read(context: Context): String? = runCatching {
        logFile(context).takeIf { it.exists() }?.readText()
    }.getOrNull()

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        // 同步链路诊断日志与崩溃日志同一体系、同一时机注入 Context。
        SyncDiagnostics.attach(app)
        // 对话流日志抓取器：与诊断体系同一时机注入，并从偏好恢复抓取等级。
        FlowLogger.attach(app)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(app, thread, throwable) }
            // 保留系统默认行为（logcat 打印 + 崩溃上报）。
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val sw = StringWriter()
        PrintWriter(sw).use { throwable.printStackTrace(it) }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val text = buildString {
            append("=== NevBuddy crash @ ").append(stamp).append(" ===\n")
            append("Thread: ").append(thread.name).append("\n")
            append("VM: ").append(System.getProperty("java.vm.version")).append("\n")
            append(sw.toString())
        }
        logFile(context).writeText(text)
    }
}
