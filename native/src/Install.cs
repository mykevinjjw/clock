using System;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Threading;
using System.Windows;
using Microsoft.Win32;

namespace Clock
{
    /// <summary>
    /// 同一個程式，依檔名決定是哪一種：
    ///  · 檔名含 "Setup"   → 安裝程式：裝到 %LOCALAPPDATA%\Programs\鬧鐘（不用系統管理員），建立捷徑與「解除安裝」項目
    ///  · 檔名含 "Portable" 或旁邊有「鬧鐘資料」資料夾 → 便攜版：設定與鬧鐘都放在 exe 旁邊的「鬧鐘資料」
    ///  · 其他（安裝後的 鬧鐘.exe）→ 一般版：資料放在 %APPDATA%\ClockAlarm
    /// </summary>
    public static class Install
    {
        public const string PortableDataName = "鬧鐘資料";
        const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\ClockAlarm";

        public static string SelfPath { get { return Assembly.GetEntryAssembly().Location; } }
        public static string Dir { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "鬧鐘"); } }
        public static string InstalledExe { get { return Path.Combine(Dir, "鬧鐘.exe"); } }
        static string StartMenuLink { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), "鬧鐘.lnk"); } }
        static string DesktopLink { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), "鬧鐘.lnk"); } }

        public static bool IsSetup { get { return Path.GetFileName(SelfPath).IndexOf("setup", StringComparison.OrdinalIgnoreCase) >= 0; } }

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

        public static bool IsInstalled
        {
            get { return string.Equals(Path.GetFullPath(SelfPath), Path.GetFullPath(InstalledExe), StringComparison.OrdinalIgnoreCase); }
        }

        // ---------------- 安裝 ----------------
        public static int RunSetup(bool quiet)
        {
            string ver = Updater.Current;
            if (!quiet && MessageBox.Show("要把「鬧鐘」" + ver + " 安裝到這台電腦嗎？\n\n位置：" + Dir + "\n會在開始功能表和桌面建立捷徑；之後可以在 Windows「設定 → 應用程式」解除安裝。\n\n已經有的鬧鐘和設定會保留。",
                    "鬧鐘 安裝", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes) return 0;
            try
            {
                StopRunning();
                Directory.CreateDirectory(Dir);
                string exe = InstalledExe, old = exe + ".old";
                if (File.Exists(old)) try { File.Delete(old); } catch { }
                if (File.Exists(exe)) File.Move(exe, old);   // 執行中也能改名
                File.Copy(SelfPath, exe);

                Shortcut(StartMenuLink, exe, "", "鬧鐘");
                Shortcut(DesktopLink, exe, "", "鬧鐘");
                using (var k = Registry.CurrentUser.CreateSubKey(UninstallKey))
                {
                    k.SetValue("DisplayName", "鬧鐘");
                    k.SetValue("DisplayVersion", ver);
                    k.SetValue("Publisher", "kevinjj");
                    k.SetValue("DisplayIcon", exe);
                    k.SetValue("InstallLocation", Dir);
                    k.SetValue("UninstallString", "\"" + exe + "\" --uninstall");
                    k.SetValue("QuietUninstallString", "\"" + exe + "\" --uninstall --quiet");
                    k.SetValue("URLInfoAbout", Updater.Page);
                    k.SetValue("NoModify", 1, RegistryValueKind.DWord);
                    k.SetValue("NoRepair", 1, RegistryValueKind.DWord);
                    k.SetValue("EstimatedSize", (int)(new FileInfo(exe).Length / 1024) + 1, RegistryValueKind.DWord);
                }
                Process.Start(new ProcessStartInfo(exe, quiet ? "--hidden" : "") { UseShellExecute = false, WorkingDirectory = Dir });
                return 0;
            }
            catch (Exception e)
            {
                Program.Log(e);
                if (!quiet) MessageBox.Show("安裝失敗：" + e.Message, "鬧鐘 安裝", MessageBoxButton.OK, MessageBoxImage.Error);
                return 1;
            }
        }

        // ---------------- 解除安裝 ----------------
        public static int RunUninstall(bool quiet)
        {
            if (!quiet && MessageBox.Show("要解除安裝「鬧鐘」嗎？\n\n解除後鬧鐘就不會響了。", "鬧鐘 解除安裝",
                    MessageBoxButton.YesNo, MessageBoxImage.Warning) != MessageBoxResult.Yes) return 0;
            StopRunning();
            BackupTask.Remove();
            try { AutoStart.Set(false); } catch { }
            foreach (var l in new[] { StartMenuLink, DesktopLink }) try { if (File.Exists(l)) File.Delete(l); } catch { }
            try { Registry.CurrentUser.DeleteSubKeyTree(UninstallKey, false); } catch { }

            if (!quiet && MessageBox.Show("也要刪除鬧鐘、設定和匯入的音樂嗎？\n\n選「否」會保留，之後重新安裝還在。\n位置：" + Store.Dir,
                    "鬧鐘 解除安裝", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No) == MessageBoxResult.Yes)
            {
                foreach (var d in new[] { Store.Dir, Store.LocalDir }) try { Directory.Delete(d, true); } catch { }
            }
            // 程式自己還在執行，交給 cmd 等兩秒後刪掉安裝資料夾
            if (IsInstalled)
                Process.Start(new ProcessStartInfo("cmd.exe", "/c ping -n 3 127.0.0.1 >nul & rmdir /s /q \"" + Dir + "\"")
                    { CreateNoWindow = true, UseShellExecute = false, WorkingDirectory = Path.GetTempPath() });
            if (!quiet) MessageBox.Show("已解除安裝「鬧鐘」。", "鬧鐘 解除安裝", MessageBoxButton.OK, MessageBoxImage.Information);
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

        public static void Shortcut(string link, string target, string args, string desc)
        {
            var t = Type.GetTypeFromProgID("WScript.Shell");
            object sh = Activator.CreateInstance(t);
            try
            {
                object lnk = t.InvokeMember("CreateShortcut", BindingFlags.InvokeMethod, null, sh, new object[] { link });
                var lt = lnk.GetType();
                lt.InvokeMember("TargetPath", BindingFlags.SetProperty, null, lnk, new object[] { target });
                lt.InvokeMember("Arguments", BindingFlags.SetProperty, null, lnk, new object[] { args });
                lt.InvokeMember("WorkingDirectory", BindingFlags.SetProperty, null, lnk, new object[] { Path.GetDirectoryName(target) });
                lt.InvokeMember("Description", BindingFlags.SetProperty, null, lnk, new object[] { desc });
                lt.InvokeMember("Save", BindingFlags.InvokeMethod, null, lnk, null);
                System.Runtime.InteropServices.Marshal.FinalReleaseComObject(lnk);
            }
            finally { System.Runtime.InteropServices.Marshal.FinalReleaseComObject(sh); }
        }
    }
}
