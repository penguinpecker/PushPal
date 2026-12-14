package com.liqpulse.seeker

import android.Manifest
import android.content.ClipboardManager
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Playful Modern Consumer Crypto Palette (Family Wallet × Rainbow × Phantom)
private val BgCloud = Color(0xFFF4F6FA)
private val CardWhite = Color(0xFFFFFFFF)
private val ChipIdle = Color(0xFFE7EAF2)
private val TrackSoft = Color(0xFFF0F2F7)
private val InkDark = Color(0xFF181A20)
private val InkMuted = Color(0xFF6B7280)

private val BrandBlue = Color(0xFF2474FF)
private val BrandBlueLight = Color(0xFF3E8BFF)
private val BrandBlueSoft = Color(0xFFEBF2FF)
private val MintBg = Color(0xFFDCFCE7)
private val MintText = Color(0xFF16A34A)
private val CoralAlert = Color(0xFFFF5349)

private val ExpressiveDisplayFont = FontFamily(
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_bold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold)
)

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

private enum class AppScreen {
    SPLASH,
    PASTE_WALLET,
    CONFIGURE_ALERTS,
    HOME
}

private enum class FilterTab(val label: String) {
    ALL("All"),
    PERPS("Perps"),
    LEND("Lend"),
    NFTS("NFTs"),
    TOKENS("Tokens")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val activityResultSender = ActivityResultSender(this)
        val mwaManager = SolanaMwaManager()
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
                PushPalApp(
                    activityResultSender = activityResultSender,
                    mwaManager = mwaManager
                )
            }
        }
    }
}

private fun isValidWalletAddress(input: String): Boolean {
    val w = input.trim()
    val solRegex = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
    return solRegex.matches(w)
}

private fun shortWallet(wallet: String): String {
    val w = wallet.trim()
    if (w.length <= 10) return w
    return "${w.take(4)}…${w.takeLast(4)}"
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
    pos.protocol == "kamino" -> {
        val borrow = pos.borrowSymbol
        if (!borrow.isNullOrBlank()) "Kamino · ${pos.collateralSymbol} / $borrow"
        else "Kamino · ${pos.collateralSymbol}"
    }
    pos.protocol == "jupiter-perps" -> "${pos.marketSymbol}-PERP"
    pos.protocol == "nft-sol" -> pos.marketSymbol.ifBlank { pos.collectionName ?: "NFT Listing" }
    pos.protocol == "solana-wallet" -> pos.marketSymbol
    else -> pos.marketSymbol
}

private fun friendlyRightValue(pos: MonitoredPosition): String = when (pos.protocol) {
    "nft-sol" -> "${"%.2f".format(pos.listedPriceSol ?: pos.markPriceUsd)} SOL"
    "kamino" -> {
        val ltv = pos.currentLtvPct
        if (ltv != null) "${"%.1f".format(ltv)}% LTV" else "${"%.1f".format(pos.distanceToLiqPct)}%"
    }
    "solana-wallet" -> formatUsd(pos.sizeUsd)
    else -> "${"%.1f".format(pos.distanceToLiqPct)}% to liq"
}

private fun cardGradient(pos: MonitoredPosition): List<Color> = when {
    pos.protocol == "kamino" -> when {
        pos.riskLevel == "CRITICAL" -> listOf(Color(0xFFFF5349), Color(0xFFFF7A59))
        pos.riskLevel == "WARNING" -> listOf(Color(0xFFF59E0B), Color(0xFFFBBF24))
        else -> listOf(Color(0xFF4F46E5), Color(0xFF6366F1))
    }
    pos.protocol == "jupiter-perps" -> when {
        pos.distanceToLiqPct <= 5.0 -> listOf(Color(0xFFFF5349), Color(0xFFFF7A59))
        pos.distanceToLiqPct <= 12.0 -> listOf(Color(0xFFF59E0B), Color(0xFFFBBF24))
        else -> listOf(Color(0xFF10B981), Color(0xFF34D399))
    }
    pos.protocol == "nft-sol" -> listOf(Color(0xFFFF5349), Color(0xFFFF7A59))
    pos.marketSymbol.equals("SOL", true) -> listOf(Color(0xFF7C3AED), Color(0xFF2DD4BF))
    pos.marketSymbol.equals("USDC", true) -> listOf(Color(0xFF2563EB), Color(0xFF60A5FA))
    pos.marketSymbol.equals("BONK", true) -> listOf(Color(0xFFF59E0B), Color(0xFFFB923C))
    pos.marketSymbol.equals("BTC", true) -> listOf(Color(0xFFF7931A), Color(0xFFFFB347))
    pos.marketSymbol.equals("JUP", true) -> listOf(Color(0xFF10B981), Color(0xFF34D399))
    else -> listOf(BrandBlue, BrandBlueLight)
}

private fun protocolGradient(protocol: String): List<Color> = when (protocol) {
    "kamino" -> listOf(Color(0xFF4F46E5), Color(0xFF6366F1))
    "jupiter-perps" -> listOf(Color(0xFF10B981), Color(0xFF34D399))
    "nft-sol" -> listOf(Color(0xFFFF5349), Color(0xFFFF7A59))
    "solana-wallet" -> listOf(Color(0xFF7C3AED), Color(0xFF2DD4BF))
    else -> listOf(BrandBlue, BrandBlueLight)
}

private fun protocolDisplayName(protocol: String): String = when (protocol) {
    "kamino" -> "Kamino Lend"
    "jupiter-perps" -> "Jupiter Perps"
    "nft-sol" -> "Magic Eden Listings"
    "solana-wallet" -> "Solana Wallet"
    else -> protocol
}

private fun cardBarFill(pos: MonitoredPosition): Float = when (pos.protocol) {
    "kamino" -> {
        val cur = pos.currentLtvPct ?: 0.0
        val max = (pos.liquidationLtvPct ?: 80.0).coerceAtLeast(1.0)
        (cur / max).toFloat().coerceIn(0.14f, 0.96f)
    }
    "nft-sol", "solana-wallet" -> (pos.progressScore / 100f).coerceIn(0.20f, 0.95f)
    else -> (1f - (pos.distanceToLiqPct / 22.0).toFloat()).coerceIn(0.20f, 0.96f)
}

private data class PosNotifOption(
    val key: String,
    val label: String
)

private fun availableModesFor(pos: MonitoredPosition): List<PosNotifOption> = when (pos.protocol) {
    "jupiter-perps", "kamino" -> listOf(
        PosNotifOption("live_bar", "Live Position"),
        PosNotifOption("liquidation", "Liquidation")
    )
    "nft-sol" -> listOf(
        PosNotifOption("nft_sold", "NFT Sold"),
        PosNotifOption("live_bar", "Live Listing"),
        PosNotifOption("floor_move", "Floor Move")
    )
    else -> listOf(
        PosNotifOption("price_move", "Price Move"),
        PosNotifOption("live_bar", "Live Price")
    )
}

private fun defaultModesFor(pos: MonitoredPosition): Set<String> = when (pos.protocol) {
    "jupiter-perps", "kamino" -> setOf("live_bar", "liquidation")
    "nft-sol" -> setOf("nft_sold", "floor_move")
    else -> setOf("price_move")
}

private fun encodePositionModes(
    enabledIds: Set<String>,
    positions: List<MonitoredPosition>,
    modesMap: Map<String, Set<String>>
): String {
    return enabledIds.mapNotNull { id ->
        val pos = positions.find { it.id == id }
        val modes = modesMap[id] ?: pos?.let { defaultModesFor(it) } ?: emptySet()
        if (modes.isEmpty()) null else "$id:${modes.joinToString("+")}"
    }.joinToString(",")
}

