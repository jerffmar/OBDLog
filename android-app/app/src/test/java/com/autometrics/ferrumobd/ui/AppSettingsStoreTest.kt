package com.autometrics.ferrumobd.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppSettingsStoreTest {
    @Test
    fun dashboardPagesCodecRoundtrip() {
        val original = defaultDashboardPages()
        val encoded = DashboardPagesCodec.encode(original)
        val decoded = DashboardPagesCodec.decode(encoded)
        assertEquals(original.size, decoded.size)
        assertEquals(original[0].title, decoded[0].title)
        assertEquals(original[0].slots, decoded[0].slots)
    }

    @Test
    fun unitConverterCalculatesExpectedConversions() {
        assertEquals(62.14f, UnitConverter.convertSpeed(100f, "mph"), 0.1f)
        assertEquals(212f, UnitConverter.convertTemp(100f, "°F"), 0.1f)
        assertEquals(1.0f, UnitConverter.convertPressure(100f, "bar"), 0.01f)
        assertEquals(14.5f, UnitConverter.convertPressure(100f, "psi"), 0.1f)
        assertEquals(10.0f, UnitConverter.convertFuelEconomy(10f, "L/100km"), 0.01f)
        assertEquals(6.21f, UnitConverter.convertDistance(10f, "mi"), 0.05f)
    }

    @Test
    fun zeroRpmBelow300WorksAsExpected() {
        val snap = com.autometrics.ferrumobd.jni.TelemetrySnapshot()
        snap.slots[com.autometrics.ferrumobd.jni.TelemetrySnapshot.SLOT_RPM] = 250f
        assertEquals("0", UnitConverter.formatMetricValue(DashboardMetricId.RPM, snap, AppSettings(zeroRpmBelow300 = true)).valueText)
        assertEquals("250", UnitConverter.formatMetricValue(DashboardMetricId.RPM, snap, AppSettings(zeroRpmBelow300 = false)).valueText)
        snap.slots[com.autometrics.ferrumobd.jni.TelemetrySnapshot.SLOT_RPM] = 850f
        assertEquals("850", UnitConverter.formatMetricValue(DashboardMetricId.RPM, snap, AppSettings(zeroRpmBelow300 = true)).valueText)
    }

    @Test
    fun unavailableNanSensorsFormatAsNA() {
        val snap = com.autometrics.ferrumobd.jni.TelemetrySnapshot()
        snap.slots[com.autometrics.ferrumobd.jni.TelemetrySnapshot.SLOT_MAP_KPA] = Float.NaN
        val fm = UnitConverter.formatMetricValue(DashboardMetricId.MAP, snap, AppSettings())
        assertEquals("N/A", fm.valueText)
        assertEquals(false, fm.isAvailable)
    }

    @Test
    fun legacyDashboardTitlesMigrateToConsumoAndMotor() {
        val raw = "Economia & Flex|INSTANT_FUEL:GAUGE_ARC\nMotor & Injeção|MAP:GAUGE_ARC"
        val decoded = DashboardPagesCodec.decode(raw)
        assertEquals("Consumo", decoded[0].title)
        assertEquals("Motor", decoded[1].title)
    }

    @Test
    fun driverEconomyCalcAndCoolantGradient() {
        assertEquals(60f, DriverEconomyCalc.fuelUsedPrice(10f, 6f), 0.01f)
        assertEquals(0.6f, DriverEconomyCalc.kmCost(10f, 6f, 100f), 0.01f)
        assertEquals(1.8f, DriverEconomyCalc.kmMeta(0.6f), 0.01f)
        assertEquals(180f, DriverEconomyCalc.metaBrl(10f, 6f), 0.01f)
        assertEquals(2.0f, DriverEconomyCalc.kmPrice(200f, 100f), 0.01f)
        assertEquals(10.0f, DriverEconomyCalc.avgKml(100f, 10f), 0.01f)
        assertEquals(50.0f, DriverEconomyCalc.avgSpeedKmh(100f, 7200L), 0.01f)
        assertEquals(0xFF2979FF.toInt(), DriverEconomyCalc.coolantColorRgb(0f))
        assertEquals(0xFF3DD68C.toInt(), DriverEconomyCalc.coolantColorRgb(80f))
        assertEquals(0xFFFF9800.toInt(), DriverEconomyCalc.coolantColorRgb(95f))
        assertEquals(0xFFF25F5C.toInt(), DriverEconomyCalc.coolantColorRgb(120f))
    }

    @Test
    fun operationalDayResetsAt0400() {
        val tz = java.util.TimeZone.getTimeZone("America/Sao_Paulo")
        val cal = java.util.Calendar.getInstance(tz)
        cal.set(2026, java.util.Calendar.DECEMBER, 30, 3, 59, 0)
        assertEquals("2026-12-29", DriverEconomyCalc.operationalDayKey(cal.timeInMillis, tz))
        cal.set(2026, java.util.Calendar.DECEMBER, 30, 4, 0, 0)
        assertEquals("2026-12-30", DriverEconomyCalc.operationalDayKey(cal.timeInMillis, tz))

        val prev = DriverEconomyState(
            dateKey = "2026-12-29",
            weekKey = "2026-W53",
            revenueBrl = 150f,
            dayDistKm = 80f,
            dayFuelUsedL = 6.5f,
            dayDriveTimeSec = 7200L,
            weekDistKm = 240f,
            weekFuelUsedL = 19.0f,
        )
        val rolled = DriverEconomyCalc.rolloverIfNeeded(prev, "2026-12-30", "2026-W53")
        assertEquals("2026-12-30", rolled.dateKey)
        assertEquals(0f, rolled.revenueBrl, 0.001f)
        assertEquals(0f, rolled.dayDistKm, 0.001f)
        assertEquals(0f, rolled.dayFuelUsedL, 0.001f)
        assertEquals(0L, rolled.dayDriveTimeSec)
        assertEquals(240f, rolled.weekDistKm, 0.001f)
        assertEquals(19.0f, rolled.weekFuelUsedL, 0.001f)
    }
}
