package com.bitcoinainuclear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF0A1020)
private val Panel = Color(0xFF151F33)
private val Cyan = Color(0xFF54D6E8)
private data class Quote(val price: String, val source: String, val time: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Navy, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
                Dashboard()
            }
        }
    }
}

@Composable
private fun Dashboard() {
    var quote by remember { mutableStateOf<Quote?>(null) }
    var message by remember { mutableStateOf("جارٍ الاتصال بمصادر السوق...") }
    LaunchedEffect(Unit) {
        while (true) {
            val fresh = withContext(Dispatchers.IO) { loadQuote() }
            if (fresh != null) { quote = fresh; message = "" }
            else message = if (quote == null) "تعذر الاتصال. تحقق من الإنترنت." else "تعذر التحديث؛ هذا آخر سعر وصل."
            delay(10_000)
        }
    }
    Surface(Modifier.fillMaxSize(), color = Navy) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("BITCOIN AI NUCLEAR", color = Cyan, fontSize = 23.sp, fontWeight = FontWeight.Black)
            Text("منصة استخبارات وتحليل البيتكوين", color = Color.LightGray)
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("BTC / USDT", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Spacer(Modifier.weight(1f))
                        Text(if (quote != null) "مباشر" else "غير متصل", color = if (quote != null) Color(0xFF55D6A0) else Color(0xFFFFC66D), fontSize = 12.sp)
                    }
                    Text(quote?.let { "$" + it.price } ?: "--", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    if (quote != null) {
                        Text("المصدر: ${quote!!.source}", color = Color(0xFF55D6A0), fontSize = 12.sp)
                        Text("آخر تحديث: ${quote!!.time}", color = Color.LightGray, fontSize = 12.sp)
                    }
                    if (message.isNotEmpty()) Text(message, color = Color.LightGray, fontSize = 12.sp)
                    Text("تحديث تلقائي كل 10 ثوانٍ. السعر للمتابعة فقط.", color = Color.Gray, fontSize = 11.sp)
                }
            }
            Text("محرك التحليل", color = Cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            FeatureCard("هيكل السوق", "اكتشاف القمم والقيعان والاتجاه والقنوات")
            FeatureCard("فيبوناتشي التكيفي", "مستويات التصحيح والامتداد حسب آخر موجة مؤكدة")
            FeatureCard("السيولة وتدفق الأوامر", "دفتر الأوامر والاختراقات الكاذبة عند توفر البيانات")
            FeatureCard("الأنماط والتقلب", "Harmonic patterns وتصنيف أنظمة السوق")
            FeatureCard("التوصيات وإدارة المخاطر", "BUY / SELL / WAIT مع الدخول والإبطال والأهداف والأسباب")
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("حالة التطوير", color = Cyan, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("الإصدار 0.2.0 — سعر BTC مباشر من مصادر عامة. بقية أدوات التحليل قيد التطوير.", color = Color.LightGray, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun loadQuote(): Quote? {
    val sources = listOf(
        Triple("https://api.binance.com/api/v3/ticker/price?symbol=BTCUSDT", "Binance BTC/USDT", false),
        Triple("https://api.coinbase.com/v2/prices/BTC-USD/spot", "Coinbase BTC/USD", true)
    )
    for ((address, name, coinbase) in sources) {
        var c: HttpURLConnection? = null
        try {
            c = (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000
            }
            if (c.responseCode == 200) {
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val raw = if (coinbase) json.getJSONObject("data").getString("amount") else json.getString("price")
                val n = raw.toDoubleOrNull()
                if (n != null && n > 0) return Quote(String.format(Locale.US, "%,.2f", n), name, SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
            }
        } catch (_: Exception) {
        } finally { c?.disconnect() }
    }
    return null
}

@Composable
private fun FeatureCard(title: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Cyan, fontWeight = FontWeight.Bold)
            Text(detail, color = Color.LightGray, fontSize = 13.sp)
        }
    }
}
