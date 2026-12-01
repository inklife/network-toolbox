package cn.local.networktoolbox;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 系统数据与宿主操作。Wi-Fi 页面、数据面板和只读接口共用字段定义；
 * 缺失值保留为空，系统原文的内容由 RawWifiReport 单独保留。
 * ADB 的待用端口、当前监听和重启配置分别处理。
 */
final class DeviceTools {
    static final int PORT = 5555;
    private static final Pattern MAC_ADDRESS = Pattern.compile("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}");
    private static final Pattern INTERFACE_MAC = Pattern.compile("(?m)^[ \\t]*link/ether[ \\t]+(\\S+)");
    static final Map<String, String> FIELD_LABELS;
    static {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("wifi.ssid", "SSID");
        fields.put("wifi.bssid", "BSSID");
        fields.put("wifi.rssi", "信号强度");
        fields.put("wifi.frequency", "频率");
        fields.put("wifi.linkSpeed", "连接速率");
        fields.put("wifi.standard", "Wi-Fi 标准");
        fields.put("wifi.txSpeed", "发送速率");
        fields.put("wifi.rxSpeed", "接收速率");
        fields.put("wifi.ipv4", "IPv4");
        fields.put("wifi.ipv6", "IPv6");
        fields.put("wifi.gateway", "默认网关");
        fields.put("wifi.dns", "DNS 服务器");
        fields.put("wifi.mac", "本机 Wi-Fi MAC");
        fields.put("wifi.interface", "网络接口");
        fields.put("wifi.prefixLength", "IPv4 前缀长度");
        fields.put("device.model", "设备型号");
        fields.put("device.android", "Android 版本");
        FIELD_LABELS = Collections.unmodifiableMap(fields);
    }

    private DeviceTools() {}

    @SuppressWarnings("deprecation")
    static Map<String, String> snapshot(Context context) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("device.model", Build.MODEL);
        data.put("device.android", Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT);
        ConnectivityManager connection = context.getSystemService(ConnectivityManager.class);
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        if (connection == null || wifi == null) return data;

