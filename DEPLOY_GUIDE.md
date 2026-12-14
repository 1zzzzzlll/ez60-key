# 鸿蒙手机 & 手表部署操作指南（EZ-60 车控 HarmonyOS NEXT 版）

本指南帮助您将修复后的鸿蒙版 **EZ-60 车控应用** 自行编译、签名并安装到自己的 **HarmonyOS 5+ 手机/平板** 与 **HarmonyOS 5+ 智能手表** 上。

---

## 一、为什么不能直接安装仓库里的 `*-signed.hap`？

您可能会注意到压缩包或 `harmony/` 目录中自带了 `entry-default-signed.hap`、`wearable-default-signed.hap` 等成品安装包，但**无法直接安装到市售鸿蒙手机或手表上**，原因如下：

1. **签名证书体系不同**：目录中预打包的 `.hap` 使用的是 `OpenHarmony` 开源社区测试证书（`app-distribution-type: "os_integration"`、`developer-id: "OpenHarmony"`），并非华为应用市场 / 华为开发者联盟签发的真机调试证书。
2. **缺少设备 UDID 白名单**：HarmonyOS 5（NEXT）真机调试要求签名 Profile（`.p7b`）中明确包含目标手机或手表的 **UDID**。直接 `hdc install` 预编译包会触发系统签名校验拦截（典型报错如 `error: install failed due to check signature fail` / 错误码 `9568322` 或 `9568320`）。

因此，必须使用 **DevEco Studio + 您自己的华为开发者账号** 在本地对源码进行真机自动签名后编译安装。

---

## 二、设备与车型兼容性说明

| 项目 | 兼容范围 | 不支持 / 注意事项 |
| --- | --- | --- |
| **手机 / 平板端**<br>(`harmony-phone-app` 分支) | 升级至 **HarmonyOS 5.0 (API 12)** 及以上版本的华为手机、平板 | 不支持 HarmonyOS 4 及以下（APK 可直接使用原 Android 版）；不支持纯 OpenHarmony 开发板无网环境 |
| **手表端**<br>(`harmony-watch-app` 分支) | 搭载**完整 HarmonyOS 5+** 的智能手表（如 HUAWEI WATCH 5、WATCH Ultimate 2、已升级 HarmonyOS 5 的 WATCH 4 系列等） | **不支持**基于 LiteOS / 轻量级穿戴系统的手表（如 WATCH GT 3 / GT 4 / GT 5 / FIT 系列），因为本工程为 Stage 模型 ArkTS 应用 (`deviceTypes: ["wearable"]`) |
| **车型范围** | 长安马自达 **MAZDA EZ-60**（纯电 / 增程标准车控接口） | **不支持激光雷达版 (`26CY2` / VDP)**——该车型采用加密通道，应用在登录或拉取车辆后会自动提示不支持 |
| **蓝牙数字钥匙** | 手机端 (`entry`) 支持近场 BLE 数字钥匙（解锁/闭锁/尾门/寻车） | 手表端 (`wearable`) 仅提供云端远程车控（网络请求），不包含 BLE 数字钥匙模块 |

---

## 三、前期准备（仅需一次）

