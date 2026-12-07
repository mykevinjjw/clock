package com.clockalarm.app;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 全螢幕響鈴畫面：鎖定畫面上也會顯示並點亮螢幕；滑動關閉、貪睡 */
public class RingActivity extends Activity {
    static RingActivity current;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView txtTime;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            txtTime.setText(Sched.hm(System.currentTimeMillis()));
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        RingService s = RingService.current;
        if (s == null) { finish(); return; }
        current = this;
        Ui.ACCENT = Store.accent(this);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // 音量鍵：接耳機時調耳機（媒體音量），否則調鬧鐘音量
        setVolumeControlStream(AlarmPlayer.usesHeadphone(this) ? android.media.AudioManager.STREAM_MUSIC : android.media.AudioManager.STREAM_ALARM);

        FrameLayout root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Ui.mix(0xFF0B0D14, Ui.ACCENT, 0.32f), 0xFF07080C});
        bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        bg.setGradientCenter(0.5f, 0.38f);
        bg.setGradientRadius(getResources().getDisplayMetrics().heightPixels * 0.6f);
        root.setBackground(bg);

        LinearLayout col = Ui.col(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(col, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        // 鈴鐺與擴散的光圈
        FrameLayout pulse = new FrameLayout(this);
        int ps = Ui.dp(this, 240);
        LinearLayout.LayoutParams plp = Ui.lp(ps, ps);
        plp.topMargin = Ui.dp(this, 80);
        col.addView(pulse, plp);
        for (int i = 0; i < 3; i++) {
            View ring = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(Ui.dp(this, 2), Ui.ACCENT);
            ring.setBackground(g);
            ring.setAlpha(0);
            pulse.addView(ring, new FrameLayout.LayoutParams(ps, ps));
            ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder(ring,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.35f, 1.15f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.35f, 1.15f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0f));
            a.setDuration(2400);
            a.setStartDelay(i * 800L);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.start();
        }
        ImageView bell = new ImageView(this);
        bell.setImageResource(R.drawable.ic_app);
        int bs = Ui.dp(this, 96);
        pulse.addView(bell, new FrameLayout.LayoutParams(bs, bs, Gravity.CENTER));
        ObjectAnimator rot = ObjectAnimator.ofFloat(bell, View.ROTATION, -14f, 14f);
        rot.setDuration(250);
        rot.setRepeatMode(ValueAnimator.REVERSE);
        rot.setRepeatCount(ValueAnimator.INFINITE);
        rot.start();

        txtTime = Ui.light(this, Sched.hm(System.currentTimeMillis()), 84, Ui.TEXT);
        txtTime.setGravity(Gravity.CENTER);
        col.addView(txtTime, Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 0, 16, 0, 0));
        TextView lbl = Ui.text(this, s.label, 24, Ui.TEXT);
        lbl.setGravity(Gravity.CENTER);
        col.addView(lbl);

        View spacer = new View(this);
        col.addView(spacer, Ui.lp(1, 0, 1));

        SlideView slide = new SlideView(this);
        slide.onSlid = () -> RingService.send(this, RingService.ACTION_DISMISS);
        col.addView(slide, Ui.margins(this, Ui.lp(Ui.dp(this, 320), Ui.dp(this, 68)), 0, 0, 0, 18));

        if (s.canSnooze()) {
            int left = s.snoozeLeft();
            String t = s.isTimer ? "再 1 分鐘" : left == Integer.MAX_VALUE ? "貪睡 " + Store.snoozeMin(this) + " 分鐘" : "貪睡（剩 " + left + " 次）";
            TextView sn = Ui.button(this, t, 1, v -> RingService.send(this, RingService.ACTION_SNOOZE));
            sn.setBackground(Ui.ripple(Ui.round(this, 0x14FFFFFF, 30, 0x33FFFFFF)));
            col.addView(sn, Ui.margins(this, Ui.lp(Ui.dp(this, 220), Ui.WRAP), 0, 0, 0, 56));
        } else {
            col.addView(new View(this), Ui.lp(1, Ui.dp(this, 56)));
        }

        setContentView(root);
        // 一定要在 setContentView 之後才能取得（太早取在 Android 17 會當機）
        try {
            WindowInsetsController ic = root.getWindowInsetsController();
            if (ic == null) ic = getWindow().getInsetsController();
            if (ic != null) {
                ic.hide(WindowInsets.Type.systemBars());
                ic.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (Exception ignored) {}
        h.post(tick);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() { /* 不能用返回鍵關掉鬧鐘 */ }

    /** 音量鍵：直接調這次響鈴的音量（藍牙耳機的系統音量有時調不動，所以 App 自己也調） */
    @Override
    public boolean onKeyDown(int code, android.view.KeyEvent e) {
        if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            boolean up = code == android.view.KeyEvent.KEYCODE_VOLUME_UP;
            // 調系統音量（RingService 收到音量變化會跟著調鈴聲）；系統音量已經到頭沒變時，直接調鈴聲
            boolean changed = false;
            try {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                int st = getVolumeControlStream(), before = am.getStreamVolume(st);
                am.adjustStreamVolume(st, up ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                    android.media.AudioManager.FLAG_SHOW_UI);
                changed = am.getStreamVolume(st) != before;
            } catch (Exception ignored) {}
            RingService s = RingService.current;
            if (!changed && s != null) s.nudgeVolume(up);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (RingService.current == null) finish();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(tick);
        if (current == this) current = null;
        super.onDestroy();
    }
}
