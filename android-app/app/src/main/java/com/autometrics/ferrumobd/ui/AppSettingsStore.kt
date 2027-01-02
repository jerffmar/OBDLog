package com.autometrics.ferrumobd.ui

import android.content.Context
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import java.util.Locale

data class AppSettings(
    // Conexão & Adaptador
    val autoConnectOnLaunch: Boolean = true,
    val autoOpenDashboardOnConnect: Boolean = false,
    val autoStartOnBoot: Boolean = true,
    val autoOpenMediaDashboardOnLaunch: Boolean = true,
    val protocolPreference: String = "AUTO", // AUTO, CAN_11_500, KWP_FAST
    val adaptiveResponseCount: Boolean = true,
    val keepScreenOn: Boolean = true,
    // Meu Carro (padrão Sandero D4D 1.0 16V Hi-Flex)
    val displacementL: Float = 0.999f,
    val volumetricEfficiencyPct: Int = 67,
    val tankCapacityL: Float = 50f,
    val fuelPricePerL: Float = 5.99f,
    val zeroRpmBelow300: Boolean = true,
    // Unidades
    val speedUnit: String = "km/h",      // km/h, mph
    val tempUnit: String = "°C",           // °C, °F
    val pressureUnit: String = "kPa",      // kPa, bar, psi
    val fuelUnit: String = "km/L",         // km/L, L/100km
    val distanceUnit: String = "km",       // km, mi
    // Dashboard
    val showClockInDashboard: Boolean = true,
    val showMediaBarInDashboard: Boolean = true,
    val showQuickDtcInDashboard: Boolean = true,
    val lastDashboardPage: Int = 0,
    // Consumo de Combustível
    val fuelMethod: String = "AUTO_MAF_SD", // AUTO_MAF_SD, SPEED_DENSITY
    val fuelCorrectionPct: Int = 0,
    val dfcoEnabled: Boolean = true,
    // Gravação & Nuvem
    val autoSyncCarScannerBrc: Boolean = true,
    val continuousGpsTracking: Boolean = true,
)

enum class DashboardMetricId(
    val label: String,
    val minVal: Float,
    val maxVal: Float,
    val accentTag: String,
) {
    RPM("RPM", 0f, 7000f, "CYAN"),
    SPEED("Velocidade", 0f, 200f, "AMBER"),
    MAP("MAP", 0f, 120f, "PINK"),
    COOLANT("Água", 40f, 120f, "GREEN"),
    INSTANT_FUEL("Consumo Inst.", 0f, 30f, "CYAN"),
    AVG_FUEL("Consumo Médio", 0f, 30f, "GREEN"),
    FUEL_RATE_LPH("Vazão Comb.", 0f, 20f, "AMBER"),
    TRIP_DIST("Distância", 0f, 500f, "BLUE"),
    ENGINE_TIME("Tempo Motor", 0f, 3600f, "VIOLET"),
    BATTERY("Bateria", 10f, 16f, "AMBER"),
    IAT("Temp. Admissão", 0f, 80f, "BLUE"),
    TPS("Borboleta (TPS)", 0f, 100f, "VIOLET"),
    ETHANOL("Etanol Est.", 0f, 100f, "GREEN"),
    STFT("STFT Curto", -25f, 25f, "CYAN"),
    LTFT("LTFT Longo", -25f, 25f, "GREEN"),
    TIMING_ADV("Avanço Ign.", -10f, 45f, "PINK"),
}

enum class WidgetStyle(val label: String) {
    GAUGE_ARC("Ponteiro"),
    DIGITAL_BIG("Digital"),
    BAR_LINEAR("Barra"),
}

data class DashboardWidgetSlot(
    val metric: DashboardMetricId,
    val style: WidgetStyle,
)

data class DashboardPageConfig(
    val title: String,
    val slots: List<DashboardWidgetSlot>,
)