        for (Network network : connection.getAllNetworks()) {
            NetworkCapabilities capabilities = connection.getNetworkCapabilities(network);
            if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                continue;
            }
            LinkProperties link = connection.getLinkProperties(network);
            if (link != null) addLink(data, link);
            break;
        }

        // WifiManager also covers older devices and Wi-Fi that is not the default network.
        WifiInfo info = wifi.getConnectionInfo();
        if (info == null) return data;
        String ssid = info.getSSID();
        if (ssid != null && !ssid.equals(WifiManager.UNKNOWN_SSID)) {
            if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() >= 2) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            data.put("wifi.ssid", ssid);
        }
        String bssid = info.getBSSID();
        if (validMac(bssid)) data.put("wifi.bssid", bssid.toUpperCase(Locale.ROOT));
        if (validMac(info.getMacAddress())) data.put("wifi.mac", info.getMacAddress());
        if (info.getRssi() > -127) data.put("wifi.rssi", info.getRssi() + " dBm");
        if (info.getFrequency() > 0) data.put("wifi.frequency", info.getFrequency() + " MHz");
        if (info.getLinkSpeed() > 0) data.put("wifi.linkSpeed", info.getLinkSpeed() + " Mbps");
        if (Build.VERSION.SDK_INT >= 29) {
            if (info.getTxLinkSpeedMbps() > 0) data.put("wifi.txSpeed", info.getTxLinkSpeedMbps() + " Mbps");
            if (info.getRxLinkSpeedMbps() > 0) data.put("wifi.rxSpeed", info.getRxLinkSpeedMbps() + " Mbps");
        }
        if (Build.VERSION.SDK_INT >= 30) {
            String standard = wifiStandard(info.getWifiStandard());
            if (standard != null) data.put("wifi.standard", standard);
        }
        if (!data.containsKey("wifi.ipv4") && info.getIpAddress() != 0) {
            int ip = info.getIpAddress();
            data.put("wifi.ipv4", String.format(Locale.ROOT, "%d.%d.%d.%d",
                ip & 255, (ip >>> 8) & 255, (ip >>> 16) & 255, (ip >>> 24) & 255));
        }
        return data;
    }

    private static String wifiStandard(int standard) {
        switch (standard) {
            case ScanResult.WIFI_STANDARD_LEGACY: return "802.11a/b/g";
            case ScanResult.WIFI_STANDARD_11N: return "Wi-Fi 4 (802.11n)";
            case ScanResult.WIFI_STANDARD_11AC: return "Wi-Fi 5 (802.11ac)";
            case ScanResult.WIFI_STANDARD_11AX: return "Wi-Fi 6 / 6E (802.11ax)";
            case ScanResult.WIFI_STANDARD_11AD: return "802.11ad";
            case ScanResult.WIFI_STANDARD_11BE: return "Wi-Fi 7 (802.11be)";
            default: return null;
        }
    }

    private static void addLink(Map<String, String> data, LinkProperties link) {
        if (link.getInterfaceName() != null) data.put("wifi.interface", link.getInterfaceName());
        List<String> ipv6 = new ArrayList<>();
        link.getLinkAddresses().forEach(address -> {
            InetAddress ip = address.getAddress();
            if (ip instanceof Inet4Address) {
                data.putIfAbsent("wifi.ipv4", ip.getHostAddress());
                data.putIfAbsent("wifi.prefixLength", Integer.toString(address.getPrefixLength()));
            } else {
                ipv6.add(ip.getHostAddress());
            }
        });
        if (!ipv6.isEmpty()) data.put("wifi.ipv6", String.join("\n", ipv6));
        List<String> dns = new ArrayList<>();
        for (InetAddress server : link.getDnsServers()) dns.add(server.getHostAddress());
        if (!dns.isEmpty()) data.put("wifi.dns", String.join("\n", dns));
        List<String> gateways = new ArrayList<>();
        for (RouteInfo route : link.getRoutes()) {
            if (route.isDefaultRoute() && route.hasGateway()) {
                gateways.add(route.getGateway().getHostAddress());
            }
        }
        if (!gateways.isEmpty()) data.put("wifi.gateway", String.join("\n", gateways));
    }

    private static boolean validMac(String value) {
        return value != null && MAC_ADDRESS.matcher(value).matches()
            && !value.equals("02:00:00:00:00:00") && !value.equals("00:00:00:00:00:00");
    }

    static Set<String> adbAddresses(Map<String, String> data) {
        Set<String> addresses = new LinkedHashSet<>();
        String wifiIp = data.get("wifi.ipv4");
        if (wifiIp != null) addresses.add(wifiIp);
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                Enumeration<InetAddress> ips = network.getInetAddresses();
                while (ips.hasMoreElements()) {
                    InetAddress ip = ips.nextElement();
                    if (ip instanceof Inet4Address && !ip.isLinkLocalAddress()) {
                        addresses.add(ip.getHostAddress());
                    }
                }
            }
        } catch (SocketException ignored) {
            // The Wi-Fi address from LinkProperties is already available when connected.
        }
        return addresses;
    }

    enum AdbChange { ENABLE, DISABLE, PERSIST_ON, PERSIST_OFF, RESET }

    static final class AdbStatus {
        final int livePort;
        final int storedPort;

        AdbStatus(int livePort, int storedPort) {
            this.livePort = livePort;
            this.storedPort = storedPort;
        }
    }

    static AdbStatus adbStatus(int configuredPort, int lastLivePort) {
        int service = readPortProperty("service.adb.tcp.port");
        int stored = readPortProperty("persist.adb.tcp.port");
        Set<Integer> ports = new LinkedHashSet<>();
        Collections.addAll(ports, service, stored, lastLivePort, configuredPort, PORT);
        for (int port : ports) {
            if (port > 0 && adbListening(port)) return new AdbStatus(port, stored);
        }
        return new AdbStatus(0, stored);
    }

    private static int readPortProperty(String property) {
        try {
            Process process = new ProcessBuilder("/system/bin/getprop", property).start();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                     process.getInputStream(), StandardCharsets.UTF_8))) {
                if (!process.waitFor(1, TimeUnit.SECONDS)) return 0;
                String value = reader.readLine();
                int port = value == null || value.isEmpty() ? 0 : Integer.parseInt(value.trim());
                return port >= -1 && port <= 65535 ? port : 0;
            } finally {
                if (process.isAlive()) process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return 0;
        } catch (IOException | NumberFormatException ignored) {
            return 0;
        }
    }

    private static boolean adbListening(int port) {
        for (String loopback : new String[]{"127.0.0.1", "::1"}) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(loopback, port), 350);
                return true;
            } catch (IOException ignored) {
                // The service may listen on only one address family.
            }
        }
        return false;
    }

    static boolean changeAdb(AdbChange change, int port, int currentPort, boolean persistent)
            throws IOException, InterruptedException {
        // 启动配置随持久化策略保存，改变当前监听时才重启 adbd。
        boolean restart = change == AdbChange.ENABLE || change == AdbChange.DISABLE
            || change == AdbChange.RESET;
        String saved = null;
        if (change == AdbChange.PERSIST_OFF || change == AdbChange.RESET) {
            saved = "";
        } else if (change == AdbChange.PERSIST_ON) {
            saved = Integer.toString(currentPort > 0 ? currentPort : -1);
        } else if (persistent) {
            saved = Integer.toString(change == AdbChange.ENABLE ? port : -1);
        }

        StringBuilder command = new StringBuilder(
            "if [ \"$(id -u)\" != 0 ]; then echo '未获得 root 权限'; exit 1; fi\n");
        if (change == AdbChange.ENABLE || change == AdbChange.PERSIST_ON && currentPort > 0) {
            command.append("if [ \"$(getprop ro.adb.secure)\" != 1 ]; then ")
                .append("echo '此系统未启用 ADB 身份验证'; exit 2; fi\n");
        }
        // 属性写入或服务重启失败时，尝试恢复操作前的值。
        command.append("previous_service=$(getprop service.adb.tcp.port)\n")
            .append("previous_persist=$(getprop persist.adb.tcp.port)\n")
            .append("rollback() {\n");
        if (restart) command.append("  setprop service.adb.tcp.port \"$previous_service\"\n");
        if (saved != null) command.append("  setprop persist.adb.tcp.port \"$previous_persist\"\n");
        command.append("}\n")
            .append("write_checked() { setprop \"$1\" \"$2\" && [ \"$(getprop \"$1\")\" = \"$2\" ]; }\n");

        if (saved != null) {
            command.append("if ! write_checked persist.adb.tcp.port '").append(saved)
                .append("'; then rollback; echo '持久化属性写入失败'; exit 3; fi\n");
        }
        if (restart) {
            int servicePort = change == AdbChange.ENABLE ? port : -1;
            command.append("if ! write_checked service.adb.tcp.port ").append(servicePort)
                .append(" || ! setprop ctl.restart adbd; then\n")
                .append("  rollback; echo 'ADB 服务切换失败'; exit 4\nfi\n");
        }

        runRoot(command.toString(), 35);
        if (!restart) return true;
        int matches = 0;
        for (int i = 0; i < 24; i++) {
            Thread.sleep(450);
            int live = adbStatus(port, currentPort).livePort;
            boolean expected = change == AdbChange.ENABLE ? live == port : live == 0;
            if (expected) {
                if (++matches == 3) return true;
            } else {
                matches = 0;
            }
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    static String wifiDiagnostics(Context context, List<String> fields) throws InterruptedException {
        Map<String, String> data = wifiSnapshot(context);
        String ssid = data.get("wifi.ssid");
        String bssid = data.get("wifi.bssid");
        StringBuilder output = new StringBuilder("当前连接");
        for (String field : fields) {
            output.append('\n').append(FIELD_LABELS.get(field)).append(": ")
                .append(data.getOrDefault(field, "暂不可读取"));
        }

        output.append("\n\n最近扫描到的接入点");
        List<ScanResult> results;
        try {
            results = wifiScans(context);
        } catch (SecurityException unavailable) {
            return output.append("\n请允许精确位置权限并开启系统定位。").toString();
        }
        results.sort(Comparator.<ScanResult>comparingInt(result -> {
            if (result.BSSID.equalsIgnoreCase(bssid)) return 0;
            return result.SSID != null && result.SSID.equals(ssid) ? 1 : 2;
        }).thenComparing(Comparator.comparingInt((ScanResult result) -> result.level).reversed()));
        if (results.isEmpty()) output.append("\n系统暂无扫描结果。");
        for (ScanResult result : results) {
            String name = result.SSID == null || result.SSID.isEmpty() ? "隐藏 SSID" : result.SSID;
            output.append("\n\n").append(name).append(" · ").append(result.frequency).append(" MHz")
                .append(" · ").append(result.level).append(" dBm")
                .append('\n').append(result.BSSID.toUpperCase(Locale.ROOT));
            if (result.BSSID.equalsIgnoreCase(bssid)) output.append("  [当前连接]");
        }
        return output.toString();
    }

    static Map<String, String> wifiSnapshot(Context context) throws InterruptedException {
        Map<String, String> data = snapshot(context);
        String interfaceName = data.get("wifi.interface");
        String mac = data.get("wifi.mac");
        if (mac == null && interfaceName != null && interfaceName.matches("[a-zA-Z0-9_.-]{1,15}")) {
            try {
                Matcher match = INTERFACE_MAC.matcher(
                    runRoot("/system/bin/ip link show dev " + interfaceName, 10));
                if (match.find() && validMac(match.group(1))) mac = match.group(1);
            } catch (IOException ignored) {
                // The access point and scan results are available independently of root.
            }
        }
        if (mac != null) data.put("wifi.mac", mac.toUpperCase(Locale.ROOT));
        return data;
    }

    static List<ScanResult> wifiScans(Context context) {
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        List<ScanResult> results = wifi == null ? new ArrayList<>() : new ArrayList<>(wifi.getScanResults());
        results.removeIf(result -> result == null || !validMac(result.BSSID));
        return results;
    }

    private static String runRoot(String command, int seconds)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread drain = new Thread(() -> {
            try (InputStream stream = process.getInputStream()) {
                byte[] chunk = new byte[2048];
                int count;
                while ((count = stream.read(chunk)) != -1) {
                    synchronized (output) {
                        output.write(chunk, 0, Math.min(count, 16384 - output.size()));
                    }
                }
            } catch (IOException ignored) {
                // Exit status or timeout is reported by the parent.
            }
        }, "root-command-output");
        drain.setDaemon(true);
        drain.start();
        try {
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
                throw new IOException("等待 root 授权或系统响应超时");
            }
            drain.join(1000);
            String result;
            synchronized (output) {
                result = new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
            }
            if (process.exitValue() != 0) {
                throw new IOException(result.isEmpty() ? "root 命令退出码 " + process.exitValue() : result);
            }
            return result;
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
