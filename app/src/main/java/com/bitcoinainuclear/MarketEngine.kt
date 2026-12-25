package com.bitcoinainuclear

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class Candle(val time: Long, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double, val isOpen: Boolean = false)
data class FrameAnalysis(
    val interval: String, val trend: String, val rsi: Double?,
    val ema20: Double?, val ema50: Double?, val ema200: Double?,
    val support: Double?, val resistance: Double?, val atr: Double?, val score: Double,
    val macdHistogram: Double?, val adx: Double?, val bbUpper: Double?, val bbLower: Double?,
    val swingHigh: Double?, val swingLow: Double?,
    val fib236: Double?, val fib382: Double?, val fib500: Double?, val fib618: Double?, val fib786: Double?,
    val breakoutWarning: String? = null, val volumeRatio: Double? = null
)
data class PredictiveOutlook(
    val direction: String,
    val bullishLean: Int,
    val bearishLean: Int,
    val strength: Int,
    val projectedLow: Double?,
    val projectedHigh: Double?,
    val trigger: String,
    val invalidation: String,
    val reasons: List<String>
)
data class MarketSnapshot(
    val price: Double,
    val source: String,
    val updated: String,
    val candles: List<Candle>,
    val frames: List<FrameAnalysis>,
    val bookImbalance: Double?,
    val buyVolumeRatio: Double?,
    val signal: String,
    val confidence: Int,
    val outlook: PredictiveOutlook,
    val entry: Double?,
    val stop: Double?,
    val target1: Double?,
    val target2: Double?,
    val target3: Double?,
    val reasons: List<String>,
    val warnings: List<String>
)

private data class LockedLevel(val candleTime: Long, val price: Double)
private data class LockedLevels(var support: LockedLevel? = null, var resistance: LockedLevel? = null)

object MarketEngine {
    private val lockedLevels = mutableMapOf<String, LockedLevels>()
    private val lockedLevelsMonitor = Any()

    val intervals = listOf("1m", "5m", "15m", "30m", "1h", "4h", "1d")

