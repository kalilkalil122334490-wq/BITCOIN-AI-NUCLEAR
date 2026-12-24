package com.bitcoinainuclear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TechnicalIndicatorsTest {
    private fun candlesFromCloses(closes: List<Double>): List<Candle> =
        closes.mapIndexed { index, close ->
            Candle(index.toLong(), close + 1.0, close + 2.0, close, close + 1.0, 1.0)
        }

    @Test
    fun adxReturnsNullBeforeWarmup() {
        assertEquals(null, calculateWilderAdx(candlesFromCloses((1..20).map { it.toDouble() })))
    }

    @Test
    fun adxIsZeroForFlatMarket() {
        val flat = List(40) { Candle(it.toLong(), 100.0, 101.0, 99.0, 100.0, 10.0) }
        assertEquals(0.0, calculateWilderAdx(flat)!!, 0.0001)
    }

    @Test
    fun adxIsStrongForPersistentDirectionalMove() {
        val rising = candlesFromCloses((1..60).map { it.toDouble() })
        val value = calculateWilderAdx(rising)
        assertNotNull(value)
        assertTrue(value!! > 25.0)
    }
}