private fun decodePositionModes(raw: String?): Map<String, Set<String>> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = mutableMapOf<String, Set<String>>()
    for (entry in raw.split(",")) {
        val idx = entry.indexOf(':')
        if (idx <= 0) continue
        val id = entry.substring(0, idx).trim()
        val modes = entry.substring(idx + 1).split("+").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (id.isNotEmpty()) out[id] = modes
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPalApp(
    activityResultSender: ActivityResultSender,
    mwaManager: SolanaMwaManager
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("pushpal_prefs", Context.MODE_PRIVATE) }

    val snapshot by PulseRepository.snapshot.collectAsState()
    val isMonitoring by PulseRepository.isMonitoring.collectAsState()

    var savedWallet by remember { mutableStateOf(prefs.getString("saved_wallet", "") ?: "") }
    var connectedViaMwa by remember { mutableStateOf(prefs.getBoolean("connected_via_mwa", false)) }
    var serverUrl by remember {
        mutableStateOf(BuildConfig.DEFAULT_SERVER_URL)
    }
    var thresholdPct by remember { mutableFloatStateOf(prefs.getFloat("threshold", 10f)) }

    // Persisted per-position notification toggle set
    var enabledPositionIds by remember {
        val stored = prefs.getStringSet("enabled_position_ids", null)?.toSet() ?: emptySet()
        mutableStateOf(stored)
    }
    // Persisted per-position notification types: positionId -> Set<modeKey>
    var positionModes by remember {
        mutableStateOf(decodePositionModes(prefs.getString("position_modes_csv", "")))
    }
    var hasConfiguredPrefs by remember {
        mutableStateOf(prefs.getBoolean("has_configured_prefs", false))
    }

    var currentScreen by remember { mutableStateOf(AppScreen.SPLASH) }
    var isEditingFromHome by remember { mutableStateOf(false) }

    // Wallet Paste / Connect screen state
    var walletInput by remember { mutableStateOf(savedWallet) }
    var isScanning by remember { mutableStateOf(false) }
    var isConnectingWallet by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }

    // Home state
    var activeTab by remember { mutableStateOf(FilterTab.ALL) }
    var selectedPosition by remember { mutableStateOf<MonitoredPosition?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(2200)
            toastMsg = null
        }
    }

    fun computeEnabledApps(positions: List<MonitoredPosition>, enabledIds: Set<String>): Set<String> {
        return positions.filter { it.id in enabledIds }.map { it.protocol }.toSet()
    }

    fun persistAlertConfig(
        wallet: String,
        enabledIds: Set<String>,
        threshold: Float,
        modesMap: Map<String, Set<String>> = positionModes,
        positions: List<MonitoredPosition> = snapshot?.positions ?: emptyList()
    ) {
        val encoded = encodePositionModes(enabledIds, positions, modesMap)
        prefs.edit()
            .putString("saved_wallet", wallet.trim())
            .putString("serverUrl", serverUrl.trim())
            .putFloat("threshold", threshold)
            .putStringSet("enabled_position_ids", enabledIds)
            .putString("position_modes_csv", encoded)
            .putBoolean("has_configured_prefs", true)
            .apply()
    }

    fun launchMonitor(
        wallet: String = savedWallet,
        enabledIds: Set<String> = enabledPositionIds,
        positions: List<MonitoredPosition> = snapshot?.positions ?: emptyList(),
        modesMap: Map<String, Set<String>> = positionModes
    ) {
        if (wallet.isBlank()) return
        val enabledApps = computeEnabledApps(positions, enabledIds)
        val encodedModes = encodePositionModes(enabledIds, positions, modesMap)
        val intent = Intent(context, LiqPulseMonitorService::class.java).apply {
            action = LiqPulseMonitorService.ACTION_START
            putExtra(LiqPulseMonitorService.EXTRA_SERVER_URL, serverUrl.trim())
            putExtra(LiqPulseMonitorService.EXTRA_WALLET, wallet.trim())
            putExtra(LiqPulseMonitorService.EXTRA_THRESHOLD, thresholdPct.roundToInt())
            putExtra(LiqPulseMonitorService.EXTRA_APPS, enabledApps.joinToString(","))
            putExtra(LiqPulseMonitorService.EXTRA_POSITIONS, enabledIds.joinToString(","))
            putExtra(LiqPulseMonitorService.EXTRA_POS_MODES, encodedModes)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopMonitor() {
        context.startService(
            Intent(context, LiqPulseMonitorService::class.java).apply {
                action = LiqPulseMonitorService.ACTION_STOP
            }
        )
    }

    var pendingStartAfterPerm by remember { mutableStateOf(false) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingStartAfterPerm) {
            pendingStartAfterPerm = false
            launchMonitor()
        } else if (!granted) {
            pendingStartAfterPerm = false
            toastMsg = "Enable notifications"
        }
    }

    fun requestAndStartMonitor(
        wallet: String = savedWallet,
        enabledIds: Set<String> = enabledPositionIds,
        positions: List<MonitoredPosition> = snapshot?.positions ?: emptyList()
    ) {
        if (enabledIds.isEmpty()) {
            stopMonitor()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingStartAfterPerm = true
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchMonitor(wallet, enabledIds, positions)
        }
    }

    fun toggleLiveBar() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (isMonitoring) {
            stopMonitor()
        } else {
            if (enabledPositionIds.isEmpty()) {
                toastMsg = "Switch on a position first"
                isEditingFromHome = true
                currentScreen = AppScreen.CONFIGURE_ALERTS
            } else {
                requestAndStartMonitor()
            }
        }
    }

    fun toggleSinglePosition(pos: MonitoredPosition) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val next = if (pos.id in enabledPositionIds) {
            enabledPositionIds - pos.id
        } else {
            enabledPositionIds + pos.id
        }
        enabledPositionIds = next
        persistAlertConfig(savedWallet, next, thresholdPct)
        val allPos = snapshot?.positions ?: emptyList()
        if (isMonitoring) {
            if (next.isEmpty()) {
                stopMonitor()
            } else {
                launchMonitor(savedWallet, next, allPos)
            }
        }
    }

    fun scanWallet(address: String, fromMwa: Boolean = false) {
        val clean = address.trim()
        if (!isValidWalletAddress(clean)) {
            scanError = "Enter a valid Solana wallet address"
            return
        }
        scanError = null
        isScanning = true
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) {
                    PulseRepository.fetchSnapshotOnce(serverUrl, clean)
                }
                isScanning = false
                connectedViaMwa = fromMwa
                prefs.edit().putBoolean("connected_via_mwa", fromMwa).apply()
                savedWallet = clean
                NotificationHelper.clearAlertDedupeForWalletChange()

                if (snap.positions.isEmpty()) {
                    if (fromMwa) {
                        // Connected & signed via MWA — enter Home cleanly even on an empty test wallet
                        enabledPositionIds = emptySet()
                        positionModes = emptyMap()
                        hasConfiguredPrefs = true
                        persistAlertConfig(clean, emptySet(), thresholdPct, emptyMap(), emptyList())
                        currentScreen = AppScreen.HOME
                        toastMsg = "Wallet verified via MWA ✓"
                    } else {
                        scanError = "No active positions found on this wallet"
                    }
                    return@launch
                }
                // Pre-enable all newly discovered positions with their smart per-position default alert types
                enabledPositionIds = snap.positions.map { it.id }.toSet()
                positionModes = snap.positions.associate { it.id to defaultModesFor(it) }
                hasConfiguredPrefs = false
                isEditingFromHome = false
                currentScreen = AppScreen.CONFIGURE_ALERTS
                if (fromMwa) toastMsg = "Wallet verified via MWA ✓"
            } catch (_: Exception) {
                isScanning = false
                scanError = "Could not reach PushPal server"
            }
        }
    }

    fun connectMwaWallet() {
        scanError = null
        isConnectingWallet = true
        scope.launch {
            when (val outcome = mwaManager.connectAndSign(activityResultSender)) {
                is MwaConnectOutcome.Success -> {
                    isConnectingWallet = false
                    walletInput = outcome.walletAddress
                    scanWallet(outcome.walletAddress, fromMwa = true)
                }
                is MwaConnectOutcome.Error -> {
                    isConnectingWallet = false
                    scanError = outcome.message
                }
            }
        }
    }

    // Splash auto-transition
    LaunchedEffect(currentScreen) {
        if (currentScreen == AppScreen.SPLASH) {
            delay(1050)
            if (savedWallet.isNotBlank() && hasConfiguredPrefs) {
                currentScreen = AppScreen.HOME
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            PulseRepository.fetchSnapshotOnce(
                                serverUrl,
                                savedWallet,
                                enabledPositionIds = enabledPositionIds
                            )
                        }
                    } catch (_: Exception) {
                        toastMsg = "Offline"
                    }
                }
            } else {
                currentScreen = AppScreen.PASTE_WALLET
            }
        }
    }

    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            if (targetState == AppScreen.SPLASH || initialState == AppScreen.SPLASH) {
                fadeIn(tween(320)) togetherWith fadeOut(tween(240))
            } else {
                (fadeIn(tween(240)) + slideInHorizontally(tween(260)) { it / 12 }) togetherWith
                    (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { -it / 16 })
            }
        },
        label = "screenFlow"
    ) { screen ->
        when (screen) {
            AppScreen.SPLASH -> {
                PushPalSplashScreen()
            }

            AppScreen.PASTE_WALLET -> {
                PasteWalletScreen(
                    walletInput = walletInput,
                    canGoBack = savedWallet.isNotBlank() && hasConfiguredPrefs,
                    isScanning = isScanning,
                    isConnectingWallet = isConnectingWallet,
                    errorMessage = scanError,
                    onWalletChange = {
                        walletInput = it
                        scanError = null
                    },
                    onConnectWallet = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        connectMwaWallet()
                    },
                    onPasteClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                        if (!clip.isNullOrBlank()) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            walletInput = clip
                            scanError = null
                        } else {
                            scanError = "Clipboard is empty — copy a Solana address"
                        }
                    },
                    onPasteAndScan = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                        if (!clip.isNullOrBlank()) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            walletInput = clip
                            scanError = null
                            scanWallet(clip, fromMwa = false)
                        } else {
                            scanError = "Copy a Solana wallet address to clipboard first"
                        }
                    },
                    onBack = { currentScreen = AppScreen.HOME },
                    onFindPositions = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scanWallet(walletInput, fromMwa = false)
                    }
                )
            }

            AppScreen.CONFIGURE_ALERTS -> {
                val positions = snapshot?.positions ?: emptyList()
                ConfigureAlertsScreen(
                    wallet = savedWallet,
                    positions = positions,
                    enabledPositionIds = enabledPositionIds,
                    positionModes = positionModes,
                    thresholdPct = thresholdPct,
                    isEditingFromHome = isEditingFromHome,
                    onBack = {
                        currentScreen = if (isEditingFromHome) AppScreen.HOME else AppScreen.PASTE_WALLET
                    },
                    onChangeWallet = {
                        walletInput = savedWallet
                        currentScreen = AppScreen.PASTE_WALLET
                    },
                    onTogglePositionMode = { pos, modeKey ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val cur = positionModes[pos.id] ?: defaultModesFor(pos)
                        val next = if (modeKey in cur) cur - modeKey else cur + modeKey
                        positionModes = positionModes + (pos.id to next)
                        if (next.isEmpty()) {
                            enabledPositionIds = enabledPositionIds - pos.id
                        } else if (pos.id !in enabledPositionIds) {
                            enabledPositionIds = enabledPositionIds + pos.id
                        }
                    },
                    onToggleApp = { protocol, enable ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val appIds = positions.filter { it.protocol == protocol }.map { it.id }.toSet()
                        enabledPositionIds = if (enable) {
                            enabledPositionIds + appIds
                        } else {
                            enabledPositionIds - appIds
                        }
                    },
                    onTogglePosition = { posId, enable ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        enabledPositionIds = if (enable) {
                            enabledPositionIds + posId
                        } else {
                            enabledPositionIds - posId
                        }
                    },
                    onThresholdChange = { thresholdPct = it },
                    onConfirm = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        hasConfiguredPrefs = true
                        persistAlertConfig(savedWallet, enabledPositionIds, thresholdPct)
                        val enabledApps = computeEnabledApps(positions, enabledPositionIds)
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    PulseRepository.fetchSnapshotOnce(
                                        serverUrl,
                                        savedWallet,
                                        enabledApps = enabledApps,
                                        enabledPositionIds = enabledPositionIds
                                    )
                                }
                            } catch (_: Exception) {
                                // continue with cached snapshot
                            }
                        }
                        requestAndStartMonitor(savedWallet, enabledPositionIds, positions)
                        currentScreen = AppScreen.HOME
                        toastMsg = if (enabledPositionIds.isNotEmpty()) {
                            "Alerts active (${enabledPositionIds.size})"
                        } else {
                            "All alerts muted"
                        }
                    }
                )
            }

            AppScreen.HOME -> {
                PushPalHomeScreen(
                    wallet = savedWallet,
                    connectedViaMwa = connectedViaMwa,
                    snapshot = snapshot,
                    isMonitoring = isMonitoring,
                    activeTab = activeTab,
                    enabledPositionIds = enabledPositionIds,
                    toastMsg = toastMsg,
                    onTabChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeTab = it
                    },
                    onToggleLiveBar = { toggleLiveBar() },
                    onOpenWalletSwitcher = {
                        walletInput = savedWallet
                        scanError = null
                        currentScreen = AppScreen.PASTE_WALLET
                    },
                    onOpenAlertRules = {
                        isEditingFromHome = true
                        currentScreen = AppScreen.CONFIGURE_ALERTS
                    },
                    onSelectPosition = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedPosition = it
                    },
                    onTogglePositionBell = { toggleSinglePosition(it) },
                    onSendTestAlert = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scope.launch {
                            try {
                                val allPos = snapshot?.positions ?: emptyList()
                                val enabledApps = computeEnabledApps(allPos, enabledPositionIds)
                                val alert = withContext(Dispatchers.IO) {
                                    PulseRepository.triggerServerTestAlert(
                                        serverUrl,
                                        savedWallet,
                                        enabledApps = enabledApps,
                                        enabledPositionIds = enabledPositionIds
                                    )
                                }
                                NotificationHelper.showCriticalAlert(context, alert, force = true)
                                toastMsg = "Push sent!"
                            } catch (_: Exception) {
                                toastMsg = "Alert failed"
                            }
                        }
                    }
                )
            }
        }
    }

    // Position Detail + Sparkline + Per-Position Notification Types + 1-Tap Rescue Sheet
    selectedPosition?.let { pos ->
        val isAlertOn = pos.id in enabledPositionIds
        val activePosModes = positionModes[pos.id] ?: defaultModesFor(pos)
        ModalBottomSheet(
            onDismissRequest = { selectedPosition = null },
            containerColor = CardWhite,
            dragHandle = { BottomSheetDefaults.DragHandle(color = ChipIdle) }
        ) {
            LightRescueSheet(
                pos = pos,
                isAlertEnabled = isAlertOn,
                activeModes = activePosModes,
                onToggleAlert = { toggleSinglePosition(pos) },
                onToggleMode = { modeKey ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val cur = positionModes[pos.id] ?: defaultModesFor(pos)
                    val next = if (modeKey in cur) cur - modeKey else cur + modeKey
                    val nextMap = positionModes + (pos.id to next)
                    positionModes = nextMap
                    val nextEnabled = if (next.isEmpty()) enabledPositionIds - pos.id else enabledPositionIds + pos.id
                    enabledPositionIds = nextEnabled
                    val allPos = snapshot?.positions ?: emptyList()
                    persistAlertConfig(savedWallet, nextEnabled, thresholdPct, nextMap, allPos)
                    if (isMonitoring) {
                        if (nextEnabled.isEmpty()) stopMonitor() else launchMonitor(savedWallet, nextEnabled, allPos, nextMap)
                    }
                },
                onRescue = {
                    selectedPosition = null
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pos.rescueUrl)))
                }
            )
        }
    }
}