    fun load(interval: String, recentStopLossStreak: Int = 0): MarketSnapshot {
        val warnings = mutableListOf<String>()
        val selected = fetchCandles(interval)
        if (selected.size < 60) throw IllegalStateException("بيانات الشموع غير كافية")
        val frames = mutableListOf<FrameAnalysis>()
        for (tf in intervals) {
            try {
                val data = if (tf == interval) selected else fetchCandles(tf)
                if (data.size >= 60) frames.add(analyzeFrame(tf, data, "BTCUSDT"))
                else warnings.add("بيانات $tf غير كافية")
            } catch (_: Exception) {
                warnings.add("تعذر تحميل إطار $tf")
            }
        }
        val book = try { fetchBookImbalance() } catch (_: Exception) { null }
        val flow = try { fetchBuyVolumeRatio() } catch (_: Exception) { null }
        if (book == null) warnings.add("بيانات دفتر الأوامر غير متاحة")
        if (flow == null) warnings.add("بيانات تدفق الصفقات غير متاحة")
        // Fetch the reference price last so it remains fresh when the signal is built.
        val priceResult = fetchPrice()
        val price = priceResult.first
        val source = priceResult.second
        val selectedFrame = frames.firstOrNull { it.interval == interval } ?: analyzeFrame(interval, selected, "BTCUSDT")
        val multi = frames.map { it.score }.filter { it != 0.0 }
        val aligned = if (multi.isEmpty()) 0.0 else multi.average()
        val evidence = mutableListOf<String>()
        var score = selectedFrame.score * 0.65 + aligned * 0.35
        evidence.add("اتجاه المتوسطات: ${selectedFrame.trend}")
        selectedFrame.rsi?.let { evidence.add("RSI: ${"%.1f".format(Locale.US, it)}") }
        if (book != null) {
            score += book.coerceIn(-1.0, 1.0) * 0.12
            evidence.add("توازن دفتر الأوامر: ${if (book > 0.08) "شراء" else if (book < -0.08) "بيع" else "محايد"}")
        }
        if (flow != null) {
            score += ((flow - 0.5) * 2.0).coerceIn(-1.0, 1.0) * 0.08
            evidence.add("حجم صفقات الشراء: ${"%.0f".format(Locale.US, flow * 100)}%")
        }
        val geometry = PriceMathEngine.geometry(selected, 2, selectedFrame.atr)
        val geometryBonus = PriceMathEngine.retracementConfluence(price, geometry, selectedFrame.atr, selectedFrame.score)
        score += geometryBonus
        if (geometryBonus != 0.0) evidence.add("توافق هندسة فيبوناتشي مع الاتجاه: تعزيز محدود للأدلة")
        // A detected high-volume false breakout blocks entry even when indicator consensus is strong.
        val gatedSignal = evaluateSignalGate(
            frames.map { SignalFrameState(it.interval, it.score) },
            intervals, interval, selectedFrame.score, selectedFrame.adx, score,
            0.48 + recentStopLossStreak.coerceIn(0, 3) * 0.05
        )
        val candidateSignal = if (selectedFrame.breakoutWarning != null) "WAIT" else gatedSignal
        if (selectedFrame.breakoutWarning != null) evidence.add("تم تعليق التوصية بسبب تحذير مصيدة اختراق على الإطار المحدد")
        if (recentStopLossStreak > 0) evidence.add("سجل هذا السوق يتضمن ${recentStopLossStreak} وقف خسارة متتالية؛ رُفعت عتبة التأكيد لتجنب تكرار النمط")
        // This is an evidence-strength score, not a statistically calibrated win probability.
        val confidence = (50 + kotlin.math.abs(score) * 48).toInt().coerceIn(50, 95)
        val outlook = buildPredictiveOutlook(selected, selectedFrame, frames, book, flow, price)
        val atr = selectedFrame.atr?.takeIf { it.isFinite() && it > 0.0 }
            ?: (price * 0.005).takeIf { it.isFinite() && it > 0.0 }
            ?: throw IllegalStateException("ATR غير صالح؛ تم إيقاف التوصية")
        val candidateStop = when (candidateSignal) {
            "BUY" -> price - atr * 1.5
            "SELL" -> price + atr * 1.5
            else -> null
        }
        val riskBlocked = candidateStop != null && !PriceMathEngine.minimumLotWithinRisk(
            price, candidateStop, 2, 100.0, 1.0,
            MarketCatalog.find("BTCUSDT")?.contractUnitsPerLot,
            MarketCatalog.find("BTCUSDT")?.minLot
        )
        val signal = if (riskBlocked) "WAIT" else candidateSignal
        if (riskBlocked) warnings.add("تم منع الإشارة: الحد الأدنى لعقد الوسيط يتجاوز ميزانية المخاطرة 1 USD")
        val entry = if (signal == "WAIT") null else PriceMathEngine.normalize(price, 2)
        val stop = when (signal) {
            "BUY" -> price - atr * 1.5
            "SELL" -> price + atr * 1.5
            else -> null
        }?.let { PriceMathEngine.normalize(it, 2) }
        val target1 = when (signal) {
            "BUY" -> price + atr * 1.5
            "SELL" -> price - atr * 1.5
            else -> null
        }?.let { PriceMathEngine.normalize(it, 2) }
        val target2 = when (signal) {
            "BUY" -> price + atr * 2.5
            "SELL" -> price - atr * 2.5
            else -> null
        }?.let { PriceMathEngine.normalize(it, 2) }
        val target3 = when (signal) {
            "BUY" -> price + atr * 3.6
            "SELL" -> price - atr * 3.6
            else -> null
        }?.let { PriceMathEngine.normalize(it, 2) }
        if (signal != "WAIT") {
            val planCheck = PriceMathEngine.calculate(entry!!, stop!!, target2, 2, null, null, null)
            check(!planCheck.validation.startsWith("مرفوض")) { planCheck.validation }
            evidence.add("هندسة السعر: ${String.format(Locale.US, "%.2f", planCheck.stopTicks)} حركة وقف • R:R إلى TP2 = ${String.format(Locale.US, "%.2f", planCheck.rewardRisk ?: 0.0)}")
        } else evidence.add("الأدلة غير كافية أو متعارضة؛ لا توجد صفقة")
        return MarketSnapshot(
            price, source,
            turkeyTimestamp(),
            selected, frames, book, flow, signal, confidence, outlook, entry, stop, target1, target2, target3,
            evidence, warnings.distinct()
        )
    }

