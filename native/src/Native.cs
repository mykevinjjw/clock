using System;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;
using Microsoft.Win32;
using Microsoft.Win32.SafeHandles;

namespace Clock
{
    // ================= 系統主音量（Windows Core Audio API） =================
    [Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IAudioEndpointVolume
    {
        int f(); int g(); int h(); int i();
        int SetMasterVolumeLevelScalar(float fLevel, Guid ctx);
        int j();
        int GetMasterVolumeLevelScalar(out float pfLevel);
        int k(); int l(); int m(); int n();
        int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, Guid ctx);
        int GetMute(out bool pbMute);
    }
    [Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDevice { int Activate(ref Guid id, int clsCtx, int p, out IAudioEndpointVolume aev); }
    [Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceEnumerator { int f(); int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice ep); }
    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDeviceEnumeratorCom { }

    public static class SysVolume
    {
        /// <summary>device = null：目前的預設播放裝置</summary>
        static IAudioEndpointVolume Vol(string device) { return AudioDevices.Volume(device); }

        public static bool TryGet(out float volume, out bool mute, string device = null)
        {
            volume = 0; mute = false;
            try
            {
                var v = Vol(device);
                Marshal.ThrowExceptionForHR(v.GetMasterVolumeLevelScalar(out volume));
                Marshal.ThrowExceptionForHR(v.GetMute(out mute));
                return true;
            }
            catch (Exception e) { Program.Log(e); return false; }
        }

        public static void TrySet(float volume, bool mute, string device = null)
        {
            try
            {
                var v = Vol(device);
                v.SetMute(mute, Guid.Empty);
                v.SetMasterVolumeLevelScalar(volume, Guid.Empty);
            }
            catch (Exception e) { Program.Log(e); }
        }
    }

    // ================= 防止休眠 / 喚醒螢幕 =================
    public static class Power
    {
        [DllImport("kernel32.dll")] static extern uint SetThreadExecutionState(uint f);
        [DllImport("user32.dll")] static extern void mouse_event(uint f, int dx, int dy, uint d, UIntPtr e);
        const uint ES_CONTINUOUS = 0x80000000, ES_SYSTEM_REQUIRED = 1, ES_DISPLAY_REQUIRED = 2;

        public static void KeepAwake(bool on)
        {
            SetThreadExecutionState(on ? ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED : ES_CONTINUOUS);
        }

        /// <summary>模擬一下滑鼠移動，讓已關閉的螢幕亮起來</summary>
        public static void WakeDisplay()
        {
            mouse_event(1, 1, 0, 0, UIntPtr.Zero);
            mouse_event(1, -1, 0, 0, UIntPtr.Zero);
        }
    }

    // ================= 從睡眠中喚醒（Waitable Timer） =================
    public class WakeTimer
    {
        [DllImport("kernel32.dll", SetLastError = true)] static extern SafeWaitHandle CreateWaitableTimer(IntPtr a, bool manual, string name);
        [DllImport("kernel32.dll", SetLastError = true)] static extern bool SetWaitableTimer(SafeWaitHandle h, ref long due, int period, IntPtr cb, IntPtr arg, bool resume);
        [DllImport("kernel32.dll")] static extern bool CancelWaitableTimer(SafeWaitHandle h);

        class Handle : WaitHandle { public Handle(SafeWaitHandle s) { SafeWaitHandle = s; } }

        readonly SafeWaitHandle h;
        DateTime? armed;
        public event Action Fired;

        public WakeTimer()
        {
            h = CreateWaitableTimer(IntPtr.Zero, false, null);
            var wh = new Handle(h);
            var th = new Thread(() =>
            {
                while (true)
                {
                    wh.WaitOne();
                    var f = Fired;
                    if (f != null) f();
                }
            });
            th.IsBackground = true;
            th.Start();
        }

        /// <summary>設定喚醒時間（null = 取消）</summary>
        public DateTime? ArmedAt { get { return armed; } }

        public void Arm(DateTime? when, bool force = false)
        {
            if (when == armed && !force) return;
            armed = when;
            if (when == null) { CancelWaitableTimer(h); return; }
            long due = when.Value.ToFileTime(); // 絕對時間（UTC FILETIME）
            if (!SetWaitableTimer(h, ref due, 0, IntPtr.Zero, IntPtr.Zero, true))
                Program.Log(new Exception("SetWaitableTimer failed: " + Marshal.GetLastWin32Error()));
        }
    }

    // ================= 備援排程 =================
    /// <summary>
    /// 在 Windows 工作排程器登記「下一個鬧鐘前 2 分鐘啟動鬧鐘程式」。
    /// 程式正常在跑時，新開的那份帶 --hidden 會直接結束；程式被關掉或當掉時就會被叫起來照常響。
    /// </summary>
    public static class BackupTask
    {
        public const string Name = "鬧鐘 備援啟動";
        static string last;

        public static void Schedule(DateTime? next, bool wake)
        {
            if (Store.IsTestProfile) return;
            string key = next == null ? "" : next.Value.ToString("s") + wake;
            if (key == last) return;
            last = key;
            string exe = Assembly.GetEntryAssembly().Location;
            var th = new Thread(() =>
            {
                try
                {
                    if (next == null) { Run("/Delete /TN \"" + Name + "\" /F"); Note("沒有鬧鐘，已移除"); return; }
                    var at = next.Value.AddMinutes(-2);
                    if (at < DateTime.Now) at = DateTime.Now.AddSeconds(30);
                    string xml =
"<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n" +
"<Task version=\"1.2\" xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\">\n" +
"  <RegistrationInfo><Description>鬧鐘程式沒在執行時，在下一個鬧鐘前把它叫起來</Description></RegistrationInfo>\n" +
"  <Triggers><TimeTrigger><StartBoundary>" + at.ToString("yyyy-MM-ddTHH:mm:ss") + "</StartBoundary><Enabled>true</Enabled></TimeTrigger></Triggers>\n" +
"  <Principals><Principal id=\"Author\"><LogonType>InteractiveToken</LogonType><RunLevel>LeastPrivilege</RunLevel></Principal></Principals>\n" +
"  <Settings>\n" +
"    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>\n" +
"    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>\n" +
"    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>\n" +
"    <StartWhenAvailable>true</StartWhenAvailable>\n" +
"    <WakeToRun>" + (wake ? "true" : "false") + "</WakeToRun>\n" +
"    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>\n" +
"    <Enabled>true</Enabled>\n" +
"  </Settings>\n" +
"  <Actions Context=\"Author\"><Exec><Command>" + System.Security.SecurityElement.Escape(exe) + "</Command><Arguments>--hidden</Arguments></Exec></Actions>\n" +
"</Task>\n";
                    string tmp = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "clock-backup-task.xml");
                    System.IO.File.WriteAllText(tmp, xml, System.Text.Encoding.Unicode);
                    int code = Run("/Create /TN \"" + Name + "\" /XML \"" + tmp + "\" /F");
                    Note("排程 " + at.ToString("yyyy-MM-dd HH:mm") + " 結果 " + code);
                    try { System.IO.File.Delete(tmp); } catch { }
                    if (code != 0) { last = null; Program.Log(new Exception("備援排程建立失敗，代碼 " + code)); }
                }
                catch (Exception e) { last = null; Program.Log(e); Note("失敗 " + e.Message); }
            });
            th.IsBackground = true;
            th.Start();
        }

        public static void Remove()
        {
            if (Store.IsTestProfile) return;
            last = null;
            try { Run("/Delete /TN \"" + Name + "\" /F"); } catch { }
        }

        /// <summary>最後一次排程的結果，方便查問題</summary>
        static void Note(string s)
        {
            try { System.IO.File.WriteAllText(System.IO.Path.Combine(Store.LocalDir, "backup-task.txt"), DateTime.Now.ToString("s") + " " + s); } catch { }
        }

        static int Run(string args)
        {
            var psi = new System.Diagnostics.ProcessStartInfo("schtasks.exe", args) { CreateNoWindow = true, UseShellExecute = false };
            using (var p = System.Diagnostics.Process.Start(psi)) { p.WaitForExit(15000); return p.HasExited ? p.ExitCode : -1; }
        }
    }

