# 数字钥匙无感开闭锁（后台保活）设计

- 日期：2026-12-12
- 状态：已确认（用户批准：单总开关、前台服务保活、自动解锁仅蓝牙、行驶/状态未知不自动解锁）
- 关联：设置页「数字钥匙」弹窗、BLE 数字钥匙模块、诊断日志问题治理

## 1. 背景与目标

用户要求：

1. 设置页点击「数字钥匙」弹出设置页，提供**一个总开关**：开启后靠近车辆自动解锁、离开车辆自动闭锁。
2. 功能必须**后台常驻生效**（App 在后台、划掉界面后仍然工作），否则没有意义。
3. 顺带修复近期诊断日志中发现的问题。

真实日志证据（12-10 14:44 → 12-12 21:01）：

- 进程被系统冻结/回收后后台轮询完全停止（12-11 21:19 → 12-12 00:00、凌晨 → 08:58 无任何日志），必须前台服务保活。
- 12-12 18:38–18:39 连续 3 次锁车失败（蓝牙 RKE code=5，云端「请先关闭车门」），说明人离开后车辆可能未锁。
- 12-12 18:58 近车鉴权连续失败（车端断开 GATT 19、二次握手超时 GATT 22），与切后台后进程被冻结相关，保活可缓解。

## 2. 非目标

- 手表端不实现无感开闭锁（手表 BLE 通道独立，后续单独评估）。
- 用户手动「强行停止」应用后不工作（Android 限制，无法绕过）。
- 多车并行自动：只对当前登录车辆的钥匙生效。

## 3. 总体架构

```
                    ┌───────────────────────────────┐
                    │  DigitalKeyService (FGS)       │
                    │  connectedDevice · START_STICKY│
                    │  通知栏常驻 · 开机自启          │
                    └──────────────┬────────────────┘
                                   │ 保证进程存活
┌──────────────┐   flows   ┌───────▼─────────┐   指令    ┌──────────────────────┐
│ AppViewModel │ ────────▶ │ DigitalKeyEngine│ ────────▶ │ VehicleController     │
│ (UI 状态/弹窗)│ ◀──────── │ 探测循环+自动状态机│           │ BLE RKE / Cloud       │
└──────────────┘           └───────┬─────────┘           └──────────┬───────────┘
                                   │ 观察                             │ RSSI
                          ┌────────▼────────┐              ┌─────────▼─────────┐
                          │ BleLinkState    │              │ BleKeyLink.rssi    │
                          │ AutoKeyStore    │              │ (readRemoteRssi)   │
                          └─────────────────┘              └───────────────────┘
```

- **DigitalKeyEngine**（`app/service/`，Hilt `@Singleton`）：进程级单例，拥有独立 CoroutineScope。承接 `AppViewModel.startDigitalKey()` 的探测循环（AppViewModel.kt:415-444），并运行自动开闭锁状态机。UI 销毁不影响它；进程存活即生效。
  - 自行观察 `AuthRepository.session`：登录后自动开跑、登出即停，不依赖界面。
  - 自行注入 `VehicleRepository.refresh()` 获取**新鲜车况**（后台没有 UI 轮询，不能依赖界面缓存）；成功后调用 `controller.markBleOnline()` 顺带把离线额度回满（与 `VehicleSync.kt:256` 的现有行为一致）。
- **DigitalKeyService**（`app/service/`）：前台服务，类型 `connectedDevice`，仅负责「保活 + 常驻通知」。开关关闭或登出即停止。
- **AutoKeyRules**：纯逻辑状态机（无 Android 依赖，注入时钟/阈值），便于单测。
- **AutoKeyStore**（`app/data/`）：prefs `zoom_auto_key`，单键 `enabled`；纳入 `SettingsMirror` 镜像（卸载重装可恢复）。

## 4. 自动开闭锁逻辑

### 4.1 信号强度

- `BleKeyLink` 新增 `rssi: StateFlow<Int?>`：鉴权完成后每 3 秒 `readRemoteRssi()`，`onReadRemoteRssi` 成功即更新；断开/关闭置 `null`。
- 经 `BleKeyGateway` → `VehicleController` 透传，`AppUiState.bleRssi` 供弹窗展示（强 ≥ -70；中 -70 ~ -85；弱 < -85）。
- 解锁判定使用最近 3 次采样的**最大值**（抗瞬时抖动）；阈值常量 `UNLOCK_RSSI = -70`。