    /**
     * Analyze a non-Binance CFD using only its own provider quote and candles.
     * Order-book and aggressor-flow fields remain unavailable for this feed.
     */
    fun loadExternal(instrument: MarketInstrument, interval: String, recentStopLossStreak: Int = 0): MarketSnapshot {
        require(instrument.isLiveEnabled && instrument.candidateProvider == "biquote")
        require(interval in intervals)
        val warnings = mutableListOf<String>(
            "دفتر الأوامر وتدفق الصفقات غير متاحين لهذا المصدر؛ لم يتم تقديرهما"
        )
        if (recentStopLossStreak > 0) warnings.add("سجل هذا السوق يتضمن $recentStopLossStreak وقف خسارة متتالية؛ رُفعت عتبة التأكيد لتجنب تكرار النمط")
        val frameData = linkedMapOf<String, List<Candle>>()
        val frames = mutableListOf<FrameAnalysis>()
        for (tf in intervals) {
            try {
                val candles = BiquoteMarketData.fetchClosedCandles(instrument, tf)
                frameData[tf] = candles
                frames.add(analyzeFrame(tf, candles, instrument.symbol))
            } catch (e: Exception) {
                warnings.add("تعذر تحميل إطار $tf: ${e.message ?: "بيانات غير متاحة"}")
            }
        }
        val selected = frameData[interval]
            ?: throw IllegalStateException("لا توجد 60 شمعة مغلقة صالحة لإطار $interval")
        val selectedFrame = frames.firstOrNull { it.interval == interval }
            ?: throw IllegalStateException("تعذر تحليل إطار $interval")
        // Fetch the quote only after all seven candle requests to keep entry and stop references fresh.
        val quote = BiquoteMarketData.fetchQuote(instrument)
        check(quote.isLive) {
            "السوق مغلق أو السعر غير حي لـ ${instrument.displayName}؛ يتم عرض آخر سعر فقط ولا تصدر توصية حتى عودة التداول"
        }
        val scores = frames.map { it.score }.filter { it != 0.0 }
        val aligned = if (scores.isEmpty()) 0.0 else scores.average()
        var score = selectedFrame.score * 0.65 + aligned * 0.35
        val geometry = PriceMathEngine.geometry(selected, instrument.priceDecimals, selectedFrame.atr)
        val geometryBonus = PriceMathEngine.retracementConfluence(quote.mid, geometry, selectedFrame.atr, selectedFrame.score)
        score += geometryBonus
        val gatedSignal = evaluateSignalGate(
            frames.map { SignalFrameState(it.interval, it.score) },
            intervals, interval, selectedFrame.score, selectedFrame.adx, score,
            0.48 + recentStopLossStreak.coerceIn(0, 3) * 0.05
        )
        val candidateSignal = if (selectedFrame.breakoutWarning != null) "WAIT" else gatedSignal
        val confidence = (50 + kotlin.math.abs(score) * 48).toInt().coerceIn(50, 95)
        val outlook = buildPredictiveOutlook(selected, selectedFrame, frames, null, null, quote.mid)
        val atr = selectedFrame.atr?.takeIf { it.isFinite() && it > 0.0 }
            ?: throw IllegalStateException("ATR غير صالح؛ تم إيقاف التوصية")
        val stopMultiple = when (instrument.assetClass) {
            MarketAssetClass.INDEX_CFD -> 2.0
            MarketAssetClass.ENERGY_CFD -> 2.2
            else -> 1.8
        }
        val decimals = instrument.priceDecimals
        val candidateStop = when (candidateSignal) {
            "BUY" -> quote.mid - atr * stopMultiple
            "SELL" -> quote.mid + atr * stopMultiple
            else -> null
        }
        val riskBlocked = candidateStop != null && !PriceMathEngine.minimumLotWithinRisk(
            quote.mid, candidateStop, decimals, 100.0, 1.0,
            instrument.contractUnitsPerLot, instrument.minLot
        )
        val signal = if (riskBlocked) "WAIT" else candidateSignal
        if (riskBlocked) warnings.add("تم منع الإشارة: الحد الأدنى لعقد الوسيط يتجاوز ميزانية المخاطرة 1 USD")
        val entry = if (signal == "WAIT") null else PriceMathEngine.normalize(quote.mid, decimals)
        val stop = when (signal) {
            "BUY" -> quote.mid - atr * stopMultiple
            "SELL" -> quote.mid + atr * stopMultiple
            else -> null
        }?.let { PriceMathEngine.normalize(it, decimals) }
        val target1 = when (signal) {
            "BUY" -> quote.mid + atr * stopMultiple
            "SELL" -> quote.mid - atr * stopMultiple
            else -> null
        }?.let { PriceMathEngine.normalize(it, decimals) }
        val target2 = when (signal) {
            "BUY" -> quote.mid + atr * stopMultiple * 1.7
            "SELL" -> quote.mid - atr * stopMultiple * 1.7
            else -> null
        }?.let { PriceMathEngine.normalize(it, decimals) }
        val target3 = when (signal) {
            "BUY" -> quote.mid + atr * stopMultiple * 2.4
            "SELL" -> quote.mid - atr * stopMultiple * 2.4
            else -> null
        }?.let { PriceMathEngine.normalize(it, decimals) }
        val mathCheck = if (signal != "WAIT")
            PriceMathEngine.calculate(entry!!, stop!!, target2, decimals, null, null, null) else null
        check(mathCheck == null || !mathCheck.validation.startsWith("مرفوض")) {
            mathCheck?.validation ?: "خطة غير صالحة"
        }
        val reasons = mutableListOf<String>().apply {
            mathCheck?.let { add("هندسة السعر: ${String.format(Locale.US, "%.1f", it.stopTicks)} حركة وقف • R:R إلى TP2 = ${String.format(Locale.US, "%.2f", it.rewardRisk ?: 0.0)}") }
            add("مصدر السعر والشموع: ${quote.source}")
            add("اتجاه الإطار المحدد: ${selectedFrame.trend}")
            add("توافق الأطر المتاحة: ${frames.size}/${intervals.size} — يلزم خمسة أطر متوافقة وإطار أعلى واحد على الأقل")
        }
        selectedFrame.rsi?.let { reasons.add("RSI: ${"%.1f".format(Locale.US, it)}") }
        if (signal == "WAIT") reasons.add("الأدلة غير كافية أو متعارضة؛ لا توجد صفقة")
        return MarketSnapshot(
            quote.mid, quote.source,
            turkeyTimestamp(quote.timestampMillis),
            selected, frames, null, null, signal, confidence, outlook, entry, stop, target1, target2, target3,
            reasons, warnings.distinct()
        )
    }

