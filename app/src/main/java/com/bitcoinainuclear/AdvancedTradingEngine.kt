package com.bitcoinainuclear

import kotlin.math.abs
import kotlin.math.sqrt

/** Advanced, deterministic decision support shared by BTCUSDT, US30USD and NAS100USD. */
enum class TradeSide { BUY, SELL, WAIT }
enum class TradeStatus { PENDING, ACTIVE, TARGET_1, TARGET_2, CLOSED_TARGET_3, CLOSED_STOP, INVALIDATED, EXPIRED, CANCELLED }
enum class EntryTrigger { TOUCH_ENTRY, BREAK_ABOVE, BREAK_BELOW, CLOSE_ABOVE, CLOSE_BELOW }
enum class MarketRegime { TRENDING, RANGING, HIGH_VOLATILITY, LOW_VOLATILITY, UNKNOWN }
enum class StrategyFamily { TREND, MOMENTUM, MEAN_REVERSION, BREAKOUT, SMART_MONEY, LIQUIDITY }

data class StrategyVote(
    val strategy: StrategyFamily,
    val side: TradeSide,
    /** Strength of evidence, not a win probability. Range 0..1. */
    val strength: Double,
    val rationale: String
) {
    init { require(strength.isFinite() && strength in 0.0..1.0) }
}

data class StrategyCommitteeResult(
    val side: TradeSide,
    val agreement: Double,
    val participatingStrategies: Int,
    val bullishVotes: Int,
    val bearishVotes: Int,
    val reasons: List<String>
)

data class LiquidityMap(
    val equalHighs: List<Double>,
    val equalLows: List<Double>,
    val buySideLiquidity: Double?,
    val sellSideLiquidity: Double?,
    val fairValueGapLow: Double?,
    val fairValueGapHigh: Double?,
    val bullishOrderBlockLow: Double?,
    val bullishOrderBlockHigh: Double?,
    val bearishOrderBlockLow: Double?,
    val bearishOrderBlockHigh: Double?
)

data class MarketState(
    val regime: MarketRegime,
    val atrPercentile: Double?,
    val trendStrength: Double,
    val volatilityRatio: Double,
    val notes: List<String>
)

data class RiskInputs(
    val balance: Double,
    val riskPercent: Double,
    val stopDistance: Double,
    /** Cash value of a 1.0 price move for one lot, supplied from verified instrument specs. */
    val cashPerPriceUnitPerLot: Double?,
    val maxLots: Double? = null
)

data class RiskPlan(
    val riskCash: Double,
    val lots: Double?,
    val estimatedLossAtStop: Double?,
    val validation: String
)

data class TradePlan(
    val id: String,
    val market: String,
    val side: TradeSide,
    val entry: Double,
    val stop: Double,
    val target1: Double,
    val target2: Double,
    val target3: Double,
    val trigger: EntryTrigger,
    val triggerPrice: Double,
    val invalidationPrice: Double,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val status: TradeStatus = TradeStatus.PENDING,
    val activatedAtMillis: Long? = null,
    val closePrice: Double? = null,
    val notes: List<String> = emptyList()
) {
    init {
        require(market in setOf("BTCUSDT", "US30USD", "NAS100USD"))
        require(side != TradeSide.WAIT)
        require(listOf(entry, stop, target1, target2, target3, triggerPrice, invalidationPrice).all { it.isFinite() && it > 0.0 })
        require(expiresAtMillis > createdAtMillis)
        require(if (side == TradeSide.BUY) stop < entry && entry < target1 && target1 < target2 && target2 < target3
            else stop > entry && entry > target1 && target1 > target2 && target2 > target3)
    }
}

data class TradeEvent(val planId: String, val market: String, val status: TradeStatus, val message: String, val atMillis: Long)

data class JournalRecord(
    val market: String,
    val side: TradeSide,
    val entry: Double,
    val exit: Double,
    val stop: Double,
    val target: Double?,
    val outcome: String,
    val pnlR: Double,
    val strategyTags: List<String>,
    val closedAtMillis: Long
)

data class JournalStats(
    val trades: Int,
    val wins: Int,
    val losses: Int,
    val winRatePercent: Double?,
    val averageR: Double?,
    val profitFactor: Double?,
    val maxDrawdownR: Double
)

object AdvancedTradingEngine {
    private const val EPS = 1e-9

    fun committee(votes: List<StrategyVote>, minStrategies: Int = 3, minAgreement: Double = 0.67): StrategyCommitteeResult {
        val usable = votes.filter { it.side != TradeSide.WAIT && it.strength > 0.0 }
        val buy = usable.filter { it.side == TradeSide.BUY }.sumOf { it.strength }
        val sell = usable.filter { it.side == TradeSide.SELL }.sumOf { it.strength }
        val total = buy + sell
        val agreement = if (total <= EPS) 0.0 else maxOf(buy, sell) / total
        val side = when {
            usable.map { it.strategy }.distinct().size < minStrategies -> TradeSide.WAIT
            agreement < minAgreement -> TradeSide.WAIT
            buy > sell -> TradeSide.BUY
            sell > buy -> TradeSide.SELL
            else -> TradeSide.WAIT
        }
        return StrategyCommitteeResult(side, agreement, usable.map { it.strategy }.distinct().size,
            usable.count { it.side == TradeSide.BUY }, usable.count { it.side == TradeSide.SELL },
            usable.sortedByDescending { it.strength }.take(5).map { "${it.strategy}: ${it.rationale}" })
    }