### 4.2 自动解锁（边沿触发）

触发条件（全部满足）：

1. 总开关开启、已登录、当前车有可用数字钥匙；
2. BLE 状态**刚变为 `Connected`**（从非近车状态进入，天然排除「停车未走远」）；
3. RSSI（近 3 次最大值）≥ -70；无读数视为未知 → 不解锁；
4. 停车判定：进入 `Connected` 后立即拉一次新鲜车况（`VehicleRepository.refresh()`，5 秒超时；成功同时回满离线额度）；要求 `vehicleSpeed == 0.0 && accStatus == 0`；拉取失败视为未知 → 不解锁（用户已确认）；
5. `armedUnlock == true`（初始 true；自动解锁成功后置 false，**再次离开车辆后**恢复）；
6. **先刷新、后查额度**：第 4 步的车况拉取成功即已通过 `markBleOnline()` 把离线额度回满；之后要求 `offlineLeft > 0`。额度为 0 只可能发生无网/刷新失败，此时跳过解锁——不发指令、不耗额度、不弹 PIN、不重试。

动作：经 BLE `sendRke(UnLockDoor)`；成功 → toast「已自动解锁」，`armedUnlock = false`。

### 4.5 离线额度保障

- 机制现状：上限 50 次，每次蓝牙 RKE 成功 -1；**拉到车况成功即回满**（`VehicleSync.pull` → `markBleOnline()`），但该轮询由 UI 驱动，后台保活后不再执行。
- 保障措施：
  1. 引擎每次进入 `Connected` 都拉一次车况（见 4.2），成功即回满额度——只要手机有网，额度基本恒定满额，只有真实无网场景才消耗；
  2. 弹窗常驻显示「离线额度 N/50」；低于 10 次时提示「联网打开一次 App 即可恢复」；为 0 时注明「蓝牙控车已暂停，联网后自动恢复」；
  3. 额度为 0 时自动解锁静默跳过且不重试（不产生额外消耗）；
  4. 车端计数独立于本地：手机联网只回满本地镜像，车端在其自身联网时重置。车端先耗尽时 RKE 会被拒，按现有失败 toast 如实提示（需车辆联网），App 不代为刷新。

### 4.3 自动闭锁（离开判定）

- 记录 `nearEver = true` 当 BLE 进入 `Nearby/Connected`。
- BLE 离开 `Connected` 后启动 10 秒「走远判定」计时；期间重新 `Connected` 则取消。
- 计时到期仍不在近车状态（`Idle/Scanning/Unavailable`）时，现拉一次车况（6 秒超时）再决策：
  1. 拉取成功且 `doorsLocked == true` → 跳过（无需指令）；
  2. 拉取成功且存在车门/尾门未关 → 跳过并 toast「车门未关，未自动闭锁」（车端本来也会拒绝）；
  3. 拉取成功且未锁，或拉取失败（状态未知，按未锁保守处理）→ 云端下发 `LockDoor`；成功 toast「已自动落锁」；失败仅 toast 原因（车端在钥匙断开时通常已自锁）。
- 闭锁成功且 `sentryAuto == 1` 时补发 `SetSentryMode`（与 UI 手动锁车的自动哨兵行为一致，重复开启无害）。
- 闭锁完成后 `armedUnlock = true`（下次靠近可再自动解锁）。
- 现有 `VehicleSync.markWalkAwayLocked()`（界面标记车端自锁）保留，两者不冲突：自动闭锁决策使用**指令下发前的快照**，不看被标记后的乐观态。

### 4.4 防误触要点

- 只对「非近车 → 近车」的**进入边沿**解锁，站车边手动锁车后不会被反复解锁。
- 行驶中不解锁（速度/ACC 双门控，未知不解锁）。
- 自动闭锁有 10 秒宽限，信号闪断后重新连上就不锁。

## 5. 探测节奏

真机验证发现：熄屏后 CPU 进入休眠，**基于定时器的周期扫描完全停跑**（进程未被冻结、前台服务仍在，但协程不再被调度）。因此靠近检测改为「常驻近场监视」：