    private fun buildPredictiveOutlook(
        candles: List<Candle>,
        frame: FrameAnalysis,
        frames: List<FrameAnalysis>,
        book: Double?,
        flow: Double?,
        price: Double
    ): PredictiveOutlook {
        val frameStates = frames.map { SignalFrameState(it.interval, it.score) }
        val consensus = evaluateMultiTimeframeConsensus(frameStates, intervals)
        if (consensus == "WAIT") {
            val complete = intervals.all { required -> frames.any { it.interval == required } }
            val direction = if (complete) "ترقّب — الأطر الزمنية غير متوافقة" else "انتظار اكتمال الأطر الزمنية"
            val reason = if (complete)
                "الأطر مكتملة لكن لا يوجد توافق كافٍ بين خمسة أطر وH4 وD1"
            else
                "البيانات المكتملة: ${frames.size}/${intervals.size} إطاراً؛ لا يصدر سيناريو قبل اكتمالها"
            return PredictiveOutlook(
                direction, 50, 50, 0, null, null,
                "انتظر توفر خمسة أطر على الأقل مع توافق إطار H4 أو D1",
                "لا يوجد سيناريو استباقي نشط لإبطاله",
                listOf(reason)
            )
        }

        val closes = candles.takeLast(12).map { it.close }
        val atr = frame.atr?.takeIf { it > 0.0 } ?: price * 0.003
        val momentum = if (closes.size >= 6) (closes.last() - closes.first()) / (atr * 2.5) else 0.0
        val emaBias = when {
            frame.ema20 != null && frame.ema50 != null && frame.ema20 > frame.ema50 -> 0.22
            frame.ema20 != null && frame.ema50 != null && frame.ema20 < frame.ema50 -> -0.22
            else -> 0.0
        }
        val rsi = frame.rsi ?: 50.0
        val rsiBias = when {
            rsi in 54.0..68.0 -> 0.12
            rsi in 32.0..46.0 -> -0.12
            else -> 0.0
        }
        val volumeBias = ((frame.volumeRatio ?: 1.0) - 1.0).coerceIn(-0.5, 0.8) *
            if (momentum >= 0.0) 0.16 else -0.16
        val orderBookBias = (book ?: 0.0).coerceIn(-1.0, 1.0) * 0.16
        val tradeFlowBias = (((flow ?: 0.5) - 0.5) * 2.0).coerceIn(-1.0, 1.0) * 0.12
        val localRaw = (momentum.coerceIn(-1.0, 1.0) * 0.32 + emaBias + rsiBias +
            volumeBias + orderBookBias + tradeFlowBias).coerceIn(-1.0, 1.0)
        val raw = when {
            consensus == "BULLISH" && localRaw >= 0.16 -> localRaw
            consensus == "BEARISH" && localRaw <= -0.16 -> localRaw
            else -> 0.0
        }
        val direction = when {
            raw > 0.0 -> "ميل صاعد مبكر — توافق الأطر مؤكد"
            raw < 0.0 -> "ميل هابط مبكر — توافق الأطر مؤكد"
            else -> "ترقّب — توافق الأطر ينتظر تأكيد الزخم المحلي"
        }
        val lean = (50 + kotlin.math.abs(raw) * 25).toInt().coerceIn(50, 75)
        val bullish = if (raw >= 0.0) lean else 100 - lean
        val bearish = 100 - bullish
        val strength = (kotlin.math.abs(raw) * 100).toInt().coerceIn(0, 100)
        val projectedLow = when { raw > 0.0 -> price; raw < 0.0 -> price - atr * 1.2; else -> null }
        val projectedHigh = when { raw > 0.0 -> price + atr * 1.2; raw < 0.0 -> price; else -> null }
        val momentumLabel = if (momentum > 0.08) "إيجابي" else if (momentum < -0.08) "سلبي" else "ضعيف"
        val emaLabel = if (emaBias > 0) "يدعم الصعود" else if (emaBias < 0) "يدعم الهبوط" else "محايد"
        val reasons = mutableListOf<String>()
        reasons.add("توافق الأطر: ${frames.size}/${intervals.size} • ${if (consensus == "BULLISH") "صاعد" else "هابط"}")
        reasons.add("زخم آخر 12 شمعة: " + momentumLabel)
        reasons.add("ترتيب المتوسطات: " + emaLabel)
        if (book != null) reasons.add("دفتر الأوامر: " + (if (book > 0.08) "يميل للشراء" else if (book < -0.08) "يميل للبيع" else "متوازن"))
        if (flow != null) reasons.add("تدفق الصفقات: " + (if (flow > 0.55) "شراء أقوى" else if (flow < 0.45) "بيع أقوى" else "متوازن"))
        val trigger = when {
            raw > 0.0 -> "مراقبة اختراق قمة قريبة بإغلاق شمعة وحجم داعم"
            raw < 0.0 -> "مراقبة كسر قاع قريب بإغلاق شمعة وحجم داعم"
            else -> "انتظار تأكيد الزخم المحلي مع استمرار توافق الأطر"
        }
        val invalidation = when {
            raw > 0.0 -> "يبطل الميل الصاعد إذا كُسر آخر قاع مؤكد"
            raw < 0.0 -> "يبطل الميل الهابط إذا اختُرقت آخر قمة مؤكدة"
            else -> "لا يوجد سيناريو صالح حالياً"
        }
        return PredictiveOutlook(direction, bullish, bearish, strength, projectedLow, projectedHigh, trigger, invalidation, reasons)
    }

