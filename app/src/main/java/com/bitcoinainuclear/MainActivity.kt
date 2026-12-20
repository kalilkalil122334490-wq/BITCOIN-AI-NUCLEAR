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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date

private val Navy = Color(0xFF0A1020)
private val Panel = Color(0xFF151F33)
private val Cyan = Color(0xFF54D6E8)
private val Green = Color(0xFF55D6A0)
private val Red = Color(0xFFFF6B75)
private val Muted = Color(0xFF9BAAC1)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    var snapshot by remember { mutableStateOf<MarketSnapshot?>(null) }
    var error by remember { mutableStateOf("جارٍ تحميل بيانات السوق الحقيقية...") }
    var refreshing by remember { mutableStateOf(false) }
    var liveQuote by remember { mutableStateOf<Pair<Double, String>?>(null) }
    var quoteUpdated by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            try {
                liveQuote = withContext(Dispatchers.IO) { MarketEngine.loadLivePrice() }
                quoteUpdated = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            } catch (_: Exception) {
                // Keep the last confirmed quote and let the market-data panel show connection errors.
            }
            delay(5_000)
        }
    }

    LaunchedEffect(interval) {
        while (true) {
            refreshing = true
            try {
                val fresh = withContext(Dispatchers.IO) { MarketEngine.load(interval) }
                snapshot = fresh
                error = ""
            } catch (e: Exception) {
                error = e.message ?: "تعذر تحميل بيانات السوق"
            } finally {
                refreshing = false
            }
            delay(30_000)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Navy) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("BITCOIN AI NUCLEAR", color = Cyan, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text("منصة تحليل البيتكوين متعددة الأطر", color = Muted, fontSize = 13.sp)
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("BTC / USDT", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text(if (liveQuote != null || snapshot != null) "● LIVE" else "● OFFLINE", color = if (liveQuote != null || snapshot != null) Green else Red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        liveQuote?.let { "$" + String.format(Locale.US, "%,.2f", it.first) }
                            ?: snapshot?.let { "$" + String.format(Locale.US, "%,.2f", it.price) } ?: "--",
                        fontSize = 32.sp, color = Color.White, fontWeight = FontWeight.Bold
                    )
                    if (liveQuote != null) {
                        Text("${liveQuote!!.second}  •  ${quoteUpdated}", color = Green, fontSize = 11.sp)
                    } else if (snapshot != null) {
                        Text("${snapshot!!.source}  •  ${snapshot!!.updated}", color = Green, fontSize = 11.sp)
                    }
                    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
                    if (error.isNotEmpty()) Text(error, color = Red, fontSize = 12.sp)
                    Text("السعر يتجدد كل 5 ثوانٍ • التحليل والشموع كل 30 ثانية", color = Muted, fontSize = 10.sp)
                }
            }

            Text("الإطار الزمني", color = Cyan, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarketEngine.intervals.forEach { tf ->
                    FilterChip(selected = interval == tf, onClick = { interval = tf }, label = { Text(tf) })
                }
            }

            if (snapshot != null) {
                val data = snapshot!!
                Text("مخطط السعر • $interval", color = Cyan, fontWeight = FontWeight.Bold)
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        PriceChart(data.candles)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الدعم: ${fmt(data.frames.firstOrNull { it.interval == interval }?.support)}", color = Green, fontSize = 11.sp)
                            Text("المقاومة: ${fmt(data.frames.firstOrNull { it.interval == interval }?.resistance)}", color = Red, fontSize = 11.sp)
                        }
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("قرار المحرك", color = Cyan, fontWeight = FontWeight.Bold)
                        Text(data.signal, color = when (data.signal) { "BUY" -> Green; "SELL" -> Red; else -> Color(0xFFFFC66D) }, fontSize = 27.sp, fontWeight = FontWeight.Black)
                        Text("درجة الثقة الحسابية: ${data.confidence}% • ليست احتمال ربح مضموناً", color = Muted, fontSize = 11.sp)
                        data.entry?.let { Text("منطقة الدخول المرجعية: ${fmt(it)}", color = Color.White, fontSize = 13.sp) }
                        data.stop?.let { Text("وقف الإبطال: ${fmt(it)}", color = Red, fontSize = 13.sp) }
                        data.target1?.let { Text("الهدف الأول: ${fmt(it)}", color = Green, fontSize = 13.sp) }
                        data.target2?.let { Text("الهدف الثاني: ${fmt(it)}", color = Green, fontSize = 13.sp) }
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
            Text("BITCOIN AI NUCLEAR • إصدار التطوير 0.3", color = Cyan, fontSize = 10.sp)
        }
    }
}

@Composable
private fun PriceChart(candles: List<Candle>) {
    Canvas(Modifier.fillMaxWidth().height(190.dp).background(Panel, RoundedCornerShape(8.dp))) {
        val values = candles.takeLast(90)
        if (values.size < 2) return@Canvas
        val min = values.minOf { it.low }
        val max = values.maxOf { it.high }
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val dx = size.width / (values.size - 1)
        for (i in 1 until values.size) {
            val a = values[i - 1].close
            val b = values[i].close
            val y1 = size.height - (((a - min) / range).toFloat() * size.height)
            val y2 = size.height - (((b - min) / range).toFloat() * size.height)
            drawLine(if (b >= a) Green else Red, Offset((i - 1) * dx, y1), Offset(i * dx, y2), strokeWidth = 2.2f, cap = StrokeCap.Round)
        }
    }
}

private fun fmt(value: Double?): String = value?.let { String.format(Locale.US, "%,.2f", it) } ?: "—"
