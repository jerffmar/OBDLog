package com.autometrics.ferrumobd.ui

import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardStudioTest {
    @Test
    fun decodesLayoutSpecAndComputesScaleAcrossDpis() {
        val json = """
            {
              "schema_version": 1,
              "name": "Pista D4D",
              "version": 3,
              "background_color": "#0f1319",
              "viewport": { "preset": "1024x600@160", "width_px": 1024, "height_px": 600, "dpi": 160 },
              "calculated_fields": [
                { "id": "CALC_RPM_K", "label": "RPM x1000", "formula": "((PID_010C * 0.25) / 1000)", "unit": "krpm", "decimals": 2 }
              ],
              "widgets": [
                {
                  "id": "w1",
                  "type": "RADIAL_GAUGE",
                  "x_dp": 20, "y_dp": 20, "w_dp": 240, "h_dp": 240,
                  "source_pid": "PID_010C", "label": "RPM", "unit": "rpm",
                  "typography": { "family": "Orbitron", "weight": 700, "size_sp": 28 }
                },
                {
                  "id": "w2",
                  "type": "KPI_CARD",
                  "x_dp": 280, "y_dp": 20, "w_dp": 200, "h_dp": 120,
                  "source_pid": "CALC_RPM_K", "label": "RPM K", "unit": "krpm", "decimals": 2
                }
              ]
            }
        """.trimIndent()

        val spec = DashboardStudioCodec.decodeLayout(json)
        assertNotNull(spec)
        assertEquals("Pista D4D", spec!!.name)
        assertEquals(1024f, spec.viewport.widthDp, 0.01f)
        assertEquals(600f, spec.viewport.heightDp, 0.01f)
        assertEquals(2, spec.widgets.size)
        assertEquals("Orbitron", spec.widgets[0].typography.family)
        assertEquals(1, spec.calculatedFields.size)

        val hdpi = ViewportSpec("1280x720@240", 1280, 720, 240)
        assertEquals(853.33f, hdpi.widthDp, 0.5f)
        assertEquals(480f, hdpi.heightDp, 0.5f)
        val scale = spec.viewport.computeScale(hdpi.widthDp, hdpi.heightDp)
        assertTrue(scale > 0.7f && scale < 0.85f)
    }

    @Test
    fun formulaEngineEvaluatesZeroAllocExpressions() {
        val snap = TelemetrySnapshot()
        snap.slots[TelemetrySnapshot.SLOT_RPM] = 4000f
        snap.slots[TelemetrySnapshot.SLOT_SPEED_KMH] = 90f
        snap.slots[TelemetrySnapshot.SLOT_COOLANT_C] = 108f
        snap.slots[TelemetrySnapshot.SLOT_FUEL_RATE_LPH] = 6f
        val stack = FloatArray(32)
        val empty = emptyMap<String, Float>()

        val f1 = StudioFormulaEngine.compile("((PID_010C * 0.25) / 1000)")!!
        assertEquals(1.0f, f1.evaluate(snap, empty, stack), 0.001f)

        val f2 = StudioFormulaEngine.compile("if(PID_0105 > 105, 1, 0)")!!
        assertEquals(1.0f, f2.evaluate(snap, empty, stack), 0.001f)

        val f3 = StudioFormulaEngine.compile("clamp(PID_010D / max(PID_FUEL_LPH, 0.1), 0, 30)")!!
        assertEquals(15.0f, f3.evaluate(snap, empty, stack), 0.001f)
    }
}