| 机制 | 说明 |
|---|---|
| **常驻近场监视（watch）** | 开启无感后，网关按车钥匙 MAC 注册一个**无超时的 LOW_POWER BLE 扫描**。扫描由蓝牙控制器执行，不依赖 CPU 定时器；广播到来即可唤醒进程。扫到后 RSSI ≥ **-85** 才尝试握手，失败按 2/4/8/10 秒退避重试。 |
| **短时唤醒锁** | 自动解锁动作持有 25 秒 `PARTIAL_WAKE_LOCK`、走远闭锁持有 20 秒，保证握手/拉车况/10 秒走远计时不被休眠打断。 |
| **定时探测（保留）** | 前台、手动重试、已连接核对仍走原有探测循环；watch 开启且未连接时不再周期性扫描（前台 5 秒一轮仅做状态核对，后台 15 秒）。 |
| **关闭无感后** | watch 停止，恢复原有前台 4.5 秒 / 后台 25 秒节奏。 |

扫描限频常量 `MAX_SCANS_IN_WINDOW` 由 4 调整为 5（`BleKeyGateway.kt`），仍处于系统后台扫描限制内。常驻 LOW_POWER 扫描比周期扫描更省电，弹窗内注明「后台常驻会略微增加耗电」。

实测（PLZ110 / Android 17，release 包）：熄屏 Dozing 60 秒期间，LOW_POWER 扫描持续累积（12.5s → 77.5s），进程 `isFrozen=false`，服务保持前台。

### 5.1 定位门控（2026-12-12 追加）

常驻扫描仍是明显的电量成本，改为用「手机与车辆的距离」自动启停：

- 车辆位置：`AutoKeyStore` 持久化最近一次车况里的 `lat/lng`（GCJ-02，`hasFix` 时写入）；UI 轮询与引擎在靠近/走远时拉车况都会更新，停车点随车移动。
- 手机位置：`LocationGate` 读取最近位置（GPS/网络/被动取最新），并注册低频网络定位更新（约 120 秒 / 50 米）。
- 判定（`GeoRules`，纯函数 + 单测）：≤500 米开扫描；≥800 米关扫描（300 米滞回）；定位不可用（未授权后台定位、无信号、车辆位置未知、精度 >1.5km）时**回退为常驻扫描**，保证解锁可用性。
- 权限：新增 `ACCESS_BACKGROUND_LOCATION`；弹窗提供「授权后台定位（省电）」入口与门控状态提示。
- 预期效果：离车 800 米后 BLE 扫描停止，仅保留低频定位检查（Doze 下系统进一步推迟）；在家/单位离车近时仍常驻扫描——这是即时解锁的必要成本。

## 6. 服务与系统集成

- `AndroidManifest.xml`：
  - 权限：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`WAKE_LOCK`；
  - `DigitalKeyService`：`foregroundServiceType="connectedDevice"`，`exported=false`；
  - `BootReceiver`：监听 `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`；`connectedDevice` 类型允许从 BOOT_COMPLETED 启动（targetSdk 35+ 的受限类型不含它，已对照官方行为变更确认）。
- 通知渠道 `digital_key`（LOW 重要性），标题「数字钥匙运行中」，正文随状态更新（搜寻中/已连接/额度用尽），点击打开 `MainActivity`。
- 启动时机：开启开关时、App 启动时（若开关开启且已登录）、开机/应用更新后。
- 停止时机：关闭开关、退出登录、账号切换。
- 电池优化：弹窗提供「后台运行设置」入口，未忽略时一键跳转 `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`。

## 7. UI（设置页弹窗）

`SettingsScreen` 的「数字钥匙」行点击改为打开 `DigitalKeySheet`：

- 状态行：沿用现有 `keySub` 文案；连接时附信号强度（强/中/弱）；常驻显示「离线额度 N/50」。
- 总开关「无感开闭锁」；副文案「靠近自动蓝牙解锁，离开自动落锁 · 后台常驻 · 仅当前车辆」。
- 开启流程：缺蓝牙权限 → 先请求权限；Android 13+ 缺通知权限 → 请求；然后写入设置并启动服务。
- 「后台运行设置」行（显示当前是否已忽略电池优化）。
- 「重新同步数字钥匙」按钮（现有重试逻辑移入弹窗）。

