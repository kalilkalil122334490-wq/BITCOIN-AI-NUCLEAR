package com.bitcoinainuclear

/**
 * Wilder-smoothed Average Directional Index. Returns null until enough bars
 * exist for the initial directional-movement window and ADX smoothing.
 */
internal fun calculateWilderAdx(candles: List<Candle>, period: Int = 14): Double? {
    require(period >= 1) { "ADX period must be positive" }
    if (candles.size < period * 2) return null

    val trueRanges = DoubleArray(candles.size)
    val plusMoves = DoubleArray(candles.size)
    val minusMoves = DoubleArray(candles.size)

    for (i in 1 until candles.size) {
        val current = candles[i]
        val previous = candles[i - 1]
        val upMove = current.high - previous.high
        val downMove = previous.low - current.low
        plusMoves[i] = if (upMove > downMove && upMove > 0.0) upMove else 0.0
        minusMoves[i] = if (downMove > upMove && downMove > 0.0) downMove else 0.0
        trueRanges[i] = maxOf(
            current.high - current.low,
            kotlin.math.abs(current.high - previous.close),
            kotlin.math.abs(current.low - previous.close)
        )
    }

    var smoothedTr = (1..period).sumOf { trueRanges[it] }
    var smoothedPlus = (1..period).sumOf { plusMoves[it] }
    var smoothedMinus = (1..period).sumOf { minusMoves[it] }
    val dxValues = mutableListOf<Double>()

    for (i in period until candles.size) {
        if (i > period) {
            smoothedTr = smoothedTr - smoothedTr / period + trueRanges[i]
            smoothedPlus = smoothedPlus - smoothedPlus / period + plusMoves[i]
            smoothedMinus = smoothedMinus - smoothedMinus / period + minusMoves[i]
        }
        val plusDi = if (smoothedTr == 0.0) 0.0 else 100.0 * smoothedPlus / smoothedTr
        val minusDi = if (smoothedTr == 0.0) 0.0 else 100.0 * smoothedMinus / smoothedTr
        val denominator = plusDi + minusDi
        dxValues.add(if (denominator == 0.0) 0.0 else 100.0 * kotlin.math.abs(plusDi - minusDi) / denominator)
    }

    if (dxValues.size < period) return null
    var adx = dxValues.take(period).average()
    for (i in period until dxValues.size) {
        adx = (adx * (period - 1) + dxValues[i]) / period
    }
    return adx
}
