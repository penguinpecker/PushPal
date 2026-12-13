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
    const val CHANNEL_LIVE_BAR = "pushpal_live_bar"
    const val CHANNEL_CRITICAL = "pushpal_alerts"
    const val NOTIF_ID_LIVE_BAR = 1001
    private var criticalNotifSeq = 2000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val liveBarChannel = NotificationChannel(
            CHANNEL_LIVE_BAR,
            "Live Position Bar",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }

        val criticalChannel = NotificationChannel(
            CHANNEL_CRITICAL,
            "Liquidation Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 260, 120, 340)
            lightColor = Color.parseColor("#FB7185")
        }

        nm.createNotificationChannel(liveBarChannel)
        nm.createNotificationChannel(criticalChannel)
    }

    private fun riskColorInt(risk: String): Int = when (risk) {
        "CRITICAL" -> Color.parseColor("#FB7185")
        "WARNING" -> Color.parseColor("#FBBF24")
        "WATCH" -> Color.parseColor("#A1A1AA")
        else -> Color.parseColor("#34D399")
    }

    fun formatCompactPrice(v: Double): String = when {
        v >= 1000 -> "$${"%,.0f".format(v)}"
        v >= 1 -> "$${"%.2f".format(v)}"
        else -> "$${"%.4f".format(v)}"
    }

    fun buildLiveProgressNotification(
        context: Context,
        snapshot: WalletSnapshot?
    ): Notification {
        val top = snapshot?.positions?.firstOrNull()
        val progress = snapshot?.overallProgress ?: 50
        val riskLevel = snapshot?.overallRisk ?: "WATCH"

        val title = if (top != null) {
            "${top.marketSymbol} · ${"%.1f".format(top.distanceToLiqPct)}% to liq"
        } else {
            "PushPal · Watching"
        }

        val body = if (top != null) {
            "${formatCompactPrice(top.markPriceUsd)} → ${formatCompactPrice(top.liquidationPriceUsd)} · ${"%.1f".format(top.sigmaToLiq)}σ"
        } else {
            "Connecting to Solana positions"
        }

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

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_BAR)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setContentTitle(title)
            .setContentText(body)
            .setColor(riskColorInt(riskLevel))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setGroup("pushpal_live_bar_group")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (top != null && top.rescueUrl.isNotBlank()) {
            val rescuePending = PendingIntent.getActivity(
                context,
                2,
                Intent(Intent.ACTION_VIEW, Uri.parse(top.rescueUrl)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Rescue", rescuePending)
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

        val cleanTitle = alert.title
            .replace("LIQUIDATION ALERT · ", "Alert · ")
            .replace("LIQUIDATION IMMINENT · ", "Liq Near · ")
            .replace("Margin Warning · ", "Warning · ")

        val notif = NotificationCompat.Builder(context, CHANNEL_CRITICAL)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setContentTitle(cleanTitle)
            .setContentText("${"%.1f".format(alert.distanceToLiqPct)}% to liquidation")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setColor(riskColorInt(alert.severity))
            .setAutoCancel(true)
            .setProgress(100, alert.progressScore.coerceIn(0, 100), false)
            .setGroup("pushpal_alerts_group")
            .setContentIntent(openAppIntent)
            .addAction(0, "Rescue", rescuePending)
            .build()

        criticalNotifSeq += 1
        nm.notify(criticalNotifSeq, notif)
    }
}
