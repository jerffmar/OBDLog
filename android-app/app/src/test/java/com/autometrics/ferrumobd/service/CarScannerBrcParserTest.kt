package com.autometrics.ferrumobd.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CarScannerBrcParserTest {
    private fun write7BitString(out: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        var len = b.size
        while (true) {
            var byte = len and 0x7F
            len = len ushr 7
            if (len != 0) byte = byte or 0x80
            out.write(byte)
            if (len == 0) break
        }
        out.write(b)
    }

    private fun writeLeInt(out: ByteArrayOutputStream, v: Int) {
        val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v)
        out.write(bb.array())
    }

    private fun writeLeLong(out: ByteArrayOutputStream, v: Long) {
        val bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v)
        out.write(bb.array())
    }

    private fun writeLeDouble(out: ByteArrayOutputStream, v: Double) {
        val bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v)
        out.write(bb.array())
    }

    @Test
    fun parsesSyntheticBrcAndFormatsUploadQuery() {
        val out = ByteArrayOutputStream()
        write7BitString(out, CarScannerBrcParser.BRC_MAGIC)
        writeLeInt(out, 2)
        write7BitString(out, "93YBSR7RHCJ923018")
        write7BitString(out, "Sandero")
        write7BitString(out, "Dacia Sandero II 1.0")
        write7BitString(out, "OBDII")
        val baseMs = 1_744_000_000_000L
        writeLeLong(out, CarScannerBrcParser.DOTNET_TICKS_UNIX_EPOCH + baseMs * 10_000L)

        // Sensor def: RPM (id 12)
        writeLeInt(out, CarScannerBrcParser.MARKER_SENSOR_DEF)
        writeLeInt(out, 12)
        write7BitString(out, "Engine RPM")
        write7BitString(out, "RPM")
        writeLeInt(out, 6)

        // Data point at t=1.0s
        writeLeInt(out, CarScannerBrcParser.MARKER_DATA_POINT)
        writeLeDouble(out, 1.0)
        writeLeInt(out, 12)
        writeLeDouble(out, 2450.0)

        // GPS point at t=1.2s
        writeLeInt(out, CarScannerBrcParser.MARKER_GPS_DATA)
        writeLeDouble(out, 1.2)
        writeLeDouble(out, -5.871787)
        writeLeDouble(out, -35.226130)

        // Second bucket at t=6.0s triggers flush of bucket 0
        writeLeInt(out, CarScannerBrcParser.MARKER_DATA_POINT)
        writeLeDouble(out, 6.0)
        writeLeInt(out, 12)
        writeLeDouble(out, 2800.0)

        var header: BrcHeaderInfo? = null
        val buckets = mutableListOf<BrcBucket>()
        val count = CarScannerBrcParser.streamBuckets(
            ByteArrayInputStream(out.toByteArray()),
            onHeader = { header = it },
            onBucket = { buckets.add(it); true },
        )

        assertEquals(2, count)
        assertNotNull(header)
        assertEquals("93YBSR7RHCJ923018", header!!.vin)
        assertEquals(2450.0, buckets[0].pids["kff100c"]!!, 0.01)
        assertEquals(-5.871787, buckets[0].lat!!, 0.0001)

        val q = CarScannerBrcParser.formatUploadQuery("test@example.com", "ferrum-headunit", "brc_test", buckets[0])
        assertTrue(q.startsWith("/upload?eml=test%40example.com&id=ferrum-headunit&session=brc_test"))
        assertTrue(q.contains("kff100c=2450.00"))
        assertTrue(q.contains("kff1010=-5.871787"))
    }

    @Test
    fun parsesRealSampleBrcIfPresent() {
        val sample = File("../carscanner-logs/2025-04-07 06-26-02.brc")
        if (!sample.exists()) return
        var vin = ""
        val emitted = sample.inputStream().use { input ->
            CarScannerBrcParser.streamBuckets(
                input,
                onHeader = { vin = it.vin },
                onBucket = { it.pids.isNotEmpty() || it.lat != null },
            )
        }
        assertEquals("93YBSR7RHCJ923018", vin)
        assertTrue("Expected > 0 buckets from real .brc file", emitted > 0)
    }
}
