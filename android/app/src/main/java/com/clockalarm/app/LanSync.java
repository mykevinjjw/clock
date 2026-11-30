package com.clockalarm.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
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
 * 區網同步：在一台裝置關掉／貪睡鬧鐘，同一個區網、配對碼相同的其他裝置上
 * 同時在響的鬧鐘也會跟著關掉／貪睡。格式與電腦版 LanSync.cs 相同（UDP 廣播 port 47321，HMAC-SHA256 驗證）。
 * 手機只在響鈴時才接收（省電），送出的一方會在 60 秒內重送，晚幾秒開始響的裝置也收得到。
 */
final class LanSync {
    interface Listener { void on(String type, String hm); }

    static final int PORT = 47321;
    private static final String DEV = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private static final Set<String> seen = Collections.synchronizedSet(new HashSet<>());
    private static DatagramSocket rx;
    private static WifiManager.MulticastLock lock;

    private LanSync() {}

    static boolean enabled(Context c) { return Store.prefs(c).getBoolean("lanSync", false) && !code(c).isEmpty(); }
    static String code(Context c) { return Store.prefs(c).getString("lanCode", ""); }

    static String newCode() { return String.valueOf(100000 + new SecureRandom().nextInt(900000)); }

    /** 開始接收（響鈴時呼叫）；收到的動作在主執行緒回呼 */
    static synchronized void listen(Context c, Listener l) {
        stop();
        if (!enabled(c)) return;
        final String key = code(c);
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) { lock = wm.createMulticastLock("clock:lansync"); lock.setReferenceCounted(false); lock.acquire(); }
            DatagramSocket s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.setBroadcast(true);
            s.bind(new InetSocketAddress(PORT));
            rx = s;
            Handler main = new Handler(Looper.getMainLooper());
            new Thread(() -> {
                byte[] buf = new byte[512];
                while (rx == s) {
                    try {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        s.receive(p);
                        String[] r = parse(new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8), key);
                        if (r != null) main.post(() -> l.on(r[0], r[1]));
                    } catch (Exception e) {
                        if (rx != s) return;
                    }
                }
            }, "LanSync").start();
        } catch (Exception e) {
            stop();
        }
    }

    static synchronized void stop() {
        DatagramSocket s = rx;
        rx = null;
        if (s != null) s.close();
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
    }

    /** 廣播這台裝置的動作（60 秒內每 2 秒重送） */
    static void send(Context c, String type, long ringStarted) {
        if (!enabled(c)) return;
        final String key = code(c);
        final String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        seen.add(nonce);
        final String hm = Sched.hm(ringStarted);
        new Thread(() -> {
            try (DatagramSocket u = new DatagramSocket()) {
                u.setBroadcast(true);
                for (int i = 0; i < 30; i++) {
                    String body = "CLK1|" + type + "|" + hm + "|" + System.currentTimeMillis() + "|" + nonce + "|" + DEV;
                    byte[] b = (body + "|" + mac(key, body)).getBytes(StandardCharsets.UTF_8);
                    for (InetAddress a : targets()) {
                        try { u.send(new DatagramPacket(b, b.length, a, PORT)); } catch (Exception ignored) {}
                    }
                    Thread.sleep(2000);
                }
            } catch (Exception ignored) {}
        }, "LanSyncSend").start();
    }

    static String mac(String key, String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.encodeToString(m.doFinal(body.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }

    /** 驗證並解析訊息，回傳 {type, hm}，不合格回傳 null */
    static String[] parse(String s, String key) {
        String[] p = s.split("\\|", -1);
        if (p.length != 7 || !"CLK1".equals(p[0]) || DEV.equals(p[5])) return null;
        String body = p[0] + "|" + p[1] + "|" + p[2] + "|" + p[3] + "|" + p[4] + "|" + p[5];
        if (!java.security.MessageDigest.isEqual(mac(key, body).getBytes(StandardCharsets.UTF_8), p[6].getBytes(StandardCharsets.UTF_8))) return null;
        long ts;
        try { ts = Long.parseLong(p[3]); } catch (NumberFormatException e) { return null; }
        if (Math.abs(System.currentTimeMillis() - ts) > 5 * 60000) return null;
        if (!seen.add(p[4])) return null;
        if (seen.size() > 500) seen.clear();
        if (!"dismiss".equals(p[1]) && !"snooze".equals(p[1])) return null;
        return new String[]{p[1], p[2]};
    }

    /** 全域廣播＋每張網卡的子網路廣播位址 */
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

    /** 兩個「HH:mm」相差幾分鐘以內（跨午夜也算） */
    static boolean near(String a, String b, int minutes) {
        try {
            int x = Integer.parseInt(a.substring(0, 2)) * 60 + Integer.parseInt(a.substring(3, 5));
            int y = Integer.parseInt(b.substring(0, 2)) * 60 + Integer.parseInt(b.substring(3, 5));
            int d = Math.abs(x - y);
            return Math.min(d, 1440 - d) <= minutes;
        } catch (Exception e) { return false; }
    }
}
