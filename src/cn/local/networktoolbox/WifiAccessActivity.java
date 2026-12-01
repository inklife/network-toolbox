package cn.local.networktoolbox;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;

/** 让用户确认接入应用及访问范围。授权对象取自 Android 提供的调用包名。 */
public final class WifiAccessActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        String caller = getCallingPackage();
        Intent request = getIntent();
        if (caller == null || !WifiAccess.REQUEST.equals(request.getAction())) {
            finish();
            return;
        }
        String requested = request.getStringExtra(WifiAccess.EXTRA_SCOPE);
        int scope = "raw".equals(requested) ? WifiAccess.RAW : WifiAccess.CONNECTION;
        if (requested != null && !"raw".equals(requested) && !"connection".equals(requested)) {
            finish();
            return;
        }

        WifiAccess access = new WifiAccess(this);
        String identity = access.packageIdentity(caller);
        if (access.allowsAutomatically(caller)) {
            approve(requested);
            return;
        }
        if (identity == null || !access.callerHasLocation(caller)) {
            setResult(RESULT_CANCELED, new Intent().putExtra("error", "caller_precise_location_required"));
            finish();
            return;
        }
        if (access.allows(caller, scope)) {
            approve(requested);
            return;
        }

        String details = scope == WifiAccess.RAW
            ? "读取 Wi-Fi 系统原文。原文可能包含连接历史、设备地址和周边网络信息。"
            : "读取当前连接和最近扫描结果，包括 SSID、BSSID、接口 MAC 和网络地址。";
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("允许读取 Wi-Fi 诊断？")
            .setMessage(caller + "\n\n" + details + "\n\n可在网络工具箱的 Wi-Fi 页撤销。")
            .setNegativeButton("拒绝", (dismiss, which) -> finish())
            .setPositiveButton("允许", (dismiss, which) -> {
                if (access.grant(caller, identity, scope)) approve(requested);
                else finish();
            })
            .create();
        dialog.setOnCancelListener(ignored -> finish());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    private void approve(String requested) {
        setResult(RESULT_OK, new Intent()
            .putExtra(WifiAccess.EXTRA_SCOPE, requested == null ? "connection" : requested)
            .putExtra("apiVersion", 1));
        finish();
    }
}