## 8. 日志问题修复（本次一并处理）

1. **取消异常误报**：`IovClient.run` 的 `catch (Throwable)` 捕到 `CancellationException` 后转成 `Outcome.Err` 并打日志 → 改为先 `catch (e: CancellationException) { throw e }`，让取消正常传播。消灭 80+ 条 `ZoomFriendlyError unmapped: xx was cancelled`（release 混淆后类名 r0/v0/F 等）。
2. **兜底映射**：`FriendlyError.typed()` 增加 `is java.util.concurrent.CancellationException -> "已取消"`，任何残留路径不再打 unmapped。
3. **空气任务噪音**：`VehicleRepository.fetchTasks` 的 `air-tasks` 调用加 `allowCodes = setOf("1")`。业务码 1「没有匹配项」= 无预约任务，按空任务处理（`acPlanSynced = true`），消灭 482 条 `W code=1 没有匹配项`。
4. **车门未关时的闭锁**：自动闭锁前检查车门/尾门，未关则跳过并提示（对应 12-12 18:38 场景）。
5. **近车鉴权韧性**：`probeLocked` 中握手失败（GATT 19/22、超时）时，同一轮内 1 秒后重扫重试**一次**，之后回归正常节奏，避免站在车边一次失败等 25 秒。
6. **升级检查重复**：旧版 v0.2.6 的重复检查在 v0.2.8 已由 `shouldAutoCheck()` 修复，无需改动（日志确认新版每次启动只查一次）。

## 9. 测试与验证

- 单测（`app/src/test`）：
  - `AutoKeyRules`：解锁边沿/阈值/停车门控/额度、闭锁计时与取消、车门未关跳过、armed 复位。
  - `IovClient` 取消传播（如成本可控）。
- 构建：`ANDROID_HOME=D:/Sdk ./gradlew :app:assembleDebug`。
- 装机：经用户同意后 `adb install -r` 调试包；真车验证（RSSI 阈值、自动解锁/闭锁实际时延）由用户配合完成。
- 后台保活验证：锁屏/划掉界面后观察常驻通知与日志中的周期扫描；次日查看日志确认无冻结空窗。

## 10. 风险与限制

- 国产 ROM 电池策略可能冻结服务，需用户允许「忽略电池优化」；弹窗给出口。
- RSSI 绝对值受环境/手机握持影响，-70 为起步值，常量集中便于真车校准。
- 后台高频扫描增加耗电（预计周期性 6s 扫描/6.5s 周期）。
- 自动解锁存在「路过车辆即解锁」的固有风险，由阈值 + 停车门控 + 边沿触发共同收敛。

## 11. 涉及文件

新增：

- `app/src/main/java/net/neet/zoom/service/DigitalKeyService.kt`
- `app/src/main/java/net/neet/zoom/service/DigitalKeyEngine.kt`
- `app/src/main/java/net/neet/zoom/service/AutoKeyRules.kt`
- `app/src/main/java/net/neet/zoom/service/BootReceiver.kt`
- `app/src/main/java/net/neet/zoom/data/AutoKeyStore.kt`
- `app/src/main/java/net/neet/zoom/ui/settings/DigitalKeySheet.kt`
- `app/src/test/java/net/neet/zoom/service/AutoKeyRulesTest.kt`

修改：

- `core/blekey/.../BleKeyLink.kt`：RSSI StateFlow + `readRemoteRssi` 轮询
- `core/blekey/.../BleKeyGateway.kt`：RSSI 透传、扫描限频 5、握手单次重试
- `core/control/.../VehicleController.kt`：`bleRssi` 透传、自动指令辅助
- `core/network/.../IovClient.kt`：取消传播
- `core/common/.../FriendlyError.kt`：Cancellation 映射
- `core/auth/.../VehicleRepository.kt`：air-tasks allowCodes
- `app/.../ui/AppViewModel.kt`：探测循环迁移、弹窗状态、开关动作
- `app/.../ui/ZoomRoot.kt`：弹窗接线、权限请求
- `app/.../ui/settings/SettingsScreen.kt`：行点击行为
- `app/.../data/SettingsMirror.kt`：镜像 `zoom_auto_key`
- `app/src/main/AndroidManifest.xml`：服务/接收器/权限