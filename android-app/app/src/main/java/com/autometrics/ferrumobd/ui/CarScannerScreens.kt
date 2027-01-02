package com.autometrics.ferrumobd.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class AppRoute {
    HOME,
    DASHBOARD,
    ALL_SENSORS,
    DIAGNOSTICS,
    RECORDING,
    ACCELERATION,
    BLUETOOTH,
    SETTINGS,
}

internal enum class SettingsCategory(val title: String) {
    ROOT("Configurações"),
    CONNECTION("Conexão & Adaptador"),
    MY_CAR("Meu Carro"),
    DASHBOARD("Dashboard"),
    UNITS("Unidades"),
    FUEL("Consumo de Combustível"),
    CLOUD_BRC("Gravação & Nuvem"),
    SENSORS("Sensores & Perfil"),
}

private fun metricAccentColor(tag: String): Color = when (tag) {
    "CYAN" -> AccentCyan
    "AMBER" -> AccentAmber
    "PINK" -> AccentPink
    "GREEN" -> AccentGreen
    "BLUE" -> AccentBlue
    "VIOLET" -> AccentViolet
    else -> AccentCyan
}

@Composable
private fun TopSemiCircleGauge(
    progress: Float,
    accent: Color,
    valueText: String,
    unit: String,
    modifier: Modifier = Modifier,
    valueFontSize: TextUnit = 26.sp,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize(0.92f)) {
            val d = minOf(size.width, size.height)
            val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            val arcSize = Size(d, d)
            val strokeW = (d * 0.09f).coerceAtLeast(5f)
            drawArc(
                color = TrackDark,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = tl,
                size = arcSize,
                style = Stroke(strokeW, cap = StrokeCap.Round),
            )
            drawArc(
                color = accent,
                startAngle = 135f,
                sweepAngle = 270f * clamped,
                useCenter = false,
                topLeft = tl,
                size = arcSize,
                style = Stroke(strokeW, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                style = SansTabular,
                color = if (valueText == "N/A") AccentRed else TextPrimary,
                fontSize = valueFontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Text(
                    text = unit,
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun DriverFiveColumnDashboard(
    economy: DriverEconomyState,
    snapshot: TelemetrySnapshot,
    settings: AppSettings,
    onAdjustRevenue: (Float) -> Unit,
    onAdjustFuelPrice: (Float) -> Unit,
    onSetRevenue: (Float) -> Unit,
    onSetFuelPrice: (Float) -> Unit,
    @Suppress("UNUSED_PARAMETER") tick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val fuelPrice = settings.fuelPricePerL
    val fuelUsedL = economy.dayFuelUsedL
    val dayDistKm = economy.dayDistKm
    val fuelUsedCost = DriverEconomyCalc.fuelUsedPrice(fuelUsedL, fuelPrice)
    val kmCost = DriverEconomyCalc.kmCost(fuelUsedL, fuelPrice, dayDistKm)
    val kmPrice = DriverEconomyCalc.kmPrice(economy.revenueBrl, dayDistKm)
    val kmMeta = DriverEconomyCalc.kmMeta(kmCost)
    val metaBrl = DriverEconomyCalc.metaBrl(fuelUsedL, fuelPrice)
    val avgToday = DriverEconomyCalc.avgKml(dayDistKm, fuelUsedL)
    val avgWeek = DriverEconomyCalc.avgKml(economy.weekDistKm, economy.weekFuelUsedL)
    val avgSpeed = DriverEconomyCalc.avgSpeedKmh(dayDistKm, economy.dayDriveTimeSec)

    val driveH = economy.dayDriveTimeSec / 3600L
    val driveM = (economy.dayDriveTimeSec % 3600L) / 60L
    val driveS = economy.dayDriveTimeSec % 60L
    val driveTimeText = if (driveH > 0) "%d:%02d:%02d".format(driveH, driveM, driveS) else "%02d:%02d".format(driveM, driveS)

    val instantValid = snapshot.instantKml.isFinite()
    val instantKmlText = when {
        !instantValid -> "N/A"
        settings.dfcoEnabled && snapshot.isDfco -> "DFCO"
        else -> "%.1f".format(Locale.US, snapshot.instantKml)
    }
    val instantProgress = when {
        !instantValid -> 0f
        settings.dfcoEnabled && snapshot.isDfco -> 1f
        else -> (snapshot.instantKml / 30f).coerceIn(0f, 1f)
    }

    val coolantValid = snapshot.coolantC.isFinite()
    val coolantC = if (coolantValid) snapshot.coolantC else Float.NaN
    val coolantColor = if (coolantValid) Color(DriverEconomyCalc.coolantColorRgb(coolantC)) else TextMuted

    var manualEditTarget by remember { mutableStateOf<String?>(null) }
    var manualInputText by remember { mutableStateOf("") }

    manualEditTarget?.let { target ->
        val isRev = target == "REVENUE"
        AlertDialog(
            onDismissRequest = { manualEditTarget = null },
            containerColor = CardSurface,
            title = { Text(if (isRev) "Editar Revenue (R$)" else "Editar Combustível (R$/L)", color = TextPrimary) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(InputShape)
                        .background(CardElevated)
                        .border(1.dp, AccentCyan, InputShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = manualInputText,
                        onValueChange = { manualInputText = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = SansTabular.copy(color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        cursorBrush = SolidColor(AccentCyan),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = manualInputText.replace(',', '.').trim().toFloatOrNull()
                        if (parsed != null && parsed.isFinite()) {
                            if (isRev) onSetRevenue(parsed) else onSetFuelPrice(parsed)
                        }
                        manualEditTarget = null
                    },
                ) { Text("Salvar", color = AccentCyan, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { manualEditTarget = null }) { Text("Cancelar", color = TextMuted) }
            },
        )
    }

    // 1-second audible alarm when coolant > 105 °C (15s cooldown, re-arm below 102 °C)
    var alarmArmed by remember { mutableStateOf(true) }
    var lastAlarmMs by remember { mutableStateOf(0L) }
    LaunchedEffect(coolantC) {
        if (!coolantC.isFinite()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (coolantC < 102f) {
            alarmArmed = true
        } else if (coolantC > 105f && (alarmArmed || now - lastAlarmMs > 15_000L)) {
            alarmArmed = false
            lastAlarmMs = now
            runCatching {
                val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 100)
                tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1000)
            }
        }
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Col 1 (weight 0.75f)
        Column(Modifier.weight(0.75f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CorridaMetricCard("KM Cost", "R$ %.2f".format(Locale.US, kmCost), "/km", AccentAmber, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Meta", "R$ %.2f".format(Locale.US, metaBrl), "", AccentGreen, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Fuel Used", "%.2f".format(Locale.US, fuelUsedL), "L", AccentBlue, Modifier.weight(1f).fillMaxWidth())
        }
        // Col 2 (weight 0.75f)
        Column(Modifier.weight(0.75f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CorridaMetricCard("KM Price", "R$ %.2f".format(Locale.US, kmPrice), "/km", AccentCyan, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("KM Meta", "R$ %.2f".format(Locale.US, kmMeta), "/km", AccentViolet, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Fuel Price", "R$ %.2f".format(Locale.US, fuelUsedCost), "", AccentPink, Modifier.weight(1f).fillMaxWidth())
        }
        // Col 3 — Central (weight 1.0f = exact 1/4 of 4.0f total weight)
        Column(Modifier.weight(1.0f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Top 50%: Instant Fuel Consumption (upper semicircle gauge)
            Column(
                modifier = Modifier
                    .weight(2f)
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(CardSurface)
                    .border(1.dp, CardHairline, CardShape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Consumo Inst.", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                TopSemiCircleGauge(
                    progress = instantProgress,
                    accent = if (instantValid) AccentCyan else AccentRed,
                    valueText = instantKmlText,
                    unit = if (instantValid) "km/L" else "",
                    valueFontSize = 30.sp,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            // Middle 25%: Revenue +/- R$ 1 (long-press for manual input)
            CorridaAdjustCard(
                label = "Revenue",
                value = "R$ %.2f".format(Locale.US, economy.revenueBrl),
                accent = AccentGreen,
                onMinus = { onAdjustRevenue(-1f) },
                onPlus = { onAdjustRevenue(1f) },
                onLongPress = {
                    manualInputText = "%.2f".format(Locale.US, economy.revenueBrl)
                    manualEditTarget = "REVENUE"
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            // Bottom 25%: Combustível +/- R$ 0,10 (long-press for manual input)
            CorridaAdjustCard(
                label = "Combustível",
                value = "R$ %.2f".format(Locale.US, fuelPrice),
                accent = AccentAmber,
                onMinus = { onAdjustFuelPrice(-0.10f) },
                onPlus = { onAdjustFuelPrice(0.10f) },
                onLongPress = {
                    manualInputText = "%.2f".format(Locale.US, fuelPrice)
                    manualEditTarget = "FUEL"
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
        // Col 4 (weight 0.75f)
        Column(Modifier.weight(0.75f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CorridaMetricCard("Médio (hoje)", "%.1f".format(Locale.US, avgToday), "km/L", AccentGreen, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Distância (dia)", "%.1f".format(Locale.US, dayDistKm), "km", AccentBlue, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Vel. Média", "%.0f".format(Locale.US, avgSpeed), "km/h", AccentAmber, Modifier.weight(1f).fillMaxWidth())
        }
        // Col 5 (weight 0.75f)
        Column(Modifier.weight(0.75f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CorridaMetricCard("Médio (semana)", "%.1f".format(Locale.US, avgWeek), "km/L", AccentCyan, Modifier.weight(1f).fillMaxWidth())
            CorridaMetricCard("Tempo direção", driveTimeText, "", AccentViolet, Modifier.weight(1f).fillMaxWidth())
            // Coolant Temperature 20-120 °C (upper semicircle gauge + gradient + >105°C alarm)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(if (coolantValid) coolantColor.copy(alpha = 0.14f) else CardSurface)
                    .border(1.dp, if (coolantValid && coolantC > 105f) AccentRed else coolantColor, CardShape)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (coolantValid && coolantC > 105f) "ALERTA MOTOR" else "Temp. Motor",
                    color = if (coolantValid && coolantC > 105f) AccentRed else TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                TopSemiCircleGauge(
                    progress = if (coolantValid) ((coolantC - 20f) / 100f).coerceIn(0f, 1f) else 0f,
                    accent = if (coolantValid) coolantColor else AccentRed,
                    valueText = if (coolantValid) "%.0f°C".format(Locale.US, coolantC) else "N/A",
                    unit = "",
                    valueFontSize = 20.sp,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CorridaMetricCard(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier,
    big: Boolean = false,
) {
    Column(
        modifier = modifier
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontSize = if (big) 12.sp else 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(if (big) 6.dp else 2.dp))
        Text(
            text = value,
            style = SansTabular,
            color = if (value == "N/A") AccentRed else accent,
            fontSize = if (big) 36.sp else 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        if (unit.isNotEmpty()) {
            Text(text = unit, color = TextMuted, fontSize = if (big) 12.sp else 9.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CorridaAdjustCard(
    label: String,
    value: String,
    accent: Color,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(CardElevated)
                .clickable(onClick = onMinus),
            contentAlignment = Alignment.Center,
        ) {
            Text("−", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress,
                )
                .padding(vertical = 2.dp),
        ) {
            Text(label, color = TextMuted, fontSize = 9.sp, maxLines = 1)
            Text(
                text = value,
                style = SansTabular,
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Text("segure p/ editar", color = TextMuted.copy(alpha = 0.6f), fontSize = 7.sp, maxLines = 1)
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(CardElevated)
                .clickable(onClick = onPlus),
            contentAlignment = Alignment.Center,
        ) {
            Text("+", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MediaDashboardPage(
    state: FerrumUiState,
    actions: FerrumUiActions,
    modifier: Modifier = Modifier,
) {
    val np = state.nowPlaying
    val activeMediaName = np.appName.ifBlank {
        state.mediaBtDevices.firstOrNull { it.isConnected }?.name ?: "Áudio do sistema"
    }
    Column(
        modifier = modifier
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = state.clockText,
            style = SansTabular,
            color = TextPrimary,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(FullPillShape)
                .background(CardElevated)
                .padding(horizontal = 14.dp, vertical = 5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (state.mediaPlaying) AccentGreen else TextMuted),
            )
            Text(
                text = "${if (state.mediaPlaying) "Reproduzindo" else "Pausado"} • $activeMediaName",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(16.dp))
        if (np.title.isNotBlank() || np.artist.isNotBlank()) {
            Text(
                text = np.title.ifBlank { "Faixa em reprodução" },
                color = TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (np.artist.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = np.artist,
                    color = AccentCyan,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (np.album.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = np.album,
                    color = TextMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = if (np.hasPermission) "Nenhuma faixa ativa detectada" else "Permissão necessária para ler Spotify / BT",
                color = TextMuted,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        if (!np.hasPermission) {
            Spacer(Modifier.height(10.dp))
            PillButton(
                label = "Ativar acesso à mídia (Spotify / BT)",
                bgColor = AccentAmber,
                textColor = BgCanvas,
                height = 34.dp,
                onClick = actions::onOpenMediaPermission,
            )
        }
        Spacer(Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(CardElevated)
                    .border(1.dp, CardHairline, CircleShape)
                    .clickable(onClick = actions::onMediaPrevious),
                contentAlignment = Alignment.Center,
            ) {
                Text("⏮", color = TextPrimary, fontSize = 26.sp)
            }
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(CircleShape)
                    .background(AccentCyan)
                    .clickable(onClick = actions::onMediaPlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.mediaPlaying) "❚❚" else "▶",
                    color = BgCanvas,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(CardElevated)
                    .border(1.dp, CardHairline, CircleShape)
                    .clickable(onClick = actions::onMediaNext),
                contentAlignment = Alignment.Center,
            ) {
                Text("⏭", color = TextPrimary, fontSize = 26.sp)
            }
        }
    }
}

@Composable
internal fun HomeMenuScreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
    onNavigate: (AppRoute) -> Unit,
    onEnterHud: () -> Unit,
) {
    val _tick = telemetryTick.intValue
    val isSim = snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR
    val isSessionActive = snapshot.connState == TelemetrySnapshot.STATE_CONNECTING ||
        snapshot.connState == TelemetrySnapshot.STATE_NEGOTIATING ||
        snapshot.connState == TelemetrySnapshot.STATE_LIVE ||
        isSim
    val elmOk = snapshot.isElmConnected || isSim
    val ecuOk = snapshot.isEcuConnected || isSim
    val isConnected = elmOk && ecuOk
    val activeVehicle = remember(state.selectedProfileSlug, state.profiles) {
        state.profiles.firstOrNull { it.slug == state.selectedProfileSlug }
            ?.displayName?.substringBefore(" (")
            ?: state.selectedProfileSlug
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // Top Header Bar (Car Scanner style: Brand + Vehicle + Clock + Connect)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "OBDLog",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(10.dp))
                    val elmColor = when {
                        elmOk -> AccentGreen
                        isSessionActive -> AccentAmber
                        else -> TextMuted
                    }
                    val ecuColor = when {
                        ecuOk -> AccentGreen
                        elmOk -> AccentAmber
                        else -> TextMuted
                    }
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(elmColor))
                    Spacer(Modifier.width(4.dp))
                    Text("ELM", color = elmColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(ecuColor))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (ecuOk) "ECU" else if (elmOk) "ECU..." else "ECU",
                        color = ecuColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = activeVehicle,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Clock & Cloud/Offline Badge
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = state.clockText,
                    style = SansTabular,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (state.networkOnline) "Nuvem OK • fila ${state.pendingUploadCount}" else "Offline • fila ${state.pendingUploadCount}",
                    color = if (state.networkOnline) AccentGreen else AccentAmber,
                    fontSize = 10.sp,
                )
            }
            Spacer(Modifier.width(14.dp))

            if (isSessionActive) {
                PillButton(
                    label = "DESCONECTAR",
                    bgColor = BadgeRedBg,
                    textColor = AccentRed,
                    height = 38.dp,
                    onClick = actions::onStopSession,
                )
            } else {
                PillButton(
                    label = "SIMULADOR",
                    bgColor = CardElevated,
                    textColor = TextSecondary,
                    height = 38.dp,
                    onClick = actions::onStartSimulator,
                )
                Spacer(Modifier.width(8.dp))
                PillButton(
                    label = "CONECTAR",
                    bgColor = AccentGreen,
                    textColor = BgCanvas,
                    height = 38.dp,
                    onClick = {
                        if (state.obdBtDevices.any { it.isBonded }) {
                            actions.onConnectDefaultScanner()
                        } else {
                            onNavigate(AppRoute.BLUETOOTH)
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 4x2 Icon Menu Grid
        val tiles = listOf(
            HomeTile(
                title = "Dashboard",
                subtitle = if (ecuOk) "Tela cheia customizável" else "Aguardando ECU...",
                accent = AccentCyan,
                badge = if (ecuOk) "LIVE" else "ECU off",
                enabled = ecuOk,
            ) { onNavigate(AppRoute.DASHBOARD) },
            HomeTile(
                title = "Todos os Sensores",
                subtitle = if (ecuOk) "16 leituras em tempo real" else "Aguardando ECU...",
                accent = AccentBlue,
                badge = if (ecuOk) null else "ECU off",
                enabled = ecuOk,
            ) { onNavigate(AppRoute.ALL_SENSORS) },
            HomeTile("Códigos de Erro", "MIL, DTC e apagar falhas", AccentAmber, if (snapshot.dtcCount > 0) "${snapshot.dtcCount}" else null) { onNavigate(AppRoute.DIAGNOSTICS) },
            HomeTile("Gravação & Nuvem", "Viagens, .BRC e sync", AccentViolet, if (state.brcFilesTotal > 0) "${state.brcFilesSynced}/${state.brcFilesTotal}" else null) { onNavigate(AppRoute.RECORDING) },
            HomeTile("Aceleração", "0–100 km/h e 0–60 mph", AccentPink, null) { onNavigate(AppRoute.ACCELERATION) },
            HomeTile("Bluetooth", "Scanner OBD e mídia", AccentBlue, if (state.obdBtDevices.isNotEmpty()) "${state.obdBtDevices.size}" else null) { onNavigate(AppRoute.BLUETOOTH) },
            HomeTile("Modo HUD", "Espelho para para-brisa", AccentCyan, null) { onEnterHud() },
            HomeTile("Configurações", "Submenus e categorias", AccentGreen, null) { onNavigate(AppRoute.SETTINGS) },
        )

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (rowIdx in 0 until 2) {
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (colIdx in 0 until 4) {
                        val tileIdx = rowIdx * 4 + colIdx
                        val t = tiles[tileIdx]
                        HomeIconTileCard(
                            index = tileIdx,
                            tile = t,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Compact Status Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CardSurface)
                .border(1.dp, CardHairline, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = state.statusMessage,
                color = TextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Motor ${"%.3f".format(Locale.US, state.settings.displacementL)}L • VE ${state.settings.volumetricEfficiencyPct}% • ${state.settings.fuelUnit}",
                color = TextMuted,
                fontSize = 10.sp,
            )
        }
    }
}

private data class HomeTile(
    val title: String,
    val subtitle: String,
    val accent: Color,
    val badge: String?,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
private fun HomeIconTileCard(
    index: Int,
    tile: HomeTile,
    modifier: Modifier = Modifier,
) {
    val effectiveAccent = if (tile.enabled) tile.accent else TextMuted
    Box(
        modifier = modifier
            .clip(CardShape)
            .background(if (tile.enabled) CardSurface else CardSurface.copy(alpha = 0.6f))
            .border(1.dp, if (tile.enabled) CardHairline else CardHairline.copy(alpha = 0.5f), CardShape)
            .clickable(enabled = tile.enabled, onClick = tile.onClick)
            .padding(14.dp),
    ) {
        if (tile.badge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(FullPillShape)
                    .background(effectiveAccent.copy(alpha = 0.2f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = tile.badge,
                    color = effectiveAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(effectiveAccent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                HomeTileVectorIcon(index = index, color = effectiveAccent)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = tile.title,
                color = if (tile.enabled) TextPrimary else TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = tile.subtitle,
                color = TextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HomeTileVectorIcon(index: Int, color: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val s = Stroke(width = 2.2f, cap = StrokeCap.Round)
        when (index) {
            0 -> { // Dashboard gauge
                drawArc(color, 140f, 260f, false, Offset(w * 0.1f, h * 0.15f), Size(w * 0.8f, h * 0.8f), style = s)
                drawLine(color, Offset(w * 0.5f, h * 0.55f), Offset(w * 0.72f, h * 0.3f), 2.4f, StrokeCap.Round)
            }
            1 -> { // All sensors list
                for (i in 0..2) {
                    val y = h * (0.28f + i * 0.22f)
                    drawCircle(color, radius = 2.2f, center = Offset(w * 0.2f, y))
                    drawLine(color, Offset(w * 0.35f, y), Offset(w * 0.85f, y), 2.2f, StrokeCap.Round)
                }
            }
            2 -> { // DTC warning triangle
                val p = Path().apply {
                    moveTo(w * 0.5f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.84f)
                    lineTo(w * 0.12f, h * 0.84f)
                    close()
                }
                drawPath(p, color, style = s)
                drawLine(color, Offset(w * 0.5f, h * 0.42f), Offset(w * 0.5f, h * 0.64f), 2.2f, StrokeCap.Round)
                drawCircle(color, 1.8f, Offset(w * 0.5f, h * 0.74f))
            }
            3 -> { // Recording / cloud wave
                drawCircle(color, w * 0.32f, Offset(w * 0.5f, h * 0.5f), style = s)
                drawCircle(color, w * 0.12f, Offset(w * 0.5f, h * 0.5f))
            }
            4 -> { // Acceleration stopwatch
                drawCircle(color, w * 0.34f, Offset(w * 0.5f, h * 0.55f), style = s)
                drawLine(color, Offset(w * 0.38f, h * 0.14f), Offset(w * 0.62f, h * 0.14f), 2.2f, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.55f), Offset(w * 0.66f, h * 0.4f), 2.2f, StrokeCap.Round)
            }
            5 -> { // Bluetooth
                val p = Path().apply {
                    moveTo(w * 0.3f, h * 0.32f)
                    lineTo(w * 0.72f, h * 0.68f)
                    lineTo(w * 0.5f, h * 0.86f)
                    lineTo(w * 0.5f, h * 0.14f)
                    lineTo(w * 0.72f, h * 0.32f)
                    lineTo(w * 0.3f, h * 0.68f)
                }
                drawPath(p, color, style = s)
            }
            6 -> { // HUD mirror
                drawRoundRect(color, Offset(w * 0.12f, h * 0.24f), Size(w * 0.76f, h * 0.52f), CornerRadius(4f, 4f), style = s)
                drawLine(color, Offset(w * 0.28f, h * 0.5f), Offset(w * 0.72f, h * 0.5f), 2.2f, StrokeCap.Round)
            }
            else -> { // Settings gear
                drawCircle(color, w * 0.22f, Offset(w * 0.5f, h * 0.5f), style = s)
                for (i in 0 until 8) {
                    val a = i * PI / 4.0
                    val x1 = (w * 0.5f + cos(a) * w * 0.28f).toFloat()
                    val y1 = (h * 0.5f + sin(a) * h * 0.28f).toFloat()
                    val x2 = (w * 0.5f + cos(a) * w * 0.4f).toFloat()
                    val y2 = (h * 0.5f + sin(a) * h * 0.4f).toFloat()
                    drawLine(color, Offset(x1, y1), Offset(x2, y2), 2.4f, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
internal fun FullScreenDashboardScreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    actions: FerrumUiActions,
    onBackToMenu: () -> Unit,
    onEnterHud: () -> Unit,
    onRequestClearMil: () -> Unit,
    onRequestClearDtc: () -> Unit,
    onRequestResetMap: () -> Unit,
) {
    val _tick = telemetryTick.intValue
    val pages = state.dashboardPages.ifEmpty { defaultDashboardPages() }
    val corridaTabIdx = pages.size
    val mediaTabIdx = pages.size + 1
    val studioPages = state.studioPages
    val totalPages = pages.size + 2 + studioPages.size
    val initialPage = state.settings.lastDashboardPage.coerceIn(0, totalPages - 1)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { totalPages })
    val coroutineScope = rememberCoroutineScope()

    var editMode by remember { mutableStateOf(false) }
    var editingSlotIdx by remember { mutableStateOf<Int?>(null) }
    var topBarVisible by remember { mutableStateOf(true) }
    var lastBarInteraction by remember { mutableStateOf(0L) }

    LaunchedEffect(pagerState.settledPage, pages, studioPages) {
        if (pagerState.settledPage != state.settings.lastDashboardPage) {
            actions.onUpdateSettings(state.settings.copy(lastDashboardPage = pagerState.settledPage))
        }
        if (pagerState.settledPage >= pages.size && editMode) {
            editMode = false
        }
        val mask = when {
            pagerState.settledPage == corridaTabIdx -> ScannerPidPriority.maskForCorrida()
            pagerState.settledPage == mediaTabIdx -> ScannerPidPriority.maskForMedia()
            pagerState.settledPage >= mediaTabIdx + 1 -> {
                val spec = studioPages.getOrNull(pagerState.settledPage - (mediaTabIdx + 1))
                if (spec != null) ScannerPidPriority.maskForStudioSpec(spec) else ScannerPidPriority.DEFAULT_MASK
            }
            else -> ScannerPidPriority.maskForDashboardPage(pages[pagerState.settledPage.coerceIn(0, pages.lastIndex)])
        }
        actions.onUpdatePriorityPidMask(mask)
    }

    LaunchedEffect(topBarVisible, lastBarInteraction, editMode) {
        if (topBarVisible && !editMode) {
            delay(3_000L)
            topBarVisible = false
        }
    }

    val activePageIdx = pagerState.currentPage.coerceIn(0, totalPages - 1)
    val currentPage = pages[activePageIdx.coerceIn(0, pages.lastIndex)]

    editingSlotIdx?.let { slotIdx ->
        val currentSlot = currentPage.slots.getOrNull(slotIdx)
        if (currentSlot != null) {
            WidgetPickerDialog(
                initialSlot = currentSlot,
                onDismiss = { editingSlotIdx = null },
                onSave = { updated ->
                    val newSlots = currentPage.slots.toMutableList()
                    newSlots[slotIdx] = updated
                    val newPages = pages.toMutableList()
                    newPages[activePageIdx] = currentPage.copy(slots = newSlots)
                    actions.onUpdateDashboardPages(newPages)
                    editingSlotIdx = null
                },
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        // Full-screen swipeable HorizontalPager (customizable pages + Corrida + Mídia)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val pageTick = telemetryTick.intValue
            when {
                page == corridaTabIdx -> {
                    DriverFiveColumnDashboard(
                        economy = state.driverEconomy,
                        snapshot = snapshot,
                        settings = state.settings,
                        onAdjustRevenue = actions::onAdjustRevenue,
                        onAdjustFuelPrice = actions::onAdjustFuelPrice,
                        onSetRevenue = actions::onSetRevenue,
                        onSetFuelPrice = actions::onSetFuelPrice,
                        tick = pageTick,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                page == mediaTabIdx -> {
                    MediaDashboardPage(
                        state = state,
                        actions = actions,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                page >= mediaTabIdx + 1 -> {
                    val studioSpec = studioPages[page - (mediaTabIdx + 1)]
                    CustomDashboardRenderer(
                        spec = studioSpec,
                        snapshot = snapshot,
                        tick = pageTick,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> {
                    val pageCfg = pages[page]
                    val isMotorPage = pageCfg.title.equals("Motor", ignoreCase = true)
                    val slots = pageCfg.slots
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (r in 0 until 2) {
                                Row(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    for (c in 0 until 3) {
                                        val idx = r * 3 + c
                                        val widget = slots.getOrNull(idx)
                                        if (widget != null) {
                                            DashboardWidgetCard(
                                                widget = widget,
                                                snapshot = snapshot,
                                                settings = state.settings,
                                                editMode = editMode,
                                                tick = pageTick,
                                                onClick = { if (editMode) editingSlotIdx = idx },
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                            )
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        // MIL / Apagar erros / Reset controls ONLY on the "Motor" page
                        if (isMotorPage) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardSurface)
                                    .border(1.dp, CardHairline, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PillButton(
                                    label = if (snapshot.dtcCount > 0) "MIL (${snapshot.dtcCount})" else "MIL OK",
                                    bgColor = if (snapshot.dtcCount > 0) BadgeRedBg else CardElevated,
                                    textColor = if (snapshot.dtcCount > 0) AccentRed else AccentGreen,
                                    height = 28.dp,
                                    onClick = onRequestClearMil,
                                )
                                PillButton(
                                    label = "Apagar erros",
                                    bgColor = CardElevated,
                                    textColor = AccentAmber,
                                    height = 28.dp,
                                    onClick = onRequestClearDtc,
                                )
                                PillButton(
                                    label = "Reset",
                                    bgColor = CardElevated,
                                    textColor = TextMuted,
                                    height = 28.dp,
                                    onClick = onRequestResetMap,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Discreet tap-to-reveal handle when top bar is auto-hidden
        if (!topBarVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.35f)
                    .height(22.dp)
                    .clickable {
                        topBarVisible = true
                        lastBarInteraction = System.currentTimeMillis()
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .width(40.dp)
                        .height(3.dp)
                        .clip(FullPillShape)
                        .background(TextMuted.copy(alpha = 0.45f)),
                )
            }
        }

        // Auto-hiding overlay top bar (3s timeout)
        AnimatedVisibility(
            visible = topBarVisible,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardSurface.copy(alpha = 0.95f))
                    .border(1.dp, CardHairline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PillButton(
                    label = "← Menu",
                    bgColor = CardElevated,
                    textColor = TextPrimary,
                    height = 30.dp,
                    onClick = onBackToMenu,
                )
                Spacer(Modifier.width(6.dp))

                // Page switcher pills
                pages.forEachIndexed { idx, p ->
                    val active = idx == activePageIdx
                    Box(
                        modifier = Modifier
                            .clip(FullPillShape)
                            .background(if (active) AccentCyan else CardElevated)
                            .clickable {
                                lastBarInteraction = System.currentTimeMillis()
                                coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = p.title,
                            color = if (active) BgCanvas else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }

                // "Corrida" pill
                Box(
                    modifier = Modifier
                        .clip(FullPillShape)
                        .background(if (activePageIdx == corridaTabIdx) AccentCyan else CardElevated)
                        .clickable {
                            lastBarInteraction = System.currentTimeMillis()
                            coroutineScope.launch { pagerState.animateScrollToPage(corridaTabIdx) }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Corrida",
                        color = if (activePageIdx == corridaTabIdx) BgCanvas else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (activePageIdx == corridaTabIdx) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(4.dp))

                // "Mídia" pill
                Box(
                    modifier = Modifier
                        .clip(FullPillShape)
                        .background(if (activePageIdx == mediaTabIdx) AccentCyan else CardElevated)
                        .clickable {
                            lastBarInteraction = System.currentTimeMillis()
                            coroutineScope.launch { pagerState.animateScrollToPage(mediaTabIdx) }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Mídia",
                        color = if (activePageIdx == mediaTabIdx) BgCanvas else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (activePageIdx == mediaTabIdx) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }

                // Synced Ferrum Studio pages
                studioPages.forEachIndexed { sIdx, sp ->
                    val targetIdx = mediaTabIdx + 1 + sIdx
                    val active = activePageIdx == targetIdx
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(FullPillShape)
                            .background(if (active) AccentViolet else CardElevated)
                            .clickable {
                                lastBarInteraction = System.currentTimeMillis()
                                coroutineScope.launch { pagerState.animateScrollToPage(targetIdx) }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = sp.name,
                            color = if (active) BgCanvas else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                if (state.settings.showClockInDashboard) {
                    Text(
                        text = state.clockText,
                        style = SansTabular,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                }

                val isSimDash = snapshot.connState == TelemetrySnapshot.STATE_SIMULATOR
                val elmOkDash = snapshot.isElmConnected || isSimDash
                val ecuOkDash = snapshot.isEcuConnected || isSimDash
                val elmCol = if (elmOkDash) AccentGreen else TextMuted
                val ecuCol = when {
                    ecuOkDash -> AccentGreen
                    elmOkDash -> AccentAmber
                    else -> TextMuted
                }
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(elmCol))
                Spacer(Modifier.width(3.dp))
                Text("ELM", color = elmCol, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(ecuCol))
                Spacer(Modifier.width(3.dp))
                Text(if (ecuOkDash) "ECU" else if (elmOkDash) "ECU..." else "ECU", color = ecuCol, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))

                if (activePageIdx < pages.size) {
                    PillButton(
                        label = if (editMode) "Concluir" else "Editar",
                        bgColor = if (editMode) AccentAmber else CardElevated,
                        textColor = if (editMode) BgCanvas else TextSecondary,
                        height = 28.dp,
                        onClick = {
                            editMode = !editMode
                            lastBarInteraction = System.currentTimeMillis()
                        },
                    )
                    Spacer(Modifier.width(5.dp))
                }
                PillButton(
                    label = "HUD",
                    bgColor = CardElevated,
                    textColor = AccentCyan,
                    height = 28.dp,
                    onClick = onEnterHud,
                )
            }
        }
    }
}

@Composable
private fun DashboardWidgetCard(
    widget: DashboardWidgetSlot,
    snapshot: TelemetrySnapshot,
    settings: AppSettings,
    editMode: Boolean,
    @Suppress("UNUSED_PARAMETER") tick: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fm = UnitConverter.formatMetricValue(widget.metric, snapshot, settings)
    val accent = if (fm.isAvailable) metricAccentColor(widget.metric.accentTag) else AccentRed
    val norm = if (fm.isAvailable) {
        ((fm.rawNumeric - fm.minVal) / (fm.maxVal - fm.minVal).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .clip(CardShape)
            .background(CardSurface)
            .border(
                width = if (editMode) 1.5.dp else 1.dp,
                color = if (editMode) AccentAmber else CardHairline,
                shape = CardShape,
            )
            .clickable(enabled = editMode, onClick = onClick)
            .padding(12.dp),
    ) {
        if (editMode) {
            Text(
                text = "TROCAR",
                color = AccentAmber,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        when (widget.style) {
            WidgetStyle.GAUGE_ARC -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(widget.metric.label, color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    TopSemiCircleGauge(
                        progress = norm,
                        accent = accent,
                        valueText = fm.valueText,
                        unit = fm.unit,
                        valueFontSize = 30.sp,
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
            WidgetStyle.DIGITAL_BIG -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(widget.metric.label, color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = fm.valueText,
                        style = SansTabular,
                        color = accent,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(fm.unit, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            WidgetStyle.BAR_LINEAR -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(widget.metric.label, color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = fm.valueText,
                            style = SansTabular,
                            color = accent,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(fm.unit, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(FullPillShape)
                            .background(TrackDark),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(norm)
                                .fillMaxHeight()
                                .clip(FullPillShape)
                                .background(accent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetPickerDialog(
    initialSlot: DashboardWidgetSlot,
    onDismiss: () -> Unit,
    onSave: (DashboardWidgetSlot) -> Unit,
) {
    var selectedMetric by remember { mutableStateOf(initialSlot.metric) }
    var selectedStyle by remember { mutableStateOf(initialSlot.style) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardElevated,
        shape = CardShape,
        title = { Text("Configurar mostrador", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Estilo visual", color = TextMuted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WidgetStyle.values().forEach { st ->
                        val active = st == selectedStyle
                        Box(
                            modifier = Modifier
                                .clip(FullPillShape)
                                .background(if (active) AccentCyan else CardSurface)
                                .clickable { selectedStyle = st }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(st.label, color = if (active) BgCanvas else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Sensor / Métrica", color = TextMuted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                val rows = DashboardMetricId.values().toList().chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            pair.forEach { m ->
                                val active = m == selectedMetric
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) AccentCyan.copy(alpha = 0.2f) else CardSurface)
                                        .border(1.dp, if (active) AccentCyan else CardHairline, RoundedCornerShape(8.dp))
                                        .clickable { selectedMetric = m }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                ) {
                                    Text(m.label, color = if (active) AccentCyan else TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PillButton("Salvar", AccentCyan, BgCanvas, height = 34.dp, onClick = { onSave(DashboardWidgetSlot(selectedMetric, selectedStyle)) })
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = TextMuted) }
        },
    )
}

@Composable
internal fun AllSensorsScreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    onScanAll: () -> Unit = {},
) {
    val _tick = telemetryTick.intValue
    LaunchedEffect(Unit) {
        onScanAll()
    }
    val allMetrics = DashboardMetricId.values().toList()
    val formatted = allMetrics.map { it to UnitConverter.formatMetricValue(it, snapshot, state.settings) }
    val activeCount = formatted.count { it.second.isAvailable }
    val naCount = formatted.size - activeCount
    val rows = formatted.chunked(4)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Ativos: $activeCount/${formatted.size} • Sem resposta (N/A): $naCount",
                color = if (naCount > 0) AccentAmber else AccentGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            PillButton("Re-escanear", AccentCyan, BgCanvas, height = 30.dp, onClick = onScanAll)
        }
        rows.forEach { group ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { (m, fm) ->
                    val accent = if (fm.isAvailable) metricAccentColor(m.accentTag) else AccentRed
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CardShape)
                            .background(CardSurface)
                            .border(1.dp, if (fm.isAvailable) CardHairline else AccentRed.copy(alpha = 0.45f), CardShape)
                            .padding(12.dp),
                    ) {
                        Text(m.label, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(fm.valueText, style = SansTabular, color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(if (fm.isAvailable) fm.unit else "sem resposta", color = if (fm.isAvailable) TextSecondary else AccentRed.copy(alpha = 0.8f), fontSize = 10.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Taxa: ${"%.1f".format(Locale.US, snapshot.txHzX10 / 10f)} Hz • Amostras: ${snapshot.samplesLogged} • Protocolo: ${snapshot.protocolCode}",
            color = TextMuted,
            fontSize = 11.sp,
        )
    }
}

@Composable
internal fun AccelerationTestScreen(
    state: FerrumUiState,
    snapshot: TelemetrySnapshot,
    telemetryTick: IntState,
    onReset: () -> Unit,
) {
    val _tick = telemetryTick.intValue
    val speed = UnitConverter.convertSpeed(snapshot.speedKmh, state.settings.speedUnit)
    val peak = UnitConverter.convertSpeed(state.maxSpeedKmh, state.settings.speedUnit)

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1.2f)
                .fillMaxHeight()
                .clip(CardShape)
                .background(CardSurface)
                .border(1.dp, CardHairline, CardShape)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Velocidade Atual", color = TextMuted, fontSize = 13.sp)
            Text("%.0f".format(Locale.US, speed), style = SansTabular, color = AccentCyan, fontSize = 72.sp, fontWeight = FontWeight.Bold)
            Text(state.settings.speedUnit, color = TextSecondary, fontSize = 18.sp)
            Spacer(Modifier.height(14.dp))
            PillButton("Resetar Tempos", CardElevated, AccentAmber, height = 36.dp, onClick = onReset)
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AccelMetricTile("0–100 km/h", if (snapshot.accel0To100S > 0.1f) "%.2f s".format(Locale.US, snapshot.accel0To100S) else "—", AccentGreen, Modifier.weight(1f))
            AccelMetricTile("0–60 mph", if (snapshot.accel0To60MphS > 0.1f) "%.2f s".format(Locale.US, snapshot.accel0To60MphS) else "—", AccentAmber, Modifier.weight(1f))
            AccelMetricTile("Velocidade Máxima", "%.0f %s".format(Locale.US, peak, state.settings.speedUnit), AccentPink, Modifier.weight(1f))
        }
    }
}

@Composable
private fun AccelMetricTile(label: String, value: String, accent: Color, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = TextSecondary, fontSize = 14.sp)
        Text(value, style = SansTabular, color = accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun CategorizedSettingsScreen(
    state: FerrumUiState,
    actions: FerrumUiActions,
    onRequestResetMap: () -> Unit,
) {
    var category by remember { mutableStateOf(SettingsCategory.ROOT) }
    val s = state.settings

    Column(modifier = Modifier.fillMaxSize()) {
        if (category != SettingsCategory.ROOT) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                PillButton("← Configurações", CardElevated, TextPrimary, height = 32.dp) { category = SettingsCategory.ROOT }
                Spacer(Modifier.width(12.dp))
                Text(category.title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (category) {
                SettingsCategory.ROOT -> {
                    val items = listOf(
                        Triple(SettingsCategory.CONNECTION, "Auto-conexão: ${if (s.autoConnectOnLaunch) "Sim" else "Não"} • Protocolo: ${s.protocolPreference}", AccentCyan),
                        Triple(SettingsCategory.MY_CAR, "${"%.3f".format(Locale.US, s.displacementL)} L • VE ${s.volumetricEfficiencyPct}% • Tanque ${s.tankCapacityL.toInt()} L", AccentGreen),
                        Triple(SettingsCategory.DASHBOARD, "Relógio: ${if (s.showClockInDashboard) "On" else "Off"} • Multimídia: ${if (s.showMediaBarInDashboard) "On" else "Off"}", AccentBlue),
                        Triple(SettingsCategory.UNITS, "${s.speedUnit} • ${s.tempUnit} • ${s.pressureUnit} • ${s.fuelUnit}", AccentAmber),
                        Triple(SettingsCategory.FUEL, "${s.fuelMethod} • Correção ${s.fuelCorrectionPct}% • DFCO ${if (s.dfcoEnabled) "On" else "Off"}", AccentPink),
                        Triple(SettingsCategory.CLOUD_BRC, "Sync BRC: ${if (s.autoSyncCarScannerBrc) "Ativo" else "Pausado"} • ${state.brcFilesSynced}/${state.brcFilesTotal}", AccentViolet),
                        Triple(SettingsCategory.SENSORS, "Perfil ativo: ${state.selectedProfileSlug}", AccentGreen),
                    )
                    items.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { (cat, desc, accent) ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CardShape)
                                        .background(CardSurface)
                                        .border(1.dp, CardHairline, CardShape)
                                        .clickable { category = cat }
                                        .padding(14.dp),
                                ) {
                                    Text(cat.title, color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    Text(desc, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                SettingsCategory.CONNECTION -> {
                    SettingsToggleRow("Iniciar app no boot", "Inicia o serviço em segundo plano ao ligar a central", s.autoStartOnBoot) {
                        actions.onUpdateSettings(s.copy(autoStartOnBoot = it))
                    }
                    SettingsToggleRow("Abrir Dashboard em Mídia ao iniciar", "Entra direto na tela cheia na aba de Mídia", s.autoOpenMediaDashboardOnLaunch) {
                        actions.onUpdateSettings(s.copy(autoOpenMediaDashboardOnLaunch = it))
                    }
                    SettingsToggleRow("Conectar automaticamente ao abrir", "Conecta ao último scanner OBD pareado", s.autoConnectOnLaunch) {
                        actions.onUpdateSettings(s.copy(autoConnectOnLaunch = it))
                    }
                    SettingsToggleRow("Abrir Dashboard ao conectar", "Entra em tela cheia automaticamente", s.autoOpenDashboardOnConnect) {
                        actions.onUpdateSettings(s.copy(autoOpenDashboardOnConnect = it))
                    }
                    SettingsToggleRow("Manter tela sempre ligada", "Evita bloqueio durante a condução", s.keepScreenOn) {
                        actions.onUpdateSettings(s.copy(keepScreenOn = it))
                    }
                    SettingsToggleRow("Response Count adaptativo (010C1)", "Acelera leitura em clones ELM327 compatíveis", s.adaptiveResponseCount) {
                        actions.onUpdateSettings(s.copy(adaptiveResponseCount = it))
                    }
                    SettingsChoiceRow("Protocolo preferencial", listOf("AUTO", "CAN_11_500", "KWP_FAST"), s.protocolPreference) {
                        actions.onUpdateSettings(s.copy(protocolPreference = it))
                    }
                    // Battery optimization exemption row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .background(CardSurface)
                            .border(1.dp, CardHairline, CardShape)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Economia de bateria", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (state.batteryOptIgnored) "Isento — serviço sempre ativo" else "Restrito — pode entrar em sleep",
                                color = if (state.batteryOptIgnored) AccentGreen else AccentAmber,
                                fontSize = 11.sp,
                            )
                        }
                        if (!state.batteryOptIgnored) {
                            PillButton("Desativar", AccentAmber, BgCanvas, height = 32.dp, onClick = actions::onRequestBatteryOptimizationExemption)
                        }
                    }
                    // Embedded WireGuard VPN section
                    val wg = state.wgState
                    var wgDraft by remember(wg.configText) { mutableStateOf(wg.configText) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .background(CardSurface)
                            .border(1.dp, if (wg.connected) AccentGreen else CardHairline, CardShape)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("VPN WireGuard (Acesso ADB remoto)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(wg.statusText, color = if (wg.connected) AccentGreen else TextMuted, fontSize = 11.sp)
                            }
                            PillButton(
                                label = if (wg.connected) "Desconectar" else if (wg.connecting) "..." else "Conectar VPN",
                                bgColor = if (wg.connected) BadgeRedBg else AccentGreen,
                                textColor = if (wg.connected) AccentRed else BgCanvas,
                                height = 32.dp,
                                onClick = actions::onToggleWireGuard,
                            )
                        }
                        SettingsToggleRow("Auto-conectar VPN no boot", "Mantém o túnel WireGuard ativo após reiniciar", wg.autoConnect) {
                            actions.onToggleWireGuardAutoConnect(it)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .clip(InputShape)
                                .background(CardElevated)
                                .border(1.dp, CardHairline, InputShape)
                                .padding(8.dp),
                        ) {
                            BasicTextField(
                                value = wgDraft,
                                onValueChange = { wgDraft = it },
                                textStyle = SansTabular.copy(color = TextPrimary, fontSize = 11.sp),
                                cursorBrush = SolidColor(AccentCyan),
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Salvar .conf", AccentCyan, BgCanvas, height = 32.dp) {
                                actions.onSaveWireGuardConfig(wgDraft)
                            }
                            PillButton("Sync Studio", CardElevated, TextPrimary, height = 32.dp, onClick = actions::onSyncStudioDashboards)
                        }
                    }
                }

                SettingsCategory.MY_CAR -> {
                    SettingsStepperRow("Cilindrada (L)", "%.3f".format(Locale.US, s.displacementL), {
                        actions.onUpdateSettings(s.copy(displacementL = (s.displacementL - 0.1f).coerceAtLeast(0.6f)))
                    }, {
                        actions.onUpdateSettings(s.copy(displacementL = (s.displacementL + 0.1f).coerceAtMost(6.0f)))
                    })
                    SettingsStepperRow("Eficiência Volumétrica (VE %)", "${s.volumetricEfficiencyPct}%", {
                        actions.onUpdateSettings(s.copy(volumetricEfficiencyPct = (s.volumetricEfficiencyPct - 1).coerceAtLeast(50)))
                    }, {
                        actions.onUpdateSettings(s.copy(volumetricEfficiencyPct = (s.volumetricEfficiencyPct + 1).coerceAtMost(110)))
                    })
                    SettingsStepperRow("Capacidade do Tanque (L)", "${s.tankCapacityL.toInt()} L", {
                        actions.onUpdateSettings(s.copy(tankCapacityL = (s.tankCapacityL - 1f).coerceAtLeast(20f)))
                    }, {
                        actions.onUpdateSettings(s.copy(tankCapacityL = (s.tankCapacityL + 1f).coerceAtMost(150f)))
                    })
                    SettingsToggleRow(
                        "Zerar RPM abaixo de 300",
                        "Trata leitura ~250 RPM da ECU com motor desligado como 0",
                        s.zeroRpmBelow300,
                    ) {
                        actions.onUpdateSettings(s.copy(zeroRpmBelow300 = it))
                    }
                }

                SettingsCategory.DASHBOARD -> {
                    SettingsToggleRow("Mostrar relógio no Dashboard", "Exibe hora digital no topo", s.showClockInDashboard) {
                        actions.onUpdateSettings(s.copy(showClockInDashboard = it))
                    }
                    SettingsToggleRow("Barra multimídia no Dashboard", "Botões Anterior / Play / Próxima", s.showMediaBarInDashboard) {
                        actions.onUpdateSettings(s.copy(showMediaBarInDashboard = it))
                    }
                    SettingsToggleRow("Atalhos rápidos MIL / Erros", "Botões para apagar luz e erros na tela cheia", s.showQuickDtcInDashboard) {
                        actions.onUpdateSettings(s.copy(showQuickDtcInDashboard = it))
                    }
                    PillButton("Restaurar páginas padrão do Dashboard", CardElevated, AccentAmber, height = 36.dp) {
                        actions.onUpdateDashboardPages(defaultDashboardPages())
                    }
                }

                SettingsCategory.UNITS -> {
                    SettingsChoiceRow("Velocidade", listOf("km/h", "mph"), s.speedUnit) { actions.onUpdateSettings(s.copy(speedUnit = it)) }
                    SettingsChoiceRow("Temperatura", listOf("°C", "°F"), s.tempUnit) { actions.onUpdateSettings(s.copy(tempUnit = it)) }
                    SettingsChoiceRow("Pressão (MAP)", listOf("kPa", "bar", "psi"), s.pressureUnit) { actions.onUpdateSettings(s.copy(pressureUnit = it)) }
                    SettingsChoiceRow("Consumo", listOf("km/L", "L/100km"), s.fuelUnit) { actions.onUpdateSettings(s.copy(fuelUnit = it)) }
                    SettingsChoiceRow("Distância", listOf("km", "mi"), s.distanceUnit) { actions.onUpdateSettings(s.copy(distanceUnit = it)) }
                }

                SettingsCategory.FUEL -> {
                    SettingsChoiceRow("Método de cálculo", listOf("AUTO_MAF_SD", "SPEED_DENSITY"), s.fuelMethod) {
                        actions.onUpdateSettings(s.copy(fuelMethod = it))
                    }
                    SettingsStepperRow("Correção de consumo (%)", "${s.fuelCorrectionPct}%", {
                        actions.onUpdateSettings(s.copy(fuelCorrectionPct = (s.fuelCorrectionPct - 1).coerceAtLeast(-30)))
                    }, {
                        actions.onUpdateSettings(s.copy(fuelCorrectionPct = (s.fuelCorrectionPct + 1).coerceAtMost(30)))
                    })
                    SettingsToggleRow("Detectar DFCO (cut-off)", "Zera consumo em desaceleração engrenada", s.dfcoEnabled) {
                        actions.onUpdateSettings(s.copy(dfcoEnabled = it))
                    }
                }

                SettingsCategory.CLOUD_BRC -> {
                    SettingsToggleRow("Enviar relatórios ao servidor", "Fila SQLite offline + envio automático", state.cloudUploadEnabled) {
                        actions.onToggleCloudUpload(it)
                    }
                    SettingsToggleRow("Rastreamento GPS contínuo em 2º plano", "Envia localização a cada 10s mesmo sem OBD ou com app fechado", s.continuousGpsTracking) {
                        actions.onUpdateSettings(s.copy(continuousGpsTracking = it))
                    }
                    SettingsToggleRow("Sincronizar .BRC do Car Scanner", "Lê relatórios antigos (root fallback) e envia", s.autoSyncCarScannerBrc) {
                        actions.onUpdateSettings(s.copy(autoSyncCarScannerBrc = it))
                    }
                    SettingsToggleRow("Gravar .BRC local", "Salva cópia binária compatível com Car Scanner", state.brcRecordingEnabled) {
                        actions.onToggleBrcRecording(it)
                    }
                    CleanInputField(state.serverUrl, actions::onUpdateServerUrl, "https://node0.jerffmar.com")
                    CleanInputField(state.email, actions::onUpdateEmail, "Email")
                    CleanInputField(state.deviceId, actions::onUpdateDeviceId, "Device ID")
                    PillButton("Sincronizar fila offline agora", AccentCyan, BgCanvas, height = 36.dp, onClick = actions::onSyncOfflineNow)
                    PillButton("Verificar atualização agora", CardElevated, AccentGreen, height = 36.dp, onClick = actions::onCheckUpdateNow)
                }

                SettingsCategory.SENSORS -> {
                    Text("Perfil de veículo", color = TextMuted, fontSize = 11.sp)
                    state.profiles.forEach { p ->
                        val active = p.slug == state.selectedProfileSlug
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) AccentCyan.copy(alpha = 0.16f) else CardSurface)
                                .border(1.dp, if (active) AccentCyan else CardHairline, RoundedCornerShape(10.dp))
                                .clickable { actions.onSelectProfile(p.slug) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.displayName, color = if (active) AccentCyan else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(p.slug, color = TextMuted, fontSize = 10.sp)
                            }
                            if (active) Text("ATIVO", color = AccentCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    PillButton("Resetar mapa para padrão", BadgeRedBg, AccentRed, height = 36.dp, onClick = onRequestResetMap)
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentCyan),
        )
    }
}

@Composable
private fun SettingsChoiceRow(title: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { opt ->
                val active = opt == selected
                Box(
                    modifier = Modifier
                        .clip(FullPillShape)
                        .background(if (active) AccentCyan else CardElevated)
                        .clickable { onSelect(opt) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(opt, color = if (active) BgCanvas else TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SettingsStepperRow(title: String, valueText: String, onDec: () -> Unit, onInc: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(CardSurface)
            .border(1.dp, CardHairline, CardShape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("−", CardElevated, TextPrimary, height = 32.dp, onClick = onDec)
            Text(valueText, style = SansTabular, color = AccentCyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            PillButton("+", CardElevated, TextPrimary, height = 32.dp, onClick = onInc)
        }
    }
}
