package com.liqpulse.seeker

import android.Manifest
import android.content.Context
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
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
import kotlin.math.roundToInt

// Playful Modern Consumer Crypto Palette (Family Wallet × Rainbow × Cash App)
private val BgCloud = Color(0xFFF4F6FA)
private val CardWhite = Color(0xFFFFFFFF)
private val ChipIdle = Color(0xFFE7EAF2)
private val TrackSoft = Color(0xFFF0F2F7)
private val InkDark = Color(0xFF181A20)
private val InkMuted = Color(0xFF6B7280)

private val BrandBlue = Color(0xFF2474FF)
private val BrandBlueLight = Color(0xFF3E8BFF)
private val MintBg = Color(0xFFDCFCE7)
private val MintText = Color(0xFF16A34A)
private val CoralAlert = Color(0xFFFF5349)

private const val DEFAULT_WALLET = "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6"

private val RoundedDisplayFont = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold)
)

private val MonoFont = FontFamily(
    Font(R.font.jbmono_medium, FontWeight.Medium),
    Font(R.font.jbmono_semibold, FontWeight.SemiBold)
)

private enum class FilterTab(val label: String) {
    ALL("All"),
    PERPS("Perps"),
    LEND("Lend"),
    LP("LP"),
    NFTS("NFTs")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        NotificationHelper.ensureChannels(this)
        setContent {
            val typography = Typography(
                bodyLarge = TextStyle(fontFamily = RoundedDisplayFont),
                bodyMedium = TextStyle(fontFamily = RoundedDisplayFont),
                labelLarge = TextStyle(fontFamily = RoundedDisplayFont, fontWeight = FontWeight.SemiBold)
            )
            MaterialTheme(
                colorScheme = lightColorScheme(
                    background = BgCloud,
                    surface = CardWhite,
                    primary = BrandBlue,
                    onPrimary = Color.White,
                    onBackground = InkDark,
                    onSurface = InkDark
                ),
                typography = typography
            ) {
                PushPalHome()
            }
        }
    }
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

private fun friendlyName(pos: MonitoredPosition): String = when {
    pos.protocol == "kamino" -> "Kamino"
    pos.protocol == "save" -> "Save"
    pos.protocol == "hyperliquid" -> "Hyperliquid"
    pos.protocol == "raydium-lp" -> "Raydium"
    pos.protocol == "orca-lp" -> "Orca"
    pos.protocol == "nft-sol" || pos.protocol == "nft-opensea" ->
        pos.marketLabel.substringBefore("·").trim().ifBlank { pos.protocolLabel }
    pos.marketSymbol.equals("BTC", true) -> "Bitcoin"
    pos.marketSymbol.equals("JUP", true) -> "Jupiter"
    pos.marketSymbol.equals("SOL", true) -> "Solana"
    else -> pos.marketSymbol
}

private fun friendlyRightValue(pos: MonitoredPosition): String = when (pos.protocol) {
    "nft-sol", "nft-opensea" -> "${"%.1f".format(pos.markPriceUsd)} ${pos.collateralSymbol}"
    "raydium-lp", "orca-lp" -> "${"%.1f".format(pos.healthFactor)}×"
    else -> "${"%.1f".format(pos.distanceToLiqPct)}%"
}

private fun cardGradient(pos: MonitoredPosition): List<Color> = when {
    pos.protocol == "kamino" -> listOf(Color(0xFF4F46E5), Color(0xFF6366F1))
    pos.protocol == "save" -> listOf(Color(0xFF16A34A), Color(0xFF4ADE80))
    pos.protocol == "hyperliquid" -> listOf(Color(0xFF0F766E), Color(0xFF2DD4BF))
    pos.protocol == "raydium-lp" -> listOf(Color(0xFF0EA5E9), Color(0xFF6366F1))
    pos.protocol == "orca-lp" -> listOf(Color(0xFF0284C7), Color(0xFF38BDF8))
    pos.protocol == "nft-sol" -> listOf(Color(0xFFFF5349), Color(0xFFFF7A59))
    pos.protocol == "nft-opensea" -> listOf(Color(0xFF2081E2), Color(0xFF60A5FA))
    pos.marketSymbol.equals("BTC", true) -> listOf(Color(0xFFF7931A), Color(0xFFFFB347))
    pos.marketSymbol.equals("JUP", true) -> listOf(Color(0xFF2CC896), Color(0xFF5AE8B5))
    else -> listOf(BrandBlue, BrandBlueLight)
}

