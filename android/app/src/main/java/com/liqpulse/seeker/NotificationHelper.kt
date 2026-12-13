package com.liqpulse.seeker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.concurrent.ConcurrentHashMap

object NotificationHelper {
    const val CHANNEL_LIVE_BAR = "pushpal_live_bar"
    const val CHANNEL_CRITICAL = "pushpal_alerts"
    const val NOTIF_ID_LIVE_BAR = 1001

    @Volatile
    private var cachedBrandLogo: Bitmap? = null

    // Tracks last delivered (severity, distanceToLiqPct) per positionId so identical alerts never spam
    private val deliveredAlertState = ConcurrentHashMap<String, Pair<String, Double>>()

    private fun getRoundedBrandLogo(context: Context): Bitmap? {
        cachedBrandLogo?.let { return it }
        return try {
            val raw = BitmapFactory.decodeResource(context.resources, R.drawable.ic_pushpal_brand)
                ?: return null
            val size = 128
            val scaled = Bitmap.createScaledBitmap(raw, size, size, true)
            val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = Rect(0, 0, size, size)
            val rectF = RectF(rect)
            val radius = size * 0.28f
            canvas.drawARGB(0, 0, 0, 0)
            paint.color = Color.WHITE
            canvas.drawRoundRect(rectF, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaled, rect, rect, paint)
            cachedBrandLogo = output
            output
        } catch (_: Exception) {
            null
        }
    }

    fun clearAlertDedupeForWalletChange() {
        deliveredAlertState.clear()
    }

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
        snapshot: WalletSnapshot?,
        showLivePositionBar: Boolean = true,
        modesCsv: String = "live_bar,liquidation,nft_sold,price_moves"
    ): Notification {
        val top = snapshot?.mostAtRisk
        val progress = snapshot?.overallProgress ?: 50
        val riskLevel = snapshot?.overallRisk ?: "WATCH"
        val logoBitmap = getRoundedBrandLogo(context)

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

        if (!showLivePositionBar) {
            val modeLabels = buildList {
                val set = modesCsv.split(",").map { it.trim() }.toSet()
                if ("liquidation" in set) add("Liquidation")
                if ("nft_sold" in set) add("NFT Sold")
                if ("price_moves" in set) add("Price Moves")
            }
            val summary = if (modeLabels.isNotEmpty()) {
                "Watching: ${modeLabels.joinToString(" · ")}"
            } else {
                "Background watcher active"
            }
            return NotificationCompat.Builder(context, CHANNEL_LIVE_BAR)
                .setSmallIcon(R.drawable.ic_pulse_status)
                .setLargeIcon(logoBitmap)
                .setContentTitle("PushPal · Alerts Armed")
                .setContentText(summary)
                .setColor(Color.parseColor("#2474FF"))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent)
                .setGroup("pushpal_live_bar_group")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(0, "Pause", stopIntent)
                .build()
        }

        val title = when {
            top == null -> "PushPal · Watching"
            top.side == "nft" -> {
                val ask = top.listedPriceSol ?: top.markPriceUsd
                "Listed · ${top.marketSymbol} (${"%.2f".format(ask)} SOL)"
            }
            top.side == "lending" -> {
                val ltv = top.currentLtvPct ?: 0.0
                val liqLtv = top.liquidationLtvPct ?: 80.0
                "Kamino · LTV ${"%.1f".format(ltv)}% / ${"%.0f".format(liqLtv)}%"
            }
            top.side == "spot" -> {
                "${top.marketSymbol} · ${if (top.pnlPct >= 0) "+" else ""}${"%.1f".format(top.pnlPct)}% 24h"
            }
            else -> {
                "${top.marketSymbol} ${top.side.uppercase()} ${"%.1f".format(top.leverage)}× · ${"%.1f".format(top.distanceToLiqPct)}% to liq"
            }
        }

        val body = when {
            top == null -> "Live Solana wallet monitor"
            top.side == "nft" -> {
                val fl = top.floorPriceSol ?: 0.0
                if (fl > 0) "Floor ${"%.2f".format(fl)} SOL · Sale alert armed" else "Sale alert armed on Magic Eden"
            }
            top.side == "lending" -> {
                "HF ${"%.2f".format(top.healthFactor)} · Dep ${formatCompactPrice(top.collateralUsd)} · Debt ${formatCompactPrice(top.debtUsd)}"
            }
            top.side == "spot" -> {
                "${formatCompactPrice(top.markPriceUsd)} · Value ${formatCompactPrice(top.sizeUsd)}"
            }
            else -> {
                val pnlSign = if (top.pnlUsd >= 0) "+" else "-"
                "PnL $pnlSign${formatCompactPrice(kotlin.math.abs(top.pnlUsd))} · ${formatCompactPrice(top.markPriceUsd)} → Liq ${formatCompactPrice(top.liquidationPriceUsd)}"
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_BAR)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setLargeIcon(logoBitmap)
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
            val actionLabel = when (top.side) {
                "long", "short" -> "Rescue"
                "lending" -> "Repay"
                "nft" -> "Listing"
                else -> "Open"
            }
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

    fun showCriticalAlert(context: Context, alert: LiquidationAlert, force: Boolean = false) {
        val isSaleEvent = alert.title.startsWith("NFT Sold!", ignoreCase = true)
        if (!force && !isSaleEvent) {
            val prev = deliveredAlertState[alert.positionId]
            if (prev != null) {
                val escalated = prev.first == "WARNING" && alert.severity == "CRITICAL"
                val worsenedSignificantly = prev.second - alert.distanceToLiqPct >= 1.5
                if (!escalated && !worsenedSignificantly) {
                    // Already alerted for this position at this level — do not spam!
                    return
                }
            }
        }
        deliveredAlertState[alert.positionId] = alert.severity to alert.distanceToLiqPct

        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val logoBitmap = getRoundedBrandLogo(context)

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

        val stableId = 2000 + (alert.positionId.hashCode() and 0x7FFF)

        val notif = NotificationCompat.Builder(context, CHANNEL_CRITICAL)
            .setSmallIcon(R.drawable.ic_pulse_status)
            .setLargeIcon(logoBitmap)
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

        nm.notify(stableId, notif)
    }
}
