package com.autometrics.ferrumobd.service

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class BrcHeaderInfo(
    val version: Int,
    val vin: String,
    val carName: String,
    val profile: String,
    val adapter: String,
    val startTicks: Long,
) {
    val startUnixMs: Long
        get() = (startTicks - CarScannerBrcParser.DOTNET_TICKS_UNIX_EPOCH) / 10_000L
}

data class BrcBucket(
    val timestampMs: Long,
    val lat: Double?,
    val lon: Double?,
    val pids: Map<String, Double>,
)

data class BrcFileEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val useRoot: Boolean,
)

/**
 * Constant-memory (~64 KB heap) streaming parser for Car Scanner `.BRC` v2 binary logs.
 * Matches `ferrum-obd/crates/obd-telemetry/src/brc.rs` byte-for-byte and maps sensor names
 * to Torque query parameters accepted by `collector-rs/src/services/parser.rs`.
 */
object CarScannerBrcParser {
    const val BRC_MAGIC = "CARSCANNERRECORD"
    const val MARKER_SENSOR_DEF = 0x00D56190
    const val MARKER_DATA_POINT = 0x01274350
    const val MARKER_GPS_DATA = 0x1F76FB5C
    const val DOTNET_TICKS_UNIX_EPOCH = 621_355_968_000_000_000L
    const val BUCKET_SECONDS = 5.0

    private const val BUF_SIZE = 65_536

    fun mapSensorToTorqueKey(fullName: String, shortName: String): String? {
        val f = fullName.lowercase(Locale.ROOT)
        val s = shortName.lowercase(Locale.ROOT)
        return when {
            (f.contains("engine rpm") && !f.contains("x1000")) || (s == "rpm" && !f.contains("x1000")) -> "kff100c"
            f.contains("vehicle speed") || s == "speed" -> "kff1001"
            f.contains("coolant") -> "kff1005"
            f.contains("intake air") -> "kff1006"
            f.contains("throttle") -> "kff1250"
            f.contains("engine load") || f.contains("calculated load") -> "k4"
            f.contains("intake manifold") || s == "map" -> "kb"
            f.contains("air flow") || f.contains("maf") -> "k10"
            f.contains("battery") || f.contains("control module") || f.contains("voltage") -> "k42"
            f.contains("fuel level") -> "k2f"
            f.contains("instant fuel rate") || f.contains("inst. fuel rate") || f.contains("fuel rate") -> "kff1257"
            f.contains("ambient") -> "kff1008"
            else -> null
        }
    }

    fun formatUploadQuery(
        email: String,
        deviceId: String,
        sessionId: String,
        bucket: BrcBucket,
    ): String {
        val sb = StringBuilder(256)
        sb.append("/upload?eml=").append(URLEncoder.encode(email, "UTF-8"))
        sb.append("&id=").append(URLEncoder.encode(deviceId, "UTF-8"))
        sb.append("&session=").append(URLEncoder.encode(sessionId, "UTF-8"))
        sb.append("&time=").append(bucket.timestampMs)
        if (bucket.lat != null && bucket.lon != null) {
            sb.append("&kff1010=").append(String.format(Locale.US, "%.6f", bucket.lat))
            sb.append("&kff1011=").append(String.format(Locale.US, "%.6f", bucket.lon))
        }
        for ((k, v) in bucket.pids) {
            sb.append('&').append(k).append('=').append(String.format(Locale.US, "%.2f", v))
        }
        return sb.toString()
    }

    private fun readLeInt(buf: ByteArray, pos: Int): Int {
        return (buf[pos].toInt() and 0xFF) or
            ((buf[pos + 1].toInt() and 0xFF) shl 8) or
            ((buf[pos + 2].toInt() and 0xFF) shl 16) or
            ((buf[pos + 3].toInt() and 0xFF) shl 24)
    }

