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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// True OLED monochrome palette + muted semantic risk signals
private val BgOled = Color(0xFF000000)
private val SurfaceCard = Color(0xFF111114)
private val SurfaceElevated = Color(0xFF1A1A1F)
private val TrackDark = Color(0xFF232329)
private val TextPrimary = Color(0xFFFAFAFA)
private val TextMuted = Color(0xFF71717A)
private val TextSubtle = Color(0xFFA1A1AA)

private val SignalSafe = Color(0xFF34D399)
private val SignalWarn = Color(0xFFFBBF24)
private val SignalCrit = Color(0xFFFB7185)

private const val DEFAULT_WALLET = "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )
        NotificationHelper.ensureChannels(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgOled,
                    surface = SurfaceCard,
                    primary = TextPrimary,
                    onPrimary = Color(0xFF09090B),
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                PushPalScreen()
            }
        }
    }
}

private fun riskColor(risk: String): Color = when (risk) {
    "CRITICAL" -> SignalCrit
    "WARNING" -> SignalWarn
    "WATCH" -> TextSubtle
    else -> SignalSafe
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

private fun shortProtocol(protocol: String): String = when (protocol) {
    "kamino" -> "Kamino"
    "jupiter-perps" -> "Jupiter"
    else -> "Solana"
}

private fun shortMarketTitle(pos: MonitoredPosition): String = when (pos.protocol) {
    "kamino" -> "${pos.collateralSymbol} / USDC"
    else -> "${pos.marketSymbol}-PERP"
}

private fun shortMarketMeta(pos: MonitoredPosition): String = when (pos.protocol) {
    "kamino" -> "HF ${"%.2f".format(pos.healthFactor)}"
    else -> "${"%.1f".format(pos.leverage)}× ${if (pos.side == "short") "Short" else "Long"}"
}

@Composable
private fun PushPalMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.11f
        // Outer arc
        drawArc(
            color = TextPrimary.copy(alpha = 0.32f),
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.72f, h * 0.72f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Inner arc
        drawArc(
            color = TextPrimary.copy(alpha = 0.72f),
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.30f, h * 0.30f),
            size = Size(w * 0.40f, h * 0.40f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Core beacon dot
        drawCircle(
            color = TextPrimary,
            radius = w * 0.14f,
            center = Offset(w * 0.50f, h * 0.50f)
        )
        // Live mint dot
        drawCircle(
            color = SignalSafe,
            radius = w * 0.10f,
            center = Offset(w * 0.80f, h * 0.22f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPalScreen() {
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
    var bannerFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bannerFeedback) {
        if (bannerFeedback != null) {
            delay(2600)
            bannerFeedback = null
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
        if (granted) launchMonitor() else bannerFeedback = "Notifications blocked"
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
                bannerFeedback = "Sync failed"
            }
        }
    }

    val topPos = snapshot?.positions?.firstOrNull()
    val heroProgress by animateFloatAsState(
        targetValue = ((snapshot?.overallProgress ?: 0) / 100f).coerceIn(0f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "heroProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgOled)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 14.dp,
                bottom = 128.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Minimal Single-Line Header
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
                        PushPalMark()
                        Text(
                            text = "PushPal",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp,
                            color = TextPrimary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Compact Wallet Pill -> opens Settings Sheet
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { showSettings = true },
                            color = SurfaceCard,
                            shape = CircleShape
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (isMonitoring) SignalSafe else TextMuted)
                                )
                                Text(
                                    text = "${wallet.take(4)}…${wallet.takeLast(4)}",
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSubtle
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { showSettings = true },
                            color = SurfaceCard,
                            shape = CircleShape
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Settings",
                                    tint = TextSubtle,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Hero Focal Metric (Zero Card Chrome — Pure Typography & Gauge)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (topPos != null) {
                        val accent = riskColor(topPos.riskLevel)
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${"%.1f".format(topPos.distanceToLiqPct)}%",
                                fontSize = 54.sp,
                                lineHeight = 56.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-2.0).sp,
                                color = accent
                            )
                            Text(
                                text = "to liq",
                                fontSize = 16.sp,
                                color = TextMuted,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }

                        Text(
                            text = "${shortMarketTitle(topPos)} · ${shortMarketMeta(topPos)} · ${"%.1f".format(topPos.sigmaToLiq)}σ",
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            color = TextSubtle
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        // Crisp health bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(TrackDark)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(heroProgress.coerceAtLeast(0.03f))
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                    } else {
                        // Clean minimal loading skeleton
                        Box(
                            modifier = Modifier
                                .width(140.dp)
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceCard)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(TrackDark)
                        )
                    }

                    bannerFeedback?.let { msg ->
                        Text(
                            text = msg,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = SignalSafe,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            // 3. Clean Borderless Position Rows (Tap for Details & Rescue)
            items(snapshot?.positions ?: emptyList(), key = { it.id }) { pos ->
                CleanPositionRow(
                    pos = pos,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedPosition = pos
                    }
                )
            }
        }

        // 4. Floating Thumb-Zone Action Dock with soft OLED edge fade
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            BgOled.copy(alpha = 0.92f),
                            BgOled
                        )
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { toggleLiveBar() },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMonitoring) SurfaceElevated else TextPrimary,
                        contentColor = if (isMonitoring) TextPrimary else Color(0xFF09090B)
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
                ) {
                    if (isMonitoring) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SignalSafe)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = if (isMonitoring) "Live Bar On" else "Start Live Bar",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.2).sp
                    )
                }

                Surface(
                    modifier = Modifier
                        .size(54.dp)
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
                                    bannerFeedback = "Alert sent"
                                } catch (_: Exception) {
                                    bannerFeedback = "Alert failed"
                                }
                            }
                        },
                    color = SurfaceElevated,
                    shape = CircleShape
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = "Test Alert",
                            tint = TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }

    // Progressive Disclosure Sheet 1: Position Detail & 1-Tap Rescue
    selectedPosition?.let { pos ->
        ModalBottomSheet(
            onDismissRequest = { selectedPosition = null },
            containerColor = SurfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = TrackDark) }
        ) {
            PositionDetailSheet(
                pos = pos,
                onRescue = {
                    selectedPosition = null
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pos.rescueUrl)))
                }
            )
        }
    }

    // Progressive Disclosure Sheet 2: Wallet, Threshold & Server Settings
    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            containerColor = SurfaceCard,
            dragHandle = { BottomSheetDefaults.DragHandle(color = TrackDark) }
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
                            bannerFeedback = "Synced"
                        } catch (_: Exception) {
                            bannerFeedback = "Connection error"
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun CleanPositionRow(
    pos: MonitoredPosition,
    onClick: () -> Unit
) {
    val accent = riskColor(pos.riskLevel)
    val animatedFill by animateFloatAsState(
        targetValue = (pos.progressScore / 100f).coerceIn(0.03f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "rowFill"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        color = SurfaceCard,
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = shortMarketTitle(pos),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                        color = TextPrimary
                    )
                    Text(
                        text = shortMarketMeta(pos),
                        fontSize = 13.sp,
                        color = TextMuted
                    )
                }

                Text(
                    text = "${"%.1f".format(pos.distanceToLiqPct)}%",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = accent
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(TrackDark)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(animatedFill)
                        .clip(CircleShape)
                        .background(accent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatUsd(pos.markPriceUsd)} → ${formatUsd(pos.liquidationPriceUsd)}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )
                Text(
                    text = "${shortProtocol(pos.protocol)} · ${"%.1f".format(pos.sigmaToLiq)}σ",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun PositionDetailSheet(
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = shortMarketTitle(pos),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    color = TextPrimary
                )
                Text(
                    text = "${shortProtocol(pos.protocol)} · ${shortMarketMeta(pos)}",
                    fontSize = 13.sp,
                    color = TextMuted
                )
            }
            Text(
                text = "${"%.2f".format(pos.distanceToLiqPct)}%",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetRow("Mark", formatUsd(pos.markPriceUsd))
            SheetRow("Liquidation", formatUsd(pos.liquidationPriceUsd), accent)
            SheetRow("Size", formatUsd(pos.sizeUsd))
            SheetRow("Collateral", formatUsd(pos.collateralUsd))
            pos.coingeckoRisk?.let { cg ->
                SheetRow("24h Vol", "${"%.1f".format(cg.realizedVol24hPct)}% (${"%.1f".format(pos.sigmaToLiq)}σ)")
                if (cg.anomalousTradesCount > 0) {
                    SheetRow("Anomalies", "${cg.anomalousTradesCount}", SignalWarn)
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = onRescue,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF09090B)
            )
        ) {
            Text(
                text = "Rescue on ${shortProtocol(pos.protocol)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SheetRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 14.sp, color = TextMuted)
        Text(
            text = value,
            fontSize = 14.sp,
            fontFamily = FontFamily.Monospace,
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
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp
            )
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Alert Threshold", fontSize = 14.sp, color = TextSubtle)
                Text(
                    "< ${thresholdPct.roundToInt()}%",
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    color = SignalWarn
                )
            }
            Slider(
                value = thresholdPct,
                onValueChange = onThresholdChange,
                valueRange = 2f..25f,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = TextPrimary,
                    inactiveTrackColor = TrackDark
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
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Demo Positions", fontSize = 14.sp, color = TextSubtle)
            Switch(
                checked = includeDemo,
                onCheckedChange = onDemoChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF09090B),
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
                contentColor = Color(0xFF09090B)
            )
        ) {
            Text("Save & Sync", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
