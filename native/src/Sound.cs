using System;
using System.Collections.Generic;
using System.IO;
using System.Windows.Media;
using System.Windows.Threading;

namespace Clock
{
    /// <summary>
    /// 內建鈴聲：全部由程式即時合成（正弦/方波/鋸齒波），沒有使用任何錄音，無版權問題。
    /// 第一次啟動時產生 WAV 檔放在 %LOCALAPPDATA%\ClockAlarm\tones。
    /// </summary>
    public static class Tones
    {
        public class Info
        {
            public string Key, Name; public bool Loud; public double Period;
            public Info(string k, string n, bool loud, double p) { Key = k; Name = n; Loud = loud; Period = p; }
        }

        public static readonly Info[] All =
        {
            new Info("beep4",    "傳統電子鬧鐘", true, 1.0),
            new Info("twinbell", "傳統雙鈴鬧鐘", true, 1.0),
            new Info("firebell", "消防警鈴", true, 1.8),
            new Info("harsh",    "刺耳警報", true, 1.0),
            new Info("siren",    "急促警笛", true, 1.0),
            new Info("airraid",  "防空警報", true, 4.0),
            new Info("klaxon",   "潛艇警報", true, 1.2),
            new Info("classic",  "經典嗶嗶", false, 1.0),
            new Info("digital",  "電子鬧鈴", false, 1.1),
            new Info("bell",     "清脆鈴鐺", false, 2.4),
            new Info("melody",   "晨光旋律", false, 3.2),
            new Info("chime",    "柔和風鈴", false, 2.0),
            new Info("birds",    "清晨鳥鳴", false, 2.2),
            new Info("winstyle", "Windows 風", false, 4.0),
            new Info("marimba",  "晨間木琴", false, 2.4),
            new Info("xylo",     "清脆木琴", false, 1.6),
            new Info("ascend",   "漸升音階", false, 3.0),
            new Info("pulse",    "數位和弦", false, 1.5),
        };
        public const string Loudest = "tone:firebell";

        const int SR = 44100;
        const string VER = "v1";
        const int SINE = 0, SQUARE = 1, TRI = 2, SAW = 3;

        public static Info Get(string key)
        {
            foreach (var i in All) if (i.Key == key) return i;
            return null;
        }

        public static string PathOf(string key) { return Path.Combine(Store.LocalDir, "tones", key + "_" + VER + ".wav"); }

        public static void EnsureFiles()
        {
            Directory.CreateDirectory(Path.Combine(Store.LocalDir, "tones"));
            foreach (var i in All)
            {
                var p = PathOf(i.Key);
                if (!File.Exists(p)) WriteWav(p, Render(i));
            }
        }

        // ---------- 合成 ----------
        delegate double Fn(double t);

        static double Wave(int w, double ph)
        {
            switch (w)
            {
                case SQUARE: return Math.Sin(ph) >= 0 ? 1 : -1;
                case TRI: return 2 / Math.PI * Math.Asin(Math.Sin(ph));
                case SAW: { double x = ph / (2 * Math.PI); return 2 * (x - Math.Floor(x)) - 1; }
                default: return Math.Sin(ph);
            }
        }

        /// <summary>decay=true：快速起音後指數衰減；false：持續音（前後淡入淡出）</summary>
        static void Osc(float[] b, double start, double dur, Fn freq, int w, double gain, double attack, bool decay)
        {
            int s0 = (int)(start * SR), n = (int)(dur * SR);
            double ph = 0;
            for (int i = 0; i < n; i++)
            {
                int idx = s0 + i;
                if (idx >= b.Length) break;
                double t = (double)i / SR;
                ph += 2 * Math.PI * freq(t) / SR;
                double env = decay
                    ? (t < attack ? gain * t / attack : gain * Math.Pow(0.0001 / gain, (t - attack) / (dur - attack)))
                    : gain * Math.Min(1, Math.Min(t / 0.03, (dur - t) / 0.05));
                b[idx] += (float)(Wave(w, ph) * env);
            }
        }

