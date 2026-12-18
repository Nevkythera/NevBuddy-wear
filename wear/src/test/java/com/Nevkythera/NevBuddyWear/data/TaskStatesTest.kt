package com.Nevkythera.NevBuddyWear.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TaskStatesTest {
    @Test fun `finished execution is not shown as running just because its sandbox is alive`() {
        val response = JSONObject().put("sessionStatus", "RUNNING")
            .put("status", JSONObject().put("status", "idle"))
        assertEquals("IDLE", TaskStates.remoteStatus(response))
        assertEquals(TaskStatus.DONE, TaskStates.parse(TaskStates.remoteStatus(response)))
    }

    @Test fun `cancelled execution overrides a running session and null fields are skipped`() {
        assertEquals("CANCELLED", TaskStates.remoteStatus(JSONObject().put("sessionStatus", "RUNNING")
            .put("status", "cancelled")))
        assertEquals("COMPLETED", TaskStates.remoteStatus(JSONObject().put("status", JSONObject.NULL)
            .put("session", JSONObject().put("status", "completed"))))
    }

    @Test fun `REST completion repairs a stream that missed its completion event`() {
        assertEquals(TaskStatus.DONE, TaskStates.resolve(TaskStatus.DONE, TaskStatus.WORKING))
        assertEquals(TaskStatus.STOPPED, TaskStates.resolve(TaskStatus.STOPPED, TaskStatus.WORKING))
    }

    @Test fun `finished stream is not restarted by an older running list response`() {
        assertEquals(TaskStatus.DONE, TaskStates.resolve(TaskStatus.WORKING, TaskStatus.DONE))
        assertEquals(TaskStatus.FAILED, TaskStates.resolve(TaskStatus.WORKING, TaskStatus.FAILED))
        assertEquals(TaskStatus.WORKING, TaskStates.resolve(TaskStatus.WORKING, TaskStatus.WORKING))
    }

    @Test fun `explicit stop survives running or blocked remote state`() {
        assertEquals(TaskStatus.STOPPED, TaskStates.resolve(TaskStatus.WORKING, TaskStatus.WORKING, true))
        assertEquals(TaskStatus.STOPPED, TaskStates.resolve(TaskStatus.BLOCKED, null, true))
    }

    // ---- 统一入口 reconcile：三条状态路径共用的单一合成规则 ----

    @Test fun `reconcile keeps resolve priority when no ask or stop flags`() {
        assertEquals(TaskStatus.DONE, TaskStates.reconcile(TaskStatus.DONE, TaskStatus.WORKING))
        assertEquals(TaskStatus.DONE, TaskStates.reconcile(TaskStatus.WORKING, TaskStatus.DONE))
        assertEquals(TaskStatus.WORKING, TaskStates.reconcile(TaskStatus.WORKING, null))
        assertEquals(null, TaskStates.reconcile(null, null))
    }

    @Test fun `reconcile stream ask overrides everything except explicit stop`() {
        assertEquals(TaskStatus.BLOCKED, TaskStates.reconcile(
            TaskStatus.DONE, TaskStatus.WORKING, streamAsk = true))
        assertEquals(TaskStatus.STOPPED, TaskStates.reconcile(
            TaskStatus.WORKING, TaskStatus.WORKING, streamAsk = true, stopped = true))
    }

    @Test fun `reconcile treats answered remote blocking as working`() {
        assertEquals(TaskStatus.WORKING, TaskStates.reconcile(
            TaskStatus.BLOCKED, null, blockedButHandled = true))
        // 未被本地处理过的 BLOCKED 保持阻塞
        assertEquals(TaskStatus.BLOCKED, TaskStates.reconcile(TaskStatus.BLOCKED, null))
    }

    @Test fun `reconcile explicit stop wins over handled ask`() {
        assertEquals(TaskStatus.STOPPED, TaskStates.reconcile(
            TaskStatus.BLOCKED, TaskStatus.WORKING, blockedButHandled = true, stopped = true))
    }
}