1. **注册华为开发者账号**
   - 前往 [华为开发者联盟](https://developer.huawei.com/) 注册并完成**个人实名认证**（个人账号即可免费申请真机调试证书，无需企业认证或上架审核）。
2. **安装 DevEco Studio**
   - 下载并安装 **DevEco Studio 5.0.5** 或更高版本（Windows / macOS 均可），确保随附安装了 **HarmonyOS SDK 5.0.1.115 (API 13)** 或更高版本以及 `ohpm`、`hvigor`、`hdc` 命令行工具。
   - 工程 `compatibleSdkVersion` 为 `"5.0.0(12)"`，使用 API 12 及以上 SDK 均可正常构建。
3. **准备数据线与局域网**
   - 手机部署：准备一根支持数据传输的 USB Type-C 线连接电脑。
   - 手表部署：手表与电脑连接至**同一 Wi-Fi（2.4GHz / 5GHz 均可，路由器需关闭 AP 隔离）**。

---

## 四、手机端部署步骤（`harmony-phone-app` 分支）

### 1. 获取手机端源码
通过 Git 克隆或直接在 GitHub 下载 `harmony-phone-app` 分支 ZIP：
```bash
git clone -b harmony-phone-app --single-branch https://github.com/1zzzzzlll/ez60-key.git ez60-harmony-phone
```

### 2. 打开工程并同步依赖
1. 打开 **DevEco Studio** → `File` → `Open...`，选择 `ez60-harmony-phone` 目录。
2. 等待底部自动完成 `ohpm install` 与 `hvigor` 工程同步（如提示 SDK/Hvigor 版本对齐，按弹窗提示同步或确认即可）。

### 3. 开启手机开发者模式与 USB 调试
1. 在手机上进入 **设置 → 关于手机**，连续点击 **版本号** 7 次，直至提示“您已进入开发者模式”。
2. 返回 **设置 → 系统 → 开发者选项**，开启 **USB 调试**。
3. 用 USB 线连接电脑，手机弹出“是否允许 USB 调试？”时勾选**始终允许**并确认。
4. 在 DevEco Studio 右上角设备下拉框中，应能看到您的手机设备名称。

### 4. 配置真机自动签名（关键步骤）
1. 在 DevEco Studio 菜单栏点击 **File → Project Structure...** → **Signing Configs**。
2. 勾选 **Support HarmonyOS** 与 **Automatically generate signature**。
3. 点击 **Sign In**，在弹出的浏览器页面中登录您的华为开发者账号并授权。
4. 授权完成后返回 DevEco Studio，等待自动生成 `.p7b` 调试 Profile 与 `.cer`/`.p12` 证书，点击 **Apply → OK**。
   > **如果提示包名冲突（Bundle name already exists / 已被占用）**：
   > 说明默认包名 `net.neet.zoom` 已被其他开发者或您自己占用过。请打开根目录下的 `AppScope/app.json5`，将 `"bundleName": "net.neet.zoom"` 改为仅您自己使用的唯一包名（例如 `"com.yourname.ez60key"`），保存后再重新点击 `Automatically generate signature`。
   > **提示**：修改 `bundleName` **不会**破坏蓝牙数字钥匙功能——本应用的 `dkDeviceId` 基于本地持久化的随机设备标识与密钥对生成，更换包名后只需重新在 App 内下载/绑定一次数字钥匙即可。

### 5. 编译并安装到手机
1. 确认右上角运行配置为 **entry**，目标设备为您的真机。
2. 点击绿色运行按钮（或按 `Shift + F10`），DevEco Studio 将自动构建签名 HAP 并安装启动。
3. **首次使用与蓝牙数字钥匙授权**：
   - 登录长安马自达悦马星空账号（手机号 + 短信验证码 + 车控 PIN）。
   - 如果需要蓝牙近场控车，请在系统弹窗中授予**蓝牙 / 附近设备**权限。
   - **重要提示**：HarmonyOS NEXT 系统出于隐私保护会对 BLE 扫描返回**虚拟随机 MAC 地址**。本修复版已加入按车辆服务 UUID（`0000fff5-...`）和广播字段扫描的兼容回退逻辑：首次连接时请在车旁开启手机蓝牙，确保手机已从云端拉取数字钥匙（首页点击蓝牙刷新/等待状态变为已就绪），并在系统弹出**蓝牙配对请求**时点击确认配对；如车机提示配对码，请按提示确认即可。

### 6. 备选方案：手动签名 + `hdc` 命令行安装
如果自动签名失败，可改用华为 AppGallery Connect (AGC) 手动调试证书：
1. 在终端运行 `hdc shell bm get --udid` 获取手机的 64 位 UDID。
2. 登录 [AppGallery Connect](https://developer.huawei.com/consumer/cn/service/josp/agc/index.html) → **用户与访问 → 证书管理** 创建调试证书，在 **设备管理** 中添加上述 UDID，并在 **Profile 管理** 中为包名生成调试 Profile。
3. 在 DevEco Studio `Project Structure → Signing Configs` 中取消自动签名，手动指定 `.p12`、`.cer`、`.p7b` 与密码。
4. 构建后（`Build → Build Hap(s)/APP(s) → Build Hap(s)`），使用命令行安装：
   ```bash
   hdc install entry/build/default/outputs/default/entry-default-signed.hap
   ```

---

## 五、手表端部署步骤（`harmony-watch-app` 分支）

### 1. 获取手表端源码
```bash
git clone -b harmony-watch-app --single-branch https://github.com/1zzzzzlll/ez60-key.git ez60-harmony-watch
```
> 该分支已裁剪掉不需要的手机 UI 与蓝牙 `BleKey` 模块（消除手表端不兼容的蓝牙 SysCap 依赖），仅保留 `wearable` 入口和云端车控所需的 `zoomcore` 核心库，圆形表盘界面也已针对表冠屏幕安全边距和触控字号完成适配。

### 2. 打开工程
打开 **DevEco Studio** → `File` → `Open...`，选择 `ez60-harmony-watch` 目录，等待依赖同步完成。

### 3. 开启手表开发者模式与无线调试（WLAN 调试）
1. 在手表上进入 **设置 → 关于**（或 **关于手表**），连续点击 **版本号** 7 次开启**开发者模式**。
2. 返回 **设置 → 系统 → 开发者选项**，开启 **ADB/HDC 调试**（或 **WLAN 调试** / **无线调试**）。
3. 确保手表已连接与电脑相同的 Wi-Fi，进入无线调试详情页记下手表显示的 **IP 地址与端口号**（例如 `192.168.1.50:5555`）。

### 4. 通过 `hdc` 连接手表
在电脑终端（或 DevEco Studio 内置 Terminal）执行：
```bash
hdc tconn 192.168.1.50:5555
hdc list targets
```
1. 首次连接时，手表屏幕会弹出“是否允许无线调试？”确认框，请点击**始终允许**。
2. 执行 `hdc list targets` 能看到 `192.168.1.50:5555`（且不再显示 Offline），同时 DevEco Studio 右上角设备列表出现该手表即表示连接成功。

### 5. 自动签名并安装到手表
1. 打开 **File → Project Structure... → Signing Configs**。
2. 勾选 **Support HarmonyOS** 和 **Automatically generate signature**，使用华为开发者账号登录授权（如 `net.neet.zoom` 冲突，同样可在 `AppScope/app.json5` 中修改为您自己的包名）。
3. 确认 DevEco Studio 右上角运行模块为 **wearable**，目标设备为您的手表，点击运行按钮（`Shift + F10`）。
4. 安装完成后，手表上即可独立打开 **EZ-60** 应用：使用手机号、短信验证码与车控 PIN 登录后，即可在表盘上查看续航/胎压/温度与状态，并执行解锁、闭锁、开关窗、空调、寻车、后备箱、预约充放电等远程车控操作（**手表需保持联网**，可通过 Wi-Fi、eSIM 或通过运动健康 App 共享手机网络）。

---

## 六、常见问题排查（FAQ）

1. **安装报错 `9568320` 或 `9568322`（签名/UDID/权限校验失败）**
   - 确认没有误装仓库中的 `*-signed.hap` 预编译包；
   - 确认当前已连接目标真机后再点击 `Automatically generate signature`（如果先生成签名、后插手机或换了手表，Profile 里没有新设备 UDID，需重新点击一次生成签名）；
   - 如仍失败，执行 `hdc uninstall net.neet.zoom`（或您自定义的包名）清理旧签名残留后重试。

2. **`hdc tconn` 连接手表超时或 `hdc list targets` 为空**
   - 检查电脑与手表是否在同一个局域网网段，路由器是否开启了“AP 隔离 / 访客网络隔离”；
   - 检查 Windows 防火墙或杀毒软件是否拦截了 `hdc.exe`；
   - 手表熄屏后部分省电策略会休眠 Wi-Fi，连接和安装过程中请保持手表屏幕常亮。

3. **调试签名有效期到期打不开 App**
   - 华为个人调试证书与 Profile 存在有效期（通常为半年左右）。到期后App图标点击可能提示无法验证，只需重新连接设备并用 DevEco Studio 再次 `Automatically generate signature` 覆盖安装即可（`SessionStore` Preferences 中的登录会话与密钥如不卸载重装通常会保留）。

4. **手机端提示未获取到数字钥匙或蓝牙连不上**
   - 确认已授予“蓝牙 / 附近设备”权限且手机蓝牙已开启；
   - 在联网状态下进入 App 首页，确认右下角或状态条显示蓝牙钥匙已同步，如状态异常请重启 App 或点击状态页内的重新同步；
   - 靠近车门 2–5 米范围内点击控制按钮以触发 BLE 扫描与配对。
