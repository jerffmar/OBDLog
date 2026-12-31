package com.autometrics.ferrumobd.jni

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reusable zero-allocation telemetry snapshot populated from the 4096-byte
 * Rust `SharedTelemetryPage` (`#[repr(C, align(8))]`).
 */
class TelemetrySnapshot {
    var seq: Int = 0
    var timestampMs: Long = 0L
    var connState: Int = STATE_DISCONNECTED
    var protocolCode: Int = 0
    var adapterRisk: Int = 0
    var adapterReasons: Int = 0
    var mafStrategy: Int = 0
    var txHzX10: Int = 0
    var dtcCount: Int = 0
    var statusFlags: Int = 0

    val slots: FloatArray = FloatArray(SLOT_COUNT)

    var vin: String = ""
    var dtcs: String = ""

    fun slot(index: Int): Float = if (index in 0 until SLOT_COUNT) slots[index] else Float.NaN

    val rpm: Float get() = slots[SLOT_RPM]
    val speedKmh: Float get() = slots[SLOT_SPEED_KMH]
    val coolantC: Float get() = slots[SLOT_COOLANT_C]
    val iatC: Float get() = slots[SLOT_IAT_C]
    val mapKpa: Float get() = slots[SLOT_MAP_KPA]
    val mafGps: Float get() = slots[SLOT_MAF_GPS]
    val engineLoadPct: Float get() = slots[SLOT_ENGINE_LOAD_PCT]
    val tpsPct: Float get() = slots[SLOT_TPS_PCT]
    val batteryVolts: Float get() = slots[SLOT_BATTERY_VOLTS]
    val fuelLevelPct: Float get() = slots[SLOT_FUEL_LEVEL_PCT]
    val stftPct: Float get() = slots[SLOT_STFT_PCT]
    val ltftPct: Float get() = slots[SLOT_LTFT_PCT]
    val timingAdvDeg: Float get() = slots[SLOT_TIMING_ADV_DEG]
    val ethanolPct: Float get() = slots[SLOT_ETHANOL_PCT]
    val fuelRateLph: Float get() = slots[SLOT_FUEL_RATE_LPH]
    val instantKml: Float get() = slots[SLOT_INSTANT_KML]
    val avgTripKml: Float get() = slots[SLOT_AVG_TRIP_KML]
    val tripDistKm: Float get() = slots[SLOT_TRIP_DIST_KM]
    val injPulseMs: Float get() = slots[SLOT_INJ_PULSE_MS]
    val boostKpa: Float get() = slots[SLOT_BOOST_KPA]
    val accel0To100S: Float get() = slots[SLOT_ACCEL_0_100_S]
    val accel0To60MphS: Float get() = slots[SLOT_ACCEL_0_60_MPH_S]
    val evSohPct: Float get() = slots[SLOT_EV_SOH_PCT]
    val evSocPct: Float get() = slots[SLOT_EV_SOC_PCT]
    val evMinCellMv: Float get() = slots[SLOT_EV_MIN_CELL_MV]
    val evMaxCellMv: Float get() = slots[SLOT_EV_MAX_CELL_MV]
    val evCellDeltaMv: Float get() = slots[SLOT_EV_CELL_DELTA_MV]
    val gpsLat: Float get() = slots[SLOT_GPS_LAT]
    val gpsLon: Float get() = slots[SLOT_GPS_LON]
    val samplesLogged: Float get() = slots[SLOT_SAMPLES_LOGGED]
    val engineRunTimeS: Float get() = slots[SLOT_ENGINE_RUN_TIME_S]

    val isDfco: Boolean get() = (statusFlags and FLAG_DFCO) != 0
    val isClosedLoop: Boolean get() = (statusFlags and FLAG_CLOSED_LOOP) != 0
    val isBmsRedFlag: Boolean get() = (statusFlags and FLAG_BMS_RED_FLAG) != 0
    val isSgwBlocked: Boolean get() = (statusFlags and FLAG_SGW_BLOCKED) != 0
    val isBrcRecording: Boolean get() = (statusFlags and FLAG_BRC_RECORDING) != 0
    val isCloudReady: Boolean get() = (statusFlags and FLAG_CLOUD_READY) != 0
    val isElmConnected: Boolean get() = (statusFlags and FLAG_ELM_CONNECTED) != 0
    val isEcuConnected: Boolean get() = (statusFlags and FLAG_ECU_CONNECTED) != 0
    val txHz: Float get() = txHzX10 / 10f

