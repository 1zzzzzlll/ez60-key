# zoom. for HarmonyOS NEXT — 手机 / 平板端 (`harmony-phone-app`)

> EZ-60 鸿蒙原生手机端客户端（HarmonyOS NEXT, ArkTS + ArkUI, Stage 模型, API 12+）
>
> 本项目为 [1zzzzzlll/ez60-key](https://github.com/1zzzzzlll/ez60-key)（GPL-3.0，上游为 [NEETLee/zoom](https://github.com/NEETLee/zoom)）的 **鸿蒙 NEXT 手机端移植与修复分支**。
>
> **车辆远程控制有风险，请仅在安全环境下使用，遵守交通法规。本项目与长安马自达官方无关。**

## 分支说明

- 包含模块：`entry`（手机/平板 HAP）与 `zoomcore`（共享核心 HAR，含网联控车、加密与 BLE 数字钥匙）。
- **部署步骤请直接查看**：[DEPLOY_GUIDE.md](./DEPLOY_GUIDE.md)（含真机自动签名、包名冲突处理与蓝牙数字钥匙授权说明）。
- 本分支不含预编译签名包，请使用 **DevEco Studio 5.0.5+** 与个人华为开发者账号真机签名后编译安装。

## 主要功能

- 手机号 + 短信验证码登录、多车绑定与切换
- 车况总览：续航、SOC、门窗/尾门/遮阳帘/座椅状态、胎压、纯电/增程健康指标与定位
- 云端控车：锁车/解锁、车窗、尾门、遮阳帘、空调、除霜、净化、座椅/方向盘加热、哨兵模式、远程启动、充电枪解锁、远程预唤醒等
- 预约充电、电池预热、预约空调、控车 PIN / 风控短信验证浮层
- BLE 近场蓝牙数字钥匙（支持 HarmonyOS NEXT 虚拟 MAC 下的 Service UUID 扫描回退、`bondStateChange` 配对监听与同链路指令重发）
- 5 套主题 + 深色/浅色切换

## 本分支相比初始移植的修复内容

1. **网络与协议对齐上游 v0.2.16**：修复 `Json.str()` 遇 `null`/`undefined` 短路、`air-tasks` `allowCodes=['1']`、`pollResult` 深层解包、token 刷新同步、增程器 10 倍比例换算、`soc` 范围校验与 `totalCurrent` 小数解析。
2. **BLE 数字钥匙真机兼容性修复**：新增按 `0000fff5` Service UUID / AD TLV 回退扫描以应对 HarmonyOS NEXT 虚拟 MAC；真实等待 `bondStateChange` 完成配对；车端拒绝时同链路重发而不错误断连；补全自动探测权限检查与蓝牙开关状态监听。
3. **ArkUI / API 12 规范化修复**：替换废弃的 `getContext(this)` 为 `UIContext.getHostContext()` + `AppStorage` 兜底；修复所有 `ForEach` 键值生成器避免状态/主题刷新遗漏；新增控车乐观更新与方向盘加热/主题防回弹保护；将生命周期暂停/恢复切换至 `onPageShow`/`onPageHide`。

## 免责声明

本软件通过非官方接口读取车辆数据并下发控制指令，可能存在接口变更、指令延迟、车辆离线、蓝牙兼容性等问题。**任何远程控车操作都可能影响真实车辆及人身安全**：

- 仅在确认车辆周围环境安全时使用开尾门、车窗、远程启动等功能；
- 不要在驾驶过程中操作；
- 预约充电/预热/空调需确认车辆处于可充电、通风良好的环境；
- 因使用本软件造成的车辆损坏、数据丢失、交通违法或其它损失，由使用者自行承担；作者与贡献者不提供任何明示或暗示担保。

请遵守当地法律法规及长安马自达用户协议。若你不接受上述条款，请勿安装或使用本软件。

## 许可证

遵循 **GNU General Public License v3.0 (GPL-3.0)**，详见 [LICENSE](./LICENSE)。
