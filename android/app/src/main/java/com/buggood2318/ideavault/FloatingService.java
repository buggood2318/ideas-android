package com.buggood2318.ideavault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 悬浮球 + 迷你面板：随手记、截屏发给电脑。
 * 截屏走无障碍服务（ShotAccessibilityService），不弹系统授权框。
 */
public class FloatingService extends Service {

    public static final String CHANNEL_ID = "iv_float";
    public static final int NOTIF_ID = 4711;
    public static FloatingWindowPlugin plugin;
    public static volatile boolean running = false;
    private static FloatingService instance;

    private WindowManager wm;
    private View bubble;
    private LinearLayout panel;
    private WindowManager.LayoutParams bp, pp;
    private boolean panelShown = false;
    private EditText etText, etReason;
    private Button bShot;
    private ImageView thumb;
    private String lastShot = null;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        createChannel();
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
        showBubble();
        running = true;
        instance = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "悬浮助手",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("保持悬浮球可用");
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setContentTitle("随身worker")
                .setContentText("悬浮球开着，随时记一笔")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    // ---------------- 悬浮球 ----------------
    private void showBubble() {
        if (bubble != null) return;
        TextView t = new TextView(this);
        t.setText("✳");
        t.setTextSize(24);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xE6C96442);
        t.setBackground(bg);
        t.setElevation(dp(6));

