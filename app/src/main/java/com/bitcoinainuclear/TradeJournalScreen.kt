package com.bitcoinainuclear

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
fun TradeJournalScreen(store: TradeJournalStore, onBack: () -> Unit) {
    var plans by remember { mutableStateOf(store.plans()) }
    var events by remember { mutableStateOf(store.events()) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(store) { while (true) { delay(3_000); plans = store.plans(); events = store.events() } }
    LaunchedEffect(Unit) { while (true) { delay(1_000); nowMillis = System.currentTimeMillis() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("الصفقات والتوصيات", color = Color(0xFF54D6E8), fontSize = 21.sp, fontWeight = FontWeight.Black)
            TextButton(onClick = onBack) { Text("العودة للتحليل") }
        }
        Text("كل سوق مستقل • سجل محفوظ على الهاتف • متابعة توصيات وليست أوامر منفذة لدى الوسيط", color = Color(0xFF9BAAC1), fontSize = 11.sp)
        val active = plans.filter { it.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2) }
        val pending = plans.filter { it.status == TradeStatus.PENDING }
        val history = plans.filter { it.status !in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2, TradeStatus.PENDING) }
        section("التوصيات المباشرة", active, nowMillis, showWaitForEmptyMarkets = true)
        section("التوصيات المعلقة", pending, nowMillis, showWaitForEmptyMarkets = true)
        section("السجل السابق", history, nowMillis)
        Text("آخر أحداث الصفقات", color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
        if (events.isEmpty()) Text("لا توجد أحداث مسجلة بعد.", color = Color(0xFF9BAAC1), fontSize = 12.sp)
        events.takeLast(30).asReversed().forEach { event ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F33))) {
                Column(Modifier.fillMaxWidth().padding(10.dp)) {
                    Text("${event.market} • ${event.status.name}", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(event.message, color = Color(0xFF9BAAC1), fontSize = 12.sp)
                }
            }
        }
        Button(onClick = { plans = store.plans(); events = store.events() }, modifier = Modifier.fillMaxWidth()) { Text("تحديث السجل") }
    }
}

@Composable
private fun section(
    title: String,
    items: List<TradePlan>,
    nowMillis: Long,
    showWaitForEmptyMarkets: Boolean = false
) {
    Text(title, color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
    if (showWaitForEmptyMarkets) {
        MarketCatalog.instruments.forEach { instrument ->
            val marketItems = items.filter { it.market == instrument.symbol }.sortedByDescending { it.createdAtMillis }
            Text(instrument.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (marketItems.isEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F33))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text("WAIT", color = Color(0xFFFFC66D), fontWeight = FontWeight.Bold)
                        Text("لا توجد خطة ${if (title.contains("معلقة")) "معلقة" else "مباشرة"} صالحة حالياً لهذا السوق.", color = Color(0xFF9BAAC1), fontSize = 11.sp)
                    }
                }
            } else marketItems.forEach { planCard(it, nowMillis) }
        }
    } else if (items.isEmpty()) {
        Text("لا توجد صفقات سابقة مسجلة.", color = Color(0xFF9BAAC1), fontSize = 12.sp)
    } else {
        items.sortedByDescending { it.createdAtMillis }.forEach { planCard(it, nowMillis) }
    }
}

@Composable
private fun planCard(plan: TradePlan, nowMillis: Long) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F33))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${plan.market} • ${plan.side.name} • ${plan.status.name}", color = if (plan.side == TradeSide.BUY) Color(0xFF55D6A0) else Color(0xFFFF6B75), fontWeight = FontWeight.Bold)
            Text("الدخول: ${price(plan.entry)}  |  الوقف: ${price(plan.stop)}", color = Color.White, fontSize = 12.sp)
            Text("TP1: ${price(plan.target1)}  |  TP2: ${price(plan.target2)}  |  TP3: ${price(plan.target3)}", color = Color(0xFF55D6A0), fontSize = 12.sp)
            Text("وقت الإشارة: ${turkeyTime(plan.createdAtMillis)} • الانتهاء: ${turkeyTime(plan.expiresAtMillis)}", color = Color(0xFF9BAAC1), fontSize = 10.sp)
            if (plan.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2, TradeStatus.PENDING))
                Text("الوقت المتبقي: ${countdown(plan.expiresAtMillis - nowMillis)}", color = Color(0xFFFFC66D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            if (plan.notes.isNotEmpty()) Text(plan.notes.take(3).joinToString(" • "), color = Color.LightGray, fontSize = 10.sp)
            Text("حجم العقد غير معروض دون مواصفات موثقة للوسيط.", color = Color(0xFFFFC66D), fontSize = 10.sp)
        }
    }
}

private fun price(value: Double): String = String.format(Locale.US, "%,.2f", value)
private fun turkeyTime(value: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("Europe/Istanbul") }.format(Date(value))

private fun countdown(value: Long): String {
    val seconds = (value / 1000L).coerceAtLeast(0L)
    val days = seconds / 86400L
    val hours = (seconds % 86400L) / 3600L
    val minutes = (seconds % 3600L) / 60L
    val rest = seconds % 60L
    return if (days > 0) "${days}ي ${hours}س ${minutes}د" else String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, rest)
}
