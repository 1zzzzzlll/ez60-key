# 数字钥匙无感开闭锁（后台保活）实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 设置页数字钥匙弹窗提供「无感开闭锁」总开关；开启后前台服务保活，靠近自动蓝牙解锁、离开自动云端闭锁；并修复近期日志排查发现的问题。

**Architecture:** 现有 `BleKeyGateway`/`BleKeyLink` 之上新增进程级 `DigitalKeyEngine`（探测循环 + 自动状态机，纯逻辑在 `AutoKeyRules`），由 `DigitalKeyService`（connectedDevice 前台服务）保活、`BootReceiver` 开机自启；`BleKeyLink` 增加 RSSI 轮询并透传到 UI。

**Tech Stack:** Kotlin、Hilt、Compose、AndroidX ServiceCompat、kotlin.test、Gradle（AGP，targetSdk 36 / minSdk 26）。

**Spec:** `docs/superpowers/specs/2026-12-12-auto-digital-key-design.md`

## Global Constraints

- **不执行任何 `git commit`**：用户未授权提交，所有任务只改工作区并跑验证。
- 构建/测试命令必须带 `ANDROID_HOME=D:/Sdk` 前缀（本机未设置 SDK 环境变量）。
- 不引入新的第三方依赖；单元测试统一用 `kotlin.test`。
- 所有新日志用 `Diag.i/w("autokey"|"ble"|...)`；不要 `println`。
- 自动解锁**只走蓝牙 RKE**（`controller.sendBleRke`），失败不回落云端、不弹 PIN。
- 自动解锁门控顺序：先 `refresh()`（成功即 `markBleOnline()`）→ 再查额度 → 再解锁。
- 沿用中文文案与现有组件（`ZoomBottomSheet`/`ZoomSwitch`/`ZoomListRow`/`ZoomButton`）。
- 真机 adb：`ANDROID_SERIAL=192.168.123.221:36157`（PLZ110）；调试包 applicationId 为 `net.neet.zoom.dev`，与正式包共存。装机前需用户确认。

---

### Task 1: 日志治理（取消异常 + 空气任务空态）

**Files:**
- Modify: `core/network/src/main/java/net/neet/zoom/core/network/client/IovClient.kt:63-66`
- Modify: `core/common/src/main/java/net/neet/zoom/core/common/FriendlyError.kt:53-62`
- Modify: `core/auth/src/main/java/net/neet/zoom/core/auth/VehicleRepository.kt:338`
- Test: `core/common/src/test/java/net/neet/zoom/core/common/FriendlyErrorTest.kt`（新建）
- Test: `core/network/src/test/java/net/neet/zoom/core/network/client/IovClientCancellationTest.kt`（新建）

**Interfaces:**
- Consumes: `IovApi.get/postForm/postJson`（现有 Retrofit 接口，`core/network/src/main/java/net/neet/zoom/core/network/api/IovApi.kt`）
- Produces: `IovClient` 在协程取消时向上抛出 `kotlinx.coroutines.CancellationException`；`friendlyMessage(...)` 对取消返回 `"已取消"`；`air-tasks` 的 code=1 视为成功空态。

- [ ] **Step 1: 写失败测试（FriendlyError 取消映射）**

新建 `core/common/src/test/java/net/neet/zoom/core/common/FriendlyErrorTest.kt`：

```kotlin
package net.neet.zoom.core.common

import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals

class FriendlyErrorTest {
    @Test
    fun `协程取消映射为已取消而不是网络错误`() {
        val e = CancellationException("r0 was cancelled")
        assertEquals("已取消", friendlyMessage("r0 was cancelled", e))
        assertEquals("已取消", friendlyMessage(e))
    }
}
```

- [ ] **Step 2: 跑测试确认失败**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:common:test --tests "net.neet.zoom.core.common.FriendlyErrorTest"`
Expected: FAIL（实际返回 `网络错误，请稍后重试`）。

- [ ] **Step 3: 实现 FriendlyError 映射**

在 `FriendlyError.kt` 的 `typed()` 的 `when` 中、`is SocketException` 之前加一行：

```kotlin
    is java.util.concurrent.CancellationException -> "已取消"
```

- [ ] **Step 4: 写失败测试（IovClient 取消传播）**

新建 `core/network/src/test/java/net/neet/zoom/core/network/client/IovClientCancellationTest.kt`：

```kotlin
package net.neet.zoom.core.network.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import net.neet.zoom.core.network.api.IovApi
import okhttp3.RequestBody
import okhttp3.ResponseBody
import kotlin.test.Test
import kotlin.test.assertFailsWith