        bp = new WindowManager.LayoutParams(dp(56), dp(56),
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = dp(8);
        bp.y = dp(260);

        t.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY, downX, downY;
            private boolean moved;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = bp.x; startY = bp.y;
                        downX = (int) e.getRawX(); downY = (int) e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) e.getRawX() - downX;
                        int dy = (int) e.getRawY() - downY;
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                        bp.x = startX + dx;
                        bp.y = startY + dy;
                        try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) { }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel();
                        return true;
                }
                return false;
            }
        });

        bubble = t;
        try { wm.addView(bubble, bp); } catch (Exception e) {
            Toast.makeText(this, "悬浮窗被系统拒绝，请检查权限", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- 面板 ----------------
    private void togglePanel() {
        if (panelShown) { hidePanel(); return; }
        showPanel();
    }

    private void showPanel() {
        if (panel != null) {
            try { wm.removeView(panel); } catch (Exception ignored) { }
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF7FFFFFF);
        bg.setCornerRadius(dp(18));
        box.setBackground(bg);
        box.setElevation(dp(8));

        TextView title = new TextView(this);
        title.setText("随手记 · 发给电脑 Claude");
        title.setTextSize(14);
        title.setTextColor(0xFF333333);
        title.setPadding(0, 0, 0, dp(6));
        box.addView(title);

        etText = new EditText(this);
        etText.setHint("想到什么，写一句…");
        etText.setTextSize(15);
        etText.setMinLines(2);
        etText.setMaxLines(4);
        etText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        box.addView(etText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        etReason = new EditText(this);
        etReason.setHint("为什么要发 / 截屏（如：这是要学习的视频）");
        etReason.setTextSize(13);
        etReason.setSingleLine(true);
        box.addView(etReason, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        thumb = new ImageView(this);
        thumb.setVisibility(View.GONE);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(120), dp(80));
        tlp.topMargin = dp(6);
        box.addView(thumb, tlp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        bShot = new Button(this);
        bShot.setText("📷 截屏");
        bShot.setTextSize(13);
        bShot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doCapture(); }
        });
        row.addView(bShot, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button bSend = new Button(this);
        bSend.setText("发送");
        bSend.setTextSize(13);
        bSend.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSend(); }
        });
        row.addView(bSend, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button bClose = new Button(this);
        bClose.setText("×");
        bClose.setTextSize(15);
        bClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hidePanel(); }
        });
        row.addView(bClose, new LinearLayout.LayoutParams(dp(44),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(row);

        pp = new WindowManager.LayoutParams(dp(300), WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        pp.gravity = Gravity.TOP | Gravity.START;
        pp.x = dp(8);
        pp.y = Math.max(dp(8), bp.y - dp(320));
        // 面板要能输入：允许获得焦点并让键盘顶起来
        pp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;

        panel = box;
        try { wm.addView(panel, pp); panelShown = true; } catch (Exception e) {
            Toast.makeText(this, "打不开面板：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void hidePanel() {
        if (panel != null) {
            try { wm.removeView(panel); } catch (Exception ignored) { }
        }
        panel = null;
        panelShown = false;
    }

    private void doCapture() {
        if (!ShotAccessibilityService.isReady()) {
            Toast.makeText(this, "先去「设置 → 无障碍」打开「随身worker截屏」，一次就好", Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception ignored) { }
            return;
        }
        bShot.setText("截屏中…");
        bShot.setEnabled(false);
        // 关键：先把悬浮球和面板藏起来，否则它们会被截进画面（用户反馈：遮挡一大块）
        setFloatVisible(false);
        // 等系统重绘一帧再抓图
        ui.postDelayed(new Runnable() {
          @Override public void run() {
            new Thread(new Runnable() {
              @Override public void run() {
                final String b64 = ShotAccessibilityService.captureJpegBase64(1080, 78);
                ui.post(new Runnable() {
                    @Override public void run() {
                        setFloatVisible(true);
                        if (bShot != null) { bShot.setText("📷 截屏"); bShot.setEnabled(true); }
                        if (b64 == null) {
                            Toast.makeText(FloatingService.this, "截屏失败，再试一次", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        lastShot = b64;
                        try {
                            byte[] raw = Base64.decode(b64, Base64.NO_WRAP);
                            Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                            if (thumb != null && bm != null) {
                                thumb.setImageBitmap(bm);
                                thumb.setVisibility(View.VISIBLE);
                            }
                        } catch (Exception ignored) { }
                        Toast.makeText(FloatingService.this, "已截屏 ✓", Toast.LENGTH_SHORT).show();
                    }
                });
              }
            }).start();
          }
        }, 220);
    }

    /** 截屏时把悬浮窗整体藏起来，避免截到自己 */
    private void setFloatVisible(final boolean visible) {
        applyFloatVisible(visible);
    }

    /** 同一条路：面板截屏和插件调试截屏都用它，保证藏的是同一个球 */
    private void applyFloatVisible(final boolean visible) {
        ui.post(new Runnable() {
            @Override public void run() {
                int v = visible ? View.VISIBLE : View.GONE;
                try { if (bubble != null) bubble.setVisibility(v); } catch (Exception ignored) { }
                try { if (panel != null) panel.setVisibility(v); } catch (Exception ignored) { }
            }
        });
    }

    /** 给插件调试截屏用：悬浮服务没起来时什么也不做 */
    public static void setOverlayVisible(boolean visible) {
        FloatingService s = instance;
        if (s != null) s.applyFloatVisible(visible);
    }

    private void doSend() {
        String text = etText == null ? "" : etText.getText().toString().trim();
        String reason = etReason == null ? "" : etReason.getText().toString().trim();
        if (text.isEmpty() && lastShot == null) {
            Toast.makeText(this, "写点内容或先截个屏", Toast.LENGTH_SHORT).show();
            return;
        }
        // 先落盘：App 在后台时 WebView 可能收不到事件，回到前台再补发
        try {
            getSharedPreferences("iv_float", MODE_PRIVATE).edit()
                    .putString("pending_text", text)
                    .putString("pending_reason", reason)
                    .putString("pending_image", lastShot)
                    .putBoolean("has_pending", true)
                    .apply();
        } catch (Exception ignored) { }
        if (plugin != null) {
            plugin.emitSend(text, reason, lastShot);
        } else {
            Toast.makeText(this, "已暂存，打开「随身worker」后会发出去", Toast.LENGTH_LONG).show();
        }
        if (etText != null) etText.setText("");
        if (etReason != null) etReason.setText("");
        lastShot = null;
        if (thumb != null) { thumb.setVisibility(View.GONE); thumb.setImageBitmap(null); }
        hidePanel();
    }
}