        static void Note(float[] b, double t, double f, double dur, int w, double gain, double attack)
        {
            Osc(b, t, dur, x => f, w, gain, attack, true);
        }

        static void Chirp(float[] b, double t, double f1, double f2, double dur, double gain)
        {
            Osc(b, t, dur, x => f1 * Math.Pow(f2 / f1, x / dur), SINE, gain, 0.01, true);
        }

        /// <summary>木琴／馬林巴：短促的敲擊加上高泛音</summary>
        static void Mallet(float[] b, double t, double f, double g)
        {
            Note(b, t, f, .9, SINE, .3 * g, .002);
            Note(b, t, f * 4, .18, SINE, .07 * g, .001);
            Note(b, t, f * 9.2, .04, SINE, .03 * g, .001);
        }

        /// <summary>電鋼琴：基音＋八度泛音＋一點鐘聲般的高泛音</summary>
        static void EPiano(float[] b, double t, double f)
        {
            Note(b, t, f, 1.4, SINE, .25, .003);
            Note(b, t, f * 2, .6, SINE, .08, .002);
            Note(b, t, f * 4, .2, SINE, .03, .001);
        }

        static void Strike(float[] b, double t, double f)
        {
            Note(b, t, f, 2.2, SINE, .32, .002);
            Note(b, t, f * 2.76, 1.2, SINE, .1, .002);
            Note(b, t, f * 5.4, .6, SINE, .05, .002);
        }

        /// <summary>分段線性頻率：Lin(t0,f0, t1,f1, ...)</summary>
        static Fn Lin(params double[] p)
        {
            return t =>
            {
                for (int i = 0; i + 3 < p.Length; i += 2)
                    if (t <= p[i + 2]) return p[i + 2] <= p[i] ? p[i + 3] : p[i + 1] + (p[i + 3] - p[i + 1]) * (t - p[i]) / (p[i + 2] - p[i]);
                return p[p.Length - 1];
            };
        }

