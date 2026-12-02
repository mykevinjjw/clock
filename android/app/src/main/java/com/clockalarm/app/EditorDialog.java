package com.clockalarm.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.view.ContextThemeWrapper;
import android.widget.TimePicker;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.List;

/** 新增／編輯鬧鐘：全螢幕頁面，上方固定「取消／儲存」，內容分成幾張卡片可捲動 */
final class EditorDialog {
    private EditorDialog() {}

    static void show(MainActivity m, Alarm a, boolean isNew) {
        Dialog d = new Dialog(m, android.R.style.Theme_Material_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = Ui.col(m);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });

        // ---- 上方列 ----
        LinearLayout top = Ui.row(m);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(m, 8), Ui.dp(m, 6), Ui.dp(m, 12), Ui.dp(m, 6));
        TextView cancel = Ui.text(m, "取消", 16, Ui.MUTED);
        cancel.setPadding(Ui.dp(m, 14), Ui.dp(m, 12), Ui.dp(m, 14), Ui.dp(m, 12));
        cancel.setBackground(Ui.ripple(Ui.round(m, Color.TRANSPARENT, 12, 0)));
        cancel.setOnClickListener(v -> d.dismiss());
        top.addView(cancel);
        TextView title = Ui.bold(m, isNew ? "新增鬧鐘" : "編輯鬧鐘", 18, Ui.TEXT);
        title.setGravity(Gravity.CENTER);
        top.addView(title, Ui.lp(0, Ui.WRAP, 1));
        TextView save = Ui.bold(m, "儲存", 16, Color.WHITE);
        save.setPadding(Ui.dp(m, 20), Ui.dp(m, 9), Ui.dp(m, 20), Ui.dp(m, 9));
        save.setBackground(Ui.ripple(Ui.round(m, Ui.ACCENT, 20, 0)));
        top.addView(save);
        root.addView(top, Ui.lp(Ui.MATCH, Ui.WRAP));

        ScrollView sv = new ScrollView(m);
        LinearLayout col = Ui.col(m);
        col.setPadding(Ui.dp(m, 16), Ui.dp(m, 4), Ui.dp(m, 16), Ui.dp(m, 28));
        sv.addView(col);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        // ---- 時間 ----
        LinearLayout cTime = card(m, col, 0);
        // Android 系統的時鐘錶盤：先點小時、再點分鐘；上方數字也可以直接點來切換
        TimePicker tp = new TimePicker(new ContextThemeWrapper(m, R.style.PickerTheme));
        tp.setIs24HourView(true);
        tp.setHour(a.hour);
        tp.setMinute(a.minute);
        tp.setBackgroundColor(Color.TRANSPARENT);
        cTime.addView(tp, Ui.lp(Ui.MATCH, Ui.WRAP));
        // 滾輪：上下滑動選時間（和錶盤二選一，記住上次用哪個）
        TimePicker tw = new TimePicker(new ContextThemeWrapper(m, R.style.WheelTheme));
        tw.setIs24HourView(true);
        tw.setHour(a.hour);
        tw.setMinute(a.minute);
        tw.setBackgroundColor(Color.TRANSPARENT);
        cTime.addView(tw, Ui.lp(Ui.MATCH, Ui.WRAP));
        final boolean[] syncing = {false};
        tw.setOnTimeChangedListener((p, h, mi) -> {
            if (syncing[0]) return;
            // 同步到錶盤；錶盤的監聽會更新「幾小時後響」
            syncing[0] = true; tp.setHour(h); tp.setMinute(mi); syncing[0] = false;
        });
        final TextView[] modeChip = new TextView[1];
        Runnable applyMode = () -> {
            boolean wheel = Store.prefs(m).getBoolean("timeWheel", true);
            // 切換前把目前看得到的時間抄到另一個（不靠監聽同步）
            TimePicker from = tw.getVisibility() == View.VISIBLE ? tw : tp, to = from == tw ? tp : tw;
            from.clearFocus();
            syncing[0] = true; to.setHour(from.getHour()); to.setMinute(from.getMinute()); syncing[0] = false;
            tw.setVisibility(wheel ? View.VISIBLE : View.GONE);
            tp.setVisibility(wheel ? View.GONE : View.VISIBLE);
            if (modeChip[0] != null) modeChip[0].setText(wheel ? "改用錶盤" : "改用滾輪");
        };
        modeChip[0] = Ui.chip(m, "", false, v -> {
            Store.prefs(m).edit().putBoolean("timeWheel", !Store.prefs(m).getBoolean("timeWheel", true)).apply();
            applyMode.run();
        });
        LinearLayout modeRow = new LinearLayout(m);
        modeRow.setGravity(Gravity.CENTER);
        modeRow.addView(modeChip[0]);
        applyMode.run();
        TextView until = Ui.text(m, "", 13, Ui.MUTED);
        until.setGravity(Gravity.CENTER);
        cTime.addView(until, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
        cTime.addView(modeRow, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 8, 0, 0));

        // ---- 標籤 ----
        LinearLayout cLabel = card(m, col, 12);
        cLabel.addView(head(m, "標籤"));
        EditText et = new EditText(m);
        et.setText(a.label);
        et.setHint("例如：起床、上班");
        et.setHintTextColor(Ui.MUTED);
        et.setTextColor(Ui.TEXT);
        et.setTextSize(16);
        et.setSingleLine(true);
        et.setBackground(Ui.round(m, Ui.INPUT, 12, Ui.LINE));
        et.setPadding(Ui.dp(m, 14), Ui.dp(m, 11), Ui.dp(m, 14), Ui.dp(m, 11));
        cLabel.addView(et, Ui.lp(Ui.MATCH, Ui.WRAP));

        // ---- 重複 ----
        LinearLayout cRep = card(m, col, 12);
        LinearLayout rh = Ui.row(m);
        rh.addView(head(m, "重複"), Ui.lp(0, Ui.WRAP, 1));
        TextView repTxt = Ui.text(m, "", 13, Ui.ACCENT);
        rh.addView(repTxt);
        cRep.addView(rh, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout days = Ui.row(m);
        TextView[] dv = new TextView[7];
        final int[] mask = {a.days};
        final Runnable[] refreshTime = new Runnable[1];
        Runnable paintDays = () -> {
            for (int i = 0; i < 7; i++) {
                boolean on = (mask[0] & (1 << i)) != 0;
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(on ? Ui.ACCENT : Ui.INPUT);
                if (!on) g.setStroke(Ui.dp(m, 1), Ui.LINE);
                dv[i].setBackground(g);
                dv[i].setTextColor(on ? Color.WHITE : Ui.TEXT);
            }
            Alarm t = new Alarm();
            t.days = mask[0];
            repTxt.setText(Sched.daysText(t));
            if (refreshTime[0] != null) refreshTime[0].run();
        };
        int sz = Ui.dp(m, 38);
        for (int i = 0; i < 7; i++) {
            final int k = i;
            TextView t = Ui.text(m, Sched.DAY_NAMES[i], 14, Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> { mask[0] ^= 1 << k; paintDays.run(); });
            dv[i] = t;
            FrameLayout cell = new FrameLayout(m);
            cell.addView(t, new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
            days.addView(cell, Ui.lp(0, Ui.dp(m, 42), 1));
        }
        cRep.addView(days, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout presets = Ui.row(m);
        String[] pn = {"一次", "平日", "週末", "每天"};
        int[] pv = {0, 0x3E, 0x41, 0x7F};
        for (int i = 0; i < 4; i++) {
            final int v = pv[i];
            TextView c = Ui.chip(m, pn[i], false, x -> { mask[0] = v; paintDays.run(); });
            presets.addView(c, Ui.margins(m, Ui.lp(0, Ui.WRAP, 1), i == 0 ? 0 : 4, 0, i == 3 ? 0 : 4, 0));
        }
        cRep.addView(presets, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 12, 0, 0));

        // ---- 鈴聲與音量 ----
        LinearLayout cSound = card(m, col, 12);
        cSound.addView(head(m, "鈴聲"));
        LinearLayout sr = Ui.row(m);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        List<String> ids = m.soundIds();
        int si = ids.indexOf(a.sound);
        if (si < 0) { si = ids.indexOf("tone:classic"); }
        final String[] sound = {ids.get(si)};
        final double[] vol = {a.volume};
        TextView play = m.playButton();
        Spinner sp = m.spinner(m.soundNames(ids), si, i -> { sound[0] = ids.get(i); if (m.preview.playing()) { m.stopPreview(); m.togglePreview(play, sound[0], vol[0]); } });
        sr.addView(sp, Ui.lp(0, Ui.WRAP, 1));
        play.setOnClickListener(v -> m.togglePreview(play, sound[0], vol[0]));
        sr.addView(play, Ui.margins(m, Ui.lp(Ui.dp(m, 48), Ui.dp(m, 48)), 10, 0, 0, 0));
        cSound.addView(sr, Ui.lp(Ui.MATCH, Ui.WRAP));

        LinearLayout vh = Ui.row(m);
        vh.addView(head(m, "音量"), Ui.lp(0, Ui.WRAP, 1));
        TextView vt = Ui.bold(m, "", 14, Ui.TEXT);
        vh.addView(vt);
        cSound.addView(vh, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 18, 0, 0));
        SeekBar sb = new SeekBar(m);
        sb.setMax(19); // 5% ~ 100%，每格 5%
        sb.setProgress((int) Math.round(a.volume * 20) - 1);
        sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        vt.setText((sb.getProgress() + 1) * 5 + "%");
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { vol[0] = (p + 1) / 20.0; vt.setText((p + 1) * 5 + "%"); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { m.stopPreview(); m.togglePreview(play, sound[0], vol[0]); }
        });
        cSound.addView(sb, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 6));
        TextView vn = Ui.text(m, "放開滑桿會試聽", 12, Ui.MUTED);
        vn.setPadding(Ui.dp(m, 2), 0, 0, 0);
        cSound.addView(vn);

        // ---- 貪睡與其他選項 ----
        LinearLayout cOpt = card(m, col, 12);
        cOpt.addView(head(m, "貪睡"));
        int[] lim = {-1, 3, 1, 0};
        String[] ln = {"不限次數", "最多 3 次", "最多 1 次", "不允許貪睡"};
        int li = 0;
        for (int i = 0; i < lim.length; i++) if (lim[i] == a.snoozeLimit) li = i;
        final int[] limit = {lim[li]};
        cOpt.addView(m.spinner(java.util.Arrays.asList(ln), li, i -> limit[0] = lim[i]), Ui.lp(Ui.MATCH, Ui.WRAP));

        CheckBox fade = check(m, "溫和喚醒", "30 秒內從小聲逐漸變大");
        fade.setChecked(a.fadeIn);
        cOpt.addView(fade, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 14, 0, 0));

        // 跳過下一次（只有重複的鬧鐘）
        CheckBox skip = null;
        Long plain = Sched.plainNext(a, System.currentTimeMillis());
        if (!isNew && a.repeating() && plain != null) {
            skip = check(m, "跳過下一次（" + Sched.when(plain, System.currentTimeMillis()) + "）", "只跳過一次，之後照常響");
            skip.setChecked(a.skipDate.equals(Sched.dateKey(plain)));
            cOpt.addView(skip, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        }
        final CheckBox skipBox = skip;
        final String skipKey = plain == null ? "" : Sched.dateKey(plain);

        // ---- 刪除 ----
        if (!isNew) {
            col.addView(Ui.button(m, "刪除鬧鐘", 2, v -> new AlertDialog.Builder(m, R.style.DialogTheme)
                .setMessage("刪除這個鬧鐘？")
                .setPositiveButton("刪除", (x, w) -> {
                    List<Alarm> list = Store.alarms(m);
                    list.removeIf(y -> y.id == a.id);
                    Store.saveAlarms(m, list);
                    Sched.scheduleAlarms(m);
                    d.dismiss();
                    m.renderAlarms();
                    m.toast("已刪除");
                })
                .setNegativeButton("取消", null).show()), Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 20, 0, 0));
        }

        // 「幾小時幾分後響」
        refreshTime[0] = () -> {
            Alarm t = new Alarm();
            TimePicker shown = tw.getVisibility() == View.VISIBLE ? tw : tp;
            t.hour = shown.getHour(); t.minute = shown.getMinute(); t.days = mask[0];
            long now = System.currentTimeMillis();
            Long n = Sched.plainNext(t, now);
            until.setText(n == null ? "" : Sched.until(n, now) + "後響");
        };
        tp.setOnTimeChangedListener((p, h, mi) -> {
            if (!syncing[0]) { syncing[0] = true; tw.setHour(h); tw.setMinute(mi); syncing[0] = false; }
            refreshTime[0].run();
        });
        paintDays.run();

        save.setOnClickListener(v -> {
            // 以畫面上看得到的那個為準；先讓滾輪結束輸入（手動打字的數字要失去焦點才會生效）
            TimePicker shown = tw.getVisibility() == View.VISIBLE ? tw : tp;
            shown.clearFocus();
            a.hour = shown.getHour(); a.minute = shown.getMinute();
            a.label = et.getText().toString().trim();
            a.days = mask[0];
            a.sound = sound[0];
            a.volume = vol[0];
            a.snoozeLimit = limit[0];
            a.fadeIn = fade.isChecked();
            a.enabled = true;
            a.snoozeUntil = 0; a.snoozeCount = 0;
            if (!a.repeating()) a.skipDate = "";
            else if (skipBox != null) a.skipDate = skipBox.isChecked() ? skipKey : "";
            Store.put(m, a);
            Sched.scheduleAlarms(m);
            d.dismiss();
            m.renderAlarms();
            long now = System.currentTimeMillis();
            Long t = Sched.next(a, now);
            if (t != null) m.toast("鬧鐘將在 " + Sched.until(t, now) + " 後響");
        });

        d.setContentView(root);
        d.setOnDismissListener(x -> m.stopPreview());
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Ui.BG));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            w.setDecorFitsSystemWindows(false);
            w.setWindowAnimations(android.R.style.Animation_Activity);
        }
        d.show();
    }

    /** 一張圓角卡片，直接加到 parent 裡 */
    static LinearLayout card(MainActivity m, LinearLayout parent, int topDp) {
        LinearLayout c = Ui.col(m);
        c.setPadding(Ui.dp(m, 16), Ui.dp(m, 14), Ui.dp(m, 16), Ui.dp(m, 16));
        c.setBackground(Ui.round(m, Ui.CARD, 20, Ui.LINE));
        parent.addView(c, Ui.margins(m, Ui.lp(Ui.MATCH, Ui.WRAP), 0, topDp, 0, 0));
        return c;
    }

    static TextView head(MainActivity m, String s) {
        TextView t = Ui.bold(m, s, 14, Ui.TEXT);
        t.setPadding(Ui.dp(m, 2), 0, 0, Ui.dp(m, 10));
        return t;
    }

    static CheckBox check(MainActivity m, String title, String desc) {
        CheckBox c = new CheckBox(m);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(title + "\n" + desc);
        sb.setSpan(new android.text.style.ForegroundColorSpan(Ui.MUTED), title.length(), sb.length(), 0);
        sb.setSpan(new android.text.style.RelativeSizeSpan(0.82f), title.length(), sb.length(), 0);
        c.setText(sb);
        c.setTextColor(Ui.TEXT);
        c.setTextSize(15);
        c.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        c.setPadding(Ui.dp(m, 6), Ui.dp(m, 6), 0, Ui.dp(m, 6));
        return c;
    }
}