fun defaultDashboardPages(): List<DashboardPageConfig> = listOf(
    DashboardPageConfig(
        title = "Condução",
        slots = listOf(
            DashboardWidgetSlot(DashboardMetricId.RPM, WidgetStyle.GAUGE_ARC),
            DashboardWidgetSlot(DashboardMetricId.SPEED, WidgetStyle.GAUGE_ARC),
            DashboardWidgetSlot(DashboardMetricId.COOLANT, WidgetStyle.GAUGE_ARC),
            DashboardWidgetSlot(DashboardMetricId.INSTANT_FUEL, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.BATTERY, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.TPS, WidgetStyle.BAR_LINEAR),
        ),
    ),
    DashboardPageConfig(
        title = "Consumo",
        slots = listOf(
            DashboardWidgetSlot(DashboardMetricId.INSTANT_FUEL, WidgetStyle.GAUGE_ARC),
            DashboardWidgetSlot(DashboardMetricId.AVG_FUEL, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.FUEL_RATE_LPH, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.ETHANOL, WidgetStyle.BAR_LINEAR),
            DashboardWidgetSlot(DashboardMetricId.TRIP_DIST, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.ENGINE_TIME, WidgetStyle.DIGITAL_BIG),
        ),
    ),
    DashboardPageConfig(
        title = "Motor",
        slots = listOf(
            DashboardWidgetSlot(DashboardMetricId.MAP, WidgetStyle.GAUGE_ARC),
            DashboardWidgetSlot(DashboardMetricId.IAT, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.TIMING_ADV, WidgetStyle.DIGITAL_BIG),
            DashboardWidgetSlot(DashboardMetricId.STFT, WidgetStyle.BAR_LINEAR),
            DashboardWidgetSlot(DashboardMetricId.LTFT, WidgetStyle.BAR_LINEAR),
            DashboardWidgetSlot(DashboardMetricId.COOLANT, WidgetStyle.DIGITAL_BIG),
        ),
    ),
)

object DashboardPagesCodec {
    fun encode(pages: List<DashboardPageConfig>): String {
        return pages.joinToString("\n") { page ->
            val safeTitle = page.title.replace("|", " ").replace(";", " ").replace("\n", " ").trim()
            val slotText = page.slots.joinToString(";") { "${it.metric.name}:${it.style.name}" }
            "$safeTitle|$slotText"
        }
    }

    fun decode(raw: String?): List<DashboardPageConfig> {
        if (raw.isNullOrBlank()) return defaultDashboardPages()
        val parsed = raw.lines().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val rawTitle = parts[0].trim().ifEmpty { "Página" }
            val title = when (rawTitle) {
                "Economia & Flex" -> "Consumo"
                "Motor & Injeção" -> "Motor"
                else -> rawTitle
            }
            val slots = parts[1].split(";").mapNotNull { token ->
                val kv = token.split(":", limit = 2)
                if (kv.size != 2) return@mapNotNull null
                val metric = runCatching { DashboardMetricId.valueOf(kv[0].trim()) }.getOrNull() ?: return@mapNotNull null
                val style = runCatching { WidgetStyle.valueOf(kv[1].trim()) }.getOrNull() ?: return@mapNotNull null
                DashboardWidgetSlot(metric, style)
            }
            if (slots.isEmpty()) null else DashboardPageConfig(title, slots.take(6))
        }
        return if (parsed.isEmpty()) defaultDashboardPages() else parsed
    }
}

data class FormattedMetric(
    val valueText: String,
    val unit: String,
    val rawNumeric: Float,
    val minVal: Float,
    val maxVal: Float,
    val isAvailable: Boolean = true,
)

object UnitConverter {
    fun convertSpeed(kmh: Float, unit: String): Float =
        if (unit == "mph") kmh * 0.621371f else kmh

    fun convertTemp(c: Float, unit: String): Float =
        if (unit == "°F") c * 9f / 5f + 32f else c

    fun convertPressure(kpa: Float, unit: String): Float = when (unit) {
        "bar" -> kpa / 100f
        "psi" -> kpa * 0.145038f
        else -> kpa
    }

