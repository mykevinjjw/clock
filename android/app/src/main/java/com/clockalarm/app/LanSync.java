package com.clockalarm.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 區網同步（與電腦版 LanSync.cs 格式相同：UDP 廣播 port 47321，配對碼 HMAC-SHA256 驗證）
 * - 響鈴中的裝置每 2 秒廣播 ring（target = 這次響鈴 id），結束時廣播 stopped
 * - 其他裝置收到 ring 就跳出通知，按「關閉／貪睡」送 dismiss／snooze（target = 那次響鈴 id）
 * - 自己關掉鬧鐘時也送 target = "*"，同時間在響的其他裝置一起處理
 * 訊息：CLK2|type|HH:mm|時間戳|nonce|裝置id|target|裝置名稱|標籤|HMAC
 */
final class LanSync {
    static final class Msg { String type, hm, dev, target, name, label; }
    interface Listener { void on(Msg m); }

    static final int PORT = 47321;
    static final String DEV = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private static final Set<String> seen = Collections.synchronizedSet(new HashSet<>());
    private static DatagramSocket rx;
    private static WifiManager.MulticastLock lock;
    private static int users;
    private static String key = "";
    /** 響鈴中的服務處理 dismiss／snooze */
    static Listener ringHandler;
    /** 背景服務處理 ring／stopped（顯示「某某正在響」） */
    static Listener remoteHandler;

    private LanSync() {}

    static boolean enabled(Context c) { return Store.prefs(c).getBoolean("lanSync", false) && !code(c).isEmpty(); }
    static String code(Context c) { return Store.prefs(c).getString("lanCode", ""); }
    static String newCode() { return String.valueOf(100000 + new SecureRandom().nextInt(900000)); }
    static String newId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /** 開始接收（可以多個使用者共用，最後一個 release 才關） */
    static synchronized void acquire(Context c) {
        users++;
        if (rx == null) open(c);
    }

    static synchronized void release() {
        users = Math.max(0, users - 1);
        if (users == 0) close();
    }

    /** 配對碼改了：重新開 */
    static synchronized void restart(Context c) {
        if (rx == null) return;
        close();
        open(c);
    }

    private static void open(Context c) {
        if (!enabled(c)) return;
        key = code(c);
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) { lock = wm.createMulticastLock("clock:lansync"); lock.setReferenceCounted(false); lock.acquire(); }
            DatagramSocket s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.setBroadcast(true);
            s.bind(new InetSocketAddress(PORT));
            rx = s;
            final String k = key;
            Handler main = new Handler(Looper.getMainLooper());
            new Thread(() -> {
                byte[] buf = new byte[1024];
                while (rx == s) {
                    try {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        s.receive(p);
                        Msg m = parse(new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8), k);
                        if (m == null) continue;
                        main.post(() -> {
                            Listener l = ("ring".equals(m.type) || "stopped".equals(m.type)) ? remoteHandler : ringHandler;
                            if (l != null) l.on(m);
                        });
                    } catch (Exception e) {
                        if (rx != s) return;
                    }
                }
            }, "LanSync").start();
        } catch (Exception e) {
            close();
        }
    }

    private static void close() {
        DatagramSocket s = rx;
        rx = null;
        if (s != null) s.close();
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
    }

    static String deviceName(Context c) {
        String n = null;
        try { n = Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) {}
        if (n == null || n.isEmpty()) n = Build.MODEL;
        return n;
    }

    /** 廣播；repeats 次、間隔 intervalMs（同一個 nonce，對方只處理一次） */
    static void send(Context c, String type, String hm, String target, String label, int repeats, long intervalMs) {
        if (!enabled(c)) return;
        final String k = code(c), name = clean(deviceName(c)), lb = clean(label);
        final String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        seen.add(nonce);
        new Thread(() -> {
            try (DatagramSocket u = new DatagramSocket()) {
                u.setBroadcast(true);
                for (int i = 0; i < repeats; i++) {
                    String body = "CLK2|" + type + "|" + hm + "|" + System.currentTimeMillis() + "|" + nonce + "|" + DEV + "|" + target + "|" + name + "|" + lb;
                    byte[] b = (body + "|" + mac(k, body)).getBytes(StandardCharsets.UTF_8);
                    for (InetAddress a : targets()) {
                        try { u.send(new DatagramPacket(b, b.length, a, PORT)); } catch (Exception ignored) {}
                    }
                    if (i < repeats - 1) Thread.sleep(intervalMs);
                }
            } catch (Exception ignored) {}
        }, "LanSyncSend").start();
    }

    static String clean(String s) {
        s = s == null ? "" : s.replace('|', '/').replace('\n', ' ').replace('\r', ' ');
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    static String mac(String k, String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(k.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.encodeToString(m.doFinal(body.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    static Msg parse(String s, String k) {
        String[] p = s.split("\\|", -1);
        if (p.length != 10 || !"CLK2".equals(p[0]) || DEV.equals(p[5])) return null;
        StringBuilder body = new StringBuilder(p[0]);
        for (int i = 1; i < 9; i++) body.append('|').append(p[i]);
        if (!java.security.MessageDigest.isEqual(mac(k, body.toString()).getBytes(StandardCharsets.UTF_8), p[9].getBytes(StandardCharsets.UTF_8))) return null;
        long ts;
        try { ts = Long.parseLong(p[3]); } catch (NumberFormatException e) { return null; }
        if (Math.abs(System.currentTimeMillis() - ts) > 5 * 60000) return null;
        if (!seen.add(p[4])) return null;
        if (seen.size() > 2000) seen.clear();
        if (!"ring".equals(p[1]) && !"stopped".equals(p[1]) && !"dismiss".equals(p[1]) && !"snooze".equals(p[1])) return null;
        Msg m = new Msg();
        m.type = p[1]; m.hm = p[2]; m.dev = p[5]; m.target = p[6]; m.name = p[7]; m.label = p[8];
        return m;
    }

    static List<InetAddress> targets() {
        List<InetAddress> r = new ArrayList<>();
        try { r.add(InetAddress.getByName("255.255.255.255")); } catch (Exception ignored) {}
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null && !r.contains(b)) r.add(b);
                }
            }
        } catch (Exception ignored) {}
        return r;
    }

    static boolean near(String a, String b, int minutes) {
        try {
            int x = Integer.parseInt(a.substring(0, 2)) * 60 + Integer.parseInt(a.substring(3, 5));
            int y = Integer.parseInt(b.substring(0, 2)) * 60 + Integer.parseInt(b.substring(3, 5));
            int d = Math.abs(x - y);
            return Math.min(d, 1440 - d) <= minutes;
        } catch (Exception e) { return false; }
    }
}
