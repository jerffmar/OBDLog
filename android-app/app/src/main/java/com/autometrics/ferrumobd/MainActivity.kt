package com.autometrics.ferrumobd

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.autometrics.ferrumobd.bt.BluetoothDeviceManager
import com.autometrics.ferrumobd.bt.BluetoothLoopbackBridge
import com.autometrics.ferrumobd.bt.BondedAdapterItem
import com.autometrics.ferrumobd.jni.FerrumNative
import com.autometrics.ferrumobd.jni.TelemetryPageReader
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import com.autometrics.ferrumobd.service.ObdForegroundService
import com.autometrics.ferrumobd.ui.FerrumApp
import com.autometrics.ferrumobd.ui.FerrumUiActions
import com.autometrics.ferrumobd.ui.FerrumUiState
import com.autometrics.ferrumobd.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity(), FerrumUiActions {
    private var sessionHandle: Long = 0L
    private var pageReader: TelemetryPageReader? = null
    private val snapshot = TelemetrySnapshot()
    private val btBridge = BluetoothLoopbackBridge()
    private var btManager: BluetoothDeviceManager? = null
    private var audioManager: AudioManager? = null
    private lateinit var settingsStore: com.autometrics.ferrumobd.ui.AppSettingsStore
    private lateinit var studioRepo: com.autometrics.ferrumobd.ui.DashboardSyncRepository
    private lateinit var appUpdater: AppUpdater

    private var uiState by mutableStateOf(FerrumUiState())
    private val telemetryTick = mutableIntStateOf(0)
    private var autoConnectTriggered = false
    private var currentPriorityPidMask: Int = com.autometrics.ferrumobd.ui.ScannerPidPriority.DEFAULT_MASK

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshBluetooth()
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            com.autometrics.ferrumobd.vpn.WireGuardManager.connect(this) { st ->
                runOnUiThread { uiState = uiState.copy(wgState = st, statusMessage = "VPN: ${st.statusText}") }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settingsStore = com.autometrics.ferrumobd.ui.AppSettingsStore(this)
        studioRepo = com.autometrics.ferrumobd.ui.DashboardSyncRepository(this)
        appUpdater = AppUpdater(applicationContext)
        val loadedSettings = settingsStore.loadSettings()
        val loadedCloud = settingsStore.loadCloudConfig()
        val loadedPages = settingsStore.loadPages()
        val loadedStudioPages = studioRepo.loadCachedPages()
        val loadedWg = com.autometrics.ferrumobd.vpn.WireGuardManager.currentState(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val batIgnored = pm?.isIgnoringBatteryOptimizations(packageName) ?: false
        if (loadedSettings.autoStartOnBoot) {
            runCatching { ObdForegroundService.startKeepAlive(this) }
        }
        if (loadedWg.autoConnect && com.autometrics.ferrumobd.vpn.WireGuardManager.prepareIntent(this) == null) {
            com.autometrics.ferrumobd.vpn.WireGuardManager.connect(this) { st ->
                runOnUiThread { uiState = uiState.copy(wgState = st) }
            }
        }
        val nowMs = System.currentTimeMillis()
        val todayKey = com.autometrics.ferrumobd.ui.DriverEconomyCalc.operationalDayKey(nowMs)
        val weekKey = com.autometrics.ferrumobd.ui.DriverEconomyCalc.operationalWeekKey(nowMs)
        val loadedEconomy = settingsStore.loadDriverEconomy(todayKey, weekKey)
        if (loadedSettings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        applyAutomotiveImmersiveMode()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        btManager = BluetoothDeviceManager(this) {
            runOnUiThread { onRefreshBluetooth() }
        }.also { it.start() }

        if (FerrumNative.isLoaded) {
            sessionHandle = FerrumNative.nativeCreateSession()
            val buf = FerrumNative.nativeGetSharedBuffer(sessionHandle)
            if (buf != null) {
                pageReader = TelemetryPageReader(buf)
            }
        }

        val profiles = FerrumNative.listProfiles()
        val initialPending = ObdForegroundService.refreshPendingCount(this)
        val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault())
        val now = Date()

        uiState = uiState.copy(
            profiles = profiles,
            selectedProfileSlug = profiles.firstOrNull { it.slug == "renault-d4d" }?.slug
                ?: profiles.firstOrNull()?.slug
                ?: "renault-d4d",
            pendingUploadCount = initialPending,
            networkOnline = ObdForegroundService.isNetworkOnline.get(),
            clockText = clockFmt.format(now),
            dateText = dateFmt.format(now),
            mediaPlaying = audioManager?.isMusicActive == true,
            nativeLoaded = FerrumNative.isLoaded,
            serverUrl = loadedCloud.serverUrl,
            email = loadedCloud.email,
            deviceId = loadedCloud.deviceId,
            cloudUploadEnabled = loadedCloud.uploadEnabled,
            settings = loadedSettings,
            dashboardPages = loadedPages,
            driverEconomy = loadedEconomy,
            studioPages = loadedStudioPages,
            wgState = loadedWg,
            batteryOptIgnored = batIgnored,
            openMediaDashboardOnStart = loadedSettings.autoOpenMediaDashboardOnLaunch,
        )
        if (initialPending > 0) {
            ObdForegroundService.syncPendingNow(this)
        }
        if (loadedSettings.autoSyncCarScannerBrc && uiState.cloudUploadEnabled && uiState.serverUrl.isNotBlank()) {
            ObdForegroundService.startBrcSync(this, uiState.serverUrl, uiState.email, uiState.deviceId)
        }

        handleDiagBridgeIntent(intent)
        requestRuntimePermissions()

        setContent {
            LaunchedEffect(Unit) {
                delay(4_000L)
                onSyncStudioDashboards()
                while (true) {
                    checkForUpdatesSilently()
                    delay(30L * 60L * 1000L)
                }
            }
            LaunchedEffect(sessionHandle) {
                var lastOk = -1
                var lastErr = -1
                var lastPending = -1
                var lastOnline = !ObdForegroundService.isNetworkOnline.get()
                var lastClock = uiState.clockText
                var lastDate = uiState.dateText
                var lastMedia = uiState.mediaPlaying
                var peakSpeed = uiState.maxSpeedKmh
                var lastLoopMs = SystemClock.elapsedRealtime()
                var driveTimeAccumSec = 0f
                var ecoPersistTick = 0
                var loopIdx = 0
                delay(900L) // allow permissions & Bluetooth profile proxies to settle on startup

                while (true) {
                    if (!autoConnectTriggered &&
                        uiState.settings.autoConnectOnLaunch &&
                        snapshot.connState == TelemetrySnapshot.STATE_DISCONNECTED &&
                        uiState.btEnabled
                    ) {
                        autoConnectTriggered = true
                        onRefreshBluetooth()
                        val lastMac = btManager?.getLastObdScannerMac()
                        val bondedScanners = uiState.obdBtDevices.filter { it.isBonded }
                        val target = bondedScanners.firstOrNull { lastMac != null && it.address.equals(lastMac, ignoreCase = true) }
                            ?: bondedScanners.firstOrNull()
                        if (target != null) {
                            Log.i("OBDLogBT", "Auto-connecting on launch to ${target.name} (${target.address})")
                            connectBluetooth(target, target.isBlePreferred)
                        }
                    }

                    val updated = pageReader?.readInto(snapshot) == true
                    val nowLoopMs = SystemClock.elapsedRealtime()
                    val dtSec = ((nowLoopMs - lastLoopMs) / 1000f).coerceIn(0f, 5f)
                    lastLoopMs = nowLoopMs
                    if (updated) {
                        telemetryTick.intValue = telemetryTick.intValue + 1
                        if (snapshot.speedKmh > peakSpeed) {
                            peakSpeed = snapshot.speedKmh
                        }
                        val isLiveOrSim = snapshot.connState == TelemetrySnapshot.STATE_LIVE ||
                            snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR
                        if (isLiveOrSim && dtSec > 0f) {
                            val rpmEff = if (uiState.settings.zeroRpmBelow300 && snapshot.rpm.isFinite() && snapshot.rpm < 300f) 0f else snapshot.rpm
                            val engineOn = rpmEff.isFinite() && rpmEff > 300f
                            val dDistKm = if (snapshot.speedKmh.isFinite() && snapshot.speedKmh > 0f) (snapshot.speedKmh * dtSec) / 3600f else 0f
                            val dFuelL = if (engineOn && snapshot.fuelRateLph.isFinite() && snapshot.fuelRateLph > 0f && !(uiState.settings.dfcoEnabled && snapshot.isDfco)) {
                                (snapshot.fuelRateLph * dtSec) / 3600f
                            } else 0f
                            if (engineOn) driveTimeAccumSec += dtSec
                            val wholeDriveSec = driveTimeAccumSec.toLong()
                            if (wholeDriveSec > 0L) driveTimeAccumSec -= wholeDriveSec.toFloat()
                            val curEco = uiState.driverEconomy
                            val nextEco = curEco.copy(
                                dayDistKm = curEco.dayDistKm + dDistKm,
                                dayFuelUsedL = curEco.dayFuelUsedL + dFuelL,
                                dayDriveTimeSec = curEco.dayDriveTimeSec + wholeDriveSec,
                                weekDistKm = curEco.weekDistKm + dDistKm,
                                weekFuelUsedL = curEco.weekFuelUsedL + dFuelL,
                            )
                            uiState = uiState.copy(driverEconomy = nextEco)
                            ecoPersistTick++
                            if (ecoPersistTick >= 60) {
                                ecoPersistTick = 0
                                settingsStore.saveDriverEconomy(nextEco)
                            }
                        }
                    }

                    // Update clock/date/network/media roughly once per second (every 6 ticks)
                    if (loopIdx % 6 == 0) {
                        val d = Date()
                        val clk = clockFmt.format(d)
                        val dt = dateFmt.format(d)
                        val curDayKey = com.autometrics.ferrumobd.ui.DriverEconomyCalc.operationalDayKey(d.time)
                        val curWeekKey = com.autometrics.ferrumobd.ui.DriverEconomyCalc.operationalWeekKey(d.time)
                        if (curDayKey != uiState.driverEconomy.dateKey || curWeekKey != uiState.driverEconomy.weekKey) {
                            val rolled = com.autometrics.ferrumobd.ui.DriverEconomyCalc.rolloverIfNeeded(
                                uiState.driverEconomy,
                                curDayKey,
                                curWeekKey,
                            )
                            uiState = uiState.copy(driverEconomy = rolled)
                            settingsStore.saveDriverEconomy(rolled)
                        }
                        val okCount = ObdForegroundService.uploadOkCount.get()
                        val errCount = ObdForegroundService.uploadErrCount.get()
                        val pendingCount = ObdForegroundService.pendingUploadCount.get()
                        val online = ObdForegroundService.isNetworkOnline.get()
                        val np = com.autometrics.ferrumobd.service.MediaMonitorService.refreshNowPlaying(this@MainActivity)
                        val playing = np.isPlaying || (audioManager?.isMusicActive == true)

                        if (clk != lastClock || dt != lastDate ||
                            okCount != lastOk || errCount != lastErr ||
                            pendingCount != lastPending || online != lastOnline ||
                            playing != lastMedia || peakSpeed != uiState.maxSpeedKmh ||
                            np != uiState.nowPlaying
                        ) {
                            lastClock = clk
                            lastDate = dt
                            lastOk = okCount
                            lastErr = errCount
                            lastPending = pendingCount
                            lastOnline = online
                            lastMedia = playing
                            uiState = uiState.copy(
                                clockText = clk,
                                dateText = dt,
                                uploadOkCount = okCount,
                                uploadErrCount = errCount,
                                pendingUploadCount = pendingCount,
                                networkOnline = online,
                                mediaPlaying = playing,
                                maxSpeedKmh = peakSpeed,
                                nowPlaying = np,
                            )
                        }
                    }
                    loopIdx++
                    delay(150L)
                }
            }
            FerrumApp(
                state = uiState,
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                actions = this,
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyAutomotiveImmersiveMode()
        }
    }

    private fun applyAutomotiveImmersiveMode() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                window.setDecorFitsSystemWindows(false)
                window.insetsController?.let { controller ->
                    controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    controller.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
            }
        }
    }

    private fun requestRuntimePermissions() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun nextBrcPath(): String {
        if (!uiState.brcRecordingEnabled) return ""
        val dir = File(getExternalFilesDir("recordings") ?: filesDir, "brc").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        return File(dir, "ferrum_$stamp.brc").absolutePath
    }

    private fun sendMediaKey(keyCode: Int) {
        val am = audioManager ?: return
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t + 10, KeyEvent.ACTION_UP, keyCode, 0))
    }

    override fun onMediaPrevious() {
        com.autometrics.ferrumobd.service.MediaMonitorService.sendTransportAction(this, "PREV")
        uiState = uiState.copy(statusMessage = "Multimídia: faixa anterior")
    }

    override fun onMediaPlayPause() {
        com.autometrics.ferrumobd.service.MediaMonitorService.sendTransportAction(this, "PLAY_PAUSE")
        val toggled = !uiState.mediaPlaying
        uiState = uiState.copy(
            mediaPlaying = toggled,
            statusMessage = if (toggled) "Multimídia: Play" else "Multimídia: Pause",
        )
    }

    override fun onMediaNext() {
        com.autometrics.ferrumobd.service.MediaMonitorService.sendTransportAction(this, "NEXT")
        uiState = uiState.copy(statusMessage = "Multimídia: próxima faixa")
    }

    override fun onOpenMediaPermission() {
        com.autometrics.ferrumobd.service.MediaMonitorService.openListenerSettings(this)
    }

    override fun onSyncStudioDashboards() {
        val url = uiState.serverUrl
        val email = uiState.email
        val dev = uiState.deviceId
        CoroutineScope(Dispatchers.Main).launch {
            val synced = studioRepo.sync(url, email, dev)
            uiState = uiState.copy(
                studioPages = synced,
                statusMessage = "Studio: ${synced.size} página(s) sincronizada(s)",
            )
        }
    }

    override fun onSaveWireGuardConfig(configText: String) {
        com.autometrics.ferrumobd.vpn.WireGuardManager.saveConfig(this, configText)
        val st = com.autometrics.ferrumobd.vpn.WireGuardManager.currentState(this)
        uiState = uiState.copy(wgState = st, statusMessage = "VPN WireGuard: configuração salva.")
    }

    override fun onToggleWireGuardAutoConnect(enabled: Boolean) {
        com.autometrics.ferrumobd.vpn.WireGuardManager.setAutoConnect(this, enabled)
        uiState = uiState.copy(wgState = uiState.wgState.copy(autoConnect = enabled))
    }

    override fun onToggleWireGuard() {
        if (uiState.wgState.connected) {
            com.autometrics.ferrumobd.vpn.WireGuardManager.disconnect(this) { st ->
                runOnUiThread { uiState = uiState.copy(wgState = st, statusMessage = "VPN: ${st.statusText}") }
            }
            return
        }
        val consent = com.autometrics.ferrumobd.vpn.WireGuardManager.prepareIntent(this)
        if (consent != null) {
            vpnConsentLauncher.launch(consent)
        } else {
            com.autometrics.ferrumobd.vpn.WireGuardManager.connect(this) { st ->
                runOnUiThread { uiState = uiState.copy(wgState = st, statusMessage = "VPN: ${st.statusText}") }
            }
        }
    }

    @android.annotation.SuppressLint("BatteryLife")
    override fun onRequestBatteryOptimizationExemption() {
        runCatching {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                android.net.Uri.parse("package:$packageName"),
            )
            startActivity(intent)
        }
    }

    override fun onClearMil() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeClearDtcs(sessionHandle)
        }
        snapshot.dtcCount = 0
        snapshot.dtcs = ""
        telemetryTick.intValue = telemetryTick.intValue + 1
        uiState = uiState.copy(statusMessage = "Comando Mode 04 enviado: Luz da Injeção (MIL) apagada")
    }

    override fun onClearDtcs() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeClearDtcs(sessionHandle)
        }
        snapshot.dtcCount = 0
        snapshot.dtcs = ""
        telemetryTick.intValue = telemetryTick.intValue + 1
        uiState = uiState.copy(statusMessage = "Comando Mode 04 enviado: Erros (DTCs) apagados")
    }

    override fun onResetMapDefaults() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeResetMapDefaults(sessionHandle)
        }
        val defaultProfile = uiState.profiles.firstOrNull { it.slug == "renault-d4d" }?.slug
            ?: uiState.profiles.firstOrNull()?.slug
            ?: "renault-d4d"
        snapshot.slots[TelemetrySnapshot.SLOT_TRIP_DIST_KM] = 0f
        snapshot.slots[TelemetrySnapshot.SLOT_ENGINE_RUN_TIME_S] = 0f
        telemetryTick.intValue = telemetryTick.intValue + 1
        uiState = uiState.copy(
            selectedProfileSlug = defaultProfile,
            maxSpeedKmh = 0f,
            statusMessage = "Mapa/ECU e viagem resetados para o padrão ($defaultProfile)",
        )
    }

    override fun onSelectProfile(slug: String) {
        uiState = uiState.copy(
            selectedProfileSlug = slug,
            statusMessage = "Perfil ativo: $slug",
        )
    }

    override fun onStartSimulator() {
        if (!FerrumNative.isLoaded || sessionHandle == 0L) {
            uiState = uiState.copy(statusMessage = "Biblioteca nativa libferrum_android_jni.so não carregada.")
            return
        }
        btBridge.close()
        val ok = FerrumNative.nativeStartSimulator(
            handle = sessionHandle,
            profileSlug = uiState.selectedProfileSlug,
            email = uiState.email,
            deviceId = uiState.deviceId,
            brcPath = nextBrcPath(),
        )
        if (ok) {
            FerrumNative.setPriorityPidMask(sessionHandle, currentPriorityPidMask)
            ObdForegroundService.start(this, sessionHandle, uiState.serverUrl, uiState.cloudUploadEnabled)
            uiState = uiState.copy(
                maxSpeedKmh = 0f,
                statusMessage = "Simulador ativo (${uiState.selectedProfileSlug})",
            )
        } else {
            uiState = uiState.copy(statusMessage = "Falha ao iniciar simulador.")
        }
    }

    override fun onConnectRfcomm(adapter: BondedAdapterItem) {
        connectBluetooth(adapter, useBle = false)
    }

    override fun onConnectBle(adapter: BondedAdapterItem) {
        connectBluetooth(adapter, useBle = true)
    }

    private fun connectBluetooth(adapter: BondedAdapterItem, useBle: Boolean) {
        if (!FerrumNative.isLoaded || sessionHandle == 0L) return
        val mode = if (useBle) "BLE" else "RFCOMM"
        Log.i("OBDLogBT", "Starting $mode connection to ${adapter.name} (${adapter.address})")
        uiState = uiState.copy(statusMessage = "Conectando $mode em ${adapter.name}...")
        Thread {
            try {
                val port = if (useBle) {
                    btBridge.startBleBridge(this, adapter.address)
                } else {
                    btBridge.startRfcommBridge(this, adapter.address)
                }
                val ok = FerrumNative.nativeStartLive(
                    handle = sessionHandle,
                    tcpAddr = "127.0.0.1:$port",
                    profileSlug = uiState.selectedProfileSlug,
                    adapterName = adapter.name,
                    macHex = adapter.address,
                    email = uiState.email,
                    deviceId = uiState.deviceId,
                    brcPath = nextBrcPath(),
                )
                Log.i("OBDLogBT", "nativeStartLive($mode, 127.0.0.1:$port) -> $ok")
                runOnUiThread {
                    if (ok) {
                        FerrumNative.setPriorityPidMask(sessionHandle, currentPriorityPidMask)
                        btManager?.saveLastObdScanner(adapter.address, adapter.name, useBle)
                        ObdForegroundService.start(this, sessionHandle, uiState.serverUrl, uiState.cloudUploadEnabled)
                        uiState = uiState.copy(
                            maxSpeedKmh = 0f,
                            statusMessage = "Conectado: ${adapter.name} ($mode, loopback:$port)",
                        )
                    } else {
                        uiState = uiState.copy(statusMessage = "Falha ao iniciar sessão Rust para ${adapter.name}")
                    }
                }
            } catch (e: Exception) {
                Log.e("OBDLogBT", "$mode connect error for ${adapter.name}", e)
                runOnUiThread {
                    uiState = uiState.copy(statusMessage = "Erro BT ($mode): ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }.start()
    }

    override fun onStopSession() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeStop(sessionHandle)
        }
        btBridge.close()
        if (uiState.settings.continuousGpsTracking) {
            runCatching { ObdForegroundService.startKeepAlive(this) }
        } else {
            ObdForegroundService.stop(this)
        }
        telemetryTick.intValue = telemetryTick.intValue + 1
        uiState = uiState.copy(statusMessage = "Sessão encerrada.")
    }

    override fun onRefreshBluetooth() {
        val mgr = btManager ?: return
        val (enabled, name, discovering) = mgr.getAdapterSummary()
        val (mediaList, obdList) = mgr.buildDeviceLists()
        uiState = uiState.copy(
            btEnabled = enabled,
            btAdapterName = name,
            btDiscovering = discovering,
            mediaBtDevices = mediaList,
            obdBtDevices = obdList,
            bondedAdapters = obdList.filter { it.isBonded },
        )
    }

    override fun onToggleBluetooth(enabled: Boolean) {
        val ok = btManager?.setBluetoothEnabled(enabled) == true
        uiState = uiState.copy(
            statusMessage = when {
                !ok -> "Não foi possível alterar o estado do Bluetooth"
                enabled -> "Ativando Bluetooth..."
                else -> "Desativando Bluetooth..."
            },
        )
        onRefreshBluetooth()
    }

    override fun onScanBluetooth() {
        val mgr = btManager ?: return
        val (_, _, discovering) = mgr.getAdapterSummary()
        if (discovering) {
            mgr.stopDiscovery()
            uiState = uiState.copy(statusMessage = "Busca Bluetooth encerrada.")
        } else {
            val started = mgr.startDiscovery()
            uiState = uiState.copy(
                statusMessage = if (started) "Buscando dispositivos Bluetooth próximos..." else "Falha ao iniciar busca (verifique se o BT está ativo).",
            )
        }
        onRefreshBluetooth()
    }

    override fun onMakeDiscoverable() {
        btManager?.makeDiscoverable(this, 120)
        uiState = uiState.copy(statusMessage = "Central visível para pareamento por 120 s (PIN padrão: 1234).")
    }

    override fun onPairBluetooth(address: String) {
        val ok = btManager?.pairDevice(address) == true
        uiState = uiState.copy(
            statusMessage = if (ok) "Solicitando pareamento com $address..." else "Falha ao iniciar pareamento com $address.",
        )
    }

    override fun onUnpairBluetooth(address: String) {
        val ok = btManager?.unpairDevice(address) == true
        uiState = uiState.copy(
            statusMessage = if (ok) "Dispositivo $address removido." else "Falha ao remover $address.",
        )
        onRefreshBluetooth()
    }

    override fun onConnectMediaBt(address: String) {
        val ok = btManager?.connectMediaDevice(address) == true
        uiState = uiState.copy(
            statusMessage = if (ok) "Conectando mídia (A2DP/HFP) em $address..." else "Perfil A2DP/HFP não disponível para $address.",
        )
    }

    override fun onDisconnectMediaBt(address: String) {
        btManager?.disconnectMediaDevice(address)
        uiState = uiState.copy(statusMessage = "Desconectando mídia de $address...")
        onRefreshBluetooth()
    }

    override fun onToggleBtCategory(item: BondedAdapterItem) {
        btManager?.toggleDeviceCategory(item.address, item.category)
        val dest = if (item.category == com.autometrics.ferrumobd.bt.BluetoothDeviceCategory.MEDIA) "Scanner OBD" else "Mídia"
        uiState = uiState.copy(statusMessage = "${item.name} movido para $dest.")
    }

    override fun onUpdateServerUrl(url: String) {
        uiState = uiState.copy(serverUrl = url)
        settingsStore.saveCloudConfig(url, uiState.email, uiState.deviceId, uiState.cloudUploadEnabled)
    }

    override fun onUpdateEmail(email: String) {
        uiState = uiState.copy(email = email)
        settingsStore.saveCloudConfig(uiState.serverUrl, email, uiState.deviceId, uiState.cloudUploadEnabled)
    }

    override fun onUpdateDeviceId(id: String) {
        uiState = uiState.copy(deviceId = id)
        settingsStore.saveCloudConfig(uiState.serverUrl, uiState.email, id, uiState.cloudUploadEnabled)
    }

    override fun onToggleCloudUpload(enabled: Boolean) {
        uiState = uiState.copy(cloudUploadEnabled = enabled)
        settingsStore.saveCloudConfig(uiState.serverUrl, uiState.email, uiState.deviceId, enabled)
        if (enabled && uiState.settings.continuousGpsTracking && sessionHandle == 0L) {
            runCatching { ObdForegroundService.startKeepAlive(this) }
        }
    }

    override fun onSyncOfflineNow() {
        ObdForegroundService.syncPendingNow(this)
        uiState = uiState.copy(statusMessage = "Sincronizando fila offline (${uiState.pendingUploadCount} itens)...")
    }

    override fun onToggleBrcRecording(enabled: Boolean) {
        uiState = uiState.copy(brcRecordingEnabled = enabled)
    }

    override fun onUpdateSettings(settings: com.autometrics.ferrumobd.ui.AppSettings) {
        settingsStore.saveSettings(settings)
        if (settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        uiState = uiState.copy(settings = settings)
        if (settings.autoSyncCarScannerBrc && uiState.cloudUploadEnabled && uiState.serverUrl.isNotBlank()) {
            ObdForegroundService.startBrcSync(this, uiState.serverUrl, uiState.email, uiState.deviceId)
        }
    }

    override fun onUpdateDashboardPages(pages: List<com.autometrics.ferrumobd.ui.DashboardPageConfig>) {
        settingsStore.savePages(pages)
        uiState = uiState.copy(dashboardPages = pages)
    }

    override fun onScanAllSensors() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeScanAllSensors(sessionHandle)
        }
    }

    override fun onUpdatePriorityPidMask(mask: Int) {
        currentPriorityPidMask = mask
        FerrumNative.setPriorityPidMask(sessionHandle, mask)
    }

    override fun onConnectDefaultScanner() {
        onRefreshBluetooth()
        val lastMac = btManager?.getLastObdScannerMac()
        val bondedScanners = uiState.obdBtDevices.filter { it.isBonded }
        val target = bondedScanners.firstOrNull { lastMac != null && it.address.equals(lastMac, ignoreCase = true) }
            ?: bondedScanners.firstOrNull()
        if (target != null) {
            Log.i("OBDLogBT", "Manual connect to default scanner ${target.name} (${target.address})")
            connectBluetooth(target, target.isBlePreferred)
        } else {
            uiState = uiState.copy(statusMessage = "Nenhum scanner OBD pareado — abra Bluetooth.")
        }
    }

    private fun checkForUpdatesSilently() {
        val url = uiState.serverUrl
        if (url.isBlank()) return
        CoroutineScope(Dispatchers.Main).launch {
            val remote = appUpdater.fetchRemoteVersion(url)
            if (AppUpdater.isUpdateAvailable(BuildConfig.VERSION_CODE, BuildConfig.GIT_SHA, remote)) {
                uiState = uiState.copy(availableUpdate = remote)
            }
        }
    }

    override fun onDismissUpdate() {
        uiState = uiState.copy(availableUpdate = null)
    }

    override fun onCheckUpdateNow() {
        val url = uiState.serverUrl
        uiState = uiState.copy(statusMessage = "Verificando atualizações em $url...")
        CoroutineScope(Dispatchers.Main).launch {
            val remote = appUpdater.fetchRemoteVersion(url)
            if (AppUpdater.isUpdateAvailable(BuildConfig.VERSION_CODE, BuildConfig.GIT_SHA, remote)) {
                uiState = uiState.copy(availableUpdate = remote, statusMessage = "Nova atualização encontrada!")
            } else {
                uiState = uiState.copy(statusMessage = "App já está atualizado (v${BuildConfig.VERSION_NAME}).")
            }
        }
    }

    override fun onAdjustRevenue(deltaBrl: Float) {
        val nextRev = (uiState.driverEconomy.revenueBrl + deltaBrl).coerceAtLeast(0f)
        val nextEco = uiState.driverEconomy.copy(revenueBrl = nextRev)
        uiState = uiState.copy(driverEconomy = nextEco)
        settingsStore.saveDriverEconomy(nextEco)
    }

    override fun onAdjustFuelPrice(deltaBrl: Float) {
        val rounded = (kotlin.math.round((uiState.settings.fuelPricePerL + deltaBrl) * 100f) / 100f)
        val nextPrice = rounded.coerceIn(0.50f, 25.00f)
        val nextSettings = uiState.settings.copy(fuelPricePerL = nextPrice)
        uiState = uiState.copy(settings = nextSettings)
        settingsStore.saveSettings(nextSettings)
    }

    override fun onSetRevenue(valueBrl: Float) {
        val nextRev = (kotlin.math.round(valueBrl.coerceAtLeast(0f) * 100f) / 100f)
        val nextEco = uiState.driverEconomy.copy(revenueBrl = nextRev)
        uiState = uiState.copy(driverEconomy = nextEco)
        settingsStore.saveDriverEconomy(nextEco)
    }

    override fun onSetFuelPrice(valueBrl: Float) {
        val nextPrice = (kotlin.math.round(valueBrl * 100f) / 100f).coerceIn(0.50f, 25.00f)
        val nextSettings = uiState.settings.copy(fuelPricePerL = nextPrice)
        uiState = uiState.copy(settings = nextSettings)
        settingsStore.saveSettings(nextSettings)
    }

    override fun onEvalFormula(formula: String, payloadHex: String): Float {
        return FerrumNative.evalCustomFormula(formula, payloadHex)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDiagBridgeIntent(intent)
    }

    private fun handleDiagBridgeIntent(intent: android.content.Intent?) {
        val unpairMac = intent?.getStringExtra("unpair_mac")
        if (!unpairMac.isNullOrBlank()) {
            val ok = btManager?.unpairDevice(unpairMac) == true
            Log.i("OBDLogBT", "ADB removeBond($unpairMac) -> $ok")
        }
        if (intent?.getBooleanExtra("diag_bridge", false) != true) return
        autoConnectTriggered = true
        onStopSession()
        val mac = intent.getStringExtra("diag_mac")
            ?: btManager?.getLastObdScannerMac()
            ?: "00:10:CC:4F:36:03"
        Thread({
            try {
                val port = btBridge.startRfcommBridge(this, mac, fixedPort = 35000)
                Log.i("OBDLogBT", "Diagnostic bridge ready on 127.0.0.1:$port for $mac")
            } catch (e: Exception) {
                Log.e("OBDLogBT", "Diagnostic bridge failed: ${e.message}")
            }
        }, "obdlog-diag-bridge").apply { isDaemon = true; start() }
    }

    override fun onDestroy() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeStop(sessionHandle)
            FerrumNative.nativeDestroySession(sessionHandle)
            sessionHandle = 0L
        }
        btBridge.close()
        btManager?.stop()
        btManager = null
        if (uiState.settings.continuousGpsTracking) {
            runCatching { ObdForegroundService.startKeepAlive(this) }
        } else {
            ObdForegroundService.stop(this)
        }
        super.onDestroy()
    }
}