    private fun analyzeFrame(tf: String, candles: List<Candle>, marketKey: String = "BTCUSDT"): FrameAnalysis {
        val closes = candles.map { it.close }
        val highs = candles.map { it.high }
        val lows = candles.map { it.low }
        val e20 = ema(closes, 20)
        val e50 = ema(closes, 50)
        val e200 = if (closes.size >= 200) ema(closes, 200) else null
        val rsi = rsi(closes, 14)
        val atr = atr(candles, 14)
        val last = closes.last()
        val fast = e20 ?: last
        val mid = e50 ?: last
        val slow = e200 ?: mid
        var score = 0.0
        if (last > fast) score += 0.25 else score -= 0.25
        if (fast > mid) score += 0.30 else score -= 0.30
        if (e200 != null) { if (mid > slow) score += 0.25 else score -= 0.25 }
        if (rsi != null) {
            if (rsi in 52.0..68.0) score += 0.20
            else if (rsi in 32.0..48.0) score -= 0.20
            else if (rsi > 75 || rsi < 25) score *= 0.65
        }
        val macdSignal = macdHistogram(closes)
        if (macdSignal != null) score += if (macdSignal > 0) 0.10 else if (macdSignal < 0) -0.10 else 0.0
        val adxSignal = calculateWilderAdx(candles)
        if (adxSignal != null && adxSignal < 15.0) score *= 0.75
        val trend = when {
            score > 0.18 -> "صاعد"
            score < -0.18 -> "هابط"
            else -> "عرضي / مختلط"
        }
        val macd = macdSignal
        val adxValue = adxSignal
        val bands = bollinger(closes)
        // Structural levels are sourced only from closed candles and confirmed 3-left/3-right pivots.
        val pivots = confirmedPivots(candles)
        val levels = lockConfirmedLevels("$marketKey:$tf", candles, pivots, last)
        val recentLow = levels.first
        val recentHigh = levels.second
        val lastCandle = candles.lastOrNull()
        val priorVolumes = candles.dropLast(1).takeLast(20).map { it.volume }
        val volumeRatio = if (lastCandle != null && priorVolumes.isNotEmpty() && priorVolumes.average() > 0.0)
            lastCandle.volume / priorVolumes.average() else null
        val pivotResistance = pivots.lastOrNull { it.second == "high" && it.third > last }
        val pivotSupport = pivots.lastOrNull { it.second == "low" && it.third < last }
        val breakoutWarning = when {
            lastCandle != null && volumeRatio != null && volumeRatio >= 1.25 && pivotResistance != null &&
                lastCandle.high > pivotResistance.third && lastCandle.close < pivotResistance.third -> "مصيدة اختراق صاعد محتملة؛ السعر عاد أسفل المقاومة مع حجم مرتفع"
            lastCandle != null && volumeRatio != null && volumeRatio >= 1.25 && pivotSupport != null &&
                lastCandle.low < pivotSupport.third && lastCandle.close > pivotSupport.third -> "مصيدة اختراق هابط محتملة؛ السعر عاد أعلى الدعم مع حجم مرتفع"
            else -> null
        }
        val swing = pivots.zipWithNext().lastOrNull { it.first.second != it.second.second }
        val fibs = if (swing != null) {
            val start = swing.first.third
            val end = swing.second.third
            val distance = end - start
            listOf(0.236, 0.382, 0.5, 0.618, 0.786).map { end - distance * it }
        } else emptyList()
        return FrameAnalysis(
            tf, trend, rsi, e20, e50, e200, recentLow, recentHigh, atr, score.coerceIn(-1.0, 1.0),
            macd, adxValue, bands.first, bands.second,
            pivots.lastOrNull { it.second == "high" }?.third,
            pivots.lastOrNull { it.second == "low" }?.third,
            fibs.getOrNull(0), fibs.getOrNull(1), fibs.getOrNull(2), fibs.getOrNull(3), fibs.getOrNull(4),
            breakoutWarning, volumeRatio
        )
    }

