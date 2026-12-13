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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object PulseRepository {
    private val _snapshot = MutableStateFlow<WalletSnapshot?>(null)
    val snapshot: StateFlow<WalletSnapshot?> = _snapshot.asStateFlow()

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _connectionState = MutableStateFlow("Off")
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
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun fetchSnapshotOnce(
        serverUrl: String,
        wallet: String,
        enabledApps: Set<String> = emptySet(),
        enabledPositionIds: Set<String> = emptySet()
    ): WalletSnapshot {
        val base = serverUrl.trimEnd('/')
        val encodedWallet = URLEncoder.encode(wallet.trim(), "UTF-8")
        val sb = StringBuilder("$base/api/positions?wallet=$encodedWallet")
        if (enabledApps.isNotEmpty()) {
            sb.append("&apps=").append(URLEncoder.encode(enabledApps.joinToString(","), "UTF-8"))
        }
        if (enabledPositionIds.isNotEmpty()) {
            sb.append("&positions=").append(URLEncoder.encode(enabledPositionIds.joinToString(","), "UTF-8"))
        }
        val req = Request.Builder().url(sb.toString()).get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val body = resp.body?.string() ?: throw IllegalStateException("Empty body")
            val parsed = PulseParsers.parseSnapshot(body)
            updateSnapshot(parsed)
            return parsed
        }
    }

    fun triggerServerTestAlert(
        serverUrl: String,
        wallet: String,
        enabledApps: Set<String> = emptySet(),
        enabledPositionIds: Set<String> = emptySet()
    ): LiquidationAlert {
        val base = serverUrl.trimEnd('/')
        val payloadObj = JSONObject().put("wallet", wallet.trim())
        if (enabledApps.isNotEmpty()) {
            payloadObj.put("enabledApps", JSONArray(enabledApps.toList()))
        }
        if (enabledPositionIds.isNotEmpty()) {
            payloadObj.put("enabledPositionIds", JSONArray(enabledPositionIds.toList()))
        }
        val payload = payloadObj.toString().toRequestBody("application/json".toMediaType())

        val req = Request.Builder()
            .url("$base/api/alerts/test")
            .post(payload)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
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
        const val EXTRA_THRESHOLD = "threshold"
        const val EXTRA_APPS = "apps_csv"
        const val EXTRA_POSITIONS = "positions_csv"
        const val EXTRA_POS_MODES = "pos_modes_csv"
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
        val wallet = intent?.getStringExtra(EXTRA_WALLET)?.trim().orEmpty()
        if (wallet.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val threshold = intent?.getIntExtra(EXTRA_THRESHOLD, 10) ?: 10
        val appsCsv = intent?.getStringExtra(EXTRA_APPS).orEmpty()
        val positionsCsv = intent?.getStringExtra(EXTRA_POSITIONS).orEmpty()
        val posModesCsv = intent?.getStringExtra(EXTRA_POS_MODES).orEmpty()
        val liveBarPositionIds = parseLiveBarIds(posModesCsv)

        val initialNotif = NotificationHelper.buildLiveProgressNotification(
            context = this,
            snapshot = PulseRepository.snapshot.value,
            liveBarPositionIds = liveBarPositionIds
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
        connectSse(serverUrl, wallet, threshold, appsCsv, positionsCsv, posModesCsv, liveBarPositionIds)

        return START_STICKY
    }

    private fun parseLiveBarIds(posModesCsv: String): Set<String>? {
        if (posModesCsv.isBlank()) return null
        val out = mutableSetOf<String>()
        for (entry in posModesCsv.split(",")) {
            val idx = entry.indexOf(':')
            if (idx <= 0) continue
            val posId = entry.substring(0, idx).trim()
            val modes = entry.substring(idx + 1).split("+").map { it.trim() }
            if ("live_bar" in modes) out.add(posId)
        }
        return out
    }

    private fun connectSse(
        serverUrl: String,
        wallet: String,
        threshold: Int,
        appsCsv: String,
        positionsCsv: String,
        posModesCsv: String,
        liveBarPositionIds: Set<String>?
    ) {
        activeSource?.cancel()
        PulseRepository.setConnectionState("Syncing")

        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
        sseClient = client

        val base = serverUrl.trimEnd('/')
        val encodedWallet = URLEncoder.encode(wallet.trim(), "UTF-8")
        val sb = StringBuilder("$base/api/stream?wallet=$encodedWallet&threshold=$threshold")
        if (appsCsv.isNotBlank()) {
            sb.append("&apps=").append(URLEncoder.encode(appsCsv, "UTF-8"))
        }
        if (positionsCsv.isNotBlank()) {
            sb.append("&positions=").append(URLEncoder.encode(positionsCsv, "UTF-8"))
        }
        if (posModesCsv.isNotBlank()) {
            sb.append("&posModes=").append(URLEncoder.encode(posModesCsv, "UTF-8"))
        }

        val request = Request.Builder()
            .url(sb.toString())
            .header("Accept", "text/event-stream")
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        activeSource = EventSources.createFactory(client).newEventSource(
            request,
            object : EventSourceListener() {
                override fun onOpen(eventSource: EventSource, response: Response) {
                    PulseRepository.setConnectionState("Live")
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
                                PulseRepository.setConnectionState("Live")
                                val updatedNotif = NotificationHelper.buildLiveProgressNotification(
                                    context = this@LiqPulseMonitorService,
                                    snapshot = snap,
                                    liveBarPositionIds = liveBarPositionIds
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
                        PulseRepository.setError(e.message)
                    }
                }

                override fun onFailure(
                    eventSource: EventSource,
                    t: Throwable?,
                    response: Response?
                ) {
                    if (!running) return
                    PulseRepository.setConnectionState("Retry")
                    serviceScope.launch {
                        delay(5000)
                        if (running) {
                            connectSse(serverUrl, wallet, threshold, appsCsv, positionsCsv, posModesCsv, liveBarPositionIds)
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
        PulseRepository.setConnectionState("Off")
    }

    override fun onDestroy() {
        stopMonitoring()
        serviceScope.cancel()
        super.onDestroy()
    }
}