        static void Play(string key, float[] b, double t, Random rnd)
        {
            switch (key)
            {
                case "classic":
                    foreach (var o in new[] { 0, .18, .36 }) Note(b, t + o, 880, .14, SQUARE, .18, .005);
                    break;
                case "digital":
                    foreach (var o in new[] { 0, .1, .45, .55 }) Note(b, t + o, 1046, .07, SQUARE, .16, .005);
                    break;
                case "bell":
                    Strike(b, t, 880); Strike(b, t + 1.1, 659);
                    break;
                case "melody":
                    {
                        double[,] seq = { { 523, 0 }, { 659, .25 }, { 784, .5 }, { 1047, .75 }, { 880, 1.3 }, { 784, 1.55 }, { 659, 1.8 }, { 784, 2.05 } };
                        for (int i = 0; i < seq.GetLength(0); i++)
                        {
                            Note(b, t + seq[i, 1], seq[i, 0], .6, TRI, .25, .005);
                            Note(b, t + seq[i, 1], seq[i, 0] * 4, .12, SINE, .04, .005);
                        }
                        break;
                    }
                case "beep4":
                    // 最常見的電子鬧鐘：蜂鳴片「嗶嗶嗶嗶」四聲一組
                    for (int i = 0; i < 4; i++)
                    {
                        int s0 = (int)((t + i * .125) * SR), n = (int)(.07 * SR), r = (int)(.002 * SR);
                        for (int k = 0; k < n && s0 + k < b.Length; k++)
                        {
                            double ph = 2 * Math.PI * 4000 * k / SR, env = Math.Min(1, Math.Min((double)k / r, (double)(n - k) / r));
                            b[s0 + k] += (float)((.7 * Math.Sin(ph) + .3 * Math.Sign(Math.Sin(ph))) * .5 * env);
                        }
                    }
                    break;
                case "twinbell":
                    // 老式雙鈴鬧鐘：小鐵鎚在兩個鈴之間來回敲，每秒約 22 下
                    for (int i = 0; i < 22; i++)
                    {
                        double tt = t + i * 0.0455 + (rnd.NextDouble() - .5) * .004;
                        double f = i % 2 == 0 ? 1850 : 2150, g = .85 + rnd.NextDouble() * .3;
                        Note(b, tt, f, .45, SINE, .3 * g, .0008);
                        Note(b, tt, f * 2.41, .22, SINE, .13 * g, .0006);
                        Note(b, tt, f * 3.93, .1, SINE, .07 * g, .0005);
                        Note(b, tt, f * 5.62, .05, SINE, .04 * g, .0004);
                        int s0 = (int)(tt * SR);   // 鐵鎚敲到的「喀」聲
                        for (int k = 0; k < 200 && s0 + k < b.Length; k++) b[s0 + k] += (float)((rnd.NextDouble() * 2 - 1) * .12 * g * Math.Exp(-k / 40.0));
                    }
                    break;
                case "chime":
                    {
                        double[] sc = { 1047, 1175, 1319, 1568, 1760, 2093 };
                        for (int i = 0; i < 3; i++) Note(b, t + rnd.NextDouble() * 1.6, sc[rnd.Next(sc.Length)], 1.8, SINE, .14, .003);
                        break;
                    }
                case "winstyle":
                {
                    // Windows 風格（原創旋律）：開頭一小段高音閃亮聲，接著溫暖的電鋼琴 F 大調琶音
                    for (int i = 0; i < 10; i++) Note(b, t + i * .04, i % 2 == 0 ? 2637 : 2794, .25, SINE, .05 * (1 - i * .07), .002);
                    Note(b, t + .45, 175, 2.4, SINE, .12, .02); Note(b, t + .45, 262, 2.4, SINE, .08, .02);
                    Note(b, t + 1.65, 233, 2.0, SINE, .12, .02); Note(b, t + 1.65, 349, 2.0, SINE, .07, .02);
                    var seq = new[] { new[] { 349.0, .45 }, new[] { 440.0, .6 }, new[] { 523.0, .75 }, new[] { 659.0, .9 }, new[] { 523.0, 1.2 }, new[] { 440.0, 1.35 },
                                      new[] { 392.0, 1.65 }, new[] { 466.0, 1.8 }, new[] { 587.0, 1.95 }, new[] { 698.0, 2.1 }, new[] { 659.0, 2.5 }, new[] { 523.0, 2.65 }, new[] { 440.0, 2.95 } };
                    foreach (var s in seq) EPiano(b, t + s[1], s[0]);
                    break;
                }
                case "marimba":
                    foreach (var s in new[] { new[] { 523.0, 0 }, new[] { 659.0, .18 }, new[] { 784.0, .36 }, new[] { 1047.0, .54 }, new[] { 784.0, .9 }, new[] { 1047.0, 1.08 } }) Mallet(b, t + s[1], s[0], 1);
                    break;
                case "xylo":
                    foreach (var s in new[] { new[] { 1568.0, 0 }, new[] { 1319.0, .15 }, new[] { 1568.0, .3 }, new[] { 1760.0, .6 }, new[] { 1568.0, .75 } }) Mallet(b, t + s[1], s[0], .9);
                    break;
                case "ascend":
                {
                    var sc = new[] { 523.0, 587, 659, 698, 784, 880, 988, 1047 };
                    for (int i = 0; i < sc.Length; i++) Mallet(b, t + i * .25, sc[i], .5 + .07 * i);
                    break;
                }
                case "pulse":
                    foreach (var o in new[] { 0, .25 }) { Note(b, t + o, 1319, .5, SINE, .22, .002); Note(b, t + o, 1976, .4, SINE, .16, .002); Note(b, t + o, 2637, .15, SINE, .05, .001); }
                    break;
                case "birds":
                    foreach (var o in new[] { 0, .13, .26 }) Chirp(b, t + o, 2600, 4200, .08, .18);
                    foreach (var o in new[] { 1.0, 1.2 }) Chirp(b, t + o, 3600, 2200, .14, .14);
                    break;
                case "firebell":
                    for (int i = 0; i < 26; i++)
                    {
                        double tt = t + i * 0.055;
                        Note(b, tt, 1250, .07, SINE, .3, .001);
                        Note(b, tt, 1250 * 2.42, .07, SINE, .16, .001);
                        Note(b, tt, 1250 * 3.9, .07, SINE, .1, .001);
                        Note(b, tt, 1250 * 5.6, .07, SINE, .06, .001);
                    }
                    break;
                case "harsh":
                    for (int i = 0; i < 8; i++)
                    {
                        double f = i % 2 == 1 ? 1480 : 1020;
                        Note(b, t + i * .12, f, .1, SQUARE, .22, .002);
                        Note(b, t + i * .12, f * 1.012, .1, SQUARE, .16, .002);
                    }
                    break;
                case "siren":
                    foreach (var d in new[] { 0.0, 7 }) Osc(b, t, 1, Lin(0, 650 + d, .5, 1400 + d, 1, 650 + d), SAW, .14, 0, false);
                    break;
                case "airraid":
                    foreach (var d in new[] { 0.0, 5, -6 }) Osc(b, t, 4, Lin(0, 320 + d, 1.8, 980 + d, 2.2, 980 + d, 4, 320 + d), SAW, .12, 0, false);
                    break;
                case "klaxon":
                    foreach (var d in new[] { 0.0, 4 }) Osc(b, t, .75, Lin(0, 180 + d, .75, 520 + d), SAW, .2, 0, false);
                    break;
            }
        }