    fun loadLivePrice(): Pair<Double, String> = fetchPrice()

    // Keep quote, candles, order book and trade flow on one venue to prevent false mismatches.
    private fun fetchPrice(): Pair<Double, String> {
        val j = getJson("https://api.binance.com/api/v3/ticker/price?symbol=BTCUSDT")
        val price = j.getString("price").toDouble()
        if (!price.isFinite() || price <= 0.0) throw IllegalStateException("سعر Binance غير صالح")
        return price to "Binance BTC/USDT"
    }

    fun loadChartCandles(interval: String): List<Candle> = fetchRawCandles(interval)

    private fun fetchCandles(interval: String): List<Candle> {
        val closed = closedCandles(fetchRawCandles(interval), interval)
        if (closed.size < 60) throw IllegalStateException("شموع Binance غير كافية للإطار $interval")
        return closed
    }

    private fun fetchRawCandles(interval: String): List<Candle> {
        require(interval in intervals) { "إطار زمني غير مدعوم: $interval" }
        val arr = getArray("https://api.binance.com/api/v3/klines?symbol=BTCUSDT&interval=$interval&limit=250")
        return (0 until arr.length()).map { i ->
            val row = arr.getJSONArray(i)
            Candle(
                row.getLong(0), row.getString(1).toDouble(), row.getString(2).toDouble(),
                row.getString(3).toDouble(), row.getString(4).toDouble(), row.getString(5).toDouble(),
                row.getLong(6) > System.currentTimeMillis()
            )
        }
    }