    // ================= 開機自動啟動 =================
    public static class AutoStart
    {
        // 以前用登錄檔 Run 機碼，但有些 Windows 11 開機時會略過它（實際遇到過）；
        // 現在改成放在「啟動」資料夾的捷徑，舊的 Run 設定會自動換掉。
        const string KEY = @"Software\Microsoft\Windows\CurrentVersion\Run", NAME = "ClockAlarm";

        static string LinkPath { get { return System.IO.Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Startup), "鬧鐘.lnk"); } }

        static bool HasRunKey()
        {
            using (var k = Registry.CurrentUser.OpenSubKey(KEY))
                return k != null && k.GetValue(NAME) != null;
        }

        public static bool Get() { return System.IO.File.Exists(LinkPath) || HasRunKey(); }

        public static void Set(bool on)
        {
            if (Store.IsTestProfile) return;
            using (var k = Registry.CurrentUser.CreateSubKey(KEY)) k.DeleteValue(NAME, false);
            if (!on) { try { System.IO.File.Delete(LinkPath); } catch { } return; }
            try
            {
                string exe = Assembly.GetEntryAssembly().Location;
                var t = Type.GetTypeFromProgID("WScript.Shell");
                object sh = Activator.CreateInstance(t);
                object lnk = t.InvokeMember("CreateShortcut", BindingFlags.InvokeMethod, null, sh, new object[] { LinkPath });
                var lt = lnk.GetType();
                lt.InvokeMember("TargetPath", BindingFlags.SetProperty, null, lnk, new object[] { exe });
                lt.InvokeMember("Arguments", BindingFlags.SetProperty, null, lnk, new object[] { "--hidden" });
                lt.InvokeMember("WorkingDirectory", BindingFlags.SetProperty, null, lnk, new object[] { System.IO.Path.GetDirectoryName(exe) });
                lt.InvokeMember("Description", BindingFlags.SetProperty, null, lnk, new object[] { "鬧鐘（開機自動啟動）" });
                lt.InvokeMember("Save", BindingFlags.InvokeMethod, null, lnk, null);
                System.Runtime.InteropServices.Marshal.FinalReleaseComObject(lnk);
                System.Runtime.InteropServices.Marshal.FinalReleaseComObject(sh);
            }
            catch (Exception e)
            {
                // 建捷徑失敗就退回登錄檔
                Program.Log(e);
                using (var k = Registry.CurrentUser.CreateSubKey(KEY)) k.SetValue(NAME, "\"" + Assembly.GetEntryAssembly().Location + "\" --hidden");
            }
        }

        /// <summary>exe 被搬動後，更新登錄檔裡的路徑</summary>
        public static void RefreshPath() { if (Get()) Set(true); }
    }
}

