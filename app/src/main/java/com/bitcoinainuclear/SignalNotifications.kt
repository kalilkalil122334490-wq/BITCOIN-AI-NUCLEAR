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
import java.util.concurrent.TimeUnit

object SignalNotifications {
    private const val CHANNEL_ID = "bitcoin_trade_signals"
    private const val WORK_NAME = "bitcoin_signal_background_check"
    private const val NOTIFICATION_ID = 4107

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "إشعارات فرص البيتكوين",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات عند ظهور إشارة BUY أو SELL مؤكدة"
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
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun hasPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun show(context: Context, snapshot: MarketSnapshot) {
        if (!hasPermission(context)) return

        val side = if (snapshot.signal == "BUY") "شراء" else "بيع"
        val title = "إشارة $side مؤكدة — BTC/USDT"
        val body = buildString {
            append("السعر: $").append(String.format(java.util.Locale.US, "%,.2f", snapshot.price))
            append(" • قوة توافق الأدلة: ").append(snapshot.confidence).append("%")
            snapshot.entry?.let { append("\nالدخول المرجعي: $").append(String.format(java.util.Locale.US, "%,.2f", it)) }
            snapshot.stop?.let { append("\nوقف الإبطال: $").append(String.format(java.util.Locale.US, "%,.2f", it)) }
            snapshot.target1?.let { append("\nالهدف الأول: $").append(String.format(java.util.Locale.US, "%,.2f", it)) }
            append("\nافحص الشارت وإدارة المخاطر قبل أي قرار.")
        }

        val openApp = PendingIntent.getActivity(
            context,
            0,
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
        manager.notify(NOTIFICATION_ID, notification)
    }
}

class BitcoinSignalWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!SignalNotifications.hasPermission(applicationContext)) return Result.success()

        return try {
            val snapshot = withContext(Dispatchers.IO) {
                MarketEngine.load("15m")
            }
            val preferences = applicationContext.getSharedPreferences("signal_notifications", Context.MODE_PRIVATE)
            val previous = preferences.getString("last_signal", "WAIT") ?: "WAIT"

            if (snapshot.signal == "BUY" || snapshot.signal == "SELL") {
                if (snapshot.signal != previous) {
                    SignalNotifications.show(applicationContext, snapshot)
                }
            }
            preferences.edit().putString("last_signal", snapshot.signal).apply()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