    fun convertFuelEconomy(kml: Float, unit: String): Float {
        if (unit == "L/100km") {
            return if (kml > 0.1f) (100f / kml).coerceAtMost(99.9f) else 0f
        }
        return kml
    }

    fun convertDistance(km: Float, unit: String): Float =
        if (unit == "mi") km * 0.621371f else km

    fun formatMetricValue(
        metric: DashboardMetricId,
        snapshot: TelemetrySnapshot,
        settings: AppSettings,
    ): FormattedMetric {
        val rawCheck = when (metric) {
            DashboardMetricId.RPM -> snapshot.rpm
            DashboardMetricId.SPEED -> snapshot.speedKmh
            DashboardMetricId.MAP -> snapshot.mapKpa
            DashboardMetricId.COOLANT -> snapshot.coolantC
            DashboardMetricId.INSTANT_FUEL -> snapshot.instantKml
            DashboardMetricId.AVG_FUEL -> snapshot.avgTripKml
            DashboardMetricId.FUEL_RATE_LPH -> snapshot.fuelRateLph
            DashboardMetricId.TRIP_DIST -> snapshot.tripDistKm
            DashboardMetricId.ENGINE_TIME -> snapshot.engineRunTimeS
            DashboardMetricId.BATTERY -> snapshot.batteryVolts
            DashboardMetricId.IAT -> snapshot.iatC
            DashboardMetricId.TPS -> snapshot.tpsPct
            DashboardMetricId.ETHANOL -> snapshot.ethanolPct
            DashboardMetricId.STFT -> snapshot.stftPct
            DashboardMetricId.LTFT -> snapshot.ltftPct
            DashboardMetricId.TIMING_ADV -> snapshot.timingAdvDeg
        }
        if (!rawCheck.isFinite()) {
            return FormattedMetric(
                valueText = "N/A",
                unit = "",
                rawNumeric = Float.NaN,
                minVal = metric.minVal,
                maxVal = metric.maxVal,
                isAvailable = false,
            )
        }
        val corr = 1f + (settings.fuelCorrectionPct / 100f)
        return when (metric) {
            DashboardMetricId.RPM -> {
                val effectiveRpm = if (settings.zeroRpmBelow300 && snapshot.rpm < 300f) {
                    0f
                } else {
                    snapshot.rpm.coerceAtLeast(0f)
                }
                FormattedMetric(
                    valueText = "%.0f".format(Locale.US, effectiveRpm),
                    unit = "rpm",
                    rawNumeric = effectiveRpm,
                    minVal = 0f,
                    maxVal = 7000f,
                )
            }
            DashboardMetricId.SPEED -> {
                val v = convertSpeed(snapshot.speedKmh, settings.speedUnit)
                FormattedMetric(
                    valueText = "%.0f".format(Locale.US, v.coerceAtLeast(0f)),
                    unit = settings.speedUnit,
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = if (settings.speedUnit == "mph") 130f else 200f,
                )
            }
            DashboardMetricId.MAP -> {
                val v = convertPressure(snapshot.mapKpa, settings.pressureUnit)
                val dec = if (settings.pressureUnit == "bar") "%.2f" else "%.0f"
                FormattedMetric(
                    valueText = dec.format(Locale.US, v),
                    unit = settings.pressureUnit,
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = convertPressure(120f, settings.pressureUnit),
                )
            }
            DashboardMetricId.COOLANT -> {
                val v = convertTemp(snapshot.coolantC, settings.tempUnit)
                FormattedMetric(
                    valueText = "%.0f".format(Locale.US, v),
                    unit = settings.tempUnit,
                    rawNumeric = v,
                    minVal = convertTemp(40f, settings.tempUnit),
                    maxVal = convertTemp(120f, settings.tempUnit),
                )
            }
            DashboardMetricId.INSTANT_FUEL -> {
                val baseKml = if (settings.dfcoEnabled && snapshot.isDfco) 99.9f else snapshot.instantKml * corr
                val v = convertFuelEconomy(baseKml, settings.fuelUnit)
                FormattedMetric(
                    valueText = if (settings.dfcoEnabled && snapshot.isDfco && settings.fuelUnit == "km/L") "DFCO" else "%.1f".format(Locale.US, v),
                    unit = settings.fuelUnit,
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = 30f,
                )
            }
            DashboardMetricId.AVG_FUEL -> {
                val v = convertFuelEconomy(snapshot.avgTripKml * corr, settings.fuelUnit)
                FormattedMetric(
                    valueText = "%.1f".format(Locale.US, v),
                    unit = settings.fuelUnit,
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = 30f,
                )
            }
            DashboardMetricId.FUEL_RATE_LPH -> {
                val v = if (settings.dfcoEnabled && snapshot.isDfco) 0f else snapshot.fuelRateLph / corr.coerceAtLeast(0.5f)
                FormattedMetric(
                    valueText = "%.1f".format(Locale.US, v),
                    unit = "L/h",
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = 20f,
                )
            }
            DashboardMetricId.TRIP_DIST -> {
                val v = convertDistance(snapshot.tripDistKm, settings.distanceUnit)
                FormattedMetric(
                    valueText = "%.1f".format(Locale.US, v),
                    unit = settings.distanceUnit,
                    rawNumeric = v,
                    minVal = 0f,
                    maxVal = 500f,
                )
            }
            DashboardMetricId.ENGINE_TIME -> {
                val totalSec = snapshot.engineRunTimeS.toLong().coerceAtLeast(0L)
                val h = totalSec / 3600L
                val m = (totalSec % 3600L) / 60L
                val s = totalSec % 60L
                val txt = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
                FormattedMetric(
                    valueText = txt,
                    unit = "h:m",
                    rawNumeric = totalSec.toFloat(),
                    minVal = 0f,
                    maxVal = 3600f,
                )
            }
            DashboardMetricId.BATTERY -> FormattedMetric(
                valueText = "%.1f".format(Locale.US, snapshot.batteryVolts),
                unit = "V",
                rawNumeric = snapshot.batteryVolts,
                minVal = 10f,
                maxVal = 16f,
            )
            DashboardMetricId.IAT -> {
                val v = convertTemp(snapshot.iatC, settings.tempUnit)
                FormattedMetric(
                    valueText = "%.0f".format(Locale.US, v),
                    unit = settings.tempUnit,
                    rawNumeric = v,
                    minVal = convertTemp(0f, settings.tempUnit),
                    maxVal = convertTemp(80f, settings.tempUnit),
                )
            }
            DashboardMetricId.TPS -> FormattedMetric(
                valueText = "%.0f".format(Locale.US, snapshot.tpsPct),
                unit = "%",
                rawNumeric = snapshot.tpsPct,
                minVal = 0f,
                maxVal = 100f,
            )
            DashboardMetricId.ETHANOL -> FormattedMetric(
                valueText = "%.0f".format(Locale.US, snapshot.ethanolPct),
                unit = "%",
                rawNumeric = snapshot.ethanolPct,
                minVal = 0f,
                maxVal = 100f,
            )
            DashboardMetricId.STFT -> FormattedMetric(
                valueText = "%+.1f".format(Locale.US, snapshot.stftPct),
                unit = "%",
                rawNumeric = snapshot.stftPct,
                minVal = -25f,
                maxVal = 25f,
            )
            DashboardMetricId.LTFT -> FormattedMetric(
                valueText = "%+.1f".format(Locale.US, snapshot.ltftPct),
                unit = "%",
                rawNumeric = snapshot.ltftPct,
                minVal = -25f,
                maxVal = 25f,
            )
            DashboardMetricId.TIMING_ADV -> FormattedMetric(
                valueText = "%.1f".format(Locale.US, snapshot.timingAdvDeg),
                unit = "°",
                rawNumeric = snapshot.timingAdvDeg,
                minVal = -10f,
                maxVal = 45f,
            )
        }
    }
}

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings = AppSettings(
        autoConnectOnLaunch = prefs.getBoolean("auto_connect", true),
        autoOpenDashboardOnConnect = prefs.getBoolean("auto_open_dash", false),
        autoStartOnBoot = prefs.getBoolean("auto_start_boot", true),
        autoOpenMediaDashboardOnLaunch = prefs.getBoolean("auto_open_media_dash", true),
        protocolPreference = prefs.getString("protocol_pref", "AUTO") ?: "AUTO",
        adaptiveResponseCount = prefs.getBoolean("adaptive_rc", true),
        keepScreenOn = prefs.getBoolean("keep_screen_on", true),
        displacementL = prefs.getFloat("displacement_l", 0.999f),
        volumetricEfficiencyPct = prefs.getInt("ve_pct", 67),
        tankCapacityL = prefs.getFloat("tank_l", 50f),
        fuelPricePerL = prefs.getFloat("fuel_price", 5.99f),
        zeroRpmBelow300 = prefs.getBoolean("zero_rpm_below_300", true),
        speedUnit = prefs.getString("unit_speed", "km/h") ?: "km/h",
        tempUnit = prefs.getString("unit_temp", "°C") ?: "°C",
        pressureUnit = prefs.getString("unit_pressure", "kPa") ?: "kPa",
        fuelUnit = prefs.getString("unit_fuel", "km/L") ?: "km/L",
        distanceUnit = prefs.getString("unit_dist", "km") ?: "km",
        showClockInDashboard = prefs.getBoolean("dash_clock", true),
        showMediaBarInDashboard = prefs.getBoolean("dash_media", true),
        showQuickDtcInDashboard = prefs.getBoolean("dash_dtc", true),
        lastDashboardPage = prefs.getInt("dash_last_page", 0),
        fuelMethod = prefs.getString("fuel_method", "AUTO_MAF_SD") ?: "AUTO_MAF_SD",
        fuelCorrectionPct = prefs.getInt("fuel_corr_pct", 0),
        dfcoEnabled = prefs.getBoolean("dfco_enabled", true),
        autoSyncCarScannerBrc = prefs.getBoolean("auto_sync_brc", true),
        continuousGpsTracking = prefs.getBoolean("continuous_gps_tracking", true),
    )

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putBoolean("auto_connect", s.autoConnectOnLaunch)
            .putBoolean("auto_open_dash", s.autoOpenDashboardOnConnect)
            .putBoolean("auto_start_boot", s.autoStartOnBoot)
            .putBoolean("auto_open_media_dash", s.autoOpenMediaDashboardOnLaunch)
            .putString("protocol_pref", s.protocolPreference)
            .putBoolean("adaptive_rc", s.adaptiveResponseCount)
            .putBoolean("keep_screen_on", s.keepScreenOn)
            .putFloat("displacement_l", s.displacementL)
            .putInt("ve_pct", s.volumetricEfficiencyPct)
            .putFloat("tank_l", s.tankCapacityL)
            .putFloat("fuel_price", s.fuelPricePerL)
            .putBoolean("zero_rpm_below_300", s.zeroRpmBelow300)
            .putString("unit_speed", s.speedUnit)
            .putString("unit_temp", s.tempUnit)
            .putString("unit_pressure", s.pressureUnit)
            .putString("unit_fuel", s.fuelUnit)
            .putString("unit_dist", s.distanceUnit)
            .putBoolean("dash_clock", s.showClockInDashboard)
            .putBoolean("dash_media", s.showMediaBarInDashboard)
            .putBoolean("dash_dtc", s.showQuickDtcInDashboard)
            .putInt("dash_last_page", s.lastDashboardPage)
            .putString("fuel_method", s.fuelMethod)
            .putInt("fuel_corr_pct", s.fuelCorrectionPct)
            .putBoolean("dfco_enabled", s.dfcoEnabled)
            .putBoolean("auto_sync_brc", s.autoSyncCarScannerBrc)
            .putBoolean("continuous_gps_tracking", s.continuousGpsTracking)
            .apply()
    }

    data class CloudConfig(
        val serverUrl: String,
        val email: String,
        val deviceId: String,
        val uploadEnabled: Boolean,
    )

    fun loadCloudConfig(): CloudConfig = CloudConfig(
        serverUrl = prefs.getString("cloud_server_url", "https://node0.jerffmar.com") ?: "https://node0.jerffmar.com",
        email = prefs.getString("cloud_email", "driver@autometrics.local") ?: "driver@autometrics.local",
        deviceId = prefs.getString("cloud_device_id", "ferrum-headunit") ?: "ferrum-headunit",
        uploadEnabled = prefs.getBoolean("cloud_upload_enabled", true),
    )

    fun saveCloudConfig(serverUrl: String, email: String, deviceId: String, uploadEnabled: Boolean) {
        prefs.edit()
            .putString("cloud_server_url", serverUrl.trimEnd('/'))
            .putString("cloud_email", email.trim())
            .putString("cloud_device_id", deviceId.trim())
            .putBoolean("cloud_upload_enabled", uploadEnabled)
            .apply()
    }

    fun loadPages(): List<DashboardPageConfig> =
        DashboardPagesCodec.decode(prefs.getString("dashboard_pages", null))

    fun savePages(pages: List<DashboardPageConfig>) {
        prefs.edit().putString("dashboard_pages", DashboardPagesCodec.encode(pages)).apply()
    }

    fun loadDriverEconomy(todayKey: String, weekKey: String): DriverEconomyState {
        val savedDate = prefs.getString("drv_date_key", "") ?: ""
        val savedWeek = prefs.getString("drv_week_key", "") ?: ""
        val sameDay = savedDate == todayKey
        val sameWeek = savedWeek == weekKey
        return DriverEconomyState(
            dateKey = todayKey,
            weekKey = weekKey,
            revenueBrl = if (sameDay) prefs.getFloat("drv_revenue_brl", 0f) else 0f,
            dayDistKm = if (sameDay) prefs.getFloat("drv_day_dist_km", 0f) else 0f,
            dayFuelUsedL = if (sameDay) prefs.getFloat("drv_day_fuel_l", 0f) else 0f,
            dayDriveTimeSec = if (sameDay) prefs.getLong("drv_day_time_s", 0L) else 0L,
            weekDistKm = if (sameWeek) prefs.getFloat("drv_week_dist_km", 0f) else 0f,
            weekFuelUsedL = if (sameWeek) prefs.getFloat("drv_week_fuel_l", 0f) else 0f,
        )
    }

    fun saveDriverEconomy(e: DriverEconomyState) {
        prefs.edit()
            .putString("drv_date_key", e.dateKey)
            .putString("drv_week_key", e.weekKey)
            .putFloat("drv_revenue_brl", e.revenueBrl)
            .putFloat("drv_day_dist_km", e.dayDistKm)
            .putFloat("drv_day_fuel_l", e.dayFuelUsedL)
            .putLong("drv_day_time_s", e.dayDriveTimeSec)
            .putFloat("drv_week_dist_km", e.weekDistKm)
            .putFloat("drv_week_fuel_l", e.weekFuelUsedL)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "obdlog_app_settings"
    }
}

