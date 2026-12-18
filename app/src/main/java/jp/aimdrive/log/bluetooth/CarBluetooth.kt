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

/**
 * 車両(カーナビ・カーオーディオ)と Bluetooth でつながっているかを見張る。
 * 車載機は音楽(A2DP)か通話(ハンズフリー)のどちらかでつながるので、そのどちらかで
 * 接続中の機器が1台でもあれば「接続中」とする。
 */
class CarBluetooth(context: Context) {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** プロファイルごとの接続中の機器のアドレス */
    private val devices = mutableMapOf<Int, MutableSet<String>>(
        BluetoothProfile.A2DP to mutableSetOf(),
        BluetoothProfile.HEADSET to mutableSetOf(),
    )
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.STATE_OFF)
                    if (state != BluetoothAdapter.STATE_ON) clear() else refresh()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> onProfileChanged(BluetoothProfile.A2DP, intent)
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> onProfileChanged(BluetoothProfile.HEADSET, intent)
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

    /** いま接続中の機器を取り直す */
    @SuppressLint("MissingPermission")
    private fun refresh() {
        val a = adapter ?: return
        if (!hasPermission()) return
        if (runCatching { a.isEnabled }.getOrDefault(false).not()) { clear(); return }
        for (profile in devices.keys) {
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

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun onProfileChanged(profile: Int, intent: Intent) {
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val address = device?.address ?: return
        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
        synchronized(devices) {
            val set = devices.getValue(profile)
            if (state == BluetoothProfile.STATE_CONNECTED) set.add(address)
            else if (state == BluetoothProfile.STATE_DISCONNECTED) set.remove(address)
        }
        publish()
    }

    private fun clear() {
        synchronized(devices) { devices.values.forEach { it.clear() } }
        publish()
    }

    private fun publish() {
        _connected.value = synchronized(devices) { devices.values.any { it.isNotEmpty() } }
    }
}
