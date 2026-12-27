package com.rfmarcos.sofadrop.companion.wireless

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.rfmarcos.sofadrop.companion.MainActivity
import com.rfmarcos.sofadrop.companion.Prefs
import com.rfmarcos.sofadrop.companion.R
import com.rfmarcos.sofadrop.companion.SetupManager
import java.net.ConnectException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class QrPairingService : Service() {

    data class State(
        val running: Boolean = false,
        val url: String? = null,
        val pairingPort: Int? = null,
        val connectPort: Int? = null,
        val busy: Boolean = false,
        val done: Boolean = false,
        val paired: Boolean = false,
        val hasSavedKey: Boolean = false,
        val error: String? = null,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pairLock = ReentrantLock()
    private var discovery: WirelessAdbDiscovery? = null
    private var server: PairingWebServer? = null
    private var localIp: String? = null

    private val autoTimeoutRunnable = Runnable {
        Log.i(TAG, "QR pairing timed out after 10 minutes")
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }

        if (server == null) {
            startSession()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(autoTimeoutRunnable)
        discovery?.stop()
        discovery = null
        server?.stop()
        server = null
        publish(State(running = false))
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startSession() {
        val ip = SetupManager.localIpAddress(this)
        localIp = ip

        val web = PairingWebServer(
            statusProvider = {
                val st = currentState
                ServerStatus(
                    pairingPort = st.pairingPort,
                    connectPort = st.connectPort,
                    busy = st.busy,
                    done = st.done,
                    error = st.error,
                    paired = st.paired,
                    hasSavedKey = st.hasSavedKey,
                )
            },
            pairHandler = { code, pairingPort, connectPort ->
                handlePairRequest(code, pairingPort, connectPort)
            },
            connectHandler = { connectPort ->
                handleConnectOnly(connectPort)
            },
        )
        val port = runCatching { web.start() }.getOrElse { e ->
            Log.e(TAG, "Failed to start PairingWebServer", e)
            publish(State(running = false, error = e.message ?: "Failed to start local server"))
            stopSelf()
            return
        }
        server = web

        val disc = WirelessAdbDiscovery(
            context = this,
            localIp = ip,
            hintPort = Prefs.lastWirelessConnectPort(this),
        ) { pPort, cPort ->
            if (cPort != null && cPort in 1024..65535) {
                Prefs.setLastWirelessConnectPort(this, cPort)
            }
            val prev = currentState
            publish(prev.copy(pairingPort = pPort, connectPort = cPort))
        }
        discovery = disc
        disc.start()

        val hasKey = WirelessAdbClient.hasSavedKey(this)
        val url = if (!ip.isNullOrBlank()) "http://$ip:$port/s/${web.token}" else null
        Log.i(TAG, "QR pairing server listening on port=$port ip=$ip hasSavedKey=$hasKey")
        publish(
            State(
                running = true,
                url = url,
                pairingPort = disc.pairingPort,
                connectPort = disc.connectPort,
                hasSavedKey = hasKey,
                error = if (url == null) getString(R.string.qr_no_ip_error) else null,
            ),
        )
        mainHandler.removeCallbacks(autoTimeoutRunnable)
        mainHandler.postDelayed(autoTimeoutRunnable, SESSION_TIMEOUT_MS)
    }

    private fun handlePairRequest(
        code: String,
        pairingPort: Int?,
        manualConnectPort: Int?,
    ): PairAttemptResult {
        if (!pairLock.tryLock()) {
            return PairAttemptResult(false, "Pairing already in progress")
        }
        try {
            val port = pairingPort ?: discovery?.pairingPort
            if (port == null || port !in 1..65535) {
                return PairAttemptResult(false, "Pairing port unavailable")
            }

            publish(currentState.copy(busy = true, error = null))

            val pairResult = WirelessAdbClient.pair(this, localIp, port, code)
            if (pairResult.isFailure) {
                val msg = pairResult.exceptionOrNull()?.message ?: "Pairing failed"
                publish(currentState.copy(busy = false, error = msg))
                return PairAttemptResult(false, msg)
            }

            publish(currentState.copy(paired = true, hasSavedKey = true, busy = true, error = null))

            val connectPort = waitForConnectPort(manualConnectPort)
            if (connectPort == null) {
                val msg = getString(R.string.qr_err_paired_no_connect_port)
                publish(currentState.copy(busy = false, paired = true, hasSavedKey = true, error = msg))
                return PairAttemptResult(false, msg)
            }

            val isAutoDetected = manualConnectPort?.takeIf { it in 1..65535 } == null
            return runGrantCommandsAndFinish(connectPort, isAutoDetected = isAutoDetected)
        } finally {
            pairLock.unlock()
        }
    }

    private fun handleConnectOnly(manualConnectPort: Int?): PairAttemptResult {
        if (!pairLock.tryLock()) {
            return PairAttemptResult(false, "Pairing already in progress")
        }
        try {
            val manualValid = manualConnectPort?.takeIf { it in 1..65535 }
            val connectPort = manualValid ?: discovery?.connectPort?.takeIf { it in 1..65535 }
            if (connectPort == null) {
                val msg = getString(R.string.qr_err_connect_port_missing)
                publish(currentState.copy(busy = false, error = msg))
                return PairAttemptResult(false, msg)
            }
            publish(currentState.copy(busy = true, error = null))
            return runGrantCommandsAndFinish(connectPort, isAutoDetected = manualValid == null)
        } finally {
            pairLock.unlock()
        }
    }

    private fun runGrantCommandsAndFinish(connectPort: Int, isAutoDetected: Boolean): PairAttemptResult {
        val execResult = WirelessAdbClient.execCommands(
            this,
            localIp,
            connectPort,
            SetupManager.setupCommands(packageName),
        )
        if (execResult.isFailure) {
            val err = execResult.exceptionOrNull()
            if (isAutoDetected && isConnectException(err)) {
                discovery?.invalidateConnectPort()
            }
            val msg = err?.message ?: "Could not execute setup commands"
            publish(currentState.copy(busy = false, error = msg))
            return PairAttemptResult(false, msg)
        }

        Thread.sleep(800)
        if (!SetupManager.hasWriteSecureSettings(this)) {
            val msg = "Commands ran, but WRITE_SECURE_SETTINGS was not granted by this TV."
            publish(currentState.copy(busy = false, error = msg))
            return PairAttemptResult(false, msg)
        }

        SetupManager.enableAccessibilityService(this)
        publish(currentState.copy(busy = false, paired = true, hasSavedKey = true, done = true, error = null))
        mainHandler.post {
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(MainActivity.EXTRA_QR_PAIRED, true)
            }
            runCatching { startActivity(launch) }
        }
        mainHandler.postDelayed({ stopSelf() }, 3000L)
        return PairAttemptResult(true)
    }

    private fun waitForConnectPort(manualConnectPort: Int?): Int? {
        if (manualConnectPort != null && manualConnectPort in 1..65535) return manualConnectPort
        val deadline = System.currentTimeMillis() + 6000L
        while (System.currentTimeMillis() < deadline) {
            discovery?.connectPort?.takeIf { it in 1..65535 }?.let { return it }
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                break
            }
        }
        return discovery?.connectPort?.takeIf { it in 1..65535 }
    }

    private fun publish(state: State) {
        currentState = state
        val cb = onStateChanged ?: return
        mainHandler.post { cb(state) }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "QR Setup", NotificationManager.IMPORTANCE_MIN),
            )
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.qr_notif_text))
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .build()
    }

    companion object {
        private const val TAG = "SofadropCompanion"
        private const val CHANNEL_ID = "qr_setup"
        private const val NOTIF_ID = 2
        private const val SESSION_TIMEOUT_MS = 10 * 60_000L
        private const val ACTION_STOP = "com.rfmarcos.sofadrop.companion.STOP_QR"

        @Volatile
        var currentState: State = State()
            private set

        @Volatile
        var onStateChanged: ((State) -> Unit)? = null

        fun start(context: Context) {
            val intent = Intent(context, QrPairingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, QrPairingService::class.java))
        }

        private fun isConnectException(error: Throwable?): Boolean =
            generateSequence(error) { it.cause }.take(10).any { it is ConnectException }
    }
}
