package com.autometrics.ferrumobd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autometrics.ferrumobd.bt.BondedAdapterItem
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import com.autometrics.ferrumobd.jni.VehicleProfileInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Matte Slate-Charcoal Design System (matches reference screenshots)
internal val BgCanvas = Color(0xFF0F1319)
internal val CardSurface = Color(0xFF191F2A)
internal val CardElevated = Color(0xFF202736)
internal val CardHairline = Color(0xFF252D3D)
internal val TrackDark = Color(0xFF273040)

internal val AccentCyan = Color(0xFF29D3E8)
internal val AccentAmber = Color(0xFFF6B93B)
internal val AccentPink = Color(0xFFF075AE)
internal val AccentGreen = Color(0xFF3DD68C)
internal val AccentBlue = Color(0xFF5DA9F6)
internal val AccentViolet = Color(0xFFA688FA)
internal val AccentRed = Color(0xFFF25F5C)
internal val BadgeRedBg = Color(0xFF381E24)

internal val TextPrimary = Color(0xFFF1F5F9)
internal val TextSecondary = Color(0xFFD0D7E2)
internal val TextMuted = Color(0xFF8490A3)

internal val CardShape = RoundedCornerShape(14.dp)
internal val FullPillShape = RoundedCornerShape(50)
internal val InputShape = RoundedCornerShape(10.dp)

internal val SansTabular = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

private val MatteColorScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentGreen,
    tertiary = AccentAmber,
    background = BgCanvas,
    surface = CardSurface,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

data class FerrumUiState(
    val profiles: List<VehicleProfileInfo> = emptyList(),
    val selectedProfileSlug: String = "dacia_renault_k7m",
    val bondedAdapters: List<BondedAdapterItem> = emptyList(),
    val serverUrl: String = "https://node0.jerffmar.com",
    val email: String = "driver@autometrics.local",
    val deviceId: String = "ferrum-headunit",
    val cloudUploadEnabled: Boolean = true,
    val brcRecordingEnabled: Boolean = false,
    val uploadOkCount: Int = 0,
    val uploadErrCount: Int = 0,
    val pendingUploadCount: Int = 0,
    val networkOnline: Boolean = false,
    val clockText: String = "19:20",
    val dateText: String = "01-12-2026",
    val mediaPlaying: Boolean = false,
    val maxSpeedKmh: Float = 0f,
    val statusMessage: String = "Pronto • Selecione um perfil ou conecte",
    val nativeLoaded: Boolean = false,
    val btEnabled: Boolean = true,
    val btAdapterName: String = "Sandero",
    val btDiscovering: Boolean = false,
    val mediaBtDevices: List<BondedAdapterItem> = emptyList(),
    val obdBtDevices: List<BondedAdapterItem> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val dashboardPages: List<DashboardPageConfig> = defaultDashboardPages(),
    val brcFilesSynced: Int = 0,
    val brcFilesTotal: Int = 0,
    val brcPointsUploaded: Int = 0,
    val availableUpdate: com.autometrics.ferrumobd.update.RemoteApkInfo? = null,
    val driverEconomy: DriverEconomyState = DriverEconomyState(),
    val nowPlaying: com.autometrics.ferrumobd.service.MediaNowPlaying = com.autometrics.ferrumobd.service.MediaNowPlaying(),
    val studioPages: List<DashboardLayoutSpec> = emptyList(),
    val wgState: com.autometrics.ferrumobd.vpn.WireGuardUiState = com.autometrics.ferrumobd.vpn.WireGuardUiState(),
    val batteryOptIgnored: Boolean = false,
    val openMediaDashboardOnStart: Boolean = false,
)

interface FerrumUiActions {
    fun onSelectProfile(slug: String)
    fun onStartSimulator()
    fun onConnectRfcomm(adapter: BondedAdapterItem)
    fun onConnectBle(adapter: BondedAdapterItem)
    fun onStopSession()
    fun onRefreshBluetooth()
    fun onToggleBluetooth(enabled: Boolean)
    fun onScanBluetooth()
    fun onMakeDiscoverable()
    fun onPairBluetooth(address: String)
    fun onUnpairBluetooth(address: String)
    fun onConnectMediaBt(address: String)
    fun onDisconnectMediaBt(address: String)
    fun onToggleBtCategory(item: BondedAdapterItem)
    fun onUpdateServerUrl(url: String)
    fun onUpdateEmail(email: String)
    fun onUpdateDeviceId(id: String)
    fun onToggleCloudUpload(enabled: Boolean)
    fun onSyncOfflineNow()
    fun onToggleBrcRecording(enabled: Boolean)
    fun onEvalFormula(formula: String, payloadHex: String): Float
    fun onClearMil()
    fun onClearDtcs()
    fun onResetMapDefaults()
    fun onMediaPrevious()
    fun onMediaPlayPause()
    fun onMediaNext()
    fun onUpdateSettings(settings: AppSettings)
    fun onUpdateDashboardPages(pages: List<DashboardPageConfig>)
    fun onScanAllSensors()
    fun onConnectDefaultScanner()
    fun onDismissUpdate()
    fun onCheckUpdateNow()
    fun onAdjustRevenue(deltaBrl: Float)
    fun onAdjustFuelPrice(deltaBrl: Float)
    fun onSetRevenue(valueBrl: Float)
    fun onSetFuelPrice(valueBrl: Float)
    fun onOpenMediaPermission()
    fun onSyncStudioDashboards()
    fun onSaveWireGuardConfig(configText: String)
    fun onToggleWireGuardAutoConnect(enabled: Boolean)
    fun onToggleWireGuard()
    fun onRequestBatteryOptimizationExemption()
    fun onUpdatePriorityPidMask(mask: Int)
}

internal enum class ConfirmAction {
    CLEAR_MIL,
    CLEAR_DTC,
    RESET_MAP,
}

/**
 * Fixed-size zero-allocation circular buffer for live graphs & sparklines.
 */
internal class TelemetryRingHistory(val capacity: Int = 52) {
    val rpm = FloatArray(capacity)
    val speed = FloatArray(capacity)
    val tps = FloatArray(capacity)
    val kml = FloatArray(capacity)
    var size = 0
    var head = 0
    var peakRpm = 0f
    var peakSpeed = 0f

    fun push(rpmVal: Float, speedVal: Float, tpsVal: Float, kmlVal: Float) {
        val r = if (rpmVal.isNaN()) 0f else rpmVal.coerceAtLeast(0f)
        val s = if (speedVal.isNaN()) 0f else speedVal.coerceAtLeast(0f)
        val t = if (tpsVal.isNaN()) 0f else tpsVal.coerceIn(0f, 100f)
        val k = if (kmlVal.isNaN()) 0f else kmlVal.coerceIn(0f, 40f)
        rpm[head] = r
        speed[head] = s
        tps[head] = t
        kml[head] = k
        head = (head + 1) % capacity
        if (size < capacity) size++
        if (r > peakRpm) peakRpm = r
        if (s > peakSpeed) peakSpeed = s
    }

    fun getChronological(arr: FloatArray, index: Int): Float {
        if (size == 0) return 0f
        val start = if (size < capacity) 0 else head
        return arr[(start + index) % capacity]
    }

    fun resetPeaks() {
        peakRpm = 0f
        peakSpeed = 0f
    }
}

