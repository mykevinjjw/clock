package com.clockalarm.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** 滑動關閉：把圓形把手拖到最右邊才會關閉，沒拉到底放開就彈回去 */
public class SlideView extends View {
    public Runnable onSlid;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
        knob = new Paint(Paint.ANTI_ALIAS_FLAG), arrow = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float x;          // 把手左側位置（相對於最左邊，0 ~ max）
    private float grab = -1;  // 拖曳時手指與把手的距離
    private boolean done;
    private ValueAnimator back, blink;
    private float textAlpha = 1;
    private final int pad;

    public SlideView(Context c) {
        super(c);
        pad = Ui.dp(c, 5);
        track.setColor(0x1FFFFFFF);
        fill.setColor(Ui.alpha(Ui.ACCENT, 0.35f));
        knob.setColor(Ui.ACCENT);
        arrow.setColor(0xFFFFFFFF);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeWidth(Ui.dp(c, 3));
        arrow.setStrokeCap(Paint.Cap.ROUND);
        arrow.setStrokeJoin(Paint.Join.ROUND);
        label.setColor(0xFFE8ECF4);
        label.setTextSize(Ui.dp(c, 17));
        label.setTextAlign(Paint.Align.CENTER);
        blink = ValueAnimator.ofFloat(1f, 0.35f);
        blink.setDuration(1100);
        blink.setRepeatMode(ValueAnimator.REVERSE);
        blink.setRepeatCount(ValueAnimator.INFINITE);
        blink.addUpdateListener(a -> { textAlpha = (float) a.getAnimatedValue(); invalidate(); });
        blink.start();
    }

    @Override protected void onDetachedFromWindow() { blink.cancel(); if (back != null) back.cancel(); super.onDetachedFromWindow(); }

    float knobSize() { return getHeight() - 2 * pad; }
    float max() { return getWidth() - 2 * pad - knobSize(); }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth(), k = knobSize(), r = h / 2;
        c.drawRoundRect(new RectF(0, 0, w, h), r, r, track);
        c.drawRoundRect(new RectF(0, 0, pad * 2 + x + k, h), r, r, fill);
        if (x < max() * 0.05f) {
            label.setAlpha(Math.round(textAlpha * 255));
            Paint.FontMetrics fm = label.getFontMetrics();
            c.drawText("滑動關閉  ›››", w / 2 + k / 3, h / 2 - (fm.ascent + fm.descent) / 2, label);
        }
        float cx = pad + x + k / 2, cy = h / 2;
        c.drawCircle(cx, cy, k / 2, knob);
        float s = k * 0.14f;
        Path p = new Path();
        p.moveTo(cx - s * 0.6f, cy - s * 1.3f);
        p.lineTo(cx + s * 0.8f, cy);
        p.lineTo(cx - s * 0.6f, cy + s * 1.3f);
        c.drawPath(p, arrow);
    }

    void setPos(float v) {
        x = Math.max(0, Math.min(max(), v));
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (done) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float kx = pad + x;
                if (e.getX() < kx - pad * 2 || e.getX() > kx + knobSize() + pad * 2) return false; // 只能抓把手
                if (back != null) back.cancel();
                grab = e.getX() - x;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (grab >= 0) setPos(e.getX() - grab);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (grab < 0) return true;
                grab = -1;
                release();
                return true;
        }
        return super.onTouchEvent(e);
    }

    /** 放開：拉到底就關閉，沒拉到底就彈回去 */
    void release() {
        if (x >= max() - Ui.dp(getContext(), 8)) {
            done = true;
            setPos(max());
            if (onSlid != null) onSlid.run();
            return;
        }
        back = ValueAnimator.ofFloat(x, 0);
        back.setDuration(220);
        back.setInterpolator(new DecelerateInterpolator());
        back.addUpdateListener(a -> setPos((float) a.getAnimatedValue()));
        back.start();
    }
}