// =====================================================================
// 1. ANIMATED SPLASH SCREEN
// =====================================================================
@Composable
private fun PushPalSplashScreen() {
    val scale = remember { Animatable(0.72f) }
    val alpha = remember { Animatable(0f) }

    val pulseTransition = rememberInfiniteTransition(label = "splashPulse")
    val pulseRadius by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseRadius"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    LaunchedEffect(Unit) {
        launch {
            scale.animateTo(
                1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            alpha.animateTo(1f, animationSpec = tween(420))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFFE8F0FF), BgCloud),
                    radius = 900f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.alpha(alpha.value)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .scale(pulseRadius)
                        .clip(RoundedCornerShape(34.dp))
                        .background(BrandBlue.copy(alpha = pulseAlpha))
                )
                Image(
                    painter = painterResource(id = R.drawable.ic_pushpal_brand),
                    contentDescription = "PushPal",
                    modifier = Modifier
                        .size(104.dp)
                        .scale(scale.value)
                        .shadow(
                            elevation = 22.dp,
                            shape = RoundedCornerShape(30.dp),
                            ambientColor = BrandBlue.copy(alpha = 0.32f),
                            spotColor = BrandBlue.copy(alpha = 0.32f)
                        )
                        .clip(RoundedCornerShape(30.dp))
                )
            }

            Text(
                text = "PushPal",
                fontFamily = ExpressiveDisplayFont,
                fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1.1).sp,
                color = InkDark
            )
        }
    }
}