namespace Clock
{
    // ================= 響鈴時關閉副螢幕 =================
    /// <summary>
    /// 只保留 Windows 設定中的「主螢幕」（設為主顯示器、桌面位置 0,0 的那個），其他螢幕關掉；
    /// 不是依螢幕編號 1、2 決定。關掉鬧鐘後，把原本的螢幕設定原封不動套回去。
    /// 切換前會把原本設定存成檔案，就算程式中途當掉，下次啟動也會恢復。
    /// </summary>
    public static class Display
    {
        [DllImport("user32.dll")] static extern int GetDisplayConfigBufferSizes(uint flags, out uint numPaths, out uint numModes);
        [DllImport("user32.dll")] static extern int QueryDisplayConfig(uint flags, ref uint numPaths, IntPtr paths, ref uint numModes, IntPtr modes, IntPtr topologyId);
        [DllImport("user32.dll")] static extern int SetDisplayConfig(uint numPaths, IntPtr paths, uint numModes, IntPtr modes, uint flags);

        const uint QDC_ONLY_ACTIVE_PATHS = 0x2;
        const uint SDC_TOPOLOGY_EXTEND = 0x4, SDC_USE_SUPPLIED_DISPLAY_CONFIG = 0x20, SDC_VALIDATE = 0x40, SDC_APPLY = 0x80, SDC_SAVE_TO_DATABASE = 0x200, SDC_ALLOW_CHANGES = 0x400;
        const int PATH_SIZE = 72, MODE_SIZE = 64;          // DISPLAYCONFIG_PATH_INFO / DISPLAYCONFIG_MODE_INFO
        const int PATH_SRC_MODE_IDX = 12, PATH_TGT_MODE_IDX = 32, PATH_FLAGS = 68;
        const int MODE_TYPE = 0, MODE_POS_X = 28, MODE_POS_Y = 32;
        const uint PATH_ACTIVE = 0x1, MODE_IDX_INVALID = 0xFFFFFFFF, MODE_TYPE_SOURCE = 1;

