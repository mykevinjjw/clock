package com.clockalarm.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 區網同步的背景服務：開啟「區網同步」時常駐，收到其他裝置「正在響」就跳出通知，
 * 通知上可以直接遠端「關閉」或「貪睡」。對方停止（或 8 秒沒訊號）就收起通知。
 */
public class LanService extends Service {
    static final String CH_RUN = "lan", CH_REMOTE = "remote";
    static final int NOTIF_RUN = 51;
    static final String ACTION_REMOTE = "com.clockalarm.app.LAN_REMOTE";

    static final class Item { String key, target, hm; int notifId; long seen; }
    private final Map<String, Item> items = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean started;
    private final Runnable sweep = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            for (Iterator<Item> it = items.values().iterator(); it.hasNext(); ) {
                Item i = it.next();
                if (now - i.seen > 8000) { cancel(i.notifId); it.remove(); }
            }
            if (!items.isEmpty()) h.postDelayed(this, 2000);
        }
    };

    /** 依設定啟動或停止 */
    static void sync(Context c) {
        Intent i = new Intent(c, LanService.class);
        if (LanSync.enabled(c)) {
            try { c.startForegroundService(i); } catch (Exception ignored) {}
        } else c.stopService(i);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!started) {
            goForeground();
            if (!LanSync.enabled(this)) { stopSelf(); return START_NOT_STICKY; }
            LanSync.acquire(this);
            LanSync.remoteHandler = this::onMsg;
            started = true;
        }
        if (intent != null && ACTION_REMOTE.equals(intent.getAction())) {
            String type = intent.getStringExtra("type"), key = intent.getStringExtra("key");
            Item i = items.remove(key);
            if (i != null) {
                LanSync.send(this, type, i.hm, i.target, "", 4, 500);
                cancel(i.notifId);
            }
        }
        return START_STICKY;
    }

    void onMsg(LanSync.Msg m) {
        String key = m.dev + ":" + m.target;
        Item i = items.get(key);
        if ("stopped".equals(m.type)) {
            if (i != null) { cancel(i.notifId); items.remove(key); }
            return;
        }
        if (i != null) { i.seen = System.currentTimeMillis(); return; }
        i = new Item();
        i.key = key; i.target = m.target; i.hm = m.hm; i.seen = System.currentTimeMillis();
        i.notifId = 1000 + (key.hashCode() & 0xFFFF);
        items.put(key, i);
        show(i, m);
        h.removeCallbacks(sweep);
        h.postDelayed(sweep, 2000);
    }

    void show(Item i, LanSync.Msg m) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH_REMOTE, "其他裝置正在響", NotificationManager.IMPORTANCE_HIGH);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
        String who = m.name.isEmpty() ? "其他裝置" : m.name;
        Notification n = new Notification.Builder(this, CH_REMOTE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("「" + who + "」正在響")
            .setContentText(m.hm + "  " + (m.label.isEmpty() ? "鬧鐘" : m.label))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "關閉", action(i, "dismiss", 1)).build())
            .addAction(new Notification.Action.Builder(null, "貪睡", action(i, "snooze", 2)).build())
            .build();
        nm.notify(i.notifId, n);
    }

    PendingIntent action(Item i, String type, int slot) {
        Intent x = new Intent(this, LanService.class).setAction(ACTION_REMOTE).putExtra("type", type).putExtra("key", i.key);
        return PendingIntent.getService(this, i.notifId * 4 + slot, x, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    void cancel(int id) { getSystemService(NotificationManager.class).cancel(id); }

    void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH_RUN, "區網同步", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH_RUN)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("區網同步中")
            .setContentText("其他裝置響鈴時可以從這裡關掉")
            .setContentIntent(open)
            .setOngoing(true)
            .build();
        startForeground(NOTIF_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(sweep);
        for (Item i : items.values()) cancel(i.notifId);
        items.clear();
        if (started) {
            if (LanSync.remoteHandler != null) LanSync.remoteHandler = null;
            LanSync.release();
        }
        super.onDestroy();
    }
}
