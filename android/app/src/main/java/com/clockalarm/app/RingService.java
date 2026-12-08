package com.clockalarm.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Toast;

import java.util.List;

/** 響鈴流程：前景服務播放鈴聲、震動、顯示全螢幕響鈴畫面；處理關閉與貪睡 */
public class RingService extends Service {
    static final String EXTRA_TIMER = "timer", EXTRA_ID = "id";
    static final String ACTION_DISMISS = "com.clockalarm.app.DISMISS", ACTION_SNOOZE = "com.clockalarm.app.SNOOZE";
    static final String CHANNEL = "ring";
    static final int NOTIF_ID = 42;

    /** 目前正在響的服務（同一個行程內給響鈴畫面使用） */
    static RingService current;
    /** 響鈴結束時通知主畫面更新 */
    static Runnable onChanged;

    boolean isTimer;
    Alarm alarm;
    String label;
    long started;
    private AlarmPlayer player;

    /** 響鈴畫面按音量鍵 */
    void nudgeVolume(boolean up) { if (player != null) player.nudge(up); }

    /** 響鈴中任何音量被調（音量鍵、音量條）就跟著調鈴聲本身：響鈴畫面沒在前面、或藍牙耳機的系統音量沒作用時也有效 */
    private android.content.BroadcastReceiver volWatch;