        static string SavedFile { get { return System.IO.Path.Combine(Store.Dir, "display-saved.bin"); } }

        public static int ScreenCount { get { return System.Windows.Forms.Screen.AllScreens.Length; } }

        class Config { public byte[] Paths, Modes; public uint NumPaths, NumModes; }

        static Config Query()
        {
            uint np, nm;
            if (GetDisplayConfigBufferSizes(QDC_ONLY_ACTIVE_PATHS, out np, out nm) != 0) return null;
            IntPtr pp = Marshal.AllocHGlobal((int)Math.Max(1, np) * PATH_SIZE), pm = Marshal.AllocHGlobal((int)Math.Max(1, nm) * MODE_SIZE);
            try
            {
                if (QueryDisplayConfig(QDC_ONLY_ACTIVE_PATHS, ref np, pp, ref nm, pm, IntPtr.Zero) != 0) return null;
                var c = new Config { NumPaths = np, NumModes = nm, Paths = new byte[np * PATH_SIZE], Modes = new byte[nm * MODE_SIZE] };
                Marshal.Copy(pp, c.Paths, 0, c.Paths.Length);
                Marshal.Copy(pm, c.Modes, 0, c.Modes.Length);
                return c;
            }
            finally { Marshal.FreeHGlobal(pp); Marshal.FreeHGlobal(pm); }
        }

        static int Apply(Config c, uint flags)
        {
            IntPtr pp = Marshal.AllocHGlobal(Math.Max(1, c.Paths.Length)), pm = Marshal.AllocHGlobal(Math.Max(1, c.Modes.Length));
            try
            {
                Marshal.Copy(c.Paths, 0, pp, c.Paths.Length);
                Marshal.Copy(c.Modes, 0, pm, c.Modes.Length);
                return SetDisplayConfig(c.NumPaths, pp, c.NumModes, pm, flags);
            }
            finally { Marshal.FreeHGlobal(pp); Marshal.FreeHGlobal(pm); }
        }

        /// <summary>這條路徑是不是 Windows 主螢幕（桌面位置 0,0）</summary>
        static bool IsPrimaryPath(Config c, int i)
        {
            uint src = BitConverter.ToUInt32(c.Paths, i * PATH_SIZE + PATH_SRC_MODE_IDX);
            if (src >= c.NumModes) return false;
            int m = (int)src * MODE_SIZE;
            return BitConverter.ToUInt32(c.Modes, m + MODE_TYPE) == MODE_TYPE_SOURCE
                && BitConverter.ToInt32(c.Modes, m + MODE_POS_X) == 0
                && BitConverter.ToInt32(c.Modes, m + MODE_POS_Y) == 0;
        }

