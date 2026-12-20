package com.bitcoinainuclear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Navy = Color(0xFF0A1020)
private val Panel = Color(0xFF151F33)
private val Cyan = Color(0xFF54D6E8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Cyan,
                background = Navy,
                surface = Panel,
                onBackground = Color.White,
                onSurface = Color.White
            )) {
                Dashboard()
            }
        }
    }
}

@Composable
private fun Dashboard() {
    Surface(modifier = Modifier.fillMaxSize(), color = Navy) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("BITCOIN AI NUCLEAR", color = Cyan, fontSize = 23.sp, fontWeight = FontWeight.Black)
            Text("منصة استخبارات وتحليل البيتكوين", color = Color.LightGray, fontSize = 14.sp)
            Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("BTC / USDT", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Spacer(Modifier.weight(1f))
                        Text("غير متصل", color = Color(0xFFFFC66D), fontSize = 12.sp)
                    }
                    Text("لا توجد بيانات سوق مباشرة حالياً", color = Color.LightGray)
                    Text("لن نعرض سعراً أو إشارة وهمية. سيتم تفعيل التحليل بعد ربط مصدر البيانات.", color = Color.Gray, fontSize = 12.sp)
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
                    Text("الإصدار التأسيسي 0.1.0 — واجهة أولية فقط. لا يتم إرسال أوامر تداول.", color = Color.LightGray, fontSize = 13.sp)
                }
            }
        }
    }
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
