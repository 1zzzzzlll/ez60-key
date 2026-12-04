# zoom.

> *Soul of motion.*

一款专为长安马自达 **EZ-60** 打造的极简第三方 Android 控车客户端。
无开屏广告、无社区信息流、无第三方埋点，只保留车主每天真正用到的车况与车控能力。

[![Release](https://img.shields.io/github/v/release/NEETLee/zoom?style=flat-square)](https://github.com/NEETLee/zoom/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/NEETLee/zoom/ci.yml?style=flat-square&label=CI)](https://github.com/NEETLee/zoom/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=flat-square)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square)

---

## 下载安装

前往 [Releases](https://github.com/NEETLee/zoom/releases) 下载最新正式签名安装包（`zoom-v*.apk`），每个版本均由 GitHub Actions 自动测试、签名打包并附带 `.sha256` 校验文件。

- 系统要求：Android 8.0（API 26）及以上

## 车型适配现状

| 车型 | 实时车况 & 健康 | 远程控车 | 近车蓝牙钥匙 |
| --- | --- | --- | --- |
| **EZ-60**（纯电 / 增程） | 完整支持 | 完整支持 | 支持 |
| **EZ-60 激光版**（纯电 / 增程） | 完整支持（实时通道） | 空调 / 前后除霜 / 座椅加热通风已支持，其余指令持续完善中 | — |
| **EZ-6** | 未实车测试 | 未实车测试 | 未实车测试 |

- **关于 EZ-6**：项目目前主要围绕 **EZ-60** 进行实车打磨；**EZ-6** 虽同属长安马自达车联网体系，但尚未经过实车验证，不保证各项车况与控车功能可用，欢迎 EZ-6 车主通过 Issues 反馈实测情况或提交 PR 一起完善。
- 支持账号下**多车切换**（含亲友分享钥匙授权车辆），并可在设置页按车辆分别自定义本地昵称。
- 纯电与增程车型自动适配首页续航展示、能量页油电指标与车辆健康页增程器状态。

## 核心特性

- **克制、快响应的首页体验**
  - 内置官方 8 色车漆主题与深/浅/跟随系统外观模式，色彩随车漆联动。
  - 纯电车型采用主题色细长电量条；增程车型清晰展示综合续航与油/电分段数据。
  - 车门锁、空调、车窗、尾门、寻车快捷操作；远程开窗/开尾门等高风险动作需长按防误触，近车蓝牙连通后自动降级为轻点。
- **近车蓝牙数字钥匙**
  - 自动发现并连接车辆，近场优先走蓝牙控车，蓝牙不可用或离线额度耗尽时自动回退云端。
- **空调与座椅舒适控制**
  - 温度拨盘、前/后除霜、空气净化、主副驾三档加热/通风、方向盘加热与预约空调。
- **能量管理与车辆健康**
  - 充放电实时功率与预计充满时间、预约充电/电池预热、家充桩蓝牙管理、行程与电费记录。
  - 车辆健康面板覆盖 20 项 GB/T 32960 安全报警位、4 组故障码计数、四轮胎压、动力电池单体压差/电压/电芯温度/绝缘电阻/总压总流、低压蓄电池电压，以及增程车型的增程器运行状态/累计里程/水温/综合油耗。
- **更多日常工具**
  - 桌面小组件（电量、续航、锁车状态）。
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

如需本地构建正式签名 Release 包，在项目根目录创建 `keystore.properties`（已在 `.gitignore` 中排除，切勿提交）：

```properties
storeFile=/path/to/release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

## 模块结构

```text
├── app                 # Jetpack Compose UI、ViewModel、桌面小组件与后台任务
└── core
    ├── common          # 通用结果封装与本地诊断日志
    ├── model           # 车况、健康、控车、场景与会话领域模型
    ├── designsystem    # 主题色板、排版、图标与基础组件
    ├── network         # 网络客户端、签名拦截器与令牌刷新
    ├── sign            # 社区请求签名与摘要算法
    ├── auth            # 登录鉴权、车辆管理、车况与实时通道
    ├── control         # 云端 / 蓝牙双通道控车调度与策略
    ├── blekey          # BLE 数字钥匙扫描、握手与 RKE 指令
    └── bt              # 蓝牙家充桩通信支持
```

## 隐私与声明

- **数据仅存本机**：所有登录态、车况缓存、自定义昵称、行程记录与诊断日志均仅保存在本地设备，不经过任何第三方服务器，不含统计 SDK 或广告代码。
- **开源性质**：本项目为车主个人开发维护的第三方非官方应用，与长安马自达无隶属关系。请合理使用远程控车功能并注意行车与用车安全。

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。你可以自由阅读、修改和分发源码，但任何衍生修改版本若对外分发，须继续采用 GPL-3.0 协议开源并保留原作者署名。