    private fun closedCandles(input: List<Candle>, interval: String): List<Candle> {
        val duration = mapOf("1m" to 60_000L, "5m" to 300_000L, "15m" to 900_000L,
            "30m" to 1_800_000L, "1h" to 3_600_000L, "4h" to 14_400_000L, "1d" to 86_400_000L)[interval] ?: 60_000L
        val now = System.currentTimeMillis()
        return input.filter { it.time + duration <= now }
    }

    private fun fetchBookImbalance(): Double {
        val j = getJson("https://api.binance.com/api/v3/depth?symbol=BTCUSDT&limit=20")
        return imbalance(j.getJSONArray("bids"), j.getJSONArray("asks"))
    }

    private fun imbalance(bids: JSONArray, asks: JSONArray): Double {
        var b = 0.0; var a = 0.0
        for (i in 0 until bids.length()) b += bids.getJSONArray(i).getString(1).toDouble()
        for (i in 0 until asks.length()) a += asks.getJSONArray(i).getString(1).toDouble()
        return if (b + a == 0.0) 0.0 else (b - a) / (b + a)
    }

    private fun fetchBuyVolumeRatio(): Double {
        try {
            val arr = getArray("https://api.binance.com/api/v3/aggTrades?symbol=BTCUSDT&limit=100")
            var buy = 0.0; var total = 0.0
            for (i in 0 until arr.length()) {
                val row = arr.getJSONObject(i)
                val qty = row.getString("q").toDouble()
                total += qty
                if (!row.getBoolean("m")) buy += qty
            }
            if (total > 0) return buy / total
        } catch (e: Exception) {
            throw IllegalStateException("بيانات تدفق صفقات Binance غير متاحة", e)
        }
        throw IllegalStateException("بيانات تدفق صفقات Binance غير كافية")
    }

