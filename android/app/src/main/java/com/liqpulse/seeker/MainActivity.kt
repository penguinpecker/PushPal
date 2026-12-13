package com.liqpulse.seeker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val BgCanvas = Color(0xFF080A0F)
private val BgSurface = Color(0xFF0E1118)
private val BgElevated = Color(0xFF141923)
private val BorderSubtle = Color(0xFF1D2432)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextSecondary = Color(0xFF8D9BB0)
private val Emerald = Color(0xFF10B981)
private val Amber = Color(0xFFF59E0B)
private val Crimson = Color(0xFFF43F5E)

private const val DEFAULT_PERPS_WALLET = "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannels(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgCanvas,
                    surface = BgSurface,
                    primary = Emerald,
                    onPrimary = Color(0xFF04120B),
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                LiqPulseScreen()
            }
        }
    }
}

private fun riskColor(risk: String): Color = when (risk) {
    "CRITICAL" -> Crimson
    "WARNING" -> Amber
    "WATCH" -> Color(0xFF94A3B8)
    else -> Emerald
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

@Composable
fun LiqPulseScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val snapshot by PulseRepository.snapshot.collectAsState()
    val isMonitoring by PulseRepository.isMonitoring.collectAsState()
    val connectionState by PulseRepository.connectionState.collectAsState()
    val errorMessage by PulseRepository.errorMessage.collectAsState()

    var serverUrl by remember { mutableStateOf(BuildConfig.DEFAULT_SERVER_URL) }
    var wallet by remember { mutableStateOf(DEFAULT_PERPS_WALLET) }
    var includeDemo by remember { mutableStateOf(true) }
    var thresholdPct by remember { mutableFloatStateOf(10f) }
    var showConfig by remember { mutableStateOf(false) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    fun launchForegroundMonitor() {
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
        if (granted) {
            launchForegroundMonitor()
        } else {
            statusToast = "Enable Android notifications to display live position bar"
        }
    }

    fun startOrStopMonitor() {
        if (isMonitoring) {
            val stop = Intent(context, LiqPulseMonitorService::class.java).apply {
                action = LiqPulseMonitorService.ACTION_STOP
            }
            context.startService(stop)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchForegroundMonitor()
            }
        }
    }

    // Initial one-shot fetch on launch
    LaunchedEffect(Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    PulseRepository.fetchSnapshotOnce(serverUrl, wallet, includeDemo)
                }
            } catch (e: Exception) {
                PulseRepository.setError("Check Railway Server URL (${e.message})")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = BgCanvas) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "LiqPulse",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Solana Seeker · Kamino & Perps Shield",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = if (isMonitoring) Emerald.copy(alpha = 0.14f) else BgSurface,
                        border = BorderStroke(
                            1.dp,
                            if (isMonitoring) Emerald.copy(alpha = 0.45f) else BorderSubtle
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isMonitoring) Emerald else TextSecondary)
                            )
                            Text(
                                text = connectionState,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (isMonitoring) Emerald else TextSecondary
                            )
                        }
                    }
                }
            }

            // Live Notification Bar Controller Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Notification Bar Progress",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Alert < ${thresholdPct.roundToInt()}% to Liq",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Amber
                            )
                        }

                        // Preview of the live Android notification progress bar
                        val prog = snapshot?.overallProgress ?: 50
                        val overallRisk = snapshot?.overallRisk ?: "WATCH"
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = snapshot?.notificationTitle
                                    ?: "Start Live Bar to pin position progress in status shade",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            LinearProgressIndicator(
                                progress = { (prog / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape),
                                color = riskColor(overallRisk),
                                trackColor = BorderSubtle
                            )
                            Text(
                                text = snapshot?.notificationBody
                                    ?: "Streams Kamino Lend & Jupiter Perps + CoinGecko 24h volatility",
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                        }

                        Slider(
                            value = thresholdPct,
                            onValueChange = { thresholdPct = it },
                            valueRange = 2f..25f,
                            colors = SliderDefaults.colors(
                                thumbColor = Emerald,
                                activeTrackColor = Emerald,
                                inactiveTrackColor = BorderSubtle
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { startOrStopMonitor() },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isMonitoring) BgElevated else Emerald,
                                    contentColor = if (isMonitoring) TextPrimary else Color(0xFF04120B)
                                )
                            ) {
                                Text(
                                    text = if (isMonitoring) "Pause Live Bar" else "Start Live Bar",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val alert = withContext(Dispatchers.IO) {
                                                PulseRepository.triggerServerTestAlert(
                                                    serverUrl,
                                                    wallet,
                                                    includeDemo
                                                )
                                            }
                                            // Also fire immediately on-device if SSE isn't active yet
                                            if (!isMonitoring) {
                                                NotificationHelper.showCriticalAlert(context, alert)
                                            }
                                            statusToast = "Critical push fired: ${alert.title}"
                                        } catch (e: Exception) {
                                            statusToast = "Alert failed: ${e.message}"
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Crimson.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Crimson)
                            ) {
                                Text("Test Alert", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        statusToast?.let { msg ->
                            Text(
                                text = msg,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Emerald
                            )
                        }
                    }
                }
            }

            // Wallet & Railway Server Config Toggle
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Watched Wallet & Railway Server",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${wallet.take(6)}…${wallet.takeLast(4)} · $serverUrl",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }
                            TextButton(onClick = { showConfig = !showConfig }) {
                                Text(
                                    text = if (showConfig) "Hide" else "Edit",
                                    color = Emerald,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        if (showConfig) {
                            OutlinedTextField(
                                value = wallet,
                                onValueChange = { wallet = it },
                                label = { Text("Solana Wallet Address", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp
                                )
                            )

                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                label = { Text("Railway Server URL", fontSize = 11.sp) },
                                singleLine = true,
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
                                Text(
                                    text = "Include CoinGecko-Live Kamino Sim",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Switch(
                                    checked = includeDemo,
                                    onCheckedChange = { includeDemo = it }
                                )
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                PulseRepository.fetchSnapshotOnce(
                                                    serverUrl,
                                                    wallet,
                                                    includeDemo
                                                )
                                            }
                                            if (isMonitoring) launchForegroundMonitor()
                                            showConfig = false
                                            statusToast = "Wallet & server updated"
                                        } catch (e: Exception) {
                                            PulseRepository.setError("Connect failed: ${e.message}")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Sync Positions Now", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            errorMessage?.let { err ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Crimson.copy(alpha = 0.12f)),
                        border = BorderStroke(1.dp, Crimson.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = err,
                            modifier = Modifier.padding(12.dp),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFFDA4AF)
                        )
                    }
                }
            }

            // Section Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Monitored Positions (${snapshot?.positions?.size ?: 0})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "CoinGecko Onchain Risk",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Emerald
                    )
                }
            }

            // Position Cards
            items(snapshot?.positions ?: emptyList(), key = { it.id }) { pos ->
                PositionCard(pos = pos, onRescue = {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(pos.rescueUrl))
                    context.startActivity(i)
                })
            }
        }
    }
}