class IovClientCancellationTest {
    private val cancelled = object : IovApi {
        override suspend fun get(url: String, query: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")

        override suspend fun postForm(url: String, fields: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")

        override suspend fun postJson(url: String, body: RequestBody, headers: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")
    }

    @Test
    fun `取消异常会继续向上抛出而不是变成错误结果`() {
        val client = IovClient(cancelled)
        assertFailsWith<CancellationException> {
            runBlocking { client.get("/app-third/api/car/data") }
        }
    }
}
```

- [ ] **Step 5: 跑测试确认失败**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:network:test --tests "net.neet.zoom.core.network.client.IovClientCancellationTest"`
Expected: FAIL（取消被 `catch (t: Throwable)` 吞掉，`assertFailsWith` 拿不到异常）。

- [ ] **Step 6: 实现 IovClient 取消传播**

`IovClient.run()` 的 try/catch 改为：

```kotlin
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 协程取消不是网络失败：转成 Outcome.Err 会把「正常取消」记成错误日志，
            // 还会让上层把已取消的请求当成业务失败去提示。
            throw e
        } catch (t: Throwable) {
            net.neet.zoom.core.common.Diag.w("iov", "$path ${t.javaClass.simpleName}")
            Outcome.Err(networkFailure(t), t)
        }
```

- [ ] **Step 7: 空气任务空态**

`VehicleRepository.fetchTasks` 中 air-tasks 一行改为：

```kotlin
        // 预约空调可能一条都没有，网关回 code=1「没有匹配项」——这是空态不是错误。
        // 不加 allowCodes 会每 30 秒打一条 W 日志，还把 acPlanSynced 留成 false。
        val aired = async { client.get("/app-third/api/control/air-tasks", q, allowCodes = setOf("1")) }
```

- [ ] **Step 8: 跑全部相关单测**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:common:test :core:network:test`
Expected: BUILD SUCCESSFUL，两个新测试 PASS。

---

### Task 2: BLE 限频 5 次 + 握手单次重试

**Files:**
- Modify: `core/blekey/src/main/java/net/neet/zoom/core/blekey/BleKeyGateway.kt:112-138, 351-370`
- Test: `core/blekey/src/test/java/net/neet/zoom/core/blekey/BleChannelPolicyTest.kt:66-74`（改限频断言）
- Test: `core/blekey/src/test/java/net/neet/zoom/core/blekey/HandshakeRetryTest.kt`（新建）

**Interfaces:**
- Produces: `internal fun retryableHandshakeFailure(message: String): Boolean`；`MAX_SCANS_IN_WINDOW = 5`（`scanThrottleDelayMs` 行为随之变化）。

- [ ] **Step 1: 改限频测试并确认失败**

把 `BleChannelPolicyTest` 中的限频测试替换为：

```kotlin
    @Test
    fun `扫描频率限制在窗口内前5次无延迟 第6次等待至窗口滑出`() {
        val t0 = 100_000L
        assertEquals(0L, scanThrottleDelayMs(listOf(t0, t0 + 1_000L, t0 + 2_000L), nowMs = t0 + 3_000L))

        val fiveStarts = listOf(t0, t0 + 5_000L, t0 + 10_000L, t0 + 15_000L, t0 + 20_000L)
        assertEquals(5_500L, scanThrottleDelayMs(fiveStarts, nowMs = t0 + 25_000L))
        assertEquals(0L, scanThrottleDelayMs(fiveStarts, nowMs = t0 + SCAN_WINDOW_MS))
    }
```

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:blekey:test --tests "net.neet.zoom.core.blekey.BleChannelPolicyTest"`
Expected: FAIL（第 5 次被限流，等待 10_500ms）。

- [ ] **Step 2: 实现限频 5**

`BleKeyGateway.kt` 中：

```kotlin
internal const val MAX_SCANS_IN_WINDOW = 5
```

- [ ] **Step 3: 写握手重试判定测试并确认失败**

新建 `core/blekey/src/test/java/net/neet/zoom/core/blekey/HandshakeRetryTest.kt`：

```kotlin
package net.neet.zoom.core.blekey

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandshakeRetryTest {
    @Test
    fun `链路断开或超时值得立刻重试一次`() {
        assertTrue(retryableHandshakeFailure("蓝牙连接断开（GATT status=19）"))
        assertTrue(retryableHandshakeFailure("蓝牙连接断开（GATT status=22）"))
        assertTrue(retryableHandshakeFailure("蓝牙钥匙握手超时"))
    }

    @Test
    fun `材料与地址类错误不重试`() {
        assertFalse(retryableHandshakeFailure("钥匙材料解密失败，请重新下载数字钥匙"))
        assertFalse(retryableHandshakeFailure("蓝牙地址非法：AA:BB"))
    }
}
```

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:blekey:test --tests "net.neet.zoom.core.blekey.HandshakeRetryTest"`
Expected: FAIL（函数不存在，编译失败）。

- [ ] **Step 4: 实现判定函数 + probeLocked 重试**

在 `BleKeyGateway.kt` 顶层（`rkeCode` 附近）加：

```kotlin
/** 握手失败是否值得同一轮内立刻重试一次：链路层断开/超时值得，材料/地址问题不值得。 */
internal fun retryableHandshakeFailure(message: String): Boolean =
    message.contains("断开") || message.contains("超时") || message.contains("GATT")
```

`probeLocked` 末尾（`handshake(mac)` 处）改为：

```kotlin
        val timeout = if (urgent) SCAN_FOREGROUND_MS else SCAN_BACKGROUND_MS
        if (scanForCar(mac, urgent = urgent, timeoutMs = timeout) != null) return
        // 扫到了就顺手把安全通道建起来。之前只标 Nearby 就收手，
        // 所以上车了 zoom 也一直在走云端远控，车端根本没见过钥匙。
        val first = handshake(mac)
        if (first == null || !retryableHandshakeFailure(first)) return
        // 车端偶发在订阅通知后断开（日志里 GATT 19），人还站在车边，
        // 等 1 秒重扫重试一次比等下一轮 25 秒强；只重试一次，失败回归正常节奏。
        Diag.i("ble", "handshake retry once: $first")
        delay(HANDSHAKE_RETRY_MS)
        if (scanForCar(mac, urgent = urgent, timeoutMs = timeout) == null) handshake(mac)
```

`private companion object` 中加：

```kotlin
        const val HANDSHAKE_RETRY_MS = 1_000L
```

- [ ] **Step 5: 跑 core:blekey 全部测试**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:blekey:test`
Expected: BUILD SUCCESSFUL。

---

### Task 3: RSSI 贯通（link → gateway → controller → UI 状态）

**Files:**
- Modify: `core/blekey/src/main/java/net/neet/zoom/core/blekey/BleKeyLink.kt`（字段、AuthSuccess、close、callback、companion）
- Modify: `core/blekey/src/main/java/net/neet/zoom/core/blekey/BleKeyGateway.kt`（接口 + 实现）
- Modify: `core/control/src/main/java/net/neet/zoom/core/control/VehicleController.kt:376-385`
- Modify: `app/src/main/java/net/neet/zoom/ui/AppViewModel.kt`（`AppUiState` + collect）

**Interfaces:**
- Produces:
  - `BleKeyLink.rssi: StateFlow<Int?>`（鉴权后每 3 秒 `readRemoteRssi`，断开为 null）
  - `BleKeyGateway.connectedRssi: StateFlow<Int?>`
  - `VehicleController.bleRssi: StateFlow<Int?>`
  - `VehicleController.sendBleRke(cmd: ControlCmd): Result<Unit>`（只走蓝牙，不回落云端）
  - `AppUiState.bleRssi: Int?`

- [ ] **Step 1: BleKeyLink 增加 RSSI**

在字段区（`_ready` 附近）加：

```kotlin
    private val _rssi = MutableStateFlow<Int?>(null)

    /** 已鉴权链路的实时信号强度（dBm）。未鉴权/断开为 null。 */
    val rssi: StateFlow<Int?> = _rssi.asStateFlow()

    private var rssiJob: Job? = null
```

import 增加 `kotlinx.coroutines.Job`。

`DkEvent.AuthSuccess` 分支（约 538-543 行）改为：

```kotlin
                is DkEvent.AuthSuccess -> {
                    _ready.value = true
                    Diag.i(TAG, "auth ok")
                    startRssiPolling()
                    authGate?.complete(Result.success(Unit))
                }
```

`close(reason: String)` 中加（`_ready.value = false` 之后）：

```kotlin
        rssiJob?.cancel()
        rssiJob = null
        _rssi.value = null
```

新增私有方法（放在 `close` 附近）：

```kotlin
    private fun startRssiPolling() {
        rssiJob?.cancel()
        rssiJob = scope.launch {
            while (_ready.value) {
                runCatching { gatt?.readRemoteRssi() }
                delay(RSSI_POLL_MS)
            }
        }
        Diag.i(TAG, "rssi polling start")
    }
```

`callback()` 的 `BluetoothGattCallback` 对象里加：

```kotlin
        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && activeAttempt == attempt) {
                _rssi.value = rssi
            }
        }
```

文件末尾 companion 中加：

```kotlin
        const val RSSI_POLL_MS = 3_000L
```

- [ ] **Step 2: Gateway 接口与实现**

`BleKeyGateway` 接口（`offlineLeft` 附近）加：

```kotlin
    /** 已鉴权链路的实时 RSSI；未连接或未鉴权为 null。 */
    val connectedRssi: StateFlow<Int?>
```

`AndroidBleKeyGateway` 加：

```kotlin
    override val connectedRssi: StateFlow<Int?> = link.rssi
```

- [ ] **Step 3: Controller 透传**

`VehicleController` 在 `bleOfflineLeft` 声明附近加：

```kotlin
    /** 数字钥匙链路的实时信号强度（dBm），自动开闭锁与设置页展示用。 */
    val bleRssi: StateFlow<Int?> = ble.connectedRssi

    /** 自动开闭锁专用：只走蓝牙 RKE，失败不回落云端、不弹 PIN。 */
    suspend fun sendBleRke(cmd: ControlCmd): Result<Unit> = ble.sendRke(cmd)
```

（`ControlCmd` 已在文件中 import；`StateFlow` 已 import。）

- [ ] **Step 4: AppUiState 透传**

`AppViewModel.kt` 的 `AppUiState` 中 `bleRke` 之后加：

```kotlin
    /** 数字钥匙实时信号强度（dBm）；未连接为 null。 */
    val bleRssi: Int? = null,
```

`init` 的 BLE collectors 区（`controller.bleRkeReady` 附近）加：

```kotlin
        viewModelScope.launch {
            controller.bleRssi.collectLatest { r -> _state.update { it.copy(bleRssi = r) } }
        }
```

- [ ] **Step 5: 编译验证**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:blekey:assembleDebug :core:control:assembleDebug :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL（此任务无单测，GATT 行为需真机验证）。

---

### Task 4: AutoKeyStore + 设置镜像

**Files:**
- Create: `app/src/main/java/net/neet/zoom/data/AutoKeyStore.kt`
- Modify: `app/src/main/java/net/neet/zoom/data/SettingsMirror.kt`（构造参数、restoreOnce、FILES）

**Interfaces:**
- Produces: `AutoKeyStore.enabled: StateFlow<Boolean>`、`setEnabled(on: Boolean)`、`reload()`；prefs 文件 `zoom_auto_key`，键 `enabled`。

- [ ] **Step 1: 新建 AutoKeyStore**

```kotlin
package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 无感开闭锁总开关。卸载重装后由 SettingsMirror 恢复。 */
@Singleton
class AutoKeyStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_auto_key", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    fun reload() {
        _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
    }
}
```

- [ ] **Step 2: 接入 SettingsMirror**

构造函数参数加 `private val autoKey: AutoKeyStore,`；`restoreOnce()` 中 `pile.reload()` 后加 `autoKey.reload()`；`FILES` 列表末尾加：

```kotlin
            "zoom_auto_key", // 无感开闭锁开关
```

- [ ] **Step 3: 编译验证**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL。

---

### Task 5: AutoKeyRules 纯逻辑 + 车门开启字段

**Files:**
- Create: `app/src/main/java/net/neet/zoom/service/AutoKeyRules.kt`
- Test: `app/src/test/java/net/neet/zoom/service/AutoKeyRulesTest.kt`
- Modify: `core/model/src/main/java/net/neet/zoom/core/model/VehicleSnapshot.kt`（`doorsOpen` 字段 + `anyDoorOpen` 属性）
- Modify: `core/auth/src/main/java/net/neet/zoom/core/auth/VehicleRepository.kt`（解析 `doorsOpen`）

**Interfaces:**
- Produces:
  - `sealed interface AutoKeyAction { None, Unlock, Lock, SkipLocked, SkipDoorOpen }`
  - `class AutoKeyRules(unlockRssi: Int = -70)`，字段 `armedUnlock: Boolean`（private set），方法：
    - `approachAction(rssis: List<Int>, snapshot: VehicleSnapshot?, offlineLeft: Int): AutoKeyAction`
    - `decidedUnlock()`
    - `walkAwayAction(snapshot: VehicleSnapshot?): AutoKeyAction`
    - `decidedWalkAway()`
  - `VehicleSnapshot.doorsOpen: Boolean`、`VehicleSnapshot.anyDoorOpen: Boolean`

- [ ] **Step 1: 加 VehicleSnapshot 字段与属性**

字段区（`trunk`/`energyTrunk` 附近）加：

```kotlin
    /** 任一门开启（车况缺该字段时恒为 false，只用于避免无效锁车，别当安全保证）。 */
    val doorsOpen: Boolean = false,
```

`trunkOpen` 属性下方加：

```kotlin
    /** 任一门或尾门未关。 */
    val anyDoorOpen: Boolean
        get() = doorsOpen || trunkOpen
```

- [ ] **Step 2: VehicleRepository 解析（别名宽取）**

`mapCondition` 里 `return VehicleSnapshot(` 之前加：

```kotlin
        // 车门开启状态：官方文档没有固定字段名，按常见别名宽取；取不到就当关着。
        val doorsOpen = listOf(
            d.deepInt("driverDoor", "leftFrontDoor"),
            d.deepInt("passengerDoor", "rightFrontDoor"),
            d.deepInt("leftRearDoor", "leftBackDoor"),
            d.deepInt("rightRearDoor", "rightBackDoor"),
        ).any { it == IovSignals.Door.OPEN }
```

构造参数里（`trunk = ...` 附近）加 `doorsOpen = doorsOpen,`。

- [ ] **Step 3: 写 AutoKeyRules 测试（先失败）**

新建 `app/src/test/java/net/neet/zoom/service/AutoKeyRulesTest.kt`：

```kotlin
package net.neet.zoom.service

import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoKeyRulesTest {
    private fun snapshot(
        locked: Boolean = false,
        speed: Double = 0.0,
        acc: Int = 0,
        power: Int = 0,
        stale: Boolean = false,
        doorsOpen: Boolean = false,
        trunk: Int = IovSignals.Door.CLOSE,
    ) = VehicleSnapshot(
        driverDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        passengerDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        leftRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        rightRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        vehicleSpeed = speed,
        accStatus = acc,
        powerStatusFeedBack = power,
        stale = stale,
        doorsOpen = doorsOpen,
        trunk = trunk,
    )

    @Test
    fun `信号够强且在停车状态时自动解锁`() {
        val rules = AutoKeyRules()
        assertEquals(
            AutoKeyAction.Unlock,
            rules.approachAction(listOf(-80, -72, -70), snapshot(), offlineLeft = 50),
        )
    }

    @Test
    fun `无读数或信号弱于阈值不解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.None, rules.approachAction(emptyList(), snapshot(), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-85, -71), snapshot(), 50))
    }

    @Test
    fun `车况未知或过期或行驶上电状态不解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), null, 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(stale = true), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(speed = 12.0), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(acc = 1), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(power = 2), 50))
    }

    @Test
    fun `离线额度耗尽不解锁`() {
        assertEquals(AutoKeyAction.None, AutoKeyRules().approachAction(listOf(-60), snapshot(), 0))
    }

    @Test
    fun `解锁成功后必须走远再回来才会再次解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.Unlock, rules.approachAction(listOf(-60), snapshot(), 50))
        rules.decidedUnlock()
        assertFalse(rules.armedUnlock)
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(), 50))
        rules.decidedWalkAway()
        assertTrue(rules.armedUnlock)
        assertEquals(AutoKeyAction.Unlock, rules.approachAction(listOf(-60), snapshot(), 50))
    }

    @Test
    fun `走远锁车 车况未知按未锁下发 已锁和车门未关跳过`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.Lock, rules.walkAwayAction(null))
        assertEquals(AutoKeyAction.Lock, rules.walkAwayAction(snapshot(locked = false)))
        assertEquals(AutoKeyAction.SkipLocked, rules.walkAwayAction(snapshot(locked = true)))
        assertEquals(AutoKeyAction.SkipDoorOpen, rules.walkAwayAction(snapshot(doorsOpen = true)))
        assertEquals(
            AutoKeyAction.SkipDoorOpen,
            rules.walkAwayAction(snapshot(trunk = IovSignals.Door.OPEN)),
        )
    }
}
```

- [ ] **Step 4: 跑测试确认失败**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:testDebugUnitTest --tests "net.neet.zoom.service.AutoKeyRulesTest"`
Expected: FAIL（`AutoKeyRules` 不存在，编译失败）。

