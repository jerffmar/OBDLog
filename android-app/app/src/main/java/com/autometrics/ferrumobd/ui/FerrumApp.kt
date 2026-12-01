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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autometrics.ferrumobd.bt.BondedAdapterItem
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import com.autometrics.ferrumobd.jni.VehicleProfileInfo
import kotlin.math.abs
import kotlin.math.roundToInt

// Deep cockpit automotive palette inspired by dual-dial digital clusters
// Flat rendering (zero blur/shadow passes) for Android 10 dual-core / 1 GB RAM
private val BgDeep = Color(0xFF040812)
private val DockBg = Color(0xFF09101E)
private val PanelBg = Color(0xFF0C1526)
private val BorderBlue = Color(0xFF1A2C4A)
private val AccentMint = Color(0xFF2EF2B8)
private val AccentCyan = Color(0xFF00D4FF)
private val AccentBlue = Color(0xFF3A7BFF)
private val AccentViolet = Color(0xFF8C52FF)
private val AccentAmber = Color(0xFFFFB300)
private val AccentRed = Color(0xFFFF3B54)
private val TextMain = Color(0xFFF3F7FF)
private val TextMuted = Color(0xFF7F95B8)

private val TileShape = RoundedCornerShape(8.dp)
private val PillShape = RoundedCornerShape(5.dp)

private val AutomotiveColorScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentMint,
    tertiary = AccentAmber,
    background = BgDeep,
    surface = PanelBg,
    onBackground = TextMain,
    onSurface = TextMain,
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
    val dateText: String = "30-11-2026",
    val mediaPlaying: Boolean = false,
    val maxSpeedKmh: Float = 0f,
    val statusMessage: String = "Pronto • Selecione K7M/D4D ou inicie o Simulador",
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
 * Horizontal Dual-Dial Digital Instrument Cluster for 1024x576 & 1280x720
 * Android 10 head units (1 GB RAM, dual-core CPU).
 */
