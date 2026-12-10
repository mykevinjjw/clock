package com.clockalarm.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 主畫面：鬧鐘、計時器、碼錶三個分頁 */
public class MainActivity extends Activity {
    static final int REQ_IMPORT = 7;
    final Handler h = new Handler(Looper.getMainLooper());
    AlarmPlayer preview; // 必須在 onCreate 建立（欄位初始化時還沒有 Context）
    TextView previewBtn;

    FrameLayout content;
    View pageAlarm, pageTimer, pageSw, pageSet;
    TextView btnGear;
    TextView[] tabs = new TextView[3];
    int tab = 0;

    // 鬧鐘分頁
    Views.ClockFace clockFace;
    TextView txtNow, txtDate, txtNext;
    LinearLayout listAlarms, warnBox, musicList;

    // 計時器分頁
    LinearLayout timerIdle, timerRun;
    NumberPicker tH, tM, tS;
    Views.Arc arc;
    TextView txtRemain, txtEnd, btnPause;

    // 碼錶分頁
    TextView txtSw, btnSwLeft, btnSwRight;
    LinearLayout swLaps;

    final Runnable loop = new Runnable() {
        @Override public void run() {
            tick();
            h.postDelayed(this, tab == 2 && swRunning() ? 40 : 200);
        }
    };

    // =====================================================================
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        preview = new AlarmPlayer(this);
        Ui.ACCENT = Store.accent(this);
        new Thread(() -> Tones.ensureAll(getApplicationContext())).start();
        LanService.sync(this);
        tab = Store.prefs(this).getInt("tab", 0);
        build();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        Sched.scheduleAlarms(this);
        // 第一次打開時直接詢問一次背景執行
        if (!backgroundAllowed() && !Store.prefs(this).getBoolean("askedBg", false)) {
            Store.prefs(this).edit().putBoolean("askedBg", true).apply();
            askBackground();
        }
        handleTest(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleTest(intent);
    }

    /** 測試用（只在可除錯版本有效）：adb shell am start -n com.clockalarm.app/.MainActivity --es test next_minute */
    void handleTest(Intent i) {
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0 || i == null) return;
        String t = i.getStringExtra("test");
        if (t == null) return;
        i.removeExtra("test");
        if (t.equals("next_minute")) {
            Alarm a = Alarm.createNew();
            long when = System.currentTimeMillis() + 60000;
            a.hour = Integer.parseInt(new SimpleDateFormat("HH", Locale.US).format(new Date(when)));
            a.minute = Integer.parseInt(new SimpleDateFormat("mm", Locale.US).format(new Date(when)));
            a.label = "測試鬧鐘";
            a.sound = "tone:classic";
            a.volume = 0.3;
            Store.put(this, a);
            Sched.scheduleAlarms(this);
            renderAlarms();
        } else if (t.equals("timer")) {
            startTimer(5000);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        RingService.onChanged = () -> runOnUiThread(this::refreshAll);
        refreshAll();
        showCrash();
        if (pendingInstall != null && getPackageManager().canRequestPackageInstalls()) {
            Updater.Release r = pendingInstall; pendingInstall = null; installUpdate(r);
        } else autoCheckUpdate();
        h.removeCallbacks(loop);
        h.post(loop);
    }

    @Override
    protected void onPause() {
        h.removeCallbacks(loop);
        stopPreview();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (RingService.onChanged != null) RingService.onChanged = null;
        super.onDestroy();
    }