- [ ] **Step 5: 实现 AutoKeyRules**

新建 `app/src/main/java/net/neet/zoom/service/AutoKeyRules.kt`：

```kotlin
package net.neet.zoom.service

import net.neet.zoom.core.model.VehicleSnapshot

/** 自动开闭锁的决策结果。 */
sealed interface AutoKeyAction {
    data object None : AutoKeyAction
    data object Unlock : AutoKeyAction
    data object Lock : AutoKeyAction
    data object SkipLocked : AutoKeyAction
    data object SkipDoorOpen : AutoKeyAction
}

/**
 * 无感开闭锁的纯判定逻辑：不碰 Android、不看时钟，方便单测。
 * 调用方负责「进入 Connected 边沿」「走远 10 秒」等时序。
 */
class AutoKeyRules(private val unlockRssi: Int = -70) {

    /**
     * 靠近解锁待命。解锁成功后置 false，走远处理完恢复。
     * 否则站在车边手动锁车后，下一次状态抖动会被反复自动解锁。
     */
    var armedUnlock: Boolean = true
        private set

    fun approachAction(
        rssis: List<Int>,
        snapshot: VehicleSnapshot?,
        offlineLeft: Int,
    ): AutoKeyAction {
        if (!armedUnlock) return AutoKeyAction.None
        val strongest = rssis.maxOrNull() ?: return AutoKeyAction.None
        if (strongest < unlockRssi) return AutoKeyAction.None
        if (offlineLeft <= 0) return AutoKeyAction.None
        // 车况拉不到或已过期就按未知处理：宁可不解锁，也不在行驶中开车门。
        if (snapshot == null || snapshot.stale) return AutoKeyAction.None
        if (snapshot.moving || snapshot.poweredOn) return AutoKeyAction.None
        return AutoKeyAction.Unlock
    }

    fun decidedUnlock() {
        armedUnlock = false
    }

    fun walkAwayAction(snapshot: VehicleSnapshot?): AutoKeyAction {
        // 车况拉不到按未锁保守处理：重复上锁无副作用，漏锁有后果。
        if (snapshot == null) return AutoKeyAction.Lock
        if (snapshot.doorsLocked) return AutoKeyAction.SkipLocked
        if (snapshot.anyDoorOpen) return AutoKeyAction.SkipDoorOpen
        return AutoKeyAction.Lock
    }

    fun decidedWalkAway() {
        armedUnlock = true
    }
}
```