@Composable
fun FerrumApp(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
) {
    MaterialTheme(colorScheme = AutomotiveColorScheme) {
        var selectedTab by remember { mutableIntStateOf(0) }
        var hudMode by remember { mutableStateOf(false) }
        var pendingConfirm by remember { mutableStateOf<ConfirmAction?>(null) }

        if (hudMode) {
            HudMirrorScreen(
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                onExitHud = { hudMode = false },
            )
            return@MaterialTheme
        }

        // Confirmation dialog for safety-critical ECU actions (Clear MIL/DTCs / Reset Map)
        pendingConfirm?.let { action ->
            val (title, body) = when (action) {
                ConfirmAction.CLEAR_MIL -> "Apagar Luz da Injeção (MIL)" to
                    "Enviar comando OBD Mode 04 para apagar a luz da injeção (Check Engine) na ECU?"
                ConfirmAction.CLEAR_DTC -> "Apagar Erros (DTCs)" to
                    "Enviar comando OBD Mode 04 para limpar todos os códigos de falha armazenados?"
                ConfirmAction.RESET_MAP -> "Resetar Mapa para Padrão" to
                    "Restaurar configurações do mapa/ECU (perfil padrão, distância, tempo de motor e velocidade máxima)?"
            }
            AlertDialog(
                onDismissRequest = { pendingConfirm = null },
                containerColor = PanelBg,
                title = { Text(title, color = AccentCyan, fontWeight = FontWeight.Bold) },
                text = { Text(body, color = TextMain, fontSize = 13.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        when (action) {
                            ConfirmAction.CLEAR_MIL -> actions.onClearMil()
                            ConfirmAction.CLEAR_DTC -> actions.onClearDtcs()
                            ConfirmAction.RESET_MAP -> actions.onResetMapDefaults()
                        }
                        pendingConfirm = null
                    }) {
                        Text("CONFIRMAR", color = AccentMint, fontWeight = FontWeight.Black)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingConfirm = null }) {
                        Text("CANCELAR", color = TextMuted)
                    }
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep),
        ) {
            // Compact Left Driver-Side Navigation Dock (68 dp)
            DriverLeftDock(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                onEnterHud = { hudMode = true },
            )

            // Main Horizontal Viewport
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Top Automotive Header: [DTC] [MIL] [RESET]  ---  DATE  CLOCK  BATT  ---  [POWER]
                DashboardTopHeader(
                    state = state,
                    snapshot = snapshot,
                    telemetryTick = telemetryTick,
                    onRequestClearDtc = { pendingConfirm = ConfirmAction.CLEAR_DTC },
                    onRequestClearMil = { pendingConfirm = ConfirmAction.CLEAR_MIL },
                    onRequestResetMap = { pendingConfirm = ConfirmAction.RESET_MAP },
                    onStartSim = actions::onStartSimulator,
                    onStop = actions::onStopSession,
                )

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedTab) {
                        0 -> DualDialDashboard(
                            state = state,
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            actions = actions,
                        )
                        1 -> VehicleConnectWidescreen(state = state, actions = actions)
                        2 -> DiagnosticsWidescreen(
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            actions = actions,
                        )
                        else -> CloudBrcWidescreen(
                            state = state,
                            snapshot = snapshot,
                            telemetryTick = telemetryTick,
                            actions = actions,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DriverLeftDock(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onEnterHud: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(68.dp)
            .fillMaxHeight()
            .background(DockBg)
            .border(1.dp, BorderBlue)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DockButton("DASH", "PAINEL", selectedTab == 0, AccentMint, Modifier.weight(1f)) { onSelectTab(0) }
        DockButton("ECU", "FROTA", selectedTab == 1, AccentCyan, Modifier.weight(1f)) { onSelectTab(1) }
        DockButton("DIAG", "ERROS", selectedTab == 2, AccentAmber, Modifier.weight(1f)) { onSelectTab(2) }
        DockButton("LOG", "CLOUD", selectedTab == 3, AccentBlue, Modifier.weight(1f)) { onSelectTab(3) }
        DockButton("HUD", "ESPELHO", false, AccentViolet, Modifier.height(46.dp)) { onEnterHud() }
    }
}

@Composable
private fun DockButton(
    code: String,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) accent.copy(alpha = 0.16f) else PanelBg
    val border = if (selected) accent else BorderBlue
    val txt = if (selected) accent else TextMain
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, TileShape)
            .border(if (selected) 1.5.dp else 1.dp, border, TileShape)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = code,
            color = txt,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            fontSize = 13.sp,
            maxLines = 1,
        )
        Text(
            text = label,
            color = if (selected) txt else TextMuted,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun DashboardTopHeader(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    onRequestClearDtc: () -> Unit,
    onRequestClearMil: () -> Unit,
    onRequestResetMap: () -> Unit,
    onStartSim: () -> Unit,
    onStop: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val active = snapshot.connState == TelemetrySnapshot.STATE_LIVE ||
        snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR ||
        snapshot.connState == TelemetrySnapshot.STATE_CONNECTING ||
        snapshot.connState == TelemetrySnapshot.STATE_NEGOTIATING
    val hasDtc = snapshot.dtcCount > 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Left: DTC Clear, MIL (Check Engine) Clear, Reset Map Default
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircleActionButton(
                label = "DTC",
                borderColor = if (hasDtc) AccentAmber else AccentMint,
                textColor = if (hasDtc) AccentAmber else AccentMint,
                onClick = onRequestClearDtc,
            )
            MilCheckEngineButton(
                hasFault = hasDtc,
                onClick = onRequestClearMil,
            )
            CompactPillButton(
                label = "RESET MAPA",
                color = AccentCyan,
                onClick = onRequestResetMap,
            )
        }

        // Center: Date + Digital Clock + Battery + Offline Queue badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = state.dateText,
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = state.clockText,
                color = TextMain,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 24.sp,
            )
            Text(
                text = "⚡ ${fmt1(snapshot.batteryVolts)}V",
                color = if (snapshot.batteryVolts in 11.8f..14.8f) AccentMint else AccentAmber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
            if (!state.networkOnline) {
                StatusPill("OFFLINE", AccentAmber)
            }
            if (state.pendingUploadCount > 0) {
                StatusPill("FILA:${state.pendingUploadCount}", AccentAmber)
            }
        }

        // Right: Power / STOP / SIM circular button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (snapshot.isBrcRecording) {
                StatusPill("REC", AccentRed)
            }
            CircleActionButton(
                label = if (active) "STOP" else "SIM",
                borderColor = if (active) AccentRed else AccentMint,
                textColor = if (active) AccentRed else AccentMint,
                onClick = if (active) onStop else onStartSim,
            )
        }
    }
}

