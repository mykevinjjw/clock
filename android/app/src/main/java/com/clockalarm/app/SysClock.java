package com.clockalarm.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * 從手機內建「時鐘」App 讀鬧鐘進來。
 * Android 沒有公開的讀取方式：先試三星時鐘的資料庫，讀不到就只能拿到系統的「下一個鬧鐘」。
 */
public final class SysClock {
    private SysClock() {}

    public static final class Result {
        public final List<Alarm> alarms = new ArrayList<>();
        public boolean fullList;   // true = 讀到完整清單；false = 只有下一個鬧鐘
        public final StringBuilder diag = new StringBuilder(); // 診斷資訊（讀不到或讀錯時讓使用者複製回報）
    }

    public static Result read(Context c) {
        Result r = new Result();
        r.diag.append("model=").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            .append(" sdk=").append(android.os.Build.VERSION.SDK_INT).append('\n');
        if (readSamsung(c, r.alarms, r.diag) && !r.alarms.isEmpty()) { r.fullList = true; return r; }
        Alarm next = readNext(c, r.diag);
        if (next != null) r.alarms.add(next);
        return r;
    }

    static boolean readSamsung(Context c, List<Alarm> out, StringBuilder diag) {
        String[] uris = { "content://com.samsung.sec.android.clockpackage/alarm", "content://com.sec.android.app.clockpackage/alarm" };
        for (String u : uris) {
            try (Cursor cur = c.getContentResolver().query(Uri.parse(u), null, null, null, null)) {
                if (cur == null) { diag.append(u).append(": null\n"); continue; }
                diag.append(u).append(": rows=").append(cur.getCount()).append(" cols=").append(java.util.Arrays.toString(cur.getColumnNames())).append('\n');
                int iTime = cur.getColumnIndex("alarmtime"), iActive = cur.getColumnIndex("active"),
                    iRep = cur.getColumnIndex("repeattype"), iName = cur.getColumnIndex("name");
                if (iTime < 0) continue;
                while (cur.moveToNext()) {
                    if (cur.getPosition() < 8) {
                        diag.append("  #").append(cur.getPosition()).append(':');
                        for (int k = 0; k < cur.getColumnCount(); k++) {
                            String col = cur.getColumnName(k);
                            if (col.contains("sound") || col.contains("uri") || col.contains("tts")) continue;
                            String v;
                            try { v = cur.getType(k) == Cursor.FIELD_TYPE_BLOB ? "<blob>" : cur.getString(k); } catch (Exception e) { v = "?"; }
                            if (v != null && v.length() > 30) v = v.substring(0, 30);
                            diag.append(' ').append(col).append('=').append(v);
                        }
                        if (iRep >= 0) diag.append(" rep=0x").append(Integer.toHexString(cur.getInt(iRep)));
                        diag.append('\n');
                    }
                    int t = cur.getInt(iTime);  // HHmm，例如 730 = 07:30
                    Alarm a = Alarm.createNew();
                    a.id = System.currentTimeMillis() + out.size();
                    a.hour = Math.max(0, Math.min(23, t / 100));
                    a.minute = Math.max(0, Math.min(59, t % 100));
                    a.label = iName >= 0 && !cur.isNull(iName) ? cur.getString(iName) : "";
                    a.days = iRep >= 0 ? samsungDays(cur.getInt(iRep)) : 0;
                    a.enabled = iActive < 0 || cur.getInt(iActive) != 0;
                    out.add(a);
                }
                return true;
            } catch (Exception e) { diag.append(u).append(": ").append(e).append('\n'); }  // 沒有權限或不是三星時鐘
        }
        return false;
    }

    /** 三星的重複設定：每天占 4 bits，最高位是星期日、依序到星期六，最低 4 bits 是「每週重複」旗標 */
    static int samsungDays(int rep) {
        if ((rep & 0xF) == 0) return 0;
        int mask = 0;
        for (int d = 0; d < 7; d++) if (((rep >>> ((7 - d) * 4)) & 0xF) != 0) mask |= 1 << d;
        return mask;
    }

    /** 系統只公開「下一個要響的鬧鐘」：時間和哪個 App 設的 */
    static Alarm readNext(Context c, StringBuilder diag) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        AlarmManager.AlarmClockInfo info = am == null ? null : am.getNextAlarmClock();
        PendingIntent show = info == null ? null : info.getShowIntent();
        diag.append("next=").append(info == null ? "null" : new java.util.Date(info.getTriggerTime()) + " by " + (show == null ? "?" : show.getCreatorPackage())).append('\n');
        if (info == null) return null;
        String pkg = show == null ? null : show.getCreatorPackage();
        if (c.getPackageName().equals(pkg)) return null; // 是自己設的
        // 只收時鐘 App 設的（例如三星「模式與例行程序」也會登記下一個鬧鐘，那不是使用者的鬧鐘）
        if (pkg != null && !pkg.toLowerCase(java.util.Locale.ROOT).contains("clock")) { diag.append("  skip: not a clock app\n"); return null; }
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(info.getTriggerTime());
        Alarm a = Alarm.createNew();
        a.hour = k.get(Calendar.HOUR_OF_DAY);
        a.minute = k.get(Calendar.MINUTE);
        a.label = "";
        return a;
    }

    /** 已經有同時間、同重複的鬧鐘就算重複 */
    public static boolean exists(List<Alarm> list, Alarm a) {
        for (Alarm x : list) if (x.hour == a.hour && x.minute == a.minute && x.days == a.days) return true;
        return false;
    }
}