- [ ] **Step 6: 跑测试确认通过**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:testDebugUnitTest --tests "net.neet.zoom.service.AutoKeyRulesTest"`
Expected: PASS。

---

### Task 6: DigitalKeyEngine（探测循环迁移 + 自动动作）

**Files:**
- Create: `app/src/main/java/net/neet/zoom/service/DigitalKeyEngine.kt`

**Interfaces:**
- Consumes: `AuthRepository.session: StateFlow<Session?>`、`VehicleController.{bleState, bleRssi, bleOfflineLeft, downloadBleKey, probeBle, setBleForeground, sendBleRke, submit, awaitGatewayIdle, markBleOnline, bleKeyMac}`（`bleKeyMac` 不需要）、`VehicleRepository.refresh()`、`AutoKeyStore.enabled`、`AppearanceStore.{sentryAuto, sentryLv}`、`AutoKeyRules`。
- Produces: `@Singleton DigitalKeyEngine`，方法 `poke()`、`setUiForeground(on: Boolean)`；构造即启动（init 内起协程）。

- [ ] **Step 1: 迁出现有循环逻辑（写引擎骨架）**

新建 `app/src/main/java/net/neet/zoom/service/DigitalKeyEngine.kt`：

```kotlin
package net.neet.zoom.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.blekey.nearCar
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AutoKeyStore

