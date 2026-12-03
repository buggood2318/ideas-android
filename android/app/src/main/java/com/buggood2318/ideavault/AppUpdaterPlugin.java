package com.buggood2318.ideavault;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * App 内更新：查 GitHub 发布（含草稿）→ 下载 APK → 拉起系统安装。
 * 令牌由网页从本机配置里传进来，只用来访问自己的仓库。
 */
@CapacitorPlugin(name = "AppUpdater")
public class AppUpdaterPlugin extends Plugin {

    private static final String UA = "IdeaVaultUpdater";
    // 同一次更新只允许一个下载，避免两路同时写同一个文件
    private static volatile boolean downloading = false;

    private String versionName() {
        try {
            PackageInfo pi = getContext().getPackageManager()
                    .getPackageInfo(getContext().getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    @PluginMethod
    public void current(PluginCall call) {
        JSObject r = new JSObject();
        r.put("version", versionName());
        r.put("package", getContext().getPackageName());
        call.resolve(r);
    }

    /** 查最新发布（草稿也算），返回版本号与 APK 下载地址 */
    @PluginMethod
    public void check(PluginCall call) {
        final String repo = call.getString("repo", "buggood2318/ideas-android");
        final String token = call.getString("token", "");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL u = new URL("https://api.github.com/repos/" + repo + "/releases?per_page=20");
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", UA);
                    if (token != null && !token.isEmpty()) {
                        c.setRequestProperty("Authorization", "Bearer " + token);
                    }
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(20000);
                    int code = c.getResponseCode();
                    if (code != 200) {
                        call.reject("GitHub 返回 " + code);
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    InputStream in = c.getInputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
                    in.close();
                    JSONArray arr = new JSONArray(sb.toString());
                    JSONObject best = null;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject rel = arr.getJSONObject(i);
                        if (best == null || rel.optString("created_at").compareTo(best.optString("created_at")) > 0) {
                            best = rel;
                        }
                    }
                    if (best == null) {
                        call.reject("没有找到发布版本");
                        return;
                    }
                    JSONArray assets = best.optJSONArray("assets");
                    JSONObject apk = null;
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.getJSONObject(i);
                            if (a.optString("name").endsWith(".apk")) { apk = a; break; }
                        }
                    }
                    if (apk == null) {
                        call.reject("这个版本里没有 APK");
                        return;
                    }
                    JSObject r = new JSObject();
                    r.put("current", versionName());
                    r.put("latest", best.optString("tag_name", "").replaceFirst("^v", ""));
                    r.put("tag", best.optString("tag_name", ""));
                    r.put("url", apk.optString("url", ""));
                    r.put("size", apk.optLong("size", 0));
                    r.put("name", apk.optString("name", "update.apk"));
                    r.put("published", best.optString("created_at", ""));
                    call.resolve(r);
                } catch (Exception e) {
                    call.reject("检查更新失败：" + e.getMessage());
                }
            }
        }).start();
    }

    /** 下载并拉起安装器；进度通过 progress 事件回传 */
    @PluginMethod
    public void download(final PluginCall call) {
        final String url = call.getString("url", "");
        final String token = call.getString("token", "");
        final String fileName = call.getString("name", "update.apk");
        if (url == null || url.isEmpty()) {
            call.reject("缺少下载地址");
            return;
        }
        if (downloading) {
            call.reject("正在下载更新，请稍等");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getContext().getPackageManager().canRequestPackageInstalls()) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getContext().getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
            } catch (Exception ignored) { }
            call.reject("请先允许「安装未知应用」，回来再点一次下载");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                downloading = true;
                try {
                    URL u = new URL(url);
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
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
                    File dir = new File(getContext().getCacheDir(), "update");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, fileName.endsWith(".apk") ? fileName : fileName + ".apk");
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
                    install(out);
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

    private void install(File apk) throws Exception {
        Uri uri = FileProvider.getUriForFile(getContext(),
                getContext().getPackageName() + ".fileprovider", apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        getContext().startActivity(i);
    }
}