// =====================================================================
// 2. SOLANA-ONLY ANIMATED FUNNEL LANDING & WALLET PASTE SCREEN
// =====================================================================
private data class FunnelPreviewItem(
    val protocol: String,
    val app: String,
    val title: String,
    val metric: String,
    val fill: Float,
    val colors: List<Color>
)

@Composable
private fun SolanaFunnelHeroStage(
    activeIndex: Int,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val previews = remember {
        listOf(
            FunnelPreviewItem(
                protocol = "kamino",
                app = "Kamino",
                title = "Kamino · SOL Vault",
                metric = "4.2% to liq",
                fill = 0.80f,
                colors = listOf(Color(0xFF4F46E5), Color(0xFF6366F1))
            ),
            FunnelPreviewItem(
                protocol = "jupiter-perps",
                app = "Jupiter",
                title = "BTC-PERP · 34× Long",
                metric = "2.2% to liq",
                fill = 0.90f,
                colors = listOf(Color(0xFF10B981), Color(0xFF34D399))
            ),
            FunnelPreviewItem(
                protocol = "nft-sol",
                app = "Magic Eden",
                title = "Mad Lads #6888 · Listed",
                metric = "Sale Alert",
                fill = 0.84f,
                colors = listOf(Color(0xFFE11D48), Color(0xFFF43F5E))
            ),
            FunnelPreviewItem(
                protocol = "solana-wallet",
                app = "Solana",
                title = "SOL · Price Pulse",
                metric = "LIVE",
                fill = 0.66f,
                colors = listOf(Color(0xFF7C3AED), Color(0xFF2DD4BF))
            )
        )
    }

    val active = previews[activeIndex % previews.size]
    val nextUp = previews[(activeIndex + 1) % previews.size]
    val accentColor by animateColorAsState(
        targetValue = active.colors.first(),
        animationSpec = tween(420),
        label = "funnelAccent"
    )

    val inf = rememberInfiniteTransition(label = "funnelFlow")
    val packetT by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isScanning) 800 else 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "packetT"
    )
    val bobOffset by inf.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bobOffset"
    )
    val hubPulse by inf.animateFloat(
        initialValue = 1f,
        targetValue = 1.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hubPulse"
    )
    val hubPulseAlpha by inf.animateFloat(
        initialValue = 0.30f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hubPulseAlpha"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(30.dp),
                ambientColor = accentColor.copy(alpha = 0.18f),
                spotColor = accentColor.copy(alpha = 0.14f)
            ),
        shape = RoundedCornerShape(30.dp),
        color = CardWhite
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accentColor.copy(alpha = 0.08f),
                            CardWhite,
                            BgCloud.copy(alpha = 0.65f)
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Row 1: 4 Jewel-Crisp Solana Protocol Source Orbs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    previews.forEachIndexed { idx, item ->
                        val isCurrent = idx == activeIndex % previews.size
                        val orbScale by animateFloatAsState(
                            targetValue = if (isCurrent || isScanning) 1.12f else 0.92f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "orbScale$idx"
                        )
                        val orbColors = if (isCurrent || isScanning) {
                            item.colors
                        } else {
                            item.colors.map { it.copy(alpha = 0.62f) }
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(54.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isCurrent || isScanning) {
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                            .background(item.colors.first().copy(alpha = 0.16f))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .scale(orbScale)
                                ) {
                                    PlatformLogoBadge(protocol = item.protocol, sizeDp = 44)
                                }
                            }
                            Text(
                                text = item.app,
                                fontFamily = RoundedDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCurrent) InkDark else InkMuted
                            )
                        }
                    }
                }

                // Row 2: Expanded Flowing Signal Funnel Canvas + Central PushPal Hub
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 96.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val startXs = listOf(w * 0.14f, w * 0.38f, w * 0.62f, w * 0.86f)
                        val hubX = w * 0.5f
                        val hubY = h * 0.50f
                        val activeIdx = activeIndex % previews.size

                        fun cubicPoint(
                            p0: Offset,
                            p1: Offset,
                            p2: Offset,
                            p3: Offset,
                            t: Float
                        ): Offset {
                            val u = 1f - t
                            val tt = t * t
                            val uu = u * u
                            val uuu = uu * u
                            val ttt = tt * t
                            val x = uuu * p0.x + 3 * uu * t * p1.x + 3 * u * tt * p2.x + ttt * p3.x
                            val y = uuu * p0.y + 3 * uu * t * p1.y + 3 * u * tt * p2.y + ttt * p3.y
                            return Offset(x, y)
                        }

                        startXs.forEachIndexed { idx, sx ->
                            val p0 = Offset(sx, 2.dp.toPx())
                            val p1 = Offset(sx, h * 0.36f)
                            val p2 = Offset(hubX, h * 0.22f)
                            val p3 = Offset(hubX, hubY)

                            val path = Path().apply {
                                moveTo(p0.x, p0.y)
                                cubicTo(p1.x, p1.y, p2.x, p2.y, p3.x, p3.y)
                            }
                            val isActiveCurve = idx == activeIdx || isScanning
                            drawPath(
                                path = path,
                                color = if (isActiveCurve) {
                                    previews[idx].colors.first().copy(alpha = 0.48f)
                                } else {
                                    ChipIdle
                                },
                                style = Stroke(
                                    width = if (isActiveCurve) 2.6.dp.toPx() else 1.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            )

                            if (isActiveCurve) {
                                val t1 = (packetT + idx * 0.17f) % 1f
                                val pt = cubicPoint(p0, p1, p2, p3, t1)
                                drawCircle(
                                    color = previews[idx].colors.first().copy(alpha = 0.28f),
                                    radius = 8.dp.toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = previews[idx].colors.first(),
                                    radius = 4.dp.toPx(),
                                    center = pt
                                )
                            }
                        }

                        // Output beam into the live notification stack
                        drawLine(
                            color = accentColor.copy(alpha = 0.55f),
                            start = Offset(hubX, hubY),
                            end = Offset(hubX, h),
                            strokeWidth = 2.8.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        val dropY = hubY + (h - hubY) * packetT
                        drawCircle(
                            color = accentColor.copy(alpha = 0.25f),
                            radius = 7.dp.toPx(),
                            center = Offset(hubX, dropY)
                        )
                        drawCircle(
                            color = accentColor,
                            radius = 3.8.dp.toPx(),
                            center = Offset(hubX, dropY)
                        )
                    }

                    // Pulsing PushPal Center Hub
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .scale(hubPulse)
                                .clip(RoundedCornerShape(15.dp))
                                .background(accentColor.copy(alpha = hubPulseAlpha))
                        )
                        Image(
                            painter = painterResource(id = R.drawable.ic_pushpal_brand),
                            contentDescription = "PushPal Hub",
                            modifier = Modifier
                                .size(44.dp)
                                .shadow(
                                    elevation = 10.dp,
                                    shape = RoundedCornerShape(14.dp),
                                    ambientColor = BrandBlue.copy(alpha = 0.35f),
                                    spotColor = BrandBlue.copy(alpha = 0.35f)
                                )
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                }

                // Row 3: Depth-Stacked Live Seeker Notification Bar Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    // Subtle peeking queued alert behind the active bar
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .offset(y = (11 + bobOffset * 0.4f).dp)
                            .alpha(0.55f),
                        shape = RoundedCornerShape(20.dp),
                        color = BgCloud
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PlatformLogoBadge(protocol = nextUp.protocol, sizeDp = 34)
                            Text(
                                text = nextUp.title,
                                fontFamily = RoundedDisplayFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkMuted
                            )
                        }
                    }

                    // Front Levitating Live Notification Card
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset(y = bobOffset.dp)
                            .shadow(
                                elevation = 14.dp,
                                shape = RoundedCornerShape(22.dp),
                                ambientColor = accentColor.copy(alpha = 0.25f),
                                spotColor = accentColor.copy(alpha = 0.16f)
                            ),
                        shape = RoundedCornerShape(22.dp),
                        color = CardWhite
                    ) {
                        AnimatedContent(
                            targetState = active,
                            transitionSpec = {
                                (fadeIn(tween(260)) + slideInVertically(tween(280)) { it / 3 }) togetherWith
                                    (fadeOut(tween(180)) + slideOutVertically(tween(220)) { -it / 3 })
                            },
                            label = "notifPreview"
                        ) { item ->
                            val animatedFill by animateFloatAsState(
                                targetValue = item.fill,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "previewFill"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                PlatformLogoBadge(protocol = item.protocol, sizeDp = 38)

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.title,
                                            fontFamily = ExpressiveDisplayFont,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = InkDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.metric,
                                            fontFamily = MonoFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = item.colors.first()
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(CircleShape)
                                            .background(TrackSoft)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(animatedFill)
                                                .clip(CircleShape)
                                                .background(Brush.horizontalGradient(item.colors))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasteWalletScreen(
    walletInput: String,
    canGoBack: Boolean,
    isScanning: Boolean,
    isConnectingWallet: Boolean,
    errorMessage: String?,
    onWalletChange: (String) -> Unit,
    onConnectWallet: () -> Unit,
    onPasteClick: () -> Unit,
    onPasteAndScan: () -> Unit,
    onBack: () -> Unit,
    onFindPositions: () -> Unit
) {
    val isValid = isValidWalletAddress(walletInput)
    var funnelTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2500)
            funnelTick += 1
        }
    }

    val activeStep = when {
        isScanning -> 1
        isValid -> 0
        else -> funnelTick % 3
    }
    val steps = listOf("Drop Key", "Flip Alerts", "Live Bar")
    val stageTintColors = listOf(
        Color(0xFF4F46E5),
        Color(0xFF10B981),
        Color(0xFFFF5349),
        Color(0xFF7C3AED)
    )
    val ambientTint by animateColorAsState(
        targetValue = stageTintColors[funnelTick % stageTintColors.size],
        animationSpec = tween(600),
        label = "bgTint"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        ambientTint.copy(alpha = 0.09f),
                        BgCloud,
                        Color(0xFFEAF0FC)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(top = 14.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    if (canGoBack) {
                        Surface(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBack),
                            shape = CircleShape,
                            color = CardWhite
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = InkDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pushpal_brand),
                            contentDescription = "PushPal",
                            modifier = Modifier
                                .size(38.dp)
                                .shadow(
                                    elevation = 8.dp,
                                    shape = RoundedCornerShape(12.dp),
                                    ambientColor = BrandBlue.copy(alpha = 0.28f),
                                    spotColor = BrandBlue.copy(alpha = 0.28f)
                                )
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text(
                        text = "PushPal",
                        fontFamily = ExpressiveDisplayFont,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.7).sp,
                        color = InkDark
                    )
                }

                // Solana-only pill badge
                Surface(
                    shape = CircleShape,
                    color = CardWhite
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF9945FF), Color(0xFF14F195))
                                    )
                                )
                        )
                        Text(
                            text = "Solana",
                            fontFamily = ExpressiveDisplayFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkDark
                        )
                    }
                }
            }

            // 2. Bold Expressive Editorial Headline
            Column(
                modifier = Modifier.padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                Text(
                    text = "Stay ahead of",
                    fontFamily = ExpressiveDisplayFont,
                    fontSize = 36.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1.4).sp,
                    color = InkDark
                )
                Text(
                    text = "liquidation.",
                    style = TextStyle(
                        fontFamily = ExpressiveDisplayFont,
                        fontSize = 36.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-1.4).sp,
                        brush = Brush.horizontalGradient(
                            listOf(BrandBlue, Color(0xFF6366F1), Color(0xFF9333EA))
                        )
                    )
                )
            }

            // 3. Expanded Kinetic Signal Funnel Stage (fills middle viewport!)
            SolanaFunnelHeroStage(
                activeIndex = funnelTick,
                isScanning = isScanning,
                modifier = Modifier.weight(1f)
            )

            // 4. 3-Step Kinetic Funnel Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                steps.forEachIndexed { idx, label ->
                    val highlighted = idx == activeStep
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        color = if (highlighted) InkDark else CardWhite
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = ExpressiveDisplayFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (highlighted) Color.White else InkMuted
                            )
                        }
                    }
                }
            }

            // 5. Floating Bottom Wallet Dock: Connect Wallet (MWA) + Paste Wallet (Read-Only)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 16.dp,
                        shape = RoundedCornerShape(28.dp),
                        ambientColor = Color(0x1A181A20),
                        spotColor = Color(0x12181A20)
                    ),
                shape = RoundedCornerShape(28.dp),
                color = CardWhite
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Option A: Official Solana Mobile Wallet Adapter (Connect + Sign)
                    val busy = isScanning || isConnectingWallet
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .shadow(
                                elevation = 12.dp,
                                shape = CircleShape,
                                ambientColor = BrandBlue.copy(alpha = 0.35f),
                                spotColor = BrandBlue.copy(alpha = 0.35f)
                            )
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(listOf(BrandBlue, Color(0xFF4F46E5)))
                            )
                            .clickable(enabled = !busy, onClick = onConnectWallet),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isConnectingWallet) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(19.dp),
                                    color = Color.White,
                                    strokeWidth = 2.4.dp
                                )
                                Text(
                                    text = "Connecting wallet…",
                                    fontFamily = ExpressiveDisplayFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.3).sp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                                Text(
                                    text = "Connect Wallet",
                                    fontFamily = ExpressiveDisplayFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.3).sp,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // Crisp divider between Connect Wallet & Read-Only Paste
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f), color = TrackSoft)
                        Text(
                            text = "or paste read-only",
                            fontFamily = RoundedDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkMuted
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f), color = TrackSoft)
                    }

                    // Option B: Read-Only Paste Solana Address + Scan
                    OutlinedTextField(
                        value = walletInput,
                        onValueChange = onWalletChange,
                        placeholder = {
                            Text(
                                text = "Paste Solana public key…",
                                fontFamily = RoundedDisplayFont,
                                fontSize = 14.sp,
                                color = InkMuted
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = MonoFont,
                            fontSize = 13.sp,
                            color = InkDark
                        ),
                        trailingIcon = {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = BrandBlue,
                                    strokeWidth = 2.2.dp
                                )
                            } else if (isValid) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(end = 6.dp)
                                ) {
                                    Surface(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = !busy, onClick = onFindPositions),
                                        shape = CircleShape,
                                        color = InkDark
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Scan",
                                                fontFamily = ExpressiveDisplayFont,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                                contentDescription = "Scan",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            } else if (walletInput.isNotBlank()) {
                                IconButton(onClick = { onWalletChange("") }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = InkMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                Surface(
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .clip(CircleShape)
                                        .clickable(enabled = !busy, onClick = onPasteAndScan),
                                    shape = CircleShape,
                                    color = BrandBlueSoft
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = "Paste & Scan",
                                            tint = BrandBlue,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Paste",
                                            fontFamily = ExpressiveDisplayFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = BrandBlue
                                        )
                                    }
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { if (isValid && !busy) onFindPositions() }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BrandBlue,
                            unfocusedBorderColor = ChipIdle,
                            focusedContainerColor = BgCloud,
                            unfocusedContainerColor = BgCloud
                        )
                    )

                    errorMessage?.let { err ->
                        Text(
                            text = err,
                            fontFamily = RoundedDisplayFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CoralAlert,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 3. CONFIGURE NOTIFICATIONS PER APP & POSITION SCREEN
// =====================================================================
@Composable
private fun ConfigureAlertsScreen(
    wallet: String,
    positions: List<MonitoredPosition>,
    enabledPositionIds: Set<String>,
    positionModes: Map<String, Set<String>>,
    thresholdPct: Float,
    isEditingFromHome: Boolean,
    onBack: () -> Unit,
    onChangeWallet: () -> Unit,
    onTogglePositionMode: (MonitoredPosition, String) -> Unit,
    onToggleApp: (String, Boolean) -> Unit,
    onTogglePosition: (String, Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onConfirm: () -> Unit
) {
    val grouped = remember(positions) {
        positions.groupBy { it.protocol }.entries.toList()
    }
    val enabledCount = positions.count { it.id in enabledPositionIds }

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
                top = 16.dp,
                bottom = 128.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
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
                        Surface(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBack),
                            shape = CircleShape,
                            color = CardWhite
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = InkDark,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Text(
                            text = "Flip Your Alerts",
                            fontFamily = ExpressiveDisplayFont,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.7).sp,
                            color = InkDark
                        )
                    }

                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onChangeWallet),
                        shape = CircleShape,
                        color = BrandBlueSoft
                    ) {
                        Text(
                            text = shortWallet(wallet),
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            fontFamily = MonoFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandBlue
                        )
                    }
                }
            }

            // Grouped App Cards with Master Switch + Individual Positions & Per-Position Notification Type Chips
            items(grouped, key = { it.key }) { (protocol, appPositions) ->
                val anyEnabled = appPositions.any { it.id in enabledPositionIds }
                val activeInApp = appPositions.count { it.id in enabledPositionIds }

                Surface(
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
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // App Master Switch Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ProtocolMiniEmblem(protocol = protocol, sizeDp = 40)
                                Column {
                                    Text(
                                        text = protocolDisplayName(protocol),
                                        fontFamily = RoundedDisplayFont,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = InkDark
                                    )
                                    Text(
                                        text = "$activeInApp/${appPositions.size} on",
                                        fontFamily = RoundedDisplayFont,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (anyEnabled) BrandBlue else InkMuted
                                    )
                                }
                            }

                            Switch(
                                checked = anyEnabled,
                                onCheckedChange = { onToggleApp(protocol, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = BrandBlue,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = ChipIdle,
                                    uncheckedBorderColor = Color.Transparent
                                )
                            )
                        }

                        HorizontalDivider(color = TrackSoft, thickness = 1.dp)

                        // Individual Positions inside this App + Per-Position Notification Type Chips
                        appPositions.forEachIndexed { idx, pos ->
                            val checked = pos.id in enabledPositionIds
                            val activeModes = positionModes[pos.id] ?: defaultModesFor(pos)
                            val modeOptions = availableModesFor(pos)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onTogglePosition(pos.id, !checked) }
                                    .padding(horizontal = 18.dp, vertical = 13.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = friendlyName(pos),
                                            fontFamily = ExpressiveDisplayFont,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (checked) InkDark else InkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = pos.marketLabel,
                                            fontFamily = RoundedDisplayFont,
                                            fontSize = 12.sp,
                                            color = InkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = friendlyRightValue(pos),
                                            fontFamily = MonoFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (checked) InkDark else InkMuted
                                        )

                                        Switch(
                                            checked = checked,
                                            onCheckedChange = { onTogglePosition(pos.id, it) },
                                            modifier = Modifier.scale(0.86f),
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = Color.White,
                                                checkedTrackColor = BrandBlue,
                                                uncheckedThumbColor = Color.White,
                                                uncheckedTrackColor = ChipIdle,
                                                uncheckedBorderColor = Color.Transparent
                                            )
                                        )
                                    }
                                }

                                // Per-position notification type chips directly on this position!
                                if (checked) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(modeOptions, key = { it.key }) { opt ->
                                            val isModeOn = opt.key in activeModes
                                            Surface(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .clickable { onTogglePositionMode(pos, opt.key) },
                                                shape = CircleShape,
                                                color = if (isModeOn) BrandBlue else BgCloud
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(if (isModeOn) Color.White else InkMuted.copy(alpha = 0.45f))
                                                    )
                                                    Text(
                                                        text = opt.label,
                                                        fontFamily = RoundedDisplayFont,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (isModeOn) Color.White else InkMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (idx < appPositions.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 18.dp),
                                    color = TrackSoft,
                                    thickness = 1.dp
                                )
                            }
                        }
                    }
                }
            }

            // Alert Threshold Slider Card
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 10.dp,
                            shape = RoundedCornerShape(24.dp),
                            ambientColor = Color(0x14181A20),
                            spotColor = Color(0x0E181A20)
                        ),
                    shape = RoundedCornerShape(24.dp),
                    color = CardWhite
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Trigger threshold",
                                fontFamily = RoundedDisplayFont,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkDark
                            )
                            Text(
                                text = "${thresholdPct.roundToInt()}%",
                                fontFamily = MonoFont,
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
                }
            }

            item {
                CoinGeckoAttributionFooter()
            }
        }

        // Sticky Bottom Confirm CTA
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, BgCloud.copy(alpha = 0.94f), BgCloud)
                    )
                )
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .shadow(
                        elevation = 14.dp,
                        shape = CircleShape,
                        ambientColor = BrandBlue.copy(alpha = 0.35f),
                        spotColor = BrandBlue.copy(alpha = 0.35f)
                    ),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (enabledCount > 0) BrandBlue else InkDark,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = when {
                        enabledCount == 0 -> "Continue Muted"
                        isEditingFromHome -> "Save Alerts ($enabledCount)"
                        else -> "Turn On Alerts ($enabledCount)"
                    },
                    fontFamily = RoundedDisplayFont,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

