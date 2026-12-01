# Wi-Fi 诊断 API v1

网络工具箱包名为 `cn.local.networktoolbox`。同一 Android 用户内的应用可通过只读 ContentProvider 调用。

| URI | 格式 | 内容 |
| --- | --- | --- |
| `content://cn.local.networktoolbox.wifi/v1/current` | UTF-8 JSON | 当前连接、SSID、完整 BSSID、接口 MAC、信号、频率、连接速率、IP、网关、DNS |
| `content://cn.local.networktoolbox.wifi/v1/scans` | UTF-8 JSON | 系统最近一次扫描的接入点。包含完整 BSSID、频率、信号、能力和结果年龄 |
| `content://cn.local.networktoolbox.wifi/v1/raw` | UTF-8 文本 | Android Wi-Fi 系统原文，需工具箱已获得 root 授权 |

当前连接和扫描端点使用网络工具箱的精确位置权限及手机定位开关。接口 MAC 在系统可提供或工具箱已有 root 授权时返回。读取应在后台线程进行。原文可直接流式写入文件。

## 调用身份

- Android 的 ADB Shell UID 可直接读取。
- `cn.local.*` 包名匹配不区分大小写，按 Android 提供的真实调用包名校验。此类应用可直接读取三个端点，签名不限。
- 其他应用先取得自身的精确位置权限，再通过 Activity Result 请求一次工具箱授权。`connection` 对应当前连接和扫描，`raw` 对应系统原文。用户可在 Wi-Fi 页面「其他 App 的访问授权」撤销。

Android 11 及以上的调用方可在自己的 manifest 中声明包可见性。

```xml
<queries>
    <package android:name="cn.local.networktoolbox" />
</queries>
```

其他应用用 Activity Result API 启动下面的 Intent，收到 `RESULT_OK` 后读取对应 URI。Shell 和 `cn.local.*` 可直接跳到读取。

```kotlin
val request = Intent("cn.local.networktoolbox.action.REQUEST_WIFI_ACCESS")
    .setPackage("cn.local.networktoolbox")
    .putExtra("cn.local.networktoolbox.extra.SCOPE", "connection") // 或 "raw"
wifiAccessLauncher.launch(request)
```

```kotlin
val uri = Uri.parse("content://cn.local.networktoolbox.wifi/v1/current")
val json = withContext(Dispatchers.IO) {
    contentResolver.openInputStream(uri)!!.bufferedReader(Charsets.UTF_8).use {
        JSONObject(it.readText())
    }
}
val connection = json.getJSONObject("connection")
val bssid = if (connection.isNull("bssid")) null else connection.getString("bssid")
```

## Shell

```sh
adb shell content read --uri content://cn.local.networktoolbox.wifi/v1/current
adb shell content read --uri content://cn.local.networktoolbox.wifi/v1/scans
adb shell content read --uri content://cn.local.networktoolbox.wifi/v1/raw > wifi-diagnostics.txt
```

## 响应

两个 JSON 响应都有 `schemaVersion: 1` 与 `capturedAtMs`（Unix 毫秒）。

- `current` 返回 `connection` 对象。字段包括 `connected`、`ssid`、`bssid`、`interfaceMac`、`interfaceName`、`wifiStandard`、`ipv4`、`ipv4PrefixLength`、`rssiDbm`、`frequencyMhz`、`linkSpeedMbps`、`txLinkSpeedMbps`、`rxLinkSpeedMbps`、`ipv6`、`gateways`、`dnsServers`。可用的地址列表为数组，缺失的单值为 `null`。收到当前 BSSID 时 `connected` 为 `true`。
- `scans` 返回 `accessPoints` 数组。每项包含 `ssid`、`bssid`、`frequencyMhz`、`rssiDbm`，系统有对应数据时也包含 `capabilities` 和 `ageMs`。隐藏 SSID 返回空字符串。
- `raw` 返回系统输出的原始字节，历史记录中的内容取决于 Android 的原始输出。

`SecurityException` 表示调用身份或位置授权不足。端点不可用、root 权限不足或并发请求忙时，打开流可能返回 `FileNotFoundException`。

[Android ContentProvider](https://developer.android.com/reference/android/content/ContentProvider) · [Android Wi-Fi 扫描权限](https://developer.android.com/develop/connectivity/wifi/wifi-scan)
