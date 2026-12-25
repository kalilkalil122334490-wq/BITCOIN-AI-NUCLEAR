package com.bitcoinainuclear

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

object SignalNotifications {
    private const val CHANNEL_ID = "multi_market_trade_signals"
    private const val WORK_NAME = "multi_market_signal_background_check"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "إشعارات فرص الأسواق",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات عند ظهور إشارة BUY أو SELL مؤكدة في الأسواق المفعلة"
                enableVibration(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<BitcoinSignalWorker>(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, snapshot: MarketSnapshot, instrument: MarketInstrument) {
        if (!hasPermission(context)) return
        if (snapshot.signal != "BUY" && snapshot.signal != "SELL") return
        val entry = snapshot.entry?.takeIf { it.isFinite() } ?: return
        val stop = snapshot.stop?.takeIf { it.isFinite() } ?: return
        val target1 = snapshot.target1?.takeIf { it.isFinite() } ?: return
        val target2 = snapshot.target2?.takeIf { it.isFinite() } ?: return
        val target3 = snapshot.target3?.takeIf { it.isFinite() } ?: return
        val ordered = if (snapshot.signal == "BUY") {
            stop < entry && entry < target1 && target1 < target2 && target2 < target3
        } else {
            stop > entry && entry > target1 && target1 > target2 && target2 > target3
        }
        if (!ordered) return
        val risk = kotlin.math.abs(entry - stop)
        val reward = kotlin.math.abs(target2 - entry)
        if (risk <= 0.0 || !risk.isFinite() || !reward.isFinite()) return
        val side = if (snapshot.signal == "BUY") "شراء" else "بيع"
        val title = "إشارة $side مؤكدة — ${instrument.displayName}"
        fun price(value: Double): String =
            String.format(Locale.US, "%,.${instrument.priceDecimals}f", value)

        val sizing = runCatching {
            PriceMathEngine.calculate(entry, stop, target2, instrument.priceDecimals, 100.0, 1.0, instrument.contractUnitsPerLot)
        }.getOrNull()
        val rawLots = sizing?.lots
        val step = instrument.lotStep
        val roundedLots = if (rawLots != null && step != null && step > 0.0)
            kotlin.math.floor(rawLots / step + 1e-9) * step else null
        val body = buildString {
            append("السعر: ").append(instrument.quoteCurrency).append(' ').append(price(snapshot.price))
            append(" • قوة توافق الأدلة: ").append(snapshot.confidence).append("%")
            append("\nالدخول المرجعي: ").append(instrument.quoteCurrency).append(' ').append(price(entry))
            append("\nوقف الخسارة/الإبطال: ").append(instrument.quoteCurrency).append(' ').append(price(stop))
            append("\nالهدف الأول TP1: ").append(instrument.quoteCurrency).append(' ').append(price(target1))
            append("\nالهدف الثاني TP2: ").append(instrument.quoteCurrency).append(' ').append(price(target2))
            append("\nالهدف الثالث/الخروج النهائي TP3: ").append(instrument.quoteCurrency).append(' ').append(price(target3))
            append("\nالعائد إلى المخاطرة حتى TP2: 1:").append(String.format(Locale.US, "%.2f", reward / risk))
            append("\nرصيد التحليل الافتراضي: 100 USD • المخاطرة: ").append(String.format(Locale.US, "%.2f", sizing?.riskCash ?: 1.0)).append(" USD")
            if (roundedLots != null && (instrument.minLot == null || roundedLots >= instrument.minLot)) {
                append("\nحجم اللوت الاسترشادي: ").append(String.format(Locale.US, "%.2f", roundedLots.coerceAtMost(instrument.maxLot ?: roundedLots)))
            } else {
                append("\nحجم اللوت: أقل من الحد الأدنى أو غير محدد؛ لا تعتمد كمية تنفيذ.")
            }
            append("\nالصلاحية المرجعية: 60 دقيقة • الإطار: 15m")
            append("\nالخطة: تخفيف جزئي عند TP1 وTP2 وإغلاق المتبقي عند TP3 أو وقف الخسارة.")
            append("\nوقت الإشارة (تركيا): ").append(snapshot.updated)
            append("\nالمصدر: ").append(snapshot.source)
            append("\nهذه توصية متابعة فقط وليست أمراً لدى الوسيط.")
            append("\nافحص الشارت وإدارة المخاطر قبل أي قرار.")
        }

        val openApp = PendingIntent.getActivity(
            context,
            instrument.symbol.hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body.replace("\n", " • "))
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setPriority(Notification.PRIORITY_HIGH)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notificationId = 4100 + (instrument.symbol.hashCode() and 0x7fffffff) % 1000
        manager.notify(notificationId, notification)
    }
}

class BitcoinSignalWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val preferences = applicationContext.getSharedPreferences("signal_notifications", Context.MODE_PRIVATE)
        var hadTransientFailure = false

        for (instrument in MarketCatalog.instruments) {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    if (instrument.symbol == "BTCUSDT") {
                        MarketEngine.load("15m", TradeJournalStore.recentStopLossStreak(applicationContext, instrument.symbol))
                    } else {
                        MarketEngine.loadExternal(instrument, "15m", TradeJournalStore.recentStopLossStreak(applicationContext, instrument.symbol))
                    }
                }
                TradeJournalStore.recordSignal(applicationContext, snapshot, instrument, "15m")
                TradeJournalStore.evaluateOutcome(applicationContext, instrument, snapshot.price)
                val key = "last_signal_${instrument.symbol}"
                val previous = preferences.getString(key, "WAIT") ?: "WAIT"
                if ((snapshot.signal == "BUY" || snapshot.signal == "SELL") && snapshot.signal != previous) {
                    SignalNotifications.show(applicationContext, snapshot, instrument)
                }
                preferences.edit().putString(key, snapshot.signal).apply()
            } catch (_: Exception) {
                // A closed or stale market must not erase the last known signal state.
                hadTransientFailure = true
            }
        }
        return if (hadTransientFailure) Result.retry() else Result.success()
    }
}
