package cn.local.networktoolbox;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Base64;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 接收 Android 确认的调用方身份。Shell 和 cn.local.* 走直接访问分支；
 * 其他应用按结构化诊断和原文两个范围保存授权。
 */
final class WifiAccess {
    static final String REQUEST = "cn.local.networktoolbox.action.REQUEST_WIFI_ACCESS";
    static final String EXTRA_SCOPE = "cn.local.networktoolbox.extra.SCOPE";
    static final int CONNECTION = 1;
    static final int RAW = 2;
    static final int SHELL_UID = 2000;

    private final Context context;
    private final SharedPreferences grants;

    WifiAccess(Context context) {
        this.context = context;
        grants = context.getSharedPreferences("wifi-api-access", Context.MODE_PRIVATE);
    }

    boolean allows(String packageName, int scope) {
        if (packageName == null) return false;
        String identity = packageIdentity(packageName);
        String value = grants.getString(packageName, "");
        return identity != null && value.startsWith(identity + ":") && (flags(value) & scope) == scope;
    }

    boolean allowsAutomatically(String packageName) {
        return packageName != null && packageName.toLowerCase(Locale.ROOT).startsWith("cn.local.");
    }

    boolean grant(String packageName, String expectedIdentity, int scope) {
        if (expectedIdentity == null || !expectedIdentity.equals(packageIdentity(packageName))) return false;
        synchronized (grants) {
            String old = grants.getString(packageName, "");
            int previous = old.startsWith(expectedIdentity + ":") ? flags(old) : 0;
            return grants.edit().putString(packageName, expectedIdentity + ":" + (previous | scope)).commit();
        }
    }

    boolean revoke(String packageName) {
        synchronized (grants) {
            return grants.edit().remove(packageName).commit();
        }
    }

    List<String> packages() {
        List<String> all = new ArrayList<>(grants.getAll().keySet());
        Collections.sort(all);
        return all;
    }

    String scopes(String packageName) {
        int mask = flags(grants.getString(packageName, ""));
        if (mask == (CONNECTION | RAW)) return "当前连接、扫描结果、系统原文";
        if ((mask & RAW) != 0) return "系统原文";
        return "当前连接、扫描结果";
    }

    boolean callerHasLocation(String packageName) {
        return context.getPackageManager().checkPermission(Manifest.permission.ACCESS_FINE_LOCATION,
            packageName) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    String packageIdentity(String packageName) {
        if (packageName == null) return null;
        try {
            PackageManager manager = context.getPackageManager();
            boolean modern = Build.VERSION.SDK_INT >= 28;
            PackageInfo info = manager.getPackageInfo(packageName, modern
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            Signature[] signers = modern
                ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners())
                : info.signatures;
            if (signers == null || signers.length == 0 || info.applicationInfo == null) return null;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<String> fingerprints = new ArrayList<>(signers.length);
            for (Signature signer : signers) {
                fingerprints.add(Base64.encodeToString(digest.digest(signer.toByteArray()), Base64.NO_WRAP));
            }
            Collections.sort(fingerprints);
            return info.applicationInfo.uid + "/" + info.firstInstallTime + "/" + String.join(",", fingerprints);
        } catch (PackageManager.NameNotFoundException | NoSuchAlgorithmException error) {
            return null;
        }
    }

    private static int flags(String value) {
        int separator = value.lastIndexOf(':');
        return separator < 0 || separator + 1 >= value.length() ? 0 : value.charAt(separator + 1) - '0';
    }
}
