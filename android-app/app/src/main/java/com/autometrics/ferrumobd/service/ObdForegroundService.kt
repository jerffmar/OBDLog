package com.autometrics.ferrumobd.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import com.autometrics.ferrumobd.jni.FerrumNative
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android 10+ Foreground Service (`connectedDevice`) with Offline-First Store-and-Forward:
 * - Persists every 1 Hz telemetry sample to a crash-safe SQLite WAL spool (`SqliteUploadSpool`)
 *   so driving without mobile/Wi-Fi signal never drops data.
 * - Watches `ConnectivityManager.NetworkCallback` and automatically flushes queued samples in
 *   chronological FIFO order as soon as internet access becomes available.
 */
class ObdForegroundService : Service(), LocationListener {
    private val workerRunning = AtomicBoolean(false)
    private val wakeLockObj = Object()
    private var workerThread: Thread? = null
    private var locationManager: LocationManager? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var spool: SqliteUploadSpool? = null
    private var keepAliveWakeLock: android.os.PowerManager.WakeLock? = null

    @Volatile
    private var uploadEnabled: Boolean = false
    @Volatile
    private var baseUrl: String = ""
    @Volatile
    private var syncOnlyMode: Boolean = false
    @Volatile
    private var nextRetryAtMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val db = SqliteUploadSpool(this)
        spool = db
        pendingUploadCount.set(db.count())
        registerNetworkMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_KEEP_ALIVE -> {
                ensureForeground("OBDLog ativo — monitorando em segundo plano")
                acquireKeepAliveWakeLock()
                return START_STICKY
            }
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SYNC_NOW -> {
                ensureForeground("OBDLog — sincronizando fila offline...")
                if (activeHandle == 0L) {
                    syncOnlyMode = true
                }
                nextRetryAtMs = 0L
                ensureWorkerRunning()
                wakeWorker()
                return START_NOT_STICKY
            }
            ACTION_SYNC_BRC -> {
                ensureForeground("OBDLog — sincronizando relatórios...")
                val url = intent.getStringExtra(EXTRA_BASE_URL).orEmpty().trimEnd('/')
                val eml = intent.getStringExtra(EXTRA_EMAIL).orEmpty()
                val dev = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
                if (url.isNotEmpty()) {
                    baseUrl = url
                    CarScannerBrcSyncWorker.startOrWake(this, url, eml, dev)
                }
                return START_STICKY
            }
        }

        ensureForeground("OBDLog ativo — telemetria + fila offline")
        acquireKeepAliveWakeLock()

        val handle = intent?.getLongExtra(EXTRA_SESSION_HANDLE, 0L) ?: 0L
        val url = intent?.getStringExtra(EXTRA_BASE_URL).orEmpty().trimEnd('/')
        val enabled = intent?.getBooleanExtra(EXTRA_UPLOAD_ENABLED, false) ?: false

        activeHandle = handle
        baseUrl = url
        uploadEnabled = enabled
        syncOnlyMode = false

        startGpsUpdates()
        ensureWorkerRunning()
        wakeWorker()

        return START_STICKY
    }

    private fun acquireKeepAliveWakeLock() {
        runCatching {
            if (keepAliveWakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager ?: return
            keepAliveWakeLock = pm.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK,
                "OBDLog:KeepAlive",
            ).apply { acquire() }
        }
    }

    private fun ensureForeground(text: String) {
        ensureNotificationChannel()
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        isNetworkOnline.set(checkNetworkValidated(cm))

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                isNetworkOnline.set(true)
                nextRetryAtMs = 0L
                wakeWorker()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val wasOffline = !isNetworkOnline.getAndSet(online)
                if (online && wasOffline) {
                    nextRetryAtMs = 0L
                    wakeWorker()
                }
            }

            override fun onLost(network: Network) {
                isNetworkOnline.set(checkNetworkValidated(cm))
            }
        }
        networkCallback = cb

        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }
    }

    private fun checkNetworkValidated(cm: ConnectivityManager): Boolean {
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        runCatching {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            locationManager = lm
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this)
            }
        }
    }

    override fun onLocationChanged(location: Location) {
        val h = activeHandle
        if (h != 0L && FerrumNative.isLoaded) {
            FerrumNative.nativeUpdateGps(h, location.latitude, location.longitude)
        }
    }

    @Deprecated("Deprecated in API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
        // Required on Android 8.1 Oreo (API 27) to avoid AbstractMethodError
    }

    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    private fun ensureWorkerRunning() {
        if (workerRunning.compareAndSet(false, true)) {
            workerThread = Thread({ runStoreAndForwardLoop() }, "ferrum-offline-sync").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun wakeWorker() {
        synchronized(wakeLockObj) {
            wakeLockObj.notifyAll()
        }
    }

    private fun runStoreAndForwardLoop() {
        var lastQueuedQuery = ""
        var backoffMs = 2_000L

        while (workerRunning.get()) {
            val db = spool ?: break

            // 1) Capture current 1 Hz telemetry sample into persistent SQLite WAL spool
            val h = activeHandle
            val url = baseUrl
            if (uploadEnabled && h != 0L && url.isNotEmpty() && FerrumNative.isLoaded) {
                val query = runCatching { FerrumNative.nativeGetLastUploadQuery(h) }.getOrDefault("")
                if (query.isNotEmpty() && query != lastQueuedQuery) {
                    lastQueuedQuery = query
                    db.enqueue(url, query)
                    pendingUploadCount.set(db.count())
                }
            }

            // 2) Auto-flush pending offline rows whenever internet is available
            val now = System.currentTimeMillis()
            val pending = pendingUploadCount.get()
            if (pending > 0 && isNetworkOnline.get() && now >= nextRetryAtMs) {
                val result = SpoolFlusher.drainBatch(db, batchSize = 20) { item ->
                    sendSingleUpload(item.baseUrl, item.query)
                }
                if (result.sent > 0) {
                    uploadOkCount.addAndGet(result.sent)
                    pendingUploadCount.set(db.count())
                    backoffMs = 2_000L
                }
                if (result.failed) {
                    uploadErrCount.incrementAndGet()
                    nextRetryAtMs = System.currentTimeMillis() + backoffMs
                    backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
                }
            }

            // If launched solely to drain offline queue while parked, stop once drained or offline
            if (syncOnlyMode && (pendingUploadCount.get() == 0 || !isNetworkOnline.get())) {
                stopSelf()
                break
            }

            synchronized(wakeLockObj) {
                try {
                    wakeLockObj.wait(1000L)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun sendSingleUpload(targetBaseUrl: String, query: String): Boolean {
        return try {
            val conn = URL("$targetBaseUrl$query").openConnection() as HttpURLConnection
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            val body = runCatching {
                conn.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrDefault("")
            conn.disconnect()
            code == 200 && body.contains("OK!")
        } catch (_: Exception) {
            false
        }
    }

    override fun onDestroy() {
        runCatching {
            if (keepAliveWakeLock?.isHeld == true) keepAliveWakeLock?.release()
        }
        keepAliveWakeLock = null
        workerRunning.set(false)
        wakeWorker()
        workerThread?.interrupt()
        workerThread = null
        runCatching { locationManager?.removeUpdates(this) }
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        runCatching { spool?.close() }
        spool = null
        activeHandle = 0L
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OBDLog Telemetry",
            NotificationManager.IMPORTANCE_LOW,
        )
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("OBDLog")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "ferrum_obd_telemetry"
        private const val NOTIFICATION_ID = 7042

        const val ACTION_START = "com.autometrics.ferrumobd.START"
        const val ACTION_STOP = "com.autometrics.ferrumobd.STOP"
        const val ACTION_KEEP_ALIVE = "com.autometrics.ferrumobd.KEEP_ALIVE"
        const val ACTION_SYNC_NOW = "com.autometrics.ferrumobd.SYNC_NOW"
        const val ACTION_SYNC_BRC = "com.autometrics.ferrumobd.SYNC_BRC"
        const val EXTRA_SESSION_HANDLE = "session_handle"
        const val EXTRA_BASE_URL = "base_url"
        const val EXTRA_EMAIL = "email"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_UPLOAD_ENABLED = "upload_enabled"

        @Volatile
        private var activeHandle: Long = 0L

        val uploadOkCount = AtomicInteger(0)
        val uploadErrCount = AtomicInteger(0)
        val pendingUploadCount = AtomicInteger(0)
        val isNetworkOnline = AtomicBoolean(false)

        fun refreshPendingCount(context: Context): Int {
            val db = SqliteUploadSpool(context)
            return try {
                val n = db.count()
                pendingUploadCount.set(n)
                n
            } finally {
                db.close()
            }
        }

        fun start(context: Context, handle: Long, baseUrl: String, uploadEnabled: Boolean) {
            val intent = Intent(context, ObdForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SESSION_HANDLE, handle)
                putExtra(EXTRA_BASE_URL, baseUrl)
                putExtra(EXTRA_UPLOAD_ENABLED, uploadEnabled)
            }
            context.startForegroundService(intent)
        }

        fun syncPendingNow(context: Context) {
            val intent = Intent(context, ObdForegroundService::class.java).apply {
                action = ACTION_SYNC_NOW
            }
            context.startForegroundService(intent)
        }

        fun startBrcSync(context: Context, baseUrl: String, email: String, deviceId: String) {
            val intent = Intent(context, ObdForegroundService::class.java).apply {
                action = ACTION_SYNC_BRC
                putExtra(EXTRA_BASE_URL, baseUrl)
                putExtra(EXTRA_EMAIL, email)
                putExtra(EXTRA_DEVICE_ID, deviceId)
            }
            context.startForegroundService(intent)
        }

        fun startKeepAlive(context: Context) {
            val intent = Intent(context, ObdForegroundService::class.java).apply {
                action = ACTION_KEEP_ALIVE
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ObdForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