        /// <summary>做出「只留主螢幕」的設定；無法判斷或只有一個螢幕時回傳 null</summary>
        static Config BuildPrimaryOnly(Config cur, out int primary, out int others)
        {
            primary = 0; others = 0;
            if (cur == null || cur.NumPaths < 2) return null;
            var c = new Config { NumPaths = cur.NumPaths, NumModes = cur.NumModes, Paths = (byte[])cur.Paths.Clone(), Modes = (byte[])cur.Modes.Clone() };
            for (int i = 0; i < c.NumPaths; i++)
            {
                if (IsPrimaryPath(c, i)) { primary++; continue; }
                others++;
                int o = i * PATH_SIZE;
                uint flags = BitConverter.ToUInt32(c.Paths, o + PATH_FLAGS) & ~PATH_ACTIVE;
                Buffer.BlockCopy(BitConverter.GetBytes(flags), 0, c.Paths, o + PATH_FLAGS, 4);
                Buffer.BlockCopy(BitConverter.GetBytes(MODE_IDX_INVALID), 0, c.Paths, o + PATH_SRC_MODE_IDX, 4);
                Buffer.BlockCopy(BitConverter.GetBytes(MODE_IDX_INVALID), 0, c.Paths, o + PATH_TGT_MODE_IDX, 4);
            }
            return primary > 0 && others > 0 ? c : null;
        }

        /// <summary>只檢查（SDC_VALIDATE），不會真的改變螢幕</summary>
        public static bool Check(out string info)
        {
            var cur = Query();
            int primary, others;
            var target = BuildPrimaryOnly(cur, out primary, out others);
            info = "active paths=" + (cur == null ? 0 : (int)cur.NumPaths) + " primary=" + primary + " others=" + others;
            if (target == null) return false;
            int r = Apply(target, SDC_VALIDATE | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_ALLOW_CHANGES);
            int r2 = Apply(cur, SDC_VALIDATE | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_ALLOW_CHANGES);
            info += " validate(primary-only)=" + r + " validate(restore)=" + r2;
            return r == 0 && r2 == 0;
        }

        /// <summary>關閉主螢幕以外的螢幕；有切換才回傳 true</summary>
        public static bool PrimaryOnly()
        {
            try
            {
                var cur = Query();
                int primary, others;
                var target = BuildPrimaryOnly(cur, out primary, out others);
                if (target == null) return false;
                using (var w = new System.IO.BinaryWriter(System.IO.File.Create(SavedFile)))
                {
                    w.Write(cur.NumPaths); w.Write(cur.NumModes); w.Write(cur.Paths); w.Write(cur.Modes);
                }
                int r = Apply(target, SDC_APPLY | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_ALLOW_CHANGES);
                if (r != 0)
                {
                    Program.Log(new Exception("SetDisplayConfig(primary only) = " + r));
                    System.IO.File.Delete(SavedFile);
                    return false;
                }
                return true;
            }
            catch (Exception e) { Program.Log(e); return false; }
        }

        /// <summary>如果之前關過副螢幕，套回原本的螢幕設定</summary>
        public static void Restore()
        {
            if (!System.IO.File.Exists(SavedFile)) return;
            try
            {
                Config c;
                using (var r = new System.IO.BinaryReader(System.IO.File.OpenRead(SavedFile)))
                {
                    c = new Config { NumPaths = r.ReadUInt32(), NumModes = r.ReadUInt32() };
                    c.Paths = r.ReadBytes((int)c.NumPaths * PATH_SIZE);
                    c.Modes = r.ReadBytes((int)c.NumModes * MODE_SIZE);
                }
                int res = Apply(c, SDC_APPLY | SDC_USE_SUPPLIED_DISPLAY_CONFIG | SDC_ALLOW_CHANGES);
                if (res != 0)
                {
                    Program.Log(new Exception("SetDisplayConfig(restore) = " + res + ", fallback extend"));
                    res = SetDisplayConfig(0, IntPtr.Zero, 0, IntPtr.Zero, SDC_APPLY | SDC_TOPOLOGY_EXTEND);
                }
                if (res == 0) System.IO.File.Delete(SavedFile);
            }
            catch (Exception e) { Program.Log(e); }
        }
    }
}