    private fun readLeLong(buf: ByteArray, pos: Int): Long {
        return ByteBuffer.wrap(buf, pos, 8).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun readLeDouble(buf: ByteArray, pos: Int): Double {
        return ByteBuffer.wrap(buf, pos, 8).order(ByteOrder.LITTLE_ENDIAN).double
    }

    private fun read7BitString(buf: ByteArray, filled: Int, posRef: IntArray): String? {
        var pos = posRef[0]
        var len = 0
        var shift = 0
        while (pos < filled) {
            val b = buf[pos].toInt() and 0xFF
            pos++
            len = len or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
            if (shift >= 28) return null
        }
        if (len < 0 || pos + len > filled) return null
        val str = String(buf, pos, len, Charsets.UTF_8)
        posRef[0] = pos + len
        return str
    }

    /**
     * Streams a `.BRC` v2 file, invoking [onBucket] for each completed 5-second bucket.
     * Returning `false` from [onBucket] aborts streaming early (e.g. network lost).
     */
    fun streamBuckets(
        input: InputStream,
        onHeader: (BrcHeaderInfo) -> Unit = {},
        onBucket: (BrcBucket) -> Boolean,
    ): Int {
        val buf = ByteArray(BUF_SIZE)
        var filled = 0
        var eof = false

        while (filled < 4096 && !eof) {
            val n = input.read(buf, filled, BUF_SIZE - filled)
            if (n <= 0) eof = true else filled += n
        }
        if (filled < 20) return 0

        val posRef = intArrayOf(0)
        val magic = read7BitString(buf, filled, posRef) ?: return 0
        if (!magic.contains(BRC_MAGIC)) return 0
        if (posRef[0] + 4 > filled) return 0
        val version = readLeInt(buf, posRef[0])
        posRef[0] += 4
        val vin = read7BitString(buf, filled, posRef).orEmpty()
        val carName = read7BitString(buf, filled, posRef).orEmpty()
        val profile = read7BitString(buf, filled, posRef).orEmpty()
        val adapter = read7BitString(buf, filled, posRef).orEmpty()
        if (posRef[0] + 8 > filled) return 0
        val startTicks = readLeLong(buf, posRef[0])
        posRef[0] += 8

        val header = BrcHeaderInfo(version, vin, carName, profile, adapter, startTicks)
        onHeader(header)
        val startUnixMs = header.startUnixMs

        val sensorIdToKey = HashMap<Int, String>()
        var currentBucketIdx = -1L
        var bucketLat: Double? = null
        var bucketLon: Double? = null
        val bucketPids = LinkedHashMap<String, Double>()
        var emitted = 0

        fun flushCurrentBucket(): Boolean {
            if (currentBucketIdx < 0L) return true
            if (bucketPids.isEmpty() && (bucketLat == null || bucketLon == null)) return true
            val ts = startUnixMs + (currentBucketIdx * (BUCKET_SECONDS * 1000.0)).toLong()
            val ok = onBucket(BrcBucket(ts, bucketLat, bucketLon, LinkedHashMap(bucketPids)))
            if (ok) emitted++
            bucketLat = null
            bucketLon = null
            bucketPids.clear()
            return ok
        }

        while (true) {
            if (filled - posRef[0] < 1024 && !eof) {
                val remain = filled - posRef[0]
                if (remain > 0) {
                    System.arraycopy(buf, posRef[0], buf, 0, remain)
                }
                posRef[0] = 0
                filled = remain
                while (filled < BUF_SIZE && !eof) {
                    val n = input.read(buf, filled, BUF_SIZE - filled)
                    if (n <= 0) eof = true else filled += n
                }
            }
            val pos = posRef[0]
            if (pos + 4 > filled) break

            when (readLeInt(buf, pos)) {
                MARKER_SENSOR_DEF -> {
                    val cur = intArrayOf(pos + 4)
                    if (cur[0] + 4 > filled) break
                    val sid = readLeInt(buf, cur[0])
                    cur[0] += 4
                    val fullName = read7BitString(buf, filled, cur)
                    val shortName = if (fullName != null) read7BitString(buf, filled, cur) else null
                    if (fullName == null || shortName == null || cur[0] + 4 > filled) {
                        posRef[0] = pos + 1
                        continue
                    }
                    cur[0] += 4 // unit_id
                    val torqueKey = mapSensorToTorqueKey(fullName, shortName)
                    if (torqueKey != null) {
                        sensorIdToKey[sid] = torqueKey
                    }
                    posRef[0] = cur[0]
                }

                MARKER_DATA_POINT -> {
                    if (pos + 24 > filled) break
                    val relTime = readLeDouble(buf, pos + 4)
                    val sid = readLeInt(buf, pos + 12)
                    val value = readLeDouble(buf, pos + 16)
                    posRef[0] = pos + 24
                    val key = sensorIdToKey[sid] ?: continue
                    if (!relTime.isFinite() || relTime < 0.0 || !value.isFinite()) continue
                    val idx = (relTime / BUCKET_SECONDS).toLong()
                    if (currentBucketIdx >= 0L && idx > currentBucketIdx) {
                        if (!flushCurrentBucket()) return emitted
                    }
                    if (idx >= currentBucketIdx) {
                        currentBucketIdx = idx
                    }
                    bucketPids[key] = value
                }

                MARKER_GPS_DATA -> {
                    if (pos + 28 > filled) break
                    val relTime = readLeDouble(buf, pos + 4)
                    val lat = readLeDouble(buf, pos + 12)
                    val lon = readLeDouble(buf, pos + 20)
                    posRef[0] = pos + 28
                    if (!relTime.isFinite() || relTime < 0.0 || !lat.isFinite() || !lon.isFinite()) continue
                    if (lat == 0.0 && lon == 0.0) continue
                    val idx = (relTime / BUCKET_SECONDS).toLong()
                    if (currentBucketIdx >= 0L && idx > currentBucketIdx) {
                        if (!flushCurrentBucket()) return emitted
                    }
                    if (idx >= currentBucketIdx) {
                        currentBucketIdx = idx
                    }
                    bucketLat = lat
                    bucketLon = lon
                }

                else -> {
                    posRef[0] = pos + 1
                }
            }
        }

        flushCurrentBucket()
        return emitted
    }
}

/**
 * Lists and streams `.brc` files from Car Scanner's records folder using direct storage access
 * first, falling back to AOSP `/system/xbin/su 0` (or `su -c`) when scoped/owner permissions apply.
 */
object RootBrcAccess {
    const val RECORDS_DIR = "/sdcard/Android/data/com.ovz.carscanner/files/records"
    private const val SU_BIN = "/system/xbin/su"

