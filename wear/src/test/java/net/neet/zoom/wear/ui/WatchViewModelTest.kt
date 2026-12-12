package net.neet.zoom.wear.ui

import androidx.lifecycle.viewModelScope
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.wearsync.SyncedAccent
import net.neet.zoom.core.wearsync.SyncedAccentSource
import net.neet.zoom.wear.control.WatchClock
import net.neet.zoom.wear.control.WatchControl
import net.neet.zoom.wear.control.AutomationEvent
import net.neet.zoom.wear.data.AccentChoice
import net.neet.zoom.wear.data.CarTitleStore
import net.neet.zoom.wear.data.StatusStore
import net.neet.zoom.wear.data.ThemeStore
import net.neet.zoom.wear.data.WatchAccentColour
import net.neet.zoom.wear.data.WatchAutomation
import net.neet.zoom.wear.tile.CarTileAction
import net.neet.zoom.wear.update.InstallEvent
import net.neet.zoom.wear.update.WatchRelease
import net.neet.zoom.wear.update.WatchUpdater
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val SESSION = Session(
    token = "t",
    refreshToken = "r",
    mobile = "13800001234",
    communityUserId = "c",
    memberId = "m",
    iovUserId = "i",
    carId = "car-1",
    vin = "VIN0000000000001",
    plate = "苏A12345",
    communityToken = "ct",
)

private class FakeControl : WatchControl {
    override val session = MutableStateFlow<Session?>(null)
    override val hud = MutableStateFlow(HudState())
    override val bleState = MutableStateFlow(BleLinkState.Idle)
    override val bleKeyReady = MutableStateFlow(true)
    override val bleRkeReady = MutableStateFlow(false)
    override val automation = MutableStateFlow(WatchAutomation())
    override val automationEvents = MutableSharedFlow<AutomationEvent>()
    var bluetoothPermissionChanges = 0
    val bleOnlySubmits = mutableListOf<ControlCmd>()

    var probeGate: CompletableDeferred<Unit>? = null
    var verifyGate: CompletableDeferred<Unit>? = null
    var submitGate: CompletableDeferred<Unit>? = null
    var probeCalls = 0
    var keyCalls = 0
    var keyError: Outcome.Err? = null
    var refreshError: Outcome.Err? = null
    var loginError: Outcome.Err? = null
    var remote = VehicleSnapshot(driverDoorLock = IovSignals.DoorLock.UNLOCKED)
    val submits = mutableListOf<ControlRequest>()
    val results = ArrayDeque<Outcome<Unit>>()
    var smsRequests = 0
    var smsSent = 0
    var verified: Pair<String, String>? = null
    var loginArgs: Pair<String, String>? = null
    var loggedOut = false

    val foregroundCalls = mutableListOf<Boolean>()
    var probeCancelled = false

    override fun onForeground(foreground: Boolean) {
        foregroundCalls += foreground
    }

    override fun syncKey() = Unit
    override fun onBluetoothPermissionsChanged() { bluetoothPermissionChanges++ }
    override fun setProximity(enabled: Boolean) { automation.value = automation.value.copy(proximity = enabled) }
    override fun setSentryOnLock(enabled: Boolean) { automation.value = automation.value.copy(sentryOnLock = enabled) }
    override suspend fun afterLock(sensitivity: Int) = Unit

    override suspend fun ensureKey(): Outcome<String> {
        keyCalls++
        keyError?.let { return it }
        // 真实仓库在车辆标识补齐之前不允许下载钥匙。
        if (session.value?.iovUserId.isNullOrBlank()) {
            return Outcome.Err("未绑定车辆，无法下载数字钥匙")
        }
        bleKeyReady.value = true
        return Outcome.Ok("AA:BB:CC:DD:EE:FF")
    }

    override suspend fun probe() {
        probeCalls++
        try {
            probeGate?.await()
        } catch (e: CancellationException) {
            probeCancelled = true
            throw e
        }
    }

    override fun isBluetoothEnabled(): Boolean = true

    override suspend fun submit(request: ControlRequest, bleOnly: Boolean): Outcome<Unit> {
        submitGate?.await()
        submits += request
        if (bleOnly) bleOnlySubmits += request.cmd
        return results.removeFirstOrNull() ?: Outcome.Ok(Unit)
    }

    override suspend fun sendRiskSms(): Outcome<Unit> {
        smsSent++
        return Outcome.Ok(Unit)
    }

    override suspend fun verifyRiskSms(code: String, type: String): Outcome<Unit> {
        verifyGate?.await()
        verified = code to type
        return Outcome.Ok(Unit)
    }

    override suspend fun refreshStatus(): Outcome<VehicleSnapshot> = refreshError ?: Outcome.Ok(remote)

    override suspend fun requestLoginSms(mobile: String): Outcome<Unit> {
        smsRequests++
        return Outcome.Ok(Unit)
    }

    override suspend fun login(mobile: String, code: String): Outcome<Session> {
        loginArgs = mobile to code
        loginError?.let { return it }
        // 真实仓库登录时会分数次保存登录态，车辆标识早于车控用户标识到达。
        session.value = SESSION.copy(iovUserId = "")
        yield()
        yield()
        session.value = SESSION
        return Outcome.Ok(SESSION)
    }

    override suspend fun logout() {
        loggedOut = true
        session.value = null
    }
}

private class InMemoryStatusStore : StatusStore {
    var saved: Pair<VehicleSnapshot, Long>? = null

    override fun read(): Pair<VehicleSnapshot, Long>? = saved

    override fun write(snapshot: VehicleSnapshot, updatedAt: Long) {
        saved = snapshot to updatedAt
    }

    override fun clear() {
        saved = null
    }
}

private class InMemoryThemeStore : ThemeStore {
    override val theme = MutableStateFlow(ThemeMode.System)
    private val choice = MutableStateFlow<AccentChoice>(AccentChoice.FollowPhone)
    override val accentChoice: StateFlow<AccentChoice> = choice

    override fun set(theme: ThemeMode) {
        this.theme.value = theme
    }

    override fun chooseAccent(choice: AccentChoice) {
        this.choice.value = choice
    }
}

private class FakeSyncedAccent : SyncedAccentSource {
    override val accent = MutableStateFlow<SyncedAccent?>(null)
}

