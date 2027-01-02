package com.autometrics.ferrumobd.ui

import com.autometrics.ferrumobd.service.ObdForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerPidPriorityTest {
    @Test
    fun accelerationMaskOnlyPrioritizesRpmAndSpeed() {
        val mask = ScannerPidPriority.maskForAcceleration()
        assertEquals(ScannerPidPriority.BIT_RPM or ScannerPidPriority.BIT_SPEED, mask)
    }

    @Test
    fun mediaMaskUsesRelaxedFlag() {
        val mask = ScannerPidPriority.maskForMedia()
        assertTrue((mask and ScannerPidPriority.FLAG_RELAXED) != 0)
        assertTrue((mask and ScannerPidPriority.BIT_RPM) != 0)
        assertTrue((mask and ScannerPidPriority.BIT_SPEED) != 0)
    }

    @Test
    fun consumptionPageIncludesFuelDependencies() {
        val pages = defaultDashboardPages()
        val consumo = pages.first { it.title == "Consumo" }
        val mask = ScannerPidPriority.maskForDashboardPage(consumo)
        assertTrue((mask and ScannerPidPriority.BIT_RPM) != 0)
        assertTrue((mask and ScannerPidPriority.BIT_MAP) != 0)
        assertTrue((mask and ScannerPidPriority.BIT_STFT) != 0)
        assertTrue((mask and ScannerPidPriority.BIT_LTFT) != 0)
    }

    @Test
    fun standaloneGpsQueryUsesTorqueCompatibleKeys() {
        val q = ObdForegroundService.formatStandaloneGpsUploadQuery(
            email = "driver@autometrics.local",
            deviceId = "sandero-01",
            nowMs = 1_700_000_000_000L,
            lat = -5.794480,
            lon = -35.211000,
            speedKmh = 42.5f,
        )
        assertTrue(q.startsWith("/OBDLog/upload?"))
        assertTrue(q.contains("kff100c=0.00"))
        assertTrue(q.contains("kff1001=42.50"))
        assertTrue(q.contains("lat=-5.794480"))
        assertTrue(q.contains("lon=-35.211000"))
    }
}
