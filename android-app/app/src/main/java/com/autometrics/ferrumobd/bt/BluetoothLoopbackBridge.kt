package com.autometrics.ferrumobd.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import android.util.Log
import com.autometrics.ferrumobd.jni.AdapterRiskInfo
import com.autometrics.ferrumobd.jni.FerrumNative
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class BluetoothDeviceCategory {
    MEDIA,
    OBD_SCANNER,
}

data class BondedAdapterItem(
    val name: String,
    val address: String,
    val risk: AdapterRiskInfo,
    val isBlePreferred: Boolean,
    val category: BluetoothDeviceCategory = BluetoothDeviceCategory.OBD_SCANNER,
    val isBonded: Boolean = true,
    val isConnected: Boolean = false,
    val deviceClassLabel: String = "Dispositivo",
)

object BluetoothClassifier {
    private val OBD_KEYWORDS = listOf(
        "obd",
        "elm327",
        "elm",
        "vlink",
        "v-link",
        "vgate",
        "konnwei",
        "icar",
        "carista",
        "viecar",
        "veepeak",
        "bafx",
        "stn11",
        "canbus",
        "obdlink",
    )

    fun classify(
        name: String,
        majorClass: Int,
        hasA2dpOrHfp: Boolean = false,
        hasSppOnly: Boolean = false,
        overrideCategory: BluetoothDeviceCategory? = null,
    ): BluetoothDeviceCategory {
        if (overrideCategory != null) return overrideCategory
        val lower = name.lowercase()
        if (OBD_KEYWORDS.any { lower.contains(it) }) {
            return BluetoothDeviceCategory.OBD_SCANNER
        }
        if (majorClass == BluetoothClass.Device.Major.PHONE ||
            majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
            majorClass == BluetoothClass.Device.Major.COMPUTER ||
            hasA2dpOrHfp
        ) {
            return BluetoothDeviceCategory.MEDIA
        }
        if (hasSppOnly) {
            return BluetoothDeviceCategory.OBD_SCANNER
        }
        return if (name.isNotBlank() && name != "Dispositivo Bluetooth") {
            BluetoothDeviceCategory.MEDIA
        } else {
            BluetoothDeviceCategory.OBD_SCANNER
        }
    }

    fun deviceClassLabel(majorClass: Int, category: BluetoothDeviceCategory): String {
        if (category == BluetoothDeviceCategory.OBD_SCANNER) {
            return "Scanner OBD"
        }
        return when (majorClass) {
            BluetoothClass.Device.Major.PHONE -> "Celular"
            BluetoothClass.Device.Major.COMPUTER -> "Computador"
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Áudio"
            else -> "Mídia"
        }
    }
}

/**
 * Bridges an Android Bluetooth Classic (RFCOMM SPP) or BLE GATT (FFF0/FFE0) ELM327 adapter
 * onto a local loopback TCP socket (`127.0.0.1:<port>`) using fixed 256-byte buffers so the
 * Rust `obd-protocol` state machine runs identically across BT Classic, BLE, and Wi-Fi TCP.
 */
class BluetoothLoopbackBridge : Closeable {
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var tcpSocket: Socket? = null
    @Volatile
    private var btSocket: BluetoothSocket? = null
    @Volatile
    private var bleGatt: BluetoothGatt? = null

    val localPort: Int
        get() = serverSocket?.localPort ?: -1

