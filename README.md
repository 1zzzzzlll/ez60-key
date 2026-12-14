# ez60-key (`zoom.` 科技视觉与自定义增强分支)

> *Soul of motion — Tech-Flat Cockpit Edition.*

一款专为长安马自达 **EZ-60** 打造的极简第三方 Android 控车客户端衍生分支，基于开源项目 [**NEETLee/zoom**](https://github.com/NEETLee/zoom) 持续演进。  
无开屏广告、无社区信息流、无第三方埋点，在保留完整车况、云端/蓝牙双通道控车与车辆健康能力的基础上，重点强化了 **Tech-Flat Bento 座舱视觉体系、主题与尺寸控制台、可自定义桌面小组件与动态桌面图标**。

[![Upstream: NEETLee/zoom](https://img.shields.io/badge/Upstream-NEETLee%2Fzoom-6E7681?style=flat-square)](https://github.com/NEETLee/zoom)
[![CI](https://img.shields.io/github/actions/workflow/status/1zzzzzlll/ez60-key/ci.yml?style=flat-square&label=CI)](https://github.com/1zzzzzlll/ez60-key/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=flat-square)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square)

---

## 界面预览与动效

> 下列预览图与动效由本项目的设计方案稿渲染，画面中的车辆、账号等信息均为演示数据。

### 首页 · Tech-Flat Bento 座舱

| 车辆首页（增程 · 充电中） | 首页下半屏（功能模块） | 纯电车型 | 浅色模式 |
| --- | --- | --- | --- |
| <img src="docs/preview/home-aurora.webp" alt="车辆首页 · 增程车型 · 充电中" width="200"> | <img src="docs/preview/home-lower.webp" alt="首页下半屏的功能模块" width="200"> | <img src="docs/preview/home-ev.webp" alt="纯电车型首页" width="200"> | <img src="docs/preview/home-light.webp" alt="浅色模式首页" width="200"> |

- **双列 Bento 模块**：快捷控车、空调、充电、哨兵、控制、位置、车况 7 个模块，支持长按拖拽调整顺序。
- **增程 / 纯电自动适配**：增程车型展示综合续航与油、电分段续航；充电时车头侧显示脉冲光束与实时功率。
- **深色 / 浅色外观**：可跟随系统，也可手动切换。

### 5 套科技主题

主题配色随「主题与尺寸控制台」即时切换，其中「车漆共生」跟随原厂车漆颜色。

| 极光座舱（默认） | 魂动赤曜 | 暗夜紫晶 | 钛影极黑 | 车漆共生 |
| --- | --- | --- | --- | --- |
| <img src="docs/preview/home-aurora.webp" alt="极光座舱主题" width="160"> | <img src="docs/preview/home-crimson.webp" alt="魂动赤曜主题" width="160"> | <img src="docs/preview/home-nebula.webp" alt="暗夜紫晶主题" width="160"> | <img src="docs/preview/home-stealth.webp" alt="钛影极黑主题" width="160"> | <img src="docs/preview/home-paint.webp" alt="车漆共生主题" width="160"> |

### 功能界面

| 空调 | 全部车控 | 能量 | 停车守卫 |
| --- | --- | --- | --- |
| <img src="docs/preview/climate.webp" alt="空调页面：温度拨盘、除霜、座椅加热通风" width="200"> | <img src="docs/preview/control.webp" alt="全部车控页面" width="200"> | <img src="docs/preview/energy.webp" alt="能量页面：充电功率、续航、预约充电" width="200"> | <img src="docs/preview/guard.webp" alt="停车守卫页面：寻车与哨兵模式" width="200"> |

| 车辆健康报告 | 主题与尺寸控制台 | 控车安全校验 | 登录页 |
| --- | --- | --- | --- |
| <img src="docs/preview/health.webp" alt="车辆健康报告：报警位、胎压、动力电池" width="200"> | <img src="docs/preview/appearance.webp" alt="主题与尺寸控制台" width="200"> | <img src="docs/preview/pin.webp" alt="控车 PIN 码安全校验" width="200"> | <img src="docs/preview/login.webp" alt="登录页" width="200"> |

| 我的 | 设置 |
| --- | --- |
| <img src="docs/preview/me.webp" alt="我的页面" width="200"> | <img src="docs/preview/settings.webp" alt="设置页面" width="200"> |

### 桌面小组件与图标

| 2×2 电量小组件 与 4×2 控车小组件 |
| --- |
| <img src="docs/preview/widgets.webp" alt="桌面小组件：2×2 电量小组件和 4×2 控车小组件" width="640"> |

| 「光刃 Z」桌面图标：4 套配色、自适应遮罩与 Android 13+ 单色图标 |
| --- |
| <img src="docs/preview/launcher-icons.webp" alt="桌面图标的 4 套配色、自适应遮罩与单色图标" width="640"> |

### 动效演示

| 充电脉冲光束 | 切换科技主题 | 控车指令进度 |
| --- | --- | --- |
| <img src="docs/preview/anim-charging.gif" alt="充电时车头侧的脉冲光束动效" width="250"> | <img src="docs/preview/anim-theme.gif" alt="依次切换 5 套科技主题" width="250"> | <img src="docs/preview/anim-control.gif" alt="控车指令的四段进度：唤醒、鉴权、下发、执行成功" width="250"> |

| 页面切换与空调调温 | 主题与尺寸控制台 |
| --- | --- |
| <img src="docs/preview/anim-nav.gif" alt="首页进入空调页、调节温度后返回的页面切换动效" width="250"> | <img src="docs/preview/anim-appearance.gif" alt="打开主题与尺寸控制台并切换主题" width="250"> |

---

## 上游致谢与派生说明

- **上游项目**：[NEETLee/zoom](https://github.com/NEETLee/zoom)（基于 GPL-3.0 协议开源，本分支从上游提交 `f91edec` 派生）。
- **致谢声明**：核心车联网协议适配、近车 BLE 数字钥匙、云端/蓝牙双通道调度、GB/T 32960 车辆健康解析与原始应用架构均源自上游作者 **NEETLee** 与 `zoom.` 项目贡献者。
- **修改声明（GPL-3.0 §5(a)）**：本仓库 `1zzzzzlll/ez60-key` 为 2026 年起维护的修改衍生版本，继续遵循 **GNU General Public License v3.0 (GPL-3.0)** 开源。

### 相对上游的主要增强与改动

- **Tech-Flat Bento 视觉重构（v0.2.0）**：首页采用双列 Bento 功能模块布局，支持长按拖拽自由调整模块排序；底部切换为悬浮磨砂玻璃胶囊导航栏，并系统性修复各二级页面底部被底栏遮挡的滚动留白问题。
- **主题与尺寸控制台（Cockpit Studio）**：点击首页右上角即可呼出控制台，支持 **5 套科技主题**（极光座舱、魂动赤曜、暗夜紫晶、钛影极黑、车漆共生）与原厂 **8 色车漆**联动、**4 档科技感浓淡度**（极简 / 轻度 / 均衡 / 浓烈）、深色/浅色/跟随系统外观，以及 **图标缩放、UI 密度、字号缩放、圆角风格** 独立调节。
- **动态桌面图标切换（光刃 Z）**：内置 4 套 Adaptive Icon 配色（极光钛青 / 魂动赤曜 / 暗夜紫晶 / 液态水银）及 Android 13+ Monochrome 单色图标，支持在控制台或设置页直接切换。
- **首页交互与充电视觉升级**：
  - 增程/纯电车型油电续航采用统一规格徽标展示。
  - 车辆充电时在车头侧渲染科幻双轨脉冲电枪，向车身发射分段能量光束并展示实时功率读数。
  - 快捷控车支持 **2–8 个按钮自由增删与拖拽排序**，点击即刻触发。
  - 空调卡片内置 `−/+` 快捷调温按钮。
- **HUD 风格登录页与车辆健康诊断页**：升级登录页与车辆健康报告弹窗视觉，完整保留 20 项 GB/T 32960 报警位、故障码、四轮胎压、三电与增程器全部监测指标。
- **桌面小组件增强**：4×2 桌面小组件支持自定义快捷控车按钮、同步应用当前主题配色，并在增程车型上展示油/电分段续航信息。

---

## 下载安装

- 前往本分支 [Releases](https://github.com/1zzzzzlll/ez60-key/releases) 下载构建产物；如需获取原版极简体验，也可访问上游 [NEETLee/zoom Releases](https://github.com/NEETLee/zoom/releases)。
- 系统要求：Android 8.0（API 26）及以上。

## 车型适配现状

| 车型 | 实时车况 & 健康 | 远程控车 | 近车蓝牙钥匙 |
| --- | --- | --- | --- |
| **EZ-60**（纯电 / 增程） | 完整支持 | 完整支持 | 支持 |
| **EZ-60 激光版**（纯电 / 增程） | 完整支持（实时通道） | 空调 / 前后除霜 / 座椅加热通风已支持，其余指令持续完善中 | — |
| **EZ-6** | 未实车测试 | 未实车测试 | 未实车测试 |

- **关于 EZ-6**：项目目前主要围绕 **EZ-60** 进行实车打磨；**EZ-6** 虽同属长安马自达车联网体系，但尚未经过实车验证，不保证各项车况与控车功能可用，欢迎反馈实测情况。
- 支持账号下**多车切换**（含亲友分享钥匙授权车辆），并可在设置页按车辆分别自定义本地昵称。
- 纯电与增程车型自动适配首页续航展示、能量页油电指标与车辆健康页增程器状态。

## 核心特性

- **可定制的座舱首页**
  - 内置 5 套科技主题、原厂 8 色车漆主题、4 档科技感浓淡度与深/浅/跟随系统外观模式。
  - 纯电车型采用主题色电量条；增程车型清晰展示综合续航与油/电分段数据。
  - 车门锁、空调、车窗、尾门、寻车等快捷操作支持自定义 2–8 项按钮组合及顺序；远程开窗/开尾门等高风险动作支持防误触策略，近车蓝牙连通后自动降级为轻点。
  - 首页 7 大功能模块支持长按拖拽排序，空调模块支持原地 `−/+` 调温。
- **近车蓝牙数字钥匙**
  - 自动发现并连接车辆，近场优先走蓝牙控车，蓝牙不可用或离线额度耗尽时自动回退云端。
- **空调与座椅舒适控制**
  - 温度拨盘、前/后除霜、空气净化、主副驾三档加热/通风、方向盘加热与预约空调。
- **能量管理与车辆健康**
  - 充放电实时功率与预计充满时间、预约充电/电池预热、家充桩蓝牙管理、行程与电费记录。
  - HUD 车辆健康面板覆盖 20 项 GB/T 32960 安全报警位、4 组故障码计数、四轮胎压、动力电池单体压差/电压/电芯温度/绝缘电阻/总压总流、低压蓄电池电压，以及增程车型的增程器运行状态/累计里程/水温/综合油耗。
- **更多日常工具**
  - 可自定义按钮与主题同步的桌面小组件（电量、油/电续航、锁车状态）。
  - 自定义联动场景、锁车自动开哨兵模式。
  - 每日自动签到、会员日提醒、车机 OTA 状态查看与驾驶指南。

## 本地构建

环境要求：JDK 17、Android SDK（`compileSdk 36`）。

```bash
# 运行单元测试
./gradlew test testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug

# 构建 Release APK（未配置签名凭据时输出未签名包）
./gradlew assembleRelease
```

如需本地构建正式签名 Release 包，在项目根目录创建 `keystore.properties`（已在 `.gitignore` 中排除，切勿提交到公开仓库）：

```properties
storeFile=/path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

## 手表端（Wear OS）

仓库内同时包含一个可以独立安装到 Wear OS 3.0 及以上手表的应用（模块 `wear`），支持开闭锁、开关空调与调温、开关尾门、寻车、哨兵模式开关。近车时优先使用蓝牙数字钥匙，否则自动改走云端控车。

```bash
# 构建手表端调试包
./gradlew :wear:assembleDebug

# 构建手表端正式包（未配置签名凭据时输出未签名包）
./gradlew :wear:assembleRelease
```

- 安装：在手表上开启无线调试，用 `adb connect <手表的 IP:端口>` 连接后执行 `adb install -r wear/build/outputs/apk/debug/wear-debug.apk`；电脑同时连着多台设备时，在命令中加 `-s <设备>` 指定手表。也可以通过 Android Studio 选择手表设备直接运行。
- 登录：在手表上输入手机号和短信验证码；或在手机应用的「设置 → 同步登录态到手表」同步。同步功能要求手表和手机都有 Google Play 服务。
- 签名：手表应用与手机应用的包名相同；两者之间的登录态同步要求签名也相同，调试包只能与调试包同步，正式包只能与正式包同步。正式包使用与手机端相同的根目录 `keystore.properties` 签名。
- 主题色：手表默认跟随手机应用的主题颜色，也可以在手表的「设置 → 主题色」中手动选择。颜色跟随同样要求手表和手机都有 Google Play 服务。
- 手表解锁和闭锁只由用户手动触发；近车优先使用蓝牙，蓝牙不可用时可走云端。「锁车自动开启哨兵」可在设置中单独开启，默认关闭。
- 空调没有蓝牙通道，只能走云端：手表联网默认经手机蓝牙转发，手机蓝牙关掉时锁车这类蓝牙指令照常，空调会提示「手表当前没有网络」。
- 首次近车使用蓝牙时，若车端要求配对，手表会弹出系统配对请求（可能需要输入车端显示的配对码）。配对成功后不再重复；车端广播用随机地址时，未配对前按车端服务查找车辆。
- 控车码：首次需要时在手表上输入。云控验证成功后，按账号和车辆加密保存在手表上；已保存的控车码被判定错误时会提示重新输入。退出登录会清除本机控车码。
- 诊断日志：与手机端一样在本机保留一份脱敏诊断日志（`diag/zoom.log`，不含控车码、验证码和钥匙材料），仅用于连上 adb 后排查车边蓝牙失败之类的问题，不会上传。
- 系统卡片：从表盘滑到卡片列表，长按后选择「添加卡片」。可添加「快捷车锁（小卡片）」（按车况显示解锁或锁车）、「快捷控车（大卡片）」（空调、寻车、尾门、哨兵）和「空调与温度」（开关空调、查看设定温度并按 − / ＋ 调整）。卡片跟随手表应用的深浅模式与主题色。点按会打开手表应用执行，云端开尾门仍需在应用内长按确认。
- 更新：正式版「zoom」打开「设置」时会自动检查新版本（六小时内不重复），也可以点「检查更新」。发现新版本后点「下载更新」，手表从本项目的 GitHub 发布页下载安装包并校验，再由系统弹出确认框，点「更新」即完成安装，登录状态和设置都保留。第一次更新前，需要先在系统页面允许本应用「安装未知应用」。「zoom 表测」使用独立的 `.dev` 包名，默认通过 ADB 更新；需要测试应用内更新时，可用 `-PupdateBaseUrl=<地址>`（如 `./gradlew :wear:assembleDebug -PupdateBaseUrl=http://127.0.0.1:8765`）指定提供调试包的测试服务器。

## 模块结构

```text
├── app                 # Jetpack Compose UI、Cockpit Studio 控制台、ViewModel、桌面小组件与后台任务
├── wear                # Wear OS 手表端应用：登录、控车界面、数字键盘
└── core
    ├── common          # 通用结果封装与本地诊断日志
    ├── model           # 车况、健康、控车、外观配置、场景与会话领域模型
    ├── designsystem    # 主题色板、科技感参数、尺寸缩放、图标与基础组件
    ├── network         # 网络客户端、签名拦截器与令牌刷新
    ├── sign            # 社区请求签名与摘要算法
    ├── auth            # 登录鉴权、车辆管理、车况与实时通道
    ├── control         # 云端 / 蓝牙双通道控车调度与策略
    ├── blekey          # BLE 数字钥匙扫描、握手与 RKE 指令
    ├── bt              # 蓝牙家充桩通信支持
    └── wearsync        # 手机与手表之间的登录态同步
```

## 隐私与声明

- **数据仅存本机**：所有登录态、车况缓存、外观配置、自定义昵称、行程记录与诊断日志均仅保存在本地设备，不含统计 SDK 或广告代码。控车与登录请求直接发往车辆服务，不经过第三方服务器；检查和下载应用更新时会访问 GitHub，GitHub 访问不畅时改经 `ghfast.top`、`gh-proxy.com` 两个镜像站转发，它们会看到你的 IP 地址和应用版本（手机端与手表端的更新检查都是如此）。在设置中同步到手表时，登录态会经系统通道发送到你自己的手表。
- **开源性质**：本项目为车主个人开发维护的第三方非官方应用，与长安马自达无隶属关系。请合理使用远程控车功能并注意行车与用车安全。

## 免责声明

本软件通过非官方接口读取车辆数据并下发控制指令，可能存在接口变更、指令延迟、车辆离线、蓝牙兼容性等问题。**任何远程控车操作都可能影响真实车辆及人身安全**：

- 仅在确认车辆周围环境安全时使用开尾门、车窗、远程启动等功能；
- 不要在驾驶过程中操作；
- 预约充电/预热/空调需确认车辆处于可充电、通风良好的环境；
- 因使用本软件造成的车辆损坏、数据丢失、交通违法或其它损失，由使用者自行承担；作者与贡献者不提供任何明示或暗示担保。

请遵守当地法律法规及长安马自达用户协议。若你不接受上述条款，请勿安装或使用本软件。

## 开源协议与第三方致谢

- **主开源协议**：本项目与上游 [NEETLee/zoom](https://github.com/NEETLee/zoom) 均基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。你可以自由阅读、修改和分发源码，但任何衍生修改版本若对外分发，**必须继续采用 GPL-3.0 协议开源、保留原作者及上游署名，并注明修改内容与公开完整源码**。
- **第三方图标**：应用内图标资源来自 [MingCute](https://www.mingcute.com/)（基于 Apache-2.0 协议，详见 [MingCute-LICENSE.txt](core/designsystem/third_party/MingCute-LICENSE.txt)）。