    fun listBrcFiles(): List<BrcFileEntry> {
        val dir = File(RECORDS_DIR)
        val direct = runCatching {
            dir.listFiles()?.filter { it.isFile && it.name.endsWith(".brc", ignoreCase = true) }
        }.getOrNull()
        if (!direct.isNullOrEmpty()) {
            return direct
                .map { BrcFileEntry(it.name, it.absolutePath, it.length(), useRoot = false) }
                .sortedByDescending { it.name }
        }
        return listViaRoot()
    }

    private fun listViaRoot(): List<BrcFileEntry> {
        val cmd = if (File(SU_BIN).exists()) {
            listOf(SU_BIN, "0", "ls", "-l", RECORDS_DIR)
        } else {
            listOf("su", "-c", "ls -l $RECORDS_DIR")
        }
        return runCatching {
            val proc = ProcessBuilder(cmd).redirectErrorStream(false).start()
            val out = proc.inputStream.bufferedReader().readLines()
            proc.waitFor()
            val entries = ArrayList<BrcFileEntry>(out.size)
            for (line in out) {
                if (!line.endsWith(".brc", ignoreCase = true)) continue
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size < 8) continue
                val size = parts.getOrNull(4)?.toLongOrNull() ?: continue
                // File name may contain spaces (e.g. "2025-04-07 06-26-02.brc")
                val name = line.substringAfterLast(':').substringAfter(' ', "").trim()
                    .takeIf { it.endsWith(".brc", ignoreCase = true) }
                    ?: parts.takeLast(2).joinToString(" ")
                if (name.endsWith(".brc", ignoreCase = true)) {
                    entries.add(BrcFileEntry(name, "$RECORDS_DIR/$name", size, useRoot = true))
                }
            }
            entries.sortedByDescending { it.name }
        }.getOrDefault(emptyList())
    }

    fun openStream(entry: BrcFileEntry): Pair<InputStream, Process?> {
        if (!entry.useRoot) {
            return FileInputStream(entry.path) to null
        }
        val cmd = if (File(SU_BIN).exists()) {
            listOf(SU_BIN, "0", "cat", entry.path)
        } else {
            listOf("su", "-c", "cat \"${entry.path}\"")
        }
        val proc = ProcessBuilder(cmd).redirectErrorStream(false).start()
        return proc.inputStream to proc
    }
}

/**
 * Low-priority background worker that automatically uploads Car Scanner `.brc` reports
 * to `https://node0.jerffmar.com/upload` (newest files first) and remembers completed file sizes.
 */