private const val TAG = "autokey"

/**
 * 数字钥匙的进程级引擎：探测循环 + 无感开闭锁状态机。
 *
 * 从 AppViewModel 搬出来是为了让它在界面销毁后继续工作：
 * DigitalKeyService 把进程保活，这里不依赖任何 ViewModel/Compose 生命周期。
 */
@Singleton
class DigitalKeyEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val controller: VehicleController,
    private val vehicleRepo: VehicleRepository,
    private val autoKey: AutoKeyStore,
    private val appearance: AppearanceStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val rules = AutoKeyRules()
    private val rssiWindow = ArrayDeque<Int>()

    @Volatile
    private var uiForeground = false

    init {
        scope.launch { probeLoop() }
        scope.launch { autoWatch() }
        scope.launch {
            controller.bleRssi.collect { rssi ->
                synchronized(rssiWindow) {
                    if (rssi == null) {
                        rssiWindow.clear()
                    } else {
                        rssiWindow.addLast(rssi)
                        while (rssiWindow.size > RSSI_SAMPLES) rssiWindow.removeFirst()
                    }
                }
            }
        }
    }

    /** 立即唤醒一轮探测（回前台、权限授予、开关变化时调用）。 */
    fun poke() {
        wake.trySend(Unit)
    }

    fun setUiForeground(on: Boolean) {
        uiForeground = on
        controller.setBleForeground(on)
    }

    private suspend fun probeLoop() {
        var forceNext = true
        while (true) {
            val carId = auth.session.value?.carId.orEmpty()
            if (carId.isBlank()) {
                withTimeoutOrNull(1_000L) { wake.receive() }
                continue
            }
            val force = forceNext
            forceNext = false
            when (controller.downloadBleKey()) {
                is Outcome.Ok -> controller.probeBle(urgent = uiForeground, force = force)
                is Outcome.Err -> Unit
            }
            val waitMs = when {
                uiForeground && controller.bleState.value == BleLinkState.Connected -> FG_VERIFY_MS
                uiForeground -> FG_SCAN_GAP_MS
                // 无感开闭锁开着时后台也要能几秒内发现人靠近，扫 6 秒歇 0.5 秒。
                autoKey.enabled.value -> AUTO_BG_GAP_MS
                else -> BG_GAP_MS
            }
            if (withTimeoutOrNull(waitMs) { wake.receive() } != null) forceNext = true
        }
    }

    private suspend fun autoWatch() = coroutineScope {
        var prev = controller.bleState.value
        var unlockJob: Job? = null
        var walkAwayJob: Job? = null
        controller.bleState.collect { state ->
            val wasConnected = prev == BleLinkState.Connected
            val auto = autoKey.enabled.value
            if (state == BleLinkState.Connected && !wasConnected) {
                walkAwayJob?.cancel()
                if (auto) {
                    unlockJob?.cancel()
                    unlockJob = launch { attemptUnlock() }
                }
            } else if (wasConnected && state != BleLinkState.Connected) {
                unlockJob?.cancel()
                if (auto) {
                    walkAwayJob?.cancel()
                    walkAwayJob = launch { walkAwayThenLock() }
                }
            }
            prev = state
        }
    }

    private suspend fun attemptUnlock() {
        // 刚鉴权时第一帧 RSSI 还没读回来，等它一会；等不到按未知处理（规则里会跳过）。
        val deadline = System.currentTimeMillis() + RSSI_WAIT_MS
        while (controller.bleRssi.value == null && System.currentTimeMillis() < deadline) {
            if (controller.bleState.value != BleLinkState.Connected) return
            delay(100L)
        }
        val snapshot = pullSnapshot(UNLOCK_PULL_TIMEOUT_MS)
        val samples = synchronized(rssiWindow) { rssiWindow.toList() }
        when (rules.approachAction(samples, snapshot, controller.bleOfflineLeft.value)) {
            AutoKeyAction.Unlock -> {
                val r = controller.sendBleRke(ControlCmd.UnLockDoor)
                if (r.isSuccess) {
                    rules.decidedUnlock()
                    Diag.i(TAG, "auto unlock ok rssi=${samples.lastOrNull()}")
                    toast("已自动解锁")
                } else {
                    Diag.w(TAG, "auto unlock fail ${r.exceptionOrNull()?.message}")
                }
            }
            else -> Unit
        }
    }

    private suspend fun walkAwayThenLock() {
        delay(WALK_AWAY_MS)
        // 期间又连上（或扫描到车）就当作没走远。
        if (controller.bleState.value.nearCar) return
        val snapshot = pullSnapshot(LOCK_PULL_TIMEOUT_MS)
        when (rules.walkAwayAction(snapshot)) {
            AutoKeyAction.Lock -> {
                when (val r = controller.submit(ControlRequest(ControlCmd.LockDoor))) {
                    is Outcome.Ok -> {
                        Diag.i(TAG, "auto lock ok")
                        toast("车辆已自动落锁")
                        followUpSentry()
                    }
                    is Outcome.Err -> {
                        Diag.w(TAG, "auto lock fail ${r.message}")
                        toast(r.message, fail = true)
                    }
                }
                rules.decidedWalkAway()
            }
            AutoKeyAction.SkipLocked -> {
                Diag.i(TAG, "auto lock skip: already locked")
                rules.decidedWalkAway()
            }
            AutoKeyAction.SkipDoorOpen -> {
                Diag.i(TAG, "auto lock skip: door open")
                toast("车门未关，未自动闭锁")
                rules.decidedWalkAway()
            }
            else -> Unit
        }
    }

    /** 后台没有 UI 轮询，必须自己拉一次车况；拉到就等于联网核对，顺手回满离线额度。 */
    private suspend fun pullSnapshot(timeoutMs: Long): VehicleSnapshot? {
        val r = withTimeoutOrNull(timeoutMs) { vehicleRepo.refresh() } ?: return null
        return if (r is Outcome.Ok) {
            controller.markBleOnline()
            r.value
        } else {
            null
        }
    }

    /** 与 UI 手动锁车的自动哨兵保持一致：锁车成功后补一条，重复开启无害。 */
    private suspend fun followUpSentry() {
        if (!appearance.sentryAuto()) return
        controller.awaitGatewayIdle()
        delay(SENTRY_GAP_MS)
        val req = ControlRequest(
            ControlCmd.SetSentryMode,
            mapOf("sts" to "1", "lv" to appearance.sentryLv().toString()),
        )
        when (val r = controller.submit(req)) {
            is Outcome.Ok -> Diag.i(TAG, "auto sentry ok")
            is Outcome.Err -> Diag.w(TAG, "auto sentry fail ${r.message}")
        }
    }

    private fun toast(message: String, fail: Boolean = false) {
        // 引擎在后台也跑，Toast 必须切到主线程；没有界面时它会挂在应用层的 Toast 队列上。
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
        if (fail) Diag.w(TAG, "toast(fail): $message")
    }

    private companion object {
        const val FG_VERIFY_MS = 3_000L
        const val FG_SCAN_GAP_MS = 4_500L
        const val AUTO_BG_GAP_MS = 500L
        const val BG_GAP_MS = 25_000L
        const val WALK_AWAY_MS = 10_000L
        const val RSSI_WAIT_MS = 2_500L
        const val UNLOCK_PULL_TIMEOUT_MS = 5_000L
        const val LOCK_PULL_TIMEOUT_MS = 6_000L
        const val SENTRY_GAP_MS = 760L
        const val RSSI_SAMPLES = 3
    }
}
```

- [ ] **Step 2: 编译验证**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL。

---

### Task 7: 前台服务 + 开机接收器 + 清单 + ZoomApp

**Files:**
- Create: `app/src/main/java/net/neet/zoom/service/DigitalKeyService.kt`
- Create: `app/src/main/java/net/neet/zoom/service/BootReceiver.kt`
- Modify: `app/src/main/AndroidManifest.xml`（权限、service、receiver）
- Modify: `app/src/main/java/net/neet/zoom/ZoomApp.kt`（构造引擎、按开关拉起服务）

**Interfaces:**
- Consumes: `DigitalKeyEngine`、`AutoKeyStore`、`AuthRepository.session`、`VehicleController.bleState`
- Produces: `DigitalKeyService.intent(context: Context): Intent`；通知渠道 `digital_key`，通知 ID `2200`。

- [ ] **Step 1: DigitalKeyService**

```kotlin
package net.neet.zoom.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.data.AutoKeyStore

