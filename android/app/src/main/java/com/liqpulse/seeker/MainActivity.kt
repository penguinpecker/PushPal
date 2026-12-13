package com.liqpulse.seeker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Studio OLED Carbon Palette (matched to PushPal Brand Kit)
private val BgCanvas = Color(0xFF050507)
private val SurfaceCard = Color(0xFF0E1014)
private val SurfaceDock = Color(0xFF111318)
private val SurfacePill = Color(0xFF1A1D24)
private val Hairline = Color(0xFF1F222B)
private val HairlineStrong = Color(0xFF2B2F3B)
private val TextPrimary = Color(0xFFF5F5F7)
private val TextSecondary = Color(0xFF8A8F9E)
private val TextMuted = Color(0xFF5A5F6E)

private val AccentCoral = Color(0xFFFF4D4F)
private val AccentAmber = Color(0xFFF5B731)
private val AccentEmerald = Color(0xFF2ED573)

private const val DEFAULT_WALLET = "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6"

private val DisplayFont = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold)
)

private val MonoFont = FontFamily(
    Font(R.font.jbmono_medium, FontWeight.Medium),
    Font(R.font.jbmono_semibold, FontWeight.SemiBold)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#050507")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#050507"))
        )
        NotificationHelper.ensureChannels(this)
        setContent {
            val typography = Typography(
                bodyLarge = TextStyle(fontFamily = DisplayFont),
                bodyMedium = TextStyle(fontFamily = DisplayFont),
                labelLarge = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold)
            )
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgCanvas,
                    surface = SurfaceCard,
                    primary = TextPrimary,
                    onPrimary = Color(0xFF090A0D),
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                ),
                typography = typography
            ) {
                PushPalApp()
            }
        }
    }
}

private fun riskColor(risk: String): Color = when (risk) {
    "CRITICAL" -> AccentCoral
    "WARNING" -> AccentAmber
    "WATCH" -> TextPrimary
    else -> AccentEmerald
}

private fun formatUsd(v: Double): String {
    val sign = if (v < 0) "-" else ""
    val abs = kotlin.math.abs(v)
    return when {
        abs >= 1_000_000 -> "$sign$${"%.2f".format(abs / 1_000_000)}M"
        abs >= 1_000 -> "$sign$${"%,.0f".format(abs)}"
        abs >= 1 -> "$sign$${"%.2f".format(abs)}"
        else -> "$sign$${"%.4f".format(abs)}"
    }
}

private fun shortMarketTitle(pos: MonitoredPosition): String = when (pos.protocol) {
    "kamino" -> "${pos.collateralSymbol} / USDC"
    else -> "${pos.marketSymbol}-PERP"
}

private fun shortMarketSubtitle(pos: MonitoredPosition): String = when (pos.protocol) {
    "kamino" -> "${pos.collateralSymbol} / USDC · HF ${"%.2f".format(pos.healthFactor)}"
    else -> "${pos.marketSymbol}-PERP · ${"%.1f".format(pos.leverage)}×"
}

