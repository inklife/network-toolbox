package cn.local.networktoolbox;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.LocationManager;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.os.Binder;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;

/**
 * 向已授权调用方提供稳定的 Wi-Fi v1 只读协议。当前连接与扫描返回 JSON，
 * 完整报告从私有缓存以文件描述符返回。字段与授权约定见 WiFi-Diagnostics-API.md。
 */
public final class WifiDiagnosticsProvider extends ContentProvider {
    private static final String CURRENT = "/v1/current";
    private static final String SCANS = "/v1/scans";
    private static final String RAW = "/v1/raw";

    private final Semaphore reports = new Semaphore(1);
    private final Semaphore snapshots = new Semaphore(3);

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        String path = uri.getPath();
        if (path == null) return null;
        switch (path) {
            case CURRENT:
            case SCANS: return "application/json";
            case RAW: return "text/plain";
            default: return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String path = uri.getPath();
        if (!"r".equals(mode) || (!CURRENT.equals(path) && !SCANS.equals(path) && !RAW.equals(path))) {
            throw new FileNotFoundException("Unsupported Wi-Fi diagnostics URI or mode.");
        }

        Context context = getContext();
        boolean raw = RAW.equals(path);
        requireReadAccess(context, raw ? WifiAccess.RAW : WifiAccess.CONNECTION);
        Semaphore limit = raw ? reports : snapshots;
        if (!limit.tryAcquire()) throw new FileNotFoundException("Wi-Fi diagnostics busy. Try again.");

        long caller = Binder.clearCallingIdentity();
        try {
            if (raw) {
                RawWifiReport report = RawWifiReport.capture(context);
                try {
                    return report.openReadOnly();
                } finally {
                    report.delete();
                }
            }
            if (!hasWifiLocation(context)) {
                throw new SecurityException("Enable Location and grant Network Toolbox precise location.");
            }
            JSONObject json = CURRENT.equals(path) ? current(context) : scans(context);
            return openJson(context, json);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw fileError("Wi-Fi diagnostics interrupted.", interrupted);
        } catch (IOException | JSONException error) {
            String detail = error.getMessage();
            throw fileError(detail == null ? "Wi-Fi diagnostics unavailable." : detail, error);
        } finally {
            Binder.restoreCallingIdentity(caller);
            limit.release();
        }
    }

    private void requireReadAccess(Context context, int scope) {
        if (Binder.getCallingUid() == WifiAccess.SHELL_UID) return;
        String callingPackage = getCallingPackage();
        WifiAccess access = new WifiAccess(context);
        if (access.allowsAutomatically(callingPackage)) return;
        if (!access.allows(callingPackage, scope) || context.checkCallingPermission(
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Wi-Fi diagnostics access has not been granted to the calling app.");
        }
    }

    private boolean hasWifiLocation(Context context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return false;
        if (Build.VERSION.SDK_INT >= 28) {
            LocationManager location = context.getSystemService(LocationManager.class);
            return location != null && location.isLocationEnabled();
        }
        return Settings.Secure.getInt(context.getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
    }

    private JSONObject current(Context context) throws JSONException, InterruptedException {
        Map<String, String> data = DeviceTools.wifiSnapshot(context);
        JSONObject connection = new JSONObject()
            .put("connected", data.containsKey("wifi.bssid"));
        addText(connection, "ssid", data.get("wifi.ssid"));
        addText(connection, "bssid", data.get("wifi.bssid"));
        addText(connection, "interfaceMac", data.get("wifi.mac"));
        addText(connection, "interfaceName", data.get("wifi.interface"));
        addText(connection, "wifiStandard", data.get("wifi.standard"));
        addText(connection, "ipv4", data.get("wifi.ipv4"));
        addNumber(connection, "ipv4PrefixLength", data.get("wifi.prefixLength"));
        addNumber(connection, "rssiDbm", data.get("wifi.rssi"));
        addNumber(connection, "frequencyMhz", data.get("wifi.frequency"));
        addNumber(connection, "linkSpeedMbps", data.get("wifi.linkSpeed"));
        addNumber(connection, "txLinkSpeedMbps", data.get("wifi.txSpeed"));
        addNumber(connection, "rxLinkSpeedMbps", data.get("wifi.rxSpeed"));
        connection.put("ipv6", lines(data.get("wifi.ipv6")))
            .put("gateways", lines(data.get("wifi.gateway")))
            .put("dnsServers", lines(data.get("wifi.dns")));
        return envelope().put("connection", connection);
    }

    @SuppressWarnings("deprecation")
    private JSONObject scans(Context context) throws JSONException {
        JSONArray results = new JSONArray();
        long elapsed = SystemClock.elapsedRealtime();
        for (ScanResult scan : DeviceTools.wifiScans(context)) {
            JSONObject point = new JSONObject()
                .put("ssid", scan.SSID == null ? "" : scan.SSID)
                .put("bssid", scan.BSSID.toUpperCase(Locale.ROOT))
                .put("frequencyMhz", scan.frequency)
                .put("rssiDbm", scan.level);
            if (scan.capabilities != null) point.put("capabilities", scan.capabilities);
            if (scan.timestamp > 0) point.put("ageMs", Math.max(0L, elapsed - scan.timestamp / 1000));
            results.put(point);
        }
        return envelope().put("accessPoints", results);
    }

    private JSONObject envelope() throws JSONException {
        return new JSONObject().put("schemaVersion", 1).put("capturedAtMs", System.currentTimeMillis());
    }

    private void addText(JSONObject json, String key, String value) throws JSONException {
        json.put(key, value == null ? JSONObject.NULL : value);
    }

    private void addNumber(JSONObject json, String name, String value) throws JSONException {
        int end = value == null ? -1 : value.indexOf(' ');
        json.put(name, value == null ? JSONObject.NULL
            : Integer.valueOf(end < 0 ? value : value.substring(0, end)));
    }

    private JSONArray lines(String value) {
        JSONArray list = new JSONArray();
        if (value != null) {
            for (String item : value.split("\n")) list.put(item);
        }
        return list;
    }

    private ParcelFileDescriptor openJson(Context context, JSONObject json) throws IOException {
        File staging = File.createTempFile("wifi-api-", ".json", context.getCacheDir());
        try {
            try (FileOutputStream stream = new FileOutputStream(staging)) {
                stream.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
            return ParcelFileDescriptor.open(staging, ParcelFileDescriptor.MODE_READ_ONLY);
        } finally {
            staging.delete();
        }
    }

    private FileNotFoundException fileError(String message, Exception cause) {
        FileNotFoundException failure = new FileNotFoundException(message);
        failure.initCause(cause);
        return failure;
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        throw new UnsupportedOperationException("Use ContentResolver.openInputStream().");
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