@Composable
private fun CircleActionButton(
    label: String,
    borderColor: Color,
    textColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(borderColor.copy(alpha = 0.12f), CircleShape)
            .border(1.5.dp, borderColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

/**
 * Vector Check-Engine (MIL) button drawn directly in Canvas (zero drawable assets needed).
 */
@Composable
private fun MilCheckEngineButton(
    hasFault: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (hasFault) AccentAmber else AccentMint
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(tint.copy(alpha = 0.12f), CircleShape)
            .border(1.5.dp, tint, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            // Engine block outline (MIL icon)
            val path = Path().apply {
                moveTo(w * 0.28f, h * 0.25f)
                lineTo(w * 0.68f, h * 0.25f)
                moveTo(w * 0.48f, h * 0.25f)
                lineTo(w * 0.48f, h * 0.38f)
                moveTo(w * 0.22f, h * 0.38f)
                lineTo(w * 0.72f, h * 0.38f)
                lineTo(w * 0.80f, h * 0.48f)
                lineTo(w * 0.90f, h * 0.48f)
                lineTo(w * 0.90f, h * 0.72f)
                lineTo(w * 0.78f, h * 0.72f)
                lineTo(w * 0.70f, h * 0.82f)
                lineTo(w * 0.28f, h * 0.82f)
                lineTo(w * 0.20f, h * 0.70f)
                lineTo(w * 0.20f, h * 0.46f)
                close()
                // Left intake pipe
                moveTo(w * 0.08f, h * 0.46f)
                lineTo(w * 0.08f, h * 0.72f)
                moveTo(w * 0.08f, h * 0.59f)
                lineTo(w * 0.20f, h * 0.59f)
            }
            drawPath(path = path, color = tint, style = stroke)
        }
    }
}

@Composable
private fun CompactPillButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(17.dp))
            .border(1.dp, color.copy(alpha = 0.85f), RoundedCornerShape(17.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

/**
 * Main Dual-Dial Dashboard (fits 1024x576 & 1280x720 with ZERO scrolling):
 * - Left Dial: Speedometer (km/h)
 * - Center: Instant Fuel Consumption + Multimedia Player Controls (Prev / Play-Pause / Next) + Quick Vitals
 * - Right Dial: Tachometer (RPM)
 * - Bottom Strip: Distance, Engine On Time, Instant Consumption, Max Speed
 */
@Composable
private fun DualDialDashboard(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Middle 3-column cluster
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left Dial: Speedometer
            SpeedDialPane(
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                modifier = Modifier.weight(0.32f).fillMaxHeight(),
            )

            // Center: Multimedia Controls + Instant Consumption + Quick Sensor Strip
            CenterMediaAndTelemetryPane(
                state = state,
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                actions = actions,
                modifier = Modifier.weight(0.36f).fillMaxHeight(),
            )

            // Right Dial: RPM Tachometer
            RpmDialPane(
                snapshot = snapshot,
                telemetryTick = telemetryTick,
                modifier = Modifier.weight(0.32f).fillMaxHeight(),
            )
        }

        Spacer(Modifier.height(6.dp))

        // Bottom 4-column trip & status bar (Distance, Engine On Time, Instant Fuel, Max Speed)
        BottomTelemetryBar(
            maxSpeedKmh = state.maxSpeedKmh,
            snapshot = snapshot,
            telemetryTick = telemetryTick,
        )
    }
}

