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
    private MediaPlayer mp, mp2;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Runnable fade;
    public Runnable onStopped;
    private int prevMusicVol = -1;
    private float gain;   // 目前這次播放的音量（0~1，播放器本身的音量，不是系統音量）
    private float pScale = 1, qScale = 1; // 走媒體聲道（耳機）的播放器：大小已經由媒體音量決定，播放器本身開到最大

    private void apply() {
        try { if (mp != null) mp.setVolume(Math.min(1f, gain * pScale), Math.min(1f, gain * pScale)); } catch (Exception ignored) {}
        try { if (mp2 != null) mp2.setVolume(Math.min(1f, gain * qScale), Math.min(1f, gain * qScale)); } catch (Exception ignored) {}
    }

    /** 音量鍵：每按一下約 ±2 dB，並停止溫和喚醒的漸強 */
    public void nudge(boolean up) {
        if (mp == null) return;
        if (fade != null) { h.removeCallbacks(fade); fade = null; }
        gain = Math.max(0.01f, Math.min(1f, up ? Math.max(gain, 0.01f) * 1.26f : gain * 0.79f));
        apply();
    }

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

    /** 建一個播放器：media = 走媒體聲道（三星等系統不會把它硬拉到喇叭），device = 指定輸出裝置 */
    private MediaPlayer make(File f, boolean media, AudioDeviceInfo device) throws Exception {
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(media ? AudioAttributes.USAGE_MEDIA : AudioAttributes.USAGE_ALARM)
                .setContentType(media ? AudioAttributes.CONTENT_TYPE_MUSIC : AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (device != null) p.setPreferredDevice(device);
            p.setDataSource(f.getPath());
            p.setLooping(true);
            p.prepare();
            return p;
        } catch (Exception e) { p.release(); throw e; }
    }

    /** 耳機走媒體音量：響鈴時把媒體音量設成這個鬧鐘的音量（滑桿拉到最大 = 媒體音量最大），停下來再還原 */
    private void raiseMusic(AudioManager am, double volume) {
        int musicMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int want = Math.max(1, (int) Math.round(musicMax * Math.max(0, Math.min(1, volume))));
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (want != cur) {
            if (prevMusicVol < 0) prevMusicVol = cur;
            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0); } catch (Exception ignored) {}
        }
    }

    /** 現在響鈴會不會從耳機出來（耳機走媒體音量，音量鍵要調媒體音量） */
    public static boolean usesHeadphone(Context c) {
        if (headphoneMode(c) == 2) return false;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (isHeadphone(d)) return true;
        return false;
    }

    public void start(String soundId, double volume, boolean fadeIn) {
        stop();
        File f = Store.soundFile(ctx, soundId);
        float target = (float) Math.max(0.001, Math.min(1, volume * volume)); // 依聽感換算
        // 有接耳機時：0 兩邊都響 → 喇叭一個（鬧鐘聲道）、耳機一個（媒體聲道），不靠系統分配
        //            1 只從耳機 → 媒體聲道指定耳機；2 只從喇叭 → 鬧鐘聲道指定內建喇叭
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        AudioDeviceInfo phone = null, speaker = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (phone == null && isHeadphone(d)) phone = d;
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) speaker = d;
        }
        int mode = headphoneMode(ctx);
        MediaPlayer p, p2 = null;
        try {
            if (phone == null) p = make(f, false, null);
            else if (mode == 1) { p = make(f, true, phone); raiseMusic(am, volume); }
            else if (mode == 2) p = make(f, false, speaker);
            else {
                p = make(f, false, speaker);
                try { p2 = make(f, true, phone); raiseMusic(am, volume); } catch (Exception e) { p2 = null; }
            }
        } catch (Exception e) {
            if (soundId != null && !soundId.startsWith("tone:classic")) { start("tone:classic", volume, fadeIn); }
            return;
        }
        mp = p; mp2 = p2;
        final MediaPlayer q = p2;
        pScale = phone != null && mode == 1 ? 1 / target : 1;
        qScale = 1 / target;
        gain = fadeIn ? 0.003f : target;
        apply();
        p.start();
        if (q != null) q.start();
        if (fadeIn) {
            final long t0 = SystemClock.elapsedRealtime();
            fade = new Runnable() {
                @Override public void run() {
                    if (mp != p) return;
                    double k = (SystemClock.elapsedRealtime() - t0) / 30000.0;
                    float v = (float) (0.003 + (target - 0.003) * Math.min(1, k));
                    gain = v;
                    apply();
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
            if (mp2 != null) { MediaPlayer q = mp2; mp2 = null; try { q.stop(); } catch (Exception ignored) {} q.release(); }
            if (onStopped != null) onStopped.run();
        }
        if (prevMusicVol >= 0) {
            try { ((AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_MUSIC, prevMusicVol, 0); } catch (Exception ignored) {}
            prevMusicVol = -1;
        }
    }
}
