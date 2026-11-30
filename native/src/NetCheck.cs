using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Windows.Forms;
using Microsoft.Win32;

namespace Clock
{
    /// <summary>
    /// 開啟時檢查 .NET Framework 4.8；沒有就詢問後自動下載微軟的安裝程式並執行，裝好後重新開啟鬧鐘。
    /// Windows 10（1903 之後）和 Windows 11 都已內建 4.8，這段只會在舊電腦上出現。
    /// 只用 System／WinForms，在舊版 .NET 4.x 上也能跑。
    /// </summary>
    static class NetCheck
    {
        const int Net48 = 528040;  // 4.8 的 Release 值
        const string WebInstaller = "https://go.microsoft.com/fwlink/?LinkId=2085155"; // .NET Framework 4.8 線上安裝程式（微軟官方）
        const string DownloadPage = "https://dotnet.microsoft.com/download/dotnet-framework/net48";

        public static int Release()
        {
            try
            {
                using (var k = RegistryKey.OpenBaseKey(RegistryHive.LocalMachine, RegistryView.Registry64).OpenSubKey(@"SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full"))
                {
                    var v = k == null ? null : k.GetValue("Release");
                    return v is int ? (int)v : 0;
                }
            }
            catch { return 0; }
        }

        public static bool Has48() { return Release() >= Net48; }

        /// <summary>true = 可以繼續開啟鬧鐘；false = 要結束（正在安裝或使用者取消）</summary>
        public static bool Ensure(bool force)
        {
            if (!force && Has48()) return true;
            Application.EnableVisualStyles();
            var r = MessageBox.Show(
                "這台電腦缺少 .NET Framework 4.8，鬧鐘的部分功能（鎖定畫面通知等）需要它。\n\n" +
                "要自動從微軟下載並安裝嗎？（大約需要幾分鐘，可能需要重新開機）\n\n" +
                "選「否」會照樣開啟鬧鐘，但可能有功能無法使用。",
                "鬧鐘：需要 .NET Framework 4.8", MessageBoxButtons.YesNoCancel, MessageBoxIcon.Information);
            if (r == DialogResult.No) return true;
            if (r == DialogResult.Cancel) return false;

            var path = Path.Combine(Path.GetTempPath(), "ndp48-web.exe");
            if (!Download(path))
            {
                MessageBox.Show("下載失敗，將開啟微軟的下載頁面，請手動下載安裝。", "鬧鐘", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                try { Process.Start(DownloadPage); } catch { }
                return false;
            }
            try
            {
                using (var p = Process.Start(new ProcessStartInfo(path) { UseShellExecute = true, Verb = "runas" }))
                    p.WaitForExit();
            }
            catch (Exception e)
            {
                MessageBox.Show("沒有執行安裝程式：" + e.Message, "鬧鐘", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return true;
            }
            if (Has48())
            {
                // 裝好了：重新開啟鬧鐘，讓它載入新的 .NET
                try { Process.Start(Application.ExecutablePath); } catch { }
                return false;
            }
            MessageBox.Show("安裝尚未完成（可能需要重新開機）。重開機後再開啟鬧鐘即可。", "鬧鐘", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return true;
        }

        /// <summary>下載安裝程式，顯示進度條</summary>
        static bool Download(string path)
        {
            bool ok = false;
            var f = new Form
            {
                Text = "鬧鐘：下載 .NET Framework 4.8", Width = 420, Height = 130, FormBorderStyle = FormBorderStyle.FixedDialog,
                StartPosition = FormStartPosition.CenterScreen, MaximizeBox = false, MinimizeBox = false
            };
            var bar = new ProgressBar { Left = 16, Top = 20, Width = 372, Height = 22 };
            var lbl = new Label { Left = 16, Top = 50, Width = 372, Text = "正在下載…" };
            f.Controls.Add(bar); f.Controls.Add(lbl);
            try { ServicePointManager.SecurityProtocol |= (SecurityProtocolType)3072; } catch { } // TLS 1.2
            var wc = new WebClient();
            wc.DownloadProgressChanged += (s, e) => { bar.Value = Math.Max(0, Math.Min(100, e.ProgressPercentage)); lbl.Text = "正在下載… " + e.ProgressPercentage + "%"; };
            wc.DownloadFileCompleted += (s, e) => { ok = e.Error == null && !e.Cancelled && File.Exists(path); f.Close(); };
            f.FormClosing += (s, e) => { if (wc.IsBusy) wc.CancelAsync(); };
            f.Shown += (s, e) => wc.DownloadFileAsync(new Uri(WebInstaller), path);
            f.ShowDialog();
            wc.Dispose();
            return ok;
        }
    }
}
