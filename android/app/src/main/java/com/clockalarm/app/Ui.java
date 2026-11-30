package com.clockalarm.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 介面小工具：顏色、圓角背景、文字、按鈕（全部用程式產生，不需要版面檔） */
public final class Ui {
    public static final int BG = 0xFF0B0D14, CARD = 0xFF161A26, CARD_HOVER = 0xFF1E2434, LINE = 0xFF262C3C,
        TEXT = 0xFFE8ECF4, MUTED = 0xFF8A93A6, DANGER = 0xFFFF5C5C, WARN = 0xFFFFB547, INPUT = 0xFF10131C, TRACK = 0xFF2A3042;
    public static final int[] SWATCHES = {0xFF4F9CFF, 0xFF8B7CFF, 0xFFFF6FA8, 0xFFFF8A4C, 0xFF3DD68C, 0xFF2EC5D3};
    public static int ACCENT = 0xFF4F9CFF;

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(Context c, int color, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, null);
    }

    public static int alpha(int color, float a) { return (color & 0x00FFFFFF) | (Math.round(a * 255) << 24); }

    public static int mix(int a, int b, float t) {
        return Color.rgb(
            Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
            Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
            Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    public static TextView light(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return t;
    }

    public static TextView bold(Context c, String s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** kind: 0 = 主要（主題色），1 = 次要（外框），2 = 危險（紅框） */
    public static TextView button(Context c, String s, int kind, View.OnClickListener l) {
        TextView b = text(c, s, 15, kind == 0 ? Color.WHITE : kind == 2 ? DANGER : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(c, 20), dp(c, 12), dp(c, 20), dp(c, 12));
        int bg = kind == 0 ? ACCENT : CARD;
        int st = kind == 0 ? 0 : kind == 2 ? alpha(DANGER, 0.6f) : LINE;
        b.setBackground(ripple(round(c, bg, 14, st)));
        b.setOnClickListener(l);
        return b;
    }

    public static TextView chip(Context c, String s, boolean on, View.OnClickListener l) {
        TextView b = text(c, s, 13, on ? Color.WHITE : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        b.setBackground(ripple(round(c, on ? ACCENT : CARD_HOVER, 16, on ? 0 : LINE)));
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    public static TextView tag(Context c, String s, boolean warn) {
        TextView t = text(c, s, 11, warn ? WARN : MUTED);
        t.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2));
        t.setBackground(round(c, warn ? alpha(WARN, 0.12f) : CARD_HOVER, 10, 0));
        return t;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    public static LinearLayout.LayoutParams margins(Context c, LinearLayout.LayoutParams p, float l, float t, float r, float b) {
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    public static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    public static View sep(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(MATCH, Math.max(1, dp(c, 1))));
        return v;
    }

    public static TextView section(Context c, String s) {
        TextView t = bold(c, s, 13, MUTED);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(c, 4), dp(c, 22), 0, dp(c, 8));
        return t;
    }
}
