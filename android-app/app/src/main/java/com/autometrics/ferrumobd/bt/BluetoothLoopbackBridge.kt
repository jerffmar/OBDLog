package com.autometrics.ferrumobd.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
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

data class BondedAdapterItem(
    val name: String,
    val address: String,
    val risk: AdapterRiskInfo,
    val isBlePreferred: Boolean,
)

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
    fun startRfcommBridge(context: Context, macAddress: String): Int {
        close()
        val adapter = getBluetoothAdapter(context)
            ?: throw IllegalStateException("Bluetooth adapter unavailable")
        val device = adapter.getRemoteDevice(macAddress)
        adapter.cancelDiscovery()

        val socket = try {
            device.createRfcommSocketToServiceRecord(SPP_UUID).apply { connect() }
        } catch (_: Exception) {
            device.createInsecureRfcommSocketToServiceRecord(SPP_UUID).apply { connect() }
        }

        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        btSocket = socket
        serverSocket = server
        running.set(true)

        val acceptThread = Thread({
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                tcpSocket = client

                val t1 = Thread({ pump(client.getInputStream(), socket.outputStream) }, "ferrum-tcp-to-bt")
                val t2 = Thread({ pump(socket.inputStream, client.getOutputStream()) }, "ferrum-bt-to-tcp")
                t1.isDaemon = true
                t2.isDaemon = true
                t1.start()
                t2.start()
                t1.join()
                t2.join()
            } catch (_: Exception) {
                // Closed on stop
            } finally {
                close()
            }
        }, "ferrum-bt-loopback")
        acceptThread.isDaemon = true
        acceptThread.start()

        return server.localPort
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

        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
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

    private fun pump(input: InputStream, output: OutputStream) {
        val buf = ByteArray(256)
        try {
            while (running.get()) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
            // Stream closed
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
