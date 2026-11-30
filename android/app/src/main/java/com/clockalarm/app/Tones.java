package com.clockalarm.app;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Random;

/**
 * 內建鈴聲：全部由程式即時合成（正弦/方波/鋸齒波），沒有使用任何錄音，無版權問題。
 * 第一次需要時產生 WAV 檔放在 App 的檔案資料夾。與電腦版的聲音相同。
 */
public final class Tones {
    public static final class Info {
        public final String key, name; public final boolean loud; final double period;
        Info(String k, String n, boolean l, double p) { key = k; name = n; loud = l; period = p; }
    }

    public static final Info[] ALL = {
        new Info("beep4", "傳統電子鬧鐘", true, 1.0),
        new Info("twinbell", "傳統雙鈴鬧鐘", true, 1.0),
        new Info("firebell", "消防警鈴", true, 1.8),
        new Info("harsh", "刺耳警報", true, 1.0),
        new Info("siren", "急促警笛", true, 1.0),
        new Info("airraid", "防空警報", true, 4.0),
        new Info("klaxon", "潛艇警報", true, 1.2),
        new Info("classic", "經典嗶嗶", false, 1.0),
        new Info("digital", "電子鬧鈴", false, 1.1),
        new Info("bell", "清脆鈴鐺", false, 2.4),
        new Info("melody", "晨光旋律", false, 3.2),
        new Info("chime", "柔和風鈴", false, 2.0),
        new Info("birds", "清晨鳥鳴", false, 2.2),
        new Info("winstyle", "Windows 風", false, 4.0),
        new Info("marimba", "晨間木琴", false, 2.4),
        new Info("xylo", "清脆木琴", false, 1.6),
        new Info("ascend", "漸升音階", false, 3.0),
        new Info("pulse", "數位和弦", false, 1.5),
    };

    static final int SR = 44100;
    static final String VER = "v1";
    static final int SINE = 0, SQUARE = 1, TRI = 2, SAW = 3;

    private Tones() {}

    public static Info get(String key) {
        for (Info i : ALL) if (i.key.equals(key)) return i;
        return null;
    }

    public static File fileOf(Context c, String key) {
        return new File(new File(c.getFilesDir(), "tones"), key + "_" + VER + ".wav");
    }

    /** 確保某個鈴聲檔存在（不存在就合成） */
    public static synchronized File ensure(Context c, String key) {
        Info info = get(key);
        if (info == null) info = get("classic");
        File f = fileOf(c, info.key);
        if (!f.exists() || f.length() < 1000) {
            f.getParentFile().mkdirs();
            try { writeWav(f, render(info)); } catch (IOException ignored) {}
        }
        return f;
    }

    public static void ensureAll(Context c) { for (Info i : ALL) ensure(c, i.key); }

    // ---------- 合成 ----------
    interface Fn { double at(double t); }

    static double wave(int w, double ph) {
        switch (w) {
            case SQUARE: return Math.sin(ph) >= 0 ? 1 : -1;
            case TRI: return 2 / Math.PI * Math.asin(Math.sin(ph));
            case SAW: { double x = ph / (2 * Math.PI); return 2 * (x - Math.floor(x)) - 1; }
            default: return Math.sin(ph);
        }
    }

    static void osc(float[] b, double start, double dur, Fn freq, int w, double gain, double attack, boolean decay) {
        int s0 = (int) (start * SR), n = (int) (dur * SR);
        double ph = 0;
        for (int i = 0; i < n; i++) {
            int idx = s0 + i;
            if (idx >= b.length) break;
            double t = (double) i / SR;
            ph += 2 * Math.PI * freq.at(t) / SR;
            double env = decay
                ? (t < attack ? gain * t / attack : gain * Math.pow(0.0001 / gain, (t - attack) / (dur - attack)))
                : gain * Math.min(1, Math.min(t / 0.03, (dur - t) / 0.05));
            b[idx] += (float) (wave(w, ph) * env);
        }
    }

    static void note(float[] b, double t, double f, double dur, int w, double gain, double attack) {
        osc(b, t, dur, x -> f, w, gain, attack, true);
    }

    static void chirp(float[] b, double t, double f1, double f2, double dur, double gain) {
        osc(b, t, dur, x -> f1 * Math.pow(f2 / f1, x / dur), SINE, gain, 0.01, true);
    }

    /** 木琴／馬林巴：短促的敲擊加上高泛音 */
    static void mallet(float[] b, double t, double f, double g) {
        note(b, t, f, .9, SINE, .3 * g, .002);
        note(b, t, f * 4, .18, SINE, .07 * g, .001);
        note(b, t, f * 9.2, .04, SINE, .03 * g, .001);
    }

