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

    @Test fun rejectsTargetOnWrongSide() {
        val result = PriceMathEngine.calculate(100.0, 98.0, 97.0, 2, null, null, null)
        assertTrue(result.validation.startsWith("مرفوض"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroRiskDistance() {
        PriceMathEngine.calculate(100.0, 100.0, 105.0, 2, null, null, null)
    }
}
