package cn.local.networktoolbox;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 原生 View 的页面入口。切换选项卡或进入不同扩展时搭建视图，
 * 刷新、异步结果和分页只更新现有控件，保留水波纹、焦点和滚动位置。
 * 功能、布局与维护约定见 APK 中的 assets/DESIGN.md。
 */
public final class MainActivity extends Activity {
    private static final int PICK_EXTENSION = 101;
    private static final int REQUEST_LOCATION = 102;
    private static final int SAVE_WIFI_REPORT = 103;
    private static final String LAST_TAB = "last-tab";
    private static final String ADB_PORT_OVERRIDE = "adb-port-override";
    private static final String ADB_PORT_PROFILE = "adb-port-profile";
    private static final List<String> WIFI_FIELDS = Arrays.asList(
        "wifi.ssid", "wifi.rssi", "wifi.frequency", "wifi.linkSpeed",
        "wifi.ipv4", "wifi.ipv6", "wifi.mac", "wifi.interface");
    private static final List<String> WIFI_COPY_FIELDS = Arrays.asList(
        "wifi.ssid", "wifi.bssid", "wifi.rssi", "wifi.frequency", "wifi.linkSpeed",
        "wifi.ipv4", "wifi.ipv6", "wifi.mac", "wifi.interface");
    private static final String[] TAB_NAMES = {"Wi-Fi", "ADB TCP", "扩展"};
    private static final int[] TAB_ICONS = {
        R.drawable.ic_wifi, R.drawable.ic_terminal, R.drawable.ic_extension};
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SharedPreferences.OnSharedPreferenceChangeListener extensionListener =
        (store, key) -> onExtensionChanged(key);
    private Extensions extensions;
    private Extensions.Extension openedExtension;
    private Extensions.Extension profile;
    private Extensions.AdbProfile adbProfile;
    private int tab;
    private FrameLayout panel;
    private ImageView headerBack;
    private TextView headerTitle;
    private OnBackInvokedCallback subpageBack;
    private LinearLayout tabs;
    private LinearLayout navigation;
    private View wifiPage;
    private LinearLayout rawWifiPage;
    private WebView offlinePage;
    private boolean changingAdb;
    private DeviceTools.AdbStatus adbState;
    private String adbMessage;
    private TextView adbStatusText;
    private GradientDrawable adbLamp;
    private TextView adbMessageView;
    private Button adbEnable;
    private Button adbDisable;
    private Button adbRefresh;
    private Button adbReset;
    private Switch adbKeep;
    private EditText adbPortInput;
    private Button adbPortSave;
    private TextView adbPrimaryCommand;
    private Button adbCopyPrimary;
    private LinearLayout adbOtherAddresses;
    private LinearLayout adbAddressItems;
    private boolean readingDiagnostics;
    private String diagnostics;
    private TextView diagnosticHeading;
    private Button diagnosticRead;
    private Button diagnosticCopy;
    private TextView diagnosticBody;
    private boolean rawWifiOpen;
    private boolean rawBusy;
    private RawWifiReport rawReport;
    private int rawPage;
    private String rawText;
    private String rawNotice;
    private String rawSearch = "";
    private Button rawRefresh;
    private Button rawSave;
    private Button rawFind;
    private Button rawPrevious;
    private Button rawNext;
    private TextView rawNoticeView;
    private TextView rawPageLabel;
    private TextView rawBody;
    private LinearLayout rawActions;
    private ScrollView rawBodyScroll;
    private boolean importing;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        int restoredTab = getPreferences(MODE_PRIVATE).getInt(LAST_TAB, 0);
        if (state != null) restoredTab = state.getInt("tab", restoredTab);
        tab = restoredTab >= 0 && restoredTab < TAB_NAMES.length ? restoredTab : 0;
        extensions = new Extensions(this);
        profile = extensions.find(Extensions.PROFILE_ID);
        loadAdbProfile();
        extensions.observe(extensionListener);