    private fun getJson(address: String): JSONObject = JSONObject(request(address))
    private fun getArray(address: String): JSONArray = JSONArray(request(address))
    private fun request(address: String): String {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 9000; readTimeout = 9000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "BitcoinAINuclear/0.2")
            }
            if (connection.responseCode != 200) throw IllegalStateException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection?.disconnect() }
    }


    private fun emaSeries(v: List<Double>, p: Int): List<Double?> {
        val out = MutableList<Double?>(v.size) { null }
        if (v.size < p) return out
        var value = v.take(p).average()
        out[p - 1] = value
        val alpha = 2.0 / (p + 1)
        for (i in p until v.size) { value = v[i] * alpha + value * (1 - alpha); out[i] = value }
        return out
    }

    private fun macdHistogram(v: List<Double>): Double? {
        val fast = emaSeries(v, 12); val slow = emaSeries(v, 26)
        val line = v.indices.map { i -> if (fast[i] != null && slow[i] != null) fast[i]!! - slow[i]!! else null }
        val compact = line.filterNotNull()
        if (compact.size < 9) return null
        val signal = emaSeries(compact, 9).lastOrNull() ?: return null
        return compact.last() - signal
    }

    private fun bollinger(v: List<Double>): Pair<Double?, Double?> {
        if (v.size < 20) return null to null
        val w = v.takeLast(20); val mean = w.average()
        val sd = kotlin.math.sqrt(w.sumOf { (it - mean) * (it - mean) } / 20.0)
        return (mean + 2 * sd) to (mean - 2 * sd)
    }

    private fun lockConfirmedLevels(
        tf: String,
        candles: List<Candle>,
        pivots: List<Triple<Int, String, Double>>,
        lastClose: Double
    ): Pair<Double?, Double?> = synchronized(lockedLevelsMonitor) {
        val state = lockedLevels.getOrPut(tf) { LockedLevels() }
        val supportPivot = pivots.lastOrNull { it.second == "low" && it.third < lastClose }
        val resistancePivot = pivots.lastOrNull { it.second == "high" && it.third > lastClose }

        if (state.support == null || (supportPivot != null && candles[supportPivot.first].time > state.support!!.candleTime)) {
            if (supportPivot != null) state.support = LockedLevel(candles[supportPivot.first].time, supportPivot.third)
        }
        if (state.resistance == null || (resistancePivot != null && candles[resistancePivot.first].time > state.resistance!!.candleTime)) {
            if (resistancePivot != null) state.resistance = LockedLevel(candles[resistancePivot.first].time, resistancePivot.third)
        }

        // A confirmed close through a level invalidates it; a replacement requires a newer confirmed pivot.
        if (state.support != null && lastClose < state.support!!.price) state.support = null
        if (state.resistance != null && lastClose > state.resistance!!.price) state.resistance = null
        state.support?.price to state.resistance?.price
    }

    private fun turkeyTimestamp(timestampMillis: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("Europe/Istanbul")
        }.format(Date(timestampMillis))

    private fun confirmedPivots(c: List<Candle>): List<Triple<Int, String, Double>> {
        val out = mutableListOf<Triple<Int, String, Double>>()
        for (i in 3 until c.size - 3) {
            if ((i-3 until i+4).all { it == i || c[i].high > c[it].high }) out.add(Triple(i, "high", c[i].high))
            if ((i-3 until i+4).all { it == i || c[i].low < c[it].low }) out.add(Triple(i, "low", c[i].low))
        }
        return out.sortedBy { it.first }
    }

    private fun ema(v: List<Double>, p: Int): Double? {
        if (v.size < p) return null
        var x = v.take(p).average()
        val alpha = 2.0 / (p + 1)
        for (i in p until v.size) x = v[i] * alpha + x * (1 - alpha)
        return x
    }

    private fun rsi(v: List<Double>, p: Int): Double? {
        if (v.size <= p) return null
        var gains = 0.0; var losses = 0.0
        for (i in 1..p) { val d = v[i] - v[i-1]; if (d > 0) gains += d else losses -= d }
        var ag = gains / p; var al = losses / p
        for (i in p+1 until v.size) {
            val d = v[i] - v[i-1]
            ag = (ag * (p-1) + maxOf(d, 0.0)) / p
            al = (al * (p-1) + maxOf(-d, 0.0)) / p
        }
        return if (al == 0.0) 100.0 else 100.0 - 100.0 / (1.0 + ag / al)
    }

    private fun atr(c: List<Candle>, p: Int): Double? {
        if (c.size <= p) return null
        val tr = (1 until c.size).map { i ->
            maxOf(c[i].high - c[i].low, kotlin.math.abs(c[i].high - c[i-1].close), kotlin.math.abs(c[i].low - c[i-1].close))
        }
        if (tr.size < p) return null
        var value = tr.take(p).average()
        for (i in p until tr.size) value = (value * (p - 1) + tr[i]) / p
        return value
    }
}
