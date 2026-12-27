package com.bitcoinainuclear

/**
 * Pure, testable multi-timeframe signal gate shared by Binance and CFD feeds.
 * All seven requested frames must be present; five directional frames and a
 * confirming higher timeframe are then required before a BUY/SELL is allowed.
 */
internal data class SignalFrameState(val interval: String, val score: Double)

internal fun evaluateMultiTimeframeConsensus(
    frames: List<SignalFrameState>,
    requiredIntervals: List<String>
): String {
    val byInterval = frames.associateBy { it.interval }
    val available = requiredIntervals.mapNotNull(byInterval::get)
    // Missing M1..D1 data must never be silently treated as neutral evidence.
    if (requiredIntervals.isEmpty() || available.size != requiredIntervals.size) return "WAIT"

    val directional = available.filter { kotlin.math.abs(it.score) >= 0.18 }
    val bullish = directional.count { it.score > 0.0 }
    val bearish = directional.count { it.score < 0.0 }
    val higher = listOf("4h", "1d").mapNotNull(byInterval::get)
    val higherBuy = higher.any { it.score >= 0.18 }
    val higherSell = higher.any { it.score <= -0.18 }

    return when {
        bullish >= 5 && bullish > bearish && higherBuy -> "BULLISH"
        bearish >= 5 && bearish > bullish && higherSell -> "BEARISH"
        else -> "WAIT"
    }
}

internal fun evaluateSignalGate(
    frames: List<SignalFrameState>,
    requiredIntervals: List<String>,
    selectedInterval: String,
    selectedScore: Double,
    selectedAdx: Double?,
    combinedScore: Double,
    minimumCombinedScore: Double = 0.48
): String {
    val byInterval = frames.associateBy { it.interval }
    if (selectedInterval !in byInterval) return "WAIT"
    if (selectedAdx != null && selectedAdx < 16.0) return "WAIT"

    return when {
        evaluateMultiTimeframeConsensus(frames, requiredIntervals) == "BULLISH" &&
            selectedScore >= 0.18 && combinedScore >= minimumCombinedScore -> "BUY"
        evaluateMultiTimeframeConsensus(frames, requiredIntervals) == "BEARISH" &&
            selectedScore <= -0.18 && combinedScore <= -minimumCombinedScore -> "SELL"
        else -> "WAIT"
    }
}