private fun shortProtocol(protocol: String): String = when (protocol) {
    "kamino" -> "Kamino"
    "jupiter-perps" -> "Jupiter"
    else -> "Solana"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPalApp() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val snapshot by PulseRepository.snapshot.collectAsState()
    val isMonitoring by PulseRepository.isMonitoring.collectAsState()

    var serverUrl by remember { mutableStateOf(BuildConfig.DEFAULT_SERVER_URL) }
    var wallet by remember { mutableStateOf(DEFAULT_WALLET) }
    var includeDemo by remember { mutableStateOf(true) }
    var thresholdPct by remember { mutableFloatStateOf(10f) }

    var showSettings by remember { mutableStateOf(false) }
    var selectedPosition by remember { mutableStateOf<MonitoredPosition?>(null) }
    var feedbackPill by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(feedbackPill) {
        if (feedbackPill != null) {
            delay(2200)
            feedbackPill = null
        }
    }

    fun launchMonitor() {
        val intent = Intent(context, LiqPulseMonitorService::class.java).apply {
            action = LiqPulseMonitorService.ACTION_START
            putExtra(LiqPulseMonitorService.EXTRA_SERVER_URL, serverUrl.trim())
            putExtra(LiqPulseMonitorService.EXTRA_WALLET, wallet.trim())
            putExtra(LiqPulseMonitorService.EXTRA_DEMO, includeDemo)
            putExtra(LiqPulseMonitorService.EXTRA_THRESHOLD, thresholdPct.roundToInt())
        }
        ContextCompat.startForegroundService(context, intent)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchMonitor() else feedbackPill = "Allow notifications"
    }

    fun toggleLiveBar() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (isMonitoring) {
            context.startService(
                Intent(context, LiqPulseMonitorService::class.java).apply {
                    action = LiqPulseMonitorService.ACTION_STOP
                }
            )
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchMonitor()
            }
        }
    }

    LaunchedEffect(Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    PulseRepository.fetchSnapshotOnce(serverUrl, wallet, includeDemo)
                }
            } catch (_: Exception) {
                feedbackPill = "Offline"
            }
        }
    }

    val topPos = snapshot?.positions?.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 12.dp,
                bottom = 124.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Minimal Studio Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pushpal_brand),
                            contentDescription = "PushPal",
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "PUSHPAL",
                            fontFamily = DisplayFont,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.6.sp,
                            color = TextSecondary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Crisp LIVE status pill
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { toggleLiveBar() },
                            color = if (isMonitoring) AccentEmerald.copy(alpha = 0.14f) else SurfaceCard,
                            shape = CircleShape,
                            border = BorderStroke(
                                0.6.dp,
                                if (isMonitoring) AccentEmerald.copy(alpha = 0.35f) else Hairline
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (isMonitoring) AccentEmerald else TextMuted)
                                )
                                Text(
                                    text = if (isMonitoring) "LIVE" else "IDLE",
                                    fontFamily = MonoFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp,
                                    color = if (isMonitoring) AccentEmerald else TextSecondary
                                )
                            }
                        }

                        // Settings trigger
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(SurfaceCard)
                                .border(0.6.dp, Hairline, CircleShape)
                                .clickable { showSettings = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Settings",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // 2. Hero 240° Calibrated Liquidation Horizon Gauge
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LiquidationHorizonGauge(pos = topPos)

                    feedbackPill?.let { msg ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = msg,
                            fontFamily = MonoFont,
                            fontSize = 11.sp,
                            color = AccentEmerald
                        )
                    }
                }
            }

            // 3. Single-Row Position Cards with Live CoinGecko Sparkline + Liq Cliff Line
            items(snapshot?.positions ?: emptyList(), key = { it.id }) { pos ->
                InstrumentPositionCard(
                    pos = pos,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedPosition = pos
                    }
                )
            }
        }

        // 4. Floating Centered Capsule Dock
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, BgCanvas.copy(alpha = 0.9f), BgCanvas)
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 18.dp, top = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = SurfaceDock,
                border = BorderStroke(0.8.dp, HairlineStrong)
            ) {
                Row(
                    modifier = Modifier.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Left capsule toggle: Live Bar
                    Surface(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(CircleShape)
                            .clickable { toggleLiveBar() },
                        shape = CircleShape,
                        color = if (isMonitoring) SurfacePill else TextPrimary
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isMonitoring) AccentEmerald else Color(0xFF090A0D))
                            )
                            Text(
                                text = "Live Bar",
                                fontFamily = DisplayFont,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isMonitoring) TextPrimary else Color(0xFF090A0D)
                            )
                        }
                    }

                    // Right bell action: Test Alert
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    try {
                                        val alert = withContext(Dispatchers.IO) {
                                            PulseRepository.triggerServerTestAlert(
                                                serverUrl,
                                                wallet,
                                                includeDemo
                                            )
                                        }
                                        if (!isMonitoring) {
                                            NotificationHelper.showCriticalAlert(context, alert)
                                        }
                                        feedbackPill = "Alert pushed"
                                    } catch (_: Exception) {
                                        feedbackPill = "Alert error"
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Test Alert",
                            tint = TextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }

    // Bottom Sheet 1: Position Detail + Full Sparkline Chart + 1-Tap Rescue
    selectedPosition?.let { pos ->
        ModalBottomSheet(
            onDismissRequest = { selectedPosition = null },
            containerColor = SurfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = HairlineStrong) }
        ) {
            PositionRescueSheet(
                pos = pos,
                onRescue = {
                    selectedPosition = null
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pos.rescueUrl)))
                }
            )
        }
    }

    // Bottom Sheet 2: Settings
    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            containerColor = SurfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = HairlineStrong) }
        ) {
            SettingsSheet(
                wallet = wallet,
                serverUrl = serverUrl,
                thresholdPct = thresholdPct,
                includeDemo = includeDemo,
                onWalletChange = { wallet = it },
                onServerUrlChange = { serverUrl = it },
                onThresholdChange = { thresholdPct = it },
                onDemoChange = { includeDemo = it },
                onSave = {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                PulseRepository.fetchSnapshotOnce(serverUrl, wallet, includeDemo)
                            }
                            if (isMonitoring) launchMonitor()
                            showSettings = false
                            feedbackPill = "Synced"
                        } catch (_: Exception) {
                            feedbackPill = "Sync error"
                        }
                    }
                }
            )
        }
    }
}

