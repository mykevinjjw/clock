package com.clockalarm.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 從 GitHub Releases 檢查並安裝新版（電腦版 Updater.cs 的手機版）。
 * 在 App 裡下載 APK，驗證後用 PackageInstaller（工作階段安裝）交給系統安裝：
 *  - 只從 GitHub（https）下載
 *  - 檔案大小、SHA-256（GitHub 提供時）要對
 *  - 套件名稱、版本要對，而且簽章憑證必須跟目前安裝的這個 App 完全一樣
 * 系統仍會跳出確認畫面，由使用者按「更新」。
 */
public final class Updater {
    private Updater() {}

    static final String REPO = "mykevinjjw/clock";
    static final String PAGE = "https://github.com/" + REPO + "/releases";

    public static final class Release { public String version, notes, apkUrl, html, sha256; public boolean pre; public long size; }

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
            String apk = null, sha = null; long size = 0;
            for (int k = 0; as != null && k < as.length(); k++) {
                JSONObject a = as.getJSONObject(k);
                if (a.optString("name").toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                    apk = a.optString("browser_download_url"); size = a.optLong("size");
                    String dg = a.optString("digest", "");
                    sha = dg.startsWith("sha256:") ? dg.substring(7).toLowerCase(java.util.Locale.ROOT) : null;
                }
            }
            if (apk == null) continue;
            if (best == null || compare(v, best.version) > 0) {
                best = new Release();
                best.version = v; best.notes = r.optString("body", ""); best.apkUrl = apk; best.html = r.optString("html_url", PAGE);
                best.pre = pre; best.size = size; best.sha256 = sha;
            }
        }
        return best;
    }

    public interface Progress { void on(long done, long total); }

    static boolean trustedHost(URL u) {
        String h = u.getHost().toLowerCase(java.util.Locale.ROOT);
        return "https".equals(u.getProtocol())
            && (h.equals("github.com") || h.endsWith(".github.com") || h.endsWith(".githubusercontent.com"));
    }

    /** 下載到 App 自己的快取資料夾並驗證；不對就丟例外。不要在主執行緒呼叫。 */
    public static File download(Context c, Release r, Progress p) throws Exception {
        if (!trustedHost(new URL(r.apkUrl))) throw new SecurityException("下載網址不是 GitHub");
        File dir = new File(c.getCacheDir(), "update");
        dir.mkdirs();
        for (File old : dir.listFiles()) old.delete();
        File f = new File(dir, "update.apk");
        HttpURLConnection h = open(r.apkUrl);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long done = 0;
        try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(f)) {
            if (!trustedHost(h.getURL())) throw new SecurityException("下載被轉到 GitHub 以外的網址");
            long total = r.size > 0 ? r.size : h.getContentLengthLong();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n); md.update(buf, 0, n); done += n;
                if (r.size > 0 && done > r.size) throw new SecurityException("檔案比預期大");
                if (p != null) p.on(done, total);
            }
        } finally { h.disconnect(); }
        try {
            if (r.size > 0 && done != r.size) throw new SecurityException("檔案大小不對（下載不完整？）");
            if (r.sha256 != null && !r.sha256.equals(hex(md.digest()))) throw new SecurityException("檔案 SHA-256 不對");
            verify(c, f, r.version);
        } catch (Exception e) { f.delete(); throw e; }
        return f;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x));
        return s.toString();
    }

    @SuppressWarnings("deprecation")
    static void verify(Context c, File f, String version) throws Exception {
        PackageManager pm = c.getPackageManager();
        PackageInfo apk = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (apk == null || apk.signingInfo == null) throw new SecurityException("APK 檔案損壞或沒有簽章");
        if (!c.getPackageName().equals(apk.packageName)) throw new SecurityException("APK 不是這個 App");
        if (!version.equals(apk.versionName)) throw new SecurityException("APK 版本不對");
        PackageInfo me = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (apk.signingInfo.hasMultipleSigners() || me.signingInfo.hasMultipleSigners()) throw new SecurityException("簽章格式不支援");
        if (!sameCerts(apk.signingInfo.getSigningCertificateHistory(), me.signingInfo.getSigningCertificateHistory()))
            throw new SecurityException("APK 的簽章跟目前的 App 不一樣，不安裝");
    }

    static boolean sameCerts(Signature[] a, Signature[] b) {
        if (a == null || b == null || a.length == 0 || b.length == 0) return false;
        // 比對目前使用的簽章憑證（陣列最後一個）
        return Arrays.equals(a[a.length - 1].toByteArray(), b[b.length - 1].toByteArray());
    }

    /** 用 PackageInstaller 工作階段安裝（系統會跳確認畫面）。結果送到 InstallReceiver。 */
    public static void install(Context c, File f) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(c.getPackageName());
        sp.setSize(f.length());
        if (android.os.Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("base.apk", 0, f.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(c, InstallReceiver.class);
            PendingIntent pend = PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            s.commit(pend.getIntentSender());
        } catch (Exception e) {
            try { pi.abandonSession(id); } catch (Exception ignored) {}
            throw e;
        }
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