        /// <summary>產生約 8 秒、可無縫循環的音訊</summary>
        public static float[] Render(Info info)
        {
            int reps = (int)Math.Ceiling(8.0 / info.Period);
            int L = (int)(reps * info.Period * SR);
            var b = new float[L + 5 * SR];
            var rnd = new Random(7);
            for (int r = 0; r < reps; r++) Play(info.Key, b, r * info.Period + 0.02, rnd);
            var o = new float[L];
            for (int k = 0; k < b.Length; k++) o[k % L] += b[k]; // 尾音繞回開頭，循環時不會斷掉
            float peak = 0;
            foreach (var v in o) peak = Math.Max(peak, Math.Abs(v));
            float g = peak > 0 ? 0.89f / peak : 1;
            for (int k = 0; k < L; k++) o[k] *= g;
            return o;
        }

        static void WriteWav(string path, float[] s)
        {
            var tmp = path + ".tmp";
            using (var w = new BinaryWriter(File.Create(tmp)))
            {
                int bytes = s.Length * 2;
                w.Write(new[] { 'R', 'I', 'F', 'F' }); w.Write(36 + bytes);
                w.Write(new[] { 'W', 'A', 'V', 'E', 'f', 'm', 't', ' ' });
                w.Write(16); w.Write((short)1); w.Write((short)1); w.Write(SR); w.Write(SR * 2); w.Write((short)2); w.Write((short)16);
                w.Write(new[] { 'd', 'a', 't', 'a' }); w.Write(bytes);
                foreach (var v in s) w.Write((short)Math.Max(-32767, Math.Min(32767, v * 32767)));
            }
            if (File.Exists(path)) File.Delete(path);
            File.Move(tmp, path);
        }
    }

    /// <summary>播放鈴聲（內建或匯入的音樂），支援音量與逐漸變大</summary>
    public class AlarmSound
    {
        public static bool Muted; // 自我測試時不出聲

        MediaPlayer mp;
        System.Media.SoundPlayer fallback;
        DispatcherTimer fade;
        AudioRoute route;