// =====================================================================
// 4. PLAYFUL HOME DASHBOARD
// =====================================================================
@Composable
private fun PushPalHomeScreen(
    wallet: String,
    connectedViaMwa: Boolean,
    snapshot: WalletSnapshot?,
    isMonitoring: Boolean,
    activeTab: FilterTab,
    enabledPositionIds: Set<String>,
    toastMsg: String?,
    onTabChange: (FilterTab) -> Unit,
    onToggleLiveBar: () -> Unit,
    onOpenWalletSwitcher: () -> Unit,
    onOpenAlertRules: () -> Unit,
    onSelectPosition: (MonitoredPosition) -> Unit,
    onTogglePositionBell: (MonitoredPosition) -> Unit,
    onSendTestAlert: () -> Unit
) {
    val allPositions = snapshot?.positions ?: emptyList()
    val filteredPositions = remember(allPositions, activeTab) {
        when (activeTab) {
            FilterTab.ALL -> allPositions
            FilterTab.PERPS -> allPositions.filter { it.protocol == "jupiter-perps" || it.protocol == "hyperliquid" }
            FilterTab.LEND -> allPositions.filter { it.protocol == "kamino" || it.protocol == "save" }
            FilterTab.NFTS -> allPositions.filter { it.protocol == "nft-sol" || it.protocol == "nft-opensea" }
            FilterTab.TOKENS -> allPositions.filter { it.protocol == "solana-wallet" }
        }
    }
    val activeCount = allPositions.count { it.id in enabledPositionIds }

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
            // 1. Top Bar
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
                            fontFamily = ExpressiveDisplayFont,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.7).sp,
                            color = InkDark
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onToggleLiveBar),
                            shape = CircleShape,
                            color = if (isMonitoring) MintBg else ChipIdle
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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

                        // App & Position Alert Rules Toggle Button
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(CardWhite)
                                .clickable(onClick = onOpenAlertRules),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Alert Rules",
                                tint = InkDark,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Switch Wallet Button
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFE0E7FF), Color(0xFFDBEAFE))
                                    )
                                )
                                .clickable(onClick = onOpenWalletSwitcher),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountBalanceWallet,
                                contentDescription = "Switch Wallet",
                                tint = BrandBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // 2. Active Wallet & Alert Count Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onOpenWalletSwitcher),
                            shape = CircleShape,
                            color = CardWhite
                        ) {
                            Text(
                                text = shortWallet(wallet),
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                                fontFamily = MonoFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkDark
                            )
                        }
                        if (connectedViaMwa) {
                            Surface(
                                shape = CircleShape,
                                color = MintBg
                            ) {
                                Text(
                                    text = "MWA ✓",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    fontFamily = RoundedDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MintText
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenAlertRules),
                        shape = CircleShape,
                        color = BrandBlueSoft
                    ) {
                        Text(
                            text = "$activeCount/${allPositions.size} alerts on",
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                            fontFamily = RoundedDisplayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandBlue
                        )
                    }
                }
            }

            // 3. Category Filter Chips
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
                                .clickable { onTabChange(tab) },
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

            // 4. Tactile White Position Cards with Inline Per-Position Alert Toggle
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
                                text = if (snapshot == null) "Syncing…" else "No ${activeTab.label.lowercase()} found",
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
                        alertEnabled = pos.id in enabledPositionIds,
                        onClick = { onSelectPosition(pos) },
                        onToggleBell = { onTogglePositionBell(pos) }
                    )
                }
            }

            // Required CoinGecko API Attribution Footer
            item {
                CoinGeckoAttributionFooter()
            }
        }

        // 5. Floating Cobalt Thumb-Zone Action Dock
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
                    onClick = onToggleLiveBar,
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
                        .clickable(onClick = onSendTestAlert),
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
}

