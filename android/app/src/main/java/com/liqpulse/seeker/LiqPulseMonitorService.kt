package com.liqpulse.seeker

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object PulseRepository {
    private val _snapshot = MutableStateFlow<WalletSnapshot?>(null)
    val snapshot: StateFlow<WalletSnapshot?> = _snapshot.asStateFlow()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _connectionState = MutableStateFlow("Idle")
    val connectionState: StateFlow<String> = _connectionState.asStateFlow()

    private val _lastAlert = MutableStateFlow<LiquidationAlert?>(null)
    val lastAlert: StateFlow<LiquidationAlert?> = _lastAlert.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun updateSnapshot(s: WalletSnapshot) {
        _snapshot.value = s
        _errorMessage.value = null
    }

    fun setMonitoring(active: Boolean) {
        _isMonitoring.value = active
    }

    fun setConnectionState(state: String) {
        _connectionState.value = state
    }

    fun setLastAlert(alert: LiquidationAlert) {
        _lastAlert.value = alert
    }

    fun setError(err: String?) {
        _errorMessage.value = err
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun fetchSnapshotOnce(serverUrl: String, wallet: String, includeDemo: Boolean) {
        val base = serverUrl.trimEnd('/')
        val encodedWallet = URLEncoder.encode(wallet.trim(), "UTF-8")
        val url = "$base/api/positions?wallet=$encodedWallet&demo=$includeDemo"
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Server HTTP ${resp.code}")
            }
            val body = resp.body?.string() ?: throw IllegalStateException("Empty response")
            updateSnapshot(PulseParsers.parseSnapshot(body))
        }
    }

    fun triggerServerTestAlert(serverUrl: String, wallet: String, includeDemo: Boolean): LiquidationAlert {
        val base = serverUrl.trimEnd('/')
        val payload = JSONObject()
            .put("wallet", wallet.trim())
            .put("demo", includeDemo)
            .toString()
            .toRequestBody("application/json".toMediaType())

        val req = Request.Builder()
            .url("$base/api/alerts/test")
            .post(payload)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Alert HTTP ${resp.code}")
            }
            val body = resp.body?.string() ?: "{}"
            val alertJson = JSONObject(body).optJSONObject("alert")?.toString() ?: body
            return PulseParsers.parseAlert(alertJson)
        }
    }
}

class LiqPulseMonitorService : Service() {
    companion object {
        const val ACTION_START = "com.liqpulse.seeker.START"
        const val ACTION_STOP = "com.liqpulse.seeker.STOP"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_WALLET = "wallet"
        const val EXTRA_DEMO = "demo"
        const val EXTRA_THRESHOLD = "threshold"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sseClient: OkHttpClient? = null
    private var activeSource: EventSource? = null
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            stopSelf()
            return START_NOT_STICKY
        }

        NotificationHelper.ensureChannels(this)

        val serverUrl = intent?.getStringExtra(EXTRA_SERVER_URL) ?: BuildConfig.DEFAULT_SERVER_URL
        val wallet = intent?.getStringExtra(EXTRA_WALLET)
            ?: "AYWAcsgdAfxgEq9T3UYdk3hssyFC8KfHwWm1PS9geFg6"
        val includeDemo = intent?.getBooleanExtra(EXTRA_DEMO, true) ?: true
        val threshold = intent?.getIntExtra(EXTRA_THRESHOLD, 10) ?: 10

        val initialNotif = NotificationHelper.buildLiveProgressNotification(
            context = this,
            title = "LiqPulse · Connecting to Railway Watcher…",
            body = "Streaming live Kamino Lend, Jupiter Perps & CoinGecko risk",
            progress = 50,
            riskLevel = "WATCH",
            rescueUrl = null
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.NOTIF_ID_LIVE_BAR,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NotificationHelper.NOTIF_ID_LIVE_BAR, initialNotif)
        }

        running = true
        PulseRepository.setMonitoring(true)
        connectSse(serverUrl, wallet, includeDemo, threshold)

        return START_STICKY
    }

    private fun connectSse(
        serverUrl: String,
        wallet: String,
        includeDemo: Boolean,
        threshold: Int
    ) {
        activeSource?.cancel()
        PulseRepository.setConnectionState("Connecting…")

        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // infinite stream for SSE
            .retryOnConnectionFailure(true)
            .build()
        sseClient = client

        val base = serverUrl.trimEnd('/')
        val encodedWallet = URLEncoder.encode(wallet.trim(), "UTF-8")
        val url = "$base/api/stream?wallet=$encodedWallet&demo=$includeDemo&threshold=$threshold"

        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        activeSource = EventSources.createFactory(client).newEventSource(
            request,
            object : EventSourceListener() {
                override fun onOpen(eventSource: EventSource, response: Response) {
                    PulseRepository.setConnectionState("Live Push Active")
                    PulseRepository.setError(null)
                }

                override fun onEvent(
                    eventSource: EventSource,
                    id: String?,
                    type: String?,
                    data: String
                ) {
                    try {
                        when (type) {
                            "snapshot" -> {
                                val snap = PulseParsers.parseSnapshot(data)
                                PulseRepository.updateSnapshot(snap)
                                PulseRepository.setConnectionState("Live Push Active")
                                val topRescue = snap.positions.firstOrNull()?.rescueUrl
                                val updatedNotif = NotificationHelper.buildLiveProgressNotification(
                                    context = this@LiqPulseMonitorService,
                                    title = snap.notificationTitle,
                                    body = snap.notificationBody,
                                    progress = snap.overallProgress,
                                    riskLevel = snap.overallRisk,
                                    rescueUrl = topRescue
                                )
                                nm.notify(NotificationHelper.NOTIF_ID_LIVE_BAR, updatedNotif)
                            }
                            "alert" -> {
                                val alert = PulseParsers.parseAlert(data)
                                PulseRepository.setLastAlert(alert)
                                NotificationHelper.showCriticalAlert(this@LiqPulseMonitorService, alert)
                            }
                        }
                    } catch (e: Exception) {
                        PulseRepository.setError("Parse error: ${e.message}")
                    }
                }

                override fun onFailure(
                    eventSource: EventSource,
                    t: Throwable?,
                    response: Response?
                ) {
                    if (!running) return
                    PulseRepository.setConnectionState("Reconnecting…")
                    PulseRepository.setError(t?.message ?: "Stream error HTTP ${response?.code}")
                    serviceScope.launch {
                        delay(5000)
                        if (running) {
                            connectSse(serverUrl, wallet, includeDemo, threshold)
                        }
                    }
                }
            }
        )
    }

    private fun stopMonitoring() {
        running = false
        activeSource?.cancel()
        activeSource = null
        PulseRepository.setMonitoring(false)
        PulseRepository.setConnectionState("Paused")
    }

    override fun onDestroy() {
        stopMonitoring()
        serviceScope.cancel()
        super.onDestroy()
    }
}
