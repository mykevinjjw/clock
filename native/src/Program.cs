using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Text;
using System.Threading;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

[assembly: AssemblyTitle("鬧鐘")]
[assembly: AssemblyProduct("Clock")]
[assembly: AssemblyCopyright("Copyright (c) 2026 kevinjj. MIT License.")]
[assembly: AssemblyDescription("Windows 桌面鬧鐘")]
[assembly: AssemblyVersion("1.2.0.0")]
[assembly: AssemblyFileVersion("1.2.0.0")]
[assembly: AssemblyInformationalVersion("1.2.0-beta.8")]

namespace Clock
{
    public static class Program
    {
        [STAThread]
        static int Main(string[] args)
        {
            if (Array.IndexOf(args, "--netversion") >= 0) return NetCheck.Release();
            int devIdx = Array.IndexOf(args, "--audiodevs"); // 測試用：列出播放裝置
            if (devIdx >= 0 && devIdx + 1 < args.Length)
            {
                var sb = new System.Text.StringBuilder("default=" + AudioDevices.DefaultId() + Environment.NewLine);
                foreach (var d in AudioDevices.Outputs()) sb.Append(d.Form + "|" + (d.Headphone ? "耳機" : "喇叭") + "|" + d.Name + "|" + d.Id + Environment.NewLine);
                foreach (var d in AudioDevices.Outputs())
                {
                    var wl = WaveLoop.Open(d.Id, System.IO.Path.Combine(AlarmSound.WinMediaDir, "Alarm01.wav"), 0);
                    sb.Append("waveOut " + d.Name + ": " + (wl != null ? "OK" : "FAIL") + Environment.NewLine);
                    if (wl != null) { System.Threading.Thread.Sleep(300); wl.Close(); }
                }
                System.IO.File.WriteAllText(args[devIdx + 1], sb.ToString());
                return 0;
            }
            int updIdx = Array.IndexOf(args, "--updatetest"); // 測試用：檢查並下載更新（不重新開啟）
            if (updIdx >= 0 && updIdx + 1 < args.Length)
            {
                string log;
                try
                {
                    var r = Updater.Check(Array.IndexOf(args, "--beta") >= 0);
                    log = "current=" + Updater.Current + " found=" + (r == null ? "none" : r.Version + " " + r.ExeUrl);
                    if (r != null) { Updater.Download(r, p => { }); log += " downloaded ok; exe=" + Updater.ExePath; }
                }
                catch (Exception e) { log = "error " + e; }
                System.IO.File.WriteAllText(args[updIdx + 1], log);
                return 0;
            }
            if (!NetCheck.Ensure(Array.IndexOf(args, "--force-netcheck") >= 0)) return 0;
            Store.Init();
            bool quiet = Array.IndexOf(args, "--quiet") >= 0;
            if (Install.IsSetup) return Install.RunSetup(quiet);              // 安裝版的安裝程式（檔名含 Setup）
            if (Array.IndexOf(args, "--uninstall") >= 0) return Install.RunUninstall(quiet);
            string id ="ClockAlarmApp" + (Store.IsTestProfile ? "." + Store.Dir.GetHashCode().ToString("X") : "");
            bool created;
            var mutex = new Mutex(true, @"Local\" + id + ".Instance", out created);
            var showEvent = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\" + id + ".Show");
            if (!created && Array.IndexOf(args, "--updated") >= 0)
            {
                // 剛更新完：等舊版結束
                try { created = mutex.WaitOne(15000); } catch (AbandonedMutexException) { created = true; }
            }
            if (!created)
            {
                // 已經在執行：叫原本的視窗出來（開機啟動或備援排程帶 --hidden 時不打擾）
                if (Array.IndexOf(args, "--hidden") < 0)
                {
                    // 使用者剛開啟這一份，有前景權限：先讓給已經在跑的那份，它的視窗才能跳到最前面
                    try { AllowSetForegroundWindow(-1); } catch { }
                    showEvent.Set();
                }
                return 0;
            }

            System.Windows.Forms.Application.EnableVisualStyles();
            var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown };
            app.DispatcherUnhandledException += (s, e) => { Log(e.Exception); e.Handled = true; };
            app.Resources = (ResourceDictionary)Ui.Load("Styles.xaml");

            int shotsIdx = Array.IndexOf(args, "--shots");
            // 測試工具：不要動到開機啟動捷徑和備援排程
            if (shotsIdx >= 0 || Array.IndexOf(args, "--selftest") >= 0) Store.IsTestProfile = true;
            if (shotsIdx >= 0)
            {
                AlarmSound.Muted = true;
                app.Dispatcher.BeginInvoke(new Action(() => DevTools.Shots(args[shotsIdx + 1])), DispatcherPriority.ApplicationIdle);
                app.Run();
                return 0;
            }
            int testIdx = Array.IndexOf(args, "--selftest");
            if (testIdx >= 0)
            {
                AlarmSound.Muted = true;
                int code = 1;
                app.Dispatcher.BeginInvoke(new Action(() => { code = DevTools.SelfTest(args[testIdx + 1]); app.Shutdown(); }), DispatcherPriority.ApplicationIdle);
                app.Run();
                return code;
            }

            var ctl = new MainController(Array.IndexOf(args, "--hidden") >= 0);
            var t = new Thread(() =>
            {
                while (true)
                {
                    showEvent.WaitOne();
                    app.Dispatcher.BeginInvoke(new Action(ctl.ShowMain));
                }
            });
            t.IsBackground = true;
            t.Start();
            // 安裝／解除安裝時請正在跑的這份結束
            var quitEvent = new EventWaitHandle(false, EventResetMode.AutoReset, @"Local\" + id + ".Quit");
            var tq = new Thread(() => { quitEvent.WaitOne(); app.Dispatcher.BeginInvoke(new Action(ctl.Quit)); });
            tq.IsBackground = true;
            tq.Start();
            app.Run();
            GC.KeepAlive(quitEvent);
            GC.KeepAlive(mutex);
            return 0;
        }

        [System.Runtime.InteropServices.DllImport("user32.dll")] static extern bool AllowSetForegroundWindow(int processId);

        public static void Log(Exception e)
        {
            try { File.AppendAllText(Path.Combine(Store.Dir, "error.log"), DateTime.Now.ToString("s") + " " + e + Environment.NewLine); } catch { }
        }
    }

