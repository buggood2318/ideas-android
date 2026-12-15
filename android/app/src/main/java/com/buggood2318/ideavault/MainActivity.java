package com.buggood2318.ideavault;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // 必须先注册插件，再交给 BridgeActivity 初始化
        registerPlugin(SherpaAsrPlugin.class);
        registerPlugin(FloatingWindowPlugin.class);
        registerPlugin(AppUpdaterPlugin.class);
        registerPlugin(FileBoxPlugin.class);
        registerPlugin(ShareTargetPlugin.class);
        registerPlugin(LaunchActionPlugin.class);
        registerPlugin(ProjectModePlugin.class);
        super.onCreate(savedInstanceState);

        consumeIntent(getIntent());

        // Android 13+：前台服务通知需要用户允许（不允许也能用，只是看不到通知）
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
        }
    }

    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumeIntent(intent);
    }

    /** 把分享/快捷动作交给插件，然后清掉 intent 里的数据，避免重建 Activity 时重复触发 */
    private void consumeIntent(Intent intent) {
        if (intent == null) return;
        ShareTargetPlugin.handleIntent(this, intent);
        LaunchActionPlugin.handleIntent(this, intent);
        intent.setAction(Intent.ACTION_MAIN);
        intent.removeExtra(Intent.EXTRA_TEXT);
        intent.removeExtra(Intent.EXTRA_HTML_TEXT);
        intent.removeExtra(Intent.EXTRA_STREAM);
        intent.removeExtra(Intent.EXTRA_SUBJECT);
        intent.removeExtra(Intent.EXTRA_TITLE);
        intent.removeExtra(LaunchActionPlugin.EXTRA_ACTION);
        intent.removeExtra(LaunchActionPlugin.EXTRA_PROJECT_SUPERVISOR);
        intent.removeExtra(LaunchActionPlugin.EXTRA_PROJECT_TASK);
    }
}
