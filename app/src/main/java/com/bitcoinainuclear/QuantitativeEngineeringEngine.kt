package com.bitcoinainuclear

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

enum class TradeSide { BUY, SELL }
enum class MarketRegime { TRENDING_UP, TRENDING_DOWN, RANGE, HIGH_VOLATILITY, UNCLASSIFIED }

data class InstrumentEconomics(
    val tickSize: Double,
    val tickValuePerLot: Double,
    val minimumLot: Double,
    val lotStep: Double,
    val maximumLot: Double,
    val spreadTicks: Double = 0.0,
    val slippageTicksPerSide: Double = 0.0,
    val roundTripCommissionPerLot: Double = 0.0
)

data class QuantTradeRequest(
    val side: TradeSide,
    val entry: Double,
    val stop: Double,
    val target: Double?,
    val balance: Double,
    val riskPercent: Double
)

data class QuantTradePlan(
    val accepted: Boolean,
    val lots: Double?,
    val riskBudget: Double,
    val estimatedLossAtStop: Double?,
    val netRewardRisk: Double?,
    val stopDistanceTicks: Double?,
    val reason: String
)

data class BacktestMetrics(
    val tradeCount: Int,
    val winRate: Double,
    val expectancyR: Double,
    val profitFactor: Double?,
    val maxDrawdownR: Double
)

object QuantitativeEngineeringEngine {
    private fun finitePositive(value: Double) = value.isFinite() && value > 0.0
    private fun finiteNonNegative(value: Double) = value.isFinite() && value >= 0.0

    /** Risk sizing uses broker tick value and trading costs; it never guesses contract size. */
    fun buildTradePlan(
        request: QuantTradeRequest,
        economics: InstrumentEconomics
    ): QuantTradePlan {
        val e = economics
        val validEconomics = finitePositive(e.tickSize) &&
            finitePositive(e.tickValuePerLot) &&
            finitePositive(e.minimumLot) &&
            finitePositive(e.lotStep) &&
            finitePositive(e.maximumLot) &&
            e.maximumLot >= e.minimumLot &&
            finiteNonNegative(e.spreadTicks) &&
            finiteNonNegative(e.slippageTicksPerSide) &&
            finiteNonNegative(e.roundTripCommissionPerLot)
        if (!validEconomics) return rejected("مواصفات العقد أو تكاليف التنفيذ غير صالحة")
        if (!finitePositive(request.entry) || !finitePositive(request.stop) ||
            !finitePositive(request.balance) || !request.riskPercent.isFinite() ||
            request.riskPercent <= 0.0 || request.riskPercent > 100.0
        ) return rejected("بيانات الحساب أو الأسعار أو نسبة المخاطرة غير صالحة")

        val stopDirectionValid = when (request.side) {
            TradeSide.BUY -> request.stop < request.entry
            TradeSide.SELL -> request.stop > request.entry
        }
        val targetDirectionValid = request.target == null || when (request.side) {
            TradeSide.BUY -> request.target.isFinite() && request.target > request.entry
            TradeSide.SELL -> request.target.isFinite() && request.target < request.entry
        }
        if (!stopDirectionValid) return rejected("وقف الخسارة ليس في الجهة الصحيحة")
        if (!targetDirectionValid) return rejected("الهدف ليس في جهة الربح الصحيحة")

        val stopTicks = abs(request.entry - request.stop) / e.tickSize
        if (!finitePositive(stopTicks)) return rejected("مسافة وقف الخسارة غير صالحة")
        val executionCostTicks = e.spreadTicks + 2.0 * e.slippageTicksPerSide
        val riskPerLot = (stopTicks + executionCostTicks) * e.tickValuePerLot +
            e.roundTripCommissionPerLot
        if (!finitePositive(riskPerLot)) return rejected("تعذر حساب الخسارة المحتملة للعقد")

        val budget = request.balance * request.riskPercent / 100.0
        val minimumLotLoss = riskPerLot * e.minimumLot
        if (!budget.isFinite() || budget <= 0.0 || minimumLotLoss > budget + 1e-9) {
            return QuantTradePlan(false, null, budget, minimumLotLoss, null, stopTicks,
                "مرفوض: أقل حجم عقد لدى الوسيط يتجاوز ميزانية المخاطرة")
        }

        val rawLots = minOf(budget / riskPerLot, e.maximumLot)
        val steppedLots = floor((rawLots + 1e-10) / e.lotStep) * e.lotStep
        val lots = round(steppedLots * 1e8) / 1e8
        if (!finitePositive(lots) || lots + 1e-9 < e.minimumLot) {
            return QuantTradePlan(false, null, budget, minimumLotLoss, null, stopTicks,
                "مرفوض: لا يمكن تكوين حجم عقد صالح ضمن حدود المخاطرة")
        }
        val estimatedLoss = riskPerLot * lots
        val target = request.target
        val netRewardRisk = target?.let {
            val targetTicks = abs(it - request.entry) / e.tickSize
            val netRewardPerLot = (targetTicks - executionCostTicks) * e.tickValuePerLot -
                e.roundTripCommissionPerLot
            if (netRewardPerLot <= 0.0) 0.0 else netRewardPerLot / riskPerLot
        }
        return QuantTradePlan(
            true, lots, budget, estimatedLoss, netRewardRisk, stopTicks,
            "مقبول حسابياً وفق قيمة النقطة وتكاليف التنفيذ ومواصفات العقد المدخلة"
        )
    }

    /** A transparent regime label; thresholds are heuristics, not forecasts. */
    fun classifyRegime(adx: Double?, atrPercent: Double?, trendStrength: Double?): MarketRegime {
        if (adx == null || atrPercent == null || trendStrength == null ||
            !adx.isFinite() || !atrPercent.isFinite() || !trendStrength.isFinite() ||
            adx < 0.0 || atrPercent < 0.0 || abs(trendStrength) > 1.0
        ) return MarketRegime.UNCLASSIFIED
        if (atrPercent >= 0.035) return MarketRegime.HIGH_VOLATILITY
        if (adx < 18.0 || abs(trendStrength) < 0.20) return MarketRegime.RANGE
        return if (trendStrength > 0.0) MarketRegime.TRENDING_UP else MarketRegime.TRENDING_DOWN
    }

    /** R-multiple report for completed trades; drawdown is measured on cumulative R. */
    fun summarizeBacktest(rMultiples: List<Double>): BacktestMetrics? {
        if (rMultiples.isEmpty() || rMultiples.any { !it.isFinite() }) return null
        val wins = rMultiples.filter { it > 0.0 }
        val losses = rMultiples.filter { it < 0.0 }
        val grossWins = wins.sum()
        val grossLosses = -losses.sum()
        var equityR = 0.0
        var peakR = 0.0
        var maxDrawdownR = 0.0
        for (r in rMultiples) {
            equityR += r
            peakR = max(peakR, equityR)
            maxDrawdownR = max(maxDrawdownR, peakR - equityR)
        }
        return BacktestMetrics(
            rMultiples.size,
            wins.size.toDouble() / rMultiples.size,
            rMultiples.average(),
            if (grossLosses > 0.0) grossWins / grossLosses else null,
            maxDrawdownR
        )
    }

    private fun rejected(reason: String) =
        QuantTradePlan(false, null, 0.0, null, null, null, reason)
}
