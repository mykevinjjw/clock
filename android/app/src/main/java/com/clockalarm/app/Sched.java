package com.clockalarm.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 時間計算與向系統排程（AlarmManager.setAlarmClock：休眠、省電模式下也會準時叫醒） */
public final class Sched {
    public static final String[] DAY_NAMES = {"日", "一", "二", "三", "四", "五", "六"};
    public static final String ACTION_ALARM = "com.clockalarm.app.FIRE_ALARM";
    public static final String ACTION_TIMER = "com.clockalarm.app.FIRE_TIMER";

    private Sched() {}

    public static String two(int v) { return v < 10 ? "0" + v : String.valueOf(v); }

    public static String dateKey(long t) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t)); }
    public static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t)); }

    static int dow(Calendar c) { return c.get(Calendar.DAY_OF_WEEK) - 1; }

    /** 接下來 n 次響鈴時間（不考慮跳過） */
    public static List<Long> occurrences(Alarm a, long from, int n) {
        List<Long> r = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(from);
        c.set(Calendar.HOUR_OF_DAY, a.hour); c.set(Calendar.MINUTE, a.minute);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i <= 8 && r.size() < n; i++) {
            if (c.getTimeInMillis() > from && (a.days == 0 || a.hasDay(dow(c)))) r.add(c.getTimeInMillis());
            c.add(Calendar.DAY_OF_MONTH, 1);
            c.set(Calendar.HOUR_OF_DAY, a.hour); c.set(Calendar.MINUTE, a.minute);
        }
        return r;
    }

    /** 下一次響鈴（考慮貪睡與跳過）；沒有則 null */
    public static Long next(Alarm a, long from) {
        if (!a.enabled) return null;
        if (a.snoozeUntil > from) return a.snoozeUntil;
        for (long t : occurrences(a, from, 2))
            if (!dateKey(t).equals(a.skipDate)) return t;
        return null;
    }

    /** 下一次「不跳過」時會響的日子（給跳過選項顯示用） */
    public static Long plainNext(Alarm a, long from) {
        List<Long> o = occurrences(a, from, 1);
        return o.isEmpty() ? null : o.get(0);
    }

    public static String until(long t, long now) {
        int mins = (int) Math.ceil((t - now) / 60000.0);
        if (mins <= 1) return "不到 1 分鐘";
        int d = mins / 1440, h = mins % 1440 / 60, m = mins % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(" 天 ");
        if (h > 0) sb.append(h).append(" 小時 ");
        if (m > 0) sb.append(m).append(" 分鐘");
        return sb.toString().trim();
    }

    public static String when(long t, long now) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        a.setTimeInMillis(now); b.setTimeInMillis(t);
        String today = dateKey(now), day = dateKey(t);
        a.add(Calendar.DAY_OF_MONTH, 1);
        String l = day.equals(today) ? "今天" : day.equals(dateKey(a.getTimeInMillis())) ? "明天" : "週" + DAY_NAMES[dow(b)];
        return l + " " + hm(t);
    }

    public static String duration(long ms, boolean withHours) {
        int s = (int) Math.ceil(Math.max(0, ms) / 1000.0);
        int h = s / 3600, m = s % 3600 / 60, ss = s % 60;
        return (h > 0 || withHours ? two(h) + ":" : "") + two(m) + ":" + two(ss);
    }

    public static String daysText(Alarm a) {
        if (a.days == 0) return "只響一次";
        if (a.days == 0x7F) return "每天";
        if (a.days == 0x3E) return "平日";
        if (a.days == 0x41) return "週末";
        StringBuilder sb = new StringBuilder("週");
        for (int d : new int[]{1, 2, 3, 4, 5, 6, 0}) if (a.hasDay(d)) sb.append(DAY_NAMES[d]);
        return sb.toString();
    }

    // ---------- 系統排程 ----------
    static PendingIntent fireIntent(Context c, String action, int code) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent showIntent(Context c) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 9, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 找出最早要響的鬧鐘，向系統登記；同時記下時間，響的時候用來判斷是哪幾個鬧鐘 */
    public static Long scheduleAlarms(Context c) { return scheduleAlarms(c, System.currentTimeMillis()); }

    public static Long scheduleAlarms(Context c, long now) {
        Long best = null;
        for (Alarm a : Store.alarms(c)) {
            Long t = next(a, now);
            if (t != null && (best == null || t < best)) best = t;
        }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = fireIntent(c, ACTION_ALARM, 0);
        if (best == null) {
            am.cancel(pi);
            Store.prefs(c).edit().remove("pendingAt").apply();
        } else {
            Store.prefs(c).edit().putLong("pendingAt", best).apply();
            setClock(c, am, best, pi);
        }
        return best;
    }

    public static void scheduleTimer(Context c, long end) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = fireIntent(c, ACTION_TIMER, 1);
        if (end <= 0) am.cancel(pi);
        else setClock(c, am, end, pi);
    }

    static void setClock(Context c, AlarmManager am, long t, PendingIntent pi) {
        try {
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(t, showIntent(c)), pi);
        } catch (SecurityException e) {
            // 沒有精準鬧鐘權限時的退路（可能延遲幾分鐘）
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
        }
    }
}
