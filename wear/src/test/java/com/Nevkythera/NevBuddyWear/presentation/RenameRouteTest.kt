package com.Nevkythera.NevBuddyWear.presentation

import com.Nevkythera.NevBuddyWear.vm.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 重命名页 Overlay ↔ 路由编码往返：确保 id 与旧名称（含中文/分隔符）不串位。 */
class RenameRouteTest {

    private fun argOf(route: String): String = route.substringAfter('/')

    @Test
    fun `rename session route round trip`() {
        val route = NevBuddyRoutes.navRoute(Overlay.RenameSession("conv-123", "旧会话标题"))
        assertTrue(route.startsWith("rename_session/"))
        val (id, name) = NevBuddyRoutes.decodeProjectArg(argOf(route))
        assertEquals("conv-123", id)
        assertEquals("旧会话标题", name)
    }

    @Test
    fun `rename project route round trip`() {
        val route = NevBuddyRoutes.navRoute(Overlay.RenameProject("proj-9", "团队项目"))
        assertTrue(route.startsWith("rename_project/"))
        val (id, name) = NevBuddyRoutes.decodeProjectArg(argOf(route))
        assertEquals("proj-9", id)
        assertEquals("团队项目", name)
    }

    @Test
    fun `rename route keeps separator inside name`() {
        val weirdName = "A|B\nC/中文"
        val route = NevBuddyRoutes.navRoute(Overlay.RenameProject("id-1", weirdName))
        val (id, name) = NevBuddyRoutes.decodeProjectArg(argOf(route))
        assertEquals("id-1", id)
        assertEquals(weirdName, name)
    }

    @Test
    fun `rename session and project routes are distinct`() {
        val s = NevBuddyRoutes.navRoute(Overlay.RenameSession("x", "same"))
        val p = NevBuddyRoutes.navRoute(Overlay.RenameProject("x", "same"))
        assertTrue(s.startsWith("rename_session/"))
        assertTrue(p.startsWith("rename_project/"))
    }
}
