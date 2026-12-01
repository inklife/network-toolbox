# 网络工具箱 · 设计与维护

包名 `cn.local.networktoolbox`，支持 Android 8.0 及以上。工程使用 Java、Android SDK 和原生 View，入口为 `MainActivity`。正常维护从源码开始。仅有 APK 时，解包即可读取 `assets/DESIGN.md`。

## 视图原则

- 使用系统字体、浅色和深色主题、状态色与底部导航。优先展示能帮助用户判断和操作的信息，说明尽量一行完成。
- 底部三个入口是 Wi-Fi、ADB TCP、扩展。切换时保存上次选项卡，进程结束后再启动时恢复。
- 刷新时原地更新字段。保留按钮本身及水波纹，避免重建导航和滚动容器。读取系统诊断只更新结果区。
- 系统原文是 Wi-Fi 的子页面。主页面保留原来的 View 和滚动位置。系统 Back 与左上角走同一条返回逻辑。翻页时工具栏固定，正文和页码一起更新。
- ADB TCP 状态行显示实际检测到的监听端口。状态卡下方依次展示首条电脑连接命令和复制入口、持久化区、配置端口区。其他地址在后面。首条优先使用当前 Wi-Fi IPv4。
- ADB 页将当前监听端口与待使用的配置端口分开显示。保存输入框只保存待用值。用户点击「开启」或「切换端口」时才应用。连接命令在监听已确认时使用当前监听端口。

## 功能与边界

### Wi-Fi

- 当前连接详情来自 Android Wi-Fi 和网络接口数据。SSID、BSSID 等定位相关字段依赖系统定位与精确位置权限。界面能取得完整地址时按原值显示；系统历史日志自身的掩码保留在原文中。
- 结构化诊断读取当前连接与最近扫描缓存。本机 Wi-Fi MAC 指当前接口的地址，公开 API 未提供时，宿主可在已有 root 授权下查询该接口。
- 系统原文通过固定 Wi-Fi 诊断命令读取到 App 私有缓存，按页读取，支持搜索和导出。完整导出保留系统输出字节。
- `content://cn.local.networktoolbox.wifi/v1/{current,scans,raw}` 是只读接口。ADB Shell 和 Android 验证的 `cn.local.*` 调用包名直读。其他应用需要精确位置和工具箱授权，结构化数据与原文分开授权。包名前缀是当前授权规则，签名不参与该前缀分支。接口与调用例见 `WiFi-Diagnostics-API.md`。

### ADB TCP

- 默认配置端口为 5555。用户输入允许 1024–65535。模块更改配置端口时采用该新值；只改模块文字时保留用户已保存的端口。
- 临时监听写入 `service.adb.tcp.port`。开启持久化会保存当时检测到的开启或关闭状态。持久化开启后，用户的开启和关闭操作也更新 `persist.adb.tcp.port`。ROM 启动时读取持久化值的实际行为由该设备的 adbd 决定。
- 「恢复默认」清除启动配置并关闭当前 TCP，可能断开正在使用的 TCP 会话。启用监听仍依赖系统已有的 ADB 身份验证。Root 调用由宿主提供，切换前后检查属性和监听状态。

### 扩展与热更新

- 支持 JSON 数据面板、离线 HTML 工具和两个模块配置。扩展采用 UTF-8，使用 `schema: 1`、稳定 `id`、递增整数 `version`。解析和校验通过后才写入私有存储。
- `toolbox-profile` 控制 Wi-Fi 诊断标题和字段；`adb-tcp-profile` 控制配置端口、标题、说明和持久化提示。实例见 `extensions/`。
- App 内导入与已授权的 ADB Shell 推送共用一套校验逻辑。Shell 更新入口只接收扩展文件。HTML 工具在离线 WebView 中运行，宿主保留 Android API、网络、文件及 root 操作的控制权。
- 修改模块 JSON 或离线工具可直接热更新。新增 Android 权限、修改 Java 逻辑或原生布局需要构建宿主。

## 源码入口

以下文件位于 `src/cn/local/networktoolbox/`。

