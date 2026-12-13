package net.neet.zoom.core.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

data class PileDevice(
    val name: String,
    val address: String,
    val bonded: Boolean,
)

/**
 * 家充桩。目前支持均悦充（JOYCHARGE）的桩：手机用蓝牙直连桩，给桩发指令来启动和停止充电。
 */
data class PileState(
    val scanning: Boolean = false,
    val pairing: Boolean = false,
    val pin: String = "",
    val rememberPin: Boolean = true,
    val devices: List<PileDevice> = emptyList(),
    val boundName: String = "",
    val boundAddress: String = "",
    /** 插上充电枪后自动让充电桩开始供电。 */
    val autoStart: Boolean = false,
    /** 均悦充启动充电时会带上账号手机号，这里照着带上。 */
    val phone: String = "",
    val busy: Boolean = false,
    val connector: ConnectorState = ConnectorState.UNKNOWN,
    val status: String = "",
)

@Singleton
class PileAuth @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("zoom_pile", Context.MODE_PRIVATE)
    private val helper = BluetoothPairHelper(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scanCallback: ScanCallback? = null
    private var scanJob: Job? = null
    private var autoJob: Job? = null
    private var gunConnected = false
    private var vehicleCharging = false

    private val _state = MutableStateFlow(
        PileState(
            pin = prefs.getString(PIN, "").orEmpty(),
            rememberPin = prefs.getBoolean(REMEMBER, true),
            boundAddress = prefs.getString(MAC, "").orEmpty(),
            boundName = prefs.getString(NAME, "").orEmpty(),
            autoStart = prefs.getBoolean(AUTO, false),
            phone = prefs.getString(PHONE, "").orEmpty(),
        ),
    )
    val state: StateFlow<PileState> = _state.asStateFlow()

    /** 后台自动操作的结果，需要单独提醒用户的走这里。 */
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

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

    fun setPhone(phone: String) {
        val digits = phone.filter(Char::isDigit).take(20)
        _state.update { it.copy(phone = digits) }
        prefs.edit().putString(PHONE, digits).apply()
    }

    fun setAutoStart(on: Boolean) {
        prefs.edit().putBoolean(AUTO, on).apply()
        _state.update { it.copy(autoStart = on) }
        if (on && _state.value.boundAddress.isBlank()) startScan()
        onGun(gunConnected, vehicleCharging)
    }

    /** 导入备份后重新从盘上读一遍。 */
    fun reload() {
        _state.update {
            it.copy(
                pin = prefs.getString(PIN, "").orEmpty(),
                rememberPin = prefs.getBoolean(REMEMBER, true),
                boundAddress = prefs.getString(MAC, "").orEmpty(),
                boundName = prefs.getString(NAME, "").orEmpty(),
                autoStart = prefs.getBoolean(AUTO, false),
                phone = prefs.getString(PHONE, "").orEmpty(),
            )
        }
        onGun(gunConnected, vehicleCharging)
    }

    /**
     * 车况每变一次充电枪状态就调一次。插着枪又没在充电时安排自动启动；拔枪后重新计数。
     * 连不上或被桩拒绝时隔一阵再试，最多试 [AUTO_ATTEMPTS] 次。
     */
    fun onGun(connected: Boolean, charging: Boolean) {
        gunConnected = connected
        vehicleCharging = charging
        autoJob?.cancel()
        autoJob = null
        val s = _state.value
        if (!connected || charging || !s.autoStart || s.boundAddress.isBlank()) return
        autoJob = scope.launch {
            repeat(AUTO_ATTEMPTS) { attempt ->
                if (attempt > 0) delay(AUTO_RETRY_MS)
                if (!gunConnected || vehicleCharging) return@launch
                if (startCharge(auto = true) == STARTED) {
                    _notices.tryEmit("已自动启动家充桩充电")
                    return@launch
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val adapter = adapter() ?: return setStatus("本机不支持蓝牙")
        if (!adapter.isEnabled) return setStatus("请先打开手机蓝牙")
        val scanner = adapter.bluetoothLeScanner ?: return setStatus("无法开始搜索")
        stopScan()
        _state.update {
            it.copy(scanning = true, devices = bondedDevices(adapter), status = "正在搜索附近的充电桩…")
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = result.scanRecord?.deviceName
                    ?: runCatching { device.name }.getOrNull()
                    ?: return
                upsert(device, name)
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                setStatus("搜索充电桩失败（$errorCode）")
            }
        }
        scanCallback = callback
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        if (runCatching { scanner.startScan(null, settings, callback) }.isFailure) {
            stopScan()
            return setStatus("无法开始搜索")
        }
        scanJob = scope.launch {
            delay(SCAN_DURATION_MS)
            stopScan()
            _state.update {
                it.copy(status = if (it.devices.isEmpty()) "没有发现充电桩，请靠近后重试" else "请选择充电桩")
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        scanCallback?.let { cb -> runCatching { adapter()?.bluetoothLeScanner?.stopScan(cb) } }
        scanCallback = null
        _state.update { it.copy(scanning = false) }
    }

    /** 把选中的设备记为充电桩；手机还没和它配对过的话先配对。 */
    fun bind(address: String) {
        stopScan()
        val device = _state.value.devices.firstOrNull { it.address == address } ?: return
        remember(address, device.name)
        if (device.bonded) {
            bound()
        } else {
            scope.launch { if (pair(address).startsWith("配对成功")) bound() }
        }
    }

    suspend fun pair(address: String): String {
        val device = runCatching { adapter()?.getRemoteDevice(address) }.getOrNull()
            ?: return "本机不支持蓝牙"
        val name = runCatching { device.name?.ifBlank { null } }.getOrNull() ?: address
        if (runCatching { device.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED) {
            remember(address, name)
            return "配对成功，充电桩已绑定"
        }
        stopScan()
        _state.update { it.copy(pairing = true, status = "正在配对…") }
        val result = suspendCancellableCoroutine { cont ->
            helper.pair(device, _state.value.pin) { r ->
                if (cont.isActive) cont.resume(r)
            }
            cont.invokeOnCancellation { helper.cancel() }
        }
        val failure = when (result) {
            is BluetoothPairHelper.Result.AlreadyBonded,
            is BluetoothPairHelper.Result.Success,
            -> null
            is BluetoothPairHelper.Result.Failed -> result.reason
            is BluetoothPairHelper.Result.Timeout -> "配对超时"
        }
        if (failure == null) remember(address, name)
        val message = failure ?: "配对成功，充电桩已绑定"
        _state.update { it.copy(pairing = false, status = message) }
        return message
    }

    /** 桩在充电就停止，否则启动。 */
    fun toggleCharge() {
        if (_state.value.busy) return
        val stop = _state.value.connector == ConnectorState.CHARGING
        scope.launch { if (stop) stopCharge() else startCharge(auto = false) }
    }

    private suspend fun startCharge(auto: Boolean): String {
        val s = _state.value
        if (s.boundAddress.isBlank()) return "请先绑定充电桩"
        if (s.busy) return "充电桩正在处理其他指令"
        _state.update { it.copy(busy = true, status = "正在连接充电桩…") }
        var message = "操作被中断"
        try {
            message = withPile(s.boundAddress, allowPair = !auto) { session ->
                session.request(PileFrame.connectorState(), PileFrame.CONNECTOR_STATE, ::applyPushedState).fold(
                    { query ->
                        val connector = PileFrame.connectorState(query)
                        _state.update { it.copy(connector = connector) }
                        when (connector) {
                            ConnectorState.READY ->
                                session.request(
                                    PileFrame.start(System.currentTimeMillis() / 1000, s.phone),
                                    PileFrame.START_RESULT,
                                    ::applyPushedState,
                                ).fold(
                                    { reply ->
                                        if (PileFrame.startAccepted(reply)) {
                                            _state.update { it.copy(connector = ConnectorState.CHARGING) }
                                            STARTED
                                        } else {
                                            "充电桩拒绝了启动请求"
                                        }
                                    },
                                    { it.message ?: "充电桩没有响应" },
                                )
                            ConnectorState.CHARGING -> "充电桩已经在充电"
                            ConnectorState.IDLE -> "充电枪未连接"
                            ConnectorState.UNKNOWN -> "无法识别充电桩的状态"
                        }
                    },
                    { it.message ?: "充电桩没有响应" },
                )
            }
        } finally {
            _state.update { it.copy(busy = false, status = message) }
        }
        return message
    }

    private suspend fun stopCharge(): String {
        val s = _state.value
        if (s.boundAddress.isBlank()) return "请先绑定充电桩"
        if (s.busy) return "充电桩正在处理其他指令"
        _state.update { it.copy(busy = true, status = "正在连接充电桩…") }
        var message = "操作被中断"
        try {
            message = withPile(s.boundAddress, allowPair = false) { session ->
                session.request(PileFrame.currentOrder(), PileFrame.ORDER, ::applyPushedState).fold(
                    { reply ->
                        val order = PileFrame.orderId(reply)
                        if (order.isBlank()) {
                            "充电桩没有进行中的充电"
                        } else {
                            session.request(PileFrame.stop(order), PileFrame.STOP_RESULT, ::applyPushedState).fold(
                                { if (PileFrame.stopAccepted(it)) STOPPED else "充电桩拒绝了停止请求" },
                                { it.message ?: "充电桩没有响应" },
                            )
                        }
                    },
                    { it.message ?: "充电桩没有响应" },
                )
            }
        } finally {
            _state.update {
                it.copy(
                    busy = false,
                    status = message,
                    connector = if (message == STOPPED) ConnectorState.READY else it.connector,
                )
            }
        }
        return message
    }

    /** 连上充电桩执行 [block]，结束时断开。返回给用户看的说明。 */
    private suspend fun withPile(
        address: String,
        allowPair: Boolean,
        block: suspend (PileSession) -> String,
    ): String {
        val bonded = runCatching { adapter()?.getRemoteDevice(address)?.bondState }
            .getOrNull() == BluetoothDevice.BOND_BONDED
        if (!bonded) {
            // 后台自动触发时不发起配对：那可能弹出系统配对框，用户并不知道是怎么回事。
            if (!allowPair) return "充电桩还没有配对，请先在充电桩设置里完成配对"
            val failure = pair(address).takeIf { !it.startsWith("配对成功") }
            if (failure != null) return failure
        }
        val session = PileBleLink(context).connect(address).getOrElse { return it.message ?: "连接充电桩失败" }
        return try {
            block(session)
        } finally {
            session.close()
        }
    }

    private fun remember(address: String, name: String) {
        prefs.edit().putString(MAC, address).putString(NAME, name).apply()
        if (_state.value.rememberPin) prefs.edit().putString(PIN, _state.value.pin).apply()
        _state.update { it.copy(boundAddress = address, boundName = name) }
    }

    private fun bound() {
        _state.update { it.copy(devices = emptyList(), status = "已绑定充电桩") }
        onGun(gunConnected, vehicleCharging)
    }

    @SuppressLint("MissingPermission")
    private fun bondedDevices(adapter: BluetoothAdapter): List<PileDevice> {
        val devices = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        return devices.map { PileDevice(it.name?.ifBlank { null } ?: it.address, it.address, bonded = true) }
            .sortedBy { it.name.lowercase() }
    }

    @SuppressLint("MissingPermission")
    private fun upsert(device: BluetoothDevice, name: String) {
        val address = device.address ?: return
        val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        _state.update { s ->
            val devices = s.devices.filter { it.address != address } + PileDevice(name, address, bonded)
            s.copy(
                devices = devices.sortedWith(
                    compareByDescending<PileDevice> { it.bonded }.thenBy { it.name.lowercase() },
                ),
            )
        }
    }

    private fun setStatus(message: String) {
        _state.update { it.copy(status = message) }
    }

    /** 桩在同一次会话里主动上报的枪状态，直接反映到界面，不用等下一次查询。 */
    private fun applyPushedState(reply: PileReply) {
        if (reply.type == PileFrame.CONNECTOR_STATE) {
            _state.update { it.copy(connector = PileFrame.connectorState(reply)) }
        }
    }

    private fun adapter(): BluetoothAdapter? {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter
    }

    private companion object {
        const val PIN = "pin"
        const val REMEMBER = "remember"
        const val MAC = "mac"
        const val NAME = "name"
        const val AUTO = "auto"
        const val PHONE = "phone"

        const val SCAN_DURATION_MS = 12_000L
        const val AUTO_ATTEMPTS = 3
        const val AUTO_RETRY_MS = 30_000L
        const val STARTED = "已启动充电"
        const val STOPPED = "已停止充电"
    }
}