@Composable
private fun PositionCard(
    pos: MonitoredPosition,
    onRescue: () -> Unit
) {
    val accent = riskColor(pos.riskLevel)
    Card(
        colors = CardDefaults.cardColors(containerColor = BgSurface),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pos.marketLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = pos.protocolLabel + if (pos.isLiveOnchain) " · Mainnet On-Chain" else "",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "${pos.riskLevel} · ${pos.progressScore}%",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            }

            LinearProgressIndicator(
                progress = { (pos.progressScore / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = accent,
                trackColor = BorderSubtle
            )

            MetricRow("Distance to Liquidation", "${"%.2f".format(pos.distanceToLiqPct)}% (${"%.2f".format(pos.sigmaToLiq)}σ)", accent)
            MetricRow(
                "Mark → Liquidation Price",
                "${formatUsd(pos.markPriceUsd)} → ${formatUsd(pos.liquidationPriceUsd)}",
                TextPrimary
            )
            MetricRow(
                "Size / Collateral",
                "${formatUsd(pos.sizeUsd)} / ${formatUsd(pos.collateralUsd)}",
                TextPrimary
            )
            pos.coingeckoRisk?.let { cg ->
                MetricRow(
                    "CoinGecko 24h Vol · Anomalies",
                    "${"%.1f".format(cg.realizedVol24hPct)}% · ${cg.anomalousTradesCount} flagged",
                    TextSecondary
                )
                cg.whaleWarning?.let { warn ->
                    Surface(
                        color = Amber.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Amber.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = warn,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            fontSize = 11.5.sp,
                            color = Color(0xFFFCD34D)
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onRescue,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Emerald.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Emerald)
            ) {
                Text(pos.rescueLabel, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 12.sp, color = TextSecondary)
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}
