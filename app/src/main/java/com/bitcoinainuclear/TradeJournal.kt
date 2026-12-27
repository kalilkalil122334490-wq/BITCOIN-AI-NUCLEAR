package com.bitcoinainuclear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TradeJournalEntry(
    val market: String, val signal: String,
    val entry: Double, val stop: Double,
    val target1: Double, val target2: Double, val target3: Double,
    val timestampMillis: Long, val validityMinutes: Int, val timeframe: String, val outcome: String
)

object TradeJournalStore {
    private const val PREFS = "nuclear_trade_journal"
    private const val ENTRIES = "entries"

    fun load(context: Context): List<TradeJournalEntry> {
        val array = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ENTRIES, "[]") ?: "[]")
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val market = item.optString("market")
                val signal = item.optString("signal")
                val prices = listOf("entry", "stop", "target1", "target2", "target3").map {
                    item.optDouble(it, Double.NaN)
                }
                val timestamp = item.optLong("timestamp", 0L)
                if (market.isNotBlank() && signal in listOf("BUY", "SELL") &&
                    prices.all { it.isFinite() && it > 0.0 } && timestamp > 0L
                ) add(TradeJournalEntry(market, signal, prices[0], prices[1], prices[2], prices[3],
                    prices[4], timestamp, item.optInt("validityMinutes", 60), item.optString("timeframe", "15m"), item.optString("outcome", "OPEN")))
            }
        }
    }

    fun recentStopLossStreak(context: Context, market: String): Int {
        var streak = 0
        for (item in load(context).filter { it.market == market }.asReversed()) {
            if (item.outcome == "STOP_HIT") streak++ else break
        }
        return streak.coerceAtMost(3)
    }

    fun recordSignal(context: Context, snapshot: MarketSnapshot, instrument: MarketInstrument, timeframe: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastKey = "last_signal_${instrument.symbol}"
        val previous = prefs.getString(lastKey, "WAIT") ?: "WAIT"
        if (snapshot.signal != "BUY" && snapshot.signal != "SELL") {
            prefs.edit().putString(lastKey, "WAIT").apply()
            return
        }
        if (snapshot.signal == previous) return
        val entry = snapshot.entry ?: return
        val stop = snapshot.stop ?: return
        val t1 = snapshot.target1 ?: return
        val t2 = snapshot.target2 ?: return
        val t3 = snapshot.target3 ?: return
        val ordered = if (snapshot.signal == "BUY") stop < entry && entry < t1 && t1 < t2 && t2 < t3
            else stop > entry && entry > t1 && t1 > t2 && t2 > t3
        if (!ordered) return
        val array = JSONArray(prefs.getString(ENTRIES, "[]") ?: "[]")
        array.put(JSONObject().put("market", instrument.symbol).put("signal", snapshot.signal)
            .put("entry", entry).put("stop", stop).put("target1", t1).put("target2", t2).put("target3", t3)
            .put("timestamp", System.currentTimeMillis()).put("validityMinutes", validityMinutes(timeframe))
            .put("timeframe", timeframe).put("outcome", "OPEN"))
        val trimmed = JSONArray()
        for (i in (array.length() - 100).coerceAtLeast(0) until array.length()) trimmed.put(array.getJSONObject(i))
        prefs.edit().putString(ENTRIES, trimmed.toString()).putString(lastKey, snapshot.signal).apply()
    }

    fun evaluateOutcome(context: Context, instrument: MarketInstrument, currentPrice: Double) {
        if (!currentPrice.isFinite() || currentPrice <= 0.0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val array = JSONArray(prefs.getString(ENTRIES, "[]") ?: "[]")
        val now = System.currentTimeMillis()
        var changed = false
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("market") != instrument.symbol) continue
            val outcome = item.optString("outcome", "OPEN")
            if (outcome !in listOf("OPEN", "TP1_HIT", "TP2_HIT")) continue
            val signal = item.optString("signal")
            val stop = item.optDouble("stop", Double.NaN)
            val t1 = item.optDouble("target1", Double.NaN)
            val t2 = item.optDouble("target2", Double.NaN)
            val t3 = item.optDouble("target3", Double.NaN)
            val timestamp = item.optLong("timestamp", 0L)
            val expiry = timestamp + item.optInt("validityMinutes", 60) * 60_000L
            val next = when {
                now >= expiry && outcome == "TP2_HIT" -> "EXPIRED_AFTER_TP2"
                now >= expiry && outcome == "TP1_HIT" -> "EXPIRED_AFTER_TP1"
                now >= expiry -> "EXPIRED"
                signal == "BUY" && currentPrice <= stop -> "STOP_HIT"
                signal == "SELL" && currentPrice >= stop -> "STOP_HIT"
                signal == "BUY" && currentPrice >= t3 -> "TP3_HIT"
                signal == "SELL" && currentPrice <= t3 -> "TP3_HIT"
                signal == "BUY" && currentPrice >= t2 -> "TP2_HIT"
                signal == "SELL" && currentPrice <= t2 -> "TP2_HIT"
                signal == "BUY" && currentPrice >= t1 -> "TP1_HIT"
                signal == "SELL" && currentPrice <= t1 -> "TP1_HIT"
                else -> outcome
            }
            if (next != outcome) {
                item.put("outcome", next).put("outcomeUpdated", now)
                changed = true
            }
        }
        if (changed) prefs.edit().putString(ENTRIES, array.toString()).apply()
    }
}

