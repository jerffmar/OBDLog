package com.autometrics.ferrumobd

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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
import com.autometrics.ferrumobd.bt.BluetoothLoopbackBridge
import com.autometrics.ferrumobd.bt.BondedAdapterItem
import com.autometrics.ferrumobd.jni.FerrumNative
import com.autometrics.ferrumobd.jni.TelemetryPageReader
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import com.autometrics.ferrumobd.service.ObdForegroundService
import com.autometrics.ferrumobd.ui.FerrumApp
import com.autometrics.ferrumobd.ui.FerrumUiActions
import com.autometrics.ferrumobd.ui.FerrumUiState
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity(), FerrumUiActions {
    private var sessionHandle: Long = 0L
    private var pageReader: TelemetryPageReader? = null
    private val snapshot = TelemetrySnapshot()
    private val btBridge = BluetoothLoopbackBridge()
    private var audioManager: AudioManager? = null

    private var uiState by mutableStateOf(FerrumUiState())
    private val telemetryTick = mutableIntStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshBluetooth()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyAutomotiveImmersiveMode()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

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
            selectedProfileSlug = profiles.firstOrNull { it.slug.contains("k7m") }?.slug
                ?: profiles.firstOrNull()?.slug
                ?: "dacia_renault_k7m",
            pendingUploadCount = initialPending,
            networkOnline = ObdForegroundService.isNetworkOnline.get(),
            clockText = clockFmt.format(now),
            dateText = dateFmt.format(now),
            mediaPlaying = audioManager?.isMusicActive == true,
            nativeLoaded = FerrumNative.isLoaded,
        )
        if (initialPending > 0) {
            ObdForegroundService.syncPendingNow(this)
        }

        requestRuntimePermissions()

        setContent {
            LaunchedEffect(sessionHandle) {
                var lastOk = -1
                var lastErr = -1
                var lastPending = -1
                var lastOnline = !ObdForegroundService.isNetworkOnline.get()
                var lastClock = uiState.clockText
                var lastDate = uiState.dateText
                var lastMedia = uiState.mediaPlaying
                var peakSpeed = uiState.maxSpeedKmh
                var loopIdx = 0

                while (true) {
                    val updated = pageReader?.readInto(snapshot) == true
                    if (updated) {
                        telemetryTick.intValue = telemetryTick.intValue + 1
                        if (snapshot.speedKmh > peakSpeed) {
                            peakSpeed = snapshot.speedKmh
                        }
                    }

                    // Update clock/date/network/media roughly once per second (every 6 ticks)
                    if (loopIdx % 6 == 0) {
                        val d = Date()
                        val clk = clockFmt.format(d)
                        val dt = dateFmt.format(d)
                        val okCount = ObdForegroundService.uploadOkCount.get()
                        val errCount = ObdForegroundService.uploadErrCount.get()
                        val pendingCount = ObdForegroundService.pendingUploadCount.get()
                        val online = ObdForegroundService.isNetworkOnline.get()
                        val playing = audioManager?.isMusicActive == true

                        if (clk != lastClock || dt != lastDate ||
                            okCount != lastOk || errCount != lastErr ||
                            pendingCount != lastPending || online != lastOnline ||
                            playing != lastMedia || peakSpeed != uiState.maxSpeedKmh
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

    private fun requestRuntimePermissions() {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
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
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        uiState = uiState.copy(statusMessage = "Multimídia: faixa anterior")
    }

    override fun onMediaPlayPause() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val toggled = !uiState.mediaPlaying
        uiState = uiState.copy(
            mediaPlaying = toggled,
            statusMessage = if (toggled) "Multimídia: Play" else "Multimídia: Pause",
        )
    }

    override fun onMediaNext() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        uiState = uiState.copy(statusMessage = "Multimídia: próxima faixa")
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
        val defaultProfile = uiState.profiles.firstOrNull { it.slug.contains("k7m") }?.slug
            ?: uiState.profiles.firstOrNull()?.slug
            ?: "dacia_renault_k7m"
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
        uiState = uiState.copy(statusMessage = "Conectando ${if (useBle) "BLE" else "RFCOMM"} em ${adapter.name}...")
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
                runOnUiThread {
                    if (ok) {
                        ObdForegroundService.start(this, sessionHandle, uiState.serverUrl, uiState.cloudUploadEnabled)
                        uiState = uiState.copy(
                            maxSpeedKmh = 0f,
                            statusMessage = "Conectado: ${adapter.name} (loopback:$port)",
                        )
                    } else {
                        uiState = uiState.copy(statusMessage = "Falha ao iniciar sessão Rust para ${adapter.name}")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    uiState = uiState.copy(statusMessage = "Erro BT: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }.start()
    }

    override fun onConnectWifi(addr: String) {
        if (!FerrumNative.isLoaded || sessionHandle == 0L) return
        btBridge.close()
        val ok = FerrumNative.nativeStartLive(
            handle = sessionHandle,
            tcpAddr = addr.trim(),
            profileSlug = uiState.selectedProfileSlug,
            adapterName = "WiFi ELM327",
            macHex = "",
            email = uiState.email,
            deviceId = uiState.deviceId,
            brcPath = nextBrcPath(),
        )
        if (ok) {
            ObdForegroundService.start(this, sessionHandle, uiState.serverUrl, uiState.cloudUploadEnabled)
            uiState = uiState.copy(
                maxSpeedKmh = 0f,
                statusMessage = "Conectando Wi-Fi TCP $addr...",
            )
        } else {
            uiState = uiState.copy(statusMessage = "Falha ao iniciar sessão Wi-Fi TCP.")
        }
    }

    override fun onStopSession() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeStop(sessionHandle)
        }
        btBridge.close()
        ObdForegroundService.stop(this)
        telemetryTick.intValue = telemetryTick.intValue + 1
        uiState = uiState.copy(statusMessage = "Sessão encerrada.")
    }

    override fun onRefreshBluetooth() {
        val list = BluetoothLoopbackBridge.listBondedAdapters(this)
        uiState = uiState.copy(bondedAdapters = list)
    }

    override fun onUpdateWifiAddress(addr: String) {
        uiState = uiState.copy(wifiAddress = addr)
    }

    override fun onUpdateServerUrl(url: String) {
        uiState = uiState.copy(serverUrl = url)
    }

    override fun onUpdateEmail(email: String) {
        uiState = uiState.copy(email = email)
    }

    override fun onUpdateDeviceId(id: String) {
        uiState = uiState.copy(deviceId = id)
    }

    override fun onToggleCloudUpload(enabled: Boolean) {
        uiState = uiState.copy(cloudUploadEnabled = enabled)
    }

    override fun onSyncOfflineNow() {
        ObdForegroundService.syncPendingNow(this)
        uiState = uiState.copy(statusMessage = "Sincronizando fila offline (${uiState.pendingUploadCount} itens)...")
    }

    override fun onToggleBrcRecording(enabled: Boolean) {
        uiState = uiState.copy(brcRecordingEnabled = enabled)
    }

    override fun onEvalFormula(formula: String, payloadHex: String): Float {
        return FerrumNative.evalCustomFormula(formula, payloadHex)
    }

    override fun onDestroy() {
        if (FerrumNative.isLoaded && sessionHandle != 0L) {
            FerrumNative.nativeStop(sessionHandle)
            FerrumNative.nativeDestroySession(sessionHandle)
            sessionHandle = 0L
        }
        btBridge.close()
        ObdForegroundService.stop(this)
        super.onDestroy()
    }
}