@Composable
private fun SpeedDialPane(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val speed = snapshot.speedKmh.coerceIn(0f, 220f)
    val fraction = speed / 220f

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val diameter = minOf(size.width, size.height)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerStroke = (diameter * 0.065f).coerceIn(8f, 18f)
            val outerRadius = diameter / 2f - outerStroke

            // Outer ambient bezel ring
            drawCircle(
                color = BorderBlue,
                radius = outerRadius + outerStroke * 0.55f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
            )
            // Track arc
            val arcTopLeft = Offset(cx - outerRadius, cy - outerRadius)
            val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
            drawArc(
                color = PanelBg,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = outerStroke, cap = StrokeCap.Round),
            )
            // Active speed gradient arc (mint -> cyan)
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(AccentCyan, AccentMint, AccentCyan),
                    center = Offset(cx, cy),
                ),
                startAngle = 135f,
                sweepAngle = 270f * fraction,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = outerStroke, cap = StrokeCap.Round),
            )
            // Inner concentric thin ring
            drawCircle(
                color = AccentCyan.copy(alpha = 0.35f),
                radius = outerRadius * 0.72f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = fmtInt(speed),
                color = TextMain,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 54.sp,
            )
            Text(
                text = "km/h",
                color = AccentMint,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun RpmDialPane(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    val rpm = snapshot.rpm.coerceIn(0f, 7000f)
    val fraction = rpm / 7000f
    val rpmColor = when {
        rpm >= 5800f -> AccentRed
        rpm >= 4500f -> AccentViolet
        else -> AccentBlue
    }
    val gearLabel = when {
        snapshot.speedKmh < 2f && rpm < 1200f -> "N"
        snapshot.speedKmh >= 2f -> "D"
        else -> "P"
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val diameter = minOf(size.width, size.height)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerStroke = (diameter * 0.065f).coerceIn(8f, 18f)
            val outerRadius = diameter / 2f - outerStroke

            drawCircle(
                color = BorderBlue,
                radius = outerRadius + outerStroke * 0.55f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
            )
            val arcTopLeft = Offset(cx - outerRadius, cy - outerRadius)
            val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
            drawArc(
                color = PanelBg,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = outerStroke, cap = StrokeCap.Round),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(AccentBlue, AccentViolet, if (rpm >= 5500f) AccentRed else AccentCyan),
                    center = Offset(cx, cy),
                ),
                startAngle = 135f,
                sweepAngle = 270f * fraction,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = outerStroke, cap = StrokeCap.Round),
            )
            drawCircle(
                color = rpmColor.copy(alpha = 0.4f),
                radius = outerRadius * 0.72f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = gearLabel,
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Text(
                text = fmt1(rpm / 1000f),
                color = TextMain,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 48.sp,
            )
            Text(
                text = "x1000 RPM",
                color = rpmColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun CenterMediaAndTelemetryPane(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Column(
        modifier = modifier
            .background(PanelBg.copy(alpha = 0.72f), TileShape)
            .border(1.dp, BorderBlue, TileShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top highlight: Instant Fuel Consumption
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (snapshot.isDfco) "CORTE DE COMBUSTÍVEL (DFCO)" else "CONSUMO INSTANTÂNEO",
                color = if (snapshot.isDfco) AccentMint else TextMuted,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (snapshot.isDfco) "99.9 km/L" else "${fmt1(snapshot.instantKml)} km/L",
                    color = AccentMint,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    fontSize = 24.sp,
                )
                Text(
                    text = if (snapshot.isDfco) "0.0 L/h" else "${fmt2(snapshot.fuelRateLph)} L/h",
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        }

        // Center: Multimedia Controls (Previous / Play-Pause / Next)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "MULTIMÍDIA",
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaControlButton(
                    symbol = "⏮",
                    sizeDp = 50,
                    accent = AccentCyan,
                    filled = false,
                    onClick = actions::onMediaPrevious,
                )
                MediaControlButton(
                    symbol = if (state.mediaPlaying) "❚❚" else "▶",
                    sizeDp = 64,
                    accent = AccentMint,
                    filled = true,
                    onClick = actions::onMediaPlayPause,
                )
                MediaControlButton(
                    symbol = "⏭",
                    sizeDp = 50,
                    accent = AccentCyan,
                    filled = false,
                    onClick = actions::onMediaNext,
                )
            }
        }

        // Bottom quick vitals row (ECT, MAP, INJ K7M/D4D, Flex Ethanol)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgDeep, PillShape)
                .border(1.dp, BorderBlue, PillShape)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MiniVital("ECT", "${fmtInt(snapshot.coolantC)}°", if (snapshot.coolantC > 102f) AccentRed else AccentMint)
            MiniVital("MAP", "${fmtInt(snapshot.mapKpa)}kPa", AccentCyan)
            MiniVital("INJ", "${fmt1(snapshot.injPulseMs)}ms", AccentAmber)
            MiniVital("FLEX", "${fmtInt(snapshot.ethanolPct)}%", AccentMint)
        }
    }
}

