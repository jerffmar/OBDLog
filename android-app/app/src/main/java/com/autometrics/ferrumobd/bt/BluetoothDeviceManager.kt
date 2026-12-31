package com.autometrics.ferrumobd.bt

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.ParcelUuid
import com.autometrics.ferrumobd.jni.FerrumNative
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Native Android Bluetooth manager talking directly to `com.android.bluetooth`
 * (bypasses the vendor `com.autochips.bluetooth` UI).
 *
 * Separates Media devices (phones/PCs/audio sinks) from OBD-II Bluetooth scanners
 * and supports pairing, unpairing, discovery, discoverability, and A2DP Sink / HFP Client
 * connect/disconnect via reflection on standard Android 10 head-unit profile proxies.
 */
class BluetoothDeviceManager(
    private val context: Context,
    private val onStateChanged: () -> Unit,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? = BluetoothLoopbackBridge.getBluetoothAdapter(context)
    private val discoveredMap = ConcurrentHashMap<String, BluetoothDevice>()
    private val connectedMacs = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var a2dpSinkProxy: BluetoothProfile? = null
    @Volatile
    private var headsetClientProxy: BluetoothProfile? = null
    @Volatile
    private var receiverRegistered = false

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                PROFILE_A2DP_SINK -> a2dpSinkProxy = proxy
                PROFILE_HEADSET_CLIENT -> headsetClientProxy = proxy
            }
            onStateChanged()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                PROFILE_A2DP_SINK -> a2dpSinkProxy = null
                PROFILE_HEADSET_CLIENT -> headsetClientProxy = null
            }
            onStateChanged()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val dev = getDeviceExtra(intent) ?: return
                    val addr = dev.address ?: return
                    discoveredMap[addr] = dev
                    onStateChanged()
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED,
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED,
                BluetoothAdapter.ACTION_STATE_CHANGED,
                BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                -> onStateChanged()
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    getDeviceExtra(intent)?.address?.let { connectedMacs.add(it) }
                    onStateChanged()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    getDeviceExtra(intent)?.address?.let { connectedMacs.remove(it) }
                    onStateChanged()
                }
            }
        }
    }

    fun start() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        }
        runCatching { adapter?.getProfileProxy(context, profileListener, PROFILE_A2DP_SINK) }
        runCatching { adapter?.getProfileProxy(context, profileListener, PROFILE_HEADSET_CLIENT) }
    }

    fun stop() {
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        runCatching { stopDiscovery() }
        a2dpSinkProxy?.let { p -> runCatching { adapter?.closeProfileProxy(PROFILE_A2DP_SINK, p) } }
        headsetClientProxy?.let { p -> runCatching { adapter?.closeProfileProxy(PROFILE_HEADSET_CLIENT, p) } }
        a2dpSinkProxy = null
        headsetClientProxy = null
    }

    @SuppressLint("MissingPermission")
    fun getAdapterSummary(): Triple<Boolean, String, Boolean> {
        val a = adapter ?: return Triple(false, "Bluetooth indisponível", false)
        val enabled = runCatching { a.isEnabled }.getOrDefault(false)
        val name = runCatching { a.name }.getOrNull().orEmpty().ifBlank { "OBDLog BT" }
        val discovering = runCatching { a.isDiscovering }.getOrDefault(false)
        return Triple(enabled, name, discovering)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun setBluetoothEnabled(enabled: Boolean): Boolean {
        val a = adapter ?: return false
        return runCatching {
            if (enabled) a.enable() else a.disable()
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val a = adapter ?: return false
        if (!runCatching { a.isEnabled }.getOrDefault(false)) return false
        discoveredMap.clear()
        return runCatching {
            if (a.isDiscovering) a.cancelDiscovery()
            a.startDiscovery()
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        runCatching {
            if (adapter?.isDiscovering == true) {
                adapter.cancelDiscovery()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun makeDiscoverable(activity: Activity, durationSeconds: Int = 120) {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, durationSeconds)
        }
        runCatching { activity.startActivity(intent) }
    }

    @SuppressLint("MissingPermission")
    fun pairDevice(address: String): Boolean {
        val a = adapter ?: return false
        return runCatching {
            if (a.isDiscovering) a.cancelDiscovery()
            val dev = a.getRemoteDevice(address)
            dev.createBond()
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun unpairDevice(address: String): Boolean {
        val a = adapter ?: return false
        return runCatching {
            val dev = a.getRemoteDevice(address)
            val method = dev.javaClass.getMethod("removeBond")
            (method.invoke(dev) as? Boolean) ?: true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun connectMediaDevice(address: String): Boolean {
        val a = adapter ?: return false
        val dev = runCatching { a.getRemoteDevice(address) }.getOrNull() ?: return false
        val a2dpOk = invokeProxyDeviceMethod(a2dpSinkProxy, "connect", dev)
        val hfpOk = invokeProxyDeviceMethod(headsetClientProxy, "connect", dev)
        return a2dpOk || hfpOk
    }

    @SuppressLint("MissingPermission")
    fun disconnectMediaDevice(address: String): Boolean {
        val a = adapter ?: return false
        val dev = runCatching { a.getRemoteDevice(address) }.getOrNull() ?: return false
        val a2dpOk = invokeProxyDeviceMethod(a2dpSinkProxy, "disconnect", dev)
        val hfpOk = invokeProxyDeviceMethod(headsetClientProxy, "disconnect", dev)
        connectedMacs.remove(address)
        return a2dpOk || hfpOk
    }

    fun toggleDeviceCategory(address: String, current: BluetoothDeviceCategory) {
        val next = if (current == BluetoothDeviceCategory.MEDIA) {
            BluetoothDeviceCategory.OBD_SCANNER
        } else {
            BluetoothDeviceCategory.MEDIA
        }
        prefs.edit().putString(overrideKey(address), next.name).apply()
        onStateChanged()
    }

    @SuppressLint("MissingPermission")
    fun buildDeviceLists(): Pair<List<BondedAdapterItem>, List<BondedAdapterItem>> {
        val a = adapter ?: return emptyList<BondedAdapterItem>() to emptyList()
        val combined = LinkedHashMap<String, BluetoothDevice>()

        val bonded = runCatching { a.bondedDevices }.getOrNull().orEmpty()
        for (dev in bonded) {
            val addr = dev.address ?: continue
            combined[addr] = dev
        }
        for ((addr, dev) in discoveredMap) {
            combined.putIfAbsent(addr, dev)
        }

        val proxyConnected = queryConnectedFromProxies()
        val media = mutableListOf<BondedAdapterItem>()
        val scanners = mutableListOf<BondedAdapterItem>()

        for ((addr, dev) in combined) {
            val name = runCatching { dev.name }.getOrNull().orEmpty().ifBlank { "Dispositivo Bluetooth" }
            val majorClass = runCatching { dev.bluetoothClass?.majorDeviceClass ?: 0 }.getOrDefault(0)
            val isBle = runCatching { dev.type == BluetoothDevice.DEVICE_TYPE_LE }.getOrDefault(false)
            val isBonded = runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
            val isConnected = connectedMacs.contains(addr) || proxyConnected.contains(addr)

            val uuids: Array<ParcelUuid>? = runCatching { dev.uuids }.getOrNull()
            val hasA2dpOrHfp = uuids?.any { it.uuid == UUID_A2DP_SOURCE || it.uuid == UUID_A2DP_SINK || it.uuid == UUID_HFP || it.uuid == UUID_HFP_AG } == true
            val hasSppOnly = uuids?.any { it.uuid == UUID_SPP } == true && !hasA2dpOrHfp

            val overrideCat = readOverrideCategory(addr)
            val category = BluetoothClassifier.classify(
                name = name,
                majorClass = majorClass,
                hasA2dpOrHfp = hasA2dpOrHfp,
                hasSppOnly = hasSppOnly,
                overrideCategory = overrideCat,
            )
            val classLabel = BluetoothClassifier.deviceClassLabel(majorClass, category)
            val risk = if (category == BluetoothDeviceCategory.OBD_SCANNER) {
                FerrumNative.assessAdapter(name, addr, if (isBle) 1 else 0)
            } else {
                FerrumNative.assessAdapter("Media Device", addr, 0)
            }

            val item = BondedAdapterItem(
                name = name,
                address = addr,
                risk = risk,
                isBlePreferred = isBle,
                category = category,
                isBonded = isBonded,
                isConnected = isConnected,
                deviceClassLabel = classLabel,
            )
            if (category == BluetoothDeviceCategory.MEDIA) {
                media.add(item)
            } else {
                scanners.add(item)
            }
        }

        val comparator = compareByDescending<BondedAdapterItem> { it.isConnected }
            .thenByDescending { it.isBonded }
            .thenBy { it.name.lowercase() }

        return media.sortedWith(comparator) to scanners.sortedWith(comparator)
    }

    @SuppressLint("MissingPermission")
    private fun queryConnectedFromProxies(): Set<String> {
        val out = HashSet<String>()
        for (proxy in listOfNotNull(a2dpSinkProxy, headsetClientProxy)) {
            runCatching {
                for (dev in proxy.connectedDevices) {
                    dev.address?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun invokeProxyDeviceMethod(proxy: BluetoothProfile?, methodName: String, dev: BluetoothDevice): Boolean {
        proxy ?: return false
        return runCatching {
            val method = proxy.javaClass.getMethod(methodName, BluetoothDevice::class.java)
            (method.invoke(proxy, dev) as? Boolean) ?: false
        }.getOrDefault(false)
    }

    fun getLastObdScannerMac(): String? = prefs.getString(KEY_LAST_OBD_MAC, null)

    fun saveLastObdScanner(address: String, name: String, isBle: Boolean) {
        prefs.edit()
            .putString(KEY_LAST_OBD_MAC, address)
            .putString(KEY_LAST_OBD_NAME, name)
            .putBoolean(KEY_LAST_OBD_BLE, isBle)
            .apply()
    }

    private fun readOverrideCategory(address: String): BluetoothDeviceCategory? {
        val raw = prefs.getString(overrideKey(address), null) ?: return null
        return runCatching { BluetoothDeviceCategory.valueOf(raw) }.getOrNull()
    }

    private fun overrideKey(address: String): String = "cat_${address.uppercase()}"

    @Suppress("DEPRECATION")
    private fun getDeviceExtra(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    companion object {
        private const val PREFS_NAME = "obdlog_bt_prefs"
        private const val KEY_LAST_OBD_MAC = "last_obd_mac"
        private const val KEY_LAST_OBD_NAME = "last_obd_name"
        private const val KEY_LAST_OBD_BLE = "last_obd_ble"
        private const val PROFILE_A2DP_SINK = 11
        private const val PROFILE_HEADSET_CLIENT = 16

        private val UUID_SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private val UUID_A2DP_SOURCE = UUID.fromString("0000110A-0000-1000-8000-00805F9B34FB")
        private val UUID_A2DP_SINK = UUID.fromString("0000110B-0000-1000-8000-00805F9B34FB")
        private val UUID_HFP = UUID.fromString("0000111E-0000-1000-8000-00805F9B34FB")
        private val UUID_HFP_AG = UUID.fromString("0000111F-0000-1000-8000-00805F9B34FB")
    }
}