    fun classifyRegime(atr: Double?, price: Double, adx: Double?, atrBaseline: Double?): MarketState {
        if (atr == null || !atr.isFinite() || atr <= 0.0 || !price.isFinite() || price <= 0.0)
            return MarketState(MarketRegime.UNKNOWN, null, 0.0, 0.0, listOf("بيانات التقلب غير كافية"))
        val ratio = if (atrBaseline != null && atrBaseline.isFinite() && atrBaseline > 0.0) atr / atrBaseline else 1.0
        val strength = ((adx ?: 0.0) / 40.0).coerceIn(0.0, 1.0)
        val regime = when {
            ratio >= 1.8 -> MarketRegime.HIGH_VOLATILITY
            ratio <= 0.55 -> MarketRegime.LOW_VOLATILITY
            (adx ?: 0.0) >= 23.0 -> MarketRegime.TRENDING
            (adx ?: 0.0) in 0.0..17.0 -> MarketRegime.RANGING
            else -> MarketRegime.UNKNOWN
        }
        return MarketState(regime, null, strength, ratio, listOf("ATR/متوسط ATR = ${"%.2f".format(java.util.Locale.US, ratio)}", "ADX = ${adx ?: 0.0}"))
    }

    /** Approximate structure/liquidity landmarks from candles; never substitutes for exchange order-book data. */
    fun mapLiquidity(candles: List<Candle>, tolerance: Double): LiquidityMap {
        require(tolerance.isFinite() && tolerance > 0.0)
        if (candles.size < 5) return LiquidityMap(emptyList(), emptyList(), null, null, null, null, null, null, null, null)
        val sample = candles.takeLast(80)
        val highs = sample.map { it.high }.filter { it.isFinite() }
        val lows = sample.map { it.low }.filter { it.isFinite() }
        fun clusters(values: List<Double>): List<Double> = values.groupBy { kotlin.math.round(it / tolerance).toLong() }
            .filterValues { it.size >= 2 }.values.map { it.average() }.sorted()
        val equalHighs = clusters(highs)
        val equalLows = clusters(lows)
        val last = sample.last()
        val prior = sample.dropLast(1)
        val previous = sample.getOrNull(sample.size - 3)
        val fvgLow = if (previous != null && last.low > previous.high) previous.high else null
        val fvgHigh = if (previous != null && last.low > previous.high) last.low else null
        val bearishFvgLow = if (previous != null && last.high < previous.low) last.high else null
        val bearishFvgHigh = if (previous != null && last.high < previous.low) previous.low else null
        val bullishBlock = prior.lastOrNull { it.close < it.open && last.close > it.high }
        val bearishBlock = prior.lastOrNull { it.close > it.open && last.close < it.low }
        return LiquidityMap(equalHighs, equalLows, equalHighs.lastOrNull(), equalLows.firstOrNull(),
            fvgLow ?: bearishFvgLow, fvgHigh ?: bearishFvgHigh,
            bullishBlock?.low, bullishBlock?.high, bearishBlock?.low, bearishBlock?.high)
    }

    fun riskPlan(inputs: RiskInputs): RiskPlan {
        require(inputs.balance.isFinite() && inputs.balance > 0.0)
        require(inputs.riskPercent.isFinite() && inputs.riskPercent in 0.01..5.0)
        require(inputs.stopDistance.isFinite() && inputs.stopDistance > 0.0)
        val risk = inputs.balance * inputs.riskPercent / 100.0
        val value = inputs.cashPerPriceUnitPerLot
        if (value == null || !value.isFinite() || value <= 0.0)
            return RiskPlan(risk, null, null, "حجم العقد غير محسوب: مواصفات قيمة حركة السعر لكل لوت غير موثقة لهذا الوسيط")
        val calculatedLots = risk / (inputs.stopDistance * value)
        val lots = inputs.maxLots?.let { minOf(calculatedLots, it) } ?: calculatedLots
        return RiskPlan(risk, lots, lots * inputs.stopDistance * value, "تقدير حسابي؛ تحقق من حجم العقد والحد الأدنى والهامش لدى الوسيط")
    }