object CarScannerBrcSyncWorker {
    private const val TAG = "OBDLogBRC"
    private const val PREFS = "obdlog_brc_sync"

    private val running = AtomicBoolean(false)
    private val wakeObj = Object()
    private var workerThread: Thread? = null

    @Volatile private var baseUrl: String = ""
    @Volatile private var email: String = ""
    @Volatile private var deviceId: String = ""

    val brcFilesTotal = AtomicInteger(0)
    val brcFilesSynced = AtomicInteger(0)
    val brcPointsUploaded = AtomicInteger(0)

    fun startOrWake(
        context: Context,
        targetBaseUrl: String,
        targetEmail: String,
        targetDeviceId: String,
    ) {
        baseUrl = targetBaseUrl.trimEnd('/')
        email = targetEmail.ifBlank { "driver@autometrics.local" }
        deviceId = targetDeviceId.ifBlank { "ferrum-headunit" }

        if (running.compareAndSet(false, true)) {
            val appCtx = context.applicationContext
            workerThread = Thread({ runLoop(appCtx) }, "obdlog-brc-sync").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
                start()
            }
        } else {
            synchronized(wakeObj) { wakeObj.notifyAll() }
        }
    }

    fun stop() {
        running.set(false)
        synchronized(wakeObj) { wakeObj.notifyAll() }
        workerThread?.interrupt()
        workerThread = null
    }

    private fun runLoop(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Let Bluetooth ELM327 handshake settle on startup before reading storage
        try {
            Thread.sleep(8_000L)
        } catch (_: InterruptedException) {
            running.set(false)
            return
        }

        while (running.get()) {
            try {
                if (ObdForegroundService.isNetworkOnline.get() && baseUrl.isNotEmpty()) {
                    val files = RootBrcAccess.listBrcFiles()
                    brcFilesTotal.set(files.size)
                    var syncedCount = 0
                    for (entry in files) {
                        val doneSize = prefs.getLong(entry.name, -1L)
                        if (doneSize == entry.sizeBytes && entry.sizeBytes > 0L) {
                            syncedCount++
                            continue
                        }
                        if (!running.get() || !ObdForegroundService.isNetworkOnline.get()) break

                        val sessionId = "brc_" + entry.name
                            .removeSuffix(".brc")
                            .replace(Regex("[^A-Za-z0-9]"), "")
                            .take(24)

                        var aborted = false
                        var uploadedForFile = 0
                        val (stream, proc) = RootBrcAccess.openStream(entry)
                        try {
                            stream.use { input ->
                                CarScannerBrcParser.streamBuckets(input) { bucket ->
                                    if (!running.get() || !ObdForegroundService.isNetworkOnline.get()) {
                                        aborted = true
                                        return@streamBuckets false
                                    }
                                    val query = CarScannerBrcParser.formatUploadQuery(
                                        email = email,
                                        deviceId = deviceId,
                                        sessionId = sessionId,
                                        bucket = bucket,
                                    )
                                    val ok = sendBucket(baseUrl, query)
                                    if (ok) {
                                        uploadedForFile++
                                        brcPointsUploaded.incrementAndGet()
                                        true
                                    } else {
                                        aborted = true
                                        false
                                    }
                                }
                            }
                        } finally {
                            proc?.destroy()
                        }

                        if (!aborted) {
                            prefs.edit().putLong(entry.name, entry.sizeBytes).apply()
                            syncedCount++
                            Log.i(TAG, "Synced ${entry.name} ($uploadedForFile pts) [$syncedCount/${files.size}]")
                        } else {
                            Log.w(TAG, "Paused at ${entry.name} after $uploadedForFile pts (will retry)")
                            break
                        }
                    }
                    brcFilesSynced.set(syncedCount)
                }
            } catch (e: Exception) {
                Log.w(TAG, "BRC sync loop error: ${e.message}")
            }

            synchronized(wakeObj) {
                try {
                    wakeObj.wait(60_000L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        running.set(false)
    }

    private fun sendBucket(targetBaseUrl: String, query: String): Boolean {
        return try {
            val conn = URL("$targetBaseUrl$query").openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.requestMethod = "GET"
            val code = conn.responseCode
            conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            code == 200
        } catch (_: Exception) {
            false
        }
    }
}
