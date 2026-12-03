package com.buggood2318.ideavault;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * 浮窗桥：权限检查、服务启停、把悬浮面板的内容回传给网页。
 */
@CapacitorPlugin(name = "FloatingWindow")
public class FloatingWindowPlugin extends Plugin {

    @Override
    public void load() {
        FloatingService.plugin = this;
    }

    private boolean canDraw() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return Settings.canDrawOverlays(getContext());
    }

    @PluginMethod
    public void canOverlay(PluginCall call) {
        JSObject r = new JSObject();
        r.put("allowed", canDraw());
        call.resolve(r);
    }

    @PluginMethod
    public void requestOverlay(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getContext().getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            JSObject r = new JSObject();
            r.put("ok", true);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("打不开悬浮窗设置：" + e.getMessage());
        }
    }

    @PluginMethod
    public void canCapture(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ready", ShotAccessibilityService.isReady());
        call.resolve(r);
    }

    @PluginMethod
    public void openAccessibility(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            JSObject r = new JSObject();
            r.put("ok", true);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("打不开无障碍设置：" + e.getMessage());
        }
    }

    @PluginMethod
    public void show(PluginCall call) {
        if (!canDraw()) {
            call.reject("还没给悬浮窗权限");
            return;
        }
        // 没有无障碍也能用悬浮球（只是截不了屏），不拦着
        Intent svc = new Intent(getContext(), FloatingService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getContext().startForegroundService(svc);
            } else {
                getContext().startService(svc);
            }
            JSObject r = new JSObject();
            r.put("ok", true);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("悬浮窗启动失败：" + e.getMessage());
        }
    }

    @PluginMethod
    public void hide(PluginCall call) {
        try {
            getContext().stopService(new Intent(getContext(), FloatingService.class));
        } catch (Exception ignored) { }
        JSObject r = new JSObject();
        r.put("ok", true);
        call.resolve(r);
    }

    /** 悬浮面板点「发送」时由 FloatingService 调用，把内容交给网页去上传 */
    void emitSend(String text, String reason, String imageB64) {
        JSObject o = new JSObject();
        o.put("text", text == null ? "" : text);
        o.put("reason", reason == null ? "" : reason);
        if (imageB64 != null) o.put("image", imageB64);
        notifyListeners("send", o);
    }

    /** 取走浮窗暂存的内容（App 回到前台时调用），没有就返回空 */
    @PluginMethod
    public void consumePending(PluginCall call) {
        JSObject r = new JSObject();
        try {
            android.content.SharedPreferences sp =
                    getContext().getSharedPreferences("iv_float", android.content.Context.MODE_PRIVATE);
            boolean has = sp.getBoolean("has_pending", false);
            r.put("has", has);
            if (has) {
                r.put("text", sp.getString("pending_text", ""));
                r.put("reason", sp.getString("pending_reason", ""));
                String img = sp.getString("pending_image", null);
                if (img != null) r.put("image", img);
                sp.edit().putBoolean("has_pending", false).apply();
            }
        } catch (Exception e) {
            r.put("has", false);
        }
        call.resolve(r);
    }

    /** 手动截一张（调试用）；正常从悬浮面板截 */
    @PluginMethod
    public void captureOnce(final PluginCall call) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 和面板截屏走同一条路：先藏球，等一帧，再抓，最后放回来
                FloatingService.setOverlayVisible(false);
                try {
                    Thread.sleep(250);
                } catch (InterruptedException ignored) { }
                String b64 = ShotAccessibilityService.captureJpegBase64(1080, 78);
                FloatingService.setOverlayVisible(true);
                JSObject r = new JSObject();
                r.put("ok", b64 != null);
                if (b64 != null) {
                    r.put("image", b64);
                    r.put("bytes", Base64.decode(b64, Base64.NO_WRAP).length);
                }
                call.resolve(r);
            }
        }).start();
    }
}