// =====================================================================
// REAL OFFICIAL PLATFORM LOGOS, CARDS & DETAIL SHEET
// =====================================================================
@Composable
private fun PlatformLogoBadge(protocol: String, sizeDp: Int = 44) {
    when (protocol) {
        "kamino" -> {
            Image(
                painter = painterResource(id = R.drawable.ic_logo_kamino),
                contentDescription = "Kamino",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
            )
        }
        "jupiter-perps" -> {
            Image(
                painter = painterResource(id = R.drawable.ic_logo_jupiter),
                contentDescription = "Jupiter",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
            )
        }
        "nft-sol" -> {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0B0F)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_logo_magiceden),
                    contentDescription = "Magic Eden",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size((sizeDp * 0.92f).dp)
                        .clip(CircleShape)
                )
            }
        }
        "solana-wallet" -> {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF11131A)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_logo_solana),
                    contentDescription = "Solana",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size((sizeDp * 0.58f).dp)
                )
            }
        }
        else -> {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(protocolGradient(protocol))),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = protocol.take(1).uppercase(),
                    fontFamily = ExpressiveDisplayFont,
                    fontSize = (sizeDp * 0.44f).sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun ProtocolMiniEmblem(protocol: String, sizeDp: Int = 40) {
    PlatformLogoBadge(protocol = protocol, sizeDp = sizeDp)
}