    fun protocolLabel(): String = when (protocolCode) {
        1 -> "SAE J1850 PWM"
        2 -> "SAE J1850 VPW"
        3 -> "ISO 9141-2"
        4 -> "ISO 14230-4 KWP 5-baud"
        5 -> "ISO 14230-4 KWP Fast (K-Line)"
        6 -> "ISO 15765-4 CAN 11b/500k"
        7 -> "ISO 15765-4 CAN 29b/500k"
        8 -> "ISO 15765-4 CAN 11b/250k"
        9 -> "ISO 15765-4 CAN 29b/250k"
        else -> "Auto / Negotiating"
    }

    fun connStateLabel(): String = when (connState) {
        STATE_DISCONNECTED -> "Desconectado"
        STATE_CONNECTING -> "Conectando..."
        STATE_NEGOTIATING -> "Negociando ECU..."
        STATE_LIVE -> "AO VIVO"
        STATE_SIMULATOR -> "SIMULADOR"
        STATE_ERROR -> "Erro de Link"
        else -> "Desconhecido"
    }

    fun adapterRiskLabel(): String = when (adapterRisk) {
        1 -> "Seguro (Verified)"
        2 -> "Clone Suspeito"
        3 -> "Alto Risco (Bad Adapter)"
        else -> "Não avaliado"
    }

    companion object {
        const val MAGIC: Int = 0x464F4244 // "FOBD"
        const val PAGE_SIZE: Int = 4096
        const val SLOT_COUNT: Int = 32

        const val STATE_DISCONNECTED = 0
        const val STATE_CONNECTING = 1
        const val STATE_NEGOTIATING = 2
        const val STATE_LIVE = 3
        const val STATE_SIMULATOR = 4
        const val STATE_ERROR = 5

        const val FLAG_DFCO = 1 shl 0
        const val FLAG_CLOSED_LOOP = 1 shl 1
        const val FLAG_BMS_RED_FLAG = 1 shl 2
        const val FLAG_SGW_BLOCKED = 1 shl 3
        const val FLAG_BRC_RECORDING = 1 shl 4
        const val FLAG_CLOUD_READY = 1 shl 5
        const val FLAG_ELM_CONNECTED = 1 shl 6
        const val FLAG_ECU_CONNECTED = 1 shl 7

        const val SLOT_RPM = 0
        const val SLOT_SPEED_KMH = 1
        const val SLOT_COOLANT_C = 2
        const val SLOT_IAT_C = 3
        const val SLOT_MAP_KPA = 4
        const val SLOT_MAF_GPS = 5
        const val SLOT_ENGINE_LOAD_PCT = 6
        const val SLOT_TPS_PCT = 7
        const val SLOT_BATTERY_VOLTS = 8
        const val SLOT_FUEL_LEVEL_PCT = 9
        const val SLOT_STFT_PCT = 10
        const val SLOT_LTFT_PCT = 11
        const val SLOT_TIMING_ADV_DEG = 12
        const val SLOT_ETHANOL_PCT = 13
        const val SLOT_FUEL_RATE_LPH = 14
        const val SLOT_INSTANT_KML = 15
        const val SLOT_AVG_TRIP_KML = 16
        const val SLOT_TRIP_DIST_KM = 17
        const val SLOT_INJ_PULSE_MS = 18
        const val SLOT_BOOST_KPA = 19
        const val SLOT_ACCEL_0_100_S = 20
        const val SLOT_ACCEL_0_60_MPH_S = 21
        const val SLOT_EV_SOH_PCT = 22
        const val SLOT_EV_SOC_PCT = 23
        const val SLOT_EV_MIN_CELL_MV = 24
        const val SLOT_EV_MAX_CELL_MV = 25
        const val SLOT_EV_CELL_DELTA_MV = 26
        const val SLOT_GPS_LAT = 27
        const val SLOT_GPS_LON = 28
        const val SLOT_CUSTOM_PID_VAL = 29
        const val SLOT_SAMPLES_LOGGED = 30
        const val SLOT_ENGINE_RUN_TIME_S = 31
        const val SLOT_RESERVED = 31

        const val OFF_MAGIC = 0
        const val OFF_SEQ = 4
        const val OFF_TIMESTAMP_MS = 8
        const val OFF_CONN_STATE = 16
        const val OFF_PROTOCOL_CODE = 20
        const val OFF_ADAPTER_RISK = 24
        const val OFF_ADAPTER_REASONS = 28
        const val OFF_MAF_STRATEGY = 32
        const val OFF_TX_HZ_X10 = 36
        const val OFF_DTC_COUNT = 40
        const val OFF_STATUS_FLAGS = 44
        const val OFF_SLOTS = 48
        const val OFF_VIN = 176
        const val LEN_VIN = 24
        const val OFF_DTC = 200
        const val LEN_DTC = 64
    }
}

