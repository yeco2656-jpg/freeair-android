package com.yeco.freeair;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 把 files/update/ 下的安装包以 content:// 暴露给系统安装器（v1.10.0 新增）。
 * Android 7+ 不允许把 file:// 的 Uri 交给别的应用（FileUriExposedException），
 * 这里手写一个最小 ContentProvider（不引入 AndroidX 的 FileProvider）。
 * exported=false + grantUriPermissions=true：只有拿到 Intent 临时授权的安装器能读，且只读。
 */
public class UpdateProvider extends ContentProvider {
    static final String AUTHORITY = "com.yeco.freeair.updates";

    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.getName()).build();
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public String getType(Uri uri) { return Updater.APK_MIME; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("no context");
        String name = uri.getLastPathSegment();
        if (name == null || name.length() == 0) throw new FileNotFoundException("bad uri");
        File dir = new File(getContext().getFilesDir(), "update");
        File f = new File(dir, name);
        try {
            String base = dir.getCanonicalPath() + File.separator;
            if (!f.getCanonicalPath().startsWith(base)) throw new FileNotFoundException("bad path");
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException("bad path");
        }
        if (!f.exists()) throw new FileNotFoundException(f.getAbsolutePath());
        if (mode != null && !mode.equals("r")) throw new SecurityException("read only");
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}