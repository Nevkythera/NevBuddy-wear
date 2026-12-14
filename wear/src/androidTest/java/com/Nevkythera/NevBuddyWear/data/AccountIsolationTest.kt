package com.Nevkythera.NevBuddyWear.data

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class AccountIsolationTest {
    /**
     * 应用偏好全局统一：不同账号读写同一份存储，切换账号后保持一致；
     * 这与登录凭据/停止会话的账号隔离互不冲突。
     */
    @Test fun appPreferencesAreSharedAcrossAccounts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = AccountStore(context)
        val first = store.create()
        val second = store.create()
        try {
            first.themeColor = CloudSettings.THEME_PURPLE
            first.displayScale = 1.3f
            first.foldMode = "body"
            assertEquals(CloudSettings.THEME_PURPLE, second.themeColor)
            assertEquals(1.3f, second.displayScale, 0f)
            assertEquals("body", second.foldMode)
            // 用另一个实例按 profileId 重建，读到的仍是同一份全局偏好。
            assertEquals(CloudSettings.THEME_PURPLE, CloudSettings(context, second.profileId).themeColor)
        } finally {
            context.deleteSharedPreferences("nevbuddy_prefs")
            context.deleteSharedPreferences("nevbuddy_account_${first.profileId}")
            context.deleteSharedPreferences("nevbuddy_account_${second.profileId}")
        }
    }

    @Test fun pendingAccountDoesNotReplaceActiveAndSwitchingKeepsCookiesIsolated() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val registry = context.getSharedPreferences("nevbuddy_accounts", 0)
        val previousActive = registry.getString("active", null)
        val previousIds = registry.getStringSet("ids", emptySet())!!.toSet()
        val store = AccountStore(context)
        val first = store.create()
        val second = store.create()
        try {
            first.cookies.absorb(mapOf("Set-Cookie" to listOf("session=account-A; Path=/")), "https://www.workbuddy.cn/")
            first.saveSession("13800000001", "First")
            first.stoppedSessions = setOf("stopped-task")
            assertEquals(setOf("stopped-task"), CloudSettings(context, first.profileId).stoppedSessions)
            assertTrue(second.stoppedSessions.isEmpty())
            store.activate(first)
            assertEquals(first.profileId, CloudSettings(context).profileId)
            // A second account has its own empty login jar before it is activated.
            assertFalse(second.cookies.hasAny())
            assertEquals(first.profileId, CloudSettings(context).profileId)
            second.cookies.absorb(mapOf("Set-Cookie" to listOf("session=account-B; Path=/")), "https://www.workbuddy.cn/")
            second.saveSession("13800000002", "Second")
            store.activate(second)
            assertEquals("session=account-B", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            // A late response for A must never mutate B's jar.
            first.cookies.absorb(mapOf("Set-Cookie" to listOf("session=renewed-A; Path=/")), "https://www.workbuddy.cn/")
            assertEquals("session=account-B", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            store.activate(first)
            assertEquals("session=renewed-A", CloudSettings(context).cookies.header("https://www.workbuddy.cn/console/accounts"))
            first.signOut()
            store.activate(second)
            assertTrue(CloudSettings(context).isLoggedIn)
        } finally {
            registry.edit().putString("active", previousActive).putStringSet("ids", previousIds).commit()
            context.deleteSharedPreferences("nevbuddy_account_${first.profileId}")
            context.deleteSharedPreferences("nevbuddy_account_${second.profileId}")
        }
    }
}
