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
private val BgCanvas = Color(0xFF0F1319)
private val CardSurface = Color(0xFF191F2A)
private val CardElevated = Color(0xFF202736)
private val CardHairline = Color(0xFF252D3D)
private val TrackDark = Color(0xFF273040)

private val AccentCyan = Color(0xFF29D3E8)
private val AccentAmber = Color(0xFFF6B93B)
private val AccentPink = Color(0xFFF075AE)
private val AccentGreen = Color(0xFF3DD68C)
private val AccentBlue = Color(0xFF5DA9F6)
private val AccentViolet = Color(0xFFA688FA)
private val AccentRed = Color(0xFFF25F5C)
private val BadgeRedBg = Color(0xFF381E24)

private val TextPrimary = Color(0xFFF1F5F9)
private val TextSecondary = Color(0xFFD0D7E2)
private val TextMuted = Color(0xFF8490A3)

private val CardShape = RoundedCornerShape(14.dp)
private val FullPillShape = RoundedCornerShape(50)
private val InputShape = RoundedCornerShape(10.dp)

private val SansTabular = TextStyle(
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
    val wifiAddress: String = "192.168.0.10:35000",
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
)

interface FerrumUiActions {
    fun onSelectProfile(slug: String)
    fun onStartSimulator()
    fun onConnectRfcomm(adapter: BondedAdapterItem)
    fun onConnectBle(adapter: BondedAdapterItem)
    fun onConnectWifi(addr: String)
    fun onStopSession()
    fun onRefreshBluetooth()
    fun onUpdateWifiAddress(addr: String)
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
}

private enum class ConfirmAction {
    CLEAR_MIL,
    CLEAR_DTC,
    RESET_MAP,
}

/**
 * Fixed-size zero-allocation circular buffer for live graphs & sparklines.
 */
private class TelemetryRingHistory(val capacity: Int = 52) {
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
        var selectedNav by remember { mutableIntStateOf(0) }
        var dashboardSubTab by remember { mutableIntStateOf(0) }
        var hudMode by remember { mutableStateOf(false) }
        var pendingConfirm by remember { mutableStateOf<ConfirmAction?>(null) }