    /// <summary>開發用：自我測試與截圖（不會出聲、不改系統設定）</summary>
    static class DevTools
    {
        static void Flush()
        {
            for (int i = 0; i < 3; i++)
                Application.Current.Dispatcher.Invoke(new Action(() => { }), DispatcherPriority.ContextIdle);
        }

        static void Snap(FrameworkElement el, string path)
        {
            Flush();
            el.UpdateLayout();
            int wpx = (int)Math.Ceiling(el.ActualWidth), hpx = (int)Math.Ceiling(el.ActualHeight);
            var rtb = new RenderTargetBitmap(Math.Max(1, wpx), Math.Max(1, hpx), 96, 96, PixelFormats.Pbgra32);
            var win = Window.GetWindow(el);
            if (win != null && win.Background != null && win.AllowsTransparency == false)
            {
                var dv = new DrawingVisual();
                using (var dc = dv.RenderOpen()) dc.DrawRectangle(win.Background, null, new Rect(0, 0, wpx, hpx));
                rtb.Render(dv);
            }
            rtb.Render(el);
            var enc = new PngBitmapEncoder();
            enc.Frames.Add(BitmapFrame.Create(rtb));
            using (var f = File.Create(path)) enc.Save(f);
        }

        static void Offscreen(Window w)
        {
            w.WindowStartupLocation = WindowStartupLocation.Manual;
            w.Left = -6000; w.Top = 0; w.ShowActivated = false;
        }

