package jp.aimdrive.log.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** ペアリング済みの Bluetooth 機器(車両との紐付け候補) */
data class BtDevice(val address: String, val name: String)

/**
 * Bluetooth でいま接続中の機器(アドレス)を見張る。
 * 車両に紐付けた機器がこの中にあれば「車両と接続中」とする(判定は MainViewModel)。
 * 音楽(A2DP)・通話(ハンズフリー)の接続と、機器そのものの接続(ACL)を見る。
 */
class CarBluetooth(context: Context) {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    private val _connected = MutableStateFlow<Set<String>>(emptySet())
    /** 接続中の機器のアドレス */
    val connected: StateFlow<Set<String>> = _connected.asStateFlow()

    /** 接続の種類ごとの接続中の機器のアドレス */
    private val devices = mutableMapOf<Int, MutableSet<String>>(
        BluetoothProfile.A2DP to mutableSetOf(),
        BluetoothProfile.HEADSET to mutableSetOf(),
        ACL to mutableSetOf(),
    )
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_OFF)
                    if (state != BluetoothAdapter.STATE_ON) clear() else refresh()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ->
                    onChanged(BluetoothProfile.A2DP, intent, intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED,
                        intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_DISCONNECTED)
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ->
                    onChanged(BluetoothProfile.HEADSET, intent, intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED,
                        intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_DISCONNECTED)
                BluetoothDevice.ACTION_ACL_CONNECTED -> onChanged(ACL, intent, connected = true, disconnected = false)
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    // 機器そのものが切れたら、音楽・通話も切れている
                    val address = deviceOf(intent)?.address ?: return
                    synchronized(devices) { devices.values.forEach { it.remove(address) } }
                    publish()
                }
            }
        }
    }

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** 見張りを始める。権限がないときは何もしない(未接続のまま)。権限を得たあとに呼び直してよい。 */
    fun start() {
        if (adapter == null || !hasPermission()) return
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registered = true
        }
        refresh()
    }

    fun stop() {
        if (registered) {
            runCatching { app.unregisterReceiver(receiver) }
            registered = false
        }
    }

    /** ペアリング済みの機器(名前順)。権限がない・Bluetooth がオフのときは空。 */
    @SuppressLint("MissingPermission")
    fun bondedDevices(): List<BtDevice> {
        val a = adapter ?: return emptyList()
        if (!hasPermission()) return emptyList()
        return runCatching { a.bondedDevices.orEmpty() }.getOrDefault(emptySet())
            .map { BtDevice(it.address, runCatching { it.name }.getOrNull().orEmpty().ifEmpty { it.address }) }
            .sortedBy { it.name }
    }

    /** いま接続中の機器を取り直す */
    @SuppressLint("MissingPermission")
    private fun refresh() {
        val a = adapter ?: return
        if (!hasPermission()) return
        if (runCatching { a.isEnabled }.getOrDefault(false).not()) { clear(); return }
        // 機器そのものの接続(公開 API がないので、取れる端末でだけ取る)
        val acl = runCatching { a.bondedDevices.orEmpty() }.getOrDefault(emptySet()).filter { d ->
            runCatching { d.javaClass.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(false)
        }.map { it.address }
        synchronized(devices) { devices.getValue(ACL).apply { clear(); addAll(acl) } }
        publish()
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            runCatching {
                a.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        val list = runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
                        synchronized(devices) {
                            devices.getValue(p).apply { clear(); addAll(list.map { it.address }) }
                        }
                        publish()
                        runCatching { a.closeProfileProxy(p, proxy) }
                    }
                    override fun onServiceDisconnected(p: Int) {}
                }, profile)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceOf(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    @SuppressLint("MissingPermission")
    private fun onChanged(kind: Int, intent: Intent, connected: Boolean, disconnected: Boolean) {
        val address = deviceOf(intent)?.address ?: return
        synchronized(devices) {
            val set = devices.getValue(kind)
            if (connected) set.add(address) else if (disconnected) set.remove(address)
        }
        publish()
    }

    private fun clear() {
        synchronized(devices) { devices.values.forEach { it.clear() } }
        publish()
    }

    private fun publish() {
        _connected.value = synchronized(devices) { devices.values.flatten().toSet() }
    }

    private companion object {
        /** 機器そのものの接続(BluetoothProfile の番号と重ならない値) */
        const val ACL = -1
    }
}