    /** 上次當機的錯誤訊息：顯示出來讓使用者複製回報 */
    void showCrash() {
        File f = App.crashFile(this);
        if (!f.exists()) return;
        String text;
        try { text = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"); } catch (Exception e) { text = String.valueOf(e); }
        f.delete();
        final String msg = text;
        TextView tv = Ui.text(this, msg, 11, Ui.TEXT);
        tv.setTextIsSelectable(true);
        tv.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle("上次發生錯誤")
            .setView(sv)
            .setPositiveButton("複製", (d, w) -> {
                android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", msg));
                Toast.makeText(this, "已複製，請貼給開發者", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("關閉", null)
            .show();
    }

    void refreshAll() {
        renderAlarms();
        renderWarnings();
        renderMusic();
        renderTimer();
        renderSw();
    }

    // =====================================================================
    void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout main = Ui.col(this);
        root.addView(main, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return android.view.WindowInsets.CONSUMED;
        });

        // 分頁
        LinearLayout tabBar = Ui.row(this);
        tabBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        tabBar.setBackground(Ui.round(this, Ui.CARD, 16, Ui.LINE));
        String[] names = {"鬧鐘", "計時器", "碼錶"};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView t = Ui.bold(this, names[i], 15, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            t.setOnClickListener(v -> selectTab(k));
            tabs[i] = t;
            tabBar.addView(t, Ui.lp(0, Ui.WRAP, 1));
        }
        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tabBar, Ui.lp(0, Ui.WRAP, 1));
        btnGear = Ui.text(this, "⚙︎", 22, Ui.MUTED);
        btnGear.setGravity(Gravity.CENTER);
        btnGear.setContentDescription("設定");
        btnGear.setOnClickListener(v -> selectTab(tab == 3 ? 0 : 3));
        top.addView(btnGear, Ui.margins(this, Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)), 8, 0, 0, 0));
        main.addView(top, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 18, 14, 12, 4));

        content = new FrameLayout(this);
        main.addView(content, Ui.lp(Ui.MATCH, 0, 1));
        pageAlarm = buildAlarmPage();
        pageTimer = buildTimerPage();
        pageSw = buildSwPage();
        content.addView(pageAlarm, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        content.addView(pageTimer, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        content.addView(pageSw, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pageSet = buildSettingsPage();
        content.addView(pageSet, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        setContentView(root);
        selectTab(tab);
    }

    void selectTab(int k) {
        tab = k;
        if (k < 3) Store.prefs(this).edit().putInt("tab", k).apply();
        for (int i = 0; i < 3; i++) {
            tabs[i].setTextColor(i == k ? Color.WHITE : Ui.MUTED);
            tabs[i].setBackground(i == k ? Ui.round(this, Ui.ACCENT, 12, 0) : null);
        }
        pageAlarm.setVisibility(k == 0 ? View.VISIBLE : View.GONE);
        pageTimer.setVisibility(k == 1 ? View.VISIBLE : View.GONE);
        pageSw.setVisibility(k == 2 ? View.VISIBLE : View.GONE);
        pageSet.setVisibility(k == 3 ? View.VISIBLE : View.GONE);
        btnGear.setTextColor(k == 3 ? Ui.ACCENT : Ui.MUTED);
        stopPreview();
        h.removeCallbacks(loop);
        h.post(loop);
    }

    void tick() {
        long now = System.currentTimeMillis();
        if (tab == 0) {
            clockFace.invalidate();
            String hm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(now));
            String ss = new SimpleDateFormat(":ss", Locale.US).format(new Date(now));
            SpannableString sp = new SpannableString(hm + ss);
            sp.setSpan(new RelativeSizeSpan(0.48f), hm.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new ForegroundColorSpan(Ui.MUTED), hm.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            txtNow.setText(sp);
            txtDate.setText(new SimpleDateFormat("yyyy 年 M 月 d 日 EEEE", Locale.TRADITIONAL_CHINESE).format(new Date(now)));
            if (now / 1000 % 15 == 0) renderNext();
        } else if (tab == 1) renderTimerTick();
        else if (tab == 2) renderSwTick();
    }

    // =====================================================================
    // 鬧鐘分頁
    View buildAlarmPage() {
        FrameLayout page = new FrameLayout(this);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = Ui.col(this);
        col.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 110));
        sv.addView(col);
        page.addView(sv);

        clockFace = new Views.ClockFace(this);
        LinearLayout.LayoutParams cl = Ui.lp(Ui.dp(this, 150), Ui.dp(this, 150));
        cl.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(clockFace, cl);
        txtNow = Ui.light(this, "", 46, Ui.TEXT);
        txtNow.setGravity(Gravity.CENTER);
        col.addView(txtNow, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        txtDate = Ui.text(this, "", 14, Ui.MUTED);
        txtDate.setGravity(Gravity.CENTER);
        col.addView(txtDate, Ui.lp(Ui.MATCH, Ui.WRAP));
        txtNext = Ui.text(this, "", 13, Ui.TEXT);
        txtNext.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));
        LinearLayout.LayoutParams nl = Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 0, 12, 0, 0);
        nl.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(txtNext, nl);

        warnBox = Ui.col(this);
        col.addView(warnBox, Ui.lp(Ui.MATCH, Ui.WRAP));

        col.addView(Ui.section(this, "鬧鐘"));
        listAlarms = Ui.col(this);
        col.addView(listAlarms, Ui.lp(Ui.MATCH, Ui.WRAP));


        // 新增按鈕
        TextView fab = Ui.light(this, "+", 34, Color.WHITE);
        fab.setGravity(Gravity.CENTER);
        fab.setPadding(0, 0, 0, Ui.dp(this, 4));
        android.graphics.drawable.GradientDrawable fg = new android.graphics.drawable.GradientDrawable();
        fg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        fg.setColor(Ui.ACCENT);
        fab.setBackground(Ui.ripple(fg));
        fab.setElevation(Ui.dp(this, 8));
        fab.setOnClickListener(v -> editAlarm(null));
        fab.setContentDescription("新增鬧鐘");
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(Ui.dp(this, 62), Ui.dp(this, 62), Gravity.BOTTOM | Gravity.END);
        fl.setMargins(0, 0, Ui.dp(this, 24), Ui.dp(this, 24));
        page.addView(fab, fl);
        return page;
    }

    void renderNext() {
        long now = System.currentTimeMillis();
        Long best = null;
        for (Alarm a : Store.alarms(this)) {
            Long t = Sched.next(a, now);
            if (t != null && (best == null || t < best)) best = t;
        }
        if (best == null) {
            txtNext.setText("沒有開啟的鬧鐘");
            txtNext.setTextColor(Ui.MUTED);
            txtNext.setBackground(Ui.round(this, Ui.CARD, 15, Ui.LINE));
        } else {
            txtNext.setText("下次響鈴：" + Sched.when(best, now) + "（" + Sched.until(best, now) + " 後）");
            txtNext.setTextColor(Ui.TEXT);
            txtNext.setBackground(Ui.round(this, Ui.alpha(Ui.ACCENT, 0.14f), 15, Ui.alpha(Ui.ACCENT, 0.45f)));
        }
    }

    void renderAlarms() {
        if (listAlarms == null) return;
        listAlarms.removeAllViews();
        List<Alarm> list = Store.alarms(this);
        list.sort((x, y) -> (x.hour * 60 + x.minute) - (y.hour * 60 + y.minute));
        long now = System.currentTimeMillis();
        if (list.isEmpty()) {
            TextView t = Ui.text(this, "還沒有鬧鐘\n按右下角 ＋ 新增", 14, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 26));
            t.setBackground(Ui.round(this, Ui.CARD, 18, Ui.LINE));
            listAlarms.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        for (Alarm a : list) {
            LinearLayout card = Ui.row(this);
            card.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
            card.setBackground(Ui.ripple(Ui.round(this, Ui.CARD, 18, a.enabled ? Ui.alpha(Ui.ACCENT, 0.35f) : Ui.LINE)));
            card.setOnClickListener(v -> editAlarm(a));

            LinearLayout left = Ui.col(this);
            TextView time = Ui.light(this, a.hm(), 38, a.enabled ? Ui.TEXT : Ui.MUTED);
            left.addView(time);
            TextView info = Ui.text(this, a.displayLabel() + " · " + Sched.daysText(a) + " · " + Store.soundName(this, a.sound), 13, Ui.MUTED);
            left.addView(info);
            LinearLayout tags = Ui.row(this);
            if (a.enabled) {
                Long t = Sched.next(a, now);
                if (a.snoozeUntil > now) tags.addView(Ui.tag(this, "貪睡中 " + Sched.hm(a.snoozeUntil), true), tagLp());
                else if (t != null) tags.addView(Ui.tag(this, Sched.until(t, now) + " 後", false), tagLp());
            }
            if (a.snoozeLimit == 0) tags.addView(Ui.tag(this, "不能貪睡", true), tagLp());
            else if (a.snoozeLimit > 0) tags.addView(Ui.tag(this, "貪睡最多 " + a.snoozeLimit + " 次", false), tagLp());
            if (a.fadeIn) tags.addView(Ui.tag(this, "溫和喚醒", false), tagLp());
            if (a.enabled && !a.skipDate.isEmpty()) tags.addView(Ui.tag(this, "跳過 " + a.skipDate.substring(5).replace('-', '/'), true), tagLp());
            if (tags.getChildCount() > 0) left.addView(tags, Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 0, 6, 0, 0));
            card.addView(left, Ui.lp(0, Ui.WRAP, 1));

            Switch sw = new Switch(this);
            sw.setChecked(a.enabled);
            tintSwitch(sw);
            sw.setOnCheckedChangeListener((v, on) -> setAlarmEnabled(a.id, on));
            card.addView(sw);
            // 往右滑：開／關；往左滑：刪除（可以復原）
            SwipeRow row = new SwipeRow(this, card,
                a.enabled ? "關閉" : "開啟", a.enabled ? 0xFF4A5368 : Ui.ACCENT, () -> setAlarmEnabled(a.id, !a.enabled),
                "刪除", 0xFFE5484D, () -> deleteWithUndo(a.id));
            listAlarms.addView(row, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, 10));
        }
        if (undoAlarm != null) showUndoBar();
        renderNext();
    }

    void setAlarmEnabled(long id, boolean on) {
        Alarm x = Store.find(Store.alarms(this), id);
        if (x == null) return;
        x.enabled = on;
        x.snoozeUntil = 0; x.snoozeCount = 0;
        Store.put(this, x);
        Sched.scheduleAlarms(this);
        if (on) { Long t = Sched.next(x, System.currentTimeMillis()); if (t != null) toast("鬧鐘將在 " + Sched.until(t, System.currentTimeMillis()) + " 後響"); }
        renderAlarms();
    }

    // ---------- 滑動刪除＋復原 ----------
    Alarm undoAlarm;
    final Runnable clearUndo = () -> { undoAlarm = null; renderAlarms(); };

    void deleteWithUndo(long id) {
        List<Alarm> list = Store.alarms(this);
        Alarm x = Store.find(list, id);
        if (x == null) { renderAlarms(); return; }
        list.removeIf(y -> y.id == id);
        Store.saveAlarms(this, list);
        Sched.scheduleAlarms(this);
        undoAlarm = x;
        listAlarms.removeCallbacks(clearUndo);
        listAlarms.postDelayed(clearUndo, 6000);
        renderAlarms();
    }

    void showUndoBar() {
        LinearLayout bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        bar.setBackground(Ui.round(this, 0xFF2A3042, 14, 0));
        bar.addView(Ui.text(this, "已刪除 " + undoAlarm.hm() + " " + undoAlarm.displayLabel(), 14, Ui.TEXT), Ui.lp(0, Ui.WRAP, 1));
        TextView undo = Ui.bold(this, "復原", 15, Ui.ACCENT);
        undo.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        undo.setBackground(Ui.ripple(Ui.round(this, Color.TRANSPARENT, 12, 0)));
        undo.setOnClickListener(v -> {
            Alarm back = undoAlarm;
            undoAlarm = null;
            listAlarms.removeCallbacks(clearUndo);
            if (back != null) { Store.put(this, back); Sched.scheduleAlarms(this); }
            renderAlarms();
        });
        bar.addView(undo);
        listAlarms.addView(bar, listAlarms.getChildCount() == 1 && Store.alarms(this).isEmpty() ? 1 : 0,
            Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 0, 0, 10));
    }

    LinearLayout.LayoutParams tagLp() { return Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 0, 0, 6, 0); }

    void tintSwitch(Switch sw) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Color.WHITE, 0xFFB8BFCC}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.ACCENT, Ui.TRACK}));
    }

    // ---------- 權限提醒 ----------
    void renderWarnings() {
        if (warnBox == null) return;
        warnBox.removeAllViews();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled())
            addWarn("通知被關閉了", "響鈴畫面需要通知權限才能在鎖定畫面跳出來", () -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            });
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent())
            addWarn("無法顯示全螢幕響鈴", "請允許「全螢幕通知」，鎖定時才會直接跳出響鈴畫面", () ->
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getPackageName()))));
        if (!backgroundAllowed())
            addWarn("背景執行受限制", "請允許「不受限制」，手機省電或休眠時鬧鐘才不會被關掉", this::askBackground);
        if (!Settings.canDrawOverlays(this))
            addWarn("使用手機時不會跳出響鈴畫面", "請允許「顯示在其他應用程式上層」，響鈴時才會直接打開全螢幕畫面", () ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        AlarmManager am = getSystemService(AlarmManager.class);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
            addWarn("無法準時響鈴", "請允許「鬧鐘與提醒」權限", () ->
                startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))));
    }

    boolean backgroundAllowed() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    /** 要求「不受電池最佳化限制」，讓 App 可以在背景執行 */
    @android.annotation.SuppressLint("BatteryLife")
    void askBackground() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    void addWarn(String title, String desc, Runnable fix) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        r.setBackground(Ui.round(this, Ui.alpha(Ui.WARN, 0.1f), 16, Ui.alpha(Ui.WARN, 0.5f)));
        LinearLayout c = Ui.col(this);
        c.addView(Ui.bold(this, title, 14, Ui.WARN));
        c.addView(Ui.text(this, desc, 12, Ui.MUTED));
        r.addView(c, Ui.lp(0, Ui.WRAP, 1));
        TextView b = Ui.chip(this, "去設定", true, v -> fix.run());
        r.addView(b);
        warnBox.addView(r, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 14, 0, 0));
    }

    /** 讀內建時鐘的鬧鐘，列出來讓使用者勾選要匯入哪些 */
    // =====================================================================
    // 更新（從 GitHub Releases）
    View updateRow; TextView updateChip; Switch swUpd;

    void refreshUpdateSwitch() {
        if (swUpd == null) return;
        android.content.SharedPreferences p = Store.prefs(this);
        swUpd.setChecked(p.getBoolean("updateAsked", false) && !p.getBoolean("noAutoUpdate", false));
    }
    boolean updating;

    void setUpdateStatus(String s) {
        if (updateRow == null) return;
        TextView d = updateRow.findViewWithTag("desc");
        if (d != null) { d.setText(s); d.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE); }
    }

    /** 自動：每 12 小時最多一次 */
    void autoCheckUpdate() {
        android.content.SharedPreferences p = Store.prefs(this);
        if (!p.getBoolean("updateAsked", false)) {
            // 第一次：先徵求同意（沒同意就不連網）
            p.edit().putBoolean("updateAsked", true).apply();
            new AlertDialog.Builder(this, R.style.DialogTheme)
                .setMessage("要讓鬧鐘自動檢查新版嗎？\n\n每天連到 GitHub 查一次有沒有新版本，有的話會先問你要不要更新。只會送出一般的網路請求，不包含你的鬧鐘或任何個人資料。之後可以在設定裡關掉。")
                .setPositiveButton("好", (d, w) -> { p.edit().putBoolean("noAutoUpdate", false).apply(); refreshUpdateSwitch(); autoCheckUpdate(); })
                .setNegativeButton("不要", (d, w) -> { p.edit().putBoolean("noAutoUpdate", true).apply(); refreshUpdateSwitch(); })
                .setCancelable(false)
                .show();
            return;
        }
        if (p.getBoolean("noAutoUpdate", false) || updating) return;
        long now = System.currentTimeMillis();
        if (now - p.getLong("lastUpdateCheck", 0) < 12 * 3600_000L) return;
        p.edit().putLong("lastUpdateCheck", now).apply();
        checkUpdate(false);
    }

    void checkUpdate(boolean manual) {
        if (updating) return;
        updating = true;
        if (manual) setUpdateStatus("檢查中…");
        boolean beta = Store.prefs(this).getBoolean("betaUpdates", false);
        new Thread(() -> {
            Updater.Release r = null; Exception err = null;
            try { r = Updater.check(this, beta); } catch (Exception e) { err = e; }
            final Updater.Release rel = r; final Exception ex = err;
            runOnUiThread(() -> {
                updating = false;
                if (isFinishing()) return;
                if (ex != null) { if (manual) setUpdateStatus("連不上 GitHub，稍後再試"); return; }
                if (rel == null) { setUpdateStatus(manual ? "已經是最新版" : ""); return; }
                setUpdateStatus("有新版 " + rel.version);
                if (!manual && rel.version.equals(Store.prefs(this).getString("skipVersion", ""))) return;
                askUpdate(rel);
            });
        }).start();
    }

    void askUpdate(Updater.Release r) {
        String notes = r.notes == null ? "" : r.notes.replace("\r", "");
        if (notes.length() > 700) notes = notes.substring(0, 700) + "…";
        new AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle("有新版 " + r.version + (r.pre ? "（beta）" : ""))
            .setMessage("目前是 " + Updater.current(this) + "。\n\n" + notes)
            .setPositiveButton("更新", (d, w) -> installUpdate(r))
            .setNegativeButton("以後再說", (d, w) -> Store.prefs(this).edit().putString("skipVersion", r.version).apply())
            .show();
    }

    Updater.Release pendingInstall;

    /** 在 App 裡下載新版 APK，驗證簽章後交給系統安裝（PackageInstaller 工作階段） */
    void installUpdate(Updater.Release r) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingInstall = r;
            new AlertDialog.Builder(this, R.style.DialogTheme)
                .setMessage("要在 App 裡直接更新，需要允許鬧鐘「安裝不明應用程式」。\n\n鬧鐘只會安裝從 GitHub 下載、而且簽章跟目前這個 App 一模一樣的新版，安裝前系統還會再問你一次。")
                .setPositiveButton("去開啟", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); }
                    catch (Exception e) { pendingInstall = null; openInBrowser(r); }
                })
                .setNeutralButton("改用瀏覽器下載", (d, w) -> { pendingInstall = null; openInBrowser(r); })
                .setNegativeButton("取消", (d, w) -> pendingInstall = null)
                .show();
            return;
        }
        if (updating) return;
        updating = true;
        setUpdateStatus("下載中…");
        new Thread(() -> {
            java.io.File f = null; Exception err = null;
            try {
                long[] last = {0};
                f = Updater.download(this, r, (done, total) -> {
                    long now = System.currentTimeMillis();
                    if (now - last[0] < 300) return;
                    last[0] = now;
                    String s = total > 0 ? "下載中… " + (done * 100 / total) + "%" : "下載中… " + (done / 1024) + " KB";
                    runOnUiThread(() -> setUpdateStatus(s));
                });
                runOnUiThread(() -> setUpdateStatus("已驗證簽章，準備安裝…"));
                Updater.install(this, f);
            } catch (Exception e) { err = e; if (f != null) f.delete(); }
            final Exception ex = err;
            runOnUiThread(() -> {
                updating = false;
                if (isFinishing()) return;
                if (ex == null) { setUpdateStatus("請在系統畫面按「更新」"); return; }
                String why = ex instanceof SecurityException ? ex.getMessage() : "下載失敗，請檢查網路";
                setUpdateStatus(why);
                new AlertDialog.Builder(this, R.style.DialogTheme)
                    .setMessage("沒辦法在 App 裡更新：" + why)
                    .setPositiveButton("改用瀏覽器下載", (d, w) -> openInBrowser(r))
                    .setNegativeButton("取消", null)
                    .show();
            });
        }).start();
    }

    void openInBrowser(Updater.Release r) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.apkUrl)));
            setUpdateStatus("下載完成後，點通知或在「下載」裡開啟 APK 安裝");
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.html))); } catch (Exception ignored) { toast("沒有可以開啟網頁的 App"); }
        }
    }

    void showAbout() {
        TextView t = new TextView(this);
        t.setText(About.text(Updater.current(this)));
        t.setTextIsSelectable(true);
        t.setTextSize(13);
        t.setTextColor(Ui.TEXT);
        int pad = Ui.dp(this, 22);
        t.setPadding(pad, Ui.dp(this, 8), pad, 0);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(t);
        new AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle("關於")
            .setView(sv)
            .setPositiveButton("關閉", null)
            .setNeutralButton("開啟原始碼網頁", (d, w) -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(About.SOURCE))); } catch (Exception e) { toast("沒有可以開啟網頁的 App"); }
            })
            .show();
    }

    void copyDiag(SysClock.Result r) {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        cm.setPrimaryClip(android.content.ClipData.newPlainText("clock-import", r.diag.toString()));
        toast("已複製，請貼給開發者");
    }

    void importSystemAlarms() {
        SysClock.Result r = SysClock.read(this);
        List<Alarm> mine = Store.alarms(this);
        List<Alarm> fresh = new ArrayList<>();
        for (Alarm a : r.alarms) if (!SysClock.exists(mine, a) && !SysClock.exists(fresh, a)) fresh.add(a);
        if (fresh.isEmpty()) {
            String msg = r.alarms.isEmpty()
                ? "讀不到內建時鐘的鬧鐘。\n\n這支手機的時鐘 App 不開放讓其他 App 讀取（三星時鐘只讓系統 App 讀），只能在這裡手動新增。"
                : "內建時鐘的鬧鐘這裡都已經有了。";
            if (!r.fullList && !r.alarms.isEmpty()) msg += "\n\n（這支手機只讓其他 App 看到「下一個要響的鬧鐘」）";
            new AlertDialog.Builder(this, R.style.DialogTheme).setMessage(msg).setPositiveButton("知道了", null)
                .setNeutralButton("複製診斷資訊", (d, w) -> copyDiag(r)).show();
            return;
        }
        String[] items = new String[fresh.size()];
        boolean[] checked = new boolean[fresh.size()];
        for (int i = 0; i < items.length; i++) {
            Alarm a = fresh.get(i);
            items[i] = a.hm() + "  " + Sched.daysText(a) + (a.label.isEmpty() ? "" : " · " + a.label) + (a.enabled ? "" : "（關閉中）");
            checked[i] = true;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(r.fullList ? "從內建時鐘匯入" : "匯入內建時鐘的下一個鬧鐘")
            .setMultiChoiceItems(items, checked, (dlg, i, on) -> checked[i] = on)
            .setPositiveButton("匯入", (dlg, w) -> {
                int n = 0;
                for (int i = 0; i < checked.length; i++) if (checked[i]) { Store.put(this, fresh.get(i)); n++; }
                Sched.scheduleAlarms(this);
                renderAlarms();
                toast(n == 0 ? "沒有匯入" : "已匯入 " + n + " 個鬧鐘，記得把內建時鐘的關掉，不然會響兩次");
            })
            .setNegativeButton("取消", null)
            .setNeutralButton("複製診斷資訊", (d, w) -> copyDiag(r));
        b.show();
        if (!r.fullList) toast("這支手機只讓其他 App 看到內建時鐘的下一個鬧鐘");
    }

    // ---------- 設定 ----------
    /** 設定頁（按右上角齒輪打開） */
    View buildSettingsPage() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = Ui.col(this);
        col.setPadding(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), Ui.dp(this, 40));
        sv.addView(col);
        col.addView(Ui.section(this, "設定"));
        col.addView(buildSettings(), Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView foot = Ui.text(this, "鬧鐘由系統排程，關掉 App 或螢幕也會準時響", 12, Ui.MUTED);
        foot.setGravity(Gravity.CENTER);
        col.addView(foot, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 14, 0, 0));
        return sv;
    }

    @Override
    public void onBackPressed() {
        if (tab == 3) { selectTab(0); return; }
        super.onBackPressed();
    }

    View buildSettings() {
        LinearLayout card = Ui.col(this);
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), Ui.dp(this, 4));
        card.setBackground(Ui.round(this, Ui.CARD, 18, Ui.LINE));

        // 貪睡時間
        int[] mins = {1, 3, 5, 10, 15, 20, 30};
        List<String> mn = new ArrayList<>();
        int sel = 2;
        for (int i = 0; i < mins.length; i++) { mn.add(mins[i] + " 分鐘"); if (mins[i] == Store.snoozeMin(this)) sel = i; }
        Spinner sp = spinner(mn, sel, i -> Store.prefs(this).edit().putInt("snoozeMin", mins[i]).apply());
        card.addView(settingRow("貪睡時間", null, sp, Ui.dp(this, 130)));
        card.addView(Ui.sep(this));

        // 接著耳機時鈴聲從哪裡出來
        List<String> hp = new ArrayList<>(java.util.Arrays.asList("耳機和喇叭", "只從耳機", "只從喇叭"));
        Spinner spHp = spinner(hp, Math.max(0, Math.min(2, AlarmPlayer.headphoneMode(this))), i -> Store.prefs(this).edit().putInt("headphoneMode", i).apply());
        card.addView(settingRow("接著耳機時鈴聲從", "有線、藍牙耳機都算；只從耳機時用媒體音量播放", spHp, Ui.dp(this, 150)));
        card.addView(Ui.sep(this));

        Switch swMax = new Switch(this);
        swMax.setChecked(Store.maxVolume(this));
        tintSwitch(swMax);
        swMax.setOnCheckedChangeListener((v, on) -> Store.prefs(this).edit().putBoolean("maxVolume", on).apply());
        card.addView(settingRow("響鈴時把鬧鐘音量調到最大", "關閉時，照每個鬧鐘自己設定的音量響（手機鬧鐘音量 × 鬧鐘音量）", swMax, Ui.WRAP));
        card.addView(Ui.sep(this));

        Switch swVib = new Switch(this);
        swVib.setChecked(Store.vibrate(this));
        tintSwitch(swVib);
        swVib.setOnCheckedChangeListener((v, on) -> Store.prefs(this).edit().putBoolean("vibrate", on).apply());
        card.addView(settingRow("響鈴時震動", null, swVib, Ui.WRAP));
        card.addView(Ui.sep(this));

        // 區網同步關鬧鐘：開啟時沒有配對碼就自動產生，電腦上輸入同一組即可
        Switch swLan = new Switch(this);
        swLan.setChecked(Store.prefs(this).getBoolean("lanSync", false));
        tintSwitch(swLan);
        EditText etCode = new EditText(this);
        etCode.setText(LanSync.code(this));
        etCode.setTextColor(Ui.TEXT);
        etCode.setTextSize(15);
        etCode.setSingleLine(true);
        etCode.setGravity(Gravity.CENTER);
        etCode.setHint("配對碼");
        etCode.setHintTextColor(Ui.MUTED);
        etCode.setEnabled(swLan.isChecked());
        etCode.setBackground(Ui.round(this, Ui.TRACK, 10, Ui.LINE));
        etCode.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        swLan.setOnCheckedChangeListener((v, on) -> {
            android.content.SharedPreferences.Editor e = Store.prefs(this).edit().putBoolean("lanSync", on);
            if (on && LanSync.code(this).isEmpty()) { String k = LanSync.newCode(); e.putString("lanCode", k); etCode.setText(k); }
            e.apply();
            etCode.setEnabled(on);
            LanService.sync(this);
        });
        etCode.setOnFocusChangeListener((v, has) -> {
            if (has) return;
            String k = etCode.getText().toString().trim();
            if (k.isEmpty()) etCode.setText(LanSync.code(this));
            else if (!k.equals(LanSync.code(this))) {
                Store.prefs(this).edit().putString("lanCode", k).apply();
                LanSync.restart(this);
            }
        });
        etCode.setOnEditorActionListener((v, id, ev) -> { v.clearFocus(); return false; });
        card.addView(settingRow("區網同步關鬧鐘", "同一個 Wi-Fi、配對碼相同的手機和電腦：其他台在響時這裡會跳出通知，可以直接遠端關閉或貪睡", swLan, Ui.WRAP));
        card.addView(settingRow("配對碼", "每台裝置都要設成一樣", etCode, Ui.dp(this, 110)));
        card.addView(Ui.sep(this));

        TextView sync = Ui.chip(this, "匯入", true, v -> importSystemAlarms());
        card.addView(settingRow("從手機內建時鐘匯入", "把內建「時鐘」App 的鬧鐘複製過來，已經有的會略過", sync, Ui.WRAP));
        card.addView(Ui.sep(this));

        // 更新
        swUpd = new Switch(this);
        refreshUpdateSwitch();
        tintSwitch(swUpd);
        swUpd.setOnCheckedChangeListener((v, on) -> Store.prefs(this).edit().putBoolean("noAutoUpdate", !on).putBoolean("updateAsked", true).apply());
        card.addView(settingRow("自動檢查更新", "每天從 GitHub 檢查一次，有新版會詢問要不要更新", swUpd, Ui.WRAP));
        card.addView(Ui.sep(this));
        Switch swBeta = new Switch(this);
        swBeta.setChecked(Store.prefs(this).getBoolean("betaUpdates", false));
        tintSwitch(swBeta);
        swBeta.setOnCheckedChangeListener((v, on) -> Store.prefs(this).edit().putBoolean("betaUpdates", on).remove("skipVersion").apply());
        card.addView(settingRow("接收 beta 版", "還沒完整實測的預覽版，可能有問題", swBeta, Ui.WRAP));
        card.addView(Ui.sep(this));
        updateChip = Ui.chip(this, "檢查更新", false, v -> checkUpdate(true));
        updateRow = settingRow("版本 " + Updater.current(this), "", updateChip, Ui.WRAP);
        card.addView(updateRow);
        card.addView(Ui.sep(this));
        card.addView(settingRow("關於", "授權聲明、原始碼、使用的套件", Ui.chip(this, "查看", false, v -> showAbout()), Ui.WRAP));
        card.addView(Ui.sep(this));

        LinearLayout sw = Ui.row(this);
        for (int c : Ui.SWATCHES) {
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(c);
            if (c == Ui.ACCENT) g.setStroke(Ui.dp(this, 3), Color.WHITE);
            dot.setBackground(g);
            dot.setOnClickListener(v -> {
                Store.prefs(this).edit().putInt("accent", c).apply();
                recreate();
            });
            sw.addView(dot, Ui.margins(this, Ui.lp(Ui.dp(this, 26), Ui.dp(this, 26)), 5, 0, 0, 0));
        }
        card.addView(settingRow("主題顏色", null, sw, Ui.WRAP));
        card.addView(Ui.sep(this));

        LinearLayout music = Ui.col(this);
        music.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        LinearLayout mh = Ui.row(this);
        mh.addView(Ui.text(this, "我的音樂", 15, Ui.TEXT), Ui.lp(0, Ui.WRAP, 1));
        mh.addView(Ui.chip(this, "＋ 匯入", false, v -> importMusic()));
        music.addView(mh);
        musicList = Ui.col(this);
        music.addView(musicList, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));
        card.addView(music);
        return card;
    }

    View settingRow(String title, String desc, View control, int controlWidth) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
        LinearLayout c = Ui.col(this);
        c.addView(Ui.text(this, title, 15, Ui.TEXT));
        if (desc != null) {
            TextView d = Ui.text(this, desc, 12, Ui.MUTED);
            d.setTag("desc");
            if (desc.isEmpty()) d.setVisibility(View.GONE);
            c.addView(d);
        }
        r.addView(c, Ui.lp(0, Ui.WRAP, 1));
        r.addView(control, Ui.margins(this, Ui.lp(controlWidth, Ui.WRAP), 12, 0, 0, 0));
        return r;
    }

    void renderMusic() {
        if (musicList == null) return;
        musicList.removeAllViews();
        List<String> files = Store.musicFiles(this);
        if (files.isEmpty()) {
            musicList.addView(Ui.text(this, "可以匯入手機裡的 mp3、m4a 等音樂當鈴聲", 12, Ui.MUTED));
            return;
        }
        for (String f : files) {
            LinearLayout r = Ui.row(this);
            r.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
            r.setBackground(Ui.round(this, Ui.INPUT, 12, 0));
            TextView n = Ui.text(this, "♪  " + f, 13, Ui.TEXT);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            r.addView(n, Ui.lp(0, Ui.WRAP, 1));
            TextView del = Ui.text(this, "刪除", 13, Ui.DANGER);
            del.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
            del.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.DialogTheme)
                .setMessage("刪除「" + f + "」？用這首音樂的鬧鐘會改用經典嗶嗶。")
                .setPositiveButton("刪除", (d, w) -> {
                    new File(Store.musicDir(this), f).delete();
                    refreshAll();
                })
                .setNegativeButton("取消", null).show());
            r.addView(del);
            musicList.addView(r, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 4, 0, 0));
        }
    }

    void importMusic() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
        startActivityForResult(i, REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_IMPORT || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            String name = "music";
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (Exception ignored) {}
            name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            File out = new File(Store.musicDir(this), name);
            int dot = name.lastIndexOf('.');
            for (int k = 2; out.exists(); k++)
                out = new File(Store.musicDir(this), dot > 0 ? name.substring(0, dot) + " (" + k + ")" + name.substring(dot) : name + " (" + k + ")");
            boolean ok = false;
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                ok = true;
            } catch (Exception e) { out.delete(); }
            final boolean done = ok;
            final String fn = out.getName();
            runOnUiThread(() -> { toast(done ? "已匯入「" + fn + "」" : "匯入失敗"); refreshAll(); });
        }).start();
    }

    // ---------- 下拉選單 ----------
    interface IntCb { void on(int i); }

    Spinner spinner(List<String> items, int sel, IntCb cb) {
        Spinner s = new Spinner(this, Spinner.MODE_DROPDOWN);
        s.setBackground(Ui.round(this, Ui.INPUT, 12, Ui.LINE));
        s.setPopupBackgroundDrawable(Ui.round(this, Ui.CARD_HOVER, 12, Ui.LINE));
        s.setAdapter(new ArrayAdapter<String>(this, 0, items) {
            TextView item(int pos, View cv, boolean drop) {
                TextView t = cv instanceof TextView ? (TextView) cv : Ui.text(MainActivity.this, "", 15, Ui.TEXT);
                t.setText(getItem(pos));
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setPadding(Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, drop ? 12 : 10), Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, drop ? 12 : 10));
                return t;
            }
            @Override public View getView(int p, View cv, ViewGroup parent) { return item(p, cv, false); }
            @Override public View getDropDownView(int p, View cv, ViewGroup parent) { return item(p, cv, true); }
        });
        s.setSelection(Math.max(0, Math.min(items.size() - 1, sel)), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { cb.on(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        return s;
    }

    /** 鈴聲清單：內建（大聲的排前面）＋ 匯入的音樂 */
    List<String> soundIds() {
        List<String> ids = new ArrayList<>();
        for (Tones.Info i : Tones.ALL) ids.add("tone:" + i.key);
        for (String f : Store.musicFiles(this)) ids.add("file:" + f);
        return ids;
    }

    List<String> soundNames(List<String> ids) {
        List<String> n = new ArrayList<>();
        for (String id : ids) {
            Tones.Info i = id.startsWith("tone:") ? Tones.get(id.substring(5)) : null;
            n.add(i != null ? (i.loud ? "🔊 " : "🎵 ") + i.name + (i.loud ? "（大聲）" : "") : "♪ " + Store.soundName(this, id));
        }
        return n;
    }

    // ---------- 試聽 ----------
    void togglePreview(TextView btn, String id, double vol) {
        if (preview.playing() && previewBtn == btn) { stopPreview(); return; }
        stopPreview();
        preview.start(id, vol, false);
        previewBtn = btn;
        btn.setText("■");
        h.postDelayed(stopper, 8000);
    }

    final Runnable stopper = () -> stopPreview();

    void stopPreview() {
        h.removeCallbacks(stopper);
        preview.stop();
        if (previewBtn != null) previewBtn.setText("▶");
        previewBtn = null;
    }

    TextView playButton() {
        TextView b = Ui.text(this, "▶", 16, Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.ripple(Ui.round(this, Ui.ACCENT, 12, 0)));
        return b;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    NumberPicker picker(int max, int value) {
        NumberPicker p = new NumberPicker(this);
        p.setMinValue(0);
        p.setMaxValue(max);
        p.setValue(value);
        p.setFormatter(Sched::two);
        p.setWrapSelectorWheel(true);
        p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 29) {
            p.setTextColor(Ui.TEXT);
            p.setTextSize(Ui.dp(this, 34));
            p.setSelectionDividerHeight(Ui.dp(this, 1));
        }
        return p;
    }

    // =====================================================================
    // 編輯鬧鐘
    void editAlarm(Alarm src) {
        stopPreview();
        boolean isNew = src == null;
        Alarm a = isNew ? Alarm.createNew() : src.copy();
        EditorDialog.show(this, a, isNew);
    }

    // =====================================================================
    // 計時器分頁
    View buildTimerPage() {
        ScrollView sv = new ScrollView(this);
        FrameLayout fr = new FrameLayout(this);
        sv.addView(fr);

        timerIdle = Ui.col(this);
        timerIdle.setPadding(Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 24));
        long last = Store.prefs(this).getLong("timerLast", 5 * 60000);
        LinearLayout pk = Ui.row(this);
        pk.setGravity(Gravity.CENTER);
        tH = picker(23, (int) (last / 3600000));
        tM = picker(59, (int) (last / 60000 % 60));
        tS = picker(59, (int) (last / 1000 % 60));
        String[] u = {"時", "分", "秒"};
        NumberPicker[] ps = {tH, tM, tS};
        for (int i = 0; i < 3; i++) {
            pk.addView(ps[i], Ui.lp(Ui.dp(this, 76), Ui.dp(this, 170)));
            pk.addView(Ui.text(this, u[i], 14, Ui.MUTED), Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 2, 0, 10, 0));
        }
        timerIdle.addView(pk);

        LinearLayout pre = Ui.row(this);
        pre.setGravity(Gravity.CENTER);
        for (int m : new int[]{1, 3, 5, 10, 15, 30}) {
            pre.addView(Ui.chip(this, m + " 分", false, v -> { tH.setValue(0); tM.setValue(m); tS.setValue(0); }),
                Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 3, 0, 3, 0));
        }
        timerIdle.addView(pre, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 16, 0, 0));

        timerIdle.addView(Ui.text(this, "結束時的鈴聲", 13, Ui.MUTED), Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 4, 24, 0, 6));
        LinearLayout sr = Ui.row(this);
        List<String> ids = soundIds();
        int sel = Math.max(0, ids.indexOf(Store.timerSound(this)));
        Spinner sp = spinner(soundNames(ids), sel, i -> Store.prefs(this).edit().putString("timerSound", ids.get(i)).apply());
        sr.addView(sp, Ui.lp(0, Ui.WRAP, 1));
        TextView play = playButton();
        play.setOnClickListener(v -> togglePreview(play, Store.timerSound(this), 0.7));
        sr.addView(play, Ui.margins(this, Ui.lp(Ui.dp(this, 46), Ui.dp(this, 44)), 8, 0, 0, 0));
        timerIdle.addView(sr);

        TextView start = Ui.button(this, "開始", 0, v -> {
            long ms = ((tH.getValue() * 60L + tM.getValue()) * 60 + tS.getValue()) * 1000;
            if (ms <= 0) { toast("請設定時間"); return; }
            Store.prefs(this).edit().putLong("timerLast", ms).apply();
            startTimer(ms);
        });
        LinearLayout.LayoutParams sl = Ui.margins(this, Ui.lp(Ui.dp(this, 200), Ui.WRAP), 0, 28, 0, 0);
        sl.gravity = Gravity.CENTER_HORIZONTAL;
        timerIdle.addView(start, sl);
        fr.addView(timerIdle);

        timerRun = Ui.col(this);
        timerRun.setGravity(Gravity.CENTER_HORIZONTAL);
        timerRun.setPadding(Ui.dp(this, 18), Ui.dp(this, 30), Ui.dp(this, 18), Ui.dp(this, 24));
        FrameLayout ring = new FrameLayout(this);
        arc = new Views.Arc(this);
        ring.addView(arc, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        LinearLayout mid = Ui.col(this);
        mid.setGravity(Gravity.CENTER);
        txtRemain = Ui.light(this, "", 50, Ui.TEXT);
        txtEnd = Ui.text(this, "", 13, Ui.MUTED);
        // 文字置中（直向 LinearLayout 的子項預設占滿寬度，不設 gravity 會靠左跑出圓圈）
        txtRemain.setGravity(Gravity.CENTER);
        txtRemain.setFontFeatureSettings("tnum");
        txtEnd.setGravity(Gravity.CENTER);
        mid.addView(txtRemain, Ui.lp(Ui.WRAP, Ui.WRAP));
        mid.addView(txtEnd, Ui.lp(Ui.WRAP, Ui.WRAP));
        ring.addView(mid, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        timerRun.addView(ring, Ui.lp(Ui.dp(this, 270), Ui.dp(this, 270)));
        LinearLayout btns = Ui.row(this);
        btns.setGravity(Gravity.CENTER);
        btns.addView(Ui.button(this, "取消", 1, v -> resetTimer()), Ui.margins(this, Ui.lp(0, Ui.WRAP, 1), 0, 0, 6, 0));
        btns.addView(Ui.button(this, "+1 分鐘", 1, v -> addMinute()), Ui.margins(this, Ui.lp(0, Ui.WRAP, 1), 6, 0, 6, 0));
        btnPause = Ui.button(this, "暫停", 0, v -> pauseResume());
        btns.addView(btnPause, Ui.margins(this, Ui.lp(0, Ui.WRAP, 1), 6, 0, 0, 0));
        timerRun.addView(btns, Ui.margins(this, Ui.lp(Ui.MATCH, Ui.WRAP), 0, 26, 0, 0));
        fr.addView(timerRun);
        return sv;
    }

    long timerEnd() { return Store.prefs(this).getLong("timerEnd", 0); }
    long timerRemain() { return Store.prefs(this).getLong("timerRemain", 0); }
    long timerTotal() { return Store.prefs(this).getLong("timerTotal", 1); }

    void startTimer(long ms) {
        long end = System.currentTimeMillis() + ms;
        Store.prefs(this).edit().putLong("timerEnd", end).putLong("timerTotal", ms).remove("timerRemain").commit();
        Sched.scheduleTimer(this, end);
        renderTimer();
    }

    void resetTimer() {
        Store.prefs(this).edit().remove("timerEnd").remove("timerRemain").commit();
        Sched.scheduleTimer(this, 0);
        renderTimer();
    }

    void addMinute() {
        if (timerEnd() > 0) {
            long end = timerEnd() + 60000;
            Store.prefs(this).edit().putLong("timerEnd", end).putLong("timerTotal", timerTotal() + 60000).commit();
            Sched.scheduleTimer(this, end);
        } else if (timerRemain() > 0) {
            Store.prefs(this).edit().putLong("timerRemain", timerRemain() + 60000).putLong("timerTotal", timerTotal() + 60000).commit();
        }
        renderTimerTick();
    }

    void pauseResume() {
        long now = System.currentTimeMillis();
        if (timerEnd() > 0) {
            Store.prefs(this).edit().putLong("timerRemain", Math.max(1000, timerEnd() - now)).remove("timerEnd").commit();
            Sched.scheduleTimer(this, 0);
        } else if (timerRemain() > 0) {
            long end = now + timerRemain();
            Store.prefs(this).edit().putLong("timerEnd", end).remove("timerRemain").commit();
            Sched.scheduleTimer(this, end);
        }
        renderTimer();
    }

    void renderTimer() {
        if (timerIdle == null) return;
        boolean active = timerEnd() > 0 || timerRemain() > 0;
        timerIdle.setVisibility(active ? View.GONE : View.VISIBLE);
        timerRun.setVisibility(active ? View.VISIBLE : View.GONE);
        btnPause.setText(timerEnd() > 0 ? "暫停" : "繼續");
        renderTimerTick();
    }

    void renderTimerTick() {
        long now = System.currentTimeMillis(), end = timerEnd();
        boolean active = end > 0 || timerRemain() > 0;
        if (active != (timerRun.getVisibility() == View.VISIBLE)) { renderTimer(); return; }
        if (!active) return;
        long remain = end > 0 ? end - now : timerRemain();
        txtRemain.setText(Sched.duration(remain, false));
        txtEnd.setText(end > 0 ? "🔔 " + Sched.hm(end) : "已暫停");
        arc.progress = (float) Math.max(0, remain) / Math.max(1, timerTotal());
        arc.invalidate();
    }

    // =====================================================================
    // 碼錶分頁
    View buildSwPage() {
        LinearLayout col = Ui.col(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        txtSw = Ui.light(this, "00:00.00", 64, Ui.TEXT);
        txtSw.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        txtSw.setFontFeatureSettings("tnum");
        col.addView(txtSw, Ui.margins(this, Ui.lp(Ui.WRAP, Ui.WRAP), 0, 44, 0, 24));
        LinearLayout btns = Ui.row(this);
        btnSwLeft = Ui.button(this, "計圈", 1, v -> swLeft());
        btnSwRight = Ui.button(this, "開始", 0, v -> swRight());
        btns.addView(btnSwLeft, Ui.margins(this, Ui.lp(Ui.dp(this, 130), Ui.WRAP), 0, 0, 10, 0));
        btns.addView(btnSwRight, Ui.margins(this, Ui.lp(Ui.dp(this, 130), Ui.WRAP), 10, 0, 0, 0));
        btns.setGravity(Gravity.CENTER);
        col.addView(btns, Ui.lp(Ui.MATCH, Ui.WRAP));
        ScrollView sv = new ScrollView(this);
        swLaps = Ui.col(this);
        sv.addView(swLaps);
        col.addView(sv, Ui.margins(this, Ui.lp(Ui.MATCH, 0, 1), 22, 22, 22, 12));
        return col;
    }

    boolean swRunning() { return Store.prefs(this).getLong("swStart", 0) > 0; }

    long swElapsed() {
        long st = Store.prefs(this).getLong("swStart", 0), acc = Store.prefs(this).getLong("swAccum", 0);
        return acc + (st > 0 ? System.currentTimeMillis() - st : 0);
    }

    List<Long> swLapList() {
        List<Long> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Store.prefs(this).getString("swLaps", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(a.getLong(i));
        } catch (Exception ignored) {}
        return l;
    }

    void swRight() {
        if (swRunning()) Store.prefs(this).edit().putLong("swAccum", swElapsed()).remove("swStart").commit();
        else Store.prefs(this).edit().putLong("swStart", System.currentTimeMillis()).commit();
        renderSw();
        h.removeCallbacks(loop);
        h.post(loop);
    }

    void swLeft() {
        if (swRunning()) {
            List<Long> l = swLapList();
            l.add(swElapsed());
            Store.prefs(this).edit().putString("swLaps", new JSONArray(l).toString()).commit();
        } else {
            Store.prefs(this).edit().remove("swAccum").remove("swStart").remove("swLaps").commit();
        }
        renderSw();
    }

    static String swFmt(long ms) {
        long cs = ms / 10, s = cs / 100, m = s / 60, hh = m / 60;
        return (hh > 0 ? hh + ":" : "") + Sched.two((int) (m % 60)) + ":" + Sched.two((int) (s % 60)) + "." + Sched.two((int) (cs % 100));
    }

    void renderSw() {
        if (txtSw == null) return;
        boolean run = swRunning();
        long el = swElapsed();
        btnSwRight.setText(run ? "停止" : el > 0 ? "繼續" : "開始");
        btnSwRight.setBackground(Ui.ripple(Ui.round(this, run ? Ui.DANGER : Ui.ACCENT, 14, 0)));
        btnSwLeft.setText(run || el == 0 ? "計圈" : "重設");
        btnSwLeft.setEnabled(run || el > 0);
        btnSwLeft.setAlpha(run || el > 0 ? 1f : 0.4f);
        swLaps.removeAllViews();
        List<Long> l = swLapList();
        long prev = 0, best = Long.MAX_VALUE, worst = 0;
        List<Long> laps = new ArrayList<>();
        for (long t : l) { laps.add(t - prev); prev = t; }
        for (long x : laps) { best = Math.min(best, x); worst = Math.max(worst, x); }
        for (int i = laps.size() - 1; i >= 0; i--) {
            long lap = laps.get(i);
            int color = laps.size() > 2 && lap == best ? 0xFF3DD68C : laps.size() > 2 && lap == worst ? Ui.DANGER : Ui.TEXT;
            LinearLayout r = Ui.row(this);
            r.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            r.addView(Ui.text(this, "第 " + (i + 1) + " 圈", 15, Ui.MUTED), Ui.lp(0, Ui.WRAP, 1));
            r.addView(Ui.text(this, swFmt(lap), 15, color), Ui.lp(0, Ui.WRAP, 1));
            TextView tot = Ui.text(this, swFmt(l.get(i)), 15, Ui.MUTED);
            tot.setGravity(Gravity.END);
            r.addView(tot, Ui.lp(0, Ui.WRAP, 1));
            swLaps.addView(r);
            swLaps.addView(Ui.sep(this));
        }
        renderSwTick();
    }

    void renderSwTick() { txtSw.setText(swFmt(swElapsed())); }
}