/**
 * 240-degree precision radial horizon gauge inspired by Whoop & Flighty.
 * Sweep reflects live liquidation tension (higher sweep = closer to liquidation).
 */
@Composable
private fun LiquidationHorizonGauge(pos: MonitoredPosition?) {
    // Convert safety progress (0=liquidated, 100=safe) to risk tension sweep (0.12..0.92)
    val targetTension = if (pos != null) {
        (1f - (pos.progressScore / 100f)).coerceIn(0.10f, 0.90f)
    } else {
        0.25f
    }

    val animatedTension by animateFloatAsState(
        targetValue = targetTension,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "gaugeSweep"
    )

    val accent = if (pos != null) riskColor(pos.riskLevel) else TextMuted

    Box(
        modifier = Modifier.size(286.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerTickRadius = size.minDimension * 0.485f
            val arcRadius = size.minDimension * 0.395f
            val strokePx = 11.dp.toPx()

            val startAngle = 150f
            val totalSweep = 240f
            val tickCount = 60

            // Precision calibrated outer dial ticks
            for (i in 0..tickCount) {
                val frac = i / tickCount.toFloat()
                val angleDeg = startAngle + frac * totalSweep
                val rad = angleDeg * (PI / 180.0)
                val isMajor = i % 10 == 0
                val innerR = outerTickRadius - if (isMajor) 12.dp.toPx() else 6.dp.toPx()
                val p1 = Offset(
                    center.x + (innerR * cos(rad)).toFloat(),
                    center.y + (innerR * sin(rad)).toFloat()
                )
                val p2 = Offset(
                    center.x + (outerTickRadius * cos(rad)).toFloat(),
                    center.y + (outerTickRadius * sin(rad)).toFloat()
                )
                drawLine(
                    color = if (isMajor) Color(0xFF4A4F5E) else Color(0xFF232630),
                    start = p1,
                    end = p2,
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)

            // Base arc track
            drawArc(
                color = Color(0xFF1A1D25),
                startAngle = startAngle,
                sweepAngle = totalSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Subtle ambient glow under active arc
            val activeSweep = totalSweep * animatedTension
            drawArc(
                color = accent.copy(alpha = 0.22f),
                startAngle = startAngle,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx * 1.9f, cap = StrokeCap.Round)
            )

            // Active luminous horizon arc
            drawArc(
                color = accent,
                startAngle = startAngle,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        // Center hero figure + minimal identifier
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (pos != null) "${"%.1f".format(pos.distanceToLiqPct)}%" else "--%",
                fontFamily = DisplayFont,
                fontSize = 54.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-2.2).sp,
                color = if (pos != null) accent else TextMuted
            )
            Text(
                text = if (pos != null) shortMarketSubtitle(pos) else "Syncing",
                fontFamily = MonoFont,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary
            )
        }

        // Horizon endpoints "-" and "+"
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .width(168.dp)
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("−", fontFamily = MonoFont, fontSize = 15.sp, color = TextMuted)
            Text("+", fontFamily = MonoFont, fontSize = 15.sp, color = TextMuted)
        }
    }
}

/**
 * Custom crisp monochrome token emblem matching PushPal's hardware-instrument aesthetic.
 */