data class DriverEconomyState(
    val dateKey: String = "",
    val weekKey: String = "",
    val revenueBrl: Float = 0f,
    val dayDistKm: Float = 0f,
    val dayFuelUsedL: Float = 0f,
    val dayDriveTimeSec: Long = 0L,
    val weekDistKm: Float = 0f,
    val weekFuelUsedL: Float = 0f,
)

object DriverEconomyCalc {
    private const val DAY_RESET_OFFSET_MS = 4L * 3_600_000L

    fun operationalDayKey(
        nowMs: Long,
        tz: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = tz
        return fmt.format(java.util.Date(nowMs - DAY_RESET_OFFSET_MS))
    }

    fun operationalWeekKey(
        nowMs: Long,
        tz: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): String {
        val fmt = java.text.SimpleDateFormat("yyyy-'W'ww", Locale.US)
        fmt.timeZone = tz
        return fmt.format(java.util.Date(nowMs - DAY_RESET_OFFSET_MS))
    }

    fun rolloverIfNeeded(
        current: DriverEconomyState,
        todayKey: String,
        weekKey: String,
    ): DriverEconomyState {
        if (current.dateKey == todayKey && current.weekKey == weekKey) return current
        val sameDay = current.dateKey == todayKey
        val sameWeek = current.weekKey == weekKey
        return current.copy(
            dateKey = todayKey,
            weekKey = weekKey,
            revenueBrl = if (sameDay) current.revenueBrl else 0f,
            dayDistKm = if (sameDay) current.dayDistKm else 0f,
            dayFuelUsedL = if (sameDay) current.dayFuelUsedL else 0f,
            dayDriveTimeSec = if (sameDay) current.dayDriveTimeSec else 0L,
            weekDistKm = if (sameWeek) current.weekDistKm else 0f,
            weekFuelUsedL = if (sameWeek) current.weekFuelUsedL else 0f,
        )
    }

