# zoom. for HarmonyOS Wearable — 智能手表端 (`harmony-watch-app`)

> EZ-60 鸿蒙原生智能手表端客户端（HarmonyOS Wearable, ArkTS + ArkUI, Stage 模型, API 12+）
>
> 本项目为 [1zzzzzlll/ez60-key](https://github.com/1zzzzzlll/ez60-key)（GPL-3.0，上游为 [NEETLee/zoom](https://github.com/NEETLee/zoom)）的 **鸿蒙手表端移植与修复分支**。
>
> **车辆远程控制有风险，请仅在安全环境下使用，遵守交通法规。本项目与长安马自达官方无关。**

## 分支说明 & 硬件要求

- 包含模块：`wearable`（手表端 HAP，`deviceTypes: ["wearable"]`）与裁剪后的 `zoomcore`（共享核心 HAR，已移除蓝牙数字钥匙 `BleKey` 模块以消除手表 `@kit.ConnectivityKit` SysCap 兼容限制）。
- **适用手表**：运行完整 **HarmonyOS 5+** 的智能手表（如 HUAWEI WATCH 5 / Ultimate 2 / 升级 HarmonyOS 5 的 WATCH 4 等）；**不支持** LiteOS 轻量穿戴系统（WATCH GT 3/4/5 等）。
- **部署步骤请直接查看**：[DEPLOY_GUIDE.md](./DEPLOY_GUIDE.md)（含手表开发者模式、`hdc tconn` 无线调试与 DevEco Studio 真机签名说明）。

## 主要功能

- 手表端独立登录（手机号 + 短信验证码），多车切换与 60 秒前台轮询
- 圆形表盘车况视图：SOC 进度环、纯电/油箱续航、锁车/窗/电源状态、四轮温度与胎压
- 远程控车：锁车/解锁、关窗、空调、寻车、尾门/高风险操作确认弹窗，支持控车 PIN 与风控短信验证浮层

## 本分支相比初始移植的修复内容

1. **圆形表盘 UI 与交互重构**：将原窄屏三列不可滚动网格改为带表冠安全边距的可滚动布局（两侧 `22-26vp`、上下 `30-44vp` 安全留白、2×3 大触控快捷指令、最小字号提升至 `11fp`），4 个浮层弹窗全部支持独立滚动。
2. **协议与状态修复**：集成增程器 10 倍比例换算、`soc` 范围校验、`air-tasks` 宽容码、`pollResult` 深层解包、激光版 (`26CY2`/VDP) 显式提示、`onPageShow`/`onPageHide` 前后台轮询控制、短信过期处理与控车乐观 UI 更新。
3. **移除手表端冗余蓝牙依赖**：剥离 `BleKey.ts` 及对应导出，确保手表构建无 BLE SysCap 冲突，同时替换废弃 `getContext(this)` 为 `UIContext.getHostContext()` + `AppStorage` 兜底。

## 免责声明

本软件通过非官方接口读取车辆数据并下发控制指令，可能存在接口变更、指令延迟、车辆离线、蓝牙兼容性等问题。**任何远程控车操作都可能影响真实车辆及人身安全**：

- 仅在确认车辆周围环境安全时使用开尾门、车窗、远程启动等功能；
- 不要在驾驶过程中操作；
- 预约充电/预热/空调需确认车辆处于可充电、通风良好的环境；
- 因使用本软件造成的车辆损坏、数据丢失、交通违法或其它损失，由使用者自行承担；作者与贡献者不提供任何明示或暗示担保。

请遵守当地法律法规及长安马自达用户协议。若你不接受上述条款，请勿安装或使用本软件。

## 许可证

遵循 **GNU General Public License v3.0 (GPL-3.0)**，详见 [LICENSE](./LICENSE)。
