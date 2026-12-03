package com.buggood2318.ideavault;

import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 文件收件箱：把电脑发布到私有仓库 Release 的成品下载到手机，并打开。
 * 保存位置：App 外部目录 files/（随时可删），同时复制一份到系统「下载/随身worker」。
 */
@CapacitorPlugin(name = "FileBox")
public class FileBoxPlugin extends Plugin {

    private static final String UA = "IdeaVaultFileBox";
    private static volatile boolean downloading = false;

    @PluginMethod
    public void download(final PluginCall call) {
        final String url = call.getString("url", "");
        String name = call.getString("name", "file.bin");
        final String mime = call.getString("mime", "application/octet-stream");
        final String token = call.getString("token", "");
        if (url == null || url.isEmpty()) {
            call.reject("缺少下载地址");
            return;
        }
        if (downloading) {
            call.reject("正在下载另一个文件，请稍等");
            return;
        }
        // 文件名消毒：只保留普通字符，防止路径穿越
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        final String safeName = name;

        new Thread(new Runnable() {
            @Override
            public void run() {
                downloading = true;
                try {
                    File dir = new File(getContext().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "files");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, safeName);
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setRequestProperty("Accept", "application/octet-stream");
                    c.setRequestProperty("User-Agent", UA);
                    if (token != null && !token.isEmpty()) {
                        c.setRequestProperty("Authorization", "Bearer " + token);
                    }
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(60000);
                    int code = c.getResponseCode();
                    if (code != 200) {
                        call.reject("下载失败 HTTP " + code);
                        return;
                    }
                    long total = c.getContentLengthLong();
                    InputStream in = c.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    long done = 0;
                    int n, last = -1;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != last) {
                            last = pct;
                            JSObject p = new JSObject();
                            p.put("percent", pct);
                            p.put("done", done);
                            p.put("total", total);
                            notifyListeners("progress", p);
                        }
                    }
                    fos.close();
                    in.close();

                    // 再放一份到系统下载目录，方便在其他 App 里找到
                    try { copyToDownloads(out, safeName, mime); } catch (Exception ignored) { }

                    open(out, mime);
                    JSObject r = new JSObject();
                    r.put("ok", true);
                    r.put("path", out.getAbsolutePath());
                    call.resolve(r);
                } catch (Exception e) {
                    call.reject("下载失败：" + e.getMessage());
                } finally {
                    downloading = false;
                }
            }
        }).start();
    }

    private void copyToDownloads(File src, String name, String mime) throws Exception {
        if (Build.VERSION.SDK_INT < 29) return;
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/随身worker");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContext().getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) return;
        OutputStream os = getContext().getContentResolver().openOutputStream(uri);
        InputStream is = new java.io.FileInputStream(src);
        byte[] buf = new byte[65536];
        int n;
        while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        is.close();
        os.close();
        v.clear();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContext().getContentResolver().update(uri, v, null, null);
    }

    private void open(File file, String mime) {
        try {
            Uri uri = FileProvider.getUriForFile(getContext(),
                    getContext().getPackageName() + ".fileprovider", file);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mime);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getContext().startActivity(i);
        } catch (Exception ignored) { }
    }
}