    fun fuelUsedPrice(fuelUsedL: Float, fuelPricePerL: Float): Float =
        (fuelUsedL.coerceAtLeast(0f)) * (fuelPricePerL.coerceAtLeast(0f))

    fun kmCost(fuelUsedL: Float, fuelPricePerL: Float, distKm: Float): Float =
        if (distKm > 0.05f) fuelUsedPrice(fuelUsedL, fuelPricePerL) / distKm else 0f

    fun kmPrice(revenueBrl: Float, distKm: Float): Float =
        if (distKm > 0.05f) revenueBrl.coerceAtLeast(0f) / distKm else 0f

    fun kmMeta(kmCostVal: Float): Float = kmCostVal * 3f

    fun metaBrl(fuelUsedL: Float, fuelPricePerL: Float): Float =
        fuelUsedPrice(fuelUsedL, fuelPricePerL) * 3f

    fun avgKml(distKm: Float, fuelUsedL: Float): Float =
        if (fuelUsedL > 0.005f) (distKm / fuelUsedL).coerceIn(0f, 99.9f) else 0f

    fun avgSpeedKmh(distKm: Float, driveTimeSec: Long): Float =
        if (driveTimeSec > 1L) (distKm / (driveTimeSec / 3600f)).coerceIn(0f, 250f) else 0f

    /**
     * Piecewise coolant gradient:
     * 0..80 °C: Blue (#2979FF) -> Green (#3DD68C)
     * 80..95 °C: Green (#3DD68C) -> Orange (#FF9800)
     * 95..120 °C: Orange (#FF9800) -> Red (#F25F5C)
     */
    fun coolantColorRgb(tempC: Float): Int {
        val t = tempC.coerceIn(0f, 120f)
        return when {
            t <= 80f -> lerpRgb(0x2979FF, 0x3DD68C, t / 80f)
            t <= 95f -> lerpRgb(0x3DD68C, 0xFF9800, (t - 80f) / 15f)
            else -> lerpRgb(0xFF9800, 0xF25F5C, (t - 95f) / 25f)
        }
    }

    private fun lerpRgb(c1: Int, c2: Int, f: Float): Int {
        val t = f.coerceIn(0f, 1f)
        val r1 = (c1 shr 16) and 0xFF
        val g1 = (c1 shr 8) and 0xFF
        val b1 = c1 and 0xFF
        val r2 = (c2 shr 16) and 0xFF
        val g2 = (c2 shr 8) and 0xFF
        val b2 = c2 and 0xFF
        val r = (r1 + (r2 - r1) * t).toInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * t).toInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