        val history = remember {
            TelemetryRingHistory().apply {
                // Seed subtle baseline curve for previews before first live sample
                val seedKml = floatArrayOf(11.2f, 12.0f, 11.8f, 13.4f, 14.1f, 13.7f, 15.2f, 15.8f, 14.9f, 15.6f)
                val seedRpm = floatArrayOf(1800f, 2100f, 2450f, 2300f, 2750f, 3100f, 2600f, 2400f, 2550f, 2450f)
                val seedSpd = floatArrayOf(54f, 62f, 70f, 68f, 78f, 86f, 82f, 76f, 84f, 87f)
                val seedTps = floatArrayOf(18f, 24f, 30f, 22f, 38f, 44f, 26f, 20f, 31f, 34f)
                for (i in seedKml.indices) {
                    push(seedRpm[i], seedSpd[i], seedTps[i], seedKml[i])
                }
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
        }

        if (hudMode) {
            HudMirrorScreen(
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                onExitHud = { hudMode = false },
            )
            return@MaterialTheme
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

        val activeVehicleTitle = remember(state.selectedProfileSlug, state.profiles) {
            state.profiles.firstOrNull { it.slug == state.selectedProfileSlug }
                ?.displayName
                ?.substringBefore(" (")
                ?: "OBDLog • ${state.selectedProfileSlug}"
        }

        val screenTitle = when (selectedNav) {
            0 -> activeVehicleTitle
            1 -> "Gráficos & gravação"
            2 -> "Diagnóstico"
            else -> "Veículo & nuvem"
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(BgCanvas),
        ) {
            // Minimalist Left Navigation Rail (seamless with BgCanvas, matching reference screenshots)
            MinimalLeftRail(
                selectedNav = selectedNav,
                onSelectNav = { selectedNav = it },
            )

            // Main Content Area with balanced margins
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
            ) {
                TopHeaderBar(
                    title = screenTitle,
                    state = state,
                    snapshot = snapshot,
                    telemetryTick = telemetryTick,
                    onStartSim = actions::onStartSimulator,
                    onStop = actions::onStopSession,
                )

                Spacer(Modifier.height(6.dp))

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedNav) {
                        0 -> DashboardScreen(
                            subTab = dashboardSubTab,
                            onSelectSubTab = { dashboardSubTab = it },
                            state = state,
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            history = history,
                            actions = actions,
                            onEnterHud = { hudMode = true },
                            onRequestClearMil = { pendingConfirm = ConfirmAction.CLEAR_MIL },
                            onRequestClearDtc = { pendingConfirm = ConfirmAction.CLEAR_DTC },
                            onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                        )
                        1 -> GraphsAndLoggingScreen(
                            state = state,
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            history = history,
                            actions = actions,
                            onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                        )
                        2 -> DiagnosticsScreen(
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            actions = actions,
                            onRequestClearMil = { pendingConfirm = ConfirmAction.CLEAR_MIL },
                            onRequestClearDtc = { pendingConfirm = ConfirmAction.CLEAR_DTC },
                            onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                        )
                        else -> MoreSettingsScreen(
                            state = state,
                            actions = actions,
                            onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                        )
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
    val items = listOf("Dashboard", "Viagens", "Diagnóstico", "Mais")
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
private fun GraphsAndLoggingScreen(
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
private fun DiagnosticsScreen(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
    onRequestClearMil: () -> Unit,
    onRequestClearDtc: () -> Unit,
    onRequestResetMap: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val hasFaults = snapshot.dtcCount > 0
    var formulaText by remember { mutableStateOf("(A*256+B)/4") }
    var hexPayload by remember { mutableStateOf("1A F8") }
    var formulaResult by remember { mutableStateOf<Float?>(null) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left (50%): MIL status card + Stored DTC codes card
        Column(
            modifier = Modifier.weight(0.50f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Check Engine Light card (exact Screenshot 3 pattern)
            MatteCard(modifier = Modifier.fillMaxWidth()) {
                Row(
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
                            text = if (hasFaults) "${snapshot.dtcCount} código(s) detectado(s) na ECU" else "Monitores prontos • nenhum erro ativo",
                            color = TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PillButton(
                        label = "Apagar luz (MIL)",
                        bgColor = AccentCyan,
                        textColor = BgCanvas,
                        modifier = Modifier.weight(1f),
                        onClick = onRequestClearMil,
                    )
                    PillButton(
                        label = "Apagar erros",
                        bgColor = AccentAmber,
                        textColor = BgCanvas,
                        modifier = Modifier.weight(1f),
                        onClick = onRequestClearDtc,
                    )
                }
            }

            // Stored Codes + Reset Map card
            MatteCard(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Códigos armazenados (${snapshot.dtcCount})",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val codes = snapshot.dtcs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        if (codes.isEmpty()) {
                            FindingBulletRow(
                                dotColor = AccentGreen,
                                title = "Motor: nenhum código de falha",
                                subtitle = "Protocolo ${snapshot.protocolLabel()} • VIN ${snapshot.vin.ifBlank { "pendente" }}",
                            )
                            FindingBulletRow(
                                dotColor = if (snapshot.isSgwBlocked) AccentRed else AccentGreen,
                                title = if (snapshot.isSgwBlocked) "Gateway SGW bloqueado" else "Adaptador: ${snapshot.adapterRiskLabel()}",
                                subtitle = "Tempo ligado ${formatDuration(snapshot.engineRunTimeS)}",
                            )
                        } else {
                            codes.take(3).forEach { code ->
                                DtcCodeBadgeRow(code = code)
                            }
                        }
                    }

                    OutlinedPillButton(
                        label = "Resetar configurações do mapa para default",
                        textColor = AccentCyan,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onRequestResetMap,
                    )
                }
            }
        }

        // Right (50%): Battery & EV BMS Health bars (Screenshot 2 style) + RPN Formula Tester
        Column(
            modifier = Modifier.weight(0.50f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MatteCard(modifier = Modifier.weight(1.05f).fillMaxWidth()) {
                Text("Teste de bateria & células EV BMS", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HealthBarRow(
                        label = "Tensão do sistema",
                        valueText = "${fmt1(snapshot.batteryVolts)} V",
                        statusWord = if (snapshot.batteryVolts in 12.2f..14.8f) "Bom" else "Atenção",
                        progress = ((snapshot.batteryVolts - 10f) / 5.5f).coerceIn(0.1f, 1f),
                        color = if (snapshot.batteryVolts in 12.2f..14.8f) AccentGreen else AccentAmber,
                    )
                    HealthBarRow(
                        label = "Saúde do pack (SOH)",
                        valueText = "${fmt1(snapshot.evSohPct)} %",
                        statusWord = "Bom",
                        progress = (snapshot.evSohPct / 100f).coerceIn(0.05f, 1f),
                        color = AccentGreen,
                    )
                    HealthBarRow(
                        label = "Delta entre células",
                        valueText = "${fmtInt(snapshot.evCellDeltaMv)} mV",
                        statusWord = if (snapshot.isBmsRedFlag) "Alerta" else "Normal",
                        progress = (1f - (snapshot.evCellDeltaMv / 100f)).coerceIn(0.15f, 1f),
                        color = if (snapshot.isBmsRedFlag) AccentRed else AccentCyan,
                    )
                }
            }

            MatteCard(modifier = Modifier.weight(0.95f).fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Fórmula customizada (RPN)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniPresetChip("RPM") {
                            formulaText = "(A*256+B)/4"; hexPayload = "1A F8"
                            formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                        }
                        MiniPresetChip("K7M Inj") {
                            formulaText = "(A*256+B)*0.004"; hexPayload = "04 20"
                            formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CleanInputField(formulaText, { formulaText = it }, "(A*256+B)/4", Modifier.weight(1.3f))
                    CleanInputField(hexPayload, { hexPayload = it }, "1A F8", Modifier.weight(0.8f))
                    PillButton("Testar", AccentCyan, BgCanvas, height = 36.dp) {
                        formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                    }
                }
                Spacer(Modifier.height(8.dp))
                val res = formulaResult
                Text(
                    text = when {
                        res == null -> "Selecione um preset ou informe fórmula e bytes hex."
                        res.isNaN() -> "Fórmula ou payload inválido"
                        else -> "Resultado calculado: ${fmt2(res)}"
                    },
                    style = SansTabular,
                    color = when {
                        res == null -> TextMuted
                        res.isNaN() -> AccentRed
                        else -> AccentGreen
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * Screen 4 — More (Fleet 15 Vehicles with K7M/D4D, Bluetooth/Wi-Fi, OBDLog Server Config).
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CleanInputField(state.wifiAddress, actions::onUpdateWifiAddress, "192.168.0.10:35000", Modifier.weight(1f))
                    PillButton("Wi-Fi", AccentCyan, BgCanvas, height = 36.dp) {
                        actions.onConnectWifi(state.wifiAddress)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Bluetooth (${state.bondedAdapters.size} pareados)", color = TextSecondary, fontSize = 12.sp)
                    MiniPresetChip("Atualizar", onClick = actions::onRefreshBluetooth)
                }
                state.bondedAdapters.forEach { dev ->
                    val riskColor = when {
                        dev.risk.highRisk -> AccentRed
                        dev.risk.suspect -> AccentAmber
                        else -> AccentGreen
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .background(BgCanvas, InputShape)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text("${dev.address} • ${dev.risk.risk}", color = riskColor, fontSize = 10.sp, maxLines = 1)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniPresetChip("SPP") { actions.onConnectRfcomm(dev) }
                            MiniPresetChip("BLE") { actions.onConnectBle(dev) }
                        }
                    }
                }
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
private fun DtcCodeBadgeRow(code: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .background(BadgeRedBg, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(code, style = SansTabular, color = AccentRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Column {
            Text("Código de falha registrado na ECU", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("Use 'Apagar erros' após verificar o componente", color = AccentAmber, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PillButton(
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
private fun CleanInputField(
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
private fun HudMirrorScreen(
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
    override fun onConnectWifi(addr: String) {}
    override fun onStopSession() {}
    override fun onRefreshBluetooth() {}
    override fun onUpdateWifiAddress(addr: String) {}
    override fun onUpdateServerUrl(url: String) {}
    override fun onUpdateEmail(email: String) {}
    override fun onUpdateDeviceId(id: String) {}
    override fun onToggleCloudUpload(enabled: Boolean) {}
    override fun onSyncOfflineNow() {}
    override fun onToggleBrcRecording(enabled: Boolean) {}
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