private val RELEASE = WatchRelease(
    tag = "watch-v0.2.0",
    version = "0.2.0",
    apkName = "ez60-watch-watch-v0.2.0.apk",
    apkUrl = "https://example.invalid/ez60-watch-watch-v0.2.0.apk",
    sha256Url = "https://example.invalid/ez60-watch-watch-v0.2.0.apk.sha256",
)

private class FakeUpdater(private val apkDir: File) : WatchUpdater {
    override val events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 8)
    override var unavailableMessage: String? = null

    var checkResult: Outcome<WatchRelease?> = Outcome.Ok(null)
    var downloadResult: Outcome<File> = Outcome.Ok(File(apkDir, RELEASE.apkName).also { it.writeText("apk") })
    var installResult: Outcome<Unit> = Outcome.Ok(Unit)
    var installAllowed = false
    var pendingConfirm = false
    var confirmLaunchFails = false
    var settingsPageMissing = false
    var checkGate: CompletableDeferred<Unit>? = null
    var downloadGate: CompletableDeferred<Unit>? = null
    var checkCalls = 0
    var settingsOpened = 0
    var confirmLaunches = 0
    val foregroundCalls = mutableListOf<Boolean>()
    var clearedConfirms = 0
    val downloaded = mutableListOf<WatchRelease>()
    val installed = mutableListOf<File>()
    val marks = mutableListOf<Long>()
    var lastCheckAt = 0L

    override suspend fun check(): Outcome<WatchRelease?> {
        checkCalls++
        checkGate?.await()
        return checkResult
    }

    override fun canInstall(): Boolean = installAllowed

    override fun openInstallPermissionSettings(): Boolean {
        settingsOpened++
        return !settingsPageMissing
    }

    override suspend fun download(release: WatchRelease, onProgress: (percent: Int) -> Unit): Outcome<File> {
        downloaded += release
        onProgress(45)
        downloadGate?.await()
        onProgress(100)
        return downloadResult
    }

    override suspend fun install(file: File): Outcome<Unit> {
        installed += file
        return installResult
    }

    override fun launchPendingConfirm(): Boolean {
        if (!pendingConfirm) return false
        confirmLaunches++
        if (confirmLaunchFails) events.tryEmit(InstallEvent.ConfirmPending)
        return true
    }

    override fun setForeground(foreground: Boolean) {
        foregroundCalls += foreground
    }

    override fun clearPendingConfirm() {
        clearedConfirms++
        pendingConfirm = false
    }

    override fun lastCheckAt(): Long = lastCheckAt

    override fun markChecked(nowMs: Long) {
        lastCheckAt = nowMs
        marks += nowMs
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class WatchViewModelTest {
    private val control = FakeControl()
    private val cache = InMemoryStatusStore()
    private val theme = InMemoryThemeStore()
    private val carTitles = object : CarTitleStore {
        override val title = MutableStateFlow("")
        override fun save(title: String) {
            this.title.value = title
        }
    }
    private val syncedAccent = FakeSyncedAccent()
    private val apkDir = createTempDirectory("watch-apk").toFile()
    private val updater = FakeUpdater(apkDir)
    private val created = mutableListOf<WatchViewModel>()
    private var now = 1_700_000_000_000L

    @AfterTest
    fun tearDown() {
        created.forEach { it.viewModelScope.cancel() }
        apkDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun TestScope.createViewModel(): WatchViewModel {
        val vm = restart()
        control.session.value = SESSION
        return vm
    }

    // 已登录的状态下重新打开应用：这时才会读上次留下的车况缓存。
    private fun TestScope.restart(): WatchViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        return WatchViewModel(control, cache, WatchClock { now }, theme, syncedAccent, updater, carTitles).also {
            created += it
        }
    }

    @Test
    fun `车锁卡片按按钮写明的动作发指令并更新缓存`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        // 未锁车时收到之前的解锁按钮，不能反向执行锁车。
        vm.onTileAction(CarTileAction.Unlock)
        advanceUntilIdle()
        assertEquals(listOf(ControlCmd.UnLockDoor), control.submits.map { it.cmd })

        vm.onTileAction(CarTileAction.Lock)
        advanceUntilIdle()
        assertEquals(listOf(ControlCmd.UnLockDoor, ControlCmd.LockDoor), control.submits.map { it.cmd })
        assertEquals(true, cache.read()?.first?.doorsLocked)
        assertEquals(now, cache.read()?.second)
    }

    @Test
    fun `空调卡片从实际设定温度调节并可关闭空调`() = runTest {
        val vm = createViewModel()
        control.remote = VehicleSnapshot(airStatus = 1, airConditioningSetTemperature = "27")

        vm.onTileAction(CarTileAction.Warmer)
        advanceUntilIdle()
        vm.onTileAction(CarTileAction.Cooler)
        advanceUntilIdle()
        vm.onTileAction(CarTileAction.Climate)
        advanceUntilIdle()

        assertEquals(listOf(ControlCmd.OpenAir, ControlCmd.OpenAir, ControlCmd.CloseAir), control.submits.map { it.cmd })
        assertEquals(listOf("28", "27"), control.submits.take(2).map { it.args["temperature"] })
        assertEquals(false, cache.read()?.first?.airOn)
    }

    @Test
    fun `快捷卡片缺少车况时不盲猜 云端开尾门仍需长按`() = runTest {
        val vm = createViewModel()
        control.refreshError = Outcome.Err("网络不可用")
        vm.onTileAction(CarTileAction.Door)
        advanceUntilIdle()
        assertTrue(control.submits.isEmpty())
        assertEquals("暂时无法获取车况，请刷新后再试", vm.state.value.notice)

        control.refreshError = null
        vm.onTileAction(CarTileAction.Trunk)
        advanceUntilIdle()
        assertTrue(control.submits.isEmpty())
        assertEquals(2, vm.state.value.tilePage)
        assertEquals("开尾门请长按确认", vm.state.value.notice)
    }

    @Test
    fun `自定义车名保存后新建页面仍可读取 留空恢复默认`() = runTest {
        val vm = createViewModel()
        vm.saveCarTitle("  周末座驾 🚗\r\nEZ60  ")
        assertEquals("周末座驾 🚗 EZ60", vm.customCarTitle.value)

        val again = restart()
        assertEquals("周末座驾 🚗 EZ60", again.customCarTitle.value)

        again.saveCarTitle(" \n ")
        assertEquals("", again.customCarTitle.value)
    }

    @Test
    fun `进入前台时寻找车辆并刷新车况`() = runTest {
        val vm = createViewModel()

        vm.onStart()
        runCurrent()

        assertEquals(1, control.probeCalls)
        assertFalse(vm.state.value.vehicle.doorsLocked)
        assertEquals(now, vm.state.value.statusAt)
    }

    @Test
    fun `没有钥匙时先下载再寻找车辆`() = runTest {
        control.bleKeyReady.value = false
        val vm = createViewModel()

        vm.onStart()
        runCurrent()

        assertEquals(1, control.probeCalls)
        assertEquals("", vm.state.value.keyError)
    }

    @Test
    fun `钥匙下载失败时记下原因 并且不寻找车辆`() = runTest {
        control.bleKeyReady.value = false
        control.keyError = Outcome.Err("云端没有可下载的数字钥匙记录")
        val vm = createViewModel()

        vm.onStart()
        runCurrent()

        assertEquals(0, control.probeCalls)
        assertEquals("云端没有可下载的数字钥匙记录", vm.state.value.keyError)
    }

    @Test
    fun `车况刷新失败且没有缓存时提示原因`() = runTest {
        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        val vm = createViewModel()

        vm.onStart()
        runCurrent()

        assertEquals("网络错误，请稍后重试", vm.state.value.notice)
    }

    @Test
    fun `车况刷新失败但有缓存时保留原车况`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        now += 5_000L
        vm.refreshNow()
        runCurrent()

        assertFalse(vm.state.value.vehicle.doorsLocked)
    }

    @Test
    fun `已登录时再次启动 先显示上次的车况`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        val again = WatchViewModel(control, cache, WatchClock { now }, theme, syncedAccent, updater, carTitles)
        created += again

        assertEquals(SESSION, again.state.value.session)
        assertFalse(again.state.value.vehicle.doorsLocked)
        assertEquals(now, again.state.value.statusAt)
    }

    @Test
    fun `退到后台时通知蓝牙网关并停止寻找`() = runTest {
        val vm = createViewModel()
        control.probeGate = CompletableDeferred()
        vm.onStart()
        runCurrent()

        vm.onStop()
        runCurrent()

        assertEquals(listOf(true, false), control.foregroundCalls)
        assertTrue(control.probeCancelled)
    }

    @Test
    fun `钥匙未就绪时通道状态显示蓝牙钥匙未就绪`() = runTest {
        control.bleKeyReady.value = false
        control.keyError = Outcome.Err("云端没有可下载的数字钥匙记录")
        val vm = createViewModel()

        vm.onStart()
        runCurrent()

        assertEquals(ChannelStatus.KeyNotReady, vm.state.value.channel)
    }

    @Test
    fun `手机号不足 11 位时不发验证码`() = runTest {
        val vm = createViewModel()

        vm.setMobile("138")
        vm.requestLoginSms()
        runCurrent()

        assertEquals(0, control.smsRequests)
        assertEquals("请输入 11 位手机号", vm.state.value.notice)

        vm.setMobile("138abc")
        assertEquals("138", vm.state.value.mobileInput)

        vm.setMobile("13800001234")
        vm.requestLoginSms()
        runCurrent()

        assertEquals(1, control.smsRequests)
        assertTrue(vm.state.value.smsSent)
    }

    @Test
    fun `登录成功后开始寻找车辆`() = runTest {
        val vm = createViewModel()
        control.session.value = null
        vm.onStart()

        vm.setMobile("13800001234")
        vm.login("123456")
        runCurrent()

        assertEquals("13800001234" to "123456", control.loginArgs)
        assertEquals(SESSION, vm.state.value.session)
        assertEquals(1, control.probeCalls)
    }

    @Test
    fun `登录失败时在页面显示原因`() = runTest {
        control.loginError = Outcome.Err("验证码错误")
        val vm = createViewModel()
        control.session.value = null

        vm.setMobile("13800001234")
        vm.login("000000")
        runCurrent()

        assertEquals("验证码错误", vm.state.value.notice)
        assertNull(vm.state.value.session)
    }

    @Test
    fun `退出登录后清空登录态 车况和缓存`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.logout()
        runCurrent()

        assertTrue(control.loggedOut)
        assertNull(vm.state.value.session)
        assertEquals("", vm.state.value.notice)
        assertEquals(0L, vm.state.value.statusAt)
        assertNull(cache.saved)
    }

    @Test
    fun `登录失效后回到登录页并提示原因`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        control.session.value = null

        assertNull(vm.state.value.session)
        assertEquals("登录已失效，请重新登录", vm.state.value.notice)
    }

    @Test
    fun `寻找车辆进行中点击指令 要等寻找结束才下发`() = runTest {
        val vm = createViewModel()
        val gate = CompletableDeferred<Unit>()
        control.probeGate = gate
        vm.onStart()
        runCurrent()

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()
        assertEquals(0, control.submits.size)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(ControlCmd.UnLockDoor), control.submits.map { it.cmd })
    }

    @Test
    fun `寻找超过 5 秒仍未结束就不再等待`() = runTest {
        val vm = createViewModel()
        control.probeGate = CompletableDeferred()
        vm.onStart()
        runCurrent()

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()
        assertEquals(0, control.submits.size)

        advanceTimeBy(5_001L)
        runCurrent()
        assertEquals(1, control.submits.size)
    }

    @Test
    fun `空调指令不等待寻找车辆`() = runTest {
        val vm = createViewModel()
        control.probeGate = CompletableDeferred()
        vm.onStart()
        runCurrent()

        vm.onTap(ControlRequest(ControlCmd.CloseAir))
        runCurrent()

        assertEquals(listOf(ControlCmd.CloseAir), control.submits.map { it.cmd })
    }

    @Test
    fun `要求 PIN 时弹出键盘 输入后带着 PIN 重发原指令`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.PIN_REQUIRED))

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()

        val prompt = vm.state.value.auth
        assertTrue(prompt is AuthPrompt.Pin)
        assertEquals(1, control.submits.size)

        vm.confirmPin("123456")
        runCurrent()

        assertEquals(2, control.submits.size)
        assertEquals("123456", control.submits[1].pin)
        assertEquals(ControlCmd.UnLockDoor, control.submits[1].cmd)
        assertNull(vm.state.value.auth)
    }

    @Test
    fun `PIN 错误时提示并留在键盘`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.PIN_REQUIRED))
        control.results.add(
            Outcome.Err(
                CloudControlImpl.PIN_REQUIRED,
                cause = IllegalStateException("控车 PIN 码错误"),
                code = CloudControlImpl.PIN_WRONG_CODE,
            ),
        )

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()
        vm.confirmPin("000000")
        runCurrent()

        val prompt = vm.state.value.auth
        assertTrue(prompt is AuthPrompt.Pin)
        assertEquals("控车 PIN 码错误", prompt.error)
    }

    @Test
    fun `取消验证后放弃这条指令`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.PIN_REQUIRED))

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()
        vm.cancelAuth()

        assertNull(vm.state.value.auth)
        assertEquals(1, control.submits.size)
    }

    @Test
    fun `要求短信验证时发送验证码 验证通过后重发原指令`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = "1004"))

        vm.onTap(ControlRequest(ControlCmd.OpenTrunk))
        runCurrent()

        assertTrue(vm.state.value.auth is AuthPrompt.Sms)
        assertEquals(1, control.smsSent)
        assertTrue(vm.state.value.smsCooldown > 0)

        vm.confirmSms("654321")
        runCurrent()

        assertEquals("654321" to "0", control.verified)
        assertEquals(2, control.submits.size)
        assertEquals(ControlCmd.OpenTrunk, control.submits[1].cmd)
        assertNull(vm.state.value.auth)
    }

    @Test
    fun `冷却期内不重复发送短信`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = "1004"))

        vm.onTap(ControlRequest(ControlCmd.OpenTrunk))
        runCurrent()
        vm.resendSms()
        runCurrent()

        assertEquals(1, control.smsSent)
    }

    @Test
    fun `短信验证进行中取消后不再下发指令`() = runTest {
        val vm = createViewModel()
        val gate = CompletableDeferred<Unit>()
        control.verifyGate = gate
        control.results.add(Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = "1004"))
        vm.onTap(ControlRequest(ControlCmd.OpenTrunk))
        runCurrent()

        vm.confirmSms("654321")
        runCurrent()
        vm.cancelAuth()
        gate.complete(Unit)
        runCurrent()

        assertEquals(1, control.submits.size)
        assertNull(vm.state.value.auth)
    }

    @Test
    fun `先要求 PIN 再要求短信验证时 验证后带着 PIN 重发`() = runTest {
        val vm = createViewModel()
        control.results.add(Outcome.Err(CloudControlImpl.PIN_REQUIRED))
        control.results.add(Outcome.Err(CloudControlImpl.SMS_REQUIRED, code = "1004"))

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()
        vm.confirmPin("123456")
        runCurrent()
        vm.confirmSms("654321")
        runCurrent()

        assertEquals(3, control.submits.size)
        assertEquals("123456", control.submits[2].pin)
        assertEquals(ControlCmd.UnLockDoor, control.submits[2].cmd)
    }

    @Test
    fun `蓝牙未连接时轻点开尾门只提示不发送`() = runTest {
        val vm = createViewModel()

        vm.trunkTap()
        runCurrent()

        assertEquals(0, control.submits.size)
        assertEquals("开尾门请长按确认", vm.state.value.notice)
    }

    @Test
    fun `蓝牙已连接时轻点开尾门直接下发`() = runTest {
        control.bleState.value = BleLinkState.Connected
        control.bleRkeReady.value = true
        val vm = createViewModel()
        runCurrent()

        vm.trunkTap()
        runCurrent()

        assertEquals(listOf(ControlCmd.OpenTrunk), control.submits.map { it.cmd })
    }

    @Test
    fun `调温连续点按只下发最后一次温度`() = runTest {
        val vm = createViewModel()

        vm.bumpTemp(1)
        vm.bumpTemp(1)
        vm.bumpTemp(1)
        runCurrent()
        assertEquals(0, control.submits.size)

        advanceTimeBy(700L)
        runCurrent()

        assertEquals(1, control.submits.size)
        assertEquals(ControlCmd.OpenAir, control.submits.single().cmd)
        assertEquals("27", control.submits.single().args["temperature"])
        assertEquals(27, vm.state.value.airTempDraft)
    }

    @Test
    fun `调温范围限制在 18 到 32 度`() = runTest {
        val vm = createViewModel()

        repeat(20) { vm.bumpTemp(1) }
        assertEquals(32, vm.state.value.airTempDraft)

        repeat(20) { vm.bumpTemp(-1) }
        assertEquals(18, vm.state.value.airTempDraft)
    }

    @Test
    fun `锁门成功后立即更新 旧的云端数据不会把它改回`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertFalse(vm.state.value.vehicle.doorsLocked)

        vm.onTap(ControlRequest(ControlCmd.LockDoor))
        runCurrent()
        assertTrue(vm.state.value.vehicle.doorsLocked)

        vm.refreshNow()
        runCurrent()
        assertTrue(vm.state.value.vehicle.doorsLocked)

        now += 121_000L
        vm.refreshNow()
        runCurrent()
        assertFalse(vm.state.value.vehicle.doorsLocked)
    }

    @Test
    fun `开空调后旧的云端数据不会把开关和温度改回`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.bumpTemp(1)
        advanceTimeBy(700L)
        runCurrent()
        assertTrue(vm.state.value.vehicle.airOn)
        assertEquals("25", vm.state.value.vehicle.airTempText)

        vm.refreshNow()
        runCurrent()
        assertTrue(vm.state.value.vehicle.airOn)
        assertEquals("25", vm.state.value.vehicle.airTempText)

        now += 31_000L
        vm.refreshNow()
        runCurrent()
        assertFalse(vm.state.value.vehicle.airOn)
    }

    @Test
    fun `开尾门后 30 秒内不被云端数据改回`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.onTap(ControlRequest(ControlCmd.OpenTrunk))
        runCurrent()
        assertTrue(vm.state.value.vehicle.trunkOpen)

        vm.refreshNow()
        runCurrent()
        assertTrue(vm.state.value.vehicle.trunkOpen)

        now += 31_000L
        vm.refreshNow()
        runCurrent()
        assertFalse(vm.state.value.vehicle.trunkOpen)
    }

    @Test
    fun `外观默认跟随系统 每点一次在三种模式间切换`() = runTest {
        val vm = createViewModel()
        assertEquals(ThemeMode.System, vm.theme.value)

        vm.cycleTheme()
        assertEquals(ThemeMode.Light, vm.theme.value)
        vm.cycleTheme()
        assertEquals(ThemeMode.Dark, vm.theme.value)
        vm.cycleTheme()
        assertEquals(ThemeMode.System, vm.theme.value)
    }

    @Test
    fun `退出登录后外观按钮的标签保持所选模式`() = runTest {
        theme.set(ThemeMode.Dark)
        val vm = createViewModel()

        vm.logout()
        runCurrent()

        assertEquals(ThemeMode.Dark, vm.state.value.theme)
    }

    @Test
    fun `换车后外观按钮的标签保持所选模式`() = runTest {
        theme.set(ThemeMode.Light)
        val vm = createViewModel()

        control.session.value = SESSION.copy(carId = "car-2")
        runCurrent()

        assertEquals(ThemeMode.Light, vm.state.value.theme)
    }

    @Test
    fun `哨兵关闭时下发开启 灵敏度沿用车辆当前值`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.toggleSentry()
        runCurrent()

        val request = control.submits.single()
        assertEquals(ControlCmd.SetSentryMode, request.cmd)
        assertEquals("1", request.args["sendSentryModeSwitchSts"])
        assertEquals("1", request.args["sendSentryModeSensitivity"])
        assertEquals(1, vm.state.value.vehicle.sentry)
    }

    @Test
    fun `哨兵开启时下发关闭 灵敏度跟随车辆`() = runTest {
        control.remote = VehicleSnapshot(
            driverDoorLock = IovSignals.DoorLock.UNLOCKED,
            sentry = 1,
            sentryFromCloud = true,
            sentryLv = 2,
        )
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.toggleSentry()
        runCurrent()

        val request = control.submits.single()
        assertEquals("0", request.args["sendSentryModeSwitchSts"])
        assertEquals("2", request.args["sendSentryModeSensitivity"])
        assertEquals(0, vm.state.value.vehicle.sentry)
    }

    @Test
    fun `登录后车辆标识补齐时会重新下载钥匙`() = runTest {
        control.bleKeyReady.value = false
        val vm = createViewModel()
        control.session.value = null
        vm.onStart()

        vm.setMobile("13800001234")
        vm.login("123456")
        runCurrent()

        assertEquals(2, control.keyCalls)
        assertTrue(control.bleKeyReady.value)
        assertEquals("", vm.state.value.keyError)
    }

    @Test
    fun `未登录时启动会清掉上一个账号留下的车况缓存`() = runTest {
        cache.saved = VehicleSnapshot() to 1L
        control.session.value = null
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val vm = WatchViewModel(control, cache, WatchClock { now }, theme, syncedAccent, updater, carTitles)
        created += vm

        assertNull(cache.saved)
    }

    @Test
    fun `上一轮寻找结束较久后点击指令会再寻找一次`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertEquals(1, control.probeCalls)

        now += 11_000L
        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()

        assertEquals(2, control.probeCalls)
        assertEquals(listOf(ControlCmd.UnLockDoor), control.submits.map { it.cmd })
    }

    @Test
    fun `刚寻找过就不再重复寻找`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        now += 1_000L

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()

        assertEquals(1, control.probeCalls)
        assertEquals(1, control.submits.size)
    }

    @Test
    fun `点击其他指令会作废尚未下发的调温`() = runTest {
        val vm = createViewModel()

        vm.bumpTemp(1)
        vm.onTap(ControlRequest(ControlCmd.CloseAir))
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(listOf(ControlCmd.CloseAir), control.submits.map { it.cmd })
    }

    @Test
    fun `调温已经发出后点击其他指令不会取消它`() = runTest {
        val gate = CompletableDeferred<Unit>()
        control.submitGate = gate
        val vm = createViewModel()

        vm.bumpTemp(1)
        advanceTimeBy(700L)
        runCurrent()
        vm.onTap(ControlRequest(ControlCmd.CloseAir))
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(ControlCmd.OpenAir, ControlCmd.CloseAir), control.submits.map { it.cmd })
        assertFalse(vm.state.value.vehicle.airOn)
    }

    @Test
    fun `钥匙未就绪时点击指令不重新寻找`() = runTest {
        control.bleKeyReady.value = false
        control.keyError = Outcome.Err("云端没有可下载的数字钥匙记录")
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        now += 11_000L

        vm.onTap(ControlRequest(ControlCmd.UnLockDoor))
        runCurrent()

        assertEquals(0, control.probeCalls)
        assertEquals(1, control.submits.size)
    }

    @Test
    fun `车况刷新成功后撤掉之前的刷新失败提示`() = runTest {
        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertEquals("网络错误，请稍后重试", vm.state.value.notice)

        control.refreshError = null
        vm.refreshNow()
        runCurrent()

        assertEquals("", vm.state.value.notice)
    }

    @Test
    fun `车况刷新失败而屏幕上还是旧车况时标记为过期`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertFalse(vm.state.value.statusStale)

        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        now += 5_000L
        vm.refreshNow()
        runCurrent()

        assertTrue(vm.state.value.statusStale)
    }

    @Test
    fun `车况刷新成功后不再标记为过期`() = runTest {
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        vm.refreshNow()
        runCurrent()
        assertTrue(vm.state.value.statusStale)

        control.refreshError = null
        vm.refreshNow()
        runCurrent()

        assertFalse(vm.state.value.statusStale)
    }

    @Test
    fun `启动时读到的缓存车况超过五分钟就算过期`() = runTest {
        createViewModel()
        cache.saved = VehicleSnapshot(driverDoorLock = IovSignals.DoorLock.UNLOCKED) to (now - 5 * 60_000L - 1_000L)

        val again = restart()

        assertTrue(again.state.value.statusStale)
        assertFalse(again.state.value.vehicle.doorsLocked)
    }

    @Test
    fun `启动时读到的缓存车况在五分钟之内不算过期`() = runTest {
        createViewModel()
        cache.saved = VehicleSnapshot() to (now - 5 * 60_000L)

        assertFalse(restart().state.value.statusStale)
    }

    @Test
    fun `从没有取到车况时不算过期`() = runTest {
        control.refreshError = Outcome.Err("网络错误，请稍后重试")
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        assertEquals(0L, vm.state.value.statusAt)
        assertFalse(vm.state.value.statusStale)
    }

    @Test
    fun `已锁门时点击车锁按钮下发解锁`() = runTest {
        control.remote = VehicleSnapshot()
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertTrue(vm.state.value.vehicle.doorsLocked)

        vm.toggleLock()
        runCurrent()

        assertEquals(listOf(ControlCmd.UnLockDoor), control.submits.map { it.cmd })
    }

    @Test
    fun `未锁门时点击车锁按钮下发锁车`() = runTest {
        control.remote = VehicleSnapshot(driverDoorLock = IovSignals.DoorLock.UNLOCKED)
        val vm = createViewModel()
        vm.onStart()
        runCurrent()

        vm.toggleLock()
        runCurrent()

        assertEquals(listOf(ControlCmd.LockDoor), control.submits.map { it.cmd })
    }

    @Test
    fun `尾门打开时点击尾门按钮下发关尾门`() = runTest {
        control.remote = VehicleSnapshot(trunk = IovSignals.Door.OPEN)
        val vm = createViewModel()
        vm.onStart()
        runCurrent()
        assertTrue(vm.state.value.vehicle.trunkOpen)

        vm.toggleTrunk()
        runCurrent()

        assertEquals(listOf(ControlCmd.CloseTrunk), control.submits.map { it.cmd })
    }

    @Test
    fun `尾门关闭时点击尾门按钮按开尾门的规则处理`() = runTest {
        val vm = createViewModel()

        vm.toggleTrunk()
        runCurrent()

        assertEquals(0, control.submits.size)
        assertEquals("开尾门请长按确认", vm.state.value.notice)
    }

    @Test
    fun `尾门关闭且蓝牙已连接时点击尾门按钮直接下发开尾门`() = runTest {
        control.bleState.value = BleLinkState.Connected
        control.bleRkeReady.value = true
        val vm = createViewModel()
        runCurrent()

        vm.toggleTrunk()
        runCurrent()

        assertEquals(listOf(ControlCmd.OpenTrunk), control.submits.map { it.cmd })
        assertEquals("", vm.state.value.notice)
    }

    @Test
    fun `长按尾门按钮不需要蓝牙 直接下发开尾门`() = runTest {
        val vm = createViewModel()

        vm.openTrunk()
        runCurrent()

        assertEquals(listOf(ControlCmd.OpenTrunk), control.submits.map { it.cmd })
        assertEquals("", vm.state.value.notice)
    }

    @Test
    fun `跟随手机且没有同步过颜色时使用默认的极光青`() = runTest {
        val vm = createViewModel()

        assertEquals(SyncedAccent(dark = 0xFF38E8FF, light = 0xFF0284C7), vm.accent.value)
    }

    @Test
    fun `手机同步到颜色后跟随手机使用该颜色`() = runTest {
        val vm = createViewModel()

        syncedAccent.accent.value = SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226)
        runCurrent()

        assertEquals(SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226), vm.accent.value)
    }

    @Test
    fun `选择了固定颜色后不随手机变化`() = runTest {
        val vm = createViewModel()

        vm.chooseAccent(AccentChoice.Fixed(WatchAccentColour.Nebula))
        syncedAccent.accent.value = SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226)
        runCurrent()

        assertEquals(SyncedAccent(dark = 0xFFC4B5FD, light = 0xFF7E22CE), vm.accent.value)
    }

    @Test
    fun `重新选择跟随手机后恢复使用手机的颜色`() = runTest {
        val vm = createViewModel()
        vm.chooseAccent(AccentChoice.Fixed(WatchAccentColour.Nebula))
        syncedAccent.accent.value = SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226)

        vm.chooseAccent(AccentChoice.FollowPhone)
        runCurrent()

        assertEquals(SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226), vm.accent.value)
    }

    @Test
    fun `退出登录后主题色按钮的标签保持所选颜色`() = runTest {
        val vm = createViewModel()
        vm.chooseAccent(AccentChoice.Fixed(WatchAccentColour.Nebula))

        vm.logout()
        runCurrent()

        assertEquals(AccentChoice.Fixed(WatchAccentColour.Nebula), vm.state.value.accentChoice)
    }

    @Test
    fun `换车后主题色按钮的标签保持所选颜色`() = runTest {
        val vm = createViewModel()
        vm.chooseAccent(AccentChoice.Fixed(WatchAccentColour.Crimson))

        control.session.value = SESSION.copy(carId = "car-2")
        runCurrent()

        assertEquals(AccentChoice.Fixed(WatchAccentColour.Crimson), vm.state.value.accentChoice)
    }

    @Test
    fun `主题色选择页打开时返回只关闭选择页 设置页保持打开`() = runTest {
        val vm = createViewModel()
        vm.openSettings()
        vm.openAccentPicker()

        vm.onBack()

        assertFalse(vm.state.value.accentPickerOpen)
        assertTrue(vm.state.value.settingsOpen)
    }

    @Test
    fun `设置页打开时返回关闭设置页`() = runTest {
        val vm = createViewModel()
        vm.openSettings()

        vm.onBack()

        assertFalse(vm.state.value.settingsOpen)
    }

    @Test
    fun `主界面上返回不改变页面状态`() = runTest {
        val vm = createViewModel()

        vm.onBack()

        assertFalse(vm.state.value.accentPickerOpen)
        assertFalse(vm.state.value.settingsOpen)
    }

    @Test
    fun `表测版没有更新源时打开设置不联网也不请求安装权限`() = runTest {
        updater.unavailableMessage = "表测版请通过 ADB 更新"
        val vm = createViewModel()
        vm.openSettings()
        vm.checkUpdate()
        vm.installUpdate()
        runCurrent()

        assertTrue(vm.state.value.settingsOpen)
        assertEquals("表测版请通过 ADB 更新", vm.updateUnavailableMessage)
        assertEquals(0, updater.checkCalls)
        assertEquals(0, updater.settingsOpened)
        assertTrue(updater.installed.isEmpty())
    }

    @Test
    fun `取消安装后保留安装包 再点安装不再下载`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()

        vm.installUpdate()
        runCurrent()
        assertEquals(listOf(RELEASE), updater.downloaded)
        assertEquals(1, updater.installed.size)
        assertTrue(vm.state.value.update.installing)

        updater.events.emit(InstallEvent.Cancelled)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("已取消更新", update.message)
        assertFalse(update.failed)
        assertEquals(updater.installed.single().absolutePath, update.readyApkPath)

        vm.installUpdate()
        runCurrent()

        assertEquals(1, updater.downloaded.size)
        assertEquals(2, updater.installed.size)
        assertEquals(updater.installed[0].absolutePath, updater.installed[1].absolutePath)
        assertTrue(vm.state.value.update.installing)
        assertEquals("", vm.state.value.update.message)
    }

    @Test
    fun `安装失败后清掉已下载的安装包并显示原因`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()

        updater.events.emit(InstallEvent.Failed("安装包无效"))
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("", update.readyApkPath)
        assertEquals("安装包无效", update.message)
        assertTrue(update.failed)

        vm.installUpdate()
        runCurrent()

        assertEquals(2, updater.downloaded.size)
    }

    @Test
    fun `确认框没能弹出时提示再点一次安装继续`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()

        updater.events.emit(InstallEvent.ConfirmPending)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("请点安装更新继续", update.message)
        assertFalse(update.failed)
        assertEquals(updater.installed.single().absolutePath, update.readyApkPath)
    }

    @Test
    fun `确认框还没弹出时再点安装只把确认框打开`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.pendingConfirm = true

        vm.installUpdate()
        runCurrent()

        assertEquals(1, updater.confirmLaunches)
        assertEquals(0, updater.downloaded.size)
        assertTrue(vm.state.value.update.installing)
    }

    @Test
    fun `没有安装权限时打开系统设置页 回来后继续安装`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()

        vm.installUpdate()
        runCurrent()

        assertTrue(vm.state.value.update.awaitingPermission)
        assertEquals(1, updater.settingsOpened)
        assertEquals(0, updater.downloaded.size)

        updater.installAllowed = true
        vm.onStart()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.awaitingPermission)
        assertEquals(1, updater.downloaded.size)
        assertEquals(1, updater.installed.size)
        assertTrue(update.installing)
    }

    @Test
    fun `回来时仍没有安装权限则提示需要授权`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()

        vm.onStart()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.awaitingPermission)
        assertEquals("需要允许安装未知应用后才能更新", update.message)
        assertTrue(update.failed)
        assertEquals(0, updater.downloaded.size)
    }

    @Test
    fun `有安装权限时边下载边报进度 下载完直接安装`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.downloadGate = CompletableDeferred()

        vm.installUpdate()
        runCurrent()

        assertTrue(vm.state.value.update.downloading)
        assertEquals(45, vm.state.value.update.progress)
        assertEquals("", vm.state.value.update.readyApkPath)

        updater.downloadGate!!.complete(Unit)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.downloading)
        assertEquals(100, update.progress)
        assertEquals(updater.installed.single().absolutePath, update.readyApkPath)
        assertTrue(update.installing)
        assertEquals("", update.message)
    }

    @Test
    fun `下载失败时显示原因 不安装`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.downloadResult = Outcome.Err("下载失败，请稍后重试")

        vm.installUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.downloading)
        assertEquals("下载失败，请稍后重试", update.message)
        assertTrue(update.failed)
        assertEquals("", update.readyApkPath)
        assertEquals(0, updater.installed.size)
    }

    @Test
    fun `启动安装失败时显示原因`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.installResult = Outcome.Err("无法启动安装")

        vm.installUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("无法启动安装", update.message)
        assertTrue(update.failed)
    }

    @Test
    fun `手动检查发现新版本`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)
        updater.checkGate = CompletableDeferred()

        vm.checkUpdate()
        runCurrent()

        assertTrue(vm.state.value.update.checking)
        updater.checkGate!!.complete(Unit)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.checking)
        assertEquals(RELEASE, update.release)
        assertEquals("", update.message)
        assertEquals(listOf(now), updater.marks)
    }

    @Test
    fun `手动检查已是最新版本`() = runTest {
        val vm = createViewModel()

        vm.checkUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.checking)
        assertNull(update.release)
        assertEquals("已是最新版本", update.message)
        assertFalse(update.failed)
        assertEquals(listOf(now), updater.marks)
    }

    @Test
    fun `手动检查失败时提示并标记为失败`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Err("暂时无法检查更新")

        vm.checkUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.checking)
        assertEquals("暂时无法检查更新", update.message)
        assertTrue(update.failed)
        assertEquals(listOf(now), updater.marks)
    }

    @Test
    fun `检查进行中时忽略再次检查和安装`() = runTest {
        val vm = createViewModel()
        updater.checkGate = CompletableDeferred()
        vm.checkUpdate()
        runCurrent()

        vm.checkUpdate()
        vm.installUpdate()
        runCurrent()

        assertEquals(1, updater.checkCalls)
        assertEquals(0, updater.downloaded.size)
    }

    @Test
    fun `下载进行中时忽略再次安装和检查`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.downloadGate = CompletableDeferred()
        vm.installUpdate()
        runCurrent()

        vm.installUpdate()
        vm.checkUpdate()
        runCurrent()

        assertEquals(1, updater.downloaded.size)
        assertEquals(1, updater.checkCalls)
    }

    @Test
    fun `安装进行中时忽略再次安装和检查`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()

        vm.installUpdate()
        vm.checkUpdate()
        runCurrent()

        assertEquals(1, updater.installed.size)
        assertEquals(1, updater.checkCalls)
    }

    @Test
    fun `打开设置页时距上次检查满六小时就自动检查`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)

        vm.openSettings()
        runCurrent()

        assertEquals(1, updater.checkCalls)
        assertEquals(RELEASE, vm.state.value.update.release)
        assertEquals(listOf(now), updater.marks)

        vm.closeSettings()
        vm.openSettings()
        runCurrent()
        assertEquals(1, updater.checkCalls)

        now += 6 * 60 * 60_000L
        vm.openSettings()
        runCurrent()
        assertEquals(2, updater.checkCalls)
    }

    @Test
    fun `自动检查失败时不提示 下次打开设置页再查`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Err("暂时无法检查更新")

        vm.openSettings()
        runCurrent()

        assertEquals(1, updater.checkCalls)
        assertEquals("", vm.state.value.update.message)
        assertFalse(vm.state.value.update.failed)
        assertTrue(updater.marks.isEmpty())

        vm.closeSettings()
        vm.openSettings()
        runCurrent()

        assertEquals(2, updater.checkCalls)
    }

    @Test
    fun `检查到另一个安装包时不再沿用已下载的安装包`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        updater.events.emit(InstallEvent.Cancelled)
        runCurrent()
        assertEquals(updater.installed.single().absolutePath, vm.state.value.update.readyApkPath)

        updater.checkResult = Outcome.Ok(
            RELEASE.copy(tag = "watch-v0.2.1", version = "0.2.1", apkName = "ez60-watch-watch-v0.2.1.apk"),
        )
        vm.checkUpdate()
        runCurrent()

        assertEquals("0.2.1", vm.state.value.update.release?.version)
        assertEquals("", vm.state.value.update.readyApkPath)
    }

    @Test
    fun `回到前台时没有在等安装授权就不改动更新状态`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Err("暂时无法检查更新")
        vm.checkUpdate()
        runCurrent()
        val before = vm.state.value.update

        vm.onStart()
        runCurrent()

        assertEquals(before, vm.state.value.update)
    }

    @Test
    fun `确认框没有回应就离开应用 回来后不再显示正在安装`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        assertTrue(vm.state.value.update.installing)

        vm.onStart()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("安装未完成，请点安装更新", update.message)
        assertFalse(update.failed)
        assertEquals(updater.installed.single().absolutePath, update.readyApkPath)
        assertEquals(0, updater.confirmLaunches)
    }

    @Test
    fun `回到前台和退到后台时告诉更新器应用是否在前台`() = runTest {
        val vm = createViewModel()

        vm.onStart()
        vm.onStop()
        vm.onStart()

        assertEquals(listOf(true, false, true), updater.foregroundCalls)
    }

    @Test
    fun `下载途中退出登录后不再留下下载结果`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.downloadGate = CompletableDeferred()
        vm.installUpdate()
        runCurrent()
        assertTrue(vm.state.value.update.downloading)

        vm.logout()
        runCurrent()
        updater.downloadGate!!.complete(Unit)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.downloading)
        assertEquals("", update.readyApkPath)
        assertNull(update.release)
        assertEquals(0, updater.installed.size)
    }

    @Test
    fun `下载途中换车后不再留下下载结果`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.downloadGate = CompletableDeferred()
        vm.installUpdate()
        runCurrent()
        assertTrue(vm.state.value.update.downloading)

        control.session.value = SESSION.copy(carId = "car-2")
        runCurrent()
        updater.downloadGate!!.complete(Unit)
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.downloading)
        assertEquals("", update.readyApkPath)
        assertNull(update.release)
        assertEquals(0, updater.installed.size)
    }

    @Test
    fun `已下载的安装包被系统清掉后 再点安装会重新下载`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        updater.events.emit(InstallEvent.Cancelled)
        runCurrent()
        val ready = File(updater.installed.single().absolutePath)
        assertTrue(ready.exists())
        assertTrue(ready.delete())

        vm.installUpdate()
        runCurrent()

        assertEquals(2, updater.downloaded.size)
        assertEquals(2, updater.installed.size)
    }

    @Test
    fun `检查到另一个版本时作废留着的确认框`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        updater.pendingConfirm = true
        vm.onStart()
        runCurrent()
        val clearedBefore = updater.clearedConfirms

        updater.checkResult = Outcome.Ok(RELEASE.copy(tag = "watch-v0.2.1", version = "0.2.1", apkName = "ez60-watch-watch-v0.2.1.apk"))
        vm.checkUpdate()
        runCurrent()

        assertEquals(clearedBefore + 1, updater.clearedConfirms)

        vm.installUpdate()
        runCurrent()

        assertEquals(0, updater.confirmLaunches)
        assertEquals(2, updater.downloaded.size)
    }

    @Test
    fun `检查到的还是同一个安装包时留着确认框`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        updater.pendingConfirm = true
        vm.onStart()
        runCurrent()
        val clearedBefore = updater.clearedConfirms

        vm.checkUpdate()
        runCurrent()

        assertEquals(clearedBefore, updater.clearedConfirms)
    }

    @Test
    fun `等待安装授权时再点安装不会再打开系统设置页`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()

        vm.installUpdate()
        vm.installUpdate()
        runCurrent()

        assertEquals(1, updater.settingsOpened)
    }

    @Test
    fun `系统时间被拨回到上次检查之前时仍然自动检查`() = runTest {
        val vm = createViewModel()
        updater.lastCheckAt = now + 60 * 60_000L

        vm.openSettings()
        runCurrent()

        assertEquals(1, updater.checkCalls)
    }

    @Test
    fun `重新弹出确认框失败时 显示稍后再点的提示而不是正在安装`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.pendingConfirm = true
        updater.confirmLaunchFails = true

        vm.installUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertFalse(update.installing)
        assertEquals("请点安装更新继续", update.message)
    }

    @Test
    fun `重新下载时清掉已失效的安装包记录`() = runTest {
        val vm = createViewModel()
        updater.installAllowed = true
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        vm.installUpdate()
        runCurrent()
        updater.events.emit(InstallEvent.Cancelled)
        runCurrent()
        assertTrue(File(updater.installed.single().absolutePath).delete())
        updater.downloadResult = Outcome.Err("下载失败，请稍后重试")

        vm.installUpdate()
        runCurrent()

        val update = vm.state.value.update
        assertEquals("", update.readyApkPath)
        assertEquals("下载失败，请稍后重试", update.message)
    }

    @Test
    fun `系统设置页打不开时提示用户并且不一直忽略点击`() = runTest {
        val vm = createViewModel()
        updater.checkResult = Outcome.Ok(RELEASE)
        vm.checkUpdate()
        runCurrent()
        updater.settingsPageMissing = true

        vm.installUpdate()
        runCurrent()
        val update = vm.state.value.update
        assertFalse(update.awaitingPermission)
        assertEquals("无法打开系统设置页，请手动允许安装未知应用", update.message)

        vm.installUpdate()
        runCurrent()

        assertEquals(2, updater.settingsOpened)
    }
}
