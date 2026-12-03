using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.Serialization;
using System.Runtime.Serialization.Json;

namespace Clock
{
    [DataContract]
    public class Alarm
    {
        [DataMember] public long Id;
        [DataMember] public string Time;
        [DataMember] public string Label;
        [DataMember] public List<int> Days;
        [DataMember] public string Sound;
        [DataMember] public double Volume;
        [DataMember] public bool FadeIn;
        [DataMember] public bool Escalate;
        [DataMember] public int SnoozeLimit;   // -1 = 不限
        [DataMember] public int SnoozeCount;
        [DataMember] public bool Enabled;
        [DataMember] public string SnoozeUntil; // "HH:mm"
        [DataMember] public string SkipDate;    // "yyyy-MM-dd"

        public Alarm() { SetDefaults(); }

        [OnDeserializing]
        void OnDeserializing(StreamingContext c) { SetDefaults(); }

        void SetDefaults()
        {
            Time = "07:00"; Label = ""; Days = new List<int>(); Sound = "tone:firebell";
            Volume = 0.6; Escalate = true; SnoozeLimit = -1; Enabled = true;
        }

        public static Alarm CreateNew()
        {
            var a = new Alarm();
            a.Id = DateTime.Now.Ticks;
            a.Time = DateTime.Now.AddHours(1).ToString("HH") + ":00";
            return a;
        }

        public void Fix()
        {
            if (Days == null) Days = new List<int>();
            if (Label == null) Label = "";
            if (string.IsNullOrEmpty(Sound)) Sound = "tone:classic";
            if (Volume <= 0 || Volume > 1) Volume = 0.6;
            if (string.IsNullOrEmpty(Time) || Time.Length != 5) Time = "07:00";
        }

        public string DisplayLabel { get { return string.IsNullOrEmpty(Label) ? "鬧鐘" : Label; } }
    }

    [DataContract]
    public class Settings
    {
        [DataMember] public int SnoozeMin;
        [DataMember] public string Accent;
        [DataMember] public bool MaxVolume;
        [DataMember] public bool Fullscreen;
        [DataMember] public bool SecondaryOff;
        [DataMember] public bool WakeFromSleep;
        [DataMember] public string TimerSound;
        [DataMember] public bool LanSync;     // 區網同步關鬧鐘
        [DataMember] public string LanCode;   // 配對碼
        [DataMember] public bool NoAutoUpdate;  // true = 不自動檢查更新
        [DataMember] public bool UpdateAsked;   // 已經問過要不要自動檢查更新
        [DataMember] public bool BetaUpdates;   // 也接收 beta 版
        [DataMember] public string SkipVersion; // 自動檢查時不再詢問這一版
        [DataMember] public int HeadphoneMode; // 有接耳機時：0 耳機和喇叭都響、1 只從耳機、2 只從喇叭

        public Settings() { SetDefaults(); }

        [OnDeserializing]
        void OnDeserializing(StreamingContext c) { SetDefaults(); }

        void SetDefaults()
        {
            SnoozeMin = 5; Accent = "#4F9CFF"; MaxVolume = true; Fullscreen = true; SecondaryOff = true;
            WakeFromSleep = true; TimerSound = "tone:digital"; LanSync = false; LanCode = "";
        }
    }

    /// <summary>資料存放：%APPDATA%\ClockAlarm（設定、鬧鐘、匯入的音樂）</summary>
    public static class Store
    {
        public static string Dir, LocalDir, MusicDir;
        public static bool IsTestProfile, IsPortable;

        public static void Init()
        {
            var prof = Environment.GetEnvironmentVariable("CLOCK_PROFILE");
            IsTestProfile = !string.IsNullOrEmpty(prof);
            string portable = IsTestProfile || Install.IsSetup ? null : Install.PortableDir; // 便攜版：資料放在 exe 旁邊
            IsPortable = portable != null;
            if (IsPortable) prof = portable;
            Dir = prof != null && prof.Length > 0 ? prof : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ClockAlarm");
            LocalDir = prof != null && prof.Length > 0 ? Path.Combine(prof, "cache") : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ClockAlarm");
            MusicDir = Path.Combine(Dir, "music");
            Directory.CreateDirectory(Dir);
            Directory.CreateDirectory(LocalDir);
            Directory.CreateDirectory(MusicDir);
        }