/**
 * Lock-free SeqLock reader over the 4096-byte DirectByteBuffer exported by Rust.
 * Avoids per-frame String allocations by caching raw VIN/DTC byte arrays.
 */
class TelemetryPageReader(buffer: ByteBuffer) {
    private val buf: ByteBuffer = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    private val vinScratch = ByteArray(TelemetrySnapshot.LEN_VIN)
    private val vinCached = ByteArray(TelemetrySnapshot.LEN_VIN)
    private val dtcScratch = ByteArray(TelemetrySnapshot.LEN_DTC)
    private val dtcCached = ByteArray(TelemetrySnapshot.LEN_DTC)
    private var vinInitialized = false
    private var dtcInitialized = false

    fun readInto(out: TelemetrySnapshot, maxRetries: Int = 4): Boolean {
        if (buf.capacity() < TelemetrySnapshot.PAGE_SIZE) return false
        if (buf.getInt(TelemetrySnapshot.OFF_MAGIC) != TelemetrySnapshot.MAGIC) return false

        for (attempt in 0 until maxRetries) {
            val seqBefore = buf.getInt(TelemetrySnapshot.OFF_SEQ)
            if ((seqBefore and 1) != 0) {
                continue // Rust writer mid-update
            }

            out.timestampMs = buf.getLong(TelemetrySnapshot.OFF_TIMESTAMP_MS)
            out.connState = buf.getInt(TelemetrySnapshot.OFF_CONN_STATE)
            out.protocolCode = buf.getInt(TelemetrySnapshot.OFF_PROTOCOL_CODE)
            out.adapterRisk = buf.getInt(TelemetrySnapshot.OFF_ADAPTER_RISK)
            out.adapterReasons = buf.getInt(TelemetrySnapshot.OFF_ADAPTER_REASONS)
            out.mafStrategy = buf.getInt(TelemetrySnapshot.OFF_MAF_STRATEGY)
            out.txHzX10 = buf.getInt(TelemetrySnapshot.OFF_TX_HZ_X10)
            out.dtcCount = buf.getInt(TelemetrySnapshot.OFF_DTC_COUNT)
            out.statusFlags = buf.getInt(TelemetrySnapshot.OFF_STATUS_FLAGS)

            var offset = TelemetrySnapshot.OFF_SLOTS
            for (i in 0 until TelemetrySnapshot.SLOT_COUNT) {
                out.slots[i] = buf.getFloat(offset)
                offset += 4
            }

            var vinChanged = !vinInitialized
            for (i in 0 until TelemetrySnapshot.LEN_VIN) {
                val b = buf.get(TelemetrySnapshot.OFF_VIN + i)
                vinScratch[i] = b
                if (b != vinCached[i]) vinChanged = true
            }

            var dtcChanged = !dtcInitialized
            for (i in 0 until TelemetrySnapshot.LEN_DTC) {
                val b = buf.get(TelemetrySnapshot.OFF_DTC + i)
                dtcScratch[i] = b
                if (b != dtcCached[i]) dtcChanged = true
            }

            val seqAfter = buf.getInt(TelemetrySnapshot.OFF_SEQ)
            if (seqBefore == seqAfter) {
                out.seq = seqAfter
                if (vinChanged) {
                    System.arraycopy(vinScratch, 0, vinCached, 0, TelemetrySnapshot.LEN_VIN)
                    vinInitialized = true
                    out.vin = decodeNullTerminatedAscii(vinCached)
                }
                if (dtcChanged) {
                    System.arraycopy(dtcScratch, 0, dtcCached, 0, TelemetrySnapshot.LEN_DTC)
                    dtcInitialized = true
                    out.dtcs = decodeNullTerminatedAscii(dtcCached)
                }
                return true
            }
        }
        return false
    }

    private fun decodeNullTerminatedAscii(bytes: ByteArray): String {
        var len = 0
        while (len < bytes.size && bytes[len].toInt() != 0) {
            len++
        }
        return if (len == 0) "" else String(bytes, 0, len, Charsets.US_ASCII)
    }
}