        public static void Shots(string dir)
        {
            try
            {
                Directory.CreateDirectory(dir);
                var c = new MainController(true);
                if (c.Alarms.Count == 0)
                {
                    c.Alarms.Add(new Alarm { Id = 1, Time = "06:30", Label = "起床", Days = new List<int> { 1, 2, 3, 4, 5 }, SnoozeLimit = 1 });
                    c.Alarms.Add(new Alarm { Id = 2, Time = "12:30", Label = "午休", Sound = "tone:chime", Escalate = false, FadeIn = true, Enabled = false });
                    c.Alarms.Add(new Alarm { Id = 3, Time = "21:00", Label = "吃藥", Days = new List<int> { 0, 1, 2, 3, 4, 5, 6 }, Sound = "tone:bell", Escalate = false });
                    c.RenderAlarms();
                }
                Offscreen(c.Win);
                c.Win.Show();
                c.Tick();
                Snap((FrameworkElement)c.Win.Content, Path.Combine(dir, "1-main.png"));
                c.SelectTab(1); c.Tick(); Snap((FrameworkElement)c.Win.Content, Path.Combine(dir, "2-timer.png"));
                c.SelectTab(2); Snap((FrameworkElement)c.Win.Content, Path.Combine(dir, "3-stopwatch.png"));
                c.SelectTab(3); Snap((FrameworkElement)c.Win.Content, Path.Combine(dir, "3b-settings.png"));
                c.SelectTab(0);

                // 編輯視窗（非強制回應方式開啟，截圖後關閉）
                var ed = new Editor(c, c.Alarms[0]);
                Offscreen(ed.Window);
                ed.Window.Owner = null;
                ed.Window.Show();
                Snap((FrameworkElement)ed.Window.Content, Path.Combine(dir, "4-editor.png"));
                ed.Window.Close();

                // 響鈴視窗（小視窗模式）
                c.S.MaxVolume = false;
                c.S.Fullscreen = false;
                c.Ringer.Ring(false, c.Alarms[0]);
                Offscreen(c.Ringer.Window);
                Thread.Sleep(300);
                Snap((FrameworkElement)c.Ringer.Window.Content, Path.Combine(dir, "5-ring.png"));

                // 滑動關閉：拉一半放開 → 不會關；拉到底 → 關閉
                var log = new StringBuilder();
                var rwin = c.Ringer.Window;
                var knob = (System.Windows.Controls.Primitives.Thumb)rwin.FindName("slideKnob");
                c.Ringer.SimulateSlide(0.5);
                log.AppendLine("after 50%: active=" + c.Ringer.Active);
                var until = DateTime.Now.AddMilliseconds(600);
                while (DateTime.Now < until) Application.Current.Dispatcher.Invoke(new Action(() => Thread.Sleep(15)), DispatcherPriority.Background);
                log.AppendLine("knob returned to=" + System.Windows.Controls.Canvas.GetLeft(knob));
                knob.RaiseEvent(new System.Windows.Controls.Primitives.DragDeltaEventArgs(150, 0));
                Snap((FrameworkElement)rwin.Content, Path.Combine(dir, "6-ring-sliding.png"));
                c.Ringer.SimulateSlide(1.0);
                log.AppendLine("after 100%: active=" + c.Ringer.Active);
                File.WriteAllText(Path.Combine(dir, "slide.txt"), log.ToString());
                if (c.Ringer.Active) c.Ringer.Stop(false);

                // 全螢幕模式：檢查視窗是否蓋滿螢幕
                c.S.Fullscreen = true;
                c.Ringer.Ring(false, c.Alarms[0]);
                Flush();
                var rw = c.Ringer.Window;
                File.WriteAllText(Path.Combine(dir, "fullscreen.txt"),
                    "state=" + rw.WindowState + " actual=" + rw.ActualWidth + "x" + rw.ActualHeight +
                    " screen=" + SystemParameters.PrimaryScreenWidth + "x" + SystemParameters.PrimaryScreenHeight);
                c.Ringer.Stop(false);
            }
            catch (Exception e) { File.WriteAllText(Path.Combine(dir, "error.txt"), e.ToString()); }
            Application.Current.Shutdown();
        }