        /// <summary>讀檔；壞掉（例如當機斷電）就改讀備份檔 .bak</summary>
        public static T Load<T>(string name) where T : class
        {
            var p = Path.Combine(Dir, name);
            foreach (var f in new[] { p, p + ".bak" })
            {
                for (int attempt = 0; attempt < 3; attempt++)
                {
                    try
                    {
                        if (!File.Exists(f)) break;
                        using (var s = new FileStream(f, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
                        {
                            var o = (T)new DataContractJsonSerializer(typeof(T)).ReadObject(s);
                            if (o != null)
                            {
                                if (f != p) Program.Log(new Exception(name + " 壞掉了，已從備份還原"));
                                return o;
                            }
                        }
                        break;
                    }
                    catch (IOException) { System.Threading.Thread.Sleep(300); } // 開機時檔案可能暫時被占用：等一下再試
                    catch (Exception e) { Program.Log(new Exception("讀取 " + Path.GetFileName(f) + " 失敗", e)); break; }
                }
            }
            return null;
        }

        /// <summary>寫到暫存檔並確實寫入磁碟，再替換正式檔；舊的留成 .bak（突然斷電也不會兩個都壞）</summary>
        public static void Save<T>(string name, T obj)
        {
            try
            {
                var p = Path.Combine(Dir, name);
                var tmp = p + ".tmp";
                using (var s = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None, 4096, FileOptions.WriteThrough))
                {
                    new DataContractJsonSerializer(typeof(T)).WriteObject(s, obj);
                    s.Flush(true);
                }
                if (File.Exists(p)) File.Replace(tmp, p, p + ".bak", true);
                else File.Move(tmp, p);
            }
            catch (Exception e) { Program.Log(e); }
        }
    }

    /// <summary>時間計算</summary>
    public static class Sched
    {
        public static readonly string[] DayNames = { "日", "一", "二", "三", "四", "五", "六" };

        public static string HM(DateTime d) { return d.ToString("HH:mm"); }
        public static string DateKey(DateTime d) { return d.ToString("yyyy-MM-dd"); }

        static DateTime At(DateTime day, string hm)
        {
            var p = hm.Split(':');
            return day.Date.AddHours(int.Parse(p[0])).AddMinutes(int.Parse(p[1]));
        }

        /// <summary>接下來 n 次響鈴時間（不考慮跳過）</summary>
        public static List<DateTime> Occurrences(Alarm a, DateTime now, int n)
        {
            var r = new List<DateTime>();
            for (int i = 0; i <= 8 && r.Count < n; i++)
            {
                var d = At(now.Date.AddDays(i), a.Time);
                if (d > now && (a.Days.Count == 0 || a.Days.Contains((int)d.DayOfWeek))) r.Add(d);
            }
            return r;
        }

        public static DateTime? Next(Alarm a, DateTime now)
        {
            if (!a.Enabled) return null;
            if (!string.IsNullOrEmpty(a.SnoozeUntil))
            {
                var d = At(now.Date, a.SnoozeUntil);
                if (d <= now) d = d.AddDays(1);
                return d;
            }
            foreach (var d in Occurrences(a, now, 2))
                if (DateKey(d) != a.SkipDate) return d;
            return null;
        }

        /// <summary>這一分鐘（minute 為整分）是否該響</summary>
        public static bool IsDue(Alarm a, DateTime minute, out bool consumedSkip)
        {
            consumedSkip = false;
            if (!a.Enabled) return false;
            var hm = HM(minute);
            if (!string.IsNullOrEmpty(a.SnoozeUntil)) return a.SnoozeUntil == hm;
            if (a.Time != hm) return false;
            if (a.Days.Count > 0 && !a.Days.Contains((int)minute.DayOfWeek)) return false;
            if (a.SkipDate == DateKey(minute)) { consumedSkip = true; return false; }
            return true;
        }

        public static string Until(DateTime d, DateTime now)
        {
            int mins = (int)Math.Ceiling((d - now).TotalMinutes);
            if (mins <= 1) return "不到 1 分鐘";
            int dd = mins / 1440, h = mins % 1440 / 60, m = mins % 60;
            var parts = new List<string>();
            if (dd > 0) parts.Add(dd + " 天");
            if (h > 0) parts.Add(h + " 小時");
            if (m > 0) parts.Add(m + " 分鐘");
            return string.Join(" ", parts);
        }

        public static string When(DateTime d, DateTime now)
        {
            int diff = (int)(d.Date - now.Date).TotalDays;
            string l = diff == 0 ? "今天" : diff == 1 ? "明天" : "週" + DayNames[(int)d.DayOfWeek];
            return l + " " + HM(d);
        }

        public static string Duration(TimeSpan t, bool withHours)
        {
            int s = (int)Math.Ceiling(Math.Max(0, t.TotalSeconds));
            int h = s / 3600, m = s % 3600 / 60, ss = s % 60;
            return (h > 0 || withHours ? h.ToString("00") + ":" : "") + m.ToString("00") + ":" + ss.ToString("00");
        }
    }
}
