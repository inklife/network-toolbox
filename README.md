# 网络工具箱

Android 8.0（API 26）及以上。包名为 `cn.local.networktoolbox`。

[设计与维护说明](assets/DESIGN.md)记录功能、页面和签名原则。APK 中同一份明文位于 `assets/DESIGN.md`，也可从 App 的「扩展 → 设计与维护」打开。

- **Wi-Fi** 显示当前连接的 SSID、BSSID、信号、频率、速率及 IP。授权精确位置并开启系统定位后，系统 Wi-Fi 诊断可显示完整的当前 BSSID 和最近扫描到的接入点。读取本机当前 Wi-Fi 接口的 MAC 地址可能需要 root 授权。
- **ADB TCP** 使用已有的 root 授权切换 5555 端口，并提供可复制的连接命令。首次切换时在 KernelSU 或 Magisk 中授权。开启操作要求设备启用 ADB 主机身份验证。关闭端口会中断通过该端口建立的连接。
- **扩展** 在 App 内选择文件并立即启用。选择同一 `id`、更高 `version` 的文件可更新现有扩展。扩展保存在 App 私有空间，可在扩展页移除。

## 编写扩展

示例文件都在 `extensions/`。扩展文件使用 UTF-8，单个最大 192 KB，最多安装 16 个。

### JSON 数据面板

使用 `schema: 1`，填写稳定的 `id`、显示名称 `title`、正整数 `version`，以及有序的 `fields`。数据面板支持刷新和复制。可用字段如下。

| 字段 | 含义 |
| --- | --- |
| `wifi.ssid`、`wifi.bssid` | 当前网络名称、接入点 BSSID |
| `wifi.rssi`、`wifi.frequency`、`wifi.linkSpeed` | 信号强度、频率、连接速率 |
| `wifi.ipv4`、`wifi.ipv6`、`wifi.prefixLength` | IP 和 IPv4 前缀长度 |
| `wifi.gateway`、`wifi.dns` | 默认网关和 DNS |
| `wifi.mac`、`wifi.interface` | 本机 Wi-Fi MAC 和接口 |
| `device.model`、`device.android` | 设备型号和 Android 版本 |

### 离线 HTML 工具

第一行使用与示例相同的 `<!-- nettoolbox: {...} -->` 声明，其后放置 HTML 片段、内联 CSS 和 JavaScript。JavaScript 可实现计算、表单交互、文本处理等逻辑。运行环境为离线 WebView，Android 数据面板、网络、文件、原生接口及 root 操作均由宿主控制。新增原生 Android 能力或系统权限需要更新宿主 APK。

## 构建宿主

使用 JDK 17+ 和 Android SDK Platform 35、Build Tools 37.0.0。设置 `ANDROID_HOME`、`TOOLBOX_KEYSTORE`（APK 签名密钥库，别名 `toolbox`）与 `TOOLBOX_KEY_PASSWORD`。macOS 执行 `./build.sh`，Windows 使用 `build.ps1`。测试密钥创建、构建和迁移步骤见设计与维护说明。覆盖已有安装时需使用兼容的签名密钥。导入或更新扩展文件无需签名或重装。

## 热更新已安装的应用

- **App 内导入**。打开「扩展」并导入新版文件，同一个 `id` 使用更高的 `version`。宿主在同一进程内加载变更。
- **ADB 推送**。主机已获得手机的 ADB 授权时，运行 `./hot-update.sh 设备序列号 扩展文件`。入口接受同一套已校验的扩展文件。这个操作无需 APK 安装，也无需扩展签名。
- **诊断配置**。更改 `extensions/toolbox-profile.json` 中的标题或 `fields`，递增 `version` 后立即更新 Wi-Fi 诊断页面。示例启用 Wi-Fi 标准、发送和接收速率。扩展页移除该配置可回到内置布局。
- **系统原文**。Wi-Fi 诊断中的「查看系统原文」通过已授权的 root 读取完整系统报告，支持分页、关键字查找和保存完整原文。报告按系统返回的原文显示。连接和扫描详情单独列出系统 API 提供的完整地址。

宿主更新用于新增 Android 权限、原生数据源或宿主执行能力。诊断配置、数据面板和离线 HTML 工具可以直接推送热更新。

## ADB TCP 模块和跨 App 接口

- 在 ADB TCP 页开启「持久化配置」，随后开启或关闭 TCP 会同步写入 Android 的启动配置。「恢复默认」会清除启动配置并关闭当前 TCP。
- 在「配置端口」输入 1024 至 65535 并保存，再点击「开启」或「切换端口」应用。状态行显示实际监听端口，连接命令也优先使用实际端口。新模块指定其他端口时，以新模块配置为准。
- 调整端口、标题或说明时，编辑 `extensions/adb-tcp-profile.json`，递增 `version`，再在扩展页导入或使用热更新脚本。`persistenceHint` 用于修改持久化开关下方的说明。加载配置后，点击「开启」应用新的端口。已运行的 ADB 连接在应用新端口前继续使用现有端口。
- 跨 App 的只读接口、Shell 示例和授权方式见 [Wi-Fi Diagnostics API](WiFi-Diagnostics-API.md)。

## 开源许可

本项目采用 [MIT 许可证](LICENSE)。
