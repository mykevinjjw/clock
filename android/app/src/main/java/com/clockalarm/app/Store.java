package com.clockalarm.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 資料存放：鬧鐘清單、設定、計時器/碼錶狀態（SharedPreferences）與匯入的音樂（App 資料夾） */
public final class Store {
    private Store() {}

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("clock", Context.MODE_PRIVATE);
    }

    // ---------- 鬧鐘 ----------
    public static synchronized List<Alarm> alarms(Context c) {
        List<Alarm> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("alarms", "[]"));
            for (int i = 0; i < a.length(); i++) list.add(Alarm.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignored) {}
        return list;
    }

    public static synchronized void saveAlarms(Context c, List<Alarm> list) {
        JSONArray a = new JSONArray();
        try { for (Alarm x : list) a.put(x.toJson()); } catch (JSONException ignored) {}
        prefs(c).edit().putString("alarms", a.toString()).commit();
    }

    public static Alarm find(List<Alarm> list, long id) {
        for (Alarm a : list) if (a.id == id) return a;
        return null;
    }

    /** 更新（或新增）一個鬧鐘並存檔 */
    public static synchronized void put(Context c, Alarm a) {
        List<Alarm> list = alarms(c);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id == a.id) { list.set(i, a); found = true; }
        if (!found) list.add(a);
        saveAlarms(c, list);
    }

    // ---------- 設定 ----------
    public static int snoozeMin(Context c) { return prefs(c).getInt("snoozeMin", 5); }
    public static boolean maxVolume(Context c) { return prefs(c).getBoolean("maxVolume", false); }
    public static boolean vibrate(Context c) { return prefs(c).getBoolean("vibrate", true); }
    public static int accent(Context c) { return prefs(c).getInt("accent", 0xFF4F9CFF); }
    public static String timerSound(Context c) { return prefs(c).getString("timerSound", "tone:digital"); }

    // ---------- 匯入的音樂 ----------
    public static File musicDir(Context c) {
        File d = new File(c.getFilesDir(), "music");
        d.mkdirs();
        return d;
    }

    public static List<String> musicFiles(Context c) {
        String[] n = musicDir(c).list();
        List<String> list = new ArrayList<>(n == null ? new ArrayList<>() : Arrays.asList(n));
        list.sort(String.CASE_INSENSITIVE_ORDER);
        return list;
    }

    /** 鈴聲 id（tone:key / file:name）對應的實際檔案 */
    public static File soundFile(Context c, String id) {
        if (id != null && id.startsWith("file:")) {
            File f = new File(musicDir(c), id.substring(5));
            if (f.exists()) return f;
        }
        String key = id != null && id.startsWith("tone:") ? id.substring(5) : "classic";
        return Tones.ensure(c, key);
    }

    public static String soundName(Context c, String id) {
        if (id != null && id.startsWith("file:")) {
            File f = new File(musicDir(c), id.substring(5));
            if (f.exists()) {
                String n = f.getName();
                int dot = n.lastIndexOf('.');
                return dot > 0 ? n.substring(0, dot) : n;
            }
        }
        Tones.Info i = id != null && id.startsWith("tone:") ? Tones.get(id.substring(5)) : null;
        return i != null ? i.name : Tones.get("classic").name;
    }
}
