package com.buggood2318.ideavault;

import android.Manifest;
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
        super.onCreate(savedInstanceState);

        // Android 13+：前台服务通知需要用户允许（不允许也能用，只是看不到通知）
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
        }
    }
}
