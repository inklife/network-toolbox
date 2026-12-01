package cn.local.networktoolbox;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * JSON 与离线 HTML 是宿主支持的热更新格式。导入与 Shell 推送共用解析、
 * 字段校验和版本判断；只有确认有效才提交到应用私有存储。
 * 模块配置描述界面和默认端口，由宿主执行实际系统操作。
 */
final class Extensions {
    static final String PROFILE_ID = "toolbox-profile";
    static final String ADB_PROFILE_ID = "adb-tcp-profile";
    static final List<String> DEFAULT_DIAGNOSTICS = Collections.unmodifiableList(Arrays.asList(
        "wifi.ssid", "wifi.bssid", "wifi.mac", "wifi.interface", "wifi.frequency", "wifi.rssi",
        "wifi.linkSpeed", "wifi.ipv4", "wifi.ipv6", "wifi.prefixLength", "wifi.gateway", "wifi.dns"));
    private static final int MAX_BYTES = 192 * 1024;
    private static final int MAX_INSTALLED = 16;
    private static final Pattern HTML_HEADER = Pattern.compile(
        "(?s)^<!--\\s*nettoolbox:\\s*(\\{.*?\\})\\s*-->");

    static final class AdbProfile {
        final int port;
        final String title;
        final String description;
        final String persistenceHint;

        AdbProfile(int port, String title, String description, String persistenceHint) {
            this.port = port;
            this.title = title;
            this.description = description;
            this.persistenceHint = persistenceHint;
        }
    }

    static final AdbProfile DEFAULT_ADB = new AdbProfile(DeviceTools.PORT, "ADB TCP",
        "切换需要 root 授权", "重启后保留 TCP 状态");

    static final class Extension {
        final String id;
        final String title;
        final int version;
        final List<String> fields;
        final String html;
        final String diagnosticTitle;
        final AdbProfile adbProfile;

        Extension(String id, String title, int version, List<String> fields, String html,
                String diagnosticTitle, AdbProfile adbProfile) {
            this.id = id;
            this.title = title;
            this.version = version;
            this.fields = Collections.unmodifiableList(fields);
            this.html = html;
            this.diagnosticTitle = diagnosticTitle;
            this.adbProfile = adbProfile;
        }
    }

    private final SharedPreferences store;

    Extensions(Context context) {
        store = context.getSharedPreferences("extensions", Context.MODE_PRIVATE);
    }

    List<Extension> installed() {
        List<Extension> result = new ArrayList<>();
        for (Object value : store.getAll().values()) {
            if (value instanceof String) {
                try {
                    result.add(parse((String) value));
                } catch (JSONException ignored) {
                    // An incompatible entry never prevents other extensions from loading.
                }
            }
        }
        result.sort(Comparator.comparing(extension -> extension.title));
        return result;
    }