/**
 * 无感开闭锁的保活壳：只负责常驻通知与进程存活，
 * 探测/判定/下发都在 [DigitalKeyEngine] 里。
 */
@AndroidEntryPoint
class DigitalKeyService : Service() {

    @Inject
    lateinit var controller: VehicleController

    @Inject
    lateinit var autoKey: AutoKeyStore

    @Inject
    lateinit var engine: DigitalKeyEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForegroundCompat(notification(statusText(controller.bleState.value)))
        engine.poke()
        scope.launch {
            controller.bleState.collect { state ->
                updateNotification(statusText(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!autoKey.enabled.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(notification(statusText(controller.bleState.value)))
        engine.poke()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun statusText(state: BleLinkState): String = when (state) {
        BleLinkState.Connected -> "已连接车辆 · 靠近自动解锁，离开自动闭锁"
        BleLinkState.Nearby -> "已发现车辆 · 正在建立数字钥匙通道"
        else -> "正在搜寻车辆 · 靠近自动解锁，离开自动闭锁"
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_lock)
            .setContentTitle("数字钥匙运行中")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundCompat(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    private fun updateNotification(text: String) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, notification(text))
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "数字钥匙", NotificationManager.IMPORTANCE_LOW).apply {
                description = "无感开闭锁后台运行提示"
            },
        )
    }

    companion object {
        private const val CHANNEL = "digital_key"
        private const val NOTIF_ID = 2200

        fun intent(context: Context): Intent = Intent(context, DigitalKeyService::class.java)
    }
}
```

- [ ] **Step 2: BootReceiver**

```kotlin
package net.neet.zoom.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.data.AutoKeyStore

/** 开机/应用更新后把无感开闭锁的服务拉起来。connectedDevice 类型允许从 BOOT_COMPLETED 启动。 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject
    lateinit var autoKey: AutoKeyStore

    @Inject
    lateinit var auth: AuthRepository

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        if (!autoKey.enabled.value || auth.session.value == null) return
        runCatching {
            ContextCompat.startForegroundService(context, DigitalKeyService.intent(context))
        }.onFailure {
            // Android 12+ 偶发后台启动限制；服务会在下次打开 App 时再拉起。
            net.neet.zoom.core.common.Diag.w("autokey", "boot start service fail: ${it.javaClass.simpleName}")
        }
    }
}
```

- [ ] **Step 3: 清单**

`<manifest>` 权限区（`REQUEST_INSTALL_PACKAGES` 之后）加：

```xml
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
```

`<application>` 内（WidgetPinnedReceiver 之后）加：

```xml
        <!-- 无感开闭锁保活服务；connectedDevice 允许从开机广播启动。 -->
        <service
            android:name=".service.DigitalKeyService"
            android:exported="false"
            android:foregroundServiceType="connectedDevice" />

        <receiver
            android:name=".service.BootReceiver"
            android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
            </intent-filter>
        </receiver>
```

- [ ] **Step 4: ZoomApp 构造引擎并按开关拉起服务**

`ZoomApp.kt` 改为（保留原有 DiagFiles/SignScheduler/MemberDayScheduler/快捷键逻辑）：

```kotlin
package net.neet.zoom

import android.app.Application
import androidx.core.content.ContextCompat
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.InstallIn
import dagger.hilt.EntryPoint
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AppShortcuts
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.data.DiagFiles
import net.neet.zoom.service.DigitalKeyEngine
import net.neet.zoom.service.DigitalKeyService
import net.neet.zoom.work.MemberDayScheduler
import net.neet.zoom.work.SignScheduler

@HiltAndroidApp
class ZoomApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagFiles.install(this)
        ZoomIcons.warm()
        SignScheduler.ensure(this)
        MemberDayScheduler.ensure(this)
        val entry = EntryPointAccessors.fromApplication(this, ShortcutsEntry::class.java)
        entry.shortcuts().sync(entry.appearance().state.value.paint)
        // 引擎构造即启动探测器；界面没打开也要跑（服务保活后进程重建走这里）。
        entry.engine()
        if (entry.autoKey().enabled.value && entry.auth().session.value != null) {
            runCatching {
                ContextCompat.startForegroundService(this, DigitalKeyService.intent(this))
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ShortcutsEntry {
    fun shortcuts(): AppShortcuts
    fun appearance(): AppearanceStore
    fun autoKey(): AutoKeyStore
    fun engine(): DigitalKeyEngine
    fun auth(): AuthRepository
}
```

- [ ] **Step 5: 编译验证**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL。

---

### Task 8: UI 弹窗 + AppViewModel 接线

**Files:**
- Create: `app/src/main/java/net/neet/zoom/ui/settings/DigitalKeySheet.kt`
- Modify: `app/src/main/java/net/neet/zoom/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/net/neet/zoom/ui/AppViewModel.kt`（循环迁移、开关、状态）
- Modify: `app/src/main/java/net/neet/zoom/ui/ZoomRoot.kt:424-463`

**Interfaces:**
- Consumes: `AutoKeyStore`、`DigitalKeyEngine`、`DigitalKeyService`、`AppUiState.{bleRssi, autoKeyEnabled}`
- Produces: `AppViewModel.setAutoKeyEnabled(on: Boolean)`；`DigitalKeySheet(...)` Composable。

- [ ] **Step 1: AppViewModel：注入 + 状态**

构造参数加 `private val autoKey: AutoKeyStore,`、`private val engine: DigitalKeyEngine,`。

`AppUiState` 加：

```kotlin
    /** 无感开闭锁总开关。 */
    val autoKeyEnabled: Boolean = false,
```

`init` 加：

```kotlin
        viewModelScope.launch {
            autoKey.enabled.collectLatest { on -> _state.update { it.copy(autoKeyEnabled = on) } }
        }
```

- [ ] **Step 2: AppViewModel：删掉旧循环，委托引擎**

删除字段 `bleJob`、`bleForeground`、`bleWake`（191 行附近），以及常量 `BLE_FG_VERIFY_CONNECTED_MS`、`BLE_FG_SCAN_GAP_MS`、`BLE_BG_INTERVAL_MS`。

替换方法：

```kotlin
    fun startDigitalKey() {
        engine.poke()
    }

