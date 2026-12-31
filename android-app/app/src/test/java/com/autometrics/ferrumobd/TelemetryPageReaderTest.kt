package com.autometrics.ferrumobd

import com.autometrics.ferrumobd.jni.TelemetryPageReader
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TelemetryPageReaderTest {

    @Test
    fun decodesSharedTelemetryPageZeroCopy() {
        val buf = ByteBuffer.allocateDirect(TelemetrySnapshot.PAGE_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)

        buf.putInt(TelemetrySnapshot.OFF_MAGIC, TelemetrySnapshot.MAGIC)
        buf.putInt(TelemetrySnapshot.OFF_SEQ, 12) // even = committed
        buf.putLong(TelemetrySnapshot.OFF_TIMESTAMP_MS, 1_730_000_123_456L)
        buf.putInt(TelemetrySnapshot.OFF_CONN_STATE, TelemetrySnapshot.STATE_LIVE)
        buf.putInt(TelemetrySnapshot.OFF_PROTOCOL_CODE, 5) // KWP Fast K-Line (K7M/D4D)
        buf.putInt(TelemetrySnapshot.OFF_ADAPTER_RISK, 1)
        buf.putInt(TelemetrySnapshot.OFF_TX_HZ_X10, 145)
        buf.putInt(TelemetrySnapshot.OFF_DTC_COUNT, 2)
        buf.putInt(
            TelemetrySnapshot.OFF_STATUS_FLAGS,
            TelemetrySnapshot.FLAG_CLOSED_LOOP or TelemetrySnapshot.FLAG_BRC_RECORDING,
        )

        buf.putFloat(TelemetrySnapshot.OFF_SLOTS + TelemetrySnapshot.SLOT_RPM * 4, 3250.5f)
        buf.putFloat(TelemetrySnapshot.OFF_SLOTS + TelemetrySnapshot.SLOT_INJ_PULSE_MS * 4, 4.72f)
        buf.putFloat(TelemetrySnapshot.OFF_SLOTS + TelemetrySnapshot.SLOT_FUEL_RATE_LPH * 4, 6.18f)
        buf.putFloat(TelemetrySnapshot.OFF_SLOTS + TelemetrySnapshot.SLOT_EV_CELL_DELTA_MV * 4, 18.0f)

        val vinBytes = "93YBSR7RHCJ923018".toByteArray(Charsets.US_ASCII)
        for (i in vinBytes.indices) {
            buf.put(TelemetrySnapshot.OFF_VIN + i, vinBytes[i])
        }

        val dtcBytes = "P0171,P0300".toByteArray(Charsets.US_ASCII)
        for (i in dtcBytes.indices) {
            buf.put(TelemetrySnapshot.OFF_DTC + i, dtcBytes[i])
        }

        val reader = TelemetryPageReader(buf)
        val snap = TelemetrySnapshot()
        assertTrue(reader.readInto(snap))

        assertEquals(12, snap.seq)
        assertEquals(1_730_000_123_456L, snap.timestampMs)
        assertEquals(TelemetrySnapshot.STATE_LIVE, snap.connState)
        assertEquals(5, snap.protocolCode)
        assertEquals(14.5f, snap.txHz, 0.01f)
        assertEquals(2, snap.dtcCount)
        assertTrue(snap.isClosedLoop)
        assertTrue(snap.isBrcRecording)
        assertFalse(snap.isDfco)
        assertEquals(3250.5f, snap.rpm, 0.01f)
        assertEquals(4.72f, snap.injPulseMs, 0.01f)
        assertEquals(6.18f, snap.fuelRateLph, 0.01f)
        assertEquals("93YBSR7RHCJ923018", snap.vin)
        assertEquals("P0171,P0300", snap.dtcs)
    }

    @Test
    fun rejectsOddSeqLockInProgress() {
        val buf = ByteBuffer.allocateDirect(TelemetrySnapshot.PAGE_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(TelemetrySnapshot.OFF_MAGIC, TelemetrySnapshot.MAGIC)
        buf.putInt(TelemetrySnapshot.OFF_SEQ, 7) // odd = writer active

        val reader = TelemetryPageReader(buf)
        val snap = TelemetrySnapshot()
        assertFalse(reader.readInto(snap, maxRetries = 2))
    }
}