@Composable
private fun TokenEmblem(symbol: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color(0xFF151820))
            .border(0.7.dp, Color(0xFF242834), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when (symbol.uppercase()) {
            "BTC", "WBTC" -> {
                Text(
                    text = "₿",
                    fontFamily = DisplayFont,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            "SOL", "MSOL", "JITOSOL" -> {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val w = size.width
                    val h = size.height
                    val barH = h * 0.16f
                    val skew = w * 0.16f
                    for (idx in 0..2) {
                        val y = h * (0.18f + idx * 0.28f)
                        val p = Path().apply {
                            if (idx % 2 == 0) {
                                moveTo(skew, y)
                                lineTo(w, y)
                                lineTo(w - skew, y + barH)
                                lineTo(0f, y + barH)
                            } else {
                                moveTo(0f, y)
                                lineTo(w - skew, y)
                                lineTo(w, y + barH)
                                lineTo(skew, y + barH)
                            }
                            close()
                        }
                        drawPath(p, color = TextPrimary)
                    }
                }
            }
            "JUP" -> {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val w = size.width
                    val h = size.height
                    val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    for (i in 0..2) {
                        val yOff = h * (0.24f + i * 0.24f)
                        val p = Path().apply {
                            moveTo(w * 0.12f, yOff + h * 0.08f)
                            quadraticTo(w * 0.5f, yOff - h * 0.12f, w * 0.88f, yOff + h * 0.08f)
                        }
                        drawPath(p, color = TextPrimary.copy(alpha = 1f - i * 0.2f), style = stroke)
                    }
                }
            }
            else -> {
                Text(
                    text = symbol.take(2).uppercase(),
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }
    }
}

/**
 * Live CoinGecko 24h OHLCV sparkline with a horizontal dashed Liquidation Cliff line.
 */
@Composable
private fun LiquidationSparkline(
    points: List<Double>,
    markPrice: Double,
    liqPrice: Double,
    isCritical: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val data = if (points.size >= 4) {
            points
        } else {
            // Deterministic micro-curve anchored to real markPrice if OHLCV unavailable
            val base = if (markPrice > 0) markPrice else 100.0
            listOf(
                base * 0.992,
                base * 0.996,
                base * 0.991,
                base * 1.003,
                base * 1.001,
                base
            )
        }

        val allValues = if (liqPrice > 0) data + liqPrice else data
        val rawMin = allValues.minOrNull() ?: 0.0
        val rawMax = allValues.maxOrNull() ?: 1.0
        val pad = ((rawMax - rawMin).coerceAtLeast(rawMax * 0.008)) * 0.18
        val minV = rawMin - pad
        val maxV = rawMax + pad
        val span = (maxV - minV).coerceAtLeast(1e-9)

        fun yFor(v: Double): Float {
            val norm = ((v - minV) / span).toFloat().coerceIn(0f, 1f)
            return size.height * (1f - norm)
        }

        // Dashed horizontal Liquidation Cliff line
        if (liqPrice > 0) {
            val liqY = yFor(liqPrice)
            drawLine(
                color = if (isCritical) AccentCoral.copy(alpha = 0.72f) else TextMuted.copy(alpha = 0.65f),
                start = Offset(0f, liqY),
                end = Offset(size.width, liqY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
            )
        }

        // Smooth CoinGecko price trajectory
        val path = Path()
        val stepX = size.width / (data.size - 1).coerceAtLeast(1)
        data.forEachIndexed { idx, value ->
            val x = idx * stepX
            val y = yFor(value)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(
            path = path,
            color = Color(0xFFB4B9C6),
            style = Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // Live mark endpoint dot
        val lastX = (data.size - 1) * stepX
        val lastY = yFor(data.last())
        drawCircle(
            color = if (isCritical) AccentCoral else TextPrimary,
            radius = 2.4.dp.toPx(),
            center = Offset(lastX, lastY)
        )
    }
}

@Composable
private fun InstrumentPositionCard(
    pos: MonitoredPosition,
    onClick: () -> Unit
) {
    val isCrit = pos.riskLevel == "CRITICAL"
    val pctColor = when (pos.riskLevel) {
        "CRITICAL" -> AccentCoral
        "WARNING" -> TextPrimary
        else -> TextSecondary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        color = SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(0.6.dp, Hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1.15f)
            ) {
                TokenEmblem(symbol = pos.marketSymbol)
                Text(
                    text = shortMarketTitle(pos),
                    fontFamily = DisplayFont,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    color = TextPrimary,
                    maxLines = 1
                )
            }

            LiquidationSparkline(
                points = pos.coingeckoRisk?.sparkline ?: emptyList(),
                markPrice = pos.markPriceUsd,
                liqPrice = pos.liquidationPriceUsd,
                isCritical = isCrit,
                modifier = Modifier
                    .weight(0.9f)
                    .height(26.dp)
                    .padding(horizontal = 8.dp)
            )

            Text(
                text = "${"%.1f".format(pos.distanceToLiqPct)}%",
                fontFamily = MonoFont,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = pctColor,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

@Composable
private fun PositionRescueSheet(
    pos: MonitoredPosition,
    onRescue: () -> Unit
) {
    val accent = riskColor(pos.riskLevel)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TokenEmblem(symbol = pos.marketSymbol, modifier = Modifier.size(38.dp))
                Column {
                    Text(
                        text = shortMarketTitle(pos),
                        fontFamily = DisplayFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${shortProtocol(pos.protocol)} · ${shortMarketSubtitle(pos).substringAfter("· ").trim()}",
                        fontFamily = MonoFont,
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
            Text(
                text = "${"%.2f".format(pos.distanceToLiqPct)}%",
                fontFamily = MonoFont,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }

        // Larger live CoinGecko sparkline + dashed liquidation cliff
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BgCanvas)
                .border(0.6.dp, Hairline, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            LiquidationSparkline(
                points = pos.coingeckoRisk?.sparkline ?: emptyList(),
                markPrice = pos.markPriceUsd,
                liqPrice = pos.liquidationPriceUsd,
                isCritical = pos.riskLevel == "CRITICAL",
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            SheetMetric("Mark", formatUsd(pos.markPriceUsd))
            SheetMetric("Liquidation", formatUsd(pos.liquidationPriceUsd), accent)
            SheetMetric("Size", formatUsd(pos.sizeUsd))
            SheetMetric("Collateral", formatUsd(pos.collateralUsd))
            pos.coingeckoRisk?.let { cg ->
                SheetMetric("24h Vol", "${"%.1f".format(cg.realizedVol24hPct)}% · ${"%.1f".format(pos.sigmaToLiq)}σ")
                if (cg.anomalousTradesCount > 0) {
                    SheetMetric("Anomalies", "${cg.anomalousTradesCount}", AccentAmber)
                }
            }
        }

        Button(
            onClick = onRescue,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF090A0D)
            )
        ) {
            Text(
                text = "Rescue on ${shortProtocol(pos.protocol)}",
                fontFamily = DisplayFont,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF090A0D)
            )
        }
    }
}

@Composable
private fun SheetMetric(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontFamily = DisplayFont, fontSize = 14.sp, color = TextSecondary)
        Text(
            text = value,
            fontFamily = MonoFont,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}

@Composable
private fun SettingsSheet(
    wallet: String,
    serverUrl: String,
    thresholdPct: Float,
    includeDemo: Boolean,
    onWalletChange: (String) -> Unit,
    onServerUrlChange: (String) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onDemoChange: (Boolean) -> Unit,
    onSave: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Settings",
            fontFamily = DisplayFont,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )

        OutlinedTextField(
            value = wallet,
            onValueChange = onWalletChange,
            label = { Text("Wallet", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(
                fontFamily = MonoFont,
                fontSize = 13.sp
            )
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Alert Threshold", fontFamily = DisplayFont, fontSize = 14.sp, color = TextSecondary)
                Text(
                    "< ${thresholdPct.roundToInt()}%",
                    fontFamily = MonoFont,
                    fontSize = 14.sp,
                    color = AccentAmber
                )
            }
            Slider(
                value = thresholdPct,
                onValueChange = onThresholdChange,
                valueRange = 2f..25f,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = TextPrimary,
                    inactiveTrackColor = HairlineStrong
                )
            )
        }

        OutlinedTextField(
            value = serverUrl,
            onValueChange = onServerUrlChange,
            label = { Text("Server", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(
                fontFamily = MonoFont,
                fontSize = 12.sp
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Demo Positions", fontFamily = DisplayFont, fontSize = 14.sp, color = TextSecondary)
            Switch(
                checked = includeDemo,
                onCheckedChange = onDemoChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF090A0D),
                    checkedTrackColor = TextPrimary
                )
            )
        }

        Button(
            onClick = onSave,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF090A0D)
            )
        ) {
            Text(
                text = "Save",
                fontFamily = DisplayFont,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF090A0D)
            )
        }
    }
}
