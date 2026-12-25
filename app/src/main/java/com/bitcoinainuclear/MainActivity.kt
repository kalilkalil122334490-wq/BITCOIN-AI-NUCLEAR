package com.bitcoinainuclear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

private val Navy = Color(0xFF0A1020)
private val Panel = Color(0xFF151F33)
private val Cyan = Color(0xFF54D6E8)
private val Green = Color(0xFF55D6A0)
private val Red = Color(0xFFFF6B75)
private val Muted = Color(0xFF9BAAC1)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SignalNotifications.createChannel(this)
        SignalNotifications.schedule(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7001)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Navy, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
                BitcoinDashboard()
            }
        }
    }
}

@Composable
private fun BitcoinDashboard() {
    var interval by remember { mutableStateOf("15m") }
    var selectedSymbol by remember { mutableStateOf("BTCUSDT") }
    val selectedInstrument = MarketCatalog.find(selectedSymbol) ?: MarketCatalog.instruments.first()
    var snapshot by remember { mutableStateOf<MarketSnapshot?>(null) }
    var error by remember { mutableStateOf("جارٍ تحميل بيانات السوق الحقيقية...") }
    var refreshing by remember { mutableStateOf(false) }
    var liveQuote by remember { mutableStateOf<Pair<Double, String>?>(null) }
    var quoteUpdated by remember { mutableStateOf("") }
    var chartCandles by remember { mutableStateOf<List<Candle>>(emptyList()) }
    val context = LocalContext.current
    val journalStore = remember { TradeJournalStore(context) }
    var showTradeJournal by remember { mutableStateOf(false) }

    LaunchedEffect(snapshot, selectedSymbol, interval) {
        val data = snapshot ?: return@LaunchedEffect
        if (data.signal !in setOf("BUY", "SELL")) return@LaunchedEffect
        val entry = data.entry ?: return@LaunchedEffect
        val stop = data.stop ?: return@LaunchedEffect
        val tp1 = data.target1 ?: return@LaunchedEffect
        val tp2 = data.target2 ?: return@LaunchedEffect
        val tp3 = data.target3 ?: return@LaunchedEffect
        val ordered = if (data.signal == "BUY") stop < entry && entry < tp1 && tp1 < tp2 && tp2 < tp3
            else stop > entry && entry > tp1 && tp1 > tp2 && tp2 > tp3
        if (!ordered) return@LaunchedEffect
        val open = journalStore.plans().any {
            it.market == selectedSymbol && it.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2, TradeStatus.PENDING)
        }
        if (!open) {
            val now = System.currentTimeMillis()
            val duration = when (interval) {
                "1m" -> 4 * 60_000L; "5m" -> 20 * 60_000L; "15m" -> 60 * 60_000L
                "30m" -> 2 * 60 * 60_000L; "1h" -> 4 * 60 * 60_000L
                "4h" -> 16 * 60 * 60_000L; else -> 4 * 24 * 60 * 60_000L
            }
            val plan = TradePlan(
                id = "$selectedSymbol-$now", market = selectedSymbol,
                side = if (data.signal == "BUY") TradeSide.BUY else TradeSide.SELL,
                entry = entry, stop = stop, target1 = tp1, target2 = tp2, target3 = tp3,
                trigger = EntryTrigger.TOUCH_ENTRY, triggerPrice = entry, invalidationPrice = stop,
                createdAtMillis = now, expiresAtMillis = now + duration,
                status = TradeStatus.ACTIVE, activatedAtMillis = now, notes = data.reasons
            )
            journalStore.save(plan)
            val event = TradeEvent(plan.id, selectedSymbol, TradeStatus.ACTIVE,
                "توصية مباشرة مكتملة المستويات من تحليل السوق", now)
            journalStore.appendEvent(event)
            SignalNotifications.showTradeEvent(context, event, plan)
        }
    }

    LaunchedEffect(liveQuote, selectedSymbol) {
        val price = liveQuote?.first ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        journalStore.plans().filter {
            it.market == selectedSymbol && it.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2)
        }.forEach { plan ->
            val (updated, event) = AdvancedTradingEngine.updateActive(plan, price, now)
            if (event != null) {
                journalStore.save(updated)
                journalStore.appendEvent(event)
                SignalNotifications.showTradeEvent(context, event, updated)
            }
        }
    }

    LaunchedEffect(liveQuote, selectedSymbol) {
        val price = liveQuote?.first ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        journalStore.plans().filter { it.market == selectedSymbol && it.status == TradeStatus.PENDING }.forEach { plan ->
            val (updated, event) = AdvancedTradingEngine.evaluatePending(plan, price, price, now)
            if (event != null) {
                journalStore.save(updated)
                journalStore.appendEvent(event)
                SignalNotifications.showTradeEvent(context, event, updated)
            }
        }
    }

    LaunchedEffect(snapshot, selectedSymbol, interval) {
        val data = snapshot ?: return@LaunchedEffect
        val direction = when {
            data.outlook.direction.startsWith("ميل صاعد") -> TradeSide.BUY
            data.outlook.direction.startsWith("ميل هابط") -> TradeSide.SELL
            else -> TradeSide.WAIT
        }
        if (direction == TradeSide.WAIT) return@LaunchedEffect
        val frame = data.frames.firstOrNull { it.interval == interval } ?: return@LaunchedEffect
        val atr = frame.atr?.takeIf { it.isFinite() && it > 0.0 } ?: return@LaunchedEffect
        val swingHigh = frame.swingHigh?.takeIf { it.isFinite() && it > 0.0 } ?: return@LaunchedEffect
        val swingLow = frame.swingLow?.takeIf { it.isFinite() && it > 0.0 } ?: return@LaunchedEffect
        val entry = if (direction == TradeSide.BUY) swingHigh + atr * 0.05 else swingLow - atr * 0.05
        val stop = if (direction == TradeSide.BUY) swingLow else swingHigh
        val risk = kotlin.math.abs(entry - stop)
        if (!entry.isFinite() || entry <= 0.0 || !risk.isFinite() || risk <= atr * 0.1) return@LaunchedEffect
        if (direction == TradeSide.BUY && (entry <= data.price || data.price <= stop) ||
            direction == TradeSide.SELL && (entry >= data.price || data.price >= stop)) return@LaunchedEffect
        val target1 = if (direction == TradeSide.BUY) entry + risk else entry - risk
        val target2 = if (direction == TradeSide.BUY) entry + risk * 2.0 else entry - risk * 2.0
        val target3 = if (direction == TradeSide.BUY) entry + risk * 3.0 else entry - risk * 3.0
        val open = journalStore.plans().any {
            it.market == selectedSymbol && it.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2, TradeStatus.PENDING)
        }
        if (!open) {
            val now = System.currentTimeMillis()
            val duration = when (interval) {
                "1m" -> 15 * 60_000L; "5m" -> 60 * 60_000L; "15m" -> 3 * 60 * 60_000L
                "30m" -> 6 * 60 * 60_000L; "1h" -> 12 * 60 * 60_000L
                "4h" -> 2 * 24 * 60 * 60_000L; else -> 7 * 24 * 60 * 60_000L
            }
            val plan = TradePlan(
                id = "$selectedSymbol-pending-$now", market = selectedSymbol, side = direction,
                entry = entry, stop = stop, target1 = target1, target2 = target2, target3 = target3,
                trigger = if (direction == TradeSide.BUY) EntryTrigger.BREAK_ABOVE else EntryTrigger.BREAK_BELOW,
                triggerPrice = entry, invalidationPrice = stop, createdAtMillis = now,
                expiresAtMillis = now + duration, status = TradeStatus.PENDING,
                notes = data.outlook.reasons + "شرط التفعيل: اختراق مستوى هيكلي معتمد؛ لا تتحول إلى مباشرة قبل بلوغ السعر"
            )
            journalStore.save(plan)
            val event = TradeEvent(plan.id, selectedSymbol, TradeStatus.PENDING,
                "سيناريو معلق: ينتظر اختراق المستوى الهيكلي", now)
            journalStore.appendEvent(event)
            SignalNotifications.showTradeEvent(context, event, plan)
        }
    }

    LaunchedEffect(selectedSymbol) {
        while (true) {
            try {
                liveQuote = withContext(Dispatchers.IO) {
                    if (selectedSymbol == "BTCUSDT") MarketEngine.loadLivePrice()
                    else {
                        val quote = BiquoteMarketData.fetchQuote(MarketCatalog.requireLiveInstrument(selectedSymbol))
                        quote.mid to "${quote.source} • ${quote.symbol}"
                    }
                }
                quoteUpdated = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).apply {
                    timeZone = TimeZone.getTimeZone("Europe/Istanbul")
                }.format(Date())
            } catch (_: Exception) {
                // Never label an old cached quote as live after a failed refresh.
                liveQuote = null
            }
            delay(5_000)
        }
    }

    LaunchedEffect(selectedSymbol, interval) {
        while (true) {
            try {
                val latestCandles = withContext(Dispatchers.IO) {
                    if (selectedSymbol == "BTCUSDT") MarketEngine.loadChartCandles(interval)
                    else BiquoteMarketData.fetchChartCandles(selectedInstrument, interval)
                }
                if (latestCandles.size >= 2) chartCandles = latestCandles
            } catch (_: Exception) {
                // Keep the last chart data visible during temporary network failures.
            }
            delay(5_000)
        }
    }

    LaunchedEffect(selectedSymbol, interval) {
        while (true) {
            refreshing = true
            try {
                val fresh = withContext(Dispatchers.IO) {
                    if (selectedSymbol == "BTCUSDT") MarketEngine.load(interval)
                    else MarketEngine.loadExternal(selectedInstrument, interval)
                }
                snapshot = fresh
                error = ""
            } catch (e: Exception) {
                error = e.message ?: "تعذر تحميل بيانات السوق"
            } finally {
                refreshing = false
            }
            delay(300_000)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Navy) {
        Column(
            Modifier.fillMaxSize().then(if (showTradeJournal) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("BITCOIN AI NUCLEAR", color = Cyan, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text("منصة تحليل متعددة الأسواق والأطر", color = Muted, fontSize = 13.sp)
            Button(onClick = { showTradeJournal = true }, modifier = Modifier.fillMaxWidth()) {
                Text("فتح شاشة الصفقات والتوصيات")
            }
            if (showTradeJournal) {
                TradeJournalScreen(journalStore) { showTradeJournal = false }
            } else {
            Text("اختر السوق", color = Cyan, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarketCatalog.instruments.forEach { instrument ->
                    FilterChip(
                        selected = selectedSymbol == instrument.symbol,
                        onClick = { selectedSymbol = instrument.symbol; snapshot = null; chartCandles = emptyList(); liveQuote = null },
                        label = { Text(instrument.displayName) }
                    )
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("🔔 إشعارات الهاتف تعمل", color = Cyan, fontWeight = FontWeight.Bold)
                    Text("يراقب التطبيق إشارات BUY وSELL المؤكدة في الخلفية. الفحص الدوري كل 15 دقيقة على الأقل، وقد يؤخره Android لتوفير البطارية.", color = Muted, fontSize = 11.sp)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(selectedInstrument.displayName, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        val feedStatus = when {
                            liveQuote != null -> if (selectedSymbol == "BTCUSDT") "● LIVE — BINANCE" else "● LIVE — BIQUOTE"
                            snapshot != null -> "● CACHED ANALYSIS"
                            else -> "● OFFLINE"
                        }
                        Text(feedStatus, color = if (liveQuote != null) Green else Red, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        liveQuote?.let { "${selectedInstrument.quoteCurrency} " + String.format(Locale.US, "%,.${selectedInstrument.priceDecimals}f", it.first) } ?: "--",
                        fontSize = 32.sp, color = Color.White, fontWeight = FontWeight.Bold
                    )
                    if (liveQuote != null) {
                        Text("${liveQuote!!.second}  •  ${quoteUpdated}", color = Green, fontSize = 11.sp)
                    } else if (snapshot != null) {
                        Text("آخر تحليل: ${snapshot!!.source} • ${snapshot!!.updated} — ليس سعراً حياً", color = Muted, fontSize = 11.sp)
                    }
                    selectedInstrument.providerNote?.let {
                        Text(it, color = Color(0xFFFFC66D), fontSize = 10.sp)
                    }
                    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
                    if (error.isNotEmpty()) Text(error, color = Red, fontSize = 12.sp)
                    Text("السعر والشمعة يتحدثان كل 5 ثوانٍ • التحليل متعدد الأطر كل 5 دقائق", color = Muted, fontSize = 10.sp)
                }
            }

            Text("الإطار الزمني", color = Cyan, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarketEngine.intervals.forEach { tf ->
                    FilterChip(
                        selected = interval == tf,
                        onClick = {
                            if (interval != tf) {
                                interval = tf
                                snapshot = null
                                chartCandles = emptyList()
                            }
                        },
                        label = { Text(tf) }
                    )
                }
            }

            TradeMathCalculator(selectedInstrument, liveQuote?.first ?: snapshot?.price, snapshot, interval)

            if (snapshot != null) {
                val data = snapshot!!
                Text("مخطط الشموع اليابانية • ${selectedInstrument.displayName} • $interval", color = Cyan, fontWeight = FontWeight.Bold)
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        PriceChart(chartCandles.ifEmpty { data.candles }, data.frames.firstOrNull { it.interval == interval }, data, interval, liveQuote?.first)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الدعم: ${fmt(data.frames.firstOrNull { it.interval == interval }?.support)}", color = Green, fontSize = 11.sp)
                            Text("المقاومة: ${fmt(data.frames.firstOrNull { it.interval == interval }?.resistance)}", color = Red, fontSize = 11.sp)
                        }
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("رادار استباق الحركة", color = Cyan, fontWeight = FontWeight.Bold)
                        Text(data.outlook.direction, color = if (data.outlook.bullishLean > data.outlook.bearishLean) Green else if (data.outlook.bearishLean > data.outlook.bullishLean) Red else Color(0xFFFFC66D), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("ميل صعود: ${data.outlook.bullishLean}%", color = Green, fontSize = 12.sp)
                            Text("ميل هبوط: ${data.outlook.bearishLean}%", color = Red, fontSize = 12.sp)
                        }
                        Text("قوة الأدلة الاستباقية: ${data.outlook.strength}% • تقدير تحليلي غير معاير إحصائياً", color = Muted, fontSize = 10.sp)
                        Text("نطاق المراقبة المحتمل: ${fmt(data.outlook.projectedLow)} – ${fmt(data.outlook.projectedHigh)}", color = Color.White, fontSize = 12.sp)
                        Text("شرط التأكيد: ${data.outlook.trigger}", color = Color(0xFFFFC66D), fontSize = 11.sp)
                        Text("إبطال السيناريو: ${data.outlook.invalidation}", color = Muted, fontSize = 11.sp)
                        data.outlook.reasons.forEach { Text("• $it", color = Color.LightGray, fontSize = 10.sp) }
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("قرار المحرك", color = Cyan, fontWeight = FontWeight.Bold)
                        Text(data.signal, color = when (data.signal) { "BUY" -> Green; "SELL" -> Red; else -> Color(0xFFFFC66D) }, fontSize = 27.sp, fontWeight = FontWeight.Black)
                        Text("وقت آخر تحليل (تركيا): ${data.updated}", color = Muted, fontSize = 10.sp)
                        Text("قوة توافق المؤشرات: ${data.confidence}% • ليست احتمال ربح أو نجاح مضموناً", color = Muted, fontSize = 11.sp)
                        data.entry?.let { Text("منطقة الدخول المرجعية: ${fmt(it)} ${selectedInstrument.quoteCurrency}", color = Color.White, fontSize = 13.sp) }
                        data.stop?.let { Text("وقف الإبطال: ${fmt(it)} ${selectedInstrument.quoteCurrency}", color = Red, fontSize = 13.sp) }
                        data.target1?.let { Text("الهدف الأول: ${fmt(it)} ${selectedInstrument.quoteCurrency}", color = Green, fontSize = 13.sp) }
                        data.target2?.let { Text("الهدف الثاني TP2: ${fmt(it)} ${selectedInstrument.quoteCurrency}", color = Green, fontSize = 13.sp) }
                        data.target3?.let { Text("الهدف الثالث / الخروج النهائي TP3: ${fmt(it)} ${selectedInstrument.quoteCurrency}", color = Green, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        if (data.signal == "BUY" || data.signal == "SELL") {
                            val risk = kotlin.math.abs((data.entry ?: 0.0) - (data.stop ?: 0.0))
                            val reward = kotlin.math.abs((data.target2 ?: data.target1 ?: 0.0) - (data.entry ?: 0.0))
                            val rr = if (risk > 0.0) reward / risk else 0.0
                            Text("خطة الخروج: جني جزء عند TP1، وجزء عند TP2، وإغلاق المتبقي عند TP3 أو وقف الخسارة.", color = Color(0xFFFFC66D), fontSize = 11.sp)
                            Text("المخاطرة إلى العائد حتى TP2: 1:${String.format(Locale.US, "%.2f", rr)}", color = Muted, fontSize = 11.sp)
                            Text("إلغاء الصفقة: عند ضرب وقف الخسارة أو تحقق شرط الإبطال.", color = Red, fontSize = 11.sp)
                        }
                        data.reasons.forEach { Text("• $it", color = Color.LightGray, fontSize = 12.sp) }
                    }
                }

                Text("تحليل الأطر الزمنية", color = Cyan, fontWeight = FontWeight.Bold)
                data.frames.forEach { frame ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(frame.interval, color = Cyan, fontWeight = FontWeight.Bold)
                                Text(frame.trend, color = if (frame.score > 0.15) Green else if (frame.score < -0.15) Red else Muted)
                            }
                            Text("RSI: ${fmt(frame.rsi)}   EMA20: ${fmt(frame.ema20)}   EMA50: ${fmt(frame.ema50)}", color = Color.LightGray, fontSize = 11.sp)
                            Text("EMA200: ${fmt(frame.ema200)}   ATR: ${fmt(frame.atr)}", color = Color.LightGray, fontSize = 11.sp)
                            Text("MACD Histogram: ${fmt(frame.macdHistogram)}   ADX: ${fmt(frame.adx)}", color = Color.LightGray, fontSize = 11.sp)
                            Text("Bollinger Upper/Lower: ${fmt(frame.bbUpper)} / ${fmt(frame.bbLower)}", color = Color.LightGray, fontSize = 11.sp)
                            Text("آخر قمة/قاع مؤكد: ${fmt(frame.swingHigh)} / ${fmt(frame.swingLow)}", color = Color.LightGray, fontSize = 11.sp)
                            Text("نشاط الحجم: ${frame.volumeRatio?.let { String.format(Locale.US, "%.2fx", it) } ?: "غير متاح"}", color = if ((frame.volumeRatio ?: 0.0) >= 1.25) Color(0xFFFFC66D) else Muted, fontSize = 11.sp)
                            frame.breakoutWarning?.let { Text("⚠ $it", color = Color(0xFFFFC66D), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            Text("Fibonacci 23.6 / 38.2 / 50: ${fmt(frame.fib236)} / ${fmt(frame.fib382)} / ${fmt(frame.fib500)}", color = Cyan, fontSize = 10.sp)
                            Text("Fibonacci 61.8 / 78.6: ${fmt(frame.fib618)} / ${fmt(frame.fib786)}", color = Cyan, fontSize = 10.sp)
                        }
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("السيولة وتدفق الصفقات", color = Cyan, fontWeight = FontWeight.Bold)
                        Text("اختلال دفتر الأوامر: ${data.bookImbalance?.let { String.format(Locale.US, "%.3f", it) } ?: "غير متاح"}", color = Color.LightGray, fontSize = 12.sp)
                        Text("نسبة حجم الشراء بالصفقات: ${data.buyVolumeRatio?.let { String.format(Locale.US, "%.1f%%", it * 100) } ?: "غير متاح"}", color = Color.LightGray, fontSize = 12.sp)
                        data.warnings.forEach { Text("تنبيه: $it", color = Color(0xFFFFC66D), fontSize = 11.sp) }
                    }
                }
            } else {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("بانتظار بيانات السوق", color = Cyan, fontWeight = FontWeight.Bold)
                        Text("لن يصدر التطبيق توصية قبل وصول شموع وأسعار حقيقية.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
            Text("تنبيه المخاطر: التحليل آلي ومساند للقرار فقط. لا توجد أرباح مضمونة ولا يتم تنفيذ أوامر تداول.", color = Muted, fontSize = 10.sp)
            Text("BITCOIN AI NUCLEAR • إصدار التطوير 0.4", color = Cyan, fontSize = 10.sp)
            }
        }
    }
}


@Composable
private fun TradeMathCalculator(
    instrument: MarketInstrument,
    referencePrice: Double?,
    snapshot: MarketSnapshot?,
    interval: String
) {
    val frame = snapshot?.frames?.firstOrNull { it.interval == interval }
    val geometry = PriceMathEngine.geometry(snapshot?.candles ?: emptyList(), instrument.priceDecimals, frame?.atr)
    val entry = snapshot?.entry
    val stop = snapshot?.stop
    val target1 = snapshot?.target1
    val target2 = snapshot?.target2
    val target3 = snapshot?.target3
    val plan = if (snapshot != null && entry != null && stop != null && target2 != null && snapshot.signal in listOf("BUY", "SELL")) {
        runCatching { PriceMathEngine.calculate(entry, stop, target2, instrument.priceDecimals, null, null, null) }.getOrNull()
    } else null
    val orderedTargets = target1 != null && target2 != null && target3 != null &&
        (if (snapshot?.signal == "BUY") stop!! < entry!! && entry < target1 && target1 < target2 && target2 < target3
         else stop!! > entry!! && entry > target1 && target1 > target2 && target2 > target3)
    val validPlan = plan != null && !plan.validation.startsWith("مرفوض") && orderedTargets
    val priceText: (Double?) -> String = { value ->
        value?.let { String.format(Locale.US, "%.${instrument.priceDecimals}f", it) } ?: "—"
    }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("المحلّل الرياضي والهندسي التلقائي", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("السوق: ${instrument.displayName} • الإطار: $interval", color = Muted, fontSize = 10.sp)
            if (snapshot == null || frame == null) {
                Text("بانتظار اكتمال بيانات السعر والشموع والمؤشرات؛ لن يتم تخمين مستويات.", color = Color(0xFFFFC66D), fontSize = 12.sp)
            } else {
                Text("اتجاه التحليل: ${when(snapshot.signal) { "BUY" -> "شراء BUY"; "SELL" -> "بيع SELL"; else -> "انتظار WAIT" }}",
                    color = when(snapshot.signal) { "BUY" -> Green; "SELL" -> Red; else -> Color(0xFFFFC66D) }, fontWeight = FontWeight.Bold)
                Text("السعر المرجعي: ${priceText(referencePrice ?: snapshot.price)} • مصدر: ${snapshot.source}", color = Color.White, fontSize = 11.sp)
                if (validPlan) {
                    Text("خطة الصفقة المحسوبة تلقائياً", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("الدخول: ${priceText(entry)}    وقف الخسارة: ${priceText(stop)}", color = Color.White, fontSize = 12.sp)
                    Text("TP1: ${priceText(target1)}    TP2: ${priceText(target2)}    TP3: ${priceText(target3)}", color = Green, fontSize = 12.sp)
                    Text("مسافة الوقف: ${String.format(Locale.US, "%.${instrument.priceDecimals}f", plan!!.stopDistance)} • الحركات: ${String.format(Locale.US, "%.1f", plan.stopTicks)} • العائد/المخاطرة إلى TP2: 1:${String.format(Locale.US, "%.2f", plan.rewardRisk ?: 0.0)}", color = Cyan, fontSize = 11.sp)
                    Text("الخروج: تخفيف جزئي عند TP1 وTP2، وإغلاق المتبقي عند TP3؛ تُلغى الخطة إذا تحقق الوقف أو شرط الإبطال.", color = Color.LightGray, fontSize = 10.sp)
                } else {
                    Text("لا توجد خطة دخول صالحة الآن. ستظهر المستويات فقط بعد توصية مكتملة وصحيحة.", color = Color(0xFFFFC66D), fontSize = 11.sp)
                }
                Divider(color = Muted.copy(alpha = 0.25f))
                Text("الهندسة السعرية المستخرجة من الشموع", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (geometry != null) {
                    Text("النطاق: ${priceText(geometry.rangeLow)} – ${priceText(geometry.rangeHigh)} • المنتصف: ${priceText(geometry.midpoint)}", color = Color.White, fontSize = 11.sp)
                    Text("فيبوناتشي 23.6 / 38.2 / 50: ${priceText(geometry.fib236)} / ${priceText(geometry.fib382)} / ${priceText(geometry.fib500)}", color = Color.LightGray, fontSize = 10.sp)
                    Text("فيبوناتشي 61.8 / 78.6: ${priceText(geometry.fib618)} / ${priceText(geometry.fib786)}", color = Color.LightGray, fontSize = 10.sp)
                    Text("غلاف ATR: ${priceText(geometry.atrLower)} – ${priceText(geometry.atrUpper)} • عرض النطاق: ${String.format(Locale.US, "%.0f", geometry.rangeTicks)} حركة", color = Color.LightGray, fontSize = 10.sp)
                } else {
                    Text("الشموع غير كافية لاستخراج نطاق موثوق.", color = Muted, fontSize = 11.sp)
                }
                Text("الدعم: ${priceText(frame.support)} • المقاومة: ${priceText(frame.resistance)} • ATR: ${priceText(frame.atr)}", color = Color.LightGray, fontSize = 11.sp)
                Text("RSI: ${frame.rsi?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} • ADX: ${frame.adx?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} • اتجاه: ${frame.trend}", color = Color.LightGray, fontSize = 11.sp)
            }
            Text("حجم اللوت ومبلغ المخاطرة النقدي لا يُقدّران دون رصيد الحساب ومواصفات العقد الدقيقة للوسيط؛ لن يفترض التطبيق قيماً غير معروفة.", color = Muted, fontSize = 10.sp)
        }
    }
}

private data class PatternMark(val name: String, val firstIndex: Int, val firstPrice: Double, val secondIndex: Int, val secondPrice: Double, val bullish: Boolean)

private fun detectChartPatterns(input: List<Candle>): List<PatternMark> {
    val c = input.takeLast(100)
    if (c.size < 18) return emptyList()
    val pivots = mutableListOf<Triple<Int, String, Double>>()
    for (i in 2 until c.size - 2) {
        if ((i - 2 until i + 3).all { it == i || c[i].high > c[it].high }) pivots.add(Triple(i, "high", c[i].high))
        if ((i - 2 until i + 3).all { it == i || c[i].low < c[it].low }) pivots.add(Triple(i, "low", c[i].low))
    }
    val marks = mutableListOf<PatternMark>()
    val highs = pivots.filter { it.second == "high" }.takeLast(3)
    val lows = pivots.filter { it.second == "low" }.takeLast(3)
    if (highs.size >= 2) {
        val a = highs[highs.lastIndex - 1]; val b = highs.last()
        val tolerance = ((a.third + b.third) / 2.0) * 0.008
        if (b.first - a.first >= 6 && kotlin.math.abs(a.third - b.third) <= tolerance) {
            marks.add(PatternMark("قمتان مزدوجتان", a.first, a.third, b.first, b.third, false))
        }
    }
    if (lows.size >= 2) {
        val a = lows[lows.lastIndex - 1]; val b = lows.last()
        val tolerance = ((a.third + b.third) / 2.0) * 0.008
        if (b.first - a.first >= 6 && kotlin.math.abs(a.third - b.third) <= tolerance) {
            marks.add(PatternMark("قاعان مزدوجان", a.first, a.third, b.first, b.third, true))
        }
    }
    if (highs.size == 3) {
        val (a,b,d) = highs
        val shoulderTolerance = ((a.third + d.third) / 2.0) * 0.012
        if (b.third > a.third && b.third > d.third && kotlin.math.abs(a.third-d.third) <= shoulderTolerance && d.first-a.first >= 8) {
            marks.add(PatternMark("رأس وكتفان", a.first, a.third, d.first, d.third, false))
        }
    }
    if (lows.size == 3) {
        val (a,b,d) = lows
        val shoulderTolerance = ((a.third + d.third) / 2.0) * 0.012
        if (b.third < a.third && b.third < d.third && kotlin.math.abs(a.third-d.third) <= shoulderTolerance && d.first-a.first >= 8) {
            marks.add(PatternMark("رأس وكتفان مقلوب", a.first, a.third, d.first, d.third, true))
        }
    }
    if (highs.size >= 2 && lows.size >= 2) {
        val h1=highs[highs.lastIndex-1]; val h2=highs.last()
        val l1=lows[lows.lastIndex-1]; val l2=lows.last()
        if (h2.first>h1.first && l2.first>l1.first && h2.third<h1.third && l2.third>l1.third && h2.first-l1.first>=6) {
            marks.add(PatternMark("مثلث متقلص", h1.first, h1.third, h2.first, h2.third, c.last().close >= c.first().close))
        }
    }
    val offset = input.size - c.size
    return marks.distinctBy { it.name }.take(3).map {
        it.copy(firstIndex = it.firstIndex + offset, secondIndex = it.secondIndex + offset)
    }
}

@Composable
private fun PriceChart(candles: List<Candle>, frame: FrameAnalysis?, snapshot: MarketSnapshot, interval: String, livePrice: Double?) {
    var visibleCandles by remember { mutableStateOf(100) }
    val intervalMillis = when (interval) {
        "1m" -> 60_000L
        "5m" -> 300_000L
        "15m" -> 900_000L
        "30m" -> 1_800_000L
        "1h" -> 3_600_000L
        "4h" -> 14_400_000L
        "1d" -> 86_400_000L
        else -> 60_000L
    }
    val nowMillis = System.currentTimeMillis()
    val hasCurrentBar = candles.lastOrNull()?.let {
        it.isOpen && it.time <= nowMillis && nowMillis - it.time < intervalMillis
    } == true
    val freshPrice = livePrice?.takeIf { hasCurrentBar && it.isFinite() && it > 0.0 }
    val liveCandles = candles.toMutableList().also { list ->
        if (list.isNotEmpty() && freshPrice != null) {
            val last = list.last()
            list[list.lastIndex] = last.copy(high = maxOf(last.high, freshPrice), low = minOf(last.low, freshPrice), close = freshPrice)
        }
    }
    val visibleSeries = liveCandles.takeLast(visibleCandles)
    // Confirm chart patterns on closed candles only; never let the forming bar confirm its own pattern.
    val detectedPatterns = detectChartPatterns(visibleSeries.dropLast(1))
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("الاتجاه: ${frame?.trend ?: "غير محدد"}", color = when (frame?.trend) { "صاعد" -> Green; "هابط" -> Red; else -> Muted }, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                when {
                    freshPrice != null -> "الشمعة الحالية • تحديث حي"
                    livePrice != null && livePrice.isFinite() && livePrice > 0.0 -> "السعر حي • لا توجد شمعة حالية صالحة"
                    else -> "آخر شمعة متاحة • السعر الحي غير متاح"
                },
                color = if (freshPrice != null) Green else Muted,
                fontSize = 10.sp
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("شموع ظاهرة: $visibleCandles", color = Muted, fontSize = 10.sp)
            TextButton(onClick = { visibleCandles = (visibleCandles - 20).coerceAtLeast(20) }, enabled = visibleCandles > 20) { Text("تكبير +") }
            TextButton(onClick = { visibleCandles = (visibleCandles + 20).coerceAtMost(250) }, enabled = visibleCandles < 250) { Text("تصغير −") }
            TextButton(onClick = { visibleCandles = 100 }) { Text("إعادة") }
        }
        Canvas(Modifier.fillMaxWidth().height(270.dp).background(Panel, RoundedCornerShape(8.dp))) {
            val values = visibleSeries
            if (values.size < 2) return@Canvas
            val rawMin = values.minOf { it.low }
            val rawMax = values.maxOf { it.high }
            val padding = ((rawMax - rawMin) * 0.08).takeIf { it > 0 } ?: (rawMax * 0.002)
            val min = rawMin - padding
            val max = rawMax + padding
            val range = (max - min).takeIf { it > 0 } ?: 1.0
            val plotHeight = size.height * 0.78f
            val volumeTop = size.height * 0.82f
            val dx = size.width / values.size.toFloat()
            val bodyWidth = (dx * 0.62f).coerceAtLeast(2f)
            fun y(price: Double): Float = plotHeight - (((price - min) / range).toFloat() * plotHeight)

            // Price grid
            for (i in 0..4) {
                val gy = plotHeight * i / 4f
                drawLine(Color(0xFF26354B), Offset(0f, gy), Offset(size.width, gy), 1f)
            }

            // Fibonacci retracement levels, calculated by the market engine from the latest confirmed swing.
            val fibLevels = listOf(
                frame?.fib236, frame?.fib382, frame?.fib500, frame?.fib618, frame?.fib786
            )
            val fibColors = listOf(Color(0xFF6CB6FF), Color(0xFF9B8CFF), Color(0xFFFFC66D), Color(0xFF65D6C4), Color(0xFFE69AC7))
            fibLevels.forEachIndexed { index, level ->
                if (level != null && level in min..max) {
                    val yy = y(level)
                    drawLine(fibColors[index].copy(alpha = 0.72f), Offset(0f, yy), Offset(size.width, yy), 1.1f)
                }
            }

            // Support and resistance zones from confirmed market structure.
            frame?.support?.let { level ->
                if (level in min..max) drawLine(Green.copy(alpha = 0.95f), Offset(0f, y(level)), Offset(size.width, y(level)), 1.8f)
            }
            frame?.resistance?.let { level ->
                if (level in min..max) drawLine(Red.copy(alpha = 0.95f), Offset(0f, y(level)), Offset(size.width, y(level)), 1.8f)
            }

            // Trendline anchors come from the engine's closed-candle snapshot, never the moving candle.
            // The pivot must have three closed candles on both sides before it can anchor a line.
            val structureCandles = snapshot.candles.takeLast(100)
            val pivots = mutableListOf<Pair<Int, String>>()
            for (i in 3 until structureCandles.size - 3) {
                val pivotTime = structureCandles[i].time
                val chartIndex = values.indexOfFirst { it.time == pivotTime }
                if (chartIndex < 0) continue
                if ((i - 3 until i + 4).all { it == i || structureCandles[i].low < structureCandles[it].low }) pivots.add(chartIndex to "low")
                if ((i - 3 until i + 4).all { it == i || structureCandles[i].high > structureCandles[it].high }) pivots.add(chartIndex to "high")
            }
            val rising = frame?.trend == "صاعد"
            val falling = frame?.trend == "هابط"
            val directionalPivots = pivots.filter { it.second == if (rising) "low" else "high" }
            val selectedPivots = directionalPivots.zipWithNext().lastOrNull { pair ->
                if (rising) values[pair.second.first].low > values[pair.first.first].low
                else values[pair.second.first].high < values[pair.first.first].high
            }?.let { listOf(it.first, it.second) } ?: emptyList()
            if (selectedPivots.size == 2 && (rising || falling)) {
                val first = selectedPivots[0]
                val second = selectedPivots[1]
                val p1 = if (rising) values[first.first].low else values[first.first].high
                val p2 = if (rising) values[second.first].low else values[second.first].high
                val x1 = (first.first + 0.5f) * dx
                val x2 = (second.first + 0.5f) * dx
                val y1 = y(p1)
                val y2 = y(p2)
                val slope = (y2 - y1) / (x2 - x1).coerceAtLeast(1f)
                val endY = y2 + slope * (size.width - x2)
                val trendColor = if (rising) Green else Red
                drawLine(trendColor, Offset(x1, y1), Offset(size.width, endY.coerceIn(0f, plotHeight)), 2.6f, cap = StrokeCap.Round)
                // Parallel channel boundary anchored to the latest confirmed opposite swing.
                val opposite = pivots.lastOrNull { it.second != if (rising) "low" else "high" }
                if (opposite != null) {
                    val oppositePrice = if (rising) values[opposite.first].high else values[opposite.first].low
                    val oppositeX = (opposite.first + 0.5f) * dx
                    val channelOffset = y(oppositePrice) - (y1 + slope * (oppositeX - x1))
                    val channelStart = (y1 + channelOffset).coerceIn(0f, plotHeight)
                    val channelEnd = (endY + channelOffset).coerceIn(0f, plotHeight)
                    drawLine(Cyan.copy(alpha = 0.72f), Offset(x1, channelStart), Offset(size.width, channelEnd), 1.5f)
                }
                drawCircle(trendColor, 4f, Offset(x1, y1))
                drawCircle(trendColor, 4f, Offset(x2, y2))
            }

            // Candlestick wicks and real candle bodies.
            values.forEachIndexed { index, candle ->
                val x = (index + 0.5f) * dx
                val bullish = candle.close >= candle.open
                val color = if (bullish) Green else Red
                drawLine(color, Offset(x, y(candle.high)), Offset(x, y(candle.low)), strokeWidth = 1.35f, cap = StrokeCap.Round)
                val top = y(maxOf(candle.open, candle.close))
                val bottom = y(minOf(candle.open, candle.close))
                val bodyHeight = (bottom - top).coerceAtLeast(1.8f)
                drawRect(color, Offset(x - bodyWidth / 2f, top), androidx.compose.ui.geometry.Size(bodyWidth, bodyHeight))
            }

            // Entry, invalidation and targets are drawn only when the engine has a non-WAIT scenario.
            fun drawTradeLevel(level: Double?, color: Color, thickness: Float) {
                if (level != null && level in min..max) {
                    val yy = y(level)
                    drawLine(color.copy(alpha = 0.95f), Offset(0f, yy), Offset(size.width, yy), thickness)
                }
            }
            drawTradeLevel(snapshot.entry, Cyan, 1.5f)
            drawTradeLevel(snapshot.stop, Red, 2f)
            drawTradeLevel(snapshot.target1, Green, 1.5f)
            drawTradeLevel(snapshot.target2, Green.copy(alpha = 0.65f), 1.2f)
            drawTradeLevel(snapshot.target3, Green.copy(alpha = 0.40f), 1.0f)

            // Live pattern overlays: each detected formation is drawn directly over its candle pivots.
            detectedPatterns.forEach { pattern ->
                val color = if (pattern.bullish) Green else Red
                val x1 = (pattern.firstIndex + 0.5f) * dx
                val x2 = (pattern.secondIndex + 0.5f) * dx
                val y1 = y(pattern.firstPrice)
                val y2 = y(pattern.secondPrice)
                if (pattern.firstPrice in min..max && pattern.secondPrice in min..max) {
                    drawLine(color, Offset(x1, y1), Offset(x2, y2), 2.5f, cap = StrokeCap.Round)
                    drawCircle(color, 4.5f, Offset(x1, y1))
                    drawCircle(color, 4.5f, Offset(x2, y2))
                }
            }

            // Volume histogram in the lower strip.
            val maxVolume = values.maxOf { it.volume }.takeIf { it > 0 } ?: 1.0
            val maxBarHeight = size.height - volumeTop - 3f
            values.forEachIndexed { index, candle ->
                val x = (index + 0.5f) * dx
                val barHeight = (candle.volume / maxVolume).toFloat() * maxBarHeight
                val color = if (candle.close >= candle.open) Green else Red
                drawRect(color.copy(alpha = 0.48f), Offset(x - bodyWidth / 2f, size.height - barHeight), androidx.compose.ui.geometry.Size(bodyWidth, barHeight))
            }
            drawLine(Color(0xFF52627A), Offset(0f, volumeTop), Offset(size.width, volumeTop), 1f)
        }
        if (detectedPatterns.isNotEmpty()) {
            Text("النماذج المكتشفة على الشارت: " + detectedPatterns.joinToString(" • ") { it.name }, color = Color(0xFFFFC66D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        } else {
            Text("جارٍ مراقبة تشكل النماذج الفنية على الشموع الحية...", color = Muted, fontSize = 10.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("● شموع صاعدة", color = Green, fontSize = 9.sp)
            Text("● هابطة", color = Red, fontSize = 9.sp)
            Text("— فيبوناتشي", color = Color(0xFF9B8CFF), fontSize = 9.sp)
            Text("حجم التداول", color = Muted, fontSize = 9.sp)
        }
        Text("الدعم أخضر • المقاومة أحمر • خط الاتجاه يتحدد من آخر قاعين/قمتين مؤكدتين", color = Muted, fontSize = 9.sp)
    }
}

private fun fmt(value: Double?): String = value?.let { String.format(Locale.US, "%,.2f", it) } ?: "—"
