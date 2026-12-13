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
            "PushPal Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 220, 110, 260)
            lightColor = Color.parseColor("#2474FF")
        }

        nm.createNotificationChannel(liveBarChannel)
        nm.createNotificationChannel(criticalChannel)
    }

    private fun riskColorInt(risk: String): Int = when (risk) {
        "CRITICAL" -> Color.parseColor("#FF5349")
        "WARNING" -> Color.parseColor("#F59E0B")
        "WATCH" -> Color.parseColor("#2474FF")
        else -> Color.parseColor("#22C55E")
    }

    private fun formatCompactPrice(v: Double): String = when {
        v >= 1000 -> "$${"%,.0f".format(v)}"
        v >= 1 -> "$${"%.2f".format(v)}"
        else -> "$${"%.4f".format(v)}"
    }

    fun buildLiveProgressNotification(
        context: Context,
        snapshot: WalletSnapshot?
    ): Notification {
        val top = snapshot?.mostAtRisk
        val progress = snapshot?.overallProgress ?: 50
        val riskLevel = snapshot?.overallRisk ?: "WATCH"

        val title = when {
            top == null -> "PushPal · Watching"
            top.side == "nft" -> "${top.marketSymbol} · ${"%.2f".format(top.markPriceUsd)} ${top.collateralSymbol}"
            top.side == "spot" -> "${top.marketSymbol} · ${if (top.pnlPct >= 0) "+" else ""}${"%.1f".format(top.pnlPct)}%"
            else -> "${top.marketSymbol} · ${"%.1f".format(top.distanceToLiqPct)}% to liq"
        }

        val body = when {
            top == null -> "Live Solana wallet monitor"
            top.side == "nft" -> "Magic Eden floor · ${formatCompactPrice(top.collateralUsd)}"
            top.side == "spot" -> "${formatCompactPrice(top.markPriceUsd)} · Value ${formatCompactPrice(top.sizeUsd)}"
            else -> "${formatCompactPrice(top.markPriceUsd)} → ${formatCompactPrice(top.liquidationPriceUsd)}"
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
            val actionLabel = if (top.side == "long" || top.side == "short" || top.side == "lending") "Rescue" else "Open"
            val rescuePending = PendingIntent.getActivity(
                context,
                2,
                Intent(Intent.ACTION_VIEW, Uri.parse(top.rescueUrl)),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, actionLabel, rescuePending)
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

        val notif = NotificationCompat.Builder(context, CHANNEL_CRITICAL)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setColor(riskColorInt(alert.severity))
            .setAutoCancel(true)
            .setProgress(100, alert.progressScore.coerceIn(0, 100), false)
            .setGroup("pushpal_alerts_group")
            .setContentIntent(openAppIntent)
            .addAction(0, "Open", rescuePending)
            .build()

        criticalNotifSeq += 1
        nm.notify(criticalNotifSeq, notif)
    }
}
