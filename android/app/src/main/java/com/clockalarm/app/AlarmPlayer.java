package com.clockalarm.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;

/** 播放鈴聲（內建或匯入的音樂），走「鬧鐘」音量；音量固定為鬧鐘設定值，可選擇溫和喚醒 */
public final class AlarmPlayer {
    private final Context ctx;
    private MediaPlayer mp;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Runnable fade;
    public Runnable onStopped;
    private int prevMusicVol = -1;

    /** 有接耳機時鈴聲從哪裡出來：0 耳機和喇叭都響、1 只從耳機、2 只從喇叭 */
    public static int headphoneMode(Context c) { return Store.prefs(c).getInt("headphoneMode", 0); }

    static boolean isHeadphone(AudioDeviceInfo d) {
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
                return true;
            default:
                return false;
        }
    }

    public AlarmPlayer(Context c) { ctx = c.getApplicationContext(); }

    public boolean playing() { return mp != null; }

    public void start(String soundId, double volume, boolean fadeIn) {
        stop();
        File f = Store.soundFile(ctx, soundId);
        float target = (float) Math.max(0, Math.min(1, volume * volume)); // 依聽感換算
        MediaPlayer p = new MediaPlayer();
        // 有接耳機時：只從耳機 → 走媒體音量並指定耳機（鬧鐘音量系統會強制喇叭也響）；只從喇叭 → 指定內建喇叭
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        AudioDeviceInfo phone = null, speaker = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (phone == null && isHeadphone(d)) phone = d;
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) speaker = d;
        }
        int mode = headphoneMode(ctx);
        boolean phonesOnly = phone != null && mode == 1;
        AudioDeviceInfo prefer = phone == null ? null : mode == 1 ? phone : mode == 2 ? speaker : null;
        try {
            p.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(phonesOnly ? AudioAttributes.USAGE_MEDIA : AudioAttributes.USAGE_ALARM)
                .setContentType(phonesOnly ? AudioAttributes.CONTENT_TYPE_MUSIC : AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (prefer != null) p.setPreferredDevice(prefer);
            if (phonesOnly) {
                // 媒體音量至少跟鬧鐘音量一樣大（比例），停下來再還原
                int alarmMax = am.getStreamMaxVolume(AudioManager.STREAM_ALARM), musicMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int want = Math.round((float) am.getStreamVolume(AudioManager.STREAM_ALARM) / Math.max(1, alarmMax) * musicMax);
                int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                if (want > cur) {
                    if (prevMusicVol < 0) prevMusicVol = cur;
                    try { am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0); } catch (Exception ignored) {}
                }
            }
            p.setDataSource(f.getPath());
            p.setLooping(true);
            p.prepare();
        } catch (Exception e) {
            p.release();
            if (soundId != null && !soundId.startsWith("tone:classic")) { start("tone:classic", volume, fadeIn); }
            return;
        }
        mp = p;
        p.setVolume(fadeIn ? 0.003f : target, fadeIn ? 0.003f : target);
        p.start();
        if (fadeIn) {
            final long t0 = SystemClock.elapsedRealtime();
            fade = new Runnable() {
                @Override public void run() {
                    if (mp != p) return;
                    double k = (SystemClock.elapsedRealtime() - t0) / 30000.0;
                    float v = (float) (0.003 + (target - 0.003) * Math.min(1, k));
                    p.setVolume(v, v);
                    if (k < 1) h.postDelayed(this, 250);
                }
            };
            h.postDelayed(fade, 250);
        }
    }

    public void stop() {
        if (fade != null) { h.removeCallbacks(fade); fade = null; }
        if (mp != null) {
            MediaPlayer p = mp;
            mp = null;
            try { p.stop(); } catch (Exception ignored) {}
            p.release();
            if (onStopped != null) onStopped.run();
        }
        if (prevMusicVol >= 0) {
            try { ((AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_MUSIC, prevMusicVol, 0); } catch (Exception ignored) {}
            prevMusicVol = -1;
        }
    }
}
