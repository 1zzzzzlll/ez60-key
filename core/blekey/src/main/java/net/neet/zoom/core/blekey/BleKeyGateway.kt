package net.neet.zoom.core.blekey

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.network.client.IovClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.network.json.asObj
import net.neet.zoom.core.network.json.dataText
import net.neet.zoom.core.network.json.deepStr
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.json.unwrapData

enum class BleLinkState { Idle, Scanning, Nearby, Connected, Unavailable }

/** 数字钥匙服务使用的 appId，与 IOV 的 `2c918082…` 不同。 */
private const val DK_APP_ID = "com.cma.yuemaxk"

val BleLinkState.nearCar: Boolean
    get() = this == BleLinkState.Nearby || this == BleLinkState.Connected

interface BleKeyGateway {
    val state: StateFlow<BleLinkState>
    val keyReady: StateFlow<Boolean>
    val keyMac: StateFlow<String>
    /**
     * 这条指令该不该先尝试蓝牙。有钥匙、有 RKE 码、额度还在、手机蓝牙开启，
     * 且当前已发现或连上近车蓝牙（`Nearby` / `Connected`）时才先走蓝牙；
     * 处于 `Idle` / `Scanning` / `Unavailable` 时直接走云端，避免远程控车还要先扫满超时再回落。
     */
    fun canHandle(cmd: ControlCmd, discover: Boolean = false): Boolean
    fun syncFromSession()

    /**
     * 还剩多少次离线控车。为 0 时 [canHandle] 一律为假、控车只能走云端，
     * 界面得能说出这个原因，不然用户只看到「站在车边解锁却要输 PIN」。
     */
    val offlineLeft: StateFlow<Int>

    /**
     * 蓝牙通道整体可用：已鉴权，且离线额度没耗尽。**不含**「这条指令有没有 RKE 码」。
     *
     * 界面要用它把长按降级成单击（见 `ControlCmd.confirmVia`），所以必须是可观察的：
     * [canHandle] 是个瞬时快照，Compose 不会因为它变了而重组。
     */
    val rkeReady: StateFlow<Boolean>

    /** 已鉴权链路的实时 RSSI；未连接或未鉴权为 null。 */
    val connectedRssi: StateFlow<Int?>

    /** 手机确认联网了一次，把数字钥匙的离线额度加满。 */
    fun markOnline()

    suspend fun downloadKey(): Outcome<String>
    suspend fun connect(): Outcome<Unit>
    fun setForeground(foreground: Boolean)
    fun setAutoConnect(enabled: Boolean)
    suspend fun probeNearby(urgent: Boolean = false, force: Boolean = false)

    /**
     * 诊断用：不带地址过滤扫一小会儿，只记录车端服务（fff5）广播的地址与连接属性。
     * 用来分辨「车没在广播」「广播地址变了」「本机的地址过滤没生效」三种情况。
     * 只有诊断构建会调用，正式包不跑。
     */
    suspend fun scanNeighborhoodForDiag(timeoutMs: Long = 2_500)

    /**
     * 无感开闭锁的常驻近场监视：按车钥匙 MAC 注册一个**持续**的低功耗 BLE 扫描，
     * 扫到就尝试握手建链。定时器在 CPU 休眠时不会跑，靠近检测必须交给蓝牙控制器本身。
     */
    fun setPresenceWatch(on: Boolean, fast: Boolean = false)
    fun disconnect()
    suspend fun sendRke(cmd: ControlCmd, discover: Boolean = false): Result<Unit>
}

/** BLE 32 位 RKE 控车码，与云端 cmd 字符串独立。 */
private val RKE_CODES: Map<String, Long> = mapOf(
    "unlockCar" to 16908544L,
    "lockCar" to 16908800L,
    "openTrunk" to 16843008L,
    "closeTrunk" to 16843264L,
    "downWindow" to 16974848L,
    "raiseWindow" to 16974592L,
    "searchCar" to 17039616L,
    "openTail" to 17236224L,
    "closeTail" to 17236480L,
    "startEngine" to 17105152L,
    "stopEngine" to 17105408L,
)

internal fun rkeCode(cmd: ControlCmd): Long? = cmd.ble?.let(RKE_CODES::get)

/** 车端数字钥匙服务的 16 位 UUID。 */
internal val CAR_SERVICE_UUID: UUID = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb")

/** 广播地址类型：0 公共、1 随机；Android 13 起才公开，拿不到时记 ?。 */
internal fun addressTypeOf(device: BluetoothDevice): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { device.addressType.toString() }.getOrDefault("?")
    } else {
        "?"
    }

/** 邻域扫描看到的一台候选设备。 */
internal data class AdvCandidate(val address: String, val rssi: Int)

/**
 * 同一地址只留信号最强的一条，按信号从强到弱排，最多取 [limit] 个。
 * 车边按服务扫描会撞上别的车，先用信号排序、再用鉴权结果确认，见 [AndroidBleKeyGateway]。
 */
internal fun rankCandidates(items: List<AdvCandidate>, limit: Int): List<AdvCandidate> =
    items.groupBy { it.address.uppercase() }
        .map { (address, group) -> AdvCandidate(address, group.maxOf { it.rssi }) }
        .sortedByDescending { it.rssi }
        .take(limit)

internal fun retryableHandshakeFailure(message: String): Boolean =
    message.contains("断开") || message.contains("超时") || message.contains("GATT")

/**
 * 这条指令没走蓝牙时，是哪一道门挡住的。返回 null 表示可以走蓝牙。
 *
 * 判定与 [shouldPreferBle] 是同一份：后者直接以它为真值，日志里写的
 * 「为什么走云端」永远不会和实际选择对不上。
 */
internal fun bleBlockReason(
    cmd: ControlCmd,
    keyReady: Boolean,
    offlineLeft: Int,
    bluetoothEnabled: Boolean,
    state: BleLinkState,
    discover: Boolean = false,
): String? = when {
    rkeCode(cmd) == null -> "no-rke-code"
    !keyReady -> "key-not-ready"
    offlineLeft <= 0 -> "offline-quota-empty"
    !bluetoothEnabled -> "bluetooth-off-or-no-permission"
    !(state.nearCar || discover) -> "not-near-car"
    else -> null
}

internal fun shouldPreferBle(
    cmd: ControlCmd,
    keyReady: Boolean,
    offlineLeft: Int,
    bluetoothEnabled: Boolean,
    state: BleLinkState,
    discover: Boolean = false,
): Boolean = bleBlockReason(cmd, keyReady, offlineLeft, bluetoothEnabled, state, discover) == null

