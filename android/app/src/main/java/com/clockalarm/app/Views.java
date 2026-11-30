package com.clockalarm.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.Calendar;

/** 自繪元件：指針時鐘、計時器圓環 */
final class Views {
    private Views() {}

    static final class ClockFace extends View {
        private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG),
            hand = new Paint(Paint.ANTI_ALIAS_FLAG), sec = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);

        ClockFace(Context c) {
            super(c);
            face.setColor(Ui.CARD);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(Ui.dp(c, 2));
            glow.setColor(Ui.alpha(Ui.ACCENT, 0.45f));
            tick.setStrokeCap(Paint.Cap.ROUND);
            hand.setColor(Ui.TEXT);
            hand.setStrokeCap(Paint.Cap.ROUND);
            sec.setColor(Ui.ACCENT);
            sec.setStrokeCap(Paint.Cap.ROUND);
            sec.setStrokeWidth(Ui.dp(c, 1.6f));
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()), cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2 - Ui.dp(getContext(), 2);
            c.drawCircle(cx, cy, r, face);
            c.drawCircle(cx, cy, r, glow);
            for (int i = 0; i < 60; i++) {
                boolean big = i % 5 == 0;
                tick.setColor(big ? Ui.TEXT : Ui.TRACK);
                tick.setStrokeWidth(Ui.dp(getContext(), big ? 2.4f : 1.2f));
                double a = i * Math.PI / 30;
                float r1 = r * (big ? 0.80f : 0.86f), r2 = r * 0.91f;
                c.drawLine(cx + (float) Math.sin(a) * r1, cy - (float) Math.cos(a) * r1, cx + (float) Math.sin(a) * r2, cy - (float) Math.cos(a) * r2, tick);
            }
            Calendar n = Calendar.getInstance();
            double secs = n.get(Calendar.SECOND) + n.get(Calendar.MILLISECOND) / 1000.0;
            double mins = n.get(Calendar.MINUTE) + secs / 60, hrs = n.get(Calendar.HOUR) + mins / 60;
            line(c, cx, cy, hrs * Math.PI / 6, r * 0.48f, 5);
            line(c, cx, cy, mins * Math.PI / 30, r * 0.7f, 3.4f);
            double a = secs * Math.PI / 30;
            c.drawLine(cx - (float) Math.sin(a) * r * 0.16f, cy + (float) Math.cos(a) * r * 0.16f, cx + (float) Math.sin(a) * r * 0.78f, cy - (float) Math.cos(a) * r * 0.78f, sec);
            c.drawCircle(cx, cy, Ui.dp(getContext(), 4), sec);
        }

        void line(Canvas c, float cx, float cy, double a, float len, float w) {
            hand.setStrokeWidth(Ui.dp(getContext(), w));
            c.drawLine(cx, cy, cx + (float) Math.sin(a) * len, cy - (float) Math.cos(a) * len, hand);
        }
    }

    static final class Arc extends View {
        float progress = 1; // 剩餘比例
        private final Paint bgp = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);

        Arc(Context c) {
            super(c);
            for (Paint p : new Paint[]{bgp, fg}) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dp(c, 10)); p.setStrokeCap(Paint.Cap.ROUND); }
            bgp.setColor(Ui.CARD_HOVER);
            fg.setColor(Ui.ACCENT);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = Ui.dp(getContext(), 10), s = Math.min(getWidth(), getHeight());
            RectF r = new RectF(w, w, s - w, s - w);
            r.offset((getWidth() - s) / 2f, (getHeight() - s) / 2f);
            c.drawOval(r, bgp);
            if (progress > 0.001f) c.drawArc(r, -90, 360 * Math.min(1, progress), false, fg);
        }
    }
}