    @SuppressLint("MissingPermission")
    fun startRfcommBridge(context: Context, macAddress: String, fixedPort: Int = 0): Int {
        close()
        val adapter = getBluetoothAdapter(context)
            ?: throw IllegalStateException("Bluetooth adapter unavailable")
        val device = adapter.getRemoteDevice(macAddress)
        adapter.cancelDiscovery()

        val socket = connectRfcommWithFallback(device)

        val server = ServerSocket().apply {
            if (fixedPort > 0) reuseAddress = true
            bind(java.net.InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), fixedPort), 1)
        }
        btSocket = socket
        serverSocket = server
        running.set(true)
        Log.i(TAG, "Loopback RFCOMM bridge ready on 127.0.0.1:${server.localPort} for $macAddress")

        val acceptThread = Thread({
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                tcpSocket = client
                Log.i(TAG, "Rust core connected to loopback:${server.localPort}")

                val t1 = Thread({ pump(client.getInputStream(), socket.outputStream, "tcp->bt") }, "ferrum-tcp-to-bt")
                val t2 = Thread({ pump(socket.inputStream, client.getOutputStream(), "bt->tcp") }, "ferrum-bt-to-tcp")
                t1.isDaemon = true
                t2.isDaemon = true
                t1.start()
                t2.start()
                t1.join()
                t2.join()
            } catch (e: Exception) {
                Log.w(TAG, "Loopback bridge ended: ${e.message}")
            } finally {
                close()
            }
        }, "ferrum-bt-loopback")
        acceptThread.isDaemon = true
        acceptThread.start()

        return server.localPort
    }

    @SuppressLint("MissingPermission")
    private fun connectRfcommWithFallback(device: BluetoothDevice): BluetoothSocket {
        val attempts: List<Pair<String, () -> BluetoothSocket>> = listOf(
            "SDP secure SPP" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            "SDP insecure SPP" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            "Reflection ch1 secure" to {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            },
            "Reflection ch1 insecure" to {
                val m = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            },
        )
        var lastError: Exception? = null
        for ((label, factory) in attempts) {
            var candidate: BluetoothSocket? = null
            try {
                Log.i(TAG, "RFCOMM attempt [$label] -> ${device.address}")
                candidate = factory()
                candidate.connect()
                Log.i(TAG, "RFCOMM connected via [$label] -> ${device.address}")
                return candidate
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "RFCOMM [$label] failed: ${e.message}")
                runCatching { candidate?.close() }
            }
        }
        throw IllegalStateException(
            "Falha RFCOMM em todas as 4 tentativas (${lastError?.message ?: "erro desconhecido"})"
        )
    }

    @SuppressLint("MissingPermission")
    fun startBleBridge(context: Context, macAddress: String): Int {
        close()
        val adapter = getBluetoothAdapter(context)
            ?: throw IllegalStateException("Bluetooth adapter unavailable")
        val device = adapter.getRemoteDevice(macAddress)

        val rxQueue = ArrayBlockingQueue<ByteArray>(64)
        val readyLatch = CountDownLatch(1)
        val writeChar = AtomicReference<BluetoothGattCharacteristic?>(null)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    close()
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    readyLatch.countDown()
                    return
                }
                val service = gatt.getService(BLE_SERVICE_FFF0)
                    ?: gatt.getService(BLE_SERVICE_FFE0)
                    ?: gatt.services.firstOrNull { svc ->
                        svc.characteristics.any { (it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 }
                    }
                if (service != null) {
                    val notifyChar = service.characteristics.firstOrNull {
                        (it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                    }
                    writeChar.set(
                        service.characteristics.firstOrNull {
                            (it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                        } ?: notifyChar
                    )

                    if (notifyChar != null) {
                        gatt.setCharacteristicNotification(notifyChar, true)
                        val cccd = notifyChar.getDescriptor(CCCD_UUID)
                        if (cccd != null) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                            } else {
                                @Suppress("DEPRECATION")
                                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                @Suppress("DEPRECATION")
                                gatt.writeDescriptor(cccd)
                            }
                        }
                    }
                }
                readyLatch.countDown()
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                rxQueue.offer(value.copyOf())
            }

            @Deprecated("Deprecated in Android 13")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                val data = characteristic.value ?: return
                rxQueue.offer(data.copyOf())
            }
        }

        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        bleGatt = gatt
        readyLatch.await(8, TimeUnit.SECONDS)
        val txChar = writeChar.get() ?: throw IllegalStateException("BLE OBD GATT characteristic not found")

        val server = ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        serverSocket = server
        running.set(true)

        val bridgeThread = Thread({
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                tcpSocket = client

                val rxThread = Thread({
                    val out = client.getOutputStream()
                    while (running.get()) {
                        val chunk = rxQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        out.write(chunk)
                        out.flush()
                    }
                }, "ferrum-ble-to-tcp")
                rxThread.isDaemon = true
                rxThread.start()

                val buf = ByteArray(20)
                val input = client.getInputStream()
                while (running.get()) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    val payload = buf.copyOf(n)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(
                            txChar,
                            payload,
                            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        txChar.value = payload
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(txChar)
                    }
                }
            } catch (_: Exception) {
                // Closed on stop
            } finally {
                close()
            }
        }, "ferrum-ble-loopback")
        bridgeThread.isDaemon = true
        bridgeThread.start()

        return server.localPort
    }

    private fun pump(input: InputStream, output: OutputStream, dir: String) {
        val buf = ByteArray(256)
        var logged = 0
        try {
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                if (logged < 12) {
                    val preview = buildString(n.coerceAtMost(80)) {
                        for (i in 0 until n.coerceAtMost(80)) {
                            val b = buf[i].toInt() and 0xFF
                            when (b) {
                                0x0D -> append("\\r")
                                0x0A -> append("\\n")
                                in 0x20..0x7E -> append(b.toChar())
                                else -> append('.')
                            }
                        }
                    }
                    Log.i(TAG, "$dir ($n B): $preview")
                    logged++
                }
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "pump[$dir] stopped: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        running.set(false)
        runCatching { tcpSocket?.close() }
        runCatching { serverSocket?.close() }
        runCatching { btSocket?.close() }
        runCatching { bleGatt?.close() }
        tcpSocket = null
        serverSocket = null
        btSocket = null
        bleGatt = null
    }

    companion object {
        private const val TAG = "OBDLogBT"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private val BLE_SERVICE_FFF0: UUID = UUID.fromString("0000FFF0-0000-1000-8000-00805F9B34FB")
        private val BLE_SERVICE_FFE0: UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

        fun getBluetoothAdapter(context: Context): BluetoothAdapter? {
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            return mgr?.adapter
        }

        @SuppressLint("MissingPermission")
        fun listBondedAdapters(context: Context): List<BondedAdapterItem> {
            val adapter = getBluetoothAdapter(context) ?: return emptyList()
            val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return emptyList()
            return bonded.map { dev ->
                val name = dev.name ?: "OBD Device"
                val addr = dev.address ?: "00:00:00:00:00:00"
                val isBle = dev.type == BluetoothDevice.DEVICE_TYPE_LE
                val linkKind = if (isBle) 1 else 0
                BondedAdapterItem(
                    name = name,
                    address = addr,
                    risk = FerrumNative.assessAdapter(name, addr, linkKind),
                    isBlePreferred = isBle,
                )
            }.sortedWith(compareBy({ it.risk.highRisk }, { it.risk.suspect }, { it.name }))
        }
    }
}