        public static int SelfTest(string outFile)
        {
            var sb = new StringBuilder();
            int fail = 0;
            Action<string, bool> check = (name, ok) => { sb.AppendLine((ok ? "PASS " : "FAIL ") + name); if (!ok) fail++; };
            try
            {
                // 鈴聲檔
                Tones.EnsureFiles();
                foreach (var t in Tones.All)
                {
                    var fi = new FileInfo(Tones.PathOf(t.Key));
                    check("tone " + t.Key + " size=" + (fi.Exists ? fi.Length : 0), fi.Exists && fi.Length > 44100 * 2 * 7);
                }

                // 播放器能開啟鈴聲檔（只開檔，不播放）
                foreach (var key in new[] { "firebell", "classic" })
                {
                    var mp = new MediaPlayer();
                    bool opened = false, failed = false;
                    mp.MediaOpened += (s, e) => opened = true;
                    mp.MediaFailed += (s, e) => failed = true;
                    mp.Open(new Uri(Tones.PathOf(key)));
                    var until = DateTime.Now.AddSeconds(5);
                    while (!opened && !failed && DateTime.Now < until)
                        Application.Current.Dispatcher.Invoke(new Action(() => Thread.Sleep(20)), DispatcherPriority.Background);
                    check("media open " + key + " dur=" + (mp.NaturalDuration.HasTimeSpan ? mp.NaturalDuration.TimeSpan.TotalSeconds.ToString("0.0") : "?"),
                        opened && mp.NaturalDuration.HasTimeSpan && mp.NaturalDuration.TimeSpan.TotalSeconds > 7);
                    mp.Close();
                }

                // 時間計算：以 2026-11-28（週六）10:00 為基準
                var now = new DateTime(2026, 11, 28, 10, 0, 0);
                var weekday = new Alarm { Time = "06:30", Days = new List<int> { 1, 2, 3, 4, 5 } };
                check("weekday next = Mon 06:30", Sched.Next(weekday, now) == new DateTime(2026, 11, 30, 6, 30, 0));
                weekday.SkipDate = "2026-11-30";
                check("skip Monday -> Tue", Sched.Next(weekday, now) == new DateTime(2026, 12, 1, 6, 30, 0));
                var once = new Alarm { Time = "09:00", Days = new List<int>() };
                check("once past today -> tomorrow", Sched.Next(once, now) == new DateTime(2026, 11, 29, 9, 0, 0));
                var snoozed = new Alarm { Time = "09:00", SnoozeUntil = "10:05" };
                check("snooze next", Sched.Next(snoozed, now) == new DateTime(2026, 11, 28, 10, 5, 0));
                bool skip;
                check("due at time", Sched.IsDue(new Alarm { Time = "10:00" }, now, out skip));
                check("not due other day", !Sched.IsDue(new Alarm { Time = "10:00", Days = new List<int> { 1 } }, now, out skip));
                var sk = new Alarm { Time = "10:00", SkipDate = "2026-11-28" };
                check("skip consumes", !Sched.IsDue(sk, now, out skip) && skip);
                check("until text", Sched.Until(now.AddMinutes(90), now) == "1 小時 30 分鐘");

                // 存檔與讀檔
                var list = new List<Alarm> { new Alarm { Id = 5, Time = "07:15", Label = "測試", Days = new List<int> { 0, 6 }, Volume = 0.35, SnoozeLimit = 3 } };
                Store.Save("selftest.json", list);
                var back = Store.Load<List<Alarm>>("selftest.json");
                check("json roundtrip", back != null && back.Count == 1 && back[0].Label == "測試" && back[0].Days.Count == 2 && Math.Abs(back[0].Volume - 0.35) < 1e-9 && back[0].SnoozeLimit == 3);
                File.Delete(Path.Combine(Store.Dir, "selftest.json"));

                // 系統音量（只讀取，不改變）
                float v; bool m;
                check("read system volume", SysVolume.TryGet(out v, out m));
                sb.AppendLine("  volume=" + v + " mute=" + m);

                // 副螢幕切換：只用 VALIDATE 檢查，不會真的切換
                string dinfo;
                bool dok = Display.Check(out dinfo);
                check("primary-only switch validated (screens=" + Display.ScreenCount + ")", dok);
                sb.AppendLine("  " + dinfo);
                foreach (var scr in System.Windows.Forms.Screen.AllScreens)
                    sb.AppendLine("  screen " + scr.DeviceName + " primary=" + scr.Primary + " " + scr.Bounds);

                // 介面可以載入
                foreach (var x in new[] { "Main.xaml", "Editor.xaml", "Ring.xaml" })
                {
                    var w = (Window)Ui.Load(x);
                    check("load " + x, w != null);
                    w.Close();
                }
            }
            catch (Exception e) { sb.AppendLine("EXCEPTION " + e); fail++; }
            sb.AppendLine(fail == 0 ? "ALL PASSED" : fail + " FAILED");
            File.WriteAllText(outFile, sb.ToString());
            return fail;
        }
    }
}