    /** 電鋼琴：基音＋八度泛音＋一點鐘聲般的高泛音 */
    static void epiano(float[] b, double t, double f) {
        note(b, t, f, 1.4, SINE, .25, .003);
        note(b, t, f * 2, .6, SINE, .08, .002);
        note(b, t, f * 4, .2, SINE, .03, .001);
    }

    static void strike(float[] b, double t, double f) {
        note(b, t, f, 2.2, SINE, .32, .002);
        note(b, t, f * 2.76, 1.2, SINE, .1, .002);
        note(b, t, f * 5.4, .6, SINE, .05, .002);
    }

    /** 分段線性頻率：lin(t0,f0, t1,f1, ...) */
    static Fn lin(double... p) {
        return t -> {
            for (int i = 0; i + 3 < p.length; i += 2)
                if (t <= p[i + 2]) return p[i + 2] <= p[i] ? p[i + 3] : p[i + 1] + (p[i + 3] - p[i + 1]) * (t - p[i]) / (p[i + 2] - p[i]);
            return p[p.length - 1];
        };
    }

    static void play(String key, float[] b, double t, Random rnd) {
        switch (key) {
            case "classic":
                for (double o : new double[]{0, .18, .36}) note(b, t + o, 880, .14, SQUARE, .18, .005);
                break;
            case "digital":
                for (double o : new double[]{0, .1, .45, .55}) note(b, t + o, 1046, .07, SQUARE, .16, .005);
                break;
            case "bell":
                strike(b, t, 880); strike(b, t + 1.1, 659);
                break;
            case "melody": {
                double[][] seq = {{523, 0}, {659, .25}, {784, .5}, {1047, .75}, {880, 1.3}, {784, 1.55}, {659, 1.8}, {784, 2.05}};
                for (double[] s : seq) {
                    note(b, t + s[1], s[0], .6, TRI, .25, .005);
                    note(b, t + s[1], s[0] * 4, .12, SINE, .04, .005);
                }
                break;
            }
            case "beep4":
                // 最常見的電子鬧鐘：蜂鳴片「嗶嗶嗶嗶」四聲一組
                for (int i = 0; i < 4; i++) {
                    int s0 = (int) ((t + i * .125) * SR), n = (int) (.07 * SR), r = (int) (.002 * SR);
                    for (int k = 0; k < n && s0 + k < b.length; k++) {
                        double ph = 2 * Math.PI * 4000 * k / SR, env = Math.min(1, Math.min((double) k / r, (double) (n - k) / r));
                        b[s0 + k] += (float) ((.7 * Math.sin(ph) + .3 * Math.signum(Math.sin(ph))) * .5 * env);
                    }
                }
                break;
            case "twinbell":
                // 老式雙鈴鬧鐘：小鐵鎚在兩個鈴之間來回敲，每秒約 22 下
                for (int i = 0; i < 22; i++) {
                    double tt = t + i * 0.0455 + (rnd.nextDouble() - .5) * .004;
                    double f = i % 2 == 0 ? 1850 : 2150, g = .85 + rnd.nextDouble() * .3;
                    note(b, tt, f, .45, SINE, .3 * g, .0008);
                    note(b, tt, f * 2.41, .22, SINE, .13 * g, .0006);
                    note(b, tt, f * 3.93, .1, SINE, .07 * g, .0005);
                    note(b, tt, f * 5.62, .05, SINE, .04 * g, .0004);
                    int s0 = (int) (tt * SR);   // 鐵鎚敲到的「喀」聲
                    for (int k = 0; k < 200 && s0 + k < b.length; k++) b[s0 + k] += (float) ((rnd.nextDouble() * 2 - 1) * .12 * g * Math.exp(-k / 40.0));
                }
                break;
            case "chime": {
                double[] sc = {1047, 1175, 1319, 1568, 1760, 2093};
                for (int i = 0; i < 3; i++) note(b, t + rnd.nextDouble() * 1.6, sc[rnd.nextInt(sc.length)], 1.8, SINE, .14, .003);
                break;
            }
            case "winstyle": {
                // Windows 風格（原創旋律）：開頭一小段高音閃亮聲，接著溫暖的電鋼琴 F 大調琶音
                for (int i = 0; i < 10; i++) note(b, t + i * .04, i % 2 == 0 ? 2637 : 2794, .25, SINE, .05 * (1 - i * .07), .002);
                note(b, t + .45, 175, 2.4, SINE, .12, .02); note(b, t + .45, 262, 2.4, SINE, .08, .02);
                note(b, t + 1.65, 233, 2.0, SINE, .12, .02); note(b, t + 1.65, 349, 2.0, SINE, .07, .02);
                double[][] seq = {{349, .45}, {440, .6}, {523, .75}, {659, .9}, {523, 1.2}, {440, 1.35},
                                  {392, 1.65}, {466, 1.8}, {587, 1.95}, {698, 2.1}, {659, 2.5}, {523, 2.65}, {440, 2.95}};
                for (double[] s : seq) epiano(b, t + s[1], s[0]);
                break;
            }
            case "marimba":
                for (double[] s : new double[][]{{523, 0}, {659, .18}, {784, .36}, {1047, .54}, {784, .9}, {1047, 1.08}}) mallet(b, t + s[1], s[0], 1);
                break;
            case "xylo":
                for (double[] s : new double[][]{{1568, 0}, {1319, .15}, {1568, .3}, {1760, .6}, {1568, .75}}) mallet(b, t + s[1], s[0], .9);
                break;
            case "ascend": {
                double[] sc = {523, 587, 659, 698, 784, 880, 988, 1047};
                for (int i = 0; i < sc.length; i++) mallet(b, t + i * .25, sc[i], .5 + .07 * i);
                break;
            }
            case "pulse":
                for (double o : new double[]{0, .25}) { note(b, t + o, 1319, .5, SINE, .22, .002); note(b, t + o, 1976, .4, SINE, .16, .002); note(b, t + o, 2637, .15, SINE, .05, .001); }
                break;
            case "birds":
                for (double o : new double[]{0, .13, .26}) chirp(b, t + o, 2600, 4200, .08, .18);
                for (double o : new double[]{1.0, 1.2}) chirp(b, t + o, 3600, 2200, .14, .14);
                break;
            case "firebell":
                for (int i = 0; i < 26; i++) {
                    double tt = t + i * 0.055;
                    note(b, tt, 1250, .07, SINE, .3, .001);
                    note(b, tt, 1250 * 2.42, .07, SINE, .16, .001);
                    note(b, tt, 1250 * 3.9, .07, SINE, .1, .001);
                    note(b, tt, 1250 * 5.6, .07, SINE, .06, .001);
                }
                break;
            case "harsh":
                for (int i = 0; i < 8; i++) {
                    double f = i % 2 == 1 ? 1480 : 1020;
                    note(b, t + i * .12, f, .1, SQUARE, .22, .002);
                    note(b, t + i * .12, f * 1.012, .1, SQUARE, .16, .002);
                }
                break;
            case "siren":
                for (double d : new double[]{0, 7}) osc(b, t, 1, lin(0, 650 + d, .5, 1400 + d, 1, 650 + d), SAW, .14, 0, false);
                break;
            case "airraid":
                for (double d : new double[]{0, 5, -6}) osc(b, t, 4, lin(0, 320 + d, 1.8, 980 + d, 2.2, 980 + d, 4, 320 + d), SAW, .12, 0, false);
                break;
            case "klaxon":
                for (double d : new double[]{0, 4}) osc(b, t, .75, lin(0, 180 + d, .75, 520 + d), SAW, .2, 0, false);
                break;
        }
    }