@Composable
private fun MediaControlButton(
    symbol: String,
    sizeDp: Int,
    accent: Color,
    filled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .background(
                color = if (filled) accent.copy(alpha = 0.22f) else BgDeep,
                shape = CircleShape,
            )
            .border(if (filled) 2.dp else 1.5.dp, accent, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            color = if (filled) accent else TextMain,
            fontWeight = FontWeight.Black,
            fontSize = if (filled) 22.sp else 18.sp,
        )
    }
}

@Composable
private fun MiniVital(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(
            text = value,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun BottomTelemetryBar(
    maxSpeedKmh: Float,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(PanelBg, TileShape)
            .border(1.dp, BorderBlue, TileShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BottomMetricItem(
            label = "DISTÂNCIA",
            value = "${fmt2(snapshot.tripDistKm)} km",
            labelColor = AccentMint,
        )
        BottomMetricItem(
            label = "MOTOR LIGADO",
            value = formatDuration(snapshot.engineRunTimeS),
            labelColor = AccentAmber,
        )
        BottomMetricItem(
            label = "CONSUMO MÉDIO",
            value = "${fmt1(snapshot.avgTripKml)} km/L",
            labelColor = AccentCyan,
        )
        BottomMetricItem(
            label = "VEL. MÁXIMA",
            value = "${fmtInt(maxSpeedKmh)} km/h",
            labelColor = AccentMint,
        )
    }
}

@Composable
private fun BottomMetricItem(
    label: String,
    value: String,
    labelColor: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = labelColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
        )
        Text(
            text = value,
            color = TextMain,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            fontSize = 16.sp,
        )
    }
}

/**
 * Fullscreen horizontal HUD mirror mode for 16:9 windshield reflection.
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
            .padding(horizontal = 40.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.Start) {
            Text(
                text = fmtInt(snapshot.speedKmh),
                color = AccentCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 132.sp,
            )
            Text(
                text = "km/h   (toque para sair)",
                color = TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 18.sp,
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${fmtInt(snapshot.rpm)} RPM",
                color = if (snapshot.rpm >= 5500f) AccentRed else AccentMint,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 44.sp,
            )
            Text(
                text = "ECT ${fmtInt(snapshot.coolantC)} °C  •  ${fmt2(snapshot.tripDistKm)} km",
                color = AccentAmber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
            )
            Text(
                text = if (snapshot.isDfco) "DFCO CORTE" else "${fmt1(snapshot.instantKml)} km/L • ${fmt2(snapshot.fuelRateLph)} L/h",
                color = AccentCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
            )
        }
    }
}

/**
 * Screen 2: Horizontal 2-column split (Left: Transports, Right: 15 Fleet Profiles).
 */
