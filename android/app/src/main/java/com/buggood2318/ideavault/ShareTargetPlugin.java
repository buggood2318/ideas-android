package com.buggood2318.ideavault;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * 接收系统「分享」进来的文字 / 图片。
 *
 * 其他 App 点分享 → 选随身worker：
 *   - 文字/链接：原样带回前端，弹「收到分享」让用户选择存速记或发电脑
 *   - 图片：读成 base64（上限 8MB），前端可预览、存档或发电脑
 *
 * 冷启动时 intent 在 onCreate 里处理；App 已开着时在 onNewIntent 里处理。
 */
@CapacitorPlugin(name = "ShareTarget")
public class ShareTargetPlugin extends Plugin {

    private static final int MAX_IMAGE_BYTES = 8 * 1024 * 1024;
    private static ShareTargetPlugin instance = null;
    private static JSObject pending = null;

    @Override
    public void load() {
        instance = this;
    }

    private static synchronized void setPending(JSObject data) {
        pending = data;
        if (instance != null) {
            instance.notifyListeners("shareReceived", data, true);
        }
    }

    @PluginMethod
    public void getPending(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("has", pending != null);
        if (pending != null) ret.put("data", pending);
        call.resolve(ret);
    }

    @PluginMethod
    public void clear(PluginCall call) {
        pending = null;
        call.resolve();
    }

    /** 由 MainActivity 调用（onCreate / onNewIntent） */
    public static void handleIntent(Context ctx, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action)) return;
        String type = intent.getType();
        JSObject d = new JSObject();
        d.put("source", "share");

        if (type != null && type.startsWith("image/")) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri == null) return;
            byte[] bytes = readUri(ctx, uri, MAX_IMAGE_BYTES);
            if (bytes == null) {
                d.put("text", "（分享的图片太大，没有读取）");
                d.put("title", "图片分享");
            } else {
                d.put("imageBase64", Base64.encodeToString(bytes, Base64.NO_WRAP));
                d.put("mime", type);
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (text != null && text.length() > 0) d.put("text", text);
                String name = displayName(ctx, uri);
                if (name != null) d.put("name", name);
            }
        } else {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text == null) text = intent.getStringExtra(Intent.EXTRA_HTML_TEXT);
            if (text == null) text = intent.getStringExtra(Intent.EXTRA_TITLE);
            if (text == null) return;
            // 有些 App 只给 HTML，简单去标签
            if (text.indexOf('<') >= 0 && text.indexOf('>') > text.indexOf('<')) {
                text = text.replaceAll("<[^>]+>", " ").replace("&amp;", "&")
                        .replace("&lt;", "<").replace("&gt;", ">").trim();
            }
            String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
            d.put("text", text);
            if (title != null && title.length() > 0) d.put("title", title);
        }

        if (d.has("text") || d.has("imageBase64")) setPending(d);
    }

    private static byte[] readUri(Context ctx, Uri uri, int max) {
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n, total = 0;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > max) return null;
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static String displayName(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }
}
