package com.autometrics.ferrumobd.jni

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer

data class VehicleProfileInfo(
    val slug: String,
    val displayName: String,
    val engines: String,
    val protocols: String,
    val displacementL: Float,
    val volumetricEfficiency: Float,
    val isKline: Boolean,
    val isFlex: Boolean,
)

data class AdapterRiskInfo(
    val risk: String,
    val reasonsMask: Int,
    val highRisk: Boolean,
    val suspect: Boolean,
)

/**
 * Zero-copy JNI bridge to `libferrum_android_jni.so` (Rust `ferrum-obd` workspace).
 *
 * Gracefully degrades (`isLoaded == false`) during JVM unit tests and Android Studio
 * Compose `@Preview` rendering where the native `.so` is not loaded.
 */
object FerrumNative {
    @Volatile
    var isLoaded: Boolean = false
        private set

    init {
        isLoaded = try {
            System.loadLibrary("ferrum_android_jni")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeCreateSession(): Long
    external fun nativeDestroySession(handle: Long)
    external fun nativeGetSharedBuffer(handle: Long): ByteBuffer?
    external fun nativeListProfilesJson(): String
    external fun nativeAssessAdapterJson(name: String, mac: String, linkKind: Int): String
    external fun nativeStartLive(
        handle: Long,
        tcpAddr: String,
        profileSlug: String,
        adapterName: String,
        macHex: String,
        email: String,
        deviceId: String,
        brcPath: String,
    ): Boolean

    external fun nativeStartSimulator(
        handle: Long,
        profileSlug: String,
        email: String,
        deviceId: String,
        brcPath: String,
    ): Boolean

    external fun nativeStop(handle: Long)
    external fun nativeUpdateGps(handle: Long, lat: Double, lon: Double)
    external fun nativeGetLastUploadQuery(handle: Long): String
    external fun nativeEvalCustomFormula(formula: String, payloadHex: String): Float
    external fun nativeClearDtcs(handle: Long): Boolean
    external fun nativeResetMapDefaults(handle: Long): Boolean
    external fun nativeScanAllSensors(handle: Long): Boolean
    external fun nativeSetPriorityPidMask(handle: Long, mask: Int)

    fun setPriorityPidMask(handle: Long, mask: Int) {
        if (!isLoaded || handle == 0L) return
        runCatching { nativeSetPriorityPidMask(handle, mask) }
    }

    fun listProfiles(): List<VehicleProfileInfo> {
        if (!isLoaded) return FALLBACK_PROFILES
        val raw = runCatching { nativeListProfilesJson() }.getOrDefault("[]")
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return FALLBACK_PROFILES
        val out = ArrayList<VehicleProfileInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            out.add(
                VehicleProfileInfo(
                    slug = obj.optString("slug", "generic_obd2"),
                    displayName = obj.optString("display_name", "Generic OBD-II"),
                    engines = obj.optString("engines", ""),
                    protocols = obj.optString("protocols", "AUTO"),
                    displacementL = obj.optDouble("displacement_l", 1.6).toFloat(),
                    volumetricEfficiency = obj.optDouble("volumetric_efficiency", 0.85).toFloat(),
                    isKline = obj.optBoolean("is_kline", false),
                    isFlex = obj.optBoolean("is_flex", false),
                )
            )
        }
        return if (out.isEmpty()) FALLBACK_PROFILES else out
    }

    fun assessAdapter(name: String, mac: String, linkKind: Int): AdapterRiskInfo {
        if (!isLoaded) {
            return AdapterRiskInfo("Unknown", 0, highRisk = false, suspect = false)
        }
        val raw = runCatching { nativeAssessAdapterJson(name, mac, linkKind) }.getOrDefault("{}")
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: return AdapterRiskInfo("Unknown", 0, highRisk = false, suspect = false)
        return AdapterRiskInfo(
            risk = obj.optString("risk", "Unknown"),
            reasonsMask = obj.optInt("reasons_mask", 0),
            highRisk = obj.optBoolean("high_risk", false),
            suspect = obj.optBoolean("suspect", false),
        )
    }

    fun evalCustomFormula(formula: String, payloadHex: String): Float {
        if (!isLoaded) return Float.NaN
        return runCatching { nativeEvalCustomFormula(formula, payloadHex) }.getOrDefault(Float.NaN)
    }

    private val FALLBACK_PROFILES = listOf(
        VehicleProfileInfo(
            slug = "dacia_renault_k7m",
            displayName = "Dacia / Renault K7M 1.6 8V (Sirius 32 / EMS3132)",
            engines = "K7M 1.6 8V Hi-Torque / Hi-Flex (1.598 L)",
            protocols = "ATSP5 KWP2000 Fast (817AF1) -> ISO 9141 -> CAN",
            displacementL = 1.598f,
            volumetricEfficiency = 0.84f,
            isKline = true,
            isFlex = true,
        ),
        VehicleProfileInfo(
            slug = "dacia_renault_d4d",
            displayName = "Dacia / Renault D4D 1.0 16V (EMS3134 / Sirius 32N)",
            engines = "D4D 1.0 16V Hi-Flex (0.999 L)",
            protocols = "ATSP5 KWP2000 Fast (817AF1) -> ISO 9141 -> CAN",
            displacementL = 0.999f,
            volumetricEfficiency = 0.85f,
            isKline = true,
            isFlex = true,
        ),
        VehicleProfileInfo(
            slug = "generic_obd2",
            displayName = "Universal OBD-II (Auto-Negotiate)",
            engines = "SAE J1979 Standard",
            protocols = "ATSP0 Auto -> CAN 11/29 -> KWP2000 -> ISO 9141",
            displacementL = 1.6f,
            volumetricEfficiency = 0.85f,
            isKline = false,
            isFlex = true,
        ),
    )
}