@Composable
private fun VehicleConnectWidescreen(
    state: FerrumUiState,
    actions: FerrumUiActions,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(0.48f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PanelBox("CONEXÃO RÁPIDA") {
                Text(state.statusMessage, color = TextMuted, fontSize = 11.sp, maxLines = 2)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactActionButton(
                        label = "INICIAR SIMULADOR",
                        bg = AccentMint,
                        fg = Color.Black,
                        modifier = Modifier.weight(1f),
                        onClick = actions::onStartSimulator,
                    )
                    CompactActionButton(
                        label = "PARAR",
                        bg = AccentRed,
                        fg = Color.White,
                        onClick = actions::onStopSession,
                    )
                }
            }

            PanelBox("WI-FI ELM327 TCP") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactInputField(
                        value = state.wifiAddress,
                        onValueChange = actions::onUpdateWifiAddress,
                        placeholder = "192.168.0.10:35000",
                        modifier = Modifier.weight(1f),
                    )
                    CompactActionButton(
                        label = "CONECTAR",
                        bg = AccentCyan,
                        fg = Color.Black,
                        onClick = { actions.onConnectWifi(state.wifiAddress) },
                    )
                }
            }

            PanelBox("BLUETOOTH PAREADOS (DETECTOR BAD ADAPTER)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${state.bondedAdapters.size} adaptador(es)", color = TextMuted, fontSize = 11.sp)
                    CompactActionButton("ATUALIZAR BT", BorderBlue, TextMain, onClick = actions::onRefreshBluetooth)
                }
                Spacer(Modifier.height(4.dp))
                if (state.bondedAdapters.isEmpty()) {
                    Text(
                        text = "Nenhum adaptador Bluetooth pareado ou permissão pendente.",
                        color = TextMuted,
                        fontSize = 11.sp,
                    )
                } else {
                    state.bondedAdapters.forEach { dev ->
                        val riskColor = when {
                            dev.risk.highRisk -> AccentRed
                            dev.risk.suspect -> AccentAmber
                            else -> AccentMint
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .background(BgDeep, PillShape)
                                .border(1.dp, riskColor.copy(alpha = 0.6f), PillShape)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(dev.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                Text("${dev.address} • ${dev.risk.risk}", color = riskColor, fontSize = 10.sp, maxLines = 1)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CompactActionButton("SPP", AccentCyan, Color.Black) { actions.onConnectRfcomm(dev) }
                                CompactActionButton("BLE", AccentAmber, Color.Black) { actions.onConnectBle(dev) }
                            }
                        }
                    }
                }
            }
        }

        PanelBox(
            title = "FROTA UNIVERSAL (${state.profiles.size}) — DACIA/RENAULT K7M & D4D",
            modifier = Modifier.weight(0.52f).fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                state.profiles.forEach { profile ->
                    val selected = profile.slug == state.selectedProfileSlug
                    val isK7mD4d = profile.slug.contains("k7m") || profile.slug.contains("d4d")
                    val borderColor = when {
                        selected -> AccentCyan
                        isK7mD4d -> AccentAmber
                        else -> BorderBlue
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) AccentCyan.copy(alpha = 0.12f) else BgDeep, PillShape)
                            .border(if (selected) 1.5.dp else 1.dp, borderColor, PillShape)
                            .clickable { actions.onSelectProfile(profile.slug) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.displayName,
                                color = if (selected) AccentCyan else TextMain,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${profile.engines} • ${if (profile.isKline) "K-Line" else "CAN"} • ${if (profile.isFlex) "Flex" else "Gas/EV"}",
                                color = if (isK7mD4d) AccentAmber else TextMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${fmt2(profile.displacementL)}L",
                            color = AccentMint,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Screen 3: Horizontal 2-column split (Left: ECU + EV BMS, Right: Car Scanner RPN Tester).
 */
@Composable
private fun DiagnosticsWidescreen(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
) {
    var formulaText by remember { mutableStateOf("(A*256+B)/4") }
    var hexPayload by remember { mutableStateOf("1A F8") }
    var formulaResult by remember { mutableStateOf<Float?>(null) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DiagnosticsLivePane(
            snapshot = snapshot,
            telemetryTick = telemetryTick,
            modifier = Modifier.weight(0.50f).fillMaxHeight(),
        )

        PanelBox(
            title = "TESTADOR DE FÓRMULAS CAR SCANNER (obd-math RPN)",
            modifier = Modifier.weight(0.50f).fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactActionButton("RPM", BorderBlue, AccentCyan) {
                        formulaText = "(A*256+B)/4"; hexPayload = "1A F8"
                        formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                    }
                    CompactActionButton("ECT °C", BorderBlue, AccentMint) {
                        formulaText = "A-40"; hexPayload = "82"
                        formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                    }
                    CompactActionButton("K7M INJ", BorderBlue, AccentAmber) {
                        formulaText = "(A*256+B)*0.004"; hexPayload = "04 20"
                        formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                    }
                }

                Text("Fórmula:", color = TextMuted, fontSize = 11.sp)
                CompactInputField(formulaText, { formulaText = it }, "(A*256+B)/4", Modifier.fillMaxWidth())

                Text("Payload Hex (A B C...):", color = TextMuted, fontSize = 11.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactInputField(hexPayload, { hexPayload = it }, "1A F8", Modifier.weight(1f))
                    CompactActionButton("CALCULAR", AccentCyan, Color.Black) {
                        formulaResult = actions.onEvalFormula(formulaText, hexPayload)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgDeep, PillShape)
                        .border(1.dp, BorderBlue, PillShape)
                        .padding(12.dp),
                ) {
                    val res = formulaResult
                    Text(
                        text = when {
                            res == null -> "Toque em CALCULAR ou escolha um preset."
                            res.isNaN() -> "Erro de sintaxe ou payload inválido"
                            else -> "Resultado RPN: ${fmt2(res)}"
                        },
                        color = when {
                            res == null -> TextMuted
                            res.isNaN() -> AccentRed
                            else -> AccentMint
                        },
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsLivePane(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelBox("IDENTIFICAÇÃO & SAÚDE DA ECU", Modifier.weight(1f)) {
            InfoRow("VIN", snapshot.vin.ifBlank { "Aguardando Mode 09 / KWP" })
            InfoRow("Protocolo", snapshot.protocolLabel())
            InfoRow("Adaptador", snapshot.adapterRiskLabel())
            InfoRow("Gateway SGW", if (snapshot.isSgwBlocked) "BLOQUEADO" else "Livre", if (snapshot.isSgwBlocked) AccentRed else AccentMint)
            InfoRow("DTCs (${snapshot.dtcCount})", snapshot.dtcs.ifBlank { "Sem falhas ativas" }, if (snapshot.dtcCount > 0) AccentAmber else AccentMint)
        }
        PanelBox("FORENSE EV / BMS", Modifier.weight(1f)) {
            InfoRow("SOH / SOC", "${fmt1(snapshot.evSohPct)}%  /  ${fmt1(snapshot.evSocPct)}%")
            InfoRow("Célula Mín / Máx", "${fmtInt(snapshot.evMinCellMv)} mV / ${fmtInt(snapshot.evMaxCellMv)} mV")
            InfoRow(
                "Delta de Células",
                "${fmtInt(snapshot.evCellDeltaMv)} mV ${if (snapshot.isBmsRedFlag) "[RED FLAG]" else "[OK]"}",
                if (snapshot.isBmsRedFlag) AccentRed else AccentMint,
            )
        }
    }
}

/**
 * Screen 4: Horizontal 2-column split (Left: OBDLog Server Config, Right: Offline Spool & .BRC v2).
 */
@Composable
private fun CloudBrcWidescreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelBox("SERVIDOR AUTOMETRICS / OBDLOG (collector-rs)", Modifier.weight(0.52f).fillMaxHeight()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("URL Base:", color = TextMuted, fontSize = 11.sp)
                CompactInputField(state.serverUrl, actions::onUpdateServerUrl, "https://node0.jerffmar.com", Modifier.fillMaxWidth())
                Text("E-mail:", color = TextMuted, fontSize = 11.sp)
                CompactInputField(state.email, actions::onUpdateEmail, "driver@autometrics.local", Modifier.fillMaxWidth())
                Text("Device ID:", color = TextMuted, fontSize = 11.sp)
                CompactInputField(state.deviceId, actions::onUpdateDeviceId, "ferrum-headunit", Modifier.fillMaxWidth())
            }
        }

        Column(
            modifier = Modifier.weight(0.48f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PanelBox("STORE-AND-FORWARD OFFLINE (/OBDLog/upload)", Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Coletar 1 Hz (auto-envio com sinal)", color = TextMain, fontSize = 12.sp)
                    Switch(checked = state.cloudUploadEnabled, onCheckedChange = actions::onToggleCloudUpload)
                }
                InfoRow(
                    "Internet",
                    if (state.networkOnline) "ONLINE (auto-sync ativo)" else "OFFLINE (SQLite WAL)",
                    if (state.networkOnline) AccentMint else AccentAmber,
                )
                InfoRow("Fila Offline Pendente", "${state.pendingUploadCount}", if (state.pendingUploadCount > 0) AccentAmber else AccentMint)
                InfoRow("Enviados OK!", "${state.uploadOkCount}", AccentMint)
                Spacer(Modifier.height(4.dp))
                CompactActionButton(
                    label = "SINCRONIZAR FILA AGORA",
                    bg = AccentCyan,
                    fg = Color.Black,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = actions::onSyncOfflineNow,
                )
            }

            PanelBox("GRAVADOR BINÁRIO .BRC v2", Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Gravar .BRC v2 na sessão", color = TextMain, fontSize = 12.sp)
                    Switch(checked = state.brcRecordingEnabled, onCheckedChange = actions::onToggleBrcRecording)
                }
                BrcLiveRow(snapshot = snapshot, telemetryTick = telemetryTick, nativeLoaded = state.nativeLoaded)
            }
        }
    }
}

@Composable
private fun BrcLiveRow(
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    nativeLoaded: Boolean,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = telemetryTick.intValue
    InfoRow("Gravação", if (snapshot.isBrcRecording) "GRAVANDO" else "Inativo", if (snapshot.isBrcRecording) AccentRed else TextMuted)
    InfoRow("Amostras", fmtInt(snapshot.samplesLogged))
    InfoRow("Core Rust JNI", if (nativeLoaded) "libferrum_android_jni.so OK" else "Preview", if (nativeLoaded) AccentMint else AccentAmber)
}

@Composable
private fun PanelBox(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PanelBg, TileShape)
            .border(1.dp, BorderBlue, TileShape)
            .padding(10.dp),
    ) {
        Text(
            text = title,
            color = AccentCyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun CompactActionButton(
    label: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(bg, PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompactInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(BgDeep, PillShape)
            .border(1.dp, BorderBlue, PillShape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = TextMain,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            cursorBrush = SolidColor(AccentCyan),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, valueColor: Color = TextMain) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = TextMuted, fontSize = 11.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), PillShape)
            .border(1.dp, color.copy(alpha = 0.7f), PillShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
        )
    }
}