        LinearLayout root = column();
        root.setBackgroundColor(getColor(R.color.surface));
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(64));
        header.setPadding(dp(16), dp(8), dp(16), dp(8));
        headerBack = icon(R.drawable.ic_back, getColor(R.color.on_surface));
        headerBack.setPadding(dp(12), dp(12), dp(12), dp(12));
        headerBack.setBackground(ripple(shape(getColor(R.color.surface), 24, 0), false));
        headerBack.setFocusable(true);
        headerBack.setOnClickListener(ignored -> closeSubpage());
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(dp(48), dp(48));
        backSize.setMarginEnd(dp(8));
        header.addView(headerBack, backSize);
        headerTitle = label("", 22, getColor(R.color.on_surface), true);
        header.addView(headerTitle, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        panel = new FrameLayout(this);
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));

        navigation = column();
        navigation.setBackgroundColor(getColor(R.color.surface_container));
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.outline_variant));
        navigation.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        tabs = row();
        tabs.setPadding(dp(12), dp(8), dp(12), dp(8));
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        navigation.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        root.addView(navigation, new LinearLayout.LayoutParams(-1, -2));

        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                boolean keyboardVisible = keyboard > safe.bottom;
                root.setPadding(safe.left, safe.top, safe.right, keyboardVisible ? keyboard : 0);
                navigation.setVisibility(keyboardVisible ? View.GONE : View.VISIBLE);
                navigation.setPadding(0, 0, 0, safe.bottom);
            }
            return insets;
        });

        setContentView(root);
        root.requestApplyInsets();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tab == 0 && !rawWifiOpen) render();
        if (tab == 1 && !changingAdb) checkAdb();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", tab);
        super.onSaveInstanceState(state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!closeSubpage()) super.onBackPressed();
    }

    private boolean closeSubpage() {
        if (rawWifiOpen) {
            closeRawDiagnostics();
            return true;
        } else if (openedExtension != null) {
            backToExtensions();
            return true;
        }
        return false;
    }

    @Override
    protected void onDestroy() {
        updateSystemBack(false);
        extensions.stopObserving(extensionListener);
        disposeOfflinePage();
        if (rawReport != null) worker.execute(rawReport::delete);
        worker.shutdown();
        super.onDestroy();
    }

    private void select(int next) {
        if (tab == next && openedExtension == null && !rawWifiOpen) return;
        if (tab == next && rawWifiOpen) {
            closeRawDiagnostics();
            return;
        }
        tab = next;
        getPreferences(MODE_PRIVATE).edit().putInt(LAST_TAB, tab).apply();
        openedExtension = null;
        rawWifiOpen = false;
        render();
        if (tab == 1 && !changingAdb) checkAdb();
    }

    private void render() {
        disposeOfflinePage();
        renderNavigation();

        panel.removeAllViews();
        wifiPage = null;
        rawWifiPage = null;
        if (tab == 2 && openedExtension != null && openedExtension.html != null) {
            renderOfflineExtension(openedExtension);
            return;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout content = column();
        content.setPadding(dp(16), dp(8), dp(16), dp(12));
        scroll.addView(content);
        panel.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        if (tab == 0) {
            wifiPage = scroll;
            renderWifi(content);
        }
        if (tab == 1) renderAdb(content);
        if (tab == 2 && openedExtension == null) renderExtensions(content);
        if (tab == 2 && openedExtension != null) renderDataExtension(content, openedExtension);
    }

    private void renderNavigation() {
        updateHeader();
        tabs.removeAllViews();
        for (int index = 0; index < TAB_NAMES.length; index++) {
            final int target = index;
            boolean selected = tab == index;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(4), 0, dp(4));
            item.setSelected(selected);
            item.setFocusable(true);
            item.setContentDescription(TAB_NAMES[index]);
            item.setBackground(ripple(shape(getColor(R.color.surface_container), 16, 0), false));
            item.setOnClickListener(ignored -> select(target));

            FrameLayout pill = new FrameLayout(this);
            if (selected) pill.setBackground(shape(getColor(R.color.primary_container), 16, 0));
            int iconColor = getColor(selected ? R.color.on_primary_container : R.color.on_surface_variant);
            pill.addView(icon(TAB_ICONS[index], iconColor),
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            item.addView(pill, new LinearLayout.LayoutParams(dp(64), dp(32)));
            TextView name = label(TAB_NAMES[index], 12,
                getColor(selected ? R.color.on_surface : R.color.on_surface_variant), true);
            name.setGravity(Gravity.CENTER);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
            nameParams.topMargin = dp(4);
            item.addView(name, nameParams);
            tabs.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private void updateHeader() {
        boolean subpage = rawWifiOpen || openedExtension != null;
        headerBack.setVisibility(subpage ? View.VISIBLE : View.GONE);
        headerBack.setContentDescription(rawWifiOpen ? "返回 Wi-Fi" : "返回扩展");
        headerTitle.setText(rawWifiOpen ? "系统原始诊断"
            : openedExtension == null ? "网络工具箱" : openedExtension.title);
        updateSystemBack(subpage);
    }

    private void updateSystemBack(boolean subpage) {
        if (Build.VERSION.SDK_INT < 33) return;
        if (subpage && subpageBack == null) {
            subpageBack = this::closeSubpage;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, subpageBack);
        } else if (!subpage && subpageBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(subpageBack);
            subpageBack = null;
        }
    }

    private ImageView icon(int drawable, int color) {
        ImageView view = new ImageView(this);
        view.setImageResource(drawable);
        view.setImageTintList(ColorStateList.valueOf(color));
        return view;
    }

    private void renderWifi(LinearLayout content) {
        Map<String, String> data = DeviceTools.snapshot(this);
        LinearLayout current = card(content, true);
        int onContainer = getColor(R.color.on_primary_container);
        current.addView(label("当前 Wi-Fi · BSSID", 14, onContainer, true));
        TextView primary = label("", 25, onContainer, true);
        primary.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        space(current, primary, 9);
        LinearLayout bssidActions = column();
        current.addView(bssidActions);
        updateBssid(primary, bssidActions, data.get("wifi.bssid"));

        LinearLayout facts = card(content, false);
        facts.addView(label("连接详情", 18, getColor(R.color.on_surface), true));
        Map<String, TextView> values = new LinkedHashMap<>();
        for (String field : WIFI_FIELDS) values.put(field, addField(facts, field, data.get(field)));
        LinearLayout actions = row();
        weighted(actions, button("刷新", false, () -> worker.execute(() -> {
            Map<String, String> refreshed = DeviceTools.snapshot(this);
            runOnUiThread(() -> {
                if (isDestroyed() || !facts.isAttachedToWindow()) return;
                String bssid = refreshed.get("wifi.bssid");
                if (!Objects.equals(bssid, data.get("wifi.bssid"))) {
                    updateBssid(primary, bssidActions, bssid);
                }
                for (String field : WIFI_FIELDS) {
                    String value = refreshed.get(field);
                    if (!Objects.equals(value, data.get(field))) setFieldValue(values.get(field), value);
                }
                data.clear();
                data.putAll(refreshed);
            });
        })));
        weighted(actions, button("复制连接详情", false,
            () -> copy("Wi-Fi 连接详情", formatFields(WIFI_COPY_FIELDS, data))));
        space(facts, actions, 12);

        LinearLayout troubleshooting = card(content, false);
        diagnosticHeading = label("", 18, getColor(R.color.on_surface), true);
        troubleshooting.addView(diagnosticHeading);
        space(troubleshooting, label("连接详情、扫描结果和系统原文", 14,
            getColor(R.color.on_surface_variant), false), 4);
        diagnosticRead = button("读取系统诊断", false, this::readDiagnostics);
        space(troubleshooting, diagnosticRead, 10);
        space(troubleshooting, button("查看系统原文", false, this::openRawDiagnostics), 8);
        space(troubleshooting, button("其他 App 的访问授权", false, this::showWifiAccess), 8);
        diagnosticCopy = button("复制诊断", false, () -> copy("Wi-Fi 诊断", diagnostics));
        space(troubleshooting, diagnosticCopy, 8);
        diagnosticBody = label("", 13, getColor(R.color.on_surface), false);
        diagnosticBody.setTextIsSelectable(true);
        diagnosticBody.setLineSpacing(dp(3), 1);
        space(troubleshooting, diagnosticBody, 10);
        updateDiagnosticViews();
    }

    private void updateBssid(TextView value, LinearLayout actions, String bssid) {
        value.setText(bssid == null ? "暂不可读取" : bssid);
        actions.removeAllViews();
        int color = getColor(R.color.on_primary_container);
        if (bssid != null) {
            space(actions, button("复制 BSSID", true, () -> copy("BSSID", bssid)), 14);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            space(actions, label("允许使用精确位置后，Android 才会提供 BSSID。", 14, color, false), 7);
            space(actions, button("授予位置权限", true, this::requestLocation), 12);
        } else if (!locationEnabled()) {
            space(actions, button("打开系统定位", false,
                () -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))), 12);
        } else {
            space(actions, label("连接 Wi-Fi 后点击刷新。", 14, color, false), 7);
        }
    }

    private void updateDiagnosticViews() {
        diagnosticHeading.setText(profile == null ? "系统 Wi-Fi 诊断" : profile.diagnosticTitle);
        diagnosticRead.setEnabled(!readingDiagnostics);
        diagnosticRead.setText(readingDiagnostics ? "正在读取…" : "读取系统诊断");
        int visibility = diagnostics == null ? View.GONE : View.VISIBLE;
        diagnosticCopy.setVisibility(visibility);
        diagnosticBody.setVisibility(visibility);
        if (diagnostics != null && !diagnostics.contentEquals(diagnosticBody.getText())) {
            diagnosticBody.setText(diagnostics);
        }
    }

    private void showWifiAccess() {
        WifiAccess access = new WifiAccess(this);
        List<String> packages = access.packages();
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
            .setTitle("Wi-Fi 诊断访问授权")
            .setPositiveButton("完成", null);
        if (packages.isEmpty()) {
            dialog.setMessage("暂无手动授权的应用。ADB Shell 和 cn.local.* 可直接读取。");
        } else {
            String[] rows = new String[packages.size()];
            for (int i = 0; i < packages.size(); i++) {
                String name = packages.get(i);
                rows[i] = name + "\n" + access.scopes(name);
            }
            dialog.setItems(rows, (list, index) -> {
                String name = packages.get(index);
                new AlertDialog.Builder(this).setTitle("撤销访问授权？")
                    .setMessage(name)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("撤销", (confirm, which) -> {
                        toast(access.revoke(name) ? "已撤销访问授权" : "撤销失败");
                    }).show();
            });
        }
        dialog.show();
    }

    private void renderAdb(LinearLayout content) {
        LinearLayout controls = card(content, false);
        controls.addView(label(adbProfile.title, 21, getColor(R.color.on_surface), true));
        space(controls, adbIndicator(), 12);
        space(controls, label("切换需 root 授权", 14,
            getColor(R.color.on_surface_variant), false), 10);
        adbEnable = button("开启", true, () -> updateAdb(DeviceTools.AdbChange.ENABLE));
        adbDisable = button("关闭", false, () -> new AlertDialog.Builder(this)
            .setTitle("关闭 ADB TCP？")
            .setMessage("通过 TCP 建立的 ADB 会话将断开。")
            .setNegativeButton("取消", null)
            .setPositiveButton("关闭", (dialog, which) -> updateAdb(DeviceTools.AdbChange.DISABLE)).show());
        LinearLayout actions = row();
        weighted(actions, adbEnable);
        weighted(actions, adbDisable);
        space(controls, actions, 15);
        adbRefresh = button("重新检测", false, this::checkAdb);
        space(controls, adbRefresh, 8);
        adbMessageView = label("", 14, getColor(R.color.on_surface), false);
        space(controls, adbMessageView, 10);

        // 首条 Wi-Fi 连接命令在配置区前，首次打开即可复制。
        LinearLayout primaryAddress = card(content, false);
        LinearLayout addressHeader = row();
        addressHeader.setGravity(Gravity.CENTER_VERTICAL);
        addressHeader.addView(label("电脑连接命令", 18, getColor(R.color.on_surface), true),
            new LinearLayout.LayoutParams(0, -2, 1));
        adbCopyPrimary = button("复制命令", false,
            () -> copy("ADB 连接命令", adbPrimaryCommand.getText().toString()));
        addressHeader.addView(adbCopyPrimary, new LinearLayout.LayoutParams(-2, -2));
        primaryAddress.addView(addressHeader);
        adbPrimaryCommand = label("", 14, getColor(R.color.primary), true);
        adbPrimaryCommand.setTypeface(Typeface.MONOSPACE);
        space(primaryAddress, adbPrimaryCommand, 5);

        LinearLayout persistence = card(content, false);
        adbKeep = new Switch(this);
        adbKeep.setText("持久化配置");
        adbKeep.setTextColor(getColor(R.color.on_surface));
        adbKeep.setTextSize(18);
        adbKeep.setMinHeight(dp(48));
        adbKeep.setOnCheckedChangeListener((view, checked) -> {
            if (checked != adbPersistent()) {
                updateAdb(checked ? DeviceTools.AdbChange.PERSIST_ON : DeviceTools.AdbChange.PERSIST_OFF);
            }
        });
        persistence.addView(adbKeep);
        space(persistence, label(adbProfile.persistenceHint, 14,
            getColor(R.color.on_surface_variant), false), 4);
        adbReset = button("恢复默认", false, () -> new AlertDialog.Builder(this)
            .setTitle("恢复默认？")
            .setMessage("关闭持久化和当前 ADB TCP。现有 TCP 会话将断开。")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复默认", (dialog, which) -> updateAdb(DeviceTools.AdbChange.RESET))
            .show());
        space(persistence, adbReset, 10);

        LinearLayout portCard = card(content, false);
        LinearLayout portRow = row();
        portRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView portLabel = label("配置端口", 16, getColor(R.color.on_surface), true);
        portRow.addView(portLabel, new LinearLayout.LayoutParams(-2, -2));
        adbPortInput = new EditText(this);
        adbPortInput.setId(View.generateViewId());
        portLabel.setLabelFor(adbPortInput.getId());
        adbPortInput.setSingleLine(true);
        adbPortInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        adbPortInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        adbPortInput.setText(Integer.toString(configuredAdbPort()));
        adbPortInput.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            saveAdbPort();
            return true;
        });
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, -2, 1);
        inputParams.setMarginStart(dp(12));
        inputParams.setMarginEnd(dp(12));
        portRow.addView(adbPortInput, inputParams);
        adbPortSave = button("保存", false, this::saveAdbPort);
        portRow.addView(adbPortSave, new LinearLayout.LayoutParams(-2, -2));
        portCard.addView(portRow);

        adbOtherAddresses = card(content, false);
        adbOtherAddresses.addView(label("其他连接地址", 18, getColor(R.color.on_surface), true));
        adbAddressItems = column();
        adbOtherAddresses.addView(adbAddressItems);
        updateAdbViews();
        updateAdbAddresses();
    }

    private void updateAdbAddresses() {
        adbAddressItems.removeAllViews();
        int live = adbState == null ? 0 : adbState.livePort;
        // 保存表单只修改待用端口。已经连上的电脑继续使用实际监听端口。
        int port = live > 0 ? live : configuredAdbPort();
        Iterator<String> ips = DeviceTools.adbAddresses(DeviceTools.snapshot(this)).iterator();
        boolean hasAddress = ips.hasNext();
        adbPrimaryCommand.setText(hasAddress ? "adb connect " + ips.next() + ":" + port
            : "连接 Wi-Fi 后会显示 IP 地址。");
        adbPrimaryCommand.setTextIsSelectable(hasAddress);
        adbPrimaryCommand.setTextColor(getColor(hasAddress ? R.color.primary : R.color.on_surface_variant));
        adbCopyPrimary.setVisibility(hasAddress ? View.VISIBLE : View.GONE);
        adbOtherAddresses.setVisibility(ips.hasNext() ? View.VISIBLE : View.GONE);

        while (ips.hasNext()) {
            String command = "adb connect " + ips.next() + ":" + port;
            TextView value = label(command, 14, getColor(R.color.primary), true);
            value.setTypeface(Typeface.MONOSPACE);
            value.setTextIsSelectable(true);
            space(adbAddressItems, value, 9);
            space(adbAddressItems, button("复制命令", false, () -> copy("ADB 连接命令", command)), 5);
        }
    }

    private View adbIndicator() {
        int background = getColor(R.color.surface_container);
        LinearLayout indicator = row();
        indicator.setGravity(Gravity.CENTER_VERTICAL);
        indicator.setPadding(dp(15), dp(10), dp(15), dp(10));
        indicator.setBackground(shape(background, 12, background));

        View lamp = new View(this);
        adbLamp = new GradientDrawable();
        adbLamp.setShape(GradientDrawable.OVAL);
        lamp.setBackground(adbLamp);
        indicator.addView(lamp, new LinearLayout.LayoutParams(dp(22), dp(22)));

        adbStatusText = label("", 25, getColor(R.color.on_surface), true);
        adbStatusText.setSingleLine(true);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
        textParams.setMarginStart(dp(12));
        adbStatusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        indicator.addView(adbStatusText, textParams);
        return indicator;
    }

    private void updateAdbViews() {
        int live = adbState == null ? 0 : adbState.livePort;
        int target = configuredAdbPort();
        boolean pending = changingAdb || adbState == null;
        boolean on = !pending && live > 0;
        adbStatusText.setText(changingAdb ? "正在切换" : pending ? "检测中"
            : on ? "已开启 · " + live : "已关闭");
        int lampColor = getColor(pending ? R.color.indicator_pending
            : on ? R.color.indicator_on : R.color.outline);
        adbLamp.setColor(on ? lampColor : getColor(R.color.surface_container));
        adbLamp.setStroke(dp(3), lampColor);
        adbEnable.setText(live > 0 && live != target ? "切换端口" : "开启");
        adbEnable.setEnabled(!pending && live != target);
        adbDisable.setEnabled(!pending && live > 0);
        adbRefresh.setEnabled(!changingAdb);
        adbReset.setEnabled(!pending);
        adbKeep.setChecked(adbPersistent());
        adbKeep.setEnabled(!pending);
        adbPortInput.setEnabled(!changingAdb);
        adbPortSave.setEnabled(!changingAdb);
        adbMessageView.setText(adbMessage);
        adbMessageView.setVisibility(adbMessage == null ? View.GONE : View.VISIBLE);
    }

    private void renderExtensions(LinearLayout content) {
        LinearLayout importer = card(content, false);
        importer.addView(label("功能扩展", 21, getColor(R.color.on_surface), true));
        space(importer, label("导入 JSON 数据面板或离线 HTML 工具。导入后立即可用。", 14, getColor(R.color.on_surface_variant), false), 7);
        Button open = button(importing ? "正在导入…" : "导入扩展文件", true, this::pickExtension);
        open.setEnabled(!importing);
        LinearLayout entryPoints = row();
        weighted(entryPoints, open);
        weighted(entryPoints, button("设计与维护", false, this::showDesignNotes));
        space(importer, entryPoints, 13);
        List<Extensions.Extension> installed = extensions.installed();
        if (installed.isEmpty()) {
            space(importer, label("暂无已安装扩展", 14, getColor(R.color.on_surface_variant), false), 13);
        }
        for (Extensions.Extension extension : installed) {
            LinearLayout item = card(content, false);
            item.addView(label(extension.title, 18, getColor(R.color.on_surface), true));
            String type = extension.adbProfile != null ? "ADB TCP 配置 · 已应用"
                : extension.diagnosticTitle != null ? "诊断配置 · 已应用"
                : extension.html == null ? "数据面板" : "离线工具";
            space(item, label("v" + extension.version + "  ·  " + type, 14,
                getColor(R.color.on_surface_variant), false), 5);
            if (extension.adbProfile != null) {
                space(item, label(extension.adbProfile.description, 14,
                    getColor(R.color.on_surface_variant), false), 5);
            }
            LinearLayout actions = row();
            weighted(actions, button("打开", true, () -> {
                if (extension.adbProfile != null) {
                    select(1);
                    return;
                }
                if (extension.diagnosticTitle != null) {
                    select(0);
                    return;
                }
                openedExtension = extension;
                render();
            }));
            weighted(actions, button("移除", false, () -> removeExtension(extension)));
            space(item, actions, 10);
        }
    }

    private void showDesignNotes() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getAssets().open("DESIGN.md"), StandardCharsets.UTF_8))) {
            StringBuilder notes = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) notes.append(line).append('\n');
            new AlertDialog.Builder(this)
                .setTitle("设计与维护")
                .setMessage(notes)
                .setPositiveButton("关闭", null)
                .show();
        } catch (IOException error) {
            toast("无法读取设计说明");
        }
    }

    private void renderDataExtension(LinearLayout content, Extensions.Extension extension) {
        Map<String, String> data = DeviceTools.snapshot(this);
        LinearLayout details = card(content, false);
        for (String field : extension.fields) addField(details, field, data.get(field));
        LinearLayout actions = row();
        weighted(actions, button("刷新", false, this::render));
        weighted(actions, button("复制", false,
            () -> copy(extension.title, formatFields(extension.fields, data))));
        space(details, actions, 12);
    }

    private void renderOfflineExtension(Extensions.Extension extension) {
        offlinePage = Extensions.openOfflinePage(this, extension.html);
        offlinePage.setBackgroundColor(getColor(R.color.surface));
        panel.addView(offlinePage, new FrameLayout.LayoutParams(-1, -1));
    }

    private void disposeOfflinePage() {
        if (offlinePage == null) return;
        panel.removeView(offlinePage);
        offlinePage.stopLoading();
        offlinePage.destroy();
        offlinePage = null;
    }

    private void backToExtensions() {
        openedExtension = null;
        render();
    }

    private void checkAdb() {
        Extensions.AdbProfile requested = adbProfile;
        int target = configuredAdbPort();
        int lastLive = adbState == null ? 0 : adbState.livePort;
        worker.execute(() -> {
            DeviceTools.AdbStatus state = DeviceTools.adbStatus(target, lastLive);
            runOnUiThread(() -> {
                if (isDestroyed() || changingAdb || requested != adbProfile
                        || target != configuredAdbPort()) return;
                adbState = state;
                adbMessage = null;
                if (tab == 1) {
                    updateAdbViews();
                    updateAdbAddresses();
                }
            });
        });
    }

    private void updateAdb(DeviceTools.AdbChange change) {
        if (changingAdb || adbState == null) return;
        int target = configuredAdbPort();
        int current = adbState.livePort;
        boolean persistent = adbPersistent();
        changingAdb = true;
        adbMessage = "正在请求 root 并切换端口…";
        updateAdbViews();
        worker.execute(() -> {
            String message;
            boolean applied = false;
            try {
                boolean confirmed = DeviceTools.changeAdb(change, target, current, persistent);
                applied = true;
                message = confirmed ? "已应用。"
                    : "端口状态未达到预期，请查看上方检测结果。";
            } catch (Exception error) {
                message = "切换失败。请检查 KernelSU 或 Magisk 授权。\n" + errorText(error);
            }
            DeviceTools.AdbStatus state = DeviceTools.adbStatus(target, current);
            String result = message;
            boolean appliedChange = applied;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                changingAdb = false;
                if (appliedChange && (change == DeviceTools.AdbChange.PERSIST_ON
                        || change == DeviceTools.AdbChange.PERSIST_OFF || change == DeviceTools.AdbChange.RESET)) {
                    getPreferences(MODE_PRIVATE).edit()
                        .putBoolean("adb-persistent", change == DeviceTools.AdbChange.PERSIST_ON).apply();
                }
                adbState = state;
                adbMessage = result;
                if (tab == 1) {
                    updateAdbViews();
                    updateAdbAddresses();
                    if (target != configuredAdbPort()) checkAdb();
                }
            });
        });
    }

    private boolean adbPersistent() {
        return (adbState != null && adbState.storedPort != 0)
            || getPreferences(MODE_PRIVATE).getBoolean("adb-persistent", false);
    }

    private void loadAdbProfile() {
        Extensions.Extension extension = extensions.find(Extensions.ADB_PROFILE_ID);
        adbProfile = extension == null ? Extensions.DEFAULT_ADB : extension.adbProfile;
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (prefs.getInt(ADB_PORT_PROFILE, adbProfile.port) != adbProfile.port) {
            prefs.edit().remove(ADB_PORT_OVERRIDE).remove(ADB_PORT_PROFILE).apply();
        }
    }

    private int configuredAdbPort() {
        return getPreferences(MODE_PRIVATE).getInt(ADB_PORT_OVERRIDE, adbProfile.port);
    }

    private void saveAdbPort() {
        if (changingAdb) return;
        String entered = adbPortInput.getText().toString().trim();
        int port = entered.matches("[0-9]{1,5}") ? Integer.parseInt(entered) : 0;
        if (port < 1024 || port > 65535) {
            adbPortInput.setError("请输入 1024–65535");
            return;
        }
        SharedPreferences.Editor editor = getPreferences(MODE_PRIVATE).edit();
        if (port == adbProfile.port) {
            editor.remove(ADB_PORT_OVERRIDE).remove(ADB_PORT_PROFILE);
        } else {
            editor.putInt(ADB_PORT_OVERRIDE, port).putInt(ADB_PORT_PROFILE, adbProfile.port);
        }
        editor.apply();
        adbPortInput.setText(Integer.toString(port));
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(adbPortInput.getWindowToken(), 0);
        adbPortInput.clearFocus();
        updateAdbViews();
        if (adbState == null || adbState.livePort == 0) updateAdbAddresses();
        checkAdb();
        toast("端口已保存");
    }

    private void readDiagnostics() {
        readingDiagnostics = true;
        updateDiagnosticViews();
        Extensions.Extension active = profile;
        List<String> fields = active == null ? Extensions.DEFAULT_DIAGNOSTICS : active.fields;
        worker.execute(() -> {
            String message;
            try {
                message = DeviceTools.wifiDiagnostics(this, fields);
            } catch (Exception error) {
                message = "读取失败。\n" + errorText(error);
            }
            String result = message;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                readingDiagnostics = false;
                if (active == profile) diagnostics = result;
                if (tab == 0 && !rawWifiOpen) updateDiagnosticViews();
            });
        });
    }

    private void onExtensionChanged(String id) {
        if (isDestroyed()) return;
        if (Extensions.PROFILE_ID.equals(id)) {
            profile = extensions.find(id);
            diagnostics = null;
            if (tab == 0 && !rawWifiOpen) updateDiagnosticViews();
        }
        if (Extensions.ADB_PROFILE_ID.equals(id)) {
            loadAdbProfile();
            if (tab == 1) {
                render();
                if (!changingAdb) checkAdb();
            }
        }
        if (tab == 2 && (openedExtension == null || openedExtension.id.equals(id))) {
            if (openedExtension != null) openedExtension = extensions.find(id);
            render();
        }
    }

    private void openRawDiagnostics() {
        rawWifiOpen = true;
        if (rawWifiPage == null) {
            rawWifiPage = column();
            rawWifiPage.setPadding(dp(16), dp(8), dp(16), 0);
            renderRawWifi(rawWifiPage);
            panel.addView(rawWifiPage, new FrameLayout.LayoutParams(-1, -1));
        } else {
            updateRawWifiViews();
            rawWifiPage.setVisibility(View.VISIBLE);
        }
        wifiPage.setVisibility(View.INVISIBLE);
        updateHeader();
        if (rawReport == null && !rawBusy) captureRawWifi();
    }

    private void closeRawDiagnostics() {
        // 返回只交换可见性。继续使用进入原文之前的 Wi-Fi 视图。
        rawWifiOpen = false;
        wifiPage.setVisibility(View.VISIBLE);
        rawWifiPage.setVisibility(View.INVISIBLE);
        updateDiagnosticViews();
        updateHeader();
    }

    private void captureRawWifi() {
        rawBusy = true;
        rawNotice = null;
        updateRawWifiViews();
        worker.execute(() -> {
            RawWifiReport captured = null;
            try {
                captured = RawWifiReport.capture(this);
                String firstPage = captured.page(0);
                RawWifiReport report = captured;
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        report.delete();
                        return;
                    }
                    if (rawReport != null) rawReport.delete();
                    rawReport = report;
                    rawPage = 0;
                    rawText = firstPage;
                    rawBusy = false;
                    if (rawWifiOpen) updateRawWifiViews();
                });
            } catch (Exception error) {
                if (captured != null) captured.delete();
                finishRawWithMessage(errorText(error));
            }
        });
    }

    private void renderRawWifi(LinearLayout content) {
        LinearLayout controls = card(content, false);
        LinearLayout reportButtons = row();
        rawRefresh = button("重新读取原文", false, this::captureRawWifi);
        weighted(reportButtons, rawRefresh);
        rawSave = button("保存完整原文", true, this::saveRawWifi);
        weighted(reportButtons, rawSave);
        controls.addView(reportButtons);
        rawNoticeView = label("", 14, getColor(R.color.on_surface_variant), false);
        space(controls, rawNoticeView, 8);
        rawActions = column();
        controls.addView(rawActions);

        LinearLayout search = row();
        search.setGravity(Gravity.CENTER_VERTICAL);
        EditText term = new EditText(this);
        term.setTextSize(14);
        term.setSingleLine(true);
        term.setHint("搜索 BSSID、MAC、MLO");
        term.setText(rawSearch);
        search.addView(term, new LinearLayout.LayoutParams(0, -2, 1));
        rawFind = button("查找下一处", false, () -> {
            rawSearch = term.getText().toString().trim();
            if (!rawSearch.isEmpty()) {
                android.view.inputmethod.InputMethodManager keyboard =
                    getSystemService(android.view.inputmethod.InputMethodManager.class);
                keyboard.hideSoftInputFromWindow(term.getWindowToken(), 0);
                showRawPage(rawPage, rawSearch);
            }
        });
        LinearLayout.LayoutParams findWidth = new LinearLayout.LayoutParams(-2, -2);
        findWidth.setMarginStart(dp(8));
        search.addView(rawFind, findWidth);
        space(rawActions, search, 8);

        LinearLayout pages = row();
        pages.setGravity(Gravity.CENTER_VERTICAL);
        rawPrevious = button("上一页", false, () -> showRawPage(rawPage - 1, null));
        rawNext = button("下一页", false, () -> showRawPage(rawPage + 1, null));
        pages.addView(rawPrevious, new LinearLayout.LayoutParams(-2, -2));
        rawPageLabel = label("", 14, getColor(R.color.on_surface_variant), false);
        rawPageLabel.setGravity(Gravity.CENTER);
        pages.addView(rawPageLabel, new LinearLayout.LayoutParams(0, -2, 1));
        pages.addView(rawNext, new LinearLayout.LayoutParams(-2, -2));
        space(rawActions, pages, 8);

        rawBodyScroll = new ScrollView(this);
        rawBodyScroll.setFillViewport(true);
        content.addView(rawBodyScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout report = column();
        rawBodyScroll.addView(report);
        LinearLayout rawPageCard = card(report, false);
        rawBody = label("", 12, getColor(R.color.on_surface), false);
        rawBody.setTypeface(Typeface.MONOSPACE);
        rawBody.setTextIsSelectable(true);
        rawPageCard.addView(rawBody);
        updateRawWifiViews();
    }

    private void updateRawWifiViews() {
        rawRefresh.setText(rawBusy ? "正在读取…" : "重新读取原文");
        rawRefresh.setEnabled(!rawBusy);
        rawNoticeView.setVisibility(rawNotice == null ? View.GONE : View.VISIBLE);
        rawNoticeView.setText(rawNotice);
        int visibility = rawReport == null ? View.GONE : View.VISIBLE;
        rawSave.setVisibility(visibility);
        rawActions.setVisibility(visibility);
        rawBodyScroll.setVisibility(visibility);
        if (rawReport == null) return;
        rawSave.setEnabled(!rawBusy);
        rawFind.setEnabled(!rawBusy);
        updateRawPage();
    }

    private void updateRawPage() {
        rawPrevious.setEnabled(rawPage > 0);
        rawNext.setEnabled(rawPage + 1 < rawReport.pageCount());
        rawPageLabel.setText("第 " + (rawPage + 1) + " / " + rawReport.pageCount() + " 页");
        if (rawText != null && !rawText.contentEquals(rawBody.getText())) {
            rawBody.setText(rawText);
            rawBodyScroll.scrollTo(0, 0);
        }
    }

    private void showRawPage(int index, String query) {
        RawWifiReport report = rawReport;
        if (rawBusy || report == null) return;
        rawBusy = true;
        rawNotice = null;
        worker.execute(() -> {
            try {
                int target = query == null ? index : report.findNext(query, index);
                if (target < 0) {
                    finishRawWithMessage("原文里找不到「" + query + "」");
                    return;
                }
                String value = report.page(target);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    rawPage = target;
                    rawText = value;
                    rawBusy = false;
                    if (rawWifiOpen) {
                        rawNoticeView.setVisibility(View.GONE);
                        updateRawPage();
                    }
                });
            } catch (Exception error) {
                finishRawWithMessage(errorText(error));
            }
        });
    }

    private void finishRawWithMessage(String message) {
        runOnUiThread(() -> {
            if (isDestroyed()) return;
            rawNotice = message;
            rawBusy = false;
            if (rawWifiOpen) updateRawWifiViews();
        });
    }

    @SuppressWarnings("deprecation")
    private void saveRawWifi() {
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, "wifi-diagnostics.txt");
        try {
            startActivityForResult(save, SAVE_WIFI_REPORT);
        } catch (android.content.ActivityNotFoundException unavailable) {
            toast("此设备没有可用的文件选择器");
        }
    }

    private boolean locationEnabled() {
        if (Build.VERSION.SDK_INT < 28) {
            return Settings.Secure.getInt(getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
        }
        return getSystemService(LocationManager.class).isLocationEnabled();
    }

    private void requestLocation() {
        if (getPreferences(MODE_PRIVATE).getBoolean("location-requested", false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + getPackageName())));
            return;
        }
        getPreferences(MODE_PRIVATE).edit().putBoolean("location-requested", true).apply();
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_LOCATION && tab == 0) render();
    }

    @SuppressWarnings("deprecation")
    private void pickExtension() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*");
        try {
            startActivityForResult(pick, PICK_EXTENSION);
        } catch (android.content.ActivityNotFoundException unavailable) {
            toast("此设备没有可用的文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int code, int resultCode, Intent result) {
        super.onActivityResult(code, resultCode, result);
        if (code == SAVE_WIFI_REPORT) {
            RawWifiReport report = rawReport;
            if (report == null || resultCode != RESULT_OK || result == null || result.getData() == null) return;
            worker.execute(() -> {
                try (OutputStream output = getContentResolver().openOutputStream(result.getData(), "wt")) {
                    if (output == null) throw new java.io.IOException("无法打开保存位置");
                    report.copyTo(output);
                    runOnUiThread(() -> { if (!isDestroyed()) toast("完整原文已保存"); });
                } catch (Exception error) {
                    runOnUiThread(() -> { if (!isDestroyed()) toast(errorText(error)); });
                }
            });
            return;
        }
        if (code != PICK_EXTENSION || resultCode != RESULT_OK || result == null
                || result.getData() == null || importing) return;
        importing = true;
        render();
        worker.execute(() -> {
            try {
                Extensions.Extension entry = extensions.install(this, result.getData());
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    importing = false;
                    if (tab == 2 && openedExtension == null) render();
                    toast("已启用 " + entry.title + " v" + entry.version);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    importing = false;
                    if (tab == 2 && openedExtension == null) render();
                    new AlertDialog.Builder(this).setTitle("导入失败")
                        .setMessage(errorText(error)).setPositiveButton("确定", null).show();
                });
            }
        });
    }

    private void removeExtension(Extensions.Extension extension) {
        new AlertDialog.Builder(this).setTitle("移除「" + extension.title + "」？")
            .setNegativeButton("取消", null)
            .setPositiveButton("移除", (dialog, which) -> worker.execute(() -> {
                boolean removed = extensions.remove(extension.id);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (tab == 2 && openedExtension == null) render();
                    if (!removed) toast("移除失败");
                });
            })).show();
    }

    private TextView addField(LinearLayout panel, String field, String data) {
        LinearLayout line = row();
        line.setGravity(Gravity.TOP);
        TextView key = label(DeviceTools.FIELD_LABELS.get(field), 14, getColor(R.color.on_surface_variant), false);
        key.setPadding(0, 0, dp(10), 0);
        line.addView(key, new LinearLayout.LayoutParams(dp(105), -2));
        TextView value = label("", 14, getColor(R.color.on_surface), false);
        setFieldValue(value, data);
        line.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        space(panel, line, 10);
        return value;
    }

    private void setFieldValue(TextView value, String data) {
        value.setTextIsSelectable(data != null);
        value.setText(data == null ? "—" : data);
        value.setGravity(Gravity.END);
    }

    private String formatFields(List<String> fields, Map<String, String> data) {
        List<String> lines = new ArrayList<>();
        for (String field : fields) {
            lines.add(DeviceTools.FIELD_LABELS.get(field) + ": " + data.getOrDefault(field, "—"));
        }
        return String.join("\n", lines);
    }

    private void copy(String name, String value) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(name, value));
        if (Build.VERSION.SDK_INT < 33) toast("已复制");
    }

    private String errorText(Exception error) {
        String message = error.getLocalizedMessage();
        if (message == null || message.isEmpty()) return error.getClass().getSimpleName();
        return message.length() > 400 ? message.substring(0, 400) + "…" : message;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout card(LinearLayout parent, boolean highlighted) {
        LinearLayout result = column();
        result.setPadding(dp(16), dp(16), dp(16), dp(16));
        int fill = getColor(highlighted ? R.color.primary_container : R.color.surface_card);
        int border = highlighted ? 0 : getColor(R.color.outline_variant);
        result.setBackground(shape(fill, 16, border));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, 0, 0, dp(12));
        parent.addView(result, params);
        return result;
    }

    private Button button(String text, boolean primary, Runnable onClick) {
        Button view = new Button(this);
        view.setText(text);
        view.setTextSize(14);
        view.setAllCaps(false);
        view.setTypeface(MEDIUM);
        view.setTextColor(new ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[]{getColor(R.color.disabled_text),
                getColor(primary ? R.color.on_primary : R.color.primary)}));
        view.setPadding(dp(16), dp(8), dp(16), dp(8));
        view.setMinimumWidth(0);
        view.setMinWidth(0);
        view.setMinimumHeight(dp(48));
        view.setMinHeight(dp(48));
        view.setElevation(0);
        view.setStateListAnimator(null);
        view.setBackgroundTintList(null);
        int fill = primary ? getColor(R.color.primary) : 0;
        int outline = primary ? 0 : getColor(R.color.outline);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{-android.R.attr.state_enabled},
            shape(getColor(R.color.disabled_container), 28, 0));
        background.addState(new int[]{}, shape(fill, 28, outline));
        view.setBackground(ripple(background, primary));
        view.setOnClickListener(ignored -> onClick.run());
        return view;
    }

    private RippleDrawable ripple(android.graphics.drawable.Drawable background, boolean primary) {
        int color = getColor(primary ? R.color.on_button_state_layer : R.color.state_layer);
        return new RippleDrawable(ColorStateList.valueOf(color), background, shape(0xffffffff, 24, 0));
    }

    private GradientDrawable shape(int fill, int radius, int outline) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (outline != 0) drawable.setStroke(dp(1), outline);
        return drawable;
    }

    private void space(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private void weighted(LinearLayout parent, Button button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (parent.getChildCount() > 0) params.setMarginStart(dp(8));
        parent.addView(button, params);
    }

    private TextView label(String text, int size, int color, boolean strong) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (strong) view.setTypeface(MEDIUM);
        return view;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        return new LinearLayout(this);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
