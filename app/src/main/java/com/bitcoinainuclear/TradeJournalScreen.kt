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
    LaunchedEffect(store) { while (true) { delay(3_000); plans = store.plans(); events = store.events() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("الصفقات والتوصيات", color = Color(0xFF54D6E8), fontSize = 21.sp, fontWeight = FontWeight.Black)
            TextButton(onClick = onBack) { Text("العودة للتحليل") }
        }
        Text("كل سوق مستقل • سجل محفوظ على الهاتف", color = Color(0xFF9BAAC1), fontSize = 12.sp)
        val active = plans.filter { it.status in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2) }
        val pending = plans.filter { it.status == TradeStatus.PENDING }
        val history = plans.filter { it.status !in setOf(TradeStatus.ACTIVE, TradeStatus.TARGET_1, TradeStatus.TARGET_2, TradeStatus.PENDING) }
        section("التوصيات المباشرة (${active.size})", active)
        section("التوصيات المعلقة (${pending.size})", pending)
        section("السجل السابق (${history.size})", history)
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
private fun section(title: String, items: List<TradePlan>) {
    Text(title, color = Color(0xFF54D6E8), fontWeight = FontWeight.Bold)
    if (items.isEmpty()) Text("لا توجد توصيات في هذا القسم حالياً.", color = Color(0xFF9BAAC1), fontSize = 12.sp)
    else items.sortedByDescending { it.createdAtMillis }.forEach { plan ->
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151F33))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${plan.market} • ${plan.side.name} • ${plan.status.name}", color = if (plan.side == TradeSide.BUY) Color(0xFF55D6A0) else Color(0xFFFF6B75), fontWeight = FontWeight.Bold)
                Text("الدخول: ${price(plan.entry)}  |  الوقف: ${price(plan.stop)}", color = Color.White, fontSize = 12.sp)
                Text("TP1: ${price(plan.target1)}  |  TP2: ${price(plan.target2)}  |  TP3: ${price(plan.target3)}", color = Color(0xFF55D6A0), fontSize = 12.sp)
                Text("وقت الإنشاء: ${turkeyTime(plan.createdAtMillis)} • الصلاحية: ${turkeyTime(plan.expiresAtMillis)}", color = Color(0xFF9BAAC1), fontSize = 10.sp)
                if (plan.notes.isNotEmpty()) Text(plan.notes.take(3).joinToString(" • "), color = Color.LightGray, fontSize = 10.sp)
            }
        }
    }
}

private fun price(value: Double): String = String.format(Locale.US, "%,.2f", value)
private fun turkeyTime(value: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("Europe/Istanbul") }.format(Date(value))
