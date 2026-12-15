package com.buggood2318.ideavault;

import android.content.Context;
import android.content.Intent;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * 桌面小组件 / 快捷设置磁贴 / 图标长按菜单传进来的「打开后做什么」。
 *
 * 支持的动作：
 *   voice  打开后直接开始语音输入
 *   note   打开后聚焦输入框，直接写
 *   chat   打开对话
 */
@CapacitorPlugin(name = "LaunchAction")
public class LaunchActionPlugin extends Plugin {

    public static final String EXTRA_ACTION = "iv_action";
    public static final String ACTION_VOICE = "com.buggood2318.ideavault.ACTION_VOICE";
    public static final String ACTION_NOTE = "com.buggood2318.ideavault.ACTION_NOTE";
    public static final String ACTION_CHAT = "com.buggood2318.ideavault.ACTION_CHAT";
    public static final String EXTRA_PROJECT_SUPERVISOR = "iv_proj_supervisor";
    public static final String EXTRA_PROJECT_TASK = "iv_proj_task";

    private static LaunchActionPlugin instance = null;
    private static String pending = null;
    private static String pendingProjectSup = null;
    private static String pendingProjectTask = null;

    @Override
    public void load() {
        instance = this;
    }

    private static synchronized void setPending(String action) {
        pending = action;
        if (instance != null) {
            JSObject d = new JSObject();
            d.put("action", action);
            instance.notifyListeners("launchAction", d, true);
        }
    }

    @PluginMethod
    public void getPending(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("action", pending);
        call.resolve(ret);
    }

    @PluginMethod
    public void clear(PluginCall call) {
        pending = null;
        call.resolve();
    }

    private static synchronized void setPendingProject(String sup, String task) {
        pendingProjectSup = sup;
        pendingProjectTask = task;
        if (instance != null) {
            JSObject d = new JSObject();
            d.put("supervisor", sup);
            d.put("task", task == null ? "" : task);
            instance.notifyListeners("projectTap", d, true);
        }
    }

    @PluginMethod
    public void getPendingProject(PluginCall call) {
        JSObject r = new JSObject();
        r.put("supervisor", pendingProjectSup);
        r.put("task", pendingProjectTask);
        call.resolve(r);
    }

    @PluginMethod
    public void clearProject(PluginCall call) {
        pendingProjectSup = null;
        pendingProjectTask = null;
        call.resolve();
    }

    /** 由 MainActivity 调用（onCreate / onNewIntent） */
    public static void handleIntent(Context ctx, Intent intent) {
        if (intent == null) return;
        String ps = intent.getStringExtra(EXTRA_PROJECT_SUPERVISOR);
        if (ps != null && ps.length() > 0) {
            setPendingProject(ps, intent.getStringExtra(EXTRA_PROJECT_TASK));
        }
        String action = intent.getStringExtra(EXTRA_ACTION);
        if (action == null) {
            String a = intent.getAction();
            if (ACTION_VOICE.equals(a)) action = "voice";
            else if (ACTION_NOTE.equals(a)) action = "note";
            else if (ACTION_CHAT.equals(a)) action = "chat";
        }
        if (action != null && action.length() > 0) setPending(action);
    }
}