    fun evaluatePending(plan: TradePlan, price: Double, candleClose: Double, nowMillis: Long): Pair<TradePlan, TradeEvent?> {
        require(price.isFinite() && price > 0.0 && candleClose.isFinite() && candleClose > 0.0)
        if (plan.status != TradeStatus.PENDING) return plan to null
        fun event(status: TradeStatus, message: String, updated: TradePlan) =
            updated to TradeEvent(plan.id, plan.market, status, message, nowMillis)
        if (nowMillis >= plan.expiresAtMillis)
            return event(TradeStatus.EXPIRED, "انتهت صلاحية فرصة الدخول المعلقة", plan.copy(status = TradeStatus.EXPIRED))
        val invalid = if (plan.side == TradeSide.BUY) price <= plan.invalidationPrice else price >= plan.invalidationPrice
        if (invalid)
            return event(TradeStatus.INVALIDATED, "بطل شرط السيناريو؛ ألغيت الفرصة", plan.copy(status = TradeStatus.INVALIDATED))
        val triggered = when (plan.trigger) {
            EntryTrigger.TOUCH_ENTRY -> if (plan.side == TradeSide.BUY) price <= plan.triggerPrice else price >= plan.triggerPrice
            EntryTrigger.BREAK_ABOVE -> price >= plan.triggerPrice
            EntryTrigger.BREAK_BELOW -> price <= plan.triggerPrice
            EntryTrigger.CLOSE_ABOVE -> candleClose >= plan.triggerPrice
            EntryTrigger.CLOSE_BELOW -> candleClose <= plan.triggerPrice
        }
        return if (triggered) event(TradeStatus.ACTIVE, "تحقق شرط الدخول؛ أصبحت التوصية مباشرة",
            plan.copy(status = TradeStatus.ACTIVE, activatedAtMillis = nowMillis))
        else plan to null
    }

    fun updateActive(plan: TradePlan, price: Double, nowMillis: Long): Pair<TradePlan, TradeEvent?> {
        require(price.isFinite() && price > 0.0)
        if (plan.status !in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2)) return plan to null
        fun event(status: TradeStatus, text: String) =
            plan.copy(status = status, closePrice = if (status in setOf(TradeStatus.CLOSED_TARGET_3, TradeStatus.CLOSED_STOP)) price else null) to
                TradeEvent(plan.id, plan.market, status, text, nowMillis)
        if (nowMillis >= plan.expiresAtMillis)
            return event(TradeStatus.EXPIRED, "انتهت صلاحية الصفقة؛ أغلقت المتابعة الزمنية")
        if ((plan.side == TradeSide.BUY && price <= plan.stop) || (plan.side == TradeSide.SELL && price >= plan.stop))
            return event(TradeStatus.CLOSED_STOP, "تم الوصول إلى وقف الخسارة")
        if (plan.side == TradeSide.BUY) {
            if (price >= plan.target3) return event(TradeStatus.CLOSED_TARGET_3, "تم الوصول إلى الهدف الثالث")
            if (price >= plan.target2 && plan.status != TradeStatus.TARGET_2) return event(TradeStatus.TARGET_2, "تم الوصول إلى الهدف الثاني")
            if (price >= plan.target1 && plan.status == TradeStatus.ACTIVE) return event(TradeStatus.TARGET_1, "تم الوصول إلى الهدف الأول")
        } else {
            if (price <= plan.target3) return event(TradeStatus.CLOSED_TARGET_3, "تم الوصول إلى الهدف الثالث")
            if (price <= plan.target2 && plan.status != TradeStatus.TARGET_2) return event(TradeStatus.TARGET_2, "تم الوصول إلى الهدف الثاني")
            if (price <= plan.target1 && plan.status == TradeStatus.ACTIVE) return event(TradeStatus.TARGET_1, "تم الوصول إلى الهدف الأول")
        }
        return plan to null
    }

    /** Pearson correlation for synchronized return series; null if insufficient or zero variance. */
    fun correlation(firstReturns: List<Double>, secondReturns: List<Double>): Double? {
        val n = minOf(firstReturns.size, secondReturns.size)
        if (n < 3) return null
        val a = firstReturns.takeLast(n)
        val b = secondReturns.takeLast(n)
        if ((a + b).any { !it.isFinite() }) return null
        val ma = a.average(); val mb = b.average()
        val cov = (0 until n).sumOf { (a[it] - ma) * (b[it] - mb) }
        val va = (0 until n).sumOf { (a[it] - ma) * (a[it] - ma) }
        val vb = (0 until n).sumOf { (b[it] - mb) * (b[it] - mb) }
        if (va <= EPS || vb <= EPS) return null
        return (cov / sqrt(va * vb)).coerceIn(-1.0, 1.0)
    }

    fun journalStats(records: List<JournalRecord>): JournalStats {
        if (records.isEmpty()) return JournalStats(0, 0, 0, null, null, null, 0.0)
        val wins = records.count { it.pnlR > 0.0 }
        val losses = records.count { it.pnlR < 0.0 }
        val grossWin = records.filter { it.pnlR > 0.0 }.sumOf { it.pnlR }
        val grossLoss = -records.filter { it.pnlR < 0.0 }.sumOf { it.pnlR }
        var equity = 0.0; var peak = 0.0; var maxDd = 0.0
        records.sortedBy { it.closedAtMillis }.forEach {
            equity += it.pnlR; peak = maxOf(peak, equity); maxDd = maxOf(maxDd, peak - equity)
        }
        return JournalStats(records.size, wins, losses, wins * 100.0 / records.size,
            records.map { it.pnlR }.average(), if (grossLoss > EPS) grossWin / grossLoss else null, maxDd)
    }
}