    fun onForeground() {
        engine.setUiForeground(true)
        sync.onForeground()
    }

    fun onBackground() {
        engine.setUiForeground(false)
        sync.onBackground()
    }

    /** 回到前台立刻扫一轮或核对连接。走远再回来打开 App 时，别干等定时轮询。 */
    fun pokeDigitalKey() {
        engine.setUiForeground(true)
        engine.poke()
    }

    fun stopDigitalKey() {
        controller.disconnectBle()
        appContext.stopService(DigitalKeyService.intent(appContext))
    }

    fun setAutoKeyEnabled(on: Boolean) {
        autoKey.setEnabled(on)
        if (on) {
            runCatching {
                ContextCompat.startForegroundService(appContext, DigitalKeyService.intent(appContext))
            }.onFailure { Diag.w("autokey", "start service fail: ${it.javaClass.simpleName}") }
            engine.poke()
            toast("无感开闭锁已开启", ToastKind.Ok)
        } else {
            appContext.stopService(DigitalKeyService.intent(appContext))
            toast("已关闭无感开闭锁")
        }
    }
```

删除原 `startDigitalKey()`（415-444 行的循环体），并清理 import：新增 `net.neet.zoom.data.AutoKeyStore`、`net.neet.zoom.service.DigitalKeyEngine`、`net.neet.zoom.service.DigitalKeyService`、`androidx.core.content.ContextCompat`；若 `Channel`（`bleWake` 用）无其他用途则删除 import（编译会提示）。

- [ ] **Step 3: DigitalKeySheet**

新建 `app/src/main/java/net/neet/zoom/ui/settings/DigitalKeySheet.kt`：

```kotlin
package net.neet.zoom.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType

/** 数字钥匙设置弹窗：无感开闭锁总开关、离线额度、后台运行与重新同步入口。 */
@Composable
fun DigitalKeySheet(
    ble: BleLinkState,
    offlineLeft: Int,
    rssi: Int?,
    autoEnabled: Boolean,
    onToggleAuto: (Boolean) -> Unit,
    onRetryKey: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    val ignoringBattery = remember {
        (context.getSystemService(PowerManager::class.java))
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    ZoomBottomSheet(onDismiss = onDismiss) {
        BasicText(
            "数字钥匙",
            style = ZoomType.headline.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(statusLine(ble, rssi), style = ZoomType.caption.copy(color = c.text2))
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "无感开闭锁",
                    style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    "靠近自动蓝牙解锁，离开自动落锁 · 后台常驻 · 仅当前车辆",
                    style = ZoomType.caption.copy(color = c.text2),
                )
            }
            ZoomSwitch(on = autoEnabled, onToggle = { onToggleAuto(!autoEnabled) })
        }

        Spacer(Modifier.height(12.dp))
        BasicText(
            when {
                offlineLeft <= 0 -> "离线额度已用尽 · 蓝牙控车暂停，联网后自动恢复"
                offlineLeft < 10 -> "离线额度 $offlineLeft/50 · 联网打开一次 App 即可恢复"
                else -> "离线额度 $offlineLeft/50 · 联网自动回满"
            },
            style = ZoomType.caption.copy(
                color = if (offlineLeft <= 0) c.attn else c.text3,
            ),
        )

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZoomButton(
                text = if (ignoringBattery) "后台运行已允许" else "允许后台运行",
                onClick = {
                    if (!ignoringBattery) {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                style = ZoomButtonStyle.Secondary,
                enabled = !ignoringBattery,
            )
            ZoomButton(
                text = "重新同步钥匙",
                onClick = onRetryKey,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun statusLine(ble: BleLinkState, rssi: Int?): String {
    val signal = when {
        rssi == null -> ""
        rssi >= -70 -> " · 信号强（$rssi dBm）"
        rssi >= -85 -> " · 信号中（$rssi dBm）"
        else -> " · 信号弱（$rssi dBm）"
    }
    return when (ble) {
        BleLinkState.Connected -> "已连接车辆$signal"
        BleLinkState.Nearby -> "已发现车辆$signal"
        BleLinkState.Scanning -> "正在搜寻车辆"
        BleLinkState.Unavailable -> "蓝牙不可用"
        BleLinkState.Idle -> "等待靠近车辆"
    }
}
```

注意：`c.attn`、`c.text3` 已在 ZoomColors 中确认存在；`ZoomButton.enabled`、`ZoomButtonStyle.Secondary` 也已确认。

- [ ] **Step 4: SettingsScreen 接入**

参数表加：

```kotlin
    bleRssi: Int? = null,
    autoKeyEnabled: Boolean = false,
    onSetAutoKey: (Boolean) -> Unit = {},
```

新增本地状态 `var keySheet by remember { mutableStateOf(false) }`；「数字钥匙」行改为：

```kotlin
                    ZoomListRow(
                        "数字钥匙",
                        if (autoKeyEnabled) "无感开闭锁已开启 · $keySub" else keySub,
                        ZoomIcons.Key,
                        onClick = { keySheet = true },
                    )
```

`SettingsScreen` 末尾（`nickDialog` 块之后）加：

```kotlin
    if (keySheet) {
        DigitalKeySheet(
            ble = ble,
            offlineLeft = bleOfflineLeft,
            rssi = bleRssi,
            autoEnabled = autoKeyEnabled,
            onToggleAuto = onSetAutoKey,
            onRetryKey = onRetryKey,
            onDismiss = { keySheet = false },
        )
    }
```

- [ ] **Step 5: ZoomRoot 接线**

`SettingsScreen(...)` 调用里加：

```kotlin
                                bleRssi = app.bleRssi,
                                autoKeyEnabled = app.autoKeyEnabled,
                                onSetAutoKey = { on ->
                                    if (on && !bleReady()) blePermissionLauncher.launch(blePermissions)
                                    appVm.setAutoKeyEnabled(on)
                                },
```

- [ ] **Step 6: 编译 + 单测**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL，`AutoKeyRulesTest` PASS。

---

### Task 9: 全量构建与真机验证

**Files:** 无新增；只跑验证。

- [ ] **Step 1: 全量单测**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :core:common:test :core:network:test :core:blekey:test :app:testDebugUnitTest`
Expected: 全部 PASS。

- [ ] **Step 2: 构建调试包**

Run: `ANDROID_HOME=D:/Sdk ./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL，产物 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 3: 装机（需用户确认后执行）**

Run: `D:/Sdk/platform-tools/adb.exe -s 192.168.123.221:36157 install -r app/build/outputs/apk/debug/app-debug.apk`
Expected: Success（`net.neet.zoom.dev`，与正式包共存；首次需在手机上登录）。

- [ ] **Step 4: 后台保活冒烟**

```bash
D:/Sdk/platform-tools/adb.exe -s 192.168.123.221:36157 shell dumpsys activity services net.neet.zoom.dev | grep -i DigitalKey
D:/Sdk/platform-tools/adb.exe -s 192.168.123.221:36157 shell dumpsys notification --noredact | grep -i "数字钥匙" | head
```

Expected: 服务在跑、通知存在。然后按 Home 划走界面，重复上面命令确认服务仍在（开关开启的前提下）。

- [ ] **Step 5: 日志验收（功能开启一段时间后）**

拉取诊断日志（同 `scripts/pull-diag.ps1` 的路径，调试包路径为 `net.neet.zoom.dev`）：

```bash
MSYS_NO_PATHCONV=1 D:/Sdk/platform-tools/adb.exe -s 192.168.123.221:36157 pull /sdcard/Android/data/net.neet.zoom.dev/files/diag/zoom.log tmp/diag/zoom-dev.log
```

检查：`grep "autokey" tmp/diag/zoom-dev.log` 有周期探测；`grep "unmapped\|没有匹配项"` 应基本消失；后台空窗不再出现。

- [ ] **Step 6: 真车项（用户配合）**

1. 靠近车辆（App 在后台）：应自动解锁并 toast「已自动解锁」；`Diag` 里 `autokey auto unlock ok rssi=...`。
2. 熄火关门离开 10 秒以上：应自动落锁；`autokey auto lock ok`。
3. 站在车边手动锁车：不应被立刻自动解锁（armed 机制）。
4. 关闭开关：服务停止、通知消失，扫描节奏回到 25 秒。

---

## 计划自查（Spec 对照）

- 弹窗/总开关/限额展示 → Task 8；服务保活/开机自启/通知 → Task 7；RSSI → Task 3；
- 自动解锁（边沿+RSSI+停车+额度+先刷新）→ Task 5/6；自动闭锁（10 秒+现拉车况+车门未关）→ Task 5/6；
- 扫描节奏与限频 → Task 2/6；额度回满 → Task 6（`pullSnapshot` → `markBleOnline`）；
- 日志治理三项 → Task 1；握手重试 → Task 2；
- 测试/构建/真机验证 → Task 9。

---

## 执行记录（2026-12-12）

- Task 1–8 全部实现；单测 `core:common / core:network / core:blekey / core:model / app` 全部通过；`assembleRelease` 构建成功并已 `adb install -r` 覆盖安装到 PLZ110（versionName 0.2.8）。
- 真机冒烟通过：`DigitalKeyService` `isForeground=true foregroundId=2200 types=0x10`（connectedDevice）、通知渠道 `digital_key`、开关状态持久化、App 重启自动补拉服务、通知在 Home/锁屏后保留。
- **设计修正（验证发现）**：熄屏后 CPU 休眠，定时器驱动的周期扫描不会执行（进程未冻结、FGS 正常）。靠近检测改为「无超时 LOW_POWER 常驻扫描 + 短时 Partial WakeLock（解锁 25s / 走远 20s）」，扫描由蓝牙控制器执行、广播到来唤醒进程。实测熄屏 Dozing 60 秒 LOW_POWER 扫描累计 12.5s→77.5s、进程 `isFrozen=false`。Spec §5 已同步更新。
- 待真车验证：靠近自动解锁时延与 RSSI 阈值（-70 起步）、离开自动闭锁、车边手动锁车不被反复解锁、额度回满链路。深度 Doze / OEM 省电策略如仍拦截，使用弹窗内「允许后台运行」加入电池优化白名单。
