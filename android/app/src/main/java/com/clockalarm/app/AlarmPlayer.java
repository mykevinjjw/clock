package com.clockalarm.app;

import android.content.Context;
import android.media.AudioAttributes;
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

    public AlarmPlayer(Context c) { ctx = c.getApplicationContext(); }

    public boolean playing() { return mp != null; }

    public void start(String soundId, double volume, boolean fadeIn) {
        stop();
        File f = Store.soundFile(ctx, soundId);
        float target = (float) Math.max(0, Math.min(1, volume * volume)); // 依聽感換算
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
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
    }
}