fun validityMinutes(timeframe: String): Int = when (timeframe) {
    "1m" -> 15; "5m" -> 30; "15m" -> 60; "30m" -> 120
    "1h" -> 240; "4h" -> 480; "1d" -> 1440; else -> 60
}

@Composable
fun TradeRecommendationsDialog(
    show: Boolean,
    snapshots: Map<String, MarketSnapshot>,
    capturedAt: Map<String, Long>,
    errors: Map<String, String>,
    journal: List<TradeJournalEntry>,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit
) {
    if (!show) return
    var now by remember(show) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(show) {
        while (show) { now = System.currentTimeMillis(); delay(1_000) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الصفقات والتوصيات", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("التوصيات المباشرة", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
                MarketCatalog.instruments.forEach { instrument ->
                    val snapshot = snapshots[instrument.symbol]
                    val captured = capturedAt[instrument.symbol] ?: 0L
                    val updateError = errors[instrument.symbol]
                    val minutes = validityMinutes("15m")
                    val remaining = (captured + minutes * 60_000L - now).coerceAtLeast(0L)
                    val complete = snapshot != null && snapshot.signal in listOf("BUY", "SELL") &&
                        snapshot.entry != null && snapshot.stop != null && snapshot.target1 != null &&
                        snapshot.target2 != null && snapshot.target3 != null
                    // Never keep an old signal actionable after its latest refresh has failed.
                    val active = complete && remaining > 0L && updateError == null
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F33)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(instrument.displayName, color = Color.White, fontWeight = FontWeight.Bold)
                            Text(if (active) snapshot!!.signal else "WAIT",
                                color = if (active && snapshot!!.signal == "BUY") Color(0xFF55D6A0)
                                else if (active) Color(0xFFFF6B75) else Color(0xFFFFC66D),
                                fontWeight = FontWeight.Black, fontSize = 19.sp)
                            if (active) {
                                val s = snapshot!!
                                fun p(value: Double?) = value?.let {
                                    String.format(Locale.US, "%.${instrument.priceDecimals}f", it)
                                } ?: "—"
                                Text("الدخول: ${p(s.entry)} • الوقف: ${p(s.stop)}", color = Color.White, fontSize = 11.sp)
                                Text("TP1: ${p(s.target1)} • TP2: ${p(s.target2)} • TP3: ${p(s.target3)}", color = Color(0xFF55D6A0), fontSize = 11.sp)
                                Text("وقت الإشارة: ${turkeyTime(captured)} • الصلاحية: ${minutes} دقيقة", color = Color.LightGray, fontSize = 10.sp)
                                val sizing = runCatching {
                                    PriceMathEngine.calculate(s.entry!!, s.stop!!, s.target2, instrument.priceDecimals, 100.0, 1.0, instrument.contractUnitsPerLot)
                                }.getOrNull()
                                val rawLots = sizing?.lots
                                val step = instrument.lotStep
                                val roundedLots = if (rawLots != null && step != null && step > 0.0) kotlin.math.floor(rawLots / step + 1e-9) * step else null
                                Text("المخاطرة النقدية المرجعية: ${String.format(Locale.US, "%.2f", sizing?.riskCash ?: 1.0)} من رصيد 100 USD",
                                    color = Color(0xFF54D6E8), fontSize = 10.sp)
                                when {
                                    roundedLots == null -> Text("حجم العقد غير محدد.", color = Color(0xFF9BAAC1), fontSize = 10.sp)
                                    instrument.minLot != null && roundedLots < instrument.minLot ->
                                        Text("الحجم أقل من الحد الأدنى ${instrument.minLot} lot؛ لا تعتمد كمية تنفيذ.", color = Color(0xFFFFC66D), fontSize = 10.sp)
                                    else -> Text("حجم اللوت الاسترشادي: ${String.format(Locale.US, "%.2f", roundedLots.coerceAtMost(instrument.maxLot ?: roundedLots))}",
                                        color = Color(0xFF54D6E8), fontSize = 10.sp)
                                }
                                Text("الوقت المتبقي: ${remaining / 60_000L}:${String.format(Locale.US, "%02d", (remaining % 60_000L) / 1_000L)}",
                                    color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            } else {
                                val reason = when {
                                    updateError != null -> "تعذر تحديث هذا السوق: $updateError"
                                    snapshot == null -> "بانتظار أول تحميل لبيانات السوق الحية."
                                    complete && remaining <= 0L -> "انتهت صلاحية الخطة؛ لا تعرض كتوصية مباشرة."
                                    else -> "لا توجد خطة مباشرة صالحة حالياً لهذا السوق."
                                }
                                Text(reason, color = if (updateError != null) Color(0xFFFFC66D) else Color(0xFF9BAAC1), fontSize = 11.sp)
                                if (snapshot != null && updateError != null) {
                                    Text("آخر تحليل محفوظ: ${snapshot.updated} — موقوف مؤقتاً حتى نجاح التحديث.", color = Color(0xFF9BAAC1), fontSize = 10.sp)
                                }
                                if (snapshot != null && snapshot.signal == "WAIT" && updateError == null) {
                                    snapshot.reasons.take(3).forEach { Text("• $it", color = Color(0xFF9BAAC1), fontSize = 10.sp) }
                                    snapshot.warnings.take(2).forEach { Text("تنبيه: $it", color = Color(0xFFFFC66D), fontSize = 10.sp) }
                                }
                            }
                        }
                    }
                }
                Divider(color = Color(0xFF52627A))
                Text("التوصيات المعلقة", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
                MarketCatalog.instruments.forEach { instrument ->
                    Text("${instrument.displayName}: WAIT — لا توجد خطة معلقة صالحة حالياً.", color = Color(0xFF9BAAC1), fontSize = 11.sp)
                }
                Divider(color = Color(0xFF52627A))
                Text("السجل السابق — محفوظ على الهاتف", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
                if (journal.isEmpty()) Text("لا توجد صفقات سابقة مسجلة.", color = Color(0xFF9BAAC1), fontSize = 11.sp)
                else journal.takeLast(20).asReversed().forEach { item ->
                    val name = MarketCatalog.find(item.market)?.displayName ?: item.market
                    Text("${name} • ${item.signal} • ${turkeyTime(item.timestampMillis)}", color = Color.White, fontSize = 11.sp)
                    Text("دخول ${price(item.entry)} • وقف ${price(item.stop)} • TP1 ${price(item.target1)} • TP2 ${price(item.target2)} • TP3 ${price(item.target3)}",
                        color = Color(0xFF9BAAC1), fontSize = 10.sp)
                    Text("نتيجة المتابعة السعرية: ${outcomeLabel(item.outcome)}", color = Color(0xFFFFC66D), fontSize = 10.sp)
                }
                Divider(color = Color(0xFF52627A))
                Text("آخر أحداث الصفقات", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
                if (journal.isEmpty()) Text("لا توجد أحداث مسجلة بعد.", color = Color(0xFF9BAAC1), fontSize = 11.sp)
                else journal.takeLast(5).asReversed().forEach {
                    Text("${it.market} • ${it.signal} • ${outcomeLabel(it.outcome)} • ${turkeyTime(it.timestampMillis)}", color = Color.LightGray, fontSize = 10.sp)
                }
                Text("هذه توصيات متابعة فقط؛ لا تُرسل أوامر إلى الوسيط.", color = Color(0xFFFFC66D), fontSize = 10.sp)
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("العودة للتحليل") } },
        dismissButton = { TextButton(onClick = onRefresh) { Text("تحديث السجل") } }
    )
}

private fun turkeyTime(timestamp: Long): String =
    SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("Europe/Istanbul")
    }.format(Date(timestamp))

private fun price(value: Double): String = String.format(Locale.US, "%.2f", value)


private fun outcomeLabel(value: String): String = when (value) {
    "TP1_HIT" -> "تحقق الهدف الأول سعرياً"
    "TP2_HIT" -> "تحقق الهدف الثاني سعرياً"
    "TP3_HIT" -> "تحقق الهدف الثالث سعرياً"
    "STOP_HIT" -> "وصل السعر إلى وقف الإبطال"
    "EXPIRED" -> "انتهت صلاحية الإشارة"
    "EXPIRED_AFTER_TP1" -> "انتهت الصلاحية بعد تحقق الهدف الأول"
    "EXPIRED_AFTER_TP2" -> "انتهت الصلاحية بعد تحقق الهدف الثاني"
    else -> "قيد المتابعة"
}
