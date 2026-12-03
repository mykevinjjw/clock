using System;
using System.IO;
using System.Reflection;
using System.Threading;

namespace Clock
{
    /// <summary>
    /// 安裝版（Inno Setup 安裝程式 installer\clock.iss）與便攜版的判斷和配合：
    ///  · 便攜版：檔名含 "Portable"，或 exe 旁邊有「鬧鐘資料」資料夾 → 設定與鬧鐘都放在那個資料夾
    ///  · 安裝版：exe 旁邊有 Inno Setup 的 unins000.exe
    ///  · 安裝程式會用 --quit-running（安裝前請執行中的鬧鐘結束）、--uninstall-cleanup（解除安裝時清掉排程與開機啟動）
    /// </summary>
    public static class Install
    {
        public const string PortableDataName = "鬧鐘資料";

        public static string SelfPath { get { return Assembly.GetEntryAssembly().Location; } }

        /// <summary>便攜版的資料夾；不是便攜版回傳 null</summary>
        public static string PortableDir
        {
            get
            {
                string dir = Path.GetDirectoryName(SelfPath), data = Path.Combine(dir, PortableDataName);
                bool byName = Path.GetFileName(SelfPath).IndexOf("portable", StringComparison.OrdinalIgnoreCase) >= 0;
                return byName || Directory.Exists(data) ? data : null;
            }
        }

        public static bool IsInstalled { get { return File.Exists(Path.Combine(Path.GetDirectoryName(SelfPath), "unins000.exe")); } }

        /// <summary>安裝程式呼叫：請執行中的鬧鐘結束</summary>
        public static int QuitRunning() { StopRunning(); return 0; }

        /// <summary>解除安裝程式呼叫：結束執行中的鬧鐘，移除備援排程與開機啟動（資料由安裝程式詢問後處理）</summary>
        public static int UninstallCleanup()
        {
            StopRunning();
            BackupTask.Remove();
            try { AutoStart.Set(false); } catch { }
            return 0;
        }

        /// <summary>請執行中的鬧鐘結束，最多等 10 秒</summary>
        static void StopRunning()
        {
            EventWaitHandle quit;
            if (!EventWaitHandle.TryOpenExisting(@"Local\ClockAlarmApp.Quit", out quit)) return;
            using (quit) quit.Set();
            for (int i = 0; i < 50; i++)
            {
                Mutex m;
                if (!Mutex.TryOpenExisting(@"Local\ClockAlarmApp.Instance", out m)) return;
                m.Dispose();
                Thread.Sleep(200);
            }
        }
    }
}