@Composable
private fun PlayfulEmblem(pos: MonitoredPosition, sizeDp: Int = 48) {
    PlatformLogoBadge(protocol = pos.protocol, sizeDp = sizeDp)
}

@Composable
private fun PlayfulPositionCard(
    pos: MonitoredPosition,
    alertEnabled: Boolean,
    onClick: () -> Unit,
    onToggleBell: () -> Unit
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

    val isPerp = pos.protocol == "jupiter-perps"
    val isLend = pos.protocol == "kamino"
    val isNft = pos.protocol == "nft-sol"

    // Crisp status badge right next to the position title
    val badgeText: String?
    val badgeBg: Color
    val badgeFg: Color
    when {
        isPerp -> {
            val isLong = pos.side.equals("long", true)
            badgeText = "${pos.side.uppercase()} ${"%.1f".format(pos.leverage)}×"
            badgeBg = if (isLong) MintBg else Color(0xFFFFE4E2)
            badgeFg = if (isLong) MintText else CoralAlert
        }
        isLend -> {
            val hf = pos.healthFactor
            badgeText = "HF ${"%.2f".format(hf)}"
            badgeBg = when {
                hf <= 1.15 -> Color(0xFFFFE4E2)
                hf <= 1.4 -> Color(0xFFFEF3C7)
                else -> MintBg
            }
            badgeFg = when {
                hf <= 1.15 -> CoralAlert
                hf <= 1.4 -> Color(0xFFD97706)
                else -> MintText
            }
        }
        isNft -> {
            val spread = pos.spreadToFloorPct ?: 99.0
            val atFloor = (pos.floorPriceSol ?: 0.0) > 0 && spread <= 3.0
            badgeText = if (atFloor) "AT FLOOR" else "LISTED"
            badgeBg = if (atFloor) MintBg else Color(0xFFFFEDE8)
            badgeFg = if (atFloor) MintText else CoralAlert
        }
        else -> {
            val ch = pos.pnlPct
            badgeText = "${if (ch >= 0) "+" else ""}${"%.1f".format(ch)}%"
            badgeBg = if (ch >= 0) MintBg else Color(0xFFFFE4E2)
            badgeFg = if (ch >= 0) MintText else CoralAlert
        }
    }

    // Bottom actionable telemetry strip (left + right)
    val leftMeta: String
    val leftMetaColor: Color
    val rightMeta: String
    when {
        isPerp -> {
            val pnlSign = if (pos.pnlUsd >= 0) "+" else "-"
            leftMeta = "PnL $pnlSign${formatUsd(kotlin.math.abs(pos.pnlUsd))} (${if (pos.pnlPct >= 0) "+" else ""}${"%.1f".format(pos.pnlPct)}%)"
            leftMetaColor = if (pos.pnlUsd >= 0) MintText else CoralAlert
            rightMeta = "Mark ${formatUsd(pos.markPriceUsd)} → Liq ${formatUsd(pos.liquidationPriceUsd)}"
        }
        isLend -> {
            leftMeta = "Dep ${formatUsd(pos.collateralUsd)} · Debt ${formatUsd(pos.debtUsd)}"
            leftMetaColor = InkMuted
            val liqLtv = pos.liquidationLtvPct ?: 80.0
            rightMeta = "Liq ${"%.0f".format(liqLtv)}% · ${"%.0f".format(pos.distanceToLiqPct)}% buf"
        }
        isNft -> {
            val fl = pos.floorPriceSol ?: 0.0
            val sp = pos.spreadToFloorPct ?: 0.0
            leftMeta = if (fl > 0) "Floor ${"%.2f".format(fl)} SOL · ${if (sp <= 1.5) "At floor" else "+${"%.0f".format(sp)}%"}" else pos.collectionName ?: "Magic Eden"
            leftMetaColor = InkMuted
            rightMeta = "Notify on sale"
        }
        else -> {
            val qtyStr = pos.marketLabel.substringBefore("·").trim()
            leftMeta = qtyStr
            leftMetaColor = InkMuted
            rightMeta = formatUsd(pos.markPriceUsd)
        }
    }

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (alertEnabled) 1f else 0.56f)
            .shadow(
                elevation = 12.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0x16181A20),
                spotColor = Color(0x10181A20)
            ),
        shape = RoundedCornerShape(24.dp),
        color = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                PlayfulEmblem(pos = pos, sizeDp = 46)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        ) {
                            Text(
                                text = friendlyName(pos),
                                fontFamily = ExpressiveDisplayFont,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp,
                                color = InkDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (badgeText != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = badgeBg
                                ) {
                                    Text(
                                        text = badgeText,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        fontFamily = MonoFont,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeFg
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (alertEnabled) BrandBlueSoft else TrackSoft)
                                .clickable(onClick = onToggleBell),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (alertEnabled) {
                                    Icons.Rounded.NotificationsActive
                                } else {
                                    Icons.Outlined.NotificationsOff
                                },
                                contentDescription = if (alertEnabled) "Alerts On" else "Alerts Muted",
                                tint = if (alertEnabled) BrandBlue else InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(9.dp)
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
                            fontFamily = MonoFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPerp && pos.distanceToLiqPct <= 5.0) CoralAlert else InkDark
                        )
                    }
                }
            }

            // Crisp structured telemetry strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgCloud)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = leftMeta,
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = leftMetaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = rightMeta,
                    fontFamily = MonoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun LightSparklineChart(
    points: List<Double>,
    liqPrice: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (points.size < 4) return@Canvas
        val all = if (liqPrice > 0 && liqPrice < points.max() * 2 && liqPrice > points.min() * 0.5) {
            points + liqPrice
        } else {
            points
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
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        points.forEachIndexed { idx, v ->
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
            center = Offset((points.size - 1) * stepX, yFor(points.last()))
        )
    }
}

