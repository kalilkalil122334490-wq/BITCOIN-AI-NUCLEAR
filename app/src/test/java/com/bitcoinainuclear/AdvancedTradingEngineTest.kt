package com.bitcoinainuclear

import org.junit.Assert.*
import org.junit.Test

class AdvancedTradingEngineTest {
    private fun buyPlan() = TradePlan(
        id = "BTC-1", market = "BTCUSDT", side = TradeSide.BUY,
        entry = 100.0, stop = 95.0, target1 = 105.0, target2 = 110.0, target3 = 115.0,
        trigger = EntryTrigger.BREAK_ABOVE, triggerPrice = 101.0, invalidationPrice = 94.0,
        createdAtMillis = 1_000L, expiresAtMillis = 10_000L
    )

    @Test fun committeeAbstainsWhenStrategiesConflict() {
        val result = AdvancedTradingEngine.committee(listOf(
            StrategyVote(StrategyFamily.TREND, TradeSide.BUY, 0.8, "trend"),
            StrategyVote(StrategyFamily.MOMENTUM, TradeSide.BUY, 0.7, "momentum"),
            StrategyVote(StrategyFamily.BREAKOUT, TradeSide.SELL, 0.9, "failed breakout")
        ))
        assertEquals(TradeSide.WAIT, result.side)
    }

    @Test fun committeeNeedsIndependentStrategyFamilies() {
        val votes = listOf(
            StrategyVote(StrategyFamily.TREND, TradeSide.BUY, 0.9, "trend"),
            StrategyVote(StrategyFamily.TREND, TradeSide.BUY, 0.9, "duplicate trend"),
            StrategyVote(StrategyFamily.TREND, TradeSide.BUY, 0.9, "same family")
        )
        assertEquals(TradeSide.WAIT, AdvancedTradingEngine.committee(votes).side)
    }

    @Test fun pendingPlanActivatesOnlyAfterTrigger() {
        val plan = buyPlan()
        val waiting = AdvancedTradingEngine.evaluatePending(plan, 100.5, 100.5, 2_000L)
        assertEquals(TradeStatus.PENDING, waiting.first.status)
        val active = AdvancedTradingEngine.evaluatePending(plan, 101.2, 101.1, 3_000L)
        assertEquals(TradeStatus.ACTIVE, active.first.status)
        assertEquals(TradeStatus.ACTIVE, active.second?.status)
    }

    @Test fun pendingPlanExpiresWithoutActivation() {
        val result = AdvancedTradingEngine.evaluatePending(buyPlan(), 100.0, 100.0, 10_000L)
        assertEquals(TradeStatus.EXPIRED, result.first.status)
    }

    @Test fun invalidatedPendingPlanIsCancelled() {
        val result = AdvancedTradingEngine.evaluatePending(buyPlan(), 93.0, 93.0, 2_000L)
        assertEquals(TradeStatus.INVALIDATED, result.first.status)
    }

    @Test fun activeTradeTracksTargetsAndStop() {
        val first = AdvancedTradingEngine.updateActive(buyPlan().copy(status = TradeStatus.ACTIVE), 106.0, 2_000L)
        assertEquals(TradeStatus.TARGET_1, first.first.status)
        val second = AdvancedTradingEngine.updateActive(first.first, 111.0, 3_000L)
        assertEquals(TradeStatus.TARGET_2, second.first.status)
        val third = AdvancedTradingEngine.updateActive(second.first, 116.0, 4_000L)
        assertEquals(TradeStatus.CLOSED_TARGET_3, third.first.status)
    }

    @Test fun activeTradeExpiresAtValidityDeadline() {
        val plan = buyPlan().copy(status = TradeStatus.ACTIVE)
        val result = AdvancedTradingEngine.updateActive(plan, 102.0, plan.expiresAtMillis)
        assertEquals(TradeStatus.EXPIRED, result.first.status)
        assertEquals(TradeStatus.EXPIRED, result.second?.status)
    }

    @Test fun riskPlanRefusesToGuessUnknownContractValue() {
        val plan = AdvancedTradingEngine.riskPlan(RiskInputs(1_000.0, 1.0, 10.0, null))
        assertNull(plan.lots)
        assertTrue(plan.validation.contains("مواصفات"))
        assertEquals(10.0, plan.riskCash, 0.0001)
    }

    @Test fun riskPlanUsesVerifiedContractValueAndCapsLots() {
        val plan = AdvancedTradingEngine.riskPlan(RiskInputs(1_000.0, 1.0, 10.0, 2.0, 0.4))
        assertEquals(0.4, plan.lots!!, 0.0001)
        assertEquals(8.0, plan.estimatedLossAtStop!!, 0.0001)
    }

    @Test fun correlationDetectsPerfectPositiveAndNegativeRelationships() {
        assertEquals(1.0, AdvancedTradingEngine.correlation(listOf(1.0, 2.0, 3.0), listOf(2.0, 4.0, 6.0))!!, 0.0001)
        assertEquals(-1.0, AdvancedTradingEngine.correlation(listOf(1.0, 2.0, 3.0), listOf(3.0, 2.0, 1.0))!!, 0.0001)
    }

    @Test fun journalReportsWinRateAndDrawdown() {
        val records = listOf(
            JournalRecord("BTCUSDT", TradeSide.BUY, 100.0, 110.0, 95.0, 110.0, "WIN", 2.0, listOf("trend"), 1L),
            JournalRecord("US30USD", TradeSide.SELL, 100.0, 105.0, 103.0, 95.0, "LOSS", -1.0, listOf("breakout"), 2L)
        )
        val stats = AdvancedTradingEngine.journalStats(records)
        assertEquals(50.0, stats.winRatePercent!!, 0.0001)
        assertEquals(0.5, stats.averageR!!, 0.0001)
        assertEquals(1.0, stats.maxDrawdownR, 0.0001)
    }
}
