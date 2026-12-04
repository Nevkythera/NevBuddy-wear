package com.Nevkythera.NevBuddyWear.data

/**
 * 回放进度全局累计器。
 *
 * ACP 的 `openLoadedAcpLink` 在弱网下最多重试 3 次，每次重试都新建 AcpLink/reducer，
 * 其 messageCount 从 0 重新开始。若加载动画直接显示该 count，用户会看到
 * 「已收到 N 条」一段一段归零、像是同步被中断。本累加器把每次上报的 count 折算成
 * 单调递增的全局累计条数，跨重试不回退。
 *
 * 算法：
 * - 新 count >= 上次 count：本段仍在增长，累加差值 (count - lastCount)；
 * - 新 count < 上次 count：发生了重试归零。上一整段已在累计里（累计值曾涨到 lastCount），
 *   无需再加；只需把基数 lastCount 更新为当前 count，后续增长照常累加。
 *
 * 换会话/新一轮同步时调用 [reset]。线程不安全，仅在主线程（ViewModel）使用。
 */
class ReplayProgressAccumulator {
    private var accumulated = 0
    private var lastCount = 0

    /** 上报当前 reducer 的 count，返回全局累计条数（单调不减）。 */
    fun accept(count: Int): Int {
        val safe = count.coerceAtLeast(0)
        val delta = safe - lastCount
        if (delta > 0) accumulated += delta
        lastCount = safe
        return accumulated
    }

    /** 开始新一轮同步：从零重新累计。 */
    fun reset() {
        accumulated = 0
        lastCount = 0
    }

    val total: Int get() = accumulated
}