    /** 產生約 8 秒、可無縫循環的音訊 */
    static float[] render(Info info) {
        int reps = (int) Math.ceil(8.0 / info.period);
        int L = (int) (reps * info.period * SR);
        float[] b = new float[L + 5 * SR];
        Random rnd = new Random(7);
        for (int r = 0; r < reps; r++) play(info.key, b, r * info.period + 0.02, rnd);
        float[] o = new float[L];
        for (int k = 0; k < b.length; k++) o[k % L] += b[k]; // 尾音繞回開頭，循環時不會斷掉
        float peak = 0;
        for (float v : o) peak = Math.max(peak, Math.abs(v));
        float g = peak > 0 ? 0.89f / peak : 1;
        for (int k = 0; k < L; k++) o[k] *= g;
        return o;
    }

    static void writeWav(File f, float[] s) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        int bytes = s.length * 2;
        try (OutputStream w = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16)) {
            w.write(new byte[]{'R', 'I', 'F', 'F'}); i32(w, 36 + bytes);
            w.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            i32(w, 16); i16(w, 1); i16(w, 1); i32(w, SR); i32(w, SR * 2); i16(w, 2); i16(w, 16);
            w.write(new byte[]{'d', 'a', 't', 'a'}); i32(w, bytes);
            for (float v : s) i16(w, (int) Math.max(-32767, Math.min(32767, v * 32767)));
        }
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) throw new IOException("rename failed");
    }

    static void i32(OutputStream w, int v) throws IOException {
        w.write(v); w.write(v >> 8); w.write(v >> 16); w.write(v >> 24);
    }

    static void i16(OutputStream w, int v) throws IOException {
        w.write(v); w.write(v >> 8);
    }
}