private fun cardBarFill(pos: MonitoredPosition): Float = when (pos.protocol) {
    "nft-sol", "nft-opensea" -> (pos.progressScore / 100f).coerceIn(0.20f, 0.95f)
    "raydium-lp", "orca-lp" -> (pos.healthFactor / 5.0).toFloat().coerceIn(0.22f, 0.95f)
    else -> (1f - (pos.distanceToLiqPct / 22.0).toFloat()).coerceIn(0.20f, 0.95f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPalHome() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("pushpal_prefs", Context.MODE_PRIVATE) }

    val snapshot by PulseRepository.snapshot.collectAsState()
    val isMonitoring by PulseRepository.isMonitoring.collectAsState()

    var wallet by remember { mutableStateOf(prefs.getString("wallet", DEFAULT_WALLET) ?: DEFAULT_WALLET) }
    var serverUrl by remember {
        mutableStateOf(prefs.getString("serverUrl", BuildConfig.DEFAULT_SERVER_URL) ?: BuildConfig.DEFAULT_SERVER_URL)
    }
    var includeDemo by remember { mutableStateOf(false) }
    var thresholdPct by remember { mutableFloatStateOf(prefs.getFloat("threshold", 10f)) }

    var activeTab by remember { mutableStateOf(FilterTab.ALL) }
    var showWalletSheet by remember { mutableStateOf(false) }
    var selectedPosition by remember { mutableStateOf<MonitoredPosition?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(2200)
            toastMsg = null
        }
    }

    fun persistSettings() {
        prefs.edit()
            .putString("wallet", wallet.trim())
            .putString("serverUrl", serverUrl.trim())
            .putBoolean("includeDemo", includeDemo)
            .putFloat("threshold", thresholdPct)
            .apply()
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
        if (granted) launchMonitor() else toastMsg = "Enable notifications"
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
                toastMsg = "Offline"
            }
        }
    }

    val filteredPositions = remember(snapshot, activeTab) {
        val all = snapshot?.positions ?: emptyList()
        when (activeTab) {
            FilterTab.ALL -> all
            FilterTab.PERPS -> all.filter { it.protocol == "jupiter-perps" || it.protocol == "hyperliquid" }
            FilterTab.LEND -> all.filter { it.protocol == "kamino" || it.protocol == "save" }
            FilterTab.LP -> all.filter { it.protocol == "raydium-lp" || it.protocol == "orca-lp" }
            FilterTab.NFTS -> all.filter { it.protocol == "nft-sol" || it.protocol == "nft-opensea" }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCloud)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 18.dp,
                bottom = 128.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Playful Top Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pushpal_brand),
                            contentDescription = "PushPal",
                            modifier = Modifier
                                .size(42.dp)
                                .shadow(
                                    elevation = 8.dp,
                                    shape = RoundedCornerShape(13.dp),
                                    ambientColor = BrandBlue.copy(alpha = 0.25f),
                                    spotColor = BrandBlue.copy(alpha = 0.25f)
                                )
                                .clip(RoundedCornerShape(13.dp))
                        )
                        Text(
                            text = "PushPal",
                            fontFamily = RoundedDisplayFont,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp,
                            color = InkDark
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Soft Live Status Pill
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { toggleLiveBar() },
                            shape = CircleShape,
                            color = if (isMonitoring) MintBg else ChipIdle
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isMonitoring) MintText else InkMuted)
                                )
                                Text(
                                    text = if (isMonitoring) "Live" else "Off",
                                    fontFamily = RoundedDisplayFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isMonitoring) MintText else InkMuted
                                )
                            }
                        }

                        // Playful Colorful Wallet Avatar Pill -> Watch-only Wallet Sheet
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFE0E7FF), Color(0xFFDBEAFE))
                                    )
                                )
                                .clickable { showWalletSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountBalanceWallet,
                                contentDescription = "Wallet",
                                tint = BrandBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // 2. Category Filter Chips (All, Perps, Lend, LP, NFTs)
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(FilterTab.entries) { tab ->
                        val active = activeTab == tab
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    activeTab = tab
                                },
                            shape = CircleShape,
                            color = if (active) InkDark else ChipIdle
                        ) {
                            Text(
                                text = tab.label,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                fontFamily = RoundedDisplayFont,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.White else Color(0xFF5A6072)
                            )
                        }
                    }
                }
            }

            toastMsg?.let { msg ->
                item {
                    Text(
                        text = msg,
                        fontFamily = RoundedDisplayFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BrandBlue,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }

            // 3. Tactile White Position Cards (Zero Clutter)
            if (filteredPositions.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(24.dp),
                                ambientColor = Color(0x18181A20),
                                spotColor = Color(0x12181A20)
                            ),
                        shape = RoundedCornerShape(24.dp),
                        color = CardWhite
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (snapshot == null) "Syncing…" else "No ${activeTab.label.lowercase()} watched",
                                fontFamily = RoundedDisplayFont,
                                fontSize = 15.sp,
                                color = InkMuted
                            )
                        }
                    }
                }
            } else {
                items(filteredPositions, key = { it.id }) { pos ->
                    PlayfulPositionCard(
                        pos = pos,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedPosition = pos
                        }
                    )
                }
            }
        }

        // 4. Floating Cobalt Thumb-Zone Action Dock
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, BgCloud.copy(alpha = 0.92f), BgCloud)
                    )
                )
                .navigationBarsPadding()
                .padding(bottom = 22.dp, top = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { toggleLiveBar() },
                    modifier = Modifier
                        .height(56.dp)
                        .shadow(
                            elevation = 14.dp,
                            shape = CircleShape,
                            ambientColor = BrandBlue.copy(alpha = 0.35f),
                            spotColor = BrandBlue.copy(alpha = 0.35f)
                        ),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMonitoring) BrandBlue else InkDark,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 26.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isMonitoring) Color.White else Color(0xFF4ADE80))
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (isMonitoring) "Live Bar On" else "Start Live Bar",
                        fontFamily = RoundedDisplayFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                // Crisp White Circular Alert Bell
                Surface(
                    modifier = Modifier
                        .size(56.dp)
                        .shadow(
                            elevation = 10.dp,
                            shape = CircleShape,
                            ambientColor = Color(0x22181A20),
                            spotColor = Color(0x18181A20)
                        )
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
                                    toastMsg = "Push sent!"
                                } catch (_: Exception) {
                                    toastMsg = "Alert failed"
                                }
                            }
                        },
                    shape = CircleShape,
                    color = CardWhite
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Test Alert",
                            tint = InkDark,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }

    // Light Bottom Sheet 1: Position Detail + Live CoinGecko Sparkline + 1-Tap Rescue
    selectedPosition?.let { pos ->
        ModalBottomSheet(
            onDismissRequest = { selectedPosition = null },
            containerColor = CardWhite,
            dragHandle = { BottomSheetDefaults.DragHandle(color = ChipIdle) }
        ) {
            LightRescueSheet(
                pos = pos,
                onRescue = {
                    selectedPosition = null
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pos.rescueUrl)))
                }
            )
        }
    }

    // Light Bottom Sheet 2: Read-Only Wallet & Alert Threshold
    if (showWalletSheet) {
        ModalBottomSheet(
            onDismissRequest = { showWalletSheet = false },
            containerColor = CardWhite,
            dragHandle = { BottomSheetDefaults.DragHandle(color = ChipIdle) }
        ) {
            LightWalletSheet(
                wallet = wallet,
                serverUrl = serverUrl,
                thresholdPct = thresholdPct,
                includeDemo = includeDemo,
                onWalletChange = { wallet = it },
                onServerUrlChange = { serverUrl = it },
                onThresholdChange = { thresholdPct = it },
                onDemoChange = { includeDemo = it },
                onSave = {
                    persistSettings()
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                PulseRepository.fetchSnapshotOnce(serverUrl, wallet, includeDemo)
                            }
                            if (isMonitoring) launchMonitor()
                            showWalletSheet = false
                            toastMsg = "Wallet updated"
                        } catch (_: Exception) {
                            toastMsg = "Sync failed"
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun PlayfulEmblem(pos: MonitoredPosition, sizeDp: Int = 52) {
    val grad = cardGradient(pos)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(grad)),
        contentAlignment = Alignment.Center
    ) {
        when {
            pos.protocol == "kamino" -> {
                Text(
                    text = "K",
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.44f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            pos.protocol == "save" -> {
                Text(
                    text = "S",
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.44f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            pos.protocol == "hyperliquid" -> {
                Text(
                    text = "H",
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.44f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            pos.protocol == "raydium-lp" -> {
                Text(
                    text = "R",
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.44f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            pos.protocol == "orca-lp" -> {
                Canvas(modifier = Modifier.size((sizeDp * 0.54f).dp)) {
                    val w = size.width
                    val h = size.height
                    val p = Path().apply {
                        moveTo(w * 0.1f, h * 0.65f)
                        quadraticTo(w * 0.5f, h * 0.15f, w * 0.9f, h * 0.65f)
                    }
                    drawPath(p, color = Color.White, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                    drawCircle(color = Color.White, radius = h * 0.12f, center = Offset(w * 0.5f, h * 0.72f))
                }
            }
            pos.protocol == "nft-opensea" -> {
                // Crisp minimal sail emblem for OpenSea
                Canvas(modifier = Modifier.size((sizeDp * 0.52f).dp)) {
                    val w = size.width
                    val h = size.height
                    val sail = Path().apply {
                        moveTo(w * 0.52f, h * 0.12f)
                        lineTo(w * 0.84f, h * 0.64f)
                        lineTo(w * 0.22f, h * 0.64f)
                        close()
                    }
                    drawPath(sail, color = Color.White)
                    drawLine(
                        color = Color.White,
                        start = Offset(w * 0.14f, h * 0.78f),
                        end = Offset(w * 0.86f, h * 0.78f),
                        strokeWidth = 2.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            pos.protocol == "nft-sol" -> {
                // Crisp playful eye emblem for Mad Lads / NFTs
                Canvas(modifier = Modifier.size((sizeDp * 0.54f).dp)) {
                    val w = size.width
                    val h = size.height
                    val eyePath = Path().apply {
                        moveTo(0f, h * 0.5f)
                        quadraticTo(w * 0.5f, 0f, w, h * 0.5f)
                        quadraticTo(w * 0.5f, h, 0f, h * 0.5f)
                        close()
                    }
                    drawPath(eyePath, color = Color.White)
                    drawCircle(
                        color = Color(0xFF181A20),
                        radius = h * 0.22f,
                        center = Offset(w * 0.5f, h * 0.5f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = h * 0.08f,
                        center = Offset(w * 0.56f, h * 0.44f)
                    )
                }
            }
            pos.marketSymbol.equals("BTC", true) -> {
                Text(
                    text = "₿",
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.48f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            pos.marketSymbol.equals("JUP", true) -> {
                Canvas(modifier = Modifier.size((sizeDp * 0.54f).dp)) {
                    val w = size.width
                    val h = size.height
                    val stroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    for (i in 0..2) {
                        val y = h * (0.25f + i * 0.24f)
                        val p = Path().apply {
                            moveTo(w * 0.1f, y + h * 0.08f)
                            quadraticTo(w * 0.5f, y - h * 0.14f, w * 0.9f, y + h * 0.08f)
                        }
                        drawPath(p, color = Color.White, style = stroke)
                    }
                }
            }
            else -> {
                Text(
                    text = pos.marketSymbol.take(2).uppercase(),
                    fontFamily = RoundedDisplayFont,
                    fontSize = (sizeDp * 0.34f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun PlayfulPositionCard(
    pos: MonitoredPosition,
    onClick: () -> Unit
) {
    val grad = cardGradient(pos)
    val fill by animateFloatAsState(
        targetValue = cardBarFill(pos),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "barFill"
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0x16181A20),
                spotColor = Color(0x10181A20)
            ),
        shape = RoundedCornerShape(24.dp),
        color = CardWhite
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PlayfulEmblem(pos = pos, sizeDp = 50)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = friendlyName(pos),
                    fontFamily = RoundedDisplayFont,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = InkDark,
                    maxLines = 1
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(TrackSoft)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fill)
                                .clip(CircleShape)
                                .background(Brush.horizontalGradient(grad))
                        )
                    }

                    Text(
                        text = friendlyRightValue(pos),
                        fontFamily = RoundedDisplayFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark
                    )
                }
            }
        }
    }
}

@Composable
private fun LightSparklineChart(
    points: List<Double>,
    markPrice: Double,
    liqPrice: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val data = if (points.size >= 4) {
            points
        } else {
            val base = if (markPrice > 0) markPrice else 100.0
            listOf(base * 0.992, base * 0.998, base * 0.995, base * 1.004, base)
        }
        val all = if (liqPrice > 0 && liqPrice < data.max() * 2 && liqPrice > data.min() * 0.5) {
            data + liqPrice
        } else {
            data
        }
        val rawMin = all.minOrNull() ?: 0.0
        val rawMax = all.maxOrNull() ?: 1.0
        val pad = ((rawMax - rawMin).coerceAtLeast(rawMax * 0.008)) * 0.18
        val minV = rawMin - pad
        val maxV = rawMax + pad
        val span = (maxV - minV).coerceAtLeast(1e-9)

        fun yFor(v: Double): Float {
            val norm = ((v - minV) / span).toFloat().coerceIn(0f, 1f)
            return size.height * (1f - norm)
        }

        if (liqPrice in minV..maxV) {
            val liqY = yFor(liqPrice)
            drawLine(
                color = CoralAlert.copy(alpha = 0.7f),
                start = Offset(0f, liqY),
                end = Offset(size.width, liqY),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

        val path = Path()
        val stepX = size.width / (data.size - 1).coerceAtLeast(1)
        data.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = yFor(v)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        drawCircle(
            color = lineColor,
            radius = 4.dp.toPx(),
            center = Offset((data.size - 1) * stepX, yFor(data.last()))
        )
    }
}

@Composable
private fun LightRescueSheet(
    pos: MonitoredPosition,
    onRescue: () -> Unit
) {
    val accent = cardGradient(pos).first()
    val isNft = pos.protocol == "nft-sol" || pos.protocol == "nft-opensea"
    val isLp = pos.protocol == "raydium-lp" || pos.protocol == "orca-lp"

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
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                PlayfulEmblem(pos = pos, sizeDp = 46)
                Column {
                    Text(
                        text = friendlyName(pos),
                        fontFamily = RoundedDisplayFont,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark
                    )
                    Text(
                        text = pos.marketLabel,
                        fontFamily = RoundedDisplayFont,
                        fontSize = 13.sp,
                        color = InkMuted
                    )
                }
            }
            Text(
                text = friendlyRightValue(pos),
                fontFamily = RoundedDisplayFont,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = if (pos.riskLevel == "CRITICAL") CoralAlert else InkDark
            )
        }

        val sparkPoints = pos.coingeckoRisk?.sparkline ?: emptyList()
        if (sparkPoints.size >= 4) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgCloud)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                LightSparklineChart(
                    points = sparkPoints,
                    markPrice = pos.markPriceUsd,
                    liqPrice = if (isNft || isLp) 0.0 else pos.liquidationPriceUsd,
                    lineColor = accent,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (isNft) {
                LightMetricRow("Floor", "${"%.2f".format(pos.markPriceUsd)} ${pos.collateralSymbol}")
                LightMetricRow("Floor USD", formatUsd(pos.sizeUsd))
                LightMetricRow(
                    "24h Change",
                    "${if (pos.pnlPct >= 0) "+" else ""}${"%.1f".format(pos.pnlPct)}%",
                    if (pos.pnlPct < 0) CoralAlert else MintText
                )
                pos.coingeckoRisk?.whaleWarning?.let { LightMetricRow("Stats", it) }
            } else if (isLp) {
                LightMetricRow("Spot", formatUsd(pos.markPriceUsd))
                LightMetricRow("Pool TVL", formatUsd(pos.sizeUsd))
                LightMetricRow("24h Volume", formatUsd(pos.collateralUsd))
                LightMetricRow("Turnover", "${"%.2f".format(pos.healthFactor)}× Vol/TVL")
                LightMetricRow(
                    "24h Change",
                    "${if (pos.pnlPct >= 0) "+" else ""}${"%.1f".format(pos.pnlPct)}%",
                    if (pos.pnlPct < 0) CoralAlert else MintText
                )
            } else {
                LightMetricRow("Mark", formatUsd(pos.markPriceUsd))
                LightMetricRow("Liquidation", formatUsd(pos.liquidationPriceUsd), CoralAlert)
                LightMetricRow("Size", formatUsd(pos.sizeUsd))
                LightMetricRow("Collateral", formatUsd(pos.collateralUsd))
                pos.coingeckoRisk?.let { cg ->
                    LightMetricRow("24h Vol", "${"%.1f".format(cg.realizedVol24hPct)}% · ${"%.1f".format(pos.sigmaToLiq)}σ")
                }
            }
        }

        Button(
            onClick = onRescue,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = BrandBlue,
                contentColor = Color.White
            )
        ) {
            Text(
                text = pos.rescueLabel,
                fontFamily = RoundedDisplayFont,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun LightMetricRow(label: String, value: String, valueColor: Color = InkDark) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontFamily = RoundedDisplayFont, fontSize = 14.sp, color = InkMuted)
        Text(
            text = value,
            fontFamily = MonoFont,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

@Composable
private fun LightWalletSheet(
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
            text = "Watch Wallet",
            fontFamily = RoundedDisplayFont,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            color = InkDark
        )

        OutlinedTextField(
            value = wallet,
            onValueChange = onWalletChange,
            label = { Text("Solana or 0x Address (Read-Only)", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(
                fontFamily = MonoFont,
                fontSize = 13.sp,
                color = InkDark
            )
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Alert Below", fontFamily = RoundedDisplayFont, fontSize = 14.sp, color = InkMuted)
                Text(
                    "${thresholdPct.roundToInt()}%",
                    fontFamily = RoundedDisplayFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = BrandBlue
                )
            }
            Slider(
                value = thresholdPct,
                onValueChange = onThresholdChange,
                valueRange = 2f..25f,
                colors = SliderDefaults.colors(
                    thumbColor = BrandBlue,
                    activeTrackColor = BrandBlue,
                    inactiveTrackColor = ChipIdle
                )
            )
        }

        OutlinedTextField(
            value = serverUrl,
            onValueChange = onServerUrlChange,
            label = { Text("Server", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(
                fontFamily = MonoFont,
                fontSize = 12.sp,
                color = InkDark
            )
        )

        Button(
            onClick = onSave,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = BrandBlue,
                contentColor = Color.White
            )
        ) {
            Text(
                text = "Save",
                fontFamily = RoundedDisplayFont,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}