// Allocation-light formatters (avoids java.util.Formatter overhead on dual-core 1 GB RAM CPUs)
private fun fmtInt(v: Float): String = if (v.isNaN() || v.isInfinite()) "--" else v.roundToInt().toString()

private fun fmt1(v: Float): String {
    if (v.isNaN() || v.isInfinite()) return "--.-"
    val scaled = (v * 10f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    return "$sign${absVal / 10}.${absVal % 10}"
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
    slots[TelemetrySnapshot.SLOT_RPM] = 3850f
    slots[TelemetrySnapshot.SLOT_SPEED_KMH] = 120f
    slots[TelemetrySnapshot.SLOT_COOLANT_C] = 89f
    slots[TelemetrySnapshot.SLOT_IAT_C] = 34f
    slots[TelemetrySnapshot.SLOT_MAP_KPA] = 64.5f
    slots[TelemetrySnapshot.SLOT_MAF_GPS] = 16.40f
    slots[TelemetrySnapshot.SLOT_TPS_PCT] = 32f
    slots[TelemetrySnapshot.SLOT_BATTERY_VOLTS] = 14.2f
    slots[TelemetrySnapshot.SLOT_INJ_PULSE_MS] = 4.45f
    slots[TelemetrySnapshot.SLOT_ETHANOL_PCT] = 27f
    slots[TelemetrySnapshot.SLOT_FUEL_RATE_LPH] = 6.24f
    slots[TelemetrySnapshot.SLOT_INSTANT_KML] = 15.8f
    slots[TelemetrySnapshot.SLOT_AVG_TRIP_KML] = 14.1f
    slots[TelemetrySnapshot.SLOT_TRIP_DIST_KM] = 25.4f
    slots[TelemetrySnapshot.SLOT_ENGINE_RUN_TIME_S] = 1040f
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

@Preview(name = "DualDial 1024x576", showBackground = true, widthDp = 1024, heightDp = 576)
@Composable
private fun PreviewDualDial1024x576() {
    val tick = remember { mutableIntStateOf(1) }
    FerrumApp(
        state = FerrumUiState(nativeLoaded = true, maxSpeedKmh = 128f, mediaPlaying = true),
        snapshot = sampleSnapshot(),
        telemetryTick = tick,
        actions = NoopActions,
    )
}

@Preview(name = "DualDial 1280x720", showBackground = true, widthDp = 1280, heightDp = 720)
@Composable
private fun PreviewDualDial1280x720() {
    val tick = remember { mutableIntStateOf(1) }
    FerrumApp(
        state = FerrumUiState(nativeLoaded = true, maxSpeedKmh = 128f, mediaPlaying = true),
        snapshot = sampleSnapshot(),
        telemetryTick = tick,
        actions = NoopActions,
    )
}
