package com.bitcoinainuclear

import org.junit.Assert.*
import org.junit.Test

class PriceMathEngineTest {
    @Test fun normalizesPricesToInstrumentPrecision() {
        assertEquals(67234.57, PriceMathEngine.normalize(67234.567, 2), 0.000001)
        assertEquals(4123.5, PriceMathEngine.normalize(4123.456, 1), 0.000001)
    }

    @Test fun calculatesRiskRewardAndTickDistance() {
        val result = PriceMathEngine.calculate(100.0, 98.0, 104.0, 2, 1000.0, 1.0, 10.0)
        assertEquals(2.0, result.rewardRisk!!, 0.000001)
        assertEquals(200.0, result.stopTicks, 0.000001)
        assertEquals(10.0, result.riskCash!!, 0.000001)
        assertEquals(0.5, result.lots!!, 0.000001)
    }

    @Test fun brokerMinimumLotCannotExceedConfiguredCashRisk() {
        assertEquals(false, PriceMathEngine.minimumLotWithinRisk(
            entry = 100000.0, stop = 99800.0, priceDecimals = 2,
            accountBalance = 100.0, riskPercent = 1.0,
            contractUnitsPerLot = 1.0, minimumLot = 0.01
        ))
        assertEquals(true, PriceMathEngine.minimumLotWithinRisk(
            entry = 40000.0, stop = 39950.0, priceDecimals = 2,
            accountBalance = 100.0, riskPercent = 1.0,
            contractUnitsPerLot = 1.0, minimumLot = 0.01
        ))
    }

    @Test fun minimumLotRiskGuardRejectsMissingContractTerms() {
        assertEquals(false, PriceMathEngine.minimumLotWithinRisk(
            entry = 100.0, stop = 99.0, priceDecimals = 2,
            accountBalance = 100.0, riskPercent = 1.0,
            contractUnitsPerLot = null, minimumLot = 0.01
        ))
    }

    @Test fun fibonacciRetracementConfluenceIsSmallAndTrendAligned() {
        val geometry = PriceGeometry(0.01, 90.0, 110.0, 100.0,
            105.28, 102.36, 100.0, 97.64, 94.28, 102.0, 98.0, 2000.0)
        val bullish = PriceMathEngine.retracementConfluence(100.0, geometry, 4.0, 0.6)
        val bearish = PriceMathEngine.retracementConfluence(100.0, geometry, 4.0, -0.6)
        assertTrue(bullish > 0.0 && bullish <= 0.04)
        assertTrue(bearish < 0.0 && bearish >= -0.04)
        assertEquals(0.0, PriceMathEngine.retracementConfluence(100.0, geometry, 4.0, 0.05), 0.000001)
    }

    @Test fun rejectsTargetOnWrongSide() {
        val result = PriceMathEngine.calculate(100.0, 98.0, 97.0, 2, null, null, null)
        assertTrue(result.validation.startsWith("مرفوض"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroRiskDistance() {
        PriceMathEngine.calculate(100.0, 100.0, 105.0, 2, null, null, null)
    }
}