    private void watchVolume() {
        if (volWatch != null) return;
        final long from = android.os.SystemClock.elapsedRealtime() + 1500; // 開始響時 App 自己設的媒體音量也會發通知，略過
        volWatch = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int v = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1), pv = i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1);
                if (android.os.SystemClock.elapsedRealtime() < from) return;
                if (v < 0 || pv < 0 || v == pv) return;
                nudgeVolume(v > pv);
            }
        };
        try {
            registerReceiver(volWatch, new android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"), Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0);
        } catch (Exception e) { volWatch = null; }
    }

    private void unwatchVolume() {
        if (volWatch == null) return;
        try { unregisterReceiver(volWatch); } catch (Exception ignored) {}
        volWatch = null;
    }
    private Vibrator vib;
    private PowerManager.WakeLock wake;
    private int prevAlarmVol = -1;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            // 5 分鐘都沒反應：可以貪睡就自動貪睡，不能就繼續響
            if (System.currentTimeMillis() - started >= 5 * 60000 && canSnooze()) snooze(true);
            else h.postDelayed(this, 5000);
        }
    };

    public static void start(Context c, boolean timer, long id) {
        Intent i = new Intent(c, RingService.class).putExtra(EXTRA_TIMER, timer).putExtra(EXTRA_ID, id);
        c.startForegroundService(i);
    }

    public static void send(Context c, String action) {
        c.startService(new Intent(c, RingService.class).setAction(action));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_DISMISS.equals(action)) { if (current == this) dismiss(); else stopSelf(); return START_NOT_STICKY; }
        if (ACTION_SNOOZE.equals(action)) { if (current == this) snooze(false); else stopSelf(); return START_NOT_STICKY; }
        if (current == this) { goForeground(); return START_NOT_STICKY; } // 已經在響：不重複
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }

        isTimer = intent.getBooleanExtra(EXTRA_TIMER, false);
        if (!isTimer) {
            alarm = Store.find(Store.alarms(this), intent.getLongExtra(EXTRA_ID, 0));
            if (alarm == null) { goForeground(); stopSelf(); return START_NOT_STICKY; }
        }
        label = isTimer ? "計時結束" : alarm.displayLabel();
        started = System.currentTimeMillis();
        current = this;
        goForeground();

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "clock:ring");
        wake.acquire(30 * 60000L);

        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Store.maxVolume(this)) {
            prevAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
        }
        player = new AlarmPlayer(this);
        if (isTimer) player.start(Store.timerSound(this), 0.7, false);
        else player.start(alarm.sound, alarm.volume, alarm.fadeIn);
        watchVolume();

        if (Store.vibrate(this)) {
            vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 800, 600}, 0),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            }
        }

        // 螢幕亮著時也直接打開響鈴畫面（螢幕關著時由全螢幕通知打開）
        try { startActivity(ringIntent()); } catch (Exception ignored) {}
        h.postDelayed(watch, 5000);
        // 區網同步：響鈴期間接收其他裝置的關閉／貪睡，並每 2 秒廣播「我正在響」
        LanSync.acquire(this);
        LanSync.ringHandler = this::onRemote;
        ringId = LanSync.newId();
        h.post(beacon);
        if (onChanged != null) onChanged.run();
        return START_NOT_STICKY;
    }

    Intent ringIntent() {
        return new Intent(this, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
    }

    void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "響鈴", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setBypassDnd(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);

        PendingIntent full = PendingIntent.getActivity(this, 1, ringIntent(), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(label == null ? "鬧鐘" : label)
            .setContentText((started > 0 ? Sched.hm(started) : "") + "　點一下打開響鈴畫面，滑動關閉")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(full)
            .setFullScreenIntent(full, true);
        if (label != null && canSnooze()) {
            PendingIntent sn = PendingIntent.getService(this, 2, new Intent(this, RingService.class).setAction(ACTION_SNOOZE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, isTimer ? "再 1 分鐘" : "貪睡", sn).build());
        }
        Notification n = b.build();
        n.flags |= Notification.FLAG_INSISTENT;
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTIF_ID, n);
    }

    boolean canSnooze() {
        if (isTimer) return true;
        return alarm != null && (alarm.snoozeLimit < 0 || alarm.snoozeCount < alarm.snoozeLimit);
    }

    int snoozeLeft() {
        if (isTimer || alarm == null || alarm.snoozeLimit < 0) return Integer.MAX_VALUE;
        return Math.max(0, alarm.snoozeLimit - alarm.snoozeCount);
    }

    private boolean remote; // 這次動作是其他裝置傳來的（不要再廣播回去）
    private String ringId;
    private final Runnable beacon = new Runnable() {
        @Override public void run() {
            if (current != RingService.this || ringId == null) return;
            LanSync.send(RingService.this, "ring", Sched.hm(started), ringId, label, 1, 0);
            h.postDelayed(this, 2000);
        }
    };

    /** 區網上其他裝置送來關閉／貪睡：指名這次響鈴，或 "*"（對方同時間的鬧鐘被關掉） */
    void onRemote(LanSync.Msg m) {
        if (current != this) return;
        boolean mine = m.target.equals(ringId);
        if (!mine && !("*".equals(m.target) && !isTimer && LanSync.near(m.hm, Sched.hm(started), 2))) return;
        remote = true;
        try {
            if ("snooze".equals(m.type) && canSnooze()) snooze(false);
            else dismiss();
        } finally { remote = false; }
    }

    void dismiss() {
        if (!isTimer && !remote) LanSync.send(this, "dismiss", Sched.hm(started), "*", "", 30, 2000);
        if (!isTimer) {
            List<Alarm> list = Store.alarms(this);
            Alarm a = Store.find(list, alarm.id);
            if (a != null) {
                a.snoozeUntil = 0; a.snoozeCount = 0;
                if (!a.repeating()) a.enabled = false;
                Store.saveAlarms(this, list);
            }
            Sched.scheduleAlarms(this);
        }
        finishRinging();
        Toast.makeText(this, isTimer ? "計時結束" : remote ? "已由其他裝置關閉" : "早安！", Toast.LENGTH_SHORT).show();
    }

    void snooze(boolean auto) {
        if (!canSnooze()) return;
        if (isTimer) {
            long end = System.currentTimeMillis() + 60000;
            Store.prefs(this).edit().putLong("timerEnd", end).putLong("timerTotal", 60000).remove("timerRemain").commit();
            Sched.scheduleTimer(this, end);
            finishRinging();
            Toast.makeText(this, "再計時 1 分鐘", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!auto && !remote) LanSync.send(this, "snooze", Sched.hm(started), "*", "", 30, 2000);
        int min = Store.snoozeMin(this);
        List<Alarm> list = Store.alarms(this);
        Alarm a = Store.find(list, alarm.id);
        if (a != null) {
            a.snoozeCount++;
            a.snoozeUntil = (System.currentTimeMillis() / 1000) * 1000 + min * 60000L;
            Store.saveAlarms(this, list);
        }
        Sched.scheduleAlarms(this);
        finishRinging();
        Toast.makeText(this, (auto ? "沒有回應，" : "") + min + " 分鐘後再響", Toast.LENGTH_SHORT).show();
    }

    /** 先停聲音、關畫面，再恢復音量 */
    void finishRinging() {
        h.removeCallbacks(watch);
        endLan();
        unwatchVolume();
        if (player != null) player.stop();
        if (vib != null) vib.cancel();
        RingActivity ra = RingActivity.current;
        if (ra != null) ra.finishAndRemoveTask();
        if (prevAlarmVol >= 0) {
            ((AudioManager) getSystemService(AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_ALARM, prevAlarmVol, 0);
            prevAlarmVol = -1;
        }
        if (wake != null && wake.isHeld()) wake.release();
        current = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        if (onChanged != null) onChanged.run();
    }

    private void endLan() {
        h.removeCallbacks(beacon);
        if (ringId == null) return;
        LanSync.send(this, "stopped", Sched.hm(started), ringId, "", 3, 700);
        ringId = null;
        LanSync.ringHandler = null;
        LanSync.release();
    }

    @Override
    public void onDestroy() {
        if (current == this) {
            h.removeCallbacks(watch);
            endLan();
            unwatchVolume();
            if (player != null) player.stop();
            if (vib != null) vib.cancel();
            if (wake != null && wake.isHeld()) wake.release();
            current = null;
        }
        super.onDestroy();
    }
}
