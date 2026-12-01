package com.clockalarm.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 從 GitHub Releases 檢查並安裝新版（電腦版 Updater.cs 的手機版）。
 * 安裝用系統的 PackageInstaller：系統會跳出確認畫面，第一次會要求允許「安裝不明應用程式」。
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

    public interface Progress { void on(int percent); }

    /** 下載 APK 交給系統安裝（背景執行緒）。之後系統會跳出確認畫面。 */
    public static void install(Context c, Release r, Progress progress) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            HttpURLConnection h = open(r.apkUrl);
            try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("clock.apk", 0, -1)) {
                long total = h.getContentLengthLong() > 0 ? h.getContentLengthLong() : r.size, done = 0;
                byte[] buf = new byte[65536];
                int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    int p = total > 0 ? (int) (done * 100 / total) : 0;
                    if (p != last) { last = p; progress.on(p); }
                }
                s.fsync(out);
            } finally { h.disconnect(); }
            Intent cb = new Intent(c, Result.class);
            PendingIntent pend = PendingIntent.getBroadcast(c, 77, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        } catch (Exception e) {
            try { pi.abandonSession(id); } catch (Exception ignored) {}
            throw e;
        }
    }

    /** 系統安裝的結果：需要使用者確認就跳出確認畫面 */
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @SuppressWarnings("deprecation") Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(confirm); }
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c, "更新沒有完成" + (msg == null ? "" : "：" + msg), Toast.LENGTH_LONG).show();
            }
        }
    }
}
