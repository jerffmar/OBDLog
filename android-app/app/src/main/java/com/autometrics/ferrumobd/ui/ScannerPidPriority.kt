package com.autometrics.ferrumobd.ui

/**
 * Dynamic scanner PID priority bitmask aligned with `probe_table` indices (0..12) in
 * `ferrum-obd/apps/ferrum-android-jni/src/session.rs`.
 */
object ScannerPidPriority {
    const val BIT_RPM = 1 shl 0        // 0x0C
    const val BIT_MAP = 1 shl 1        // 0x0B
    const val BIT_MAF = 1 shl 2        // 0x10
    const val BIT_SPEED = 1 shl 3      // 0x0D
    const val BIT_TPS = 1 shl 4        // 0x11
    const val BIT_ECT = 1 shl 5        // 0x05
    const val BIT_IAT = 1 shl 6        // 0x0F
    const val BIT_LOAD = 1 shl 7       // 0x04
    const val BIT_STFT = 1 shl 8       // 0x06
    const val BIT_LTFT = 1 shl 9       // 0x07
    const val BIT_TIMING = 1 shl 10    // 0x0E
    const val BIT_VOLT = 1 shl 11      // 0x42 / ATRV
    const val BIT_ETHANOL = 1 shl 12   // 0x52
    const val FLAG_RELAXED = 1 shl 30

    const val ALL_SENSORS_MASK = 0x1FFF
    const val DEFAULT_MASK = BIT_RPM or BIT_MAP or BIT_MAF or BIT_SPEED or BIT_TPS

    private const val FUEL_DEPS_MASK =
        BIT_RPM or BIT_MAP or BIT_MAF or BIT_SPEED or BIT_IAT or BIT_TPS or BIT_STFT or BIT_LTFT

    fun maskForMetric(metric: DashboardMetricId): Int = when (metric) {
        DashboardMetricId.RPM -> BIT_RPM
        DashboardMetricId.SPEED -> BIT_SPEED
        DashboardMetricId.MAP -> BIT_MAP
        DashboardMetricId.COOLANT -> BIT_ECT
        DashboardMetricId.INSTANT_FUEL,
        DashboardMetricId.AVG_FUEL,
        DashboardMetricId.FUEL_RATE_LPH -> FUEL_DEPS_MASK
        DashboardMetricId.TRIP_DIST -> BIT_SPEED
        DashboardMetricId.ENGINE_TIME -> BIT_RPM
        DashboardMetricId.BATTERY -> BIT_VOLT
        DashboardMetricId.IAT -> BIT_IAT
        DashboardMetricId.TPS -> BIT_TPS
        DashboardMetricId.ETHANOL -> BIT_ETHANOL or BIT_LTFT or BIT_STFT or BIT_ECT
        DashboardMetricId.STFT -> BIT_STFT
        DashboardMetricId.LTFT -> BIT_LTFT
        DashboardMetricId.TIMING_ADV -> BIT_TIMING
    }

    fun maskForDashboardPage(page: DashboardPageConfig): Int {
        var mask = 0
        for (slot in page.slots) {
            mask = mask or maskForMetric(slot.metric)
        }
        return if (mask == 0) DEFAULT_MASK else mask
    }

    fun maskForCorrida(): Int =
        BIT_RPM or BIT_SPEED or BIT_MAP or BIT_MAF or BIT_IAT or BIT_TPS or BIT_STFT or BIT_LTFT or BIT_ECT

    fun maskForMedia(): Int =
        FLAG_RELAXED or BIT_RPM or BIT_SPEED or BIT_MAP or BIT_ECT

    fun maskForAcceleration(): Int =
        BIT_RPM or BIT_SPEED

    fun maskForAllSensors(): Int = ALL_SENSORS_MASK

    fun maskForHud(): Int =
        BIT_RPM or BIT_SPEED or BIT_MAP or BIT_MAF or BIT_IAT or BIT_TPS or BIT_ECT

    fun maskForIdleRoute(): Int =
        FLAG_RELAXED or BIT_RPM or BIT_SPEED or BIT_ECT or BIT_VOLT

    fun maskForStudioSpec(spec: DashboardLayoutSpec): Int {
        var mask = 0
        for (w in spec.widgets) {
            mask = mask or maskForSourceToken(w.sourceId)
        }
        for (cf in spec.calculatedFields) {
            mask = mask or maskForFormulaText(cf.formula)
        }
        return if (mask == 0) DEFAULT_MASK else mask
    }

    private fun maskForSourceToken(token: String): Int = when (token.uppercase()) {
        "PID_010C" -> BIT_RPM
        "PID_010B" -> BIT_MAP
        "PID_0110" -> BIT_MAF
        "PID_010D" -> BIT_SPEED
        "PID_0111" -> BIT_TPS
        "PID_0105" -> BIT_ECT
        "PID_010F" -> BIT_IAT
        "PID_0104" -> BIT_LOAD
        "PID_0106" -> BIT_STFT
        "PID_0107" -> BIT_LTFT
        "PID_010E" -> BIT_TIMING
        "PID_0142" -> BIT_VOLT
        "PID_0152" -> BIT_ETHANOL
        "PID_FUEL_LPH",
        "PID_INSTANT_KML",
        "PID_AVG_KML" -> FUEL_DEPS_MASK
        else -> 0
    }

    private fun maskForFormulaText(formula: String): Int {
        val up = formula.uppercase()
        var mask = 0
        if (up.contains("PID_010C")) mask = mask or BIT_RPM
        if (up.contains("PID_010B")) mask = mask or BIT_MAP
        if (up.contains("PID_0110")) mask = mask or BIT_MAF
        if (up.contains("PID_010D")) mask = mask or BIT_SPEED
        if (up.contains("PID_0111")) mask = mask or BIT_TPS
        if (up.contains("PID_0105")) mask = mask or BIT_ECT
        if (up.contains("PID_010F")) mask = mask or BIT_IAT
        if (up.contains("PID_0104")) mask = mask or BIT_LOAD
        if (up.contains("PID_0106")) mask = mask or BIT_STFT
        if (up.contains("PID_0107")) mask = mask or BIT_LTFT
        if (up.contains("PID_010E")) mask = mask or BIT_TIMING
        if (up.contains("PID_0142")) mask = mask or BIT_VOLT
        if (up.contains("PID_0152")) mask = mask or BIT_ETHANOL
        if (up.contains("PID_FUEL_LPH") || up.contains("PID_INSTANT_KML") || up.contains("PID_AVG_KML")) {
            mask = mask or FUEL_DEPS_MASK
        }
        return mask
    }
}
