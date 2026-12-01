package cn.local.networktoolbox;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;

/**
 * 已授权的 ADB Shell 分两步写入并提交一个扩展文件。
 * 应用端导入和此入口共用 Extensions.install 的校验与持久化规则。
 */
public final class UpdateProvider extends ContentProvider {
    private static final int ADB_SHELL_UID = 2000;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        requireAdbShell();
        if (!"w".equals(mode) || uri.getPathSegments().size() != 1) {
            throw new FileNotFoundException("Write-only update staging URI required.");
        }
        File incoming = incomingFile(uri.getLastPathSegment());
        return ParcelFileDescriptor.open(incoming, ParcelFileDescriptor.MODE_WRITE_ONLY
            | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
    }

    @Override
    public Bundle call(String method, String token, Bundle extras) {
        requireAdbShell();
        if (!"apply".equals(method)) throw new UnsupportedOperationException(method);
        Bundle result = new Bundle();
        File incoming = incomingFile(token);
        try (FileInputStream stream = new FileInputStream(incoming)) {
            Extensions.Extension update = new Extensions(getContext()).install(stream);
            result.putBoolean("ok", true);
            result.putString("id", update.id);
            result.putInt("version", update.version);
        } catch (Exception error) {
            result.putBoolean("ok", false);
            result.putString("error", error.getMessage());
        } finally {
            incoming.delete();
        }
        return result;
    }

    private File incomingFile(String token) {
        if (token == null || !token.matches("[a-f0-9]{32}")) {
            throw new IllegalArgumentException("Invalid update token.");
        }
        return new File(getContext().getCacheDir(), "adb-update-" + token);
    }

    private void requireAdbShell() {
        if (Binder.getCallingUid() != ADB_SHELL_UID) {
            throw new SecurityException("This endpoint requires an authorized ADB shell.");
        }
    }

    @Override public String getType(Uri uri) { return "application/octet-stream"; }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        throw new UnsupportedOperationException();
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
