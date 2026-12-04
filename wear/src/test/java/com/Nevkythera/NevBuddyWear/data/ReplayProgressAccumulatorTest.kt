package com.Nevkythera.NevBuddyWear.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayProgressAccumulatorTest {

    @Test fun `单调增长时累加差值`() {
        val acc = ReplayProgressAccumulator()
        assertEquals(0, acc.accept(0))
        assertEquals(10, acc.accept(10))
        assertEquals(25, acc.accept(25))
        assertEquals(60, acc.accept(60))
        assertEquals(60, acc.total)
    }

    @Test fun `ACP重试归零后全局累计不回退`() {
        val acc = ReplayProgressAccumulator()
        assertEquals(20, acc.accept(20))
        assertEquals(50, acc.accept(50))
        // 重试：新 reducer 从 0 重新计数。
        assertEquals(50, acc.accept(0))
        assertEquals(55, acc.accept(5))
        assertEquals(80, acc.accept(30))
        assertEquals(80, acc.total)
    }

    @Test fun `多次重试都单调递增`() {
        val acc = ReplayProgressAccumulator()
        listOf(10, 40, 0, 15, 0, 5, 30).forEach { acc.accept(it) }
        // 段1 到 40；归零后段2 到 15 → 55；再归零段3 到 5 → 60；末次 30 → 85
        assertEquals(85, acc.total)
    }

    @Test fun `负数count被夹到零`() {
        val acc = ReplayProgressAccumulator()
        assertEquals(10, acc.accept(10))
        assertEquals(10, acc.accept(-5)) // 视作归零：上一段已计入，基数归零
        assertEquals(10, acc.total)
    }

    @Test fun `reset后从零重新累计`() {
        val acc = ReplayProgressAccumulator()
        assertEquals(100, acc.accept(100))
        acc.reset()
        assertEquals(0, acc.total)
        assertEquals(10, acc.accept(10))
        assertEquals(10, acc.total)
    }
}
