package com.clockalarm.app;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Calendar;

/** 一個鬧鐘 */
public final class Alarm {
    public long id;
    public int hour = 7, minute = 0;
    public String label = "";
    public int days = 0;            // bit d = 星期 d（0=日 … 6=六）；0 = 只響一次
    public String sound = "tone:firebell";
    public double volume = 0.6;     // 0.05 ~ 1
    public boolean fadeIn = false;
    public int snoozeLimit = -1;    // -1 = 不限
    public int snoozeCount = 0;
    public boolean enabled = true;
    public long snoozeUntil = 0;    // 貪睡到何時（毫秒），0 = 沒有
    public String skipDate = "";    // 跳過哪一天 yyyy-MM-dd

    public static Alarm createNew() {
        Alarm a = new Alarm();
        a.id = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        c.add(Calendar.HOUR_OF_DAY, 1);
        a.hour = c.get(Calendar.HOUR_OF_DAY);
        a.minute = 0;
        return a;
    }

    public boolean hasDay(int d) { return (days & (1 << d)) != 0; }
    public boolean repeating() { return days != 0; }
    public String displayLabel() { return label == null || label.isEmpty() ? "鬧鐘" : label; }
    public String hm() { return Sched.two(hour) + ":" + Sched.two(minute); }

    public Alarm copy() {
        try { return fromJson(toJson()); } catch (JSONException e) { throw new RuntimeException(e); }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id); o.put("hour", hour); o.put("minute", minute); o.put("label", label);
        o.put("days", days); o.put("sound", sound); o.put("volume", volume); o.put("fadeIn", fadeIn);
        o.put("snoozeLimit", snoozeLimit); o.put("snoozeCount", snoozeCount); o.put("enabled", enabled);
        o.put("snoozeUntil", snoozeUntil); o.put("skipDate", skipDate);
        return o;
    }

    public static Alarm fromJson(JSONObject o) {
        Alarm a = new Alarm();
        a.id = o.optLong("id", System.currentTimeMillis());
        a.hour = Math.max(0, Math.min(23, o.optInt("hour", 7)));
        a.minute = Math.max(0, Math.min(59, o.optInt("minute", 0)));
        a.label = o.optString("label", "");
        a.days = o.optInt("days", 0) & 0x7F;
        a.sound = o.optString("sound", "tone:firebell");
        a.volume = o.optDouble("volume", 0.6);
        if (!(a.volume > 0 && a.volume <= 1)) a.volume = 0.6;
        a.fadeIn = o.optBoolean("fadeIn", false);
        a.snoozeLimit = o.optInt("snoozeLimit", -1);
        a.snoozeCount = o.optInt("snoozeCount", 0);
        a.enabled = o.optBoolean("enabled", true);
        a.snoozeUntil = o.optLong("snoozeUntil", 0);
        a.skipDate = o.optString("skipDate", "");
        return a;
    }
}
