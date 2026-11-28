package com.tongchat.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

public final class MediaUtils {
    private MediaUtils() {}

    public static String b64(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    public static byte[] unb64(String text) {
        return Base64.decode(text, Base64.NO_WRAP);
    }

    public static String readName(Context c, Uri uri, String fallback) {
        try (android.database.Cursor cursor = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = cursor.getString(idx);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public static long readSize(Context c, Uri uri) {
        try (android.database.Cursor cursor = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0) return cursor.getLong(idx);
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    public static byte[] readBytes(Context c, Uri uri) throws Exception {
        ContentResolver cr = c.getContentResolver();
        try (InputStream in = cr.openInputStream(uri); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new Exception("无法读取所选文件");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    public static String mime(Context c, Uri uri) {
        String type = c.getContentResolver().getType(uri);
        if (type != null && !type.isEmpty()) return type;
        String name = readName(c, uri, "");
        String ext = MimeTypeMap.getFileExtensionFromUrl(name);
        if (ext != null && !ext.isEmpty()) {
            String guess = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
            if (guess != null) return guess;
        }
        return "application/octet-stream";
    }

    public static String extOf(String name, String mime) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot > 0 && dot < name.length() - 1) return name.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        if (mime != null) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (ext != null) return ext;
            if (mime.contains("audio")) return "m4a";
            if (mime.contains("video")) return "mp4";
            if (mime.contains("image")) return "jpg";
        }
        return "bin";
    }

    public static File writeCache(Context c, String cid, String name, String mime, byte[] bytes) {
        String ext = extOf(name, mime);
        File dir = new File(c.getCacheDir(), "recv");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, cid + "." + ext);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(bytes);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static Bitmap decode(byte[] bytes, int maxSide) {
        if (bytes == null || bytes.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        int big = Math.max(bounds.outWidth, bounds.outHeight);
        while (big / sample > maxSide) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try {
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    public static Bitmap decodeFile(File file, int maxSide) {
        if (file == null || !file.exists()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        int big = Math.max(bounds.outWidth, bounds.outHeight);
        while (big / sample > maxSide) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** 保存到系统“下载/通聊”目录；Android 10+ 走 MediaStore，无需存储权限。 */
    public static boolean saveToDownloads(Context c, File file, String name, String mime) {
        if (c == null || file == null || !file.exists()) return false;
        String safeName = safeFileName(name, file, mime);
        String type = mime == null || mime.isEmpty() ? "application/octet-stream" : mime;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, type);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/通聊");
                Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) return false;
                try (InputStream in = new java.io.FileInputStream(file);
                     java.io.OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                    if (out == null) return false;
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return true;
            }

            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "通聊");
            if (!dir.exists() && !dir.mkdirs()) return false;
            File out = uniqueFile(dir, safeName);
            try (InputStream in = new java.io.FileInputStream(file);
                 java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            c.sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(out)));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String safeFileName(String name, File file, String mime) {
        String base = name == null ? "" : name.trim();
        if (base.isEmpty()) base = file.getName();
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (base.length() > 80) {
            int dot = base.lastIndexOf('.');
            String ext = dot > 0 ? base.substring(dot) : "";
            base = base.substring(0, Math.max(1, 80 - ext.length())) + ext;
        }
        if (!base.contains(".")) {
            String ext = extOf(base, mime);
            if (!"bin".equals(ext)) base += "." + ext;
        }
        return base;
    }

    private static File uniqueFile(File dir, String name) {
        File out = new File(dir, name);
        if (!out.exists()) return out;
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File candidate = new File(dir, stem + " (" + i + ")" + ext);
            if (!candidate.exists()) return candidate;
        }
        return new File(dir, System.currentTimeMillis() + ext);
    }

    public static void openFile(Context c, File file, String mime) {
        if (file == null || !file.exists()) {
            Ui.toast(c, "文件已失效");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(c, BuildConfig.APPLICATION_ID + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime == null || mime.isEmpty() ? "*/*" : mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(intent);
        } catch (Exception e) {
            try {
                Uri uri = FileProvider.getUriForFile(c, BuildConfig.APPLICATION_ID + ".fileprovider", file);
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType(mime == null || mime.isEmpty() ? "*/*" : mime);
                share.putExtra(Intent.EXTRA_STREAM, uri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                c.startActivity(Intent.createChooser(share, "打开文件"));
            } catch (Exception ex) {
                Ui.toast(c, "没有可打开该文件的应用");
            }
        }
    }

    public static String duration(int seconds) {
        return String.format(Locale.CHINA, "%d:%02d", seconds / 60, seconds % 60);
    }
}
