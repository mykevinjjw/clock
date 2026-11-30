package com.clockalarm.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.List;

/** 系統叫醒時（鬧鐘/計時器到點）以及開機、改時間時，重新排程 */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String action = intent.getAction();
        if (Sched.ACTION_TIMER.equals(action)) {
            long end = Store.prefs(c).getLong("timerEnd", 0);
            if (end > 0 && end <= System.currentTimeMillis() + 2000) {
                Store.prefs(c).edit().remove("timerEnd").remove("timerRemain").commit();
                RingService.start(c, true, 0);
            }
            return;
        }
        if (Sched.ACTION_ALARM.equals(action)) {
            fireDue(c);
            return;
        }
        // 開機、App 更新、改時間或時區：重新排程
        Sched.scheduleAlarms(c);
        if (!Intent.ACTION_TIME_CHANGED.equals(action) && !Intent.ACTION_TIMEZONE_CHANGED.equals(action)) LanService.sync(c);
        long end = Store.prefs(c).getLong("timerEnd", 0);
        if (end > 0) {
            if (end <= System.currentTimeMillis()) {
                Store.prefs(c).edit().remove("timerEnd").remove("timerRemain").commit();
                RingService.start(c, true, 0);
            } else Sched.scheduleTimer(c, end);
        }
    }

    /** 找出這次該響的鬧鐘並開始響鈴 */
    static void fireDue(Context c) {
        long at = Store.prefs(c).getLong("pendingAt", 0);
        long now = System.currentTimeMillis();
        List<Alarm> list = Store.alarms(c);
        Alarm ring = null;
        if (at > 0 && at <= now + 5000 && at > now - 15 * 60000) {
            for (Alarm a : list) {
                Long t = Sched.next(a, at - 1);
                if (t != null && t == at) {
                    if (ring == null) ring = a;
                    a.snoozeUntil = 0;
                    if (a.skipDate.compareTo(Sched.dateKey(now)) < 0) a.skipDate = "";
                }
            }
        }
        Store.saveAlarms(c, list);
        Sched.scheduleAlarms(c, Math.max(now, at)); // 不會再排到剛剛響過的同一個時間
        if (ring != null) RingService.start(c, false, ring.id);
    }
}