internal fun scanThrottleDelayMs(
    recentStartsMs: List<Long>,
    nowMs: Long,
    windowMs: Long = SCAN_WINDOW_MS,
    maxScansInWindow: Int = MAX_SCANS_IN_WINDOW,
): Long {
    val active = recentStartsMs.filter { nowMs - it in 0 until windowMs }
    if (active.size < maxScansInWindow) return 0L
    val oldest = active.minOrNull() ?: return 0L
    return (windowMs - (nowMs - oldest)).coerceAtLeast(0L)
}

internal const val SCAN_WINDOW_MS = 30_500L
internal const val MAX_SCANS_IN_WINDOW = 5

/**
 * 云端：register → get-share-record → download-share-key，落盘 MAC 和加密钥匙材料。
 * 近车后按 MAC 扫描 → GATT 鉴权，**只有安全通道建好**才标 Connected，否则锁车继续走云端。
 */
@Singleton
class AndroidBleKeyGateway @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: IovClient,
    private val sessions: SessionStore,
    private val store: BleKeyStore,
    private val link: BleKeyLink,
) : BleKeyGateway {
    private val _state = MutableStateFlow(BleLinkState.Idle)
    override val state: StateFlow<BleLinkState> = _state.asStateFlow()

    private val _keyMac = MutableStateFlow(cachedMac())
    override val keyMac: StateFlow<String> = _keyMac.asStateFlow()

    private val _keyReady = MutableStateFlow(_keyMac.value.isNotBlank())
    override val keyReady: StateFlow<Boolean> = _keyReady.asStateFlow()

    private val _offlineLeft = MutableStateFlow(store.offlineCount())
    override val offlineLeft: StateFlow<Int> = _offlineLeft.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val io = Mutex()
    private val keyDownload = Mutex()
    private val scanRateLock = Any()
    private val recentScanStarts = ArrayDeque<Long>()

    @Volatile
    private var isForeground = true

    @Volatile
    private var autoConnect = true

    private val cancelBgScan = AtomicReference<(() -> Unit)?>(null)

    @Volatile
    private var presenceWatch = false

    /** 走动或亮屏时用快速搜索，否则用最省电的搜索。 */
    private val _watchFast = MutableStateFlow(false)

    private var watchJob: Job? = null

    @Volatile
    private var lastAutoProbeAt = 0L

    @Volatile
    private var lastBackgroundProbeAt = 0L

    private var lastSightedDevice: BluetoothDevice? = null
    private var lastSightedAt = 0L

    /**
     * 当前活链路连的是哪个地址。车端用可解析随机地址（RPA）广播时，
     * 未配对的扫描端看到的地址不是钥匙里的 MAC，这里记下真正连上的那个地址，
     * 免得后面每一条指令都以为没连上又重新扫一轮。
     */
    @Volatile
    private var linkedAddress: String = ""

    private fun linkedNow(): Boolean = linkedAddress.isNotBlank() && link.connectedTo(linkedAddress)

    private fun cachedMac(): String = sessions.current()?.carId.orEmpty()
        .takeIf(store::hasKeyMaterial)?.let(store::mac).orEmpty()

    override val rkeReady: StateFlow<Boolean> =
        combine(_state, link.ready, _offlineLeft) { s, ready, left ->
            s == BleLinkState.Connected && ready && left > 0
        }.stateIn(scope, SharingStarted.Eagerly, false)

    override val connectedRssi: StateFlow<Int?> = link.rssi

    init {
        // GATT 掉线只会把 link.ready 打成 false，[_state] 还停在 Connected——
        // 只有 probeNearby / handshake / disconnect 会动它，而 probe 20 秒才跑一轮。
        // 那段时间里首页写着「近车已连接 · 锁车走数字钥匙」，
        // 解锁却因为旧的 canHandle 看 link.ready 而悄悄走云端去要 PIN。两边必须同步。
        scope.launch {
            combine(_state, link.ready, _offlineLeft) { s, ready, left ->
                "state=$s ready=$ready offline=$left"
            }.collect { Diag.i("ble", it) }
        }
        scope.launch {
            link.ready.collect { ready ->
                if (!ready) linkedAddress = ""
                if (ready && _keyMac.value.isNotBlank()) {
                    _state.value = BleLinkState.Connected
                } else if (!ready && _state.value == BleLinkState.Connected) {
                    // 降到 Idle 而不是 Nearby：链路已断，避免未重扫前继续误判为近车，
                    // 同时立即触发一次 reprobe，人还在车边能迅速重连。
                    _state.value = BleLinkState.Idle
                    scheduleReprobe()
                }
            }
        }
        val btReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                        Diag.i("ble", "bluetooth turned off -> disconnect")
                        disconnect()
                    }
                    BluetoothAdapter.STATE_ON -> {
                        if (!autoConnect) return
                        Diag.i("ble", "bluetooth turned on -> probe")
                        scope.launch {
                            if (autoConnect && _keyMac.value.isNotBlank()) {
                                probeNearby(urgent = isForeground, force = true)
                            }
                        }
                    }
                }
            }
        }
        runCatching {
            context.registerReceiver(btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        }
    }

    private fun scheduleReprobe() {
        if (!autoConnect) return
        val now = System.currentTimeMillis()
        if (now - lastAutoProbeAt < REPROBE_GAP_MS) return
        lastAutoProbeAt = now
        scope.launch {
            delay(REPROBE_SETTLE_MS)
            if (autoConnect && !link.ready.value && _keyMac.value.isNotBlank()) {
                probeNearby(urgent = isForeground, force = true)
            }
        }
    }

    /**
     * 离线控车计数器统计的是**离线**次数，手机一联网即重置。
     *
     * 之前只在 [downloadKey] 真正下载成功那一条路径上重置，可那个方法有缓存短路：
     * 钥匙下过一次之后就永远直接返回，`resetOffline` 再也不会执行。
     * 于是「离线 50 次」变成了「这把钥匙一辈子只能蓝牙控车 50 次」，
     * 用满之后 [sendRke] 每次都失败回落云端，站在车边解锁反而要输 PIN，
     * 而且计数落在盘上，重启 App 也好不了。
     */
    override fun markOnline() {
        if (store.refillOffline()) _offlineLeft.value = store.offlineCount()
    }

    override suspend fun downloadKey(): Outcome<String> = keyDownload.withLock { downloadKeyLocked() }

    private suspend fun downloadKeyLocked(): Outcome<String> {
        val session = sessions.current() ?: return Outcome.Err("未登录")
        if (!session.iovReady) {
            return Outcome.Err("未绑定车辆，无法下载数字钥匙")
        }
        // DK 全程只认 IOV userId（get-detail-by-vin.data.userId）。
        val userId = session.iovUserId
        // 旧版只落了 MAC 没落 cardInfoEnc/dkeyEnc，那种缓存鉴权必失败，得重新下。
        store.mac(session.carId)
            .takeIf { it.isNotBlank() && store.hasKeyMaterial(session.carId) }
            ?.let {
                remember(it)
                return Outcome.Ok(it)
            }
        return runCatching {
            DkCrypto.ensureKey(context)
            val serverKey = serverPublicKey(session.token, session.carId)
            var publicKeyId = registerOrReuse(session.token, userId, serverKey)
            val recordId = shareRecordId(session.token, userId, session.carId, serverKey)
                ?: error("云端没有可下载的数字钥匙记录")
            val shareArgs = {
                mapOf(
                    "userId" to userId,
                    "publicKeyId" to publicKeyId,
                    "recordId" to recordId,
                    "protocolType" to "1",
                )
            }
            val downloaded = try {
                postDk("/app-third/api/dk/key/download-share-key", session.token, serverKey, shareArgs())
            } catch (t: Throwable) {
                if (!isSignError(t)) throw t
                store.clearPublicKeyId(userId)
                publicKeyId = registerOrReuse(session.token, userId, serverKey)
                postDk(
                    "/app-third/api/dk/key/download-share-key",
                    session.token,
                    serverKey,
                    mapOf(
                        "userId" to userId,
                        "publicKeyId" to publicKeyId,
                        "recordId" to recordId,
                        "protocolType" to "1",
                    ),
                )
            }
            val data = unwrapData(downloaded)
            val mac = data.str("bleMac", "mac", "macAddress", "bluetoothMac")
                .ifBlank { data.deepStr("bleMac", "mac", "macAddress") }
            if (mac.isBlank()) error("下载成功但未返回蓝牙 MAC")
            if (sessions.current()?.let { it.carId == session.carId && it.iovUserId == userId } != true) {
                error("控车账号或车辆已切换")
            }
            store.saveDownload(session.carId, mac, data.str("keyId"), data.str("cardInfoEnc"), data.str("dkeyEnc"))
            store.resetOffline()
            _offlineLeft.value = store.offlineCount()
            remember(mac)
            mac
        }.fold(
            onSuccess = { Outcome.Ok(it) },
            onFailure = {
                if (it is CancellationException) throw it
                Outcome.Err(friendlyMessage(it, fallback = "数字钥匙下载失败"), it)
            },
        )
    }

    override suspend fun connect(): Outcome<Unit> {
        val mac = when (val d = downloadKey()) {
            is Outcome.Ok -> d.value
            is Outcome.Err -> return d
        }
        return io.withLock {
            ensureLinkedLocked(mac, urgent = true, scanTimeoutMs = SCAN_MANUAL_MS)?.let { Outcome.Err(it) }
                ?: Outcome.Ok(Unit)
        }
    }

    override fun setForeground(foreground: Boolean) {
        isForeground = foreground
        if (foreground) {
            cancelBgScan.get()?.invoke()
        }
    }

    override fun setAutoConnect(enabled: Boolean) {
        autoConnect = enabled
    }

    override fun setPresenceWatch(on: Boolean, fast: Boolean) {
        val modeChanged = fast != _watchFast.value
        if (modeChanged) {
            Diag.i("ble", "watch fast=$fast")
            _watchFast.value = fast
        }
        // 搜索方式变了就重新拉起：新方式立刻生效，不用等手头这次搜索结束。
        if (on == presenceWatch && !(on && modeChanged)) return
        val wasOn = presenceWatch
        presenceWatch = on
        if (on) {
            startWatch()
            if (!wasOn) Diag.i("ble", "presence watch on")
        } else {
            Diag.i("ble", "presence watch off")
            watchJob?.cancel()
            watchJob = null
        }
    }

    private fun startWatch() {
        watchJob?.cancel()
        watchJob = scope.launch {
            try {
                watchLoop()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                // 循环异常退出会让靠近检测静默失效，至少留一条日志；下次探测会重新拉起。
                Diag.w("ble", "watch loop died ${t.javaClass.simpleName}:${t.message}")
            }
        }
    }

    /**
     * 常驻监视循环：一直在「等车出现在广播里」和「尝试建链」之间循环。
     * 扫描本身无超时（由蓝牙控制器持续执行），CPU 休眠期间也能在广播到来时被唤醒。
     */
    private suspend fun watchLoop() {
        var backoffMs = 0L
        var lastWait = ""
        while (presenceWatch) {
            val mac = _keyMac.value
            if (mac.isBlank() || !isBluetoothEnabled()) {
                val reason = "mac=${mac.ifBlank { "none" }} bt=${isBluetoothEnabled()}"
                if (reason != lastWait) {
                    Diag.i("ble", "watch wait $reason")
                    lastWait = reason
                }
                delay(2_000L)
                continue
            }
            lastWait = ""
            if (link.connectedTo(mac)) {
                delay(2_000L)
                continue
            }
            // 省电搜索只在很小一部分时间里监听，站在车边也要等好几秒才发现；
            // 走动或亮屏时换成快速搜索。系统会挂起超长时间的搜索，所以隔一会儿重新开始一次。
            val fast = _watchFast.value
            val rssi = withTimeoutOrNull(WATCH_SCAN_REFRESH_MS) { awaitCarAdvertising(mac, fast) }
            if (rssi == null) {
                delay(1_000L)
                continue
            }
            // 太远就不去握手：中远距离建链既费电又容易失败。
            if (rssi < WATCH_MIN_HANDSHAKE_RSSI) {
                delay(1_000L)
                continue
            }
            val err = io.withLock {
                if (!presenceWatch) return@withLock "watch-off"
                if (link.connectedTo(mac)) return@withLock null
                if (_state.value != BleLinkState.Unavailable) _state.value = BleLinkState.Nearby
                handshake(mac)
            }
            if (err == null) {
                backoffMs = 0L
            } else if (err != "watch-off") {
                backoffMs = if (backoffMs == 0L) 2_000L else (backoffMs * 2).coerceAtMost(10_000L)
                Diag.w("ble", "watch handshake fail $err retry=${backoffMs}ms")
                delay(backoffMs)
            }
        }
    }

    /** 持续扫描直到看到目标 MAC 的广播，返回其 RSSI；无超时，靠取消（关监视/关扫描）退出。 */
    @SuppressLint("MissingPermission")
    private suspend fun awaitCarAdvertising(mac: String, fast: Boolean): Int? {
        val adapter = try {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        } catch (_: SecurityException) {
            null
        }
        if (adapter == null || !adapter.isEnabled) {
            Diag.w("ble", "watch no adapter")
            return null
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            Diag.w("ble", "watch no scanner")
            return null
        }
        Diag.i("ble", "watch scan registering mac=$mac mode=${if (fast) "balanced" else "low-power"}")
        return suspendCancellableCoroutine { cont ->
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (result.device?.address.equals(mac, true) && cont.isActive) {
                        Diag.i("ble", "watch hit rssi=${result.rssi}")
                        runCatching { scanner.stopScan(this) }
                        cont.resume(result.rssi)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    Diag.w("ble", "watch scan failed code=$errorCode")
                    if (cont.isActive) cont.resume(null)
                }
            }
            val filter = ScanFilter.Builder().setDeviceAddress(mac.uppercase()).build()
            val settings = ScanSettings.Builder()
                .setScanMode(if (fast) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_POWER)
                .build()
            runCatching { scanner.startScan(listOf(filter), settings, cb) }
                .onFailure {
                    Diag.w("ble", "watch scan start failed ${it.javaClass.simpleName}")
                    if (cont.isActive) cont.resume(null)
                }
            cont.invokeOnCancellation { runCatching { scanner.stopScan(cb) } }
        }
    }

    override suspend fun probeNearby(urgent: Boolean, force: Boolean) {
        if (force && urgent) {
            cancelBgScan.get()?.invoke()
        }
        io.withLock {
            val now = System.currentTimeMillis()
            val sinceLast = now - lastBackgroundProbeAt
            if (!force && sinceLast < PROBE_DEBOUNCE_MS) {
                Diag.i("ble", "probe skip duplicate gap=${sinceLast}ms")
                return@withLock
            }
            lastBackgroundProbeAt = now
            try {
                probeLocked(urgent = urgent || isForeground)
            } finally {
                if (_state.value == BleLinkState.Scanning) _state.value = BleLinkState.Idle
            }
        }
    }

    private suspend fun probeLocked(urgent: Boolean) {
        if (link.connectedTo(_keyMac.value) || linkedNow()) {
            _state.value = BleLinkState.Connected
            return
        }
        val mac = _keyMac.value.ifBlank {
            when (val d = downloadKey()) {
                is Outcome.Ok -> d.value
                is Outcome.Err -> {
                    if (_state.value != BleLinkState.Unavailable) _state.value = BleLinkState.Idle
                    return
                }
            }
        }
        val timeout = if (urgent) SCAN_FOREGROUND_MS else SCAN_BACKGROUND_MS
        if (scanForCar(mac, urgent = urgent, timeoutMs = timeout) != null) return
        // 手表的界面探测只展示附近有车，用户手动下发蓝牙指令时才建链。
        if (!autoConnect) return
        // 扫到了就顺手把安全通道建起来。之前只标 Nearby 就收手，
        // 所以上车了 zoom 也一直在走云端远控，车端根本没见过钥匙。
        val error = handshake(mac)
        if (autoConnect && error != null && retryableHandshakeFailure(error)) {
            Diag.i("ble", "probe handshake retry: $error")
            delay(HANDSHAKE_RETRY_MS)
            if (scanForCar(mac, urgent = urgent, timeoutMs = timeout) == null && autoConnect) handshake(mac)
        }
    }

    /**
     * 不带地址过滤的短扫描，只记录车端服务（fff5）或钥匙地址的广播。
     * 车边扫不到时靠它区分：车根本没广播 / 广播的地址不是钥匙里那个 / 地址过滤没生效。
     */
    override suspend fun scanNeighborhoodForDiag(timeoutMs: Long) {
        val adapter = try {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        } catch (_: SecurityException) {
            null
        } ?: return
        if (runCatching { !adapter.isEnabled }.getOrDefault(true)) return
        val scanner = adapter.bluetoothLeScanner ?: return
        val target = _keyMac.value
        val total = AtomicInteger()
        // 地址 -> 每次收到的信号强度。每个地址只详细打一条，结束时汇总次数和信号范围。
        val carriers = LinkedHashMap<String, MutableList<Int>>()
        Diag.i("ble", "diag scan start target=${Diag.mac(target)} timeout=${timeoutMs}ms")
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cb = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        total.incrementAndGet()
                        val uuids = result.scanRecord?.serviceUuids.orEmpty()
                        val carSvc = uuids.any { it.uuid == CAR_SERVICE_UUID }
                        val mine = target.isNotBlank() &&
                            result.device.address.equals(target, ignoreCase = true)
                        if (!carSvc && !mine) return
                        val key = result.device.address.uppercase()
                        val prev = carriers[key]
                        if (prev != null) {
                            prev.add(result.rssi)
                            return
                        }
                        carriers[key] = mutableListOf(result.rssi)
                        val services = uuids.joinToString(",") { it.uuid.toString() }
                        val svcData = result.scanRecord?.serviceData?.keys
                            .orEmpty().joinToString(",") { it.uuid.toString() }
                        val mfr = result.scanRecord?.manufacturerSpecificData?.let { data ->
                            (0 until data.size()).joinToString(",") { "0x%04X".format(data.keyAt(it)) }
                        }.orEmpty()
                        Diag.i(
                            "ble",
                            "diag adv addr=${Diag.mac(result.device.address)} mine=$mine carSvc=$carSvc " +
                                "type=${addressTypeOf(result.device)} rssi=${result.rssi} " +
                                "connectable=${result.isConnectable} services=[$services] " +
                                "svcData=[$svcData] mfr=[$mfr]",
                        )
                    }

                    override fun onScanFailed(errorCode: Int) {
                        Diag.w("ble", "diag scan failed code=$errorCode")
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                runCatching { scanner.startScan(null, settings, cb) }
                    .onFailure {
                        Diag.w(
                            "ble",
                            "diag scan start failed ${it.javaClass.simpleName}:${it.message.orEmpty()}",
                        )
                        if (cont.isActive) cont.resume(Unit)
                    }
                cont.invokeOnCancellation { runCatching { scanner.stopScan(cb) } }
            }
        }
        val summary = carriers.entries.joinToString(" ") { (addr, rssis) ->
            "${Diag.mac(addr)}x${rssis.size}(${rssis.min()}-${rssis.max()})"
        }
        Diag.i(
            "ble",
            "diag scan end total=$total carSvcOrMine=${carriers.values.sumOf { it.size }} $summary",
        )
    }

    /** 返回 null 表示已鉴权，否则是失败原因。 */
    private suspend fun handshake(mac: String): String? {
        if (link.connectedTo(mac) || linkedNow()) {
            _state.value = BleLinkState.Connected
            return null
        }
        val material = keyMaterial() ?: run {
            // 材料坏了只能重新下，留着只会次次鉴权失败。
            sessions.current()?.carId?.let(store::clearDownload)
            remember("")
            return "钥匙材料解密失败，请重新下载数字钥匙"
        }
        // 使用扫描返回的设备，保留 Wear OS 为广播地址识别出的 LE 地址类型。
        val scanned = recentlySighted(mac)
        Diag.i("ble", "handshake ${Diag.mac(mac)} fromScan=${scanned != null}")
        val result = link.connect(mac, material, scanned)
        _state.value = if (result.isSuccess) BleLinkState.Connected else BleLinkState.Idle
        if (result.isSuccess) {
            linkedAddress = mac
            Diag.i("ble", "handshake ok")
        } else {
            Diag.w("ble", "handshake fail ${result.exceptionOrNull()?.message}")
        }
        return if (result.isSuccess) null else friendlyMessage(
            result.exceptionOrNull()?.message.orEmpty(),
            result.exceptionOrNull(),
            fallback = "蓝牙钥匙鉴权失败",
        )
    }

    private fun keyMaterial(): DkKeyMaterial? {
        val carId = sessions.current()?.carId.orEmpty()
        if (carId.isBlank()) return null
        val cardInfo = DkCrypto.decryptKeyMaterial(store.cardInfoEnc(carId)) ?: return null
        val dKey = DkCrypto.decryptKeyMaterial(store.dkeyEnc(carId)) ?: return null
        if (cardInfo.size < 16 || dKey.size != 16) return null
        return DkKeyMaterial(
            // cardSEID 与 dk/key/register 注册时使用的 deviceId 保持一致。
            cardSeidHex = dkDeviceId(),
            cardId = cardInfo.copyOfRange(0, 16),
            cardInfo = cardInfo,
            dKey = dKey,
        )
    }

    override fun disconnect() {
        link.close()
        linkedAddress = ""
        _state.value = BleLinkState.Idle
    }

    /**
     * 通道选择看当前是否具备近车蓝牙条件（已发现或已连接、有钥匙、蓝牙开启、额度充足）。
     * 长按降级仍看 [rkeReady]（必须已经鉴权）。
     */
    override fun canHandle(cmd: ControlCmd, discover: Boolean): Boolean {
        val keyReady = _keyReady.value
        val offlineLeft = _offlineLeft.value
        val bluetoothEnabled = isBluetoothEnabled()
        val state = _state.value
        val reason = bleBlockReason(cmd, keyReady, offlineLeft, bluetoothEnabled, state, discover)
        // 走到云端时靠这一行说明是哪道门挡住的；走蓝牙时后面还有 rke 的日志。
        Diag.i(
            "ble",
            "canHandle ${cmd.cloud} discover=$discover state=$state key=$keyReady " +
                "offline=$offlineLeft bt=$bluetoothEnabled → ${reason ?: "ble"}",
        )
        return reason == null
    }

    private fun isBluetoothEnabled(): Boolean = try {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    override fun syncFromSession() {
        val mac = cachedMac()
        if (!_keyMac.value.equals(mac, true)) disconnect()
        remember(mac)
    }

    override suspend fun sendRke(cmd: ControlCmd, discover: Boolean): Result<Unit> {
        val code = rkeCode(cmd)
            ?: return Result.failure(IllegalStateException("${cmd.label}没有对应的蓝牙指令"))
        if (store.offlineCount() <= 0) {
            return Result.failure(IllegalStateException("蓝牙钥匙超过离线使用次数，请将手机联网后再使用"))
        }
        return io.withLock {
            if (!discover && !linkedNow() && !link.connectedTo(_keyMac.value) && !_state.value.nearCar) {
                Diag.i("ble", "rke ${cmd.cloud} skip: state=${_state.value} not near car")
                return@withLock Result.failure(IllegalStateException("当前不在近车蓝牙范围"))
            }
            Diag.i(
                "ble",
                "rke ${cmd.cloud} start state=${_state.value} ready=${link.ready.value} " +
                    "discover=$discover mac=${Diag.mac(_keyMac.value)}",
            )
            val first = attemptRke(code)
            if (first.isSuccess) {
                Diag.i("ble", "rke ${cmd.cloud} ok")
                return@withLock first
            }
            val rejected = first.exceptionOrNull() as? RkeRejected
            if (rejected != null) {
                // 车回了结果码说明链路是好的，千万别断链重连：本车钥匙一断开，
                // 车就当人走了自动落锁，刚解开的门会紧跟着锁上。
                // 刚鉴权完车端常忙着自己的迎宾逻辑，回 code=0，隔一会在同一条连接上补发即可。
                Diag.w("ble", "rke ${cmd.cloud} rejected code=${rejected.code} resend=${REJECT_RESEND_MS}ms")
                delay(REJECT_RESEND_MS)
                val again = attemptRke(code)
                if (again.isSuccess) Diag.i("ble", "rke ${cmd.cloud} ok after resend")
                else Diag.w("ble", "rke ${cmd.cloud} resend-fail ${again.exceptionOrNull()?.message}")
                return@withLock again
            }
            // 附近根本没有车就不要再扫一轮——远程解锁会白白多等 8 秒。
            // 假活连接、握手抖一下、RKE 超时，才值得拆掉重来。
            if (!worthReconnect(first.exceptionOrNull())) {
                Diag.w("ble", "rke ${cmd.cloud} fail ${first.exceptionOrNull()?.message}")
                return@withLock first
            }
            Diag.w("ble", "rke ${cmd.cloud} retry ${first.exceptionOrNull()?.message}")
            dropLink()
            Diag.i("ble", "rke ${cmd.cloud} retry settle=${RECONNECT_SETTLE_MS}ms")
            delay(RECONNECT_SETTLE_MS)
            val second = attemptRke(code)
            if (second.isFailure) {
                Diag.w("ble", "rke ${cmd.cloud} retry-fail ${second.exceptionOrNull()?.message}")
                dropLink()
            } else {
                Diag.i("ble", "rke ${cmd.cloud} ok after retry")
            }
            second
        }
    }

    private suspend fun attemptRke(code: Long): Result<Unit> {
        ensureLinkedLocked(_keyMac.value, urgent = true)?.let {
            return Result.failure(IllegalStateException(it))
        }
        return sendOnLink(code)
    }

    private suspend fun sendOnLink(code: Long): Result<Unit> =
        link.sendRke(code).onSuccess {
            store.decrementOffline()
            _offlineLeft.value = store.offlineCount()
        }

    private fun dropLink() {
        link.close()
        linkedAddress = ""
        if (_state.value != BleLinkState.Unavailable) _state.value = BleLinkState.Idle
    }

    private fun worthReconnect(err: Throwable?): Boolean {
        val m = err?.message.orEmpty()
        if (m.isBlank()) return true
        return m.contains("超时") ||
            m.contains("断开") ||
            m.contains("未连接") ||
            m.contains("未鉴权") ||
            m.contains("鉴权失败") ||
            m.contains("GATT") ||
            m.contains("读写特征") ||
            m.contains("通知")
    }

    /**
     * 已鉴权直接过。否则先扫描再握手。Nearby 也扫：刚掉线多半一下能扫到；
     * 人其实已经走远时，扫不到就尽快回落，别对空地址 connectGatt 干等 20 秒。
     */
    private suspend fun ensureLinkedLocked(
        macHint: String,
        urgent: Boolean,
        scanTimeoutMs: Long = if (urgent) SCAN_URGENT_MS else SCAN_BACKGROUND_MS,
    ): String? {
        val mac = macHint.ifBlank {
            when (val d = downloadKey()) {
                is Outcome.Ok -> d.value
                is Outcome.Err -> return d.message
            }
        }
        if (link.connectedTo(mac) || linkedNow()) {
            _state.value = BleLinkState.Connected
            return null
        }
        if (recentlySighted(mac) == null) {
            val miss = scanForCar(mac, urgent, scanTimeoutMs)
            if (miss != null) {
                // 车端用可解析随机地址（RPA）广播时，未配对的地址过滤永远命中不了；
                // 改按服务 UUID 找候选、用鉴权结果确认是哪一辆，成功即建好安全通道。
                if (bootstrapByService(mac)) return null
                return miss
            }
        }
        return handshake(mac)
    }

    /**
     * 按服务 UUID 扫车、逐个连上鉴权，第一个鉴权通过的就是本车。
     *
     * 车端的钥匙广播可能用可解析随机地址（RPA）：绑定的手机能把它解析回钥匙里的身份地址，
     * 未配对的手表只能看到随机地址，按地址过滤永远扫不到。直接连随机地址仍可配对，
     * 配对后车端会给出身份地址；个别系统仍解析不回时，这条按服务的路径可以一直用。
     *
     * 车边可能还有别的车用同一个服务 UUID，所以已配对的候选排在前面、最多试
     * [BOOTSTRAP_MAX_TRIES] 台，以「本车钥匙鉴权成功」为准，不靠信号强弱认定。
     */
    private suspend fun bootstrapByService(carMac: String): Boolean {
        val material = keyMaterial() ?: run {
            Diag.w("ble", "bootstrap skip: 钥匙材料解密失败")
            return false
        }
        val found = scanCandidatesByService(BOOTSTRAP_SCAN_MS)
        if (found.isEmpty()) {
            Diag.i("ble", "bootstrap no candidate for ${Diag.mac(carMac)}")
            return false
        }
        found.forEach {
            Diag.i("ble", "bootstrap candidate addr=${Diag.mac(it.first.address)} rssi=${it.second}")
        }
        var probed = false
        for ((device, rssi) in found) {
            if (!link.probeKeyService(device)) {
                Diag.i("ble", "bootstrap skip addr=${Diag.mac(device.address)} rssi=$rssi 非数字钥匙服务")
                continue
            }
            probed = true
            Diag.i("ble", "bootstrap try addr=${Diag.mac(device.address)} rssi=$rssi")
            val result = link.connect(
                device.address,
                material,
                device,
                bondTimeoutMs = BOOTSTRAP_BOND_MS,
                connectTimeoutMs = BOOTSTRAP_CONNECT_MS,
            )
            if (result.isSuccess) {
                linkedAddress = device.address
                _state.value = BleLinkState.Connected
                Diag.i("ble", "bootstrap ok addr=${Diag.mac(device.address)}")
                return true
            }
            Diag.w(
                "ble",
                "bootstrap fail addr=${Diag.mac(device.address)} ${result.exceptionOrNull()?.message}",
            )
            dropLink()
        }
        // 有的车端要求先配对才允许连上，探测会全部失败。这时用信号最强的一台试一次配对，
        // 不再对每台都弹配对码。
        if (!probed && found.isNotEmpty()) {
            val (device, rssi) = found.first()
            Diag.i("ble", "bootstrap fallback pair addr=${Diag.mac(device.address)} rssi=$rssi")
            val result = link.connect(
                device.address,
                material,
                device,
                bondTimeoutMs = BOOTSTRAP_BOND_MS,
                connectTimeoutMs = BOOTSTRAP_CONNECT_MS,
            )
            if (result.isSuccess) {
                linkedAddress = device.address
                _state.value = BleLinkState.Connected
                Diag.i("ble", "bootstrap ok addr=${Diag.mac(device.address)}")
                return true
            }
            Diag.w(
                "ble",
                "bootstrap fallback fail addr=${Diag.mac(device.address)} ${result.exceptionOrNull()?.message}",
            )
            dropLink()
        }
        return false
    }

    /** 按车端服务 UUID 扫一小会儿，返回去重、按信号从强到弱、最多 [BOOTSTRAP_MAX_TRIES] 台。 */
    private suspend fun scanCandidatesByService(timeoutMs: Long): List<Pair<BluetoothDevice, Int>> {
        val adapter = try {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        } catch (_: SecurityException) {
            null
        } ?: return emptyList()
        if (runCatching { !adapter.isEnabled }.getOrDefault(true)) return emptyList()
        val scanner = adapter.bluetoothLeScanner ?: return emptyList()
        val seen = LinkedHashMap<String, Pair<BluetoothDevice, Int>>()
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cb = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        if (!result.isConnectable) return
                        val key = result.device.address.uppercase()
                        val old = seen[key]
                        if (old == null || result.rssi > old.second) {
                            seen[key] = result.device to result.rssi
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        Diag.w("ble", "bootstrap scan failed code=$errorCode")
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(CAR_SERVICE_UUID)).build()
                val settings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build()
                runCatching { scanner.startScan(listOf(filter), settings, cb) }
                    .onFailure {
                        Diag.w(
                            "ble",
                            "bootstrap scan start failed ${it.javaClass.simpleName}:${it.message.orEmpty()}",
                        )
                        if (cont.isActive) cont.resume(Unit)
                    }
                cont.invokeOnCancellation { runCatching { scanner.stopScan(cb) } }
            }
        }
        val ranked = rankCandidates(
            seen.values.map { AdvCandidate(it.first.address, it.second) },
            BOOTSTRAP_MAX_TRIES,
        )
        val devices = ranked.mapNotNull { seen[it.address.uppercase()] }
        // 已配对的排在前面：本车第一次按服务连过一次后就在这里，重连不会再弹配对。
        val (bonded, fresh) = devices.partition { c ->
            runCatching { c.first.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        }
        return (bonded + fresh).take(BOOTSTRAP_MAX_TRIES)
    }

    private fun recentlySighted(mac: String): BluetoothDevice? =
        lastSightedDevice?.takeIf {
            it.address.equals(mac, true) && SystemClock.elapsedRealtime() - lastSightedAt < SCAN_FOREGROUND_MS
        }

    /** 返回 null 表示已扫到并标成 Nearby，否则是失败原因。 */
    private suspend fun scanForCar(
        mac: String,
        urgent: Boolean,
        timeoutMs: Long = if (urgent) SCAN_URGENT_MS else SCAN_BACKGROUND_MS,
    ): String? {
        val adapter = try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter
        } catch (_: SecurityException) {
            _state.value = BleLinkState.Unavailable
            return "没有蓝牙权限"
        }
        if (adapter == null) {
            _state.value = BleLinkState.Unavailable
            return "蓝牙不可用"
        }
        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            _state.value = BleLinkState.Unavailable
            return "没有蓝牙权限"
        }
        if (!enabled) {
            _state.value = BleLinkState.Idle
            return "蓝牙未开启"
        }
        _state.value = BleLinkState.Scanning
        val found = try {
            scanMac(
            adapter.bluetoothLeScanner,
            mac,
            timeoutMs = timeoutMs,
            lowLatency = urgent,
            )
        } finally {
            if (_state.value == BleLinkState.Scanning) _state.value = BleLinkState.Idle
        }
        if (found == null) {
            _state.value = BleLinkState.Idle
            Diag.w("ble", "scan ${if (urgent) "urgent" else "bg"} miss addr=${Diag.mac(mac)}")
            return "附近没有车辆蓝牙"
        }
        rememberSighting(found)
        Diag.i("ble", "scan ${if (urgent) "urgent" else "bg"} hit addr=${Diag.mac(mac)}")
        return null
    }

    private fun rememberSighting(device: BluetoothDevice) {
        lastSightedDevice = device
        lastSightedAt = SystemClock.elapsedRealtime()
        _state.value = BleLinkState.Nearby
    }

    private fun remember(mac: String) {
        _keyMac.value = mac
        _keyReady.value = mac.isNotBlank()
    }

    private suspend fun serverPublicKey(token: String, carId: String): String {
        val key = client.get(
            "/app-third/api/v2/security/key",
            mapOf("token" to token, "carId" to carId),
        )
        val root = when (key) {
            is Outcome.Ok -> key.value
            is Outcome.Err -> error(key.message)
        }
        val pub = unwrapData(root).str("publicKey", "pubKey").ifBlank { root.dataText() }
        if (pub.isBlank()) error("未拿到数字钥匙服务端公钥")
        return pub
    }

    private suspend fun shareRecordId(
        token: String,
        userId: String,
        carId: String,
        serverKey: String,
    ): String? {
        val share = postDk(
            "/app-third/api/dk/key/get-share-record",
            token,
            serverKey,
            mapOf("appId" to DK_APP_ID, "carId" to carId),
        )
        unwrapData(share).objs("unDownloadInfos")
            .let { infos -> pickShareRecordId(infos, userId) }
            ?.let { return it }
        val query = postDk(
            "/app-third/api/dk/key/query-key",
            token,
            serverKey,
            mapOf(
                "carId" to carId,
                "appId" to DK_APP_ID,
                "deviceId" to dkDeviceId(),
                "userId" to userId,
            ),
        )
        return unwrapData(query).objs("keys")
            .firstNotNullOfOrNull { it.str("recordId").takeIf(String::isNotBlank) }
    }

    private fun pickShareRecordId(infos: List<JsonObject>, userId: String): String? {
        fun valid(row: JsonObject): Boolean {
            val status = row.str("status")
            if (status.isNotBlank() && status != "0" && status != "1") return false
            val end = row.str("endTime")
            if (end.isBlank()) return false
            return runCatching {
                val t = java.time.LocalDateTime.parse(
                    end,
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                )
                !t.isBefore(java.time.LocalDateTime.now())
            }.getOrDefault(false)
        }
        val mine = infos.filter { it.str("sharerUserId") == userId }
        val pool = if (mine.isNotEmpty()) mine else infos
        val fresh = pool.filter { it.str("status") == "0" && valid(it) }
        val chosen = when {
            fresh.isNotEmpty() -> fresh
            else -> pool.filter(::valid).ifEmpty { pool }
        }
        return chosen.maxByOrNull { it.str("startTime") }
            ?.str("recordId")
            ?.takeIf(String::isNotBlank)
    }

    private fun JsonObject.objs(key: String): List<JsonObject> {
        val v = this[key] ?: return emptyList()
        return when (v) {
            is JsonArray -> v.mapNotNull { it.asObj() }
            is JsonObject -> listOf(v)
            else -> emptyList()
        }
    }

    private suspend fun registerOrReuse(token: String, userId: String, serverKey: String): String {
        val fingerprint = DkCrypto.publicKeyFingerprint()
        store.publicKeyId(userId, fingerprint).takeIf { it.isNotBlank() }?.let { return it }
        val root = postDk(
            "/app-third/api/dk/key/register",
            token,
            serverKey,
            mapOf(
                "appId" to DK_APP_ID,
                "userId" to userId,
                "publicKey" to DkCrypto.publicKeyBase64(),
                "algorithm" to "RSA",
                "deviceId" to dkDeviceId(),
            ),
        )
        val id = unwrapData(root).str("publicKeyId", "id").ifBlank { root.dataText() }
        if (id.isBlank()) error("注册公钥未返回 publicKeyId")
        store.savePublicKeyId(userId, fingerprint, id)
        return id
    }

    private suspend fun postDk(
        path: String,
        token: String,
        serverKey: String,
        params: Map<String, String>,
    ): kotlinx.serialization.json.JsonObject {
        val signed = DkCrypto.signedParams(params)
        val json = DkCrypto.compactJson(signed)
        val s = DkCrypto.encryptPkcs1(json, serverKey)
        return when (val r = client.postForm(path, mapOf("token" to token, "s" to s))) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> error(r.message)
        }
    }

    private fun isSignError(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        return msg.contains("验签") || msg.contains("签名不正确")
    }

    /** 隔离本应用的 deviceId（加应用包名后缀），避免与其他客户端共用 MD5(android_id) 导致公钥冲突。 */
    private fun dkDeviceId(): String {
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        ).orEmpty()
        val src = "${raw.ifBlank { "NULL" }}|net.neet.zoom"
        return MessageDigest.getInstance("MD5").digest(src.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun scanMac(
        scanner: android.bluetooth.le.BluetoothLeScanner?,
        mac: String,
        timeoutMs: Long,
        lowLatency: Boolean = false,
    ): BluetoothDevice? {
        if (scanner == null || !BluetoothAdapter.checkBluetoothAddress(mac.uppercase())) return null
        while (true) {
            val waitMs = synchronized(scanRateLock) {
                val now = SystemClock.elapsedRealtime()
                while (recentScanStarts.isNotEmpty() && now - recentScanStarts.first() >= SCAN_WINDOW_MS) {
                    recentScanStarts.removeFirst()
                }
                scanThrottleDelayMs(recentScanStarts.toList(), now).also {
                    if (it == 0L) recentScanStarts.addLast(now)
                }
            }
            if (waitMs == 0L) break
            Diag.i("ble", "scan rate throttle wait=${waitMs}ms")
            delay(waitMs)
        }
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val mode = if (lowLatency) "urgent" else "bg"
                val cancel = if (lowLatency) null else cancelBgScan
                val finished = AtomicBoolean()
                lateinit var cancelThis: () -> Unit
                val cb = object : ScanCallback() {
                    override fun onScanResult(callbackType: Int, result: ScanResult) {
                        // 和手机端一样只认目标地址。部分车会先发不可连接广播，仍可据此发起 GATT。
                        if (result.device.address.equals(mac, ignoreCase = true) &&
                            finished.compareAndSet(false, true)
                        ) {
                            val advertised = result.scanRecord?.serviceUuids.orEmpty()
                                .joinToString(",") { it.uuid.toString() }
                            Diag.i(
                                "ble",
                                "scan result mode=$mode " +
                                    "rssi=${result.rssi} tx=${result.txPower} " +
                                    "connectable=${result.isConnectable} " +
                                    "advServices=[$advertised]",
                            )
                            cancel?.compareAndSet(cancelThis, null)
                            runCatching { scanner.stopScan(this) }
                            cont.resume(result.device)
                        }
                    }

                    override fun onScanFailed(errorCode: Int) {
                        Diag.w("ble", "scan failed mode=$mode code=$errorCode")
                        cancelThis()
                    }
                }
                cancelThis = {
                    if (finished.compareAndSet(false, true)) {
                        cancel?.compareAndSet(cancelThis, null)
                        runCatching { scanner.stopScan(cb) }
                        cont.resume(null)
                    }
                }
                val filter = ScanFilter.Builder().setDeviceAddress(mac.uppercase()).build()
                val settings = ScanSettings.Builder()
                    .setScanMode(
                        if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED,
                    )
                    .build()
                cancel?.set(cancelThis)
                Diag.i("ble", "scan start mode=$mode addr=${Diag.mac(mac)} timeout=${timeoutMs}ms")
                runCatching { scanner.startScan(listOf(filter), settings, cb) }
                    .onFailure {
                        Diag.w("ble", "scan start failed mode=$mode ${it.javaClass.simpleName}:${it.message.orEmpty()}")
                        cancelThis()
                    }
                if (finished.get()) runCatching { scanner.stopScan(cb) }
                cont.invokeOnCancellation {
                    finished.set(true)
                    cancel?.compareAndSet(cancelThis, null)
                    runCatching { scanner.stopScan(cb) }
                }
            }
        }
    }

    private companion object {
        const val SCAN_BACKGROUND_MS = 6_000L
        const val SCAN_FOREGROUND_MS = 3_500L
        const val SCAN_URGENT_MS = 4_000L
        const val SCAN_MANUAL_MS = 6_000L
        const val REPROBE_GAP_MS = 3_000L
        const val REPROBE_SETTLE_MS = 400L
        const val HANDSHAKE_RETRY_MS = 1_000L
        /** 常驻监视低于这个 RSSI 就不去建链，省电也省失败重试。 */
        const val WATCH_MIN_HANDSHAKE_RSSI = -85
        /** 常驻搜索隔这么久重新登记一次：系统会挂起超长时间的搜索，重新登记能恢复。 */
        const val WATCH_SCAN_REFRESH_MS = 20_000L
        const val PROBE_DEBOUNCE_MS = 1_500L
        const val RECONNECT_SETTLE_MS = 650L
        const val REJECT_RESEND_MS = 500L

        /** 未配对时按服务找车：扫描时长、最多试几台、单台的配对与连接超时。
         *  配对可能是车端要求输入配对码，留足 60 秒给人读码并输入。 */
        const val BOOTSTRAP_SCAN_MS = 2_500L
        const val BOOTSTRAP_MAX_TRIES = 3
        const val BOOTSTRAP_BOND_MS = 60_000L
        const val BOOTSTRAP_CONNECT_MS = 8_000L
    }
}