@Composable
private fun LightRescueSheet(
    pos: MonitoredPosition,
    isAlertEnabled: Boolean,
    activeModes: Set<String>,
    onToggleAlert: () -> Unit,
    onToggleMode: (String) -> Unit,
    onRescue: () -> Unit
) {
    val accent = cardGradient(pos).first()
    val isNft = pos.protocol == "nft-sol" || pos.protocol == "nft-opensea"
    val isSpot = pos.protocol == "solana-wallet"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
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
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                PlayfulEmblem(pos = pos, sizeDp = 46)
                Column {
                    Text(
                        text = friendlyName(pos),
                        fontFamily = RoundedDisplayFont,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = pos.marketLabel,
                        fontFamily = RoundedDisplayFont,
                        fontSize = 13.sp,
                        color = InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = friendlyRightValue(pos),
                fontFamily = RoundedDisplayFont,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (pos.riskLevel == "CRITICAL") CoralAlert else InkDark
            )
        }

        // Inline Per-Position Notification Switch + Contextual Alert Type Chips
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = BgCloud
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Notifications",
                        fontFamily = ExpressiveDisplayFont,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark
                    )
                    Switch(
                        checked = isAlertEnabled,
                        onCheckedChange = { onToggleAlert() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = BrandBlue,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = ChipIdle,
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                if (isAlertEnabled) {
                    val options = availableModesFor(pos)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(options, key = { it.key }) { opt ->
                            val on = opt.key in activeModes
                            Surface(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onToggleMode(opt.key) },
                                shape = CircleShape,
                                color = if (on) BrandBlue else CardWhite
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (on) Color.White else InkMuted.copy(alpha = 0.45f))
                                    )
                                    Text(
                                        text = opt.label,
                                        fontFamily = RoundedDisplayFont,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (on) Color.White else InkMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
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
                    liqPrice = if (isNft || isSpot) 0.0 else pos.liquidationPriceUsd,
                    lineColor = accent,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (isNft) {
                val ask = pos.listedPriceSol ?: pos.markPriceUsd
                val fl = pos.floorPriceSol ?: 0.0
                val sp = pos.spreadToFloorPct ?: 0.0
                LightMetricRow("Alert Trigger", "Instant push when sold", BrandBlue)
                LightMetricRow("Listed Ask", "${"%.2f".format(ask)} SOL (${formatUsd(pos.sizeUsd)})")
                if (fl > 0) {
                    LightMetricRow("Collection Floor", "${"%.2f".format(fl)} SOL")
                    LightMetricRow(
                        "Spread vs Floor",
                        if (sp <= 1.5) "At Floor" else "+${"%.1f".format(sp)}%",
                        if (sp <= 3.0) MintText else InkDark
                    )
                }
                pos.collectionName?.let { LightMetricRow("Collection", it) }
            } else if (pos.protocol == "kamino") {
                val curLtv = pos.currentLtvPct ?: 0.0
                val liqLtv = pos.liquidationLtvPct ?: 80.0
                LightMetricRow(
                    "Health Factor",
                    "${"%.2f".format(pos.healthFactor)}",
                    if (pos.healthFactor <= 1.2) CoralAlert else MintText
                )
                LightMetricRow("LTV / Liq LTV", "${"%.1f".format(curLtv)}% / ${"%.0f".format(liqLtv)}%")
                LightMetricRow("Deposited", formatUsd(pos.collateralUsd))
                LightMetricRow("Borrowed", formatUsd(pos.debtUsd), if (pos.debtUsd > 0) InkDark else InkMuted)
                pos.borrowLimitUsd?.let { LightMetricRow("Borrow Limit", formatUsd(it)) }
                LightMetricRow("Collateral Mark", formatUsd(pos.markPriceUsd))
                if (pos.liquidationPriceUsd > 0) {
                    LightMetricRow("Est. Liq Price", formatUsd(pos.liquidationPriceUsd), CoralAlert)
                }
                pos.coingeckoRisk?.let { cg ->
                    LightMetricRow("Buffer / Vol", "${"%.1f".format(pos.distanceToLiqPct)}% · ${"%.1f".format(pos.sigmaToLiq)}σ (${"%.1f".format(cg.realizedVol24hPct)}% 24h)")
                }
            } else if (isSpot) {
                LightMetricRow("Price", formatUsd(pos.markPriceUsd))
                LightMetricRow("Holdings Value", formatUsd(pos.sizeUsd))
                LightMetricRow(
                    "24h Change",
                    "${if (pos.pnlPct >= 0) "+" else ""}${"%.1f".format(pos.pnlPct)}%",
                    if (pos.pnlPct < 0) CoralAlert else MintText
                )
            } else {
                // Rich Jupiter Perps Detail
                val pnlSign = if (pos.pnlUsd >= 0) "+" else "-"
                LightMetricRow(
                    "Position",
                    "${pos.side.uppercase()} ${"%.1f".format(pos.leverage)}×",
                    if (pos.side.equals("long", true)) MintText else CoralAlert
                )
                LightMetricRow(
                    "Unrealized PnL",
                    "$pnlSign${formatUsd(kotlin.math.abs(pos.pnlUsd))} (${if (pos.pnlPct >= 0) "+" else ""}${"%.1f".format(pos.pnlPct)}%)",
                    if (pos.pnlUsd >= 0) MintText else CoralAlert
                )
                LightMetricRow("Entry Price", formatUsd(pos.entryPriceUsd))
                LightMetricRow("Mark Price", formatUsd(pos.markPriceUsd))
                LightMetricRow("Liquidation Price", formatUsd(pos.liquidationPriceUsd), CoralAlert)
                LightMetricRow("Size / Collateral", "${formatUsd(pos.sizeUsd)} / ${formatUsd(pos.collateralUsd)}")
                pos.coingeckoRisk?.let { cg ->
                    LightMetricRow("Liq Buffer / Vol", "${"%.1f".format(pos.distanceToLiqPct)}% · ${"%.1f".format(pos.sigmaToLiq)}σ (${"%.1f".format(cg.realizedVol24hPct)}% 24h)")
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

        CoinGeckoAttributionFooter()
    }
}

@Composable
private fun CoinGeckoAttributionFooter() {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .clip(CircleShape)
                .clickable {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.coingecko.com?utm_source=pushpal&utm_medium=referral")
                        )
                    )
                },
            shape = CircleShape,
            color = CardWhite.copy(alpha = 0.85f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF8DC63F))
                )
                Text(
                    text = "Market data by CoinGecko API",
                    fontFamily = RoundedDisplayFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkMuted
                )
            }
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