| 文件 | 维护时从这里看 |
| --- | --- |
| `MainActivity.java` | 底部导航、三页布局、子页返回、原地更新与端口输入 |
| `DeviceTools.java` | Wi-Fi 字段、接口地址、ADB 状态检测和属性写入 |
| `RawWifiReport.java` | 系统原文的缓存、分页、搜索和完整导出 |
| `Extensions.java` | 扩展解析、持久化、模块默认值和离线 WebView |
| `WifiDiagnosticsProvider.java` | Wi-Fi v1 只读接口、字段与输出格式 |
| `WifiAccess.java` / `WifiAccessActivity.java` | 调用者识别、授权范围和提示 |
| `UpdateProvider.java` | ADB Shell 热更新文件的暂存和提交 |

布局由 Java 原生 View 组成。颜色和主题在 `res/values/theme.xml`、`res/values-night/theme.xml`，图标在 `res/drawable/`。增加新页面时先确认它属于现有选项卡的子页，还是需要独立的入口。

## Windows 接手与签名

1. 解压源码 ZIP。安装 JDK 17 或更新版，以及 Android SDK Platform 35、Build Tools 37.0.0、Platform Tools。设置 `JAVA_HOME`、`ANDROID_HOME`，把 JDK 的 `bin` 和 SDK 的 `platform-tools` 加入 PATH。
2. 使用 `build.ps1` 构建，输出为 `build/NetworkToolbox.apk`。macOS 使用 `build.sh`。构建流程是 aapt2、javac、D8、zipalign、apksigner。
3. 在模拟器或未安装旧包的测试设备上可使用自己生成的签名。想覆盖已有的侧载版本，须使用该版本兼容的签名密钥，并为新版本提高 `AndroidManifest.xml` 的 `versionCode`。只有新签名时，优先在干净的测试环境继续开发。若迁移同一台手机上的旧包，先留存已有扩展源文件及配置，再决定卸载旧版与安装新版。卸载会清除应用私有数据。
4. 签名文件和密码由维护者独立保管。扩展热更新无需 APK 签名。

在 PowerShell 中创建自己的测试密钥并构建。若已有密钥，跳过第一行，改为其实际路径。

```powershell
keytool -genkeypair -storetype PKCS12 -keystore .\toolbox-test.p12 -alias toolbox -keyalg RSA -keysize 2048 -validity 10000
$env:TOOLBOX_KEYSTORE = (Resolve-Path .\toolbox-test.p12).Path
$password = Read-Host "Keystore password" -AsSecureString
$env:TOOLBOX_KEY_PASSWORD = [System.Net.NetworkCredential]::new("", $password).Password
try {
    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
} finally {
    Remove-Item Env:TOOLBOX_KEY_PASSWORD
}
```

只改扩展时，在 Windows 可以把 JSON 或 HTML 复制到设备，通过 App 的「导入扩展文件」加载。Git Bash 可运行 `./hot-update.sh 设备序列号 扩展文件`。

构建使用 D8，保留 Java 类名和方法名，未启用 R8 混淆。Java 注释由源码 ZIP 保存。APK 内的独立 UTF-8 说明直接保留，工具箱的「扩展 → 设计与维护」也可读取它。Windows 上可以用 JDK 自带的 jar 解出该文件，命令请在独立目录运行。

```powershell
jar xf .\NetworkToolbox.apk assets/DESIGN.md
```

## 修改后的验证

- 在 Wi-Fi 页刷新，检查按钮反馈、地址和复制内容。读取原文并翻页，两种返回方式都应保留 Wi-Fi 页面位置。
- 打开 ADB TCP 页，首屏应同时看到第一条命令和「复制命令」。在已连接的设备上编辑并保存配置端口时，状态及复制命令应继续显示当前监听端口。
- 强制结束 App 再启动，检查上次选项卡。导入更新版模块，检查字段或文字是否当场改变。
- 在测试设备上单独验证 ADB 持久化、重启与恢复默认。关闭或改动当前端口会打断该端口上的 ADB 会话，可用独立连接验证。

[Android 命令行构建](https://developer.android.com/build/building-cmdline) · [Android 应用签名](https://developer.android.com/studio/publish/app-signing)
