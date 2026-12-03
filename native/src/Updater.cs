using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.Serialization;
using System.Runtime.Serialization.Json;

namespace Clock
{
    /// <summary>
    /// 從 GitHub Releases 檢查並安裝新版。
    /// 安裝方式：下載新的 exe 到同一個資料夾 → 把執行中的 exe 改名成 .old（Windows 允許）→ 新檔放回原檔名 → 重新開啟。
    /// </summary>
    public static class Updater
    {
        public const string Repo = "mykevinjjw/clock";
        public const string Page = "https://github.com/" + Repo + "/releases";

        [DataContract] class GhAsset { [DataMember(Name = "name")] public string Name; [DataMember(Name = "browser_download_url")] public string Url; }
        [DataContract]
        class GhRelease
        {
            [DataMember(Name = "tag_name")] public string Tag;
            [DataMember(Name = "name")] public string Name;
            [DataMember(Name = "body")] public string Body;
            [DataMember(Name = "html_url")] public string Html;
            [DataMember(Name = "prerelease")] public bool Pre;
            [DataMember(Name = "draft")] public bool Draft;
            [DataMember(Name = "assets")] public List<GhAsset> Assets;
        }

        public class Release { public string Version, Notes, ExeUrl, Html; public bool Pre; }

        public static string Current
        {
            get
            {
                var fake = Environment.GetEnvironmentVariable("CLOCK_FAKE_VERSION"); // 測試更新用
                if (!string.IsNullOrEmpty(fake)) return fake;
                var a = (AssemblyInformationalVersionAttribute)Attribute.GetCustomAttribute(Assembly.GetExecutingAssembly(), typeof(AssemblyInformationalVersionAttribute));
                return a != null ? a.InformationalVersion : "0.0.0";
            }
        }

        static WebClient Client()
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
            var w = new WebClient();
            w.Headers[HttpRequestHeader.UserAgent] = "Clock-App";
            return w;
        }

        /// <summary>有比目前新的版本就回傳（沒有則 null）；連不上會丟例外。在背景執行緒呼叫。</summary>
        public static Release Check(bool beta)
        {
            List<GhRelease> list;
            using (var w = Client())
            {
                w.Headers[HttpRequestHeader.Accept] = "application/vnd.github+json";
                var data = w.DownloadData("https://api.github.com/repos/" + Repo + "/releases?per_page=20");
                using (var ms = new MemoryStream(data))
                    list = (List<GhRelease>)new DataContractJsonSerializer(typeof(List<GhRelease>)).ReadObject(ms);
            }
            Release best = null;
            foreach (var r in list)
            {
                if (r.Draft || (r.Pre && !beta) || string.IsNullOrEmpty(r.Tag)) continue;
                string v = r.Tag.TrimStart('v', 'V');
                string exe = null;
                if (r.Assets != null)
                    foreach (var a in r.Assets)
                        // 安裝版、便攜版是同一個程式（依檔名決定行為），下載哪個都一樣；優先選不是 Setup 的
                        if (a.Name != null && a.Name.EndsWith(".exe", StringComparison.OrdinalIgnoreCase)
                            && (exe == null || a.Name.IndexOf("setup", StringComparison.OrdinalIgnoreCase) < 0)) exe = a.Url;
                if (exe == null || Compare(v, Current) <= 0) continue;
                if (best == null || Compare(v, best.Version) > 0)
                    best = new Release { Version = v, Notes = r.Body ?? "", ExeUrl = exe, Html = r.Html, Pre = r.Pre };
            }
            return best;
        }

        /// <summary>比較版本：1.2.0 &gt; 1.2.0-beta.2 &gt; 1.2.0-beta.1 &gt; 1.1.1</summary>
        public static int Compare(string a, string b)
        {
            string pa, pb;
            int[] na = Parse(a, out pa), nb = Parse(b, out pb);
            for (int i = 0; i < 3; i++) if (na[i] != nb[i]) return na[i].CompareTo(nb[i]);
            if (pa == pb) return 0;
            if (pa == null) return 1;   // 正式版比 beta 新
            if (pb == null) return -1;
            // beta.10 > beta.9：比數字部分
            int x, y;
            string ta = pa.Substring(pa.LastIndexOf('.') + 1), tb = pb.Substring(pb.LastIndexOf('.') + 1);
            if (int.TryParse(ta, out x) && int.TryParse(tb, out y) && pa.Substring(0, pa.Length - ta.Length) == pb.Substring(0, pb.Length - tb.Length))
                return x.CompareTo(y);
            return string.CompareOrdinal(pa, pb);
        }

        static int[] Parse(string v, out string pre)
        {
            pre = null;
            v = (v ?? "").Trim().TrimStart('v', 'V');
            int dash = v.IndexOf('-');
            if (dash >= 0) { pre = v.Substring(dash + 1); v = v.Substring(0, dash); }
            var parts = v.Split('.');
            var n = new int[3];
            for (int i = 0; i < 3 && i < parts.Length; i++) int.TryParse(parts[i], out n[i]);
            return n;
        }

        public static string ExePath { get { return Process.GetCurrentProcess().MainModule.FileName; } }

        /// <summary>上次更新留下的舊檔</summary>
        public static void CleanupOld()
        {
            try { var old = ExePath + ".old"; if (File.Exists(old)) File.Delete(old); } catch { }
        }

        /// <summary>下載並換掉 exe（背景執行緒）。失敗會丟例外；成功後要重新開啟程式。</summary>
        public static void Download(Release r, Action<int> progress)
        {
            string exe = ExePath, tmp = exe + ".new";
            using (var w = Client())
            {
                var done = new System.Threading.ManualResetEvent(false);
                Exception err = null;
                w.DownloadProgressChanged += (s, e) => progress(e.ProgressPercentage);
                w.DownloadFileCompleted += (s, e) => { err = e.Error; done.Set(); };
                w.DownloadFileAsync(new Uri(r.ExeUrl), tmp);
                done.WaitOne();
                if (err != null) { try { File.Delete(tmp); } catch { } throw err; }
            }
            // 簡單檢查：是 Windows 執行檔（MZ 開頭）而且不是太小
            var fi = new FileInfo(tmp);
            using (var f = File.OpenRead(tmp))
                if (fi.Length < 50000 || f.ReadByte() != 'M' || f.ReadByte() != 'Z') { f.Close(); File.Delete(tmp); throw new InvalidDataException("下載的檔案不正確"); }
            string old = exe + ".old";
            if (File.Exists(old)) File.Delete(old);
            File.Move(exe, old);
            try { File.Move(tmp, exe); }
            catch { File.Move(old, exe); throw; }
        }

        public static void Restart()
        {
            Process.Start(new ProcessStartInfo(ExePath, "--updated") { UseShellExecute = false });
        }
    }
}
