package com.buggood2318.ideavault;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * 项目模式：保存 GitHub 配置并启停主管回复的安卓后台通知服务。
 */
@CapacitorPlugin(name = "ProjectMode")
public class ProjectModePlugin extends Plugin {

    @PluginMethod
    public void start(PluginCall call) {
        SharedPreferences sp = getContext().getSharedPreferences("proj_mode", Context.MODE_PRIVATE);
        String sinceStr = call.getString("since", "0");
        long since = 0;
        try { since = Long.parseLong(sinceStr); } catch (Exception ignored) {}
        SharedPreferences.Editor ed = sp.edit()
                .putString("owner", call.getString("owner", ""))
                .putString("repo", call.getString("repo", ""))
                .putString("branch", call.getString("branch", "main"))
                .putString("token", call.getString("token", ""));
        if (since > 0) ed.putLong("since", since);
        ed.apply();
        Intent i = new Intent(getContext(), ProjectNotifyService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            getContext().startForegroundService(i);
        } else {
            getContext().startService(i);
        }
        JSObject r = new JSObject();
        r.put("ok", true);
        call.resolve(r);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getContext().stopService(new Intent(getContext(), ProjectNotifyService.class));
        JSObject r = new JSObject();
        r.put("ok", true);
        call.resolve(r);
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject r = new JSObject();
        r.put("running", ProjectNotifyService.running);
        call.resolve(r);
    }
}
