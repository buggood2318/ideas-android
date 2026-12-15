package com.buggood2318.ideavault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.util.Base64;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * 项目模式后台通知：前台服务，每 30 秒看一次 ideas-data/proj_outbox/*.json，
 * 主管回复到达就弹一条高优先级通知（点它打开对应主管对话）。
 */
public class ProjectNotifyService extends Service {
    public static volatile boolean running = false;

    private static final String PREFS = "proj_mode";
    private static final String CH_REPLY = "proj_reply";
    private static final String CH_SERVICE = "proj_service";
    private static final int ID_SERVICE = 7300;
    private static final int POLL_MS = 30000;

    private Thread worker;
    private SharedPreferences sp;
    private long since;
    private final Set<String> notified = new HashSet<>();
    private int seq = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        ensureChannels(this);
    }

    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel reply = new NotificationChannel(CH_REPLY, "主管回复", NotificationManager.IMPORTANCE_HIGH);
        reply.setDescription("项目模式：主管回复到达");
        reply.enableVibration(true);
        reply.setShowBadge(true);
        NotificationChannel svc = new NotificationChannel(CH_SERVICE, "项目模式后台", NotificationManager.IMPORTANCE_LOW);
        svc.setDescription("项目模式后台通知常驻");
        nm.createNotificationChannel(reply);
        nm.createNotificationChannel(svc);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        since = sp.getLong("since", System.currentTimeMillis());
        notified.clear();
        String saved = sp.getString("notified", "");
        if (saved != null && saved.length() > 0) {
            for (String s : saved.split(",")) {
                if (s.length() > 0) notified.add(s);
            }
        }
        startForeground(ID_SERVICE, buildServiceNotification());
        if (!running) {
            running = true;
            worker = new Thread(new Runnable() {
                @Override public void run() { loop(); }
            }, "proj-notify");
            worker.setDaemon(true);
            worker.start();
        }
        return START_STICKY;
    }

    private Notification buildServiceNotification() {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CH_SERVICE)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("随身worker · 项目模式")
                .setContentText("后台运行中，主管回复会通知你")
                .setContentIntent(pi)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void loop() {
        try { Thread.sleep(1200); } catch (InterruptedException e) { return; }
        while (running) {
            try { poll(); } catch (Exception ignored) {}
            try { Thread.sleep(POLL_MS); } catch (InterruptedException e) { break; }
        }
        running = false;
    }

    private String[] config() {
        String owner = sp.getString("owner", "");
        String repo = sp.getString("repo", "");
        String branch = sp.getString("branch", "main");
        String token = sp.getString("token", "");
        if (owner.isEmpty() || repo.isEmpty() || token.isEmpty()) {
            try {
                InputStream is = getAssets().open("public/preconf.json");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                JSONObject p = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                JSONObject cfg = p.optJSONObject("cfg");
                if (cfg != null) {
                    if (owner.isEmpty()) owner = cfg.optString("owner", "");
                    if (repo.isEmpty()) repo = cfg.optString("repo", "");
                    if (branch.isEmpty()) branch = cfg.optString("branch", "main");
                    if (token.isEmpty()) token = cfg.optString("token", "");
                }
            } catch (Exception ignored) {}
        }
        return new String[]{owner, repo, branch, token};
    }

    private String get(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("User-Agent", "SuiShenWorker-Android");
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (is == null) { c.disconnect(); return ""; }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        c.disconnect();
        if (code >= 400) return "";
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private void poll() {
        String[] c = config();
        String owner = c[0], repo = c[1], branch = c[2], token = c[3];
        if (owner.isEmpty() || repo.isEmpty() || token.isEmpty()) return;
        String base = "https://api.github.com/repos/" + owner + "/" + repo + "/contents/";
        String listTxt;
        try { listTxt = get(base + "proj_outbox?ref=" + branch, token); }
        catch (Exception e) { return; }
        if (listTxt.isEmpty()) return;
        JSONArray arr;
        try { arr = new JSONArray(listTxt); } catch (Exception e) { return; }
        boolean dirty = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject f = arr.optJSONObject(i);
            if (f == null) continue;
            String name = f.optString("name", "");
            if (!name.endsWith(".json")) continue;
            String id = name.substring(0, name.length() - 5);
            if (notified.contains(id)) continue;
            String txt;
            try {
                txt = get(base + "proj_outbox/" + URLEncoder.encode(name, "UTF-8") + "?ref=" + branch, token);
            } catch (Exception e) { continue; }
            if (txt.isEmpty()) continue;
            JSONObject d;
            try { d = new JSONObject(txt); } catch (Exception e) { continue; }
            String content = d.optString("content", "");
            String json;
            try {
                byte[] raw = Base64.decode(content.replace("\n", ""), Base64.DEFAULT);
                json = new String(raw, StandardCharsets.UTF_8);
            } catch (Exception e) { continue; }
            JSONObject o;
            try { o = new JSONObject(json); } catch (Exception e) { continue; }
            String status = o.optString("status", "");
            if ("done".equals(status)) {
                long ts = o.optLong("ts", 0);
                if (ts > 0 && ts < since) { notified.add(id); dirty = true; continue; }
                String sup = o.optString("supervisor", "主管");
                String reply = o.optString("reply", "");
                if (!reply.isEmpty()) notifyReply(sup, reply, id);
                notified.add(id);
                dirty = true;
            } else if ("failed".equals(status)) {
                long ts = o.optLong("ts", 0);
                if (ts > 0 && ts < since) { notified.add(id); dirty = true; continue; }
                String sup = o.optString("supervisor", "主管");
                notifyReply(sup, "处理失败：" + o.optString("error", "未知错误"), id);
                notified.add(id);
                dirty = true;
            }
        }
        if (dirty) {
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (String s : notified) {
                if (count > 0) sb.append(",");
                sb.append(s);
                count++;
                if (count >= 300) break;
            }
            sp.edit().putString("notified", sb.toString()).apply();
        }
    }

    private void notifyReply(String sup, String reply, String taskId) {
        ensureChannels(this);
        String prev = reply.replace("\n", " ").trim();
        if (prev.length() > 90) prev = prev.substring(0, 90) + "…";
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra(LaunchActionPlugin.EXTRA_PROJECT_SUPERVISOR, sup);
        i.putExtra(LaunchActionPlugin.EXTRA_PROJECT_TASK, taskId);
        PendingIntent pi = PendingIntent.getActivity(this,
                (int) (System.currentTimeMillis() & 0x7fffffff), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new NotificationCompat.Builder(this, CH_REPLY)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(sup + " 回复了")
                .setContentText(prev)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(reply))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(8000 + (seq++ % 500), n);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
