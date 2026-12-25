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

    fun showTradeEvent(context: Context, event: TradeEvent, plan: TradePlan) {
        if (!hasPermission(context)) return
        val title = when (event.status) {
            TradeStatus.TARGET_1 -> "تحقق الهدف الأول — ${event.market}"
            TradeStatus.TARGET_2 -> "تحقق الهدف الثاني — ${event.market}"
            TradeStatus.CLOSED_TARGET_3 -> "إغلاق على الهدف الثالث — ${event.market}"
            TradeStatus.CLOSED_STOP -> "تنبيه وقف الخسارة — ${event.market}"
            TradeStatus.EXPIRED -> "انتهت صلاحية الصفقة — ${event.market}"
            TradeStatus.INVALIDATED, TradeStatus.CANCELLED -> "إلغاء فرصة — ${event.market}"
            TradeStatus.ACTIVE -> "تفعيل صفقة — ${event.market}"
            TradeStatus.PENDING -> "فرصة معلقة — ${event.market}"
        }
        val body = "${event.message} • ${plan.side.name} • دخول ${plan.entry} • وقف ${plan.stop} • TP1 ${plan.target1} • TP2 ${plan.target2} • TP3 ${plan.target3}"
        val openApp = PendingIntent.getActivity(
            context, plan.id.hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(5000 + (plan.id + event.status.name).hashCode().and(0x7fffffff) % 10000, notification)
    }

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

        val body = buildString {
            append("السعر: ").append(instrument.quoteCurrency).append(' ').append(price(snapshot.price))
            append(" • قوة توافق الأدلة: ").append(snapshot.confidence).append("%")
            append("\nالدخول المرجعي: ").append(instrument.quoteCurrency).append(' ').append(price(entry))
            append("\nوقف الخسارة/الإبطال: ").append(instrument.quoteCurrency).append(' ').append(price(stop))
            append("\nالهدف الأول TP1: ").append(instrument.quoteCurrency).append(' ').append(price(target1))
            append("\nالهدف الثاني TP2: ").append(instrument.quoteCurrency).append(' ').append(price(target2))
            append("\nالهدف الثالث/الخروج النهائي TP3: ").append(instrument.quoteCurrency).append(' ').append(price(target3))
            append("\nالعائد إلى المخاطرة حتى TP2: 1:").append(String.format(Locale.US, "%.2f", reward / risk))
            append("\nالخطة: تخفيف جزئي عند TP1 وTP2 وإغلاق المتبقي عند TP3 أو وقف الخسارة.")
            append("\nوقت الإشارة (تركيا): ").append(snapshot.updated)
            append("\nالمصدر: ").append(snapshot.source)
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
        if (!SignalNotifications.hasPermission(applicationContext)) return Result.success()
        val preferences = applicationContext.getSharedPreferences("signal_notifications", Context.MODE_PRIVATE)
        var hadTransientFailure = false

        for (instrument in MarketCatalog.instruments) {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    if (instrument.symbol == "BTCUSDT") {
                        MarketEngine.load("15m")
                    } else {
                        MarketEngine.loadExternal(instrument, "15m")
                    }
                }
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
