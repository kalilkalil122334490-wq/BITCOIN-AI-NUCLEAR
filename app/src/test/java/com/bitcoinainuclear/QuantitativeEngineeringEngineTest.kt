package com.bitcoinainuclear

import org.junit.Assert.*
import org.junit.Test

class QuantitativeEngineeringEngineTest {
    private val economics = InstrumentEconomics(
        tickSize = 0.01,
        tickValuePerLot = 1.0,
        minimumLot = 0.01,
        lotStep = 0.01,
        maximumLot = 10.0,
        spreadTicks = 2.0,
        slippageTicksPerSide = 1.0,
        roundTripCommissionPerLot = 0.5
    )

    @Test fun sizesPositionUsingBrokerTickValueAndAllExecutionCosts() {
        val result = QuantitativeEngineeringEngine.buildTradePlan(
            QuantTradeRequest(TradeSide.BUY, 100.0, 99.0, 102.0, 1000.0, 1.0),
            economics
        )
        assertTrue(result.accepted)
        assertEquals(0.09, result.lots!!, 0.000001)
        assertTrue(result.estimatedLossAtStop!! <= result.riskBudget)
        assertTrue(result.netRewardRisk!! > 0.0)
    }

    @Test fun refusesWhenBrokerMinimumLotExceedsRiskBudget() {
        val result = QuantitativeEngineeringEngine.buildTradePlan(
            QuantTradeRequest(TradeSide.BUY, 100.0, 90.0, 120.0, 100.0, 0.5),
            economics
        )
        assertFalse(result.accepted)
        assertNull(result.lots)
        assertTrue(result.reason.contains("أقل حجم"))
    }

    @Test fun rejectsWrongSideStopAndTarget() {
        val wrongStop = QuantitativeEngineeringEngine.buildTradePlan(
            QuantTradeRequest(TradeSide.BUY, 100.0, 101.0, 105.0, 1000.0, 1.0),
            economics
        )
        val wrongTarget = QuantitativeEngineeringEngine.buildTradePlan(
            QuantTradeRequest(TradeSide.SELL, 100.0, 101.0, 105.0, 1000.0, 1.0),
            economics
        )
        assertFalse(wrongStop.accepted)
        assertFalse(wrongTarget.accepted)
    }

    @Test fun refusesMissingOrInvalidContractEconomics() {
        val invalid = economics.copy(tickValuePerLot = Double.NaN)
        val result = QuantitativeEngineeringEngine.buildTradePlan(
            QuantTradeRequest(TradeSide.BUY, 100.0, 99.0, 102.0, 1000.0, 1.0),
            invalid
        )
        assertFalse(result.accepted)
        assertNull(result.lots)
    }

    @Test fun classifiesMarketRegimeAndDoesNotGuessMissingData() {
        assertEquals(MarketRegime.TRENDING_UP,
            QuantitativeEngineeringEngine.classifyRegime(25.0, 0.01, 0.6))
        assertEquals(MarketRegime.TRENDING_DOWN,
            QuantitativeEngineeringEngine.classifyRegime(30.0, 0.02, -0.7))
        assertEquals(MarketRegime.RANGE,
            QuantitativeEngineeringEngine.classifyRegime(12.0, 0.01, 0.1))
        assertEquals(MarketRegime.HIGH_VOLATILITY,
            QuantitativeEngineeringEngine.classifyRegime(30.0, 0.04, 0.8))
        assertEquals(MarketRegime.UNCLASSIFIED,
            QuantitativeEngineeringEngine.classifyRegime(null, 0.01, 0.8))
    }

    @Test fun computesTransparentBacktestMetrics() {
        val result = QuantitativeEngineeringEngine.summarizeBacktest(listOf(1.0, -0.5, 2.0, -1.0))!!
        assertEquals(4, result.tradeCount)
        assertEquals(0.5, result.winRate, 0.000001)
        assertEquals(0.375, result.expectancyR, 0.000001)
        assertEquals(2.0, result.profitFactor!!, 0.000001)
        assertEquals(1.0, result.maxDrawdownR, 0.000001)
    }

    @Test fun emptyOrNonFiniteBacktestIsNotReported() {
        assertNull(QuantitativeEngineeringEngine.summarizeBacktest(emptyList()))
        assertNull(QuantitativeEngineeringEngine.summarizeBacktest(listOf(1.0, Double.NaN)))
    }
}
