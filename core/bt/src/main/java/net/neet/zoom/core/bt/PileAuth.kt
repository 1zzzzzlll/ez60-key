package net.neet.zoom.core.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class PileDevice(
    val name: String,
    val address: String,
    val bonded: Boolean,
    val rssi: Int? = null,
)

data class PileState(
    val scanning: Boolean = false,
    val pairing: Boolean = false,
    val pin: String = "",
    val rememberPin: Boolean = true,
    val devices: List<PileDevice> = emptyList(),
    val lastAddress: String = "",
    val lastName: String = "",
    val status: String = "",
)

/**
 * S8 家充桩：经典蓝牙配对即认证，没有应用层协议。
 */
@Singleton
class PileAuth @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("zoom_pile", Context.MODE_PRIVATE)
    private val helper = BluetoothPairHelper(context)
    private var scanReceiver: BroadcastReceiver? = null

    private val _state = MutableStateFlow(
        PileState(
            pin = prefs.getString(PIN, "").orEmpty(),
            rememberPin = prefs.getBoolean(REMEMBER, true),
            lastAddress = prefs.getString(MAC, "").orEmpty(),
            lastName = prefs.getString(NAME, "").orEmpty(),
        ),
    )
    val state: StateFlow<PileState> = _state.asStateFlow()

    fun setPin(pin: String) {
        val digits = pin.filter(Char::isDigit).take(16)
        _state.update { it.copy(pin = digits) }
        if (_state.value.rememberPin) prefs.edit().putString(PIN, digits).apply()
    }

    fun setRemember(on: Boolean) {
        _state.update { it.copy(rememberPin = on) }
        prefs.edit().putBoolean(REMEMBER, on).apply()
        if (!on) prefs.edit().remove(PIN).apply()
        else prefs.edit().putString(PIN, _state.value.pin).apply()
    }

    /** 导入备份后重新从盘上读一遍。 */
    fun reload() {
        _state.update {
            it.copy(
                pin = prefs.getString(PIN, "").orEmpty(),
                rememberPin = prefs.getBoolean(REMEMBER, true),
                lastAddress = prefs.getString(MAC, "").orEmpty(),
                lastName = prefs.getString(NAME, "").orEmpty(),
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val adapter = adapter() ?: run {
            _state.update { it.copy(status = "本机不支持蓝牙") }
            return
        }
        if (!adapter.isEnabled) {
            _state.update { it.copy(status = "请先打开手机蓝牙") }
            return
        }
        stopScan()
        val bonded = bondedDevices(adapter)
        _state.update {
            it.copy(
                scanning = true,
                devices = bonded,
                status = "正在扫描家充桩…",
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device = intent.bluetoothDevice() ?: return
                        val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
                            .takeIf { it != Short.MIN_VALUE }?.toInt()
                        upsert(device, rssi)
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        _state.update { s ->
                            s.copy(
                                scanning = false,
                                status = if (s.devices.isEmpty()) "附近没有发现设备" else "扫描结束",
                            )
                        }
                        unregisterScan()
                    }
                }
            }
        }
        scanReceiver = receiver
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        if (!adapter.startDiscovery()) {
            _state.update { it.copy(scanning = false, status = "无法开始扫描") }
            unregisterScan()
        }
    }

    fun stopScan() {
        runCatching { adapter()?.cancelDiscovery() }
        unregisterScan()
        _state.update { it.copy(scanning = false) }
    }

    @SuppressLint("MissingPermission")
    suspend fun pair(address: String): String {
        val adapter = adapter() ?: return "本机不支持蓝牙"
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: return "无效的蓝牙地址"
        stopScan()
        _state.update { it.copy(pairing = true, status = "正在配对…") }
        val pin = _state.value.pin
        val result = suspendCancellableCoroutine { cont ->
            helper.pair(device, pin) { r ->
                if (cont.isActive) cont.resume(r)
            }
            cont.invokeOnCancellation { helper.cancel() }
        }
        val message = when (result) {
            is BluetoothPairHelper.Result.AlreadyBonded -> {
                remember(device)
                "已经配对过，家充桩已认证"
            }
            is BluetoothPairHelper.Result.Success -> {
                remember(device)
                "配对成功，家充桩已认证"
            }
            is BluetoothPairHelper.Result.Failed -> result.reason
            is BluetoothPairHelper.Result.Timeout -> "配对超时"
        }
        _state.update { it.copy(pairing = false, status = message) }
        return message
    }

    @SuppressLint("MissingPermission")
    private fun remember(device: BluetoothDevice) {
        val name = device.name?.ifBlank { null } ?: device.address
        prefs.edit()
            .putString(MAC, device.address)
            .putString(NAME, name)
            .apply()
        if (_state.value.rememberPin) {
            prefs.edit().putString(PIN, _state.value.pin).apply()
        }
        _state.update {
            it.copy(
                lastAddress = device.address,
                lastName = name,
                devices = it.devices.map { d ->
                    if (d.address == device.address) d.copy(bonded = true, name = name) else d
                }.let { list ->
                    if (list.none { d -> d.address == device.address }) {
                        list + PileDevice(name, device.address, bonded = true)
                    } else list
                },
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun bondedDevices(adapter: BluetoothAdapter): List<PileDevice> {
        return adapter.bondedDevices.orEmpty().map { device ->
            PileDevice(
                name = device.name?.ifBlank { null } ?: device.address,
                address = device.address,
                bonded = true,
            )
        }.sortedBy { it.name.lowercase() }
    }

    @SuppressLint("MissingPermission")
    private fun upsert(device: BluetoothDevice, rssi: Int?) {
        val address = device.address ?: return
        val name = device.name?.ifBlank { null } ?: address
        val bonded = device.bondState == BluetoothDevice.BOND_BONDED
        _state.update { s ->
            val existing = s.devices.indexOfFirst { it.address == address }
            val next = PileDevice(name, address, bonded, rssi)
            val devices = if (existing >= 0) {
                s.devices.toMutableList().also { it[existing] = next }
            } else {
                s.devices + next
            }
            s.copy(devices = devices.sortedWith(compareByDescending<PileDevice> { it.bonded }.thenBy { it.name.lowercase() }))
        }
    }

    private fun unregisterScan() {
        scanReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        scanReceiver = null
    }

    private fun adapter(): BluetoothAdapter? {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    private fun Intent.bluetoothDevice(): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    private companion object {
        const val PIN = "pin"
        const val REMEMBER = "remember"
        const val MAC = "mac"
        const val NAME = "name"
    }
}