        /// <summary>Windows 本身附的鬧鐘／鈴聲（C:\Windows\Media，直接播系統裡的檔案）</summary>
        public static string WinMediaDir { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "Media"); } }

        public static List<KeyValuePair<string, string>> WindowsSounds()
        {
            var r = new List<KeyValuePair<string, string>>();
            foreach (var kind in new[] { "Alarm", "Ring" })
                for (int i = 1; i <= 10; i++)
                {
                    var f = kind + i.ToString("00") + ".wav";
                    if (File.Exists(Path.Combine(WinMediaDir, f)))
                        r.Add(new KeyValuePair<string, string>("win:" + f, (kind == "Alarm" ? "Windows 鬧鐘 " : "Windows 鈴聲 ") + i));
                }
            return r;
        }

        public static string Resolve(string id)
        {
            if (id != null && id.StartsWith("win:"))
            {
                var p = Path.Combine(WinMediaDir, Path.GetFileName(id.Substring(4)));
                if (File.Exists(p)) return p;
            }
            if (id != null && id.StartsWith("file:"))
            {
                var p = Path.Combine(Store.MusicDir, id.Substring(5));
                if (File.Exists(p)) return p;
            }
            string key = id != null && id.StartsWith("tone:") ? id.Substring(5) : "classic";
            if (Tones.Get(key) == null) key = "classic";
            var path = Tones.PathOf(key);
            if (!File.Exists(path)) Tones.EnsureFiles();
            return path;
        }

        public static string Name(string id)
        {
            if (id != null && id.StartsWith("file:"))
            {
                var p = Path.Combine(Store.MusicDir, id.Substring(5));
                if (File.Exists(p)) return Path.GetFileNameWithoutExtension(p);
            }
            if (id != null && id.StartsWith("win:"))
                foreach (var w in WindowsSounds()) if (w.Key == id) return w.Value;
            var info = id != null && id.StartsWith("tone:") ? Tones.Get(id.Substring(5)) : null;
            return info != null ? info.Name : Tones.Get("classic").Name;
        }

        public static List<string> MusicFiles()
        {
            var list = new List<string>();
            try { foreach (var f in Directory.GetFiles(Store.MusicDir)) list.Add(Path.GetFileName(f)); } catch { }
            list.Sort(StringComparer.CurrentCultureIgnoreCase);
            return list;
        }

        /// <summary>
        /// route：有接耳機時從哪裡響（0 兩者、1 只耳機、2 只喇叭；-1 不處理）。
        /// sysLevel：要把另一個播放裝置的音量調到多少（-1 不調）。
        /// </summary>
        public void Start(string id, double volume, bool fadeIn, int routeMode = -1, float sysLevel = -1)
        {
            Stop();
            if (Muted) return;
            var path = Resolve(id);
            double target = Math.Max(0, Math.Min(1, volume * volume)); // 依聽感換算
            if (routeMode >= 0)
            {
                try { this.route = AudioRoute.Begin(routeMode, path, sysLevel, fadeIn ? 0.003 : target); } catch (Exception e) { Program.Log(e); }
            }
            var p = new MediaPlayer();
            mp = p;
            p.MediaEnded += (s, e) => { if (mp == p) { p.Position = TimeSpan.Zero; p.Play(); } };
            p.MediaFailed += (s, e) =>
            {
                if (mp != p) return;
                Stop();
                if (path.EndsWith(".wav", StringComparison.OrdinalIgnoreCase))
                {
                    fallback = new System.Media.SoundPlayer(path);
                    fallback.PlayLooping();
                }
            };
            p.Volume = fadeIn ? 0.003 : target;
            p.Open(new Uri(path));
            p.Play();
            if (fadeIn)
            {
                var t0 = DateTime.Now;
                fade = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(250) };
                fade.Tick += (s, e) =>
                {
                    double k = (DateTime.Now - t0).TotalSeconds / 30;
                    if (mp == p) p.Volume = 0.003 + (target - 0.003) * Math.Min(1, k);
                    if (this.route != null) this.route.SetGain(0.003 + (target - 0.003) * Math.Min(1, k));
                    if (k >= 1) ((DispatcherTimer)s).Stop();
                };
                fade.Start();
            }
        }

        public void Stop()
        {
            if (fade != null) { fade.Stop(); fade = null; }
            if (mp != null) { var p = mp; mp = null; p.Stop(); p.Close(); }
            if (fallback != null) { fallback.Stop(); fallback.Dispose(); fallback = null; }
            if (route != null) { route.End(); route = null; }
        }
    }
}
