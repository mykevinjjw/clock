package com.clockalarm.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 從 GitHub Releases 檢查並安裝新版（電腦版 Updater.cs 的手機版）。
 * 只負責檢查；下載安裝交給瀏覽器和系統（App 不要求安裝權限）。
 */
public final class Updater {
    private Updater() {}

    static final String REPO = "mykevinjjw/clock";
    static final String PAGE = "https://github.com/" + REPO + "/releases";

    public static final class Release { public String version, notes, apkUrl, html; public boolean pre; public long size; }

    public static String current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "0.0.0"; }
    }

    static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestProperty("User-Agent", "Clock-App");
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setInstanceFollowRedirects(true);
        return h;
    }

    /** 有比目前新的版本就回傳，沒有回傳 null；連不上丟例外。不要在主執行緒呼叫。 */
    public static Release check(Context c, boolean beta) throws Exception {
        HttpURLConnection h = open("https://api.github.com/repos/" + REPO + "/releases?per_page=20");
        h.setRequestProperty("Accept", "application/vnd.github+json");
        String json;
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            json = b.toString("UTF-8");
        } finally { h.disconnect(); }
        String cur = current(c);
        Release best = null;
        JSONArray arr = new JSONArray(json);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject r = arr.getJSONObject(i);
            boolean pre = r.optBoolean("prerelease");
            if (r.optBoolean("draft") || (pre && !beta)) continue;
            String v = r.optString("tag_name", "").replaceFirst("^[vV]", "");
            if (v.isEmpty() || compare(v, cur) <= 0) continue;
            JSONArray as = r.optJSONArray("assets");
            String apk = null; long size = 0;
            for (int k = 0; as != null && k < as.length(); k++) {
                JSONObject a = as.getJSONObject(k);
                if (a.optString("name").toLowerCase().endsWith(".apk")) { apk = a.optString("browser_download_url"); size = a.optLong("size"); }
            }
            if (apk == null) continue;
            if (best == null || compare(v, best.version) > 0) {
                best = new Release();
                best.version = v; best.notes = r.optString("body", ""); best.apkUrl = apk; best.html = r.optString("html_url", PAGE);
                best.pre = pre; best.size = size;
            }
        }
        return best;
    }

    /** 1.2.0 > 1.2.0-beta.2 > 1.2.0-beta.1 > 1.1.1 */
    public static int compare(String a, String b) {
        String[] pa = new String[1], pb = new String[1];
        int[] na = parse(a, pa), nb = parse(b, pb);
        for (int i = 0; i < 3; i++) if (na[i] != nb[i]) return Integer.compare(na[i], nb[i]);
        if (pa[0] == null && pb[0] == null) return 0;
        if (pa[0] == null) return 1;
        if (pb[0] == null) return -1;
        String ta = pa[0].substring(pa[0].lastIndexOf('.') + 1), tb = pb[0].substring(pb[0].lastIndexOf('.') + 1);
        try {
            if (pa[0].substring(0, pa[0].length() - ta.length()).equals(pb[0].substring(0, pb[0].length() - tb.length())))
                return Integer.compare(Integer.parseInt(ta), Integer.parseInt(tb));
        } catch (NumberFormatException ignored) {}
        return pa[0].compareTo(pb[0]);
    }

    static int[] parse(String v, String[] pre) {
        v = v == null ? "" : v.trim().replaceFirst("^[vV]", "");
        int dash = v.indexOf('-');
        if (dash >= 0) { pre[0] = v.substring(dash + 1); v = v.substring(0, dash); }
        String[] p = v.split("\\.");
        int[] n = new int[3];
        for (int i = 0; i < 3 && i < p.length; i++) try { n[i] = Integer.parseInt(p[i]); } catch (NumberFormatException ignored) {}
        return n;
    }
}
