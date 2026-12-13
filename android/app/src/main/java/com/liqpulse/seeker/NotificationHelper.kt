package com.liqpulse.seeker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat

object NotificationHelper {
    const val CHANNEL_LIVE_BAR = "liqpulse_live_bar"
    const val CHANNEL_CRITICAL = "liqpulse_critical_alerts"
    const val NOTIF_ID_LIVE_BAR = 1001
    private var criticalNotifSeq = 2000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val liveBarChannel = NotificationChannel(
            CHANNEL_LIVE_BAR,
            "Live Position Progress Bar",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent Solana Kamino & Perps liquidation distance bar"
            setShowBadge(false)
        }

        val criticalChannel = NotificationChannel(
            CHANNEL_CRITICAL,
            "Liquidation & Whale Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority warnings when a position approaches liquidation"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 400)
            lightColor = Color.parseColor("#F43F5E")
        }

        nm.createNotificationChannel(liveBarChannel)
        nm.createNotificationChannel(criticalChannel)
    }

    private fun riskColorInt(risk: String): Int = when (risk) {
        "CRITICAL" -> Color.parseColor("#F43F5E")
        "WARNING" -> Color.parseColor("#F59E0B")
        "WATCH" -> Color.parseColor("#94A3B8")
        else -> Color.parseColor("#10B981")
    }

    fun buildLiveProgressNotification(
        context: Context,
        title: String,
        body: String,
        progress: Int,
        riskLevel: String,
        rescueUrl: String?
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, LiqPulseMonitorService::class.java).apply {
                action = LiqPulseMonitorService.ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val compactTitle = title
            .replace("CRITICAL · ", "")
            .replace("WARNING · ", "")
            .replace("LIQUIDATION ALERT · ", "Liq Alert · ")
            .replace("LIQUIDATION IMMINENT · ", "Liq Imminent · ")

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_BAR)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setContentTitle(compactTitle)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setColor(riskColorInt(riskLevel))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (!rescueUrl.isNullOrBlank()) {
            val rescuePending = PendingIntent.getActivity(
                context,
                2,
                Intent(Intent.ACTION_VIEW, Uri.parse(rescueUrl)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "1-Tap Rescue", rescuePending)
        }

        builder.addAction(0, "Pause", stopIntent)
        return builder.build()
    }

    fun showCriticalAlert(context: Context, alert: LiquidationAlert) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openAppIntent = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rescuePending = PendingIntent.getActivity(
            context,
            11,
            Intent(Intent.ACTION_VIEW, Uri.parse(alert.rescueUrl)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val compactAlertTitle = alert.title
            .replace("LIQUIDATION ALERT · ", "Liq Alert · ")
            .replace("LIQUIDATION IMMINENT · ", "Liq Imminent · ")

        val notif = NotificationCompat.Builder(context, CHANNEL_CRITICAL)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setContentTitle(compactAlertTitle)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setColor(riskColorInt(alert.severity))
            .setAutoCancel(true)
            .setProgress(100, alert.progressScore.coerceIn(0, 100), false)
            .setContentIntent(openAppIntent)
            .addAction(0, "Rescue Now", rescuePending)
            .build()

        criticalNotifSeq += 1
        nm.notify(criticalNotifSeq, notif)
    }
}