@Composable
fun FerrumApp(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
) {
    MaterialTheme(colorScheme = MatteColorScheme) {
        var currentRoute by remember { mutableStateOf(AppRoute.HOME) }
        var wasConnected by remember { mutableStateOf(false) }
        var hudMode by remember { mutableStateOf(false) }
        var pendingConfirm by remember { mutableStateOf<ConfirmAction?>(null) }

        val history = remember {
            TelemetryRingHistory().apply {
                val seedKml = floatArrayOf(11.2f, 12.0f, 11.8f, 13.4f, 14.1f, 13.7f, 15.2f, 15.8f, 14.9f, 15.6f)
                val seedRpm = floatArrayOf(1800f, 2100f, 2450f, 2300f, 2750f, 3100f, 2600f, 2400f, 2550f, 2450f)
                val seedSpd = floatArrayOf(54f, 62f, 70f, 68f, 78f, 86f, 82f, 76f, 84f, 87f)
                val seedTps = floatArrayOf(18f, 24f, 30f, 22f, 38f, 44f, 26f, 20f, 31f, 34f)
                for (i in seedKml.indices) {
                    push(seedRpm[i], seedSpd[i], seedTps[i], seedKml[i])
                }
            }
        }

        LaunchedEffect(currentRoute, hudMode) {
            when {
                hudMode -> actions.onUpdatePriorityPidMask(ScannerPidPriority.maskForHud())
                currentRoute == AppRoute.DASHBOARD -> Unit // handled per-page by FullScreenDashboardScreen
                currentRoute == AppRoute.ALL_SENSORS -> actions.onUpdatePriorityPidMask(ScannerPidPriority.maskForAllSensors())
                currentRoute == AppRoute.ACCELERATION -> actions.onUpdatePriorityPidMask(ScannerPidPriority.maskForAcceleration())
                currentRoute == AppRoute.RECORDING -> actions.onUpdatePriorityPidMask(ScannerPidPriority.maskForCorrida())
                else -> actions.onUpdatePriorityPidMask(ScannerPidPriority.maskForIdleRoute())
            }
        }

        val tickVal = telemetryTick.intValue
        LaunchedEffect(tickVal) {
            if (tickVal > 0) {
                history.push(
                    rpmVal = snapshot.rpm,
                    speedVal = snapshot.speedKmh,
                    tpsVal = snapshot.tpsPct,
                    kmlVal = if (snapshot.isDfco) 30f else snapshot.instantKml,
                )
            }
            val nowConnected = snapshot.connState == TelemetrySnapshot.STATE_LIVE ||
                snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR
            if (nowConnected && !wasConnected && state.settings.autoOpenDashboardOnConnect) {
                currentRoute = AppRoute.DASHBOARD
            }
            wasConnected = nowConnected
        }

        if (hudMode) {
            HudMirrorScreen(
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                onExitHud = { hudMode = false },
            )
            return@MaterialTheme
        }

        state.availableUpdate?.let { remote ->
            UpdatePromptDialog(
                remoteInfo = remote,
                serverUrl = state.serverUrl,
                onDismiss = actions::onDismissUpdate,
            )
        }

        pendingConfirm?.let { action ->
            val (title, body) = when (action) {
                ConfirmAction.CLEAR_MIL -> "Apagar luz da injeção (MIL)" to
                    "Enviar comando OBD Mode 04 para apagar a luz Check Engine na ECU?"
                ConfirmAction.CLEAR_DTC -> "Apagar códigos de falha" to
                    "Limpar os códigos armazenados e pendentes via OBD Mode 04?"
                ConfirmAction.RESET_MAP -> "Resetar mapa para padrão" to
                    "Restaurar parâmetros adaptativos, perfil padrão, distância e tempo de motor?"
            }
            AlertDialog(
                onDismissRequest = { pendingConfirm = null },
                containerColor = CardElevated,
                shape = CardShape,
                title = { Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
                text = { Text(body, color = TextSecondary, fontSize = 13.sp) },
                confirmButton = {
                    PillButton(
                        label = "Confirmar",
                        bgColor = AccentCyan,
                        textColor = BgCanvas,
                        height = 36.dp,
                        onClick = {
                            when (action) {
                                ConfirmAction.CLEAR_MIL -> actions.onClearMil()
                                ConfirmAction.CLEAR_DTC -> actions.onClearDtcs()
                                ConfirmAction.RESET_MAP -> {
                                    history.resetPeaks()
                                    actions.onResetMapDefaults()
                                }
                            }
                            pendingConfirm = null
                        },
                    )
                },
                dismissButton = {
                    TextButton(onClick = { pendingConfirm = null }) {
                        Text("Cancelar", color = TextMuted)
                    }
                },
            )
        }

        when (currentRoute) {
            AppRoute.HOME -> HomeMenuScreen(
                state = state,
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                actions = actions,
                onNavigate = { route ->
                    val ecuReady = snapshot.isEcuConnected || snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR
                    if ((route == AppRoute.DASHBOARD || route == AppRoute.ALL_SENSORS) && !ecuReady) {
                        return@HomeMenuScreen
                    }
                    currentRoute = route
                },
                onEnterHud = { hudMode = true },
            )
            AppRoute.DASHBOARD -> FullScreenDashboardScreen(
                state = state,
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                actions = actions,
                onBackToMenu = { currentRoute = AppRoute.HOME },
                onEnterHud = { hudMode = true },
                onRequestClearMil = { pendingConfirm = ConfirmAction.CLEAR_MIL },
                onRequestClearDtc = { pendingConfirm = ConfirmAction.CLEAR_DTC },
                onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
            )
            else -> {
                val screenTitle = when (currentRoute) {
                    AppRoute.ALL_SENSORS -> "Todos os Sensores"
                    AppRoute.DIAGNOSTICS -> "Códigos de Erro"
                    AppRoute.RECORDING -> "Gravação & Nuvem"
                    AppRoute.ACCELERATION -> "Teste de Aceleração"
                    AppRoute.BLUETOOTH -> "Bluetooth"
                    AppRoute.SETTINGS -> "Configurações"
                    else -> "OBDLog"
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgCanvas)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillButton("← Menu", CardElevated, TextPrimary, height = 34.dp) { currentRoute = AppRoute.HOME }
                        Spacer(Modifier.width(12.dp))
                        Text(screenTitle, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(state.clockText, style = SansTabular, color = TextMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (currentRoute) {
                            AppRoute.ALL_SENSORS -> AllSensorsScreen(state, snapshot, telemetryTick, actions::onScanAllSensors)
                            AppRoute.RECORDING -> GraphsAndLoggingScreen(
                                state = state,
                                snapshot = snapshot,
                                telemetryTick = telemetryTick,
                                history = history,
                                actions = actions,
                                onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                            )
                            AppRoute.DIAGNOSTICS -> DiagnosticsScreen(
                                snapshot = snapshot,
                                telemetryTick = telemetryTick,
                                serverUrl = state.serverUrl,
                                onRequestClearMil = { pendingConfirm = ConfirmAction.CLEAR_MIL },
                                onRequestClearDtc = { pendingConfirm = ConfirmAction.CLEAR_DTC },
                                onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                            )
                            AppRoute.ACCELERATION -> AccelerationTestScreen(
                                state = state,
                                snapshot = snapshot,
                                telemetryTick = telemetryTick,
                                onReset = {
                                    history.resetPeaks()
                                    actions.onResetMapDefaults()
                                },
                            )
                            AppRoute.BLUETOOTH -> BluetoothManagerScreen(state = state, actions = actions)
                            AppRoute.SETTINGS -> CategorizedSettingsScreen(
                                state = state,
                                actions = actions,
                                onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                            )
                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalLeftRail(
    selectedNav: Int,
    onSelectNav: (Int) -> Unit,
) {
    val items = listOf("Dashboard", "Viagens", "Diagnóstico", "Bluetooth", "Mais")
    Column(
        modifier = Modifier
            .width(74.dp)
            .fillMaxHeight()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        items.forEachIndexed { idx, label ->
            val selected = selectedNav == idx
            val tint = if (selected) TextPrimary else TextMuted
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectNav(idx) }
                    .padding(vertical = 11.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                NavVectorIcon(index = idx, color = tint)
                Spacer(Modifier.height(5.dp))
                Text(
                    text = label,
                    color = tint,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (idx < items.lastIndex) {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun NavVectorIcon(index: Int, color: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (index) {
            0 -> {
                // Speedometer / Gauge icon
                drawArc(
                    color = color,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(w * 0.1f, h * 0.15f),
                    size = Size(w * 0.8f, h * 0.8f),
                    style = stroke,
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.5f, h * 0.58f),
                    end = Offset(w * 0.72f, h * 0.34f),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            1 -> {
                // Car / Trips & Graph icon
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.62f)
                    lineTo(w * 0.28f, h * 0.32f)
                    lineTo(w * 0.72f, h * 0.32f)
                    lineTo(w * 0.82f, h * 0.62f)
                    close()
                }
                drawPath(path, color = color, style = stroke)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.58f),
                    size = Size(w * 0.76f, h * 0.22f),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = stroke,
                )
            }
            2 -> {
                // Wrench / Diagnostics icon
                drawCircle(
                    color = color,
                    radius = w * 0.24f,
                    center = Offset(w * 0.36f, h * 0.36f),
                    style = stroke,
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.52f, h * 0.52f),
                    end = Offset(w * 0.85f, h * 0.85f),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            3 -> {
                // Bluetooth rune icon
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.32f)
                    lineTo(w * 0.74f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.88f)
                    lineTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.74f, h * 0.32f)
                    lineTo(w * 0.28f, h * 0.68f)
                }
                drawPath(path, color = color, style = stroke)
            }
            else -> {
                // Hamburger / More icon
                for (yFrac in floatArrayOf(0.28f, 0.50f, 0.72f)) {
                    drawLine(
                        color = color,
                        start = Offset(w * 0.18f, h * yFrac),
                        end = Offset(w * 0.82f, h * yFrac),
                        strokeWidth = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopHeaderBar(
    title: String,
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    onStartSim: () -> Unit,
    onStop: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val active = snapshot.connState == TelemetrySnapshot.STATE_LIVE ||
        snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR ||
        snapshot.connState == TelemetrySnapshot.STATE_CONNECTING ||
        snapshot.connState == TelemetrySnapshot.STATE_NEGOTIATING

    val statusDotColor = when (snapshot.connState) {
        TelemetrySnapshot.STATE_LIVE, TelemetrySnapshot.STATE_SIMULATOR -> AccentGreen
        TelemetrySnapshot.STATE_CONNECTING, TelemetrySnapshot.STATE_NEGOTIATING -> AccentAmber
        TelemetrySnapshot.STATE_ERROR -> AccentRed
        else -> TextMuted
    }
    val statusWord = when (snapshot.connState) {
        TelemetrySnapshot.STATE_LIVE -> "Conectado"
        TelemetrySnapshot.STATE_SIMULATOR -> "Simulador"
        TelemetrySnapshot.STATE_CONNECTING, TelemetrySnapshot.STATE_NEGOTIATING -> "Conectando"
        TelemetrySnapshot.STATE_ERROR -> "Erro"
        else -> "Desconectado"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: Vehicle / Screen Name
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        // Center: Minimalist Digital Clock + Date + Offline indicator
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Text(
                text = state.dateText,
                style = SansTabular,
                color = TextMuted,
                fontSize = 12.sp,
            )
            Text(
                text = state.clockText,
                style = SansTabular,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
            )
            if (!state.networkOnline || state.pendingUploadCount > 0) {
                SubtleBadge(
                    text = if (state.pendingUploadCount > 0) "Fila ${state.pendingUploadCount}" else "Offline",
                    color = AccentAmber,
                )
            }
        }

        // Right: "• Connected   Disconnect" (exact reference header pattern)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(statusDotColor, CircleShape),
                )
                Text(
                    text = statusWord,
                    color = statusDotColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = if (active) "Desconectar" else "Conectar Sim",
                color = AccentCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = if (active) onStop else onStartSim)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

/**
 * Screen 1 — Dashboard with clean sub-tabs ("Drive", "Motor", "Economia") and top-right quick icons.
 */
@Composable
private fun DashboardScreen(
    subTab: Int,
    onSelectSubTab: (Int) -> Unit,
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    history: TelemetryRingHistory,
    actions: FerrumUiActions,
    onEnterHud: () -> Unit,
    onRequestClearMil: () -> Unit,
    onRequestClearDtc: () -> Unit,
    onRequestResetMap: () -> Unit,
) {
    val subTabs = listOf("Drive", "Motor", "Economia")

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-tab bar + right minimalist action chips (MIL, DTC, Reset, HUD)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                subTabs.forEachIndexed { idx, label ->
                    val active = subTab == idx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable { onSelectSubTab(idx) }
                            .padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (active) AccentCyan else TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(2.dp)
                                .background(if (active) AccentCyan else Color.Transparent),
                        )
                    }
                }
            }

            // Minimalist top-right toolbar: Apagar MIL, Apagar DTC, Reset Mapa, HUD
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderActionChip(
                    label = if (snapshot.dtcCount > 0) "⚠ Luz Injeção (${snapshot.dtcCount})" else "✓ Luz Injeção",
                    tint = if (snapshot.dtcCount > 0) AccentAmber else TextSecondary,
                    onClick = onRequestClearMil,
                )
                HeaderActionChip(
                    label = "Apagar erros",
                    tint = TextSecondary,
                    onClick = onRequestClearDtc,
                )
                HeaderActionChip(
                    label = "Reset mapa",
                    tint = TextSecondary,
                    onClick = onRequestResetMap,
                )
                HeaderActionChip(
                    label = "HUD",
                    tint = AccentCyan,
                    onClick = onEnterHud,
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (subTab) {
                0 -> DriveTabGrid(
                    state = state,
                    snapshot = snapshot,
                    telemetryTick = telemetryTick,
                    history = history,
                    actions = actions,
                )
                1 -> EngineTabGrid(
                    snapshot = snapshot,
                    telemetryTick = telemetryTick,
                )
                else -> EconomyTabGrid(
                    state = state,
                    snapshot = snapshot,
                    telemetryTick = telemetryTick,
                    history = history,
                    onRequestResetMap = onRequestResetMap,
                )
            }
        }
    }
}

@Composable
private fun HeaderActionChip(
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CardSurface)
            .border(1.dp, CardHairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * Sub-tab 1 ("Drive") — Faithful 4-col × 3-row Bento Grid (matches Screenshot 5):
 * Row 1: 4 Analog Needle Gauges (RPM, Speed, MAP/Boost, Coolant)
 * Row 2: 2-col Live Fuel Economy Area Chart + 1-col Viagem/Motor + 1-col Multimídia
 * Row 3: 2 half-width horizontal progress-bar cards (Throttle % + Flex/LTFT %)
 */
@Composable
private fun DriveTabGrid(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    history: TelemetryRingHistory,
    actions: FerrumUiActions,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: 4 Analog Needle Gauges
        Row(
            modifier = Modifier.weight(1.18f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NeedleGaugeCard(
                title = "RPM",
                valueText = formatThousands(snapshot.rpm),
                unit = "rpm",
                value = snapshot.rpm,
                min = 0f,
                max = 7000f,
                peakValue = history.peakRpm,
                arcColor = AccentCyan,
                warnStartFraction = 0.80f,
                modifier = Modifier.weight(1f),
            )
            NeedleGaugeCard(
                title = "Velocidade",
                valueText = fmtInt(snapshot.speedKmh),
                unit = "km/h",
                value = snapshot.speedKmh,
                min = 0f,
                max = 200f,
                peakValue = history.peakSpeed,
                arcColor = AccentAmber,
                warnStartFraction = 0.88f,
                modifier = Modifier.weight(1f),
            )
            NeedleGaugeCard(
                title = "MAP / Pressão",
                valueText = fmtInt(snapshot.mapKpa),
                unit = "kPa",
                value = snapshot.mapKpa,
                min = 0f,
                max = 120f,
                peakValue = null,
                arcColor = AccentPink,
                warnStartFraction = 0.90f,
                modifier = Modifier.weight(1f),
            )
            NeedleGaugeCard(
                title = "Água (ECT)",
                valueText = fmtInt(snapshot.coolantC),
                unit = "°C",
                value = snapshot.coolantC,
                min = 40f,
                max = 125f,
                peakValue = null,
                arcColor = AccentGreen,
                warnStartFraction = 0.75f,
                modifier = Modifier.weight(1f),
            )
        }

        // Row 2: 2-col Fuel Economy Live Area Graph + 1-col Trip/Engine Time + 1-col Multimedia
        Row(
            modifier = Modifier.weight(1.02f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 2-col Fuel Economy Area Chart Card
            MatteCard(modifier = Modifier.weight(2f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Consumo instantâneo", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (snapshot.isDfco) "Corte DFCO ativo • 0.0 L/h" else "${fmt2(snapshot.fuelRateLph)} L/h • Média ${fmt1(snapshot.avgTripKml)} km/L",
                            style = SansTabular,
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    Text(
                        text = if (snapshot.isDfco) "DFCO" else "${fmt1(snapshot.instantKml)} km/L",
                        style = SansTabular,
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                    )
                }
                Spacer(Modifier.height(4.dp))
                SparklineAreaGraph(
                    history = history,
                    lineColor = AccentCyan,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            // 1-col Distance & Engine On Time Card
            MatteCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Percurso & motor", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text("${fmt1(snapshot.batteryVolts)} V", style = SansTabular, color = AccentAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column {
                        Text(
                            text = "${fmt2(snapshot.tripDistKm)} km",
                            style = SansTabular,
                            color = AccentBlue,
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp,
                            maxLines = 1,
                        )
                        Text(
                            text = "Motor ligado ${formatDuration(snapshot.engineRunTimeS)}",
                            style = SansTabular,
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = "Vel. máx ${fmtInt(state.maxSpeedKmh)} km/h",
                        style = SansTabular,
                        color = TextMuted,
                        fontSize = 11.sp,
                    )
                }
            }

            // 1-col Center/Integrated Multimedia Card
            MatteCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Multimídia", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (state.mediaPlaying) "Tocando" else "Pausado",
                            color = if (state.mediaPlaying) AccentGreen else TextMuted,
                            fontSize = 11.sp,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MediaRoundButton("⏮", size = 38.dp, primary = false, onClick = actions::onMediaPrevious)
                        MediaRoundButton(
                            symbol = if (state.mediaPlaying) "❚❚" else "▶",
                            size = 46.dp,
                            primary = true,
                            onClick = actions::onMediaPlayPause,
                        )
                        MediaRoundButton("⏭", size = 38.dp, primary = false, onClick = actions::onMediaNext)
                    }

                    Text(
                        text = "IAT ${fmtInt(snapshot.iatC)} °C • Inj ${fmt1(snapshot.injPulseMs)} ms",
                        style = SansTabular,
                        color = TextMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }
        }

        // Row 3: 2 half-width horizontal progress-bar cards (matches Screenshot 5 Throttle & LTFT)
        Row(
            modifier = Modifier.weight(0.66f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HorizontalBarCard(
                title = "Borboleta (TPS)",
                valueText = fmtInt(snapshot.tpsPct),
                unit = "%",
                progress = (snapshot.tpsPct / 100f).coerceIn(0f, 1f),
                barColor = AccentViolet,
                modifier = Modifier.weight(1f),
            )
            HorizontalBarCard(
                title = "Etanol Flex • Ajuste de longo prazo",
                valueText = "${fmtInt(snapshot.ethanolPct)}%  (${formatSigned1(snapshot.ltftPct)}%)",
                unit = "",
                progress = (snapshot.ethanolPct / 100f).coerceIn(0.05f, 1f),
                barColor = AccentGreen,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Sub-tab 2 ("Motor") — Matches Screenshot 1 (2 needle gauges + 2 big colored KPIs + bottom row).
 */
@Composable
private fun EngineTabGrid(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.weight(1.1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NeedleGaugeCard(
                title = "Injeção K7M/D4D",
                valueText = fmt2(snapshot.injPulseMs),
                unit = "ms",
                value = snapshot.injPulseMs,
                min = 0f,
                max = 18f,
                peakValue = null,
                arcColor = AccentAmber,
                warnStartFraction = 0.82f,
                modifier = Modifier.weight(1f),
            )
            NeedleGaugeCard(
                title = "Fluxo de ar (vMAF)",
                valueText = fmt1(snapshot.mafGps),
                unit = "g/s",
                value = snapshot.mafGps,
                min = 0f,
                max = 80f,
                peakValue = null,
                arcColor = AccentCyan,
                warnStartFraction = 0.85f,
                modifier = Modifier.weight(1f),
            )
            BigKpiCard(
                title = "Bateria",
                valueText = fmt1(snapshot.batteryVolts),
                unit = "V",
                subtitle = if (snapshot.batteryVolts >= 13.5f) "alternador carregando" else "tensão nominal",
                valueColor = AccentAmber,
                modifier = Modifier.weight(1f),
            )
            BigKpiCard(
                title = "Ar da admissão",
                valueText = fmtInt(snapshot.iatC),
                unit = "°C",
                subtitle = "MAP ${fmtInt(snapshot.mapKpa)} kPa",
                valueColor = AccentBlue,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.weight(0.9f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HorizontalBarCard(
                title = "Carga calculada do motor",
                valueText = fmtInt(snapshot.engineLoadPct),
                unit = "%",
                progress = (snapshot.engineLoadPct / 100f).coerceIn(0f, 1f),
                barColor = AccentAmber,
                modifier = Modifier.weight(2f),
            )
            BigKpiCard(
                title = "Ajuste curto (STFT)",
                valueText = formatSigned1(snapshot.stftPct),
                unit = "%",
                subtitle = "LTFT ${formatSigned1(snapshot.ltftPct)}%",
                valueColor = AccentPink,
                modifier = Modifier.weight(1f),
            )
            BigKpiCard(
                title = "Corte DFCO",
                valueText = if (snapshot.isDfco) "Ativo" else "Não",
                unit = if (snapshot.isClosedLoop) "malha fechada" else "malha aberta",
                subtitle = "Avanço ${fmt1(snapshot.timingAdvDeg)}°",
                valueColor = AccentGreen,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Sub-tab 3 ("Economia") — Trip & Economy overview with Reset Map button.
 */
@Composable
private fun EconomyTabGrid(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    history: TelemetryRingHistory,
    onRequestResetMap: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.weight(1.15f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatteCard(modifier = Modifier.weight(2.2f).fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Histórico de consumo instantâneo", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "${fmt1(snapshot.instantKml)} km/L  (${fmt2(snapshot.fuelRateLph)} L/h)",
                        style = SansTabular,
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                SparklineAreaGraph(
                    history = history,
                    lineColor = AccentCyan,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            BigKpiCard(
                title = "0–100 km/h",
                valueText = if (snapshot.accel0To100S > 0f) fmt2(snapshot.accel0To100S) else "--",
                unit = "segundos",
                subtitle = "Vel. máx ${fmtInt(state.maxSpeedKmh)} km/h",
                valueColor = AccentAmber,
                modifier = Modifier.weight(0.9f),
            )
            BigKpiCard(
                title = "Consumo médio",
                valueText = fmt1(snapshot.avgTripKml),
                unit = "km/L",
                subtitle = "Etanol ${fmtInt(snapshot.ethanolPct)}%",
                valueColor = AccentGreen,
                modifier = Modifier.weight(0.9f),
            )
        }

        Row(
            modifier = Modifier.weight(0.85f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BigKpiCard(
                title = "Distância percorrida",
                valueText = fmt2(snapshot.tripDistKm),
                unit = "km",
                subtitle = "viagem atual",
                valueColor = AccentBlue,
                modifier = Modifier.weight(1f),
            )
            BigKpiCard(
                title = "Tempo de motor ligado",
                valueText = formatDuration(snapshot.engineRunTimeS),
                unit = "hh:mm:ss",
                subtitle = "acumulado com RPM > 300",
                valueColor = AccentCyan,
                modifier = Modifier.weight(1f),
            )
            MatteCard(modifier = Modifier.weight(1.2f).fillMaxHeight()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Mapa & adaptativos", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Restaura viagem, tempo de motor, picos e parâmetros padrão da ECU.",
                            color = TextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    PillButton(
                        label = "Resetar mapa para padrão",
                        bgColor = AccentAmber,
                        textColor = BgCanvas,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onRequestResetMap,
                    )
                }
            }
        }
    }
}

/**
 * Screen 2 — Graphs & Logging (matches Screenshot 4: Multi-line Live Graph + Recording & Offline Sync).
 */
@Composable
internal fun GraphsAndLoggingScreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    history: TelemetryRingHistory,
    actions: FerrumUiActions,
    onRequestResetMap: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left (58%): Multi-series Live Graph
        MatteCard(modifier = Modifier.weight(0.58f).fillMaxHeight()) {
            Text("Gráfico ao vivo", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GraphLegendPill("RPM", formatThousands(snapshot.rpm), AccentCyan)
                GraphLegendPill("Velocidade", "${fmtInt(snapshot.speedKmh)} km/h", AccentAmber)
                GraphLegendPill("TPS", "${fmtInt(snapshot.tpsPct)} %", AccentViolet)
            }
            Spacer(Modifier.height(10.dp))
            MultiSeriesLineGraph(
                history = history,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("60 s atrás", color = TextMuted, fontSize = 11.sp)
                Text("agora", color = TextMuted, fontSize = 11.sp)
            }
        }

        // Right (42%): Recording card + Offline Store-and-Forward card
        Column(
            modifier = Modifier.weight(0.42f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatteCard(modifier = Modifier.weight(0.95f).fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Gravação .BRC v2", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(if (state.brcRecordingEnabled) AccentRed else TextMuted, CircleShape),
                            )
                            Text(
                                text = formatDuration(snapshot.engineRunTimeS),
                                style = SansTabular,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                            )
                            Text(
                                text = "${fmtInt(snapshot.samplesLogged)} amostras • GPS incluso",
                                style = SansTabular,
                                color = TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PillButton(
                            label = if (state.brcRecordingEnabled) "Parar" else "Gravar .BRC",
                            bgColor = AccentAmber,
                            textColor = BgCanvas,
                            modifier = Modifier.weight(1f),
                            onClick = { actions.onToggleBrcRecording(!state.brcRecordingEnabled) },
                        )
                        OutlinedPillButton(
                            label = "Reset mapa",
                            textColor = AccentCyan,
                            modifier = Modifier.weight(1f),
                            onClick = onRequestResetMap,
                        )
                    }
                }
            }

            MatteCard(modifier = Modifier.weight(1.05f).fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Sincronização Offline (OBDLog)", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        CleanSummaryRow(
                            "Status da rede",
                            if (state.networkOnline) "Online (auto-envio)" else "Offline (SQLite WAL)",
                            if (state.networkOnline) AccentGreen else AccentAmber,
                        )
                        CleanSummaryRow(
                            "Fila offline pendente",
                            "${state.pendingUploadCount} registros",
                            if (state.pendingUploadCount > 0) AccentAmber else TextSecondary,
                        )
                        CleanSummaryRow("Enviados com sucesso", "${state.uploadOkCount} OK!", AccentGreen)
                        CleanSummaryRow("Distância na sessão", "${fmt2(snapshot.tripDistKm)} km", TextSecondary)
                    }
                    PillButton(
                        label = "Sincronizar fila agora",
                        bgColor = AccentCyan,
                        textColor = BgCanvas,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = actions::onSyncOfflineNow,
                    )
                }
            }
        }
    }
}

/**
 * Screen 3 — Diagnostics & Health Check (matches Screenshots 2 & 3).
 */
@Composable
internal fun DiagnosticsScreen(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    serverUrl: String,
    onRequestClearMil: () -> Unit,
    onRequestClearDtc: () -> Unit,
    onRequestResetMap: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val codes = remember(snapshot.dtcs) {
        snapshot.dtcs.split(',')
            .map { DtcCatalog.normalize(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val hasFaults = snapshot.dtcCount > 0 || codes.isNotEmpty()

    var remoteEntries by remember { mutableStateOf<Map<String, DtcEntry>>(emptyMap()) }
    var loadingCodes by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(codes, serverUrl) {
        val missing = codes.filter { DtcCatalog.lookupLocal(it) == null && !remoteEntries.containsKey(it) }
        if (missing.isEmpty()) return@LaunchedEffect
        loadingCodes = loadingCodes + missing
        val fetched = remoteEntries.toMutableMap()
        for (code in missing) {
            DtcCatalog.fetchFromServer(serverUrl, code)?.let { entry ->
                fetched[code] = entry
            }
            loadingCodes = loadingCodes - code
        }
        remoteEntries = fetched
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top compact status & action card
        MatteCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(if (hasFaults) AccentAmber else AccentGreen, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (hasFaults) "⚠" else "✓",
                        color = BgCanvas,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasFaults) "Luz da injeção ACESA" else "Injeção sem avarias",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                    )
                    Text(
                        text = if (hasFaults) {
                            "${codes.size.coerceAtLeast(snapshot.dtcCount)} código(s) ativo(s) • ${snapshot.protocolLabel()}"
                        } else {
                            "Nenhum erro ativo • ${snapshot.protocolLabel()} • VIN ${snapshot.vin.ifBlank { "pendente" }}"
                        },
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PillButton(
                    label = "Apagar luz (MIL)",
                    bgColor = AccentCyan,
                    textColor = BgCanvas,
                    height = 36.dp,
                    onClick = onRequestClearMil,
                )
                PillButton(
                    label = "Apagar erros",
                    bgColor = AccentAmber,
                    textColor = BgCanvas,
                    height = 36.dp,
                    onClick = onRequestClearDtc,
                )
                OutlinedPillButton(
                    label = "Reset mapa",
                    textColor = TextSecondary,
                    onClick = onRequestResetMap,
                )
            }
        }

        // Main full-width scrollable DTC list
        MatteCard(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Text(
                    text = "Códigos de falha (${codes.size})",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(10.dp))

                if (codes.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FindingBulletRow(
                            dotColor = AccentGreen,
                            title = "Nenhum código de falha ativo na ECU",
                            subtitle = "Protocolo ${snapshot.protocolLabel()} • VIN ${snapshot.vin.ifBlank { "pendente" }}",
                        )
                        FindingBulletRow(
                            dotColor = if (snapshot.isSgwBlocked) AccentRed else AccentGreen,
                            title = if (snapshot.isSgwBlocked) "Gateway SGW bloqueado" else "Adaptador: ${snapshot.adapterRiskLabel()}",
                            subtitle = "Catálogo local com significados em português e consulta automática ao servidor para códigos inéditos.",
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        codes.forEach { code ->
                            val entry = DtcCatalog.lookupLocal(code) ?: remoteEntries[code]
                            val isLoading = loadingCodes.contains(code)
                            DtcCodeBadgeRow(
                                code = code,
                                entry = entry,
                                isLoading = isLoading,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Screen 3b — Native Bluetooth Manager (bypasses `com.autochips.bluetooth` UI).
 * Separates Media devices (phones/PCs/audio) from OBD-II Bluetooth scanners.
 */
@Composable
internal fun BluetoothManagerScreen(
    state: FerrumUiState,
    actions: FerrumUiActions,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top adapter control bar
        MatteCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Switch(
                        checked = state.btEnabled,
                        onCheckedChange = actions::onToggleBluetooth,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = BgCanvas,
                            checkedTrackColor = AccentCyan,
                        ),
                    )
                    Column {
                        Text(
                            text = "Adaptador: ${state.btAdapterName}  •  PIN padrão: 1234",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.statusMessage,
                            color = TextMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton(
                        label = if (state.btDiscovering) "Parar busca" else "Buscar",
                        bgColor = if (state.btDiscovering) AccentAmber else AccentCyan,
                        textColor = BgCanvas,
                        height = 34.dp,
                        onClick = actions::onScanBluetooth,
                    )
                    OutlinedPillButton(
                        label = "Ficar visível",
                        textColor = AccentCyan,
                        height = 34.dp,
                        onClick = actions::onMakeDiscoverable,
                    )
                    MiniPresetChip("Atualizar", onClick = actions::onRefreshBluetooth)
                }
            }
        }

        // 2-column horizontal split: Media Devices | OBD-II Scanners
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Left: Media devices (Phone / PC / Audio)
            MatteCard(modifier = Modifier.weight(0.50f).fillMaxHeight()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Aparelhos de mídia (${state.mediaBtDevices.size})",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text("Celular / PC / Áudio", color = AccentCyan, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.mediaBtDevices.isEmpty()) {
                            Text(
                                text = "Nenhum aparelho de mídia encontrado. Toque em 'Buscar' ou 'Ficar visível'.",
                                color = TextMuted,
                                fontSize = 12.sp,
                            )
                        } else {
                            state.mediaBtDevices.forEach { dev ->
                                MediaBtDeviceRow(dev, actions)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BgCanvas, InputShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (state.mediaPlaying) "Áudio ativo" else "Controle de mídia",
                            color = if (state.mediaPlaying) AccentGreen else TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MediaRoundButton("⏮", size = 32.dp, primary = false, onClick = actions::onMediaPrevious)
                            MediaRoundButton(if (state.mediaPlaying) "❚❚" else "▶", size = 38.dp, primary = true, onClick = actions::onMediaPlayPause)
                            MediaRoundButton("⏭", size = 32.dp, primary = false, onClick = actions::onMediaNext)
                        }
                    }
                }
            }

            // Right: OBD-II Scanners (ELM327 / BLE) + Wi-Fi TCP
            MatteCard(modifier = Modifier.weight(0.50f).fillMaxHeight()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Scanners OBD-II (${state.obdBtDevices.size})",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text("ELM327 / SPP / BLE", color = AccentAmber, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.obdBtDevices.isEmpty()) {
                            Text(
                                text = "Nenhum scanner OBD-II encontrado. Pareie o ELM327 via Bluetooth.",
                                color = TextMuted,
                                fontSize = 12.sp,
                            )
                        } else {
                            state.obdBtDevices.forEach { dev ->
                                ObdScannerBtRow(dev, actions)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaBtDeviceRow(dev: BondedAdapterItem, actions: FerrumUiActions) {
    val dotColor = when {
        dev.isConnected -> AccentGreen
        dev.isBonded -> AccentCyan
        else -> TextMuted
    }
    val statusText = when {
        dev.isConnected -> "Conectado"
        dev.isBonded -> "Pareado"
        else -> "Encontrado"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCanvas, InputShape)
            .border(1.dp, if (dev.isConnected) AccentGreen.copy(alpha = 0.45f) else CardHairline, InputShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(modifier = Modifier.size(8.dp).background(dotColor, CircleShape))
            Column(modifier = Modifier.weight(1f)) {
                Text(dev.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${dev.deviceClassLabel} • $statusText • ${dev.address}", style = SansTabular, color = TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dev.isBonded) {
                if (dev.isConnected) {
                    PillButton("Desconectar", AccentAmber, BgCanvas, height = 28.dp) {
                        actions.onDisconnectMediaBt(dev.address)
                    }
                } else {
                    PillButton("Conectar", AccentCyan, BgCanvas, height = 28.dp) {
                        actions.onConnectMediaBt(dev.address)
                    }
                }
                MiniPresetChip("Esquecer") { actions.onUnpairBluetooth(dev.address) }
            } else {
                PillButton("Parear", AccentCyan, BgCanvas, height = 28.dp) {
                    actions.onPairBluetooth(dev.address)
                }
            }
            MiniPresetChip("→ OBD") { actions.onToggleBtCategory(dev) }
        }
    }
}

@Composable
private fun ObdScannerBtRow(dev: BondedAdapterItem, actions: FerrumUiActions) {
    val riskColor = when {
        dev.risk.highRisk -> AccentRed
        dev.risk.suspect -> AccentAmber
        else -> AccentGreen
    }
    val linkLabel = if (dev.isBlePreferred) "BLE" else "BT Clássico (SPP)"
    val statusText = when {
        dev.isConnected -> "Conectado • $linkLabel"
        dev.isBonded -> "$linkLabel • ${dev.risk.risk}"
        else -> "Encontrado • $linkLabel"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgCanvas, InputShape)
            .border(1.dp, if (dev.isBonded) riskColor.copy(alpha = 0.35f) else CardHairline, InputShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(modifier = Modifier.size(8.dp).background(if (dev.isBonded) riskColor else TextMuted, CircleShape))
            Column(modifier = Modifier.weight(1f)) {
                Text(dev.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$statusText • ${dev.address}", style = SansTabular, color = if (dev.isBonded) riskColor else TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dev.isBonded) {
                PillButton("Conectar", AccentCyan, BgCanvas, height = 28.dp) {
                    if (dev.isBlePreferred) actions.onConnectBle(dev) else actions.onConnectRfcomm(dev)
                }
                MiniPresetChip("Esquecer") { actions.onUnpairBluetooth(dev.address) }
            } else {
                PillButton("Parear", AccentAmber, BgCanvas, height = 28.dp) {
                    actions.onPairBluetooth(dev.address)
                }
            }
            MiniPresetChip("→ Mídia") { actions.onToggleBtCategory(dev) }
        }
    }
}

/**
 * Screen 4 — More (Fleet 15 Vehicles with K7M/D4D, Wi-Fi TCP, OBDLog Server Config).
 */
@Composable
private fun MoreSettingsScreen(
    state: FerrumUiState,
    actions: FerrumUiActions,
    onRequestResetMap: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left (46%): Connections & OBDLog Cloud
        Column(
            modifier = Modifier
                .weight(0.46f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatteCard {
                Text("Conexão ao adaptador", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(state.statusMessage, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                CleanSummaryRow(
                    "Bluetooth nativo",
                    "${state.mediaBtDevices.size} mídia • ${state.obdBtDevices.size} OBD (aba Bluetooth)",
                    AccentCyan,
                )
            }

            MatteCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Servidor OBDLog (Offline-First)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = state.cloudUploadEnabled,
                        onCheckedChange = actions::onToggleCloudUpload,
                        colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentCyan),
                    )
                }
                Spacer(Modifier.height(6.dp))
                CleanInputField(state.serverUrl, actions::onUpdateServerUrl, "https://node0.jerffmar.com", Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CleanInputField(state.email, actions::onUpdateEmail, "E-mail", Modifier.weight(1f))
                    CleanInputField(state.deviceId, actions::onUpdateDeviceId, "Device ID", Modifier.weight(0.8f))
                }
            }
        }

        // Right (54%): 15 Vehicle Profiles (Dacia/Renault K7M & D4D highlighted)
        MatteCard(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Perfis de veículos (${state.profiles.size})",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                MiniPresetChip("Padrão K7M", onClick = onRequestResetMap)
            }
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.profiles.forEach { profile ->
                    val selected = profile.slug == state.selectedProfileSlug
                    val isRenault = profile.slug.contains("k7m") || profile.slug.contains("d4d")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(InputShape)
                            .background(if (selected) CardElevated else BgCanvas)
                            .border(
                                width = 1.dp,
                                color = when {
                                    selected -> AccentCyan
                                    isRenault -> AccentAmber.copy(alpha = 0.45f)
                                    else -> Color.Transparent
                                },
                                shape = InputShape,
                            )
                            .clickable { actions.onSelectProfile(profile.slug) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.displayName,
                                color = if (selected) AccentCyan else TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${profile.engines} • ${if (profile.isKline) "K-Line KWP" else "CAN"}",
                                color = if (isRenault) AccentAmber else TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${fmt1(profile.displacementL)} L",
                            style = SansTabular,
                            color = AccentGreen,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================
// Reusable Matte-Charcoal Components (Gauges, Graphs, Bars, Cards, Buttons)
// ============================================================================

@Composable
private fun MatteCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .shadow(elevation = 3.dp, shape = CardShape, clip = false)
            .background(CardSurface, CardShape)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        content()
    }
}

/**
 * Analog Needle Gauge Card matching Screenshots 1 & 5:
 * - Rounded track arc in `#273040`
 * - Colored active value arc
 * - Outer thin warning/redline zone arc + peak-hold indicator dot
 * - Radial ticks + white needle with center hub
 * - Crisp digital value, unit, and sensor title at bottom
 */
@Composable
private fun NeedleGaugeCard(
    title: String,
    valueText: String,
    unit: String,
    value: Float,
    min: Float,
    max: Float,
    peakValue: Float?,
    arcColor: Color,
    warnStartFraction: Float,
    modifier: Modifier = Modifier,
) {
    val safeVal = if (value.isNaN()) min else value.coerceIn(min, max)
    val fraction = ((safeVal - min) / (max - min).coerceAtLeast(1f)).coerceIn(0f, 1f)

    MatteCard(modifier = modifier.fillMaxHeight()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val diameter = minOf(size.width, size.height * 1.06f)
                val strokeW = (diameter * 0.082f).coerceIn(6f, 13f)
                val radius = diameter / 2f - strokeW * 0.9f
                val cx = size.width / 2f
                val cy = size.height * 0.54f
                val arcTopLeft = Offset(cx - radius, cy - radius)
                val arcSize = Size(radius * 2f, radius * 2f)

                val startDeg = 140f
                val sweepTotal = 260f

                // 1) Base track arc
                drawArc(
                    color = TrackDark,
                    startAngle = startDeg,
                    sweepAngle = sweepTotal,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )

                // 2) Active colored arc
                if (fraction > 0.005f) {
                    drawArc(
                        color = arcColor,
                        startAngle = startDeg,
                        sweepAngle = sweepTotal * fraction,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                }

                // 3) Outer thin warning/redline zone arc on right edge
                val outerR = radius + strokeW * 0.78f
                val outerTopLeft = Offset(cx - outerR, cy - outerR)
                val outerSize = Size(outerR * 2f, outerR * 2f)
                val warnStartAngle = startDeg + sweepTotal * warnStartFraction
                val warnSweep = sweepTotal * (1f - warnStartFraction)
                drawArc(
                    color = AccentAmber,
                    startAngle = warnStartAngle,
                    sweepAngle = warnSweep * 0.5f,
                    useCenter = false,
                    topLeft = outerTopLeft,
                    size = outerSize,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    color = AccentRed,
                    startAngle = warnStartAngle + warnSweep * 0.5f,
                    sweepAngle = warnSweep * 0.5f,
                    useCenter = false,
                    topLeft = outerTopLeft,
                    size = outerSize,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )

                // 4) Peak-hold dot outside track (like Screenshot 1 & 5)
                if (peakValue != null && peakValue > min) {
                    val pkFrac = ((peakValue - min) / (max - min)).coerceIn(0f, 1f)
                    val pkRad = ((startDeg + sweepTotal * pkFrac) * PI / 180.0)
                    val px = cx + outerR * cos(pkRad).toFloat()
                    val py = cy + outerR * sin(pkRad).toFloat()
                    drawCircle(color = arcColor, radius = 2.8.dp.toPx(), center = Offset(px, py))
                }

                // 5) Subtle radial ticks inside arc
                val tickOuter = radius - strokeW * 0.78f
                val tickInner = tickOuter - 5.dp.toPx()
                val steps = 8
                for (i in 0..steps) {
                    val deg = startDeg + (sweepTotal / steps) * i
                    val rad = deg * PI / 180.0
                    val c = cos(rad).toFloat()
                    val s = sin(rad).toFloat()
                    drawLine(
                        color = TextMuted.copy(alpha = 0.55f),
                        start = Offset(cx + tickInner * c, cy + tickInner * s),
                        end = Offset(cx + tickOuter * c, cy + tickOuter * s),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 6) Crisp white pointer needle + center hub
                val needleDeg = startDeg + sweepTotal * fraction
                val needleRad = needleDeg * PI / 180.0
                val needleLen = radius - strokeW * 0.45f
                val nx = cx + needleLen * cos(needleRad).toFloat()
                val ny = cy + needleLen * sin(needleRad).toFloat()
                drawLine(
                    color = TextPrimary,
                    start = Offset(cx, cy),
                    end = Offset(nx, ny),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(color = TextPrimary, radius = 5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(color = CardSurface, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
            }

            // Bottom value + unit + title stack
            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = valueText,
                    style = SansTabular,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    maxLines = 1,
                )
                Text(
                    text = "$unit • $title",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BigKpiCard(
    title: String,
    valueText: String,
    unit: String,
    subtitle: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    MatteCard(modifier = modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = valueText,
                    style = SansTabular,
                    color = valueColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 36.sp,
                    maxLines = 1,
                )
                Text(
                    text = unit,
                    color = TextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
            Text(
                text = subtitle,
                style = SansTabular,
                color = TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HorizontalBarCard(
    title: String,
    valueText: String,
    unit: String,
    progress: Float,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    MatteCard(modifier = modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = title,
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = valueText,
                        style = SansTabular,
                        color = barColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        maxLines = 1,
                    )
                    if (unit.isNotEmpty()) {
                        Text(
                            text = unit,
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
                        )
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp),
            ) {
                val r = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = TrackDark, size = size, cornerRadius = r)
                val fillW = (size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(if (progress > 0f) size.height else 0f)
                if (fillW > 0f) {
                    drawRoundRect(
                        color = barColor,
                        size = Size(fillW.coerceAtMost(size.width), size.height),
                        cornerRadius = r,
                    )
                }
            }
        }
    }
}

@Composable
private fun SparklineAreaGraph(
    history: TelemetryRingHistory,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val linePath = remember { Path() }
    val fillPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Subtle horizontal reference gridlines
        for (frac in floatArrayOf(0.25f, 0.55f, 0.85f)) {
            drawLine(
                color = CardHairline,
                start = Offset(0f, h * frac),
                end = Offset(w, h * frac),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val count = history.size
        if (count < 2) return@Canvas

        linePath.reset()
        fillPath.reset()
        val maxVal = 30f
        val stepX = w / (count - 1).coerceAtLeast(1)

        for (i in 0 until count) {
            val v = history.getChronological(history.kml, i).coerceIn(0f, maxVal)
            val x = i * stepX
            val y = h - (v / maxVal) * (h * 0.86f) - h * 0.06f
            if (i == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.24f), lineColor.copy(alpha = 0.02f)),
            ),
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun MultiSeriesLineGraph(
    history: TelemetryRingHistory,
    modifier: Modifier = Modifier,
) {
    val pRpm = remember { Path() }
    val pSpd = remember { Path() }
    val pTps = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (i in 1..4) {
            val y = h * (i / 5f)
            drawLine(CardHairline, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
        }

        val count = history.size
        if (count < 2) return@Canvas
        pRpm.reset(); pSpd.reset(); pTps.reset()
        val stepX = w / (count - 1).coerceAtLeast(1)

        for (i in 0 until count) {
            val x = i * stepX
            val yRpm = h - (history.getChronological(history.rpm, i) / 7000f).coerceIn(0f, 1f) * (h * 0.88f) - h * 0.06f
            val ySpd = h - (history.getChronological(history.speed, i) / 180f).coerceIn(0f, 1f) * (h * 0.88f) - h * 0.06f
            val yTps = h - (history.getChronological(history.tps, i) / 100f).coerceIn(0f, 1f) * (h * 0.88f) - h * 0.06f
            if (i == 0) {
                pRpm.moveTo(x, yRpm); pSpd.moveTo(x, ySpd); pTps.moveTo(x, yTps)
            } else {
                pRpm.lineTo(x, yRpm); pSpd.lineTo(x, ySpd); pTps.lineTo(x, yTps)
            }
        }
        val st = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(pSpd, color = AccentAmber, style = st)
        drawPath(pTps, color = AccentViolet, style = st)
        drawPath(pRpm, color = AccentCyan, style = st)
    }
}

@Composable
private fun GraphLegendPill(name: String, value: String, color: Color) {
    Row(
        modifier = Modifier
            .background(BgCanvas, FullPillShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Text(name, color = TextSecondary, fontSize = 11.sp)
        Text(value, style = SansTabular, color = color, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
    }
}

@Composable
private fun HealthBarRow(
    label: String,
    valueText: String,
    statusWord: String,
    progress: Float,
    color: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(valueText, style = SansTabular, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text(statusWord, color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
            val r = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(TrackDark, size = size, cornerRadius = r)
            drawRoundRect(color, size = Size(size.width * progress.coerceIn(0.05f, 1f), size.height), cornerRadius = r)
        }
    }
}

@Composable
private fun FindingBulletRow(dotColor: Color, title: String, subtitle: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(7.dp)
                .background(dotColor, CircleShape),
        )
        Column {
            Text(title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DtcCodeBadgeRow(
    code: String,
    entry: DtcEntry?,
    isLoading: Boolean,
) {
    val severityColor = when (entry?.severity) {
        "high" -> AccentRed
        "low" -> AccentCyan
        else -> AccentAmber
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CardElevated)
            .border(1.dp, CardHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .background(severityColor.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                .border(1.dp, severityColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(code, style = SansTabular, color = severityColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when {
                        entry != null -> entry.title
                        isLoading -> "Consultando significado no servidor..."
                        else -> "Código não catalogado localmente nem no servidor"
                    },
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry != null) {
                    Box(
                        modifier = Modifier
                            .background(CardSurface, FullPillShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(entry.system, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    if (entry.fromServer) {
                        Box(
                            modifier = Modifier
                                .background(AccentCyan.copy(alpha = 0.18f), FullPillShape)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text("Nuvem", color = AccentCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (entry != null && entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun PillButton(
    label: String,
    bgColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(FullPillShape)
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OutlinedPillButton(
    label: String,
    textColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(FullPillShape)
            .border(1.dp, TrackDark, FullPillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MediaRoundButton(
    symbol: String,
    size: Dp,
    primary: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (primary) AccentCyan else TrackDark)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            color = if (primary) BgCanvas else TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = if (primary) 16.sp else 13.sp,
        )
    }
}

@Composable
private fun MiniPresetChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(FullPillShape)
            .background(TrackDark)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(label, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SubtleBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), FullPillShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(text, style = SansTabular, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CleanSummaryRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = TextMuted, fontSize = 12.sp)
        Text(value, style = SansTabular, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun CleanInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .background(BgCanvas, InputShape)
            .border(1.dp, CardHairline, InputShape)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = TextMuted, fontSize = 12.sp, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = SansTabular.copy(color = TextPrimary, fontSize = 12.sp),
            cursorBrush = SolidColor(AccentCyan),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Fullscreen horizontal HUD mirror mode for windshield projection.
 */
@Composable
internal fun HudMirrorScreen(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    onExitHud: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onExitHud)
            .graphicsLayer(scaleX = -1f)
            .padding(horizontal = 44.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = fmtInt(snapshot.speedKmh),
                style = SansTabular,
                color = AccentCyan,
                fontWeight = FontWeight.Bold,
                fontSize = 132.sp,
            )
            Text("km/h • toque para sair", color = TextMuted, fontSize = 18.sp)
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${formatThousands(snapshot.rpm)} rpm",
                style = SansTabular,
                color = if (snapshot.rpm >= 5500f) AccentRed else AccentGreen,
                fontWeight = FontWeight.Bold,
                fontSize = 44.sp,
            )
            Text(
                text = "Água ${fmtInt(snapshot.coolantC)} °C • ${fmt2(snapshot.tripDistKm)} km",
                style = SansTabular,
                color = AccentAmber,
                fontWeight = FontWeight.SemiBold,
                fontSize = 28.sp,
            )
            Text(
                text = if (snapshot.isDfco) "DFCO ativo" else "${fmt1(snapshot.instantKml)} km/L • ${fmt2(snapshot.fuelRateLph)} L/h",
                style = SansTabular,
                color = AccentCyan,
                fontWeight = FontWeight.SemiBold,
                fontSize = 26.sp,
            )
        }
    }
}

// ============================================================================
// Allocation-Light Number & Duration Formatters (Zero Formatter/Regex GC)
// ============================================================================

private fun fmtInt(v: Float): String = if (v.isNaN() || v.isInfinite()) "--" else v.roundToInt().toString()

private fun formatThousands(v: Float): String {
    if (v.isNaN() || v.isInfinite()) return "--"
    val n = v.roundToInt()
    if (abs(n) < 1000) return n.toString()
    val sign = if (n < 0) "-" else ""
    val a = abs(n)
    val rem = a % 1000
    val remStr = when {
        rem < 10 -> "00$rem"
        rem < 100 -> "0$rem"
        else -> "$rem"
    }
    return "$sign${a / 1000},$remStr"
}

private fun fmt1(v: Float): String {
    if (v.isNaN() || v.isInfinite()) return "--.-"
    val scaled = (v * 10f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    return "$sign${absVal / 10}.${absVal % 10}"
}

private fun formatSigned1(v: Float): String {
    if (v.isNaN() || v.isInfinite()) return "--.-"
    val prefix = if (v > 0.04f) "+" else ""
    return "$prefix${fmt1(v)}"
}

private fun fmt2(v: Float): String {
    if (v.isNaN() || v.isInfinite()) return "--.--"
    val scaled = (v * 100f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    val frac = absVal % 100
    val fracStr = if (frac < 10) "0$frac" else "$frac"
    return "$sign${absVal / 100}.$fracStr"
}

private fun formatDuration(totalSecFloat: Float): String {
    if (totalSecFloat.isNaN() || totalSecFloat < 0f) return "00:00:00"
    val totalSec = totalSecFloat.roundToInt()
    val hrs = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    val hStr = if (hrs < 10) "0$hrs" else "$hrs"
    val mStr = if (mins < 10) "0$mins" else "$mins"
    val sStr = if (secs < 10) "0$secs" else "$secs"
    return "$hStr:$mStr:$sStr"
}

private fun sampleSnapshot(): TelemetrySnapshot = TelemetrySnapshot().apply {
    connState = TelemetrySnapshot.STATE_SIMULATOR
    protocolCode = 5
    txHzX10 = 125
    statusFlags = TelemetrySnapshot.FLAG_CLOSED_LOOP or TelemetrySnapshot.FLAG_BRC_RECORDING
    slots[TelemetrySnapshot.SLOT_RPM] = 2450f
    slots[TelemetrySnapshot.SLOT_SPEED_KMH] = 87f
    slots[TelemetrySnapshot.SLOT_COOLANT_C] = 91f
    slots[TelemetrySnapshot.SLOT_IAT_C] = 31f
    slots[TelemetrySnapshot.SLOT_MAP_KPA] = 62f
    slots[TelemetrySnapshot.SLOT_MAF_GPS] = 14.8f
    slots[TelemetrySnapshot.SLOT_TPS_PCT] = 34f
    slots[TelemetrySnapshot.SLOT_BATTERY_VOLTS] = 14.2f
    slots[TelemetrySnapshot.SLOT_INJ_PULSE_MS] = 4.35f
    slots[TelemetrySnapshot.SLOT_ETHANOL_PCT] = 27f
    slots[TelemetrySnapshot.SLOT_LTFT_PCT] = 3.1f
    slots[TelemetrySnapshot.SLOT_STFT_PCT] = -0.8f
    slots[TelemetrySnapshot.SLOT_ENGINE_LOAD_PCT] = 63f
    slots[TelemetrySnapshot.SLOT_FUEL_RATE_LPH] = 5.42f
    slots[TelemetrySnapshot.SLOT_INSTANT_KML] = 15.8f
    slots[TelemetrySnapshot.SLOT_AVG_TRIP_KML] = 14.4f
    slots[TelemetrySnapshot.SLOT_TRIP_DIST_KM] = 18.6f
    slots[TelemetrySnapshot.SLOT_ENGINE_RUN_TIME_S] = 1040f
    slots[TelemetrySnapshot.SLOT_EV_SOH_PCT] = 94f
    slots[TelemetrySnapshot.SLOT_EV_SOC_PCT] = 78f
    slots[TelemetrySnapshot.SLOT_EV_CELL_DELTA_MV] = 18f
}

private val NoopActions = object : FerrumUiActions {
    override fun onSelectProfile(slug: String) {}
    override fun onStartSimulator() {}
    override fun onConnectRfcomm(adapter: BondedAdapterItem) {}
    override fun onConnectBle(adapter: BondedAdapterItem) {}
    override fun onStopSession() {}
    override fun onRefreshBluetooth() {}
    override fun onToggleBluetooth(enabled: Boolean) {}
    override fun onScanBluetooth() {}
    override fun onMakeDiscoverable() {}
    override fun onPairBluetooth(address: String) {}
    override fun onUnpairBluetooth(address: String) {}
    override fun onConnectMediaBt(address: String) {}
    override fun onDisconnectMediaBt(address: String) {}
    override fun onToggleBtCategory(item: BondedAdapterItem) {}
    override fun onUpdateServerUrl(url: String) {}
    override fun onUpdateEmail(email: String) {}
    override fun onUpdateDeviceId(id: String) {}
    override fun onToggleCloudUpload(enabled: Boolean) {}
    override fun onSyncOfflineNow() {}
    override fun onToggleBrcRecording(enabled: Boolean) {}
    override fun onUpdateSettings(settings: AppSettings) {}
    override fun onUpdateDashboardPages(pages: List<DashboardPageConfig>) {}
    override fun onScanAllSensors() {}
    override fun onConnectDefaultScanner() {}
    override fun onDismissUpdate() {}
    override fun onCheckUpdateNow() {}
    override fun onAdjustRevenue(deltaBrl: Float) {}
    override fun onAdjustFuelPrice(deltaBrl: Float) {}
    override fun onSetRevenue(valueBrl: Float) {}
    override fun onSetFuelPrice(valueBrl: Float) {}
    override fun onOpenMediaPermission() {}
    override fun onSyncStudioDashboards() {}
    override fun onSaveWireGuardConfig(configText: String) {}
    override fun onToggleWireGuardAutoConnect(enabled: Boolean) {}
    override fun onToggleWireGuard() {}
    override fun onRequestBatteryOptimizationExemption() {}
    override fun onUpdatePriorityPidMask(mask: Int) {}
    override fun onEvalFormula(formula: String, payloadHex: String): Float = 1726f
    override fun onClearMil() {}
    override fun onClearDtcs() {}
    override fun onResetMapDefaults() {}
    override fun onMediaPrevious() {}
    override fun onMediaPlayPause() {}
    override fun onMediaNext() {}
}

@Preview(name = "MatteStyle 1024x576", showBackground = true, widthDp = 1024, heightDp = 576)
@Composable
private fun PreviewMatte1024x576() {
    val tick = remember { mutableIntStateOf(1) }
    FerrumApp(
        state = FerrumUiState(nativeLoaded = true, maxSpeedKmh = 112f, mediaPlaying = true),
        snapshot = sampleSnapshot(),
        telemetryTick = tick,
        actions = NoopActions,
    )
}

@Preview(name = "MatteStyle 1280x720", showBackground = true, widthDp = 1280, heightDp = 720)
@Composable
private fun PreviewMatte1280x720() {
    val tick = remember { mutableIntStateOf(1) }
    FerrumApp(
        state = FerrumUiState(nativeLoaded = true, maxSpeedKmh = 112f, mediaPlaying = true),
        snapshot = sampleSnapshot(),
        telemetryTick = tick,
        actions = NoopActions,
    )
}
