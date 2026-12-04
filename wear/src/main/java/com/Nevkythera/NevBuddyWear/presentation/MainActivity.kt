package com.Nevkythera.NevBuddyWear.presentation

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.ViewModelProvider
import com.Nevkythera.NevBuddyWear.data.CloudSettings
import com.Nevkythera.NevBuddyWear.data.TaskStatus
import com.Nevkythera.NevBuddyWear.presentation.components.LocalFlatList
import com.Nevkythera.NevBuddyWear.presentation.components.LocalSquareShape
import com.Nevkythera.NevBuddyWear.presentation.components.NevaShimmerHost
import com.Nevkythera.NevBuddyWear.vm.AppViewModel

/** 入口：整屏 Compose，主题与根路由见 [NevBuddyApp]。 */
class MainActivity : ComponentActivity() {
    private val notifications by lazy { TaskNotifications(this) }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 全局崩溃堆栈落盘：无 adb 时也能从「关于」页取回 FATAL 现场。必须最早安装。
        CrashLogger.install(this)
        val viewModel = ViewModelProvider(this)[AppViewModel::class.java]
        if (savedInstanceState == null) handleNotification(intent)
        setContent {
            // 全局微光时钟驱动（对齐 Neva）：所有 nevaShimmer 共享同一帧时钟。
            NevaShimmerHost()
            val state by viewModel.ui.collectAsState()
            val task = state.activeTask
            LaunchedEffect(task?.id, task?.status) {
                if (task?.status == TaskStatus.WORKING && notifications.shouldRequestPermission()) {
                    notifications.createChannel(state.language)
                    notifications.markRequested()
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            // 屏幕形状偏好（完整复刻 Neva）：0=跟随系统，1=圆屏，2=方屏。
            // 设备真实形状由系统 isScreenRound 报告，App 无法改；这里用自定义 local 控制
            // 那几个对形状敏感的控件（顶部时间 / 滚动虫条 / 大按钮）。
            val systemRound = LocalConfiguration.current.isScreenRound
            val squareShape = when (state.screenShape) {
                CloudSettings.SCREEN_SHAPE_SQUARE -> true
                CloudSettings.SCREEN_SHAPE_ROUND -> false
                else -> !systemRound // 跟随系统
            }
            // 滚动容器平铺（对齐 Neva）：effectiveFlat = 方屏 && 平铺开关。
            // 圆屏恒 false → 卡片走官方缩放，修复「圆屏仍平铺」。
            val effectiveFlat = squareShape && state.flatList
            CompositionLocalProvider(
                LocalSquareShape provides squareShape,
                LocalFlatList provides effectiveFlat,
            ) {
                NevBuddyApp(viewModel, ViewModelProvider(this)[com.Nevkythera.NevBuddyWear.vm.UpdateViewModel::class.java])
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotification(intent)
    }

    private fun handleNotification(intent: Intent) {
        notifications.taskFrom(intent)?.let { (profileId, taskId) ->
            ViewModelProvider(this)[AppViewModel::class.java].openCompletedTask(profileId, taskId)
        }
    }

    override fun onStart() {
        super.onStart()
        ViewModelProvider(this)[com.Nevkythera.NevBuddyWear.vm.UpdateViewModel::class.java].check()
        ViewModelProvider(this)[AppViewModel::class.java].setForeground(true)
    }

    override fun onStop() {
        super.onStop()
        ViewModelProvider(this)[AppViewModel::class.java].setForeground(false)
    }
}