    Extension install(Context context, Uri uri) throws IOException, JSONException {
        try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
            if (stream == null) throw new IOException("无法打开扩展文件");
            return install(stream);
        }
    }

    Extension install(InputStream stream) throws IOException, JSONException {
        ByteArrayOutputStream contents = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int count;
        while ((count = stream.read(chunk)) != -1) {
            if (contents.size() + count > MAX_BYTES) throw new IOException("扩展文件最大为 192 KB");
            contents.write(chunk, 0, count);
        }
        String raw = new String(contents.toByteArray(), StandardCharsets.UTF_8);
        Extension extension = parse(raw);
        synchronized (store) {
            String previous = store.getString(extension.id, null);
            if (previous != null) {
                if (parse(previous).version >= extension.version) {
                    throw new IOException("已安装同版本或更新版本。更新时请增加 version。");
                }
            } else if (store.getAll().size() >= MAX_INSTALLED) {
                throw new IOException("最多可安装 16 个扩展，请先移除一个。");
            }
            if (!store.edit().putString(extension.id, raw).commit()) {
                throw new IOException("无法保存扩展");
            }
        }
        return extension;
    }

    boolean remove(String id) {
        synchronized (store) {
            return store.edit().remove(id).commit();
        }
    }

    Extension find(String id) {
        String raw = store.getString(id, null);
        try {
            return raw == null ? null : parse(raw);
        } catch (JSONException ignored) {
            return null;
        }
    }

    void observe(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        store.registerOnSharedPreferenceChangeListener(listener);
    }

    void stopObserving(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        store.unregisterOnSharedPreferenceChangeListener(listener);
    }

    private static Extension parse(String raw) throws JSONException {
        String text = raw.trim();
        if (text.startsWith("\ufeff")) text = text.substring(1).trim();
        Matcher htmlMarker = HTML_HEADER.matcher(text);
        String html = null;
        String manifest = text;
        if (htmlMarker.find()) {
            manifest = htmlMarker.group(1);
            html = text.substring(htmlMarker.end()).trim();
            if (html.isEmpty()) throw new JSONException("HTML 扩展内容为空");
        } else if (!text.startsWith("{")) {
            throw new JSONException("请选择 JSON 扩展，或带 nettoolbox 声明的 HTML 扩展");
        }
        JSONTokener tokenizer = new JSONTokener(manifest);
        Object parsed = tokenizer.nextValue();
        if (!(parsed instanceof JSONObject) || tokenizer.nextClean() != 0) {
            throw new JSONException("扩展声明必须是一个 JSON 对象");
        }
        JSONObject metadata = (JSONObject) parsed;
        Object schema = metadata.opt("schema");
        if (!(schema instanceof Integer) || ((Integer) schema) != 1) {
            throw new JSONException("扩展需要 schema: 1");
        }
        Object key = metadata.opt("id");
        if (!(key instanceof String) || !((String) key).matches("[a-z][a-z0-9-]{1,47}")) {
            throw new JSONException("id 须由小写英文字母、数字或连字符组成，长度 2–48");
        }
        Object name = metadata.opt("title");
        if (!(name instanceof String) || ((String) name).trim().isEmpty()
                || ((String) name).length() > 50) {
            throw new JSONException("title 须为 1–50 字");
        }
        Object revision = metadata.opt("version");
        if (!(revision instanceof Integer) || ((Integer) revision) < 1) {
            throw new JSONException("version 须为正整数");
        }
        String diagnosticTitle = null;
        AdbProfile adbProfile = null;
        if (PROFILE_ID.equals(key)) {
            Object heading = metadata.opt("diagnosticTitle");
            if (html != null || !(heading instanceof String) || ((String) heading).trim().isEmpty()
                    || ((String) heading).length() > 40) {
                throw new JSONException("诊断配置需要 1–40 字的 diagnosticTitle");
            }
            diagnosticTitle = ((String) heading).trim();
        }
        if (ADB_PROFILE_ID.equals(key)) {
            Object port = metadata.opt("port");
            Object heading = metadata.opt("adbTitle");
            Object description = metadata.opt("description");
            Object persistenceHint = metadata.opt("persistenceHint");
            if (html != null || !(port instanceof Integer) || ((Integer) port) < 1024
                    || ((Integer) port) > 65535 || !validLabel(heading, 40)
                    || !validLabel(description, 120)
                    || (persistenceHint != null && !validLabel(persistenceHint, 24))) {
                throw new JSONException("ADB TCP 配置需要有效的 port、adbTitle 和 description");
            }
            adbProfile = new AdbProfile((Integer) port, ((String) heading).trim(),
                ((String) description).trim(), persistenceHint == null
                    ? DEFAULT_ADB.persistenceHint : ((String) persistenceHint).trim());
        }
        List<String> fields = new ArrayList<>();
        if (html == null && adbProfile == null) {
            JSONArray list = metadata.optJSONArray("fields");
            if (list == null || list.length() < 1 || list.length() > DeviceTools.FIELD_LABELS.size()) {
                throw new JSONException("fields 须包含至少一个有效字段");
            }
            for (int index = 0; index < list.length(); index++) {
                String field = list.getString(index);
                if (!DeviceTools.FIELD_LABELS.containsKey(field)) {
                    throw new JSONException("不支持的数据字段 " + field);
                }
                if (fields.contains(field)) throw new JSONException("字段重复 " + field);
                fields.add(field);
            }
        }
        if (diagnosticTitle != null
                && !fields.containsAll(Arrays.asList("wifi.ssid", "wifi.bssid", "wifi.mac"))) {
            throw new JSONException("诊断配置须包含 SSID、BSSID 和本机 MAC 字段");
        }
        return new Extension((String) key, ((String) name).trim(), (Integer) revision, fields, html,
            diagnosticTitle, adbProfile);
    }

    private static boolean validLabel(Object value, int limit) {
        return value instanceof String && !((String) value).trim().isEmpty()
            && ((String) value).length() <= limit;
    }

    @SuppressWarnings("deprecation")
    static WebView openOfflinePage(Context context, String html) {
        // 离线工具在页面内运行。网络、文件和宿主系统能力由原生层掌握。
        WebView page = new WebView(context);
        WebSettings settings = page.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setDomStorageEnabled(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        page.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return new WebResourceResponse("text/plain", "UTF-8",
                    new ByteArrayInputStream(new byte[0]));
            }
        });
        page.setDownloadListener((url, agent, disposition, type, size) -> { });
        String template = "<!doctype html><html lang='zh-CN'><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; "
            + "style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:; "
            + "form-action 'none'; base-uri 'none'\">"
            + "</head><body>" + html + "</body></html>";
        page.loadDataWithBaseURL(null, template, "text/html", "utf-8", null);
        return page;
    }
}
