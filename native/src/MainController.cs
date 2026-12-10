using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using Path = System.Windows.Shapes.Path;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using System.Windows.Threading;
using WF = System.Windows.Forms;

namespace Clock
{
    public class MainController
    {
        public readonly Window Win;
        public Settings S;
        public List<Alarm> Alarms;
        public readonly AlarmSound Sound = new AlarmSound();
        public readonly Ringer Ringer;
        public Editor OpenEditor;

        readonly WakeTimer wake = new WakeTimer();
        WF.NotifyIcon tray;
        bool quitting;
        DateTime lastCheckedMinute = DateTime.MinValue;

        // 主視窗元件
        readonly RadioButton tabAlarm, tabTimer, tabSw;
        readonly Grid pageAlarm, pageTimer, pageSw, pageSettings;
        readonly RadioButton tabSet;
        Border btnGear;
        readonly Canvas clockFace;
        readonly System.Windows.Documents.Run txtNowHM, txtNowS, txtSwMain, txtSwCs;
        readonly TextBlock txtDate, txtNext, txtToast, txtTimerRemain, txtTimerEnd;
        readonly Border nextPill, toast;
        readonly StackPanel listAlarms, musicList, swatches, swLaps;
        readonly ComboBox cbSnooze, cbTimerSound, cbHeadphone;
        readonly CheckBox swMaxVol, swFullscreen, swSecondary, swWake, swAutostart, swLan, swAutoUpdate, swBeta;
        Button btnUpdate; TextBlock txtVersion, txtUpdate; DispatcherTimer updateTimer; bool updating;
        readonly TextBox tbLanCode;
        RemoteRings remoteRings;
        readonly Path timerArc;
        readonly StackPanel timerIdle, timerRun;
        readonly Button btnTimerPause, btnSwStart, btnSwLap;
        RotateTransform hRot, mRot, sRot;

        static readonly string[] Themes = { "#4F9CFF", "#A78BFA", "#34D399", "#FB923C", "#F472B6", "#FACC15" };

        public MainController(bool startHidden)
        {
            Display.Restore(); // 上次響鈴中途關閉程式的話，把副螢幕開回來
            Tones.EnsureFiles();
            S = Store.Load<Settings>("settings.json") ?? new Settings();
            Alarms = Store.Load<List<Alarm>>("alarms.json") ?? new List<Alarm>();
            foreach (var a in Alarms) a.Fix();
            Ui.SetAccent(S.Accent);

            Win = (Window)Ui.Load("Main.xaml");
            Ui.CustomChrome(Win);
            Win.Icon = Ui.IconImage();
            Func<string, object> f = n => Win.FindName(n);
            tabAlarm = (RadioButton)f("tabAlarm"); tabTimer = (RadioButton)f("tabTimer"); tabSw = (RadioButton)f("tabSw");
            pageAlarm = (Grid)f("pageAlarm"); pageTimer = (Grid)f("pageTimer"); pageSw = (Grid)f("pageSw");
            pageSettings = (Grid)f("pageSettings"); tabSet = (RadioButton)f("tabSet");
            clockFace = (Canvas)f("clockFace");
            txtNowHM = (System.Windows.Documents.Run)f("txtNowHM"); txtNowS = (System.Windows.Documents.Run)f("txtNowS");
            txtSwMain = (System.Windows.Documents.Run)f("txtSwMain"); txtSwCs = (System.Windows.Documents.Run)f("txtSwCs");
            txtDate = (TextBlock)f("txtDate"); txtNext = (TextBlock)f("txtNext"); txtToast = (TextBlock)f("txtToast");
            txtTimerRemain = (TextBlock)f("txtTimerRemain"); txtTimerEnd = (TextBlock)f("txtTimerEnd");
            nextPill = (Border)f("nextPill"); toast = (Border)f("toast");
            listAlarms = (StackPanel)f("listAlarms"); musicList = (StackPanel)f("musicList");
            swatches = (StackPanel)f("swatches"); swLaps = (StackPanel)f("swLaps");
            cbSnooze = (ComboBox)f("cbSnooze"); cbHeadphone = (ComboBox)f("cbHeadphone"); cbTimerSound = (ComboBox)f("cbTimerSound");
            swMaxVol = (CheckBox)f("swMaxVol"); swFullscreen = (CheckBox)f("swFullscreen"); swSecondary = (CheckBox)f("swSecondary");
            swWake = (CheckBox)f("swWake"); swAutostart = (CheckBox)f("swAutostart");
            swLan = (CheckBox)f("swLan"); swAutoUpdate = (CheckBox)f("swAutoUpdate"); swBeta = (CheckBox)f("swBeta");
            btnUpdate = (Button)f("btnUpdate"); txtVersion = (TextBlock)f("txtVersion"); txtUpdate = (TextBlock)f("txtUpdate"); tbLanCode = (TextBox)f("tbLanCode");
            timerArc = (Path)f("timerArc"); timerIdle = (StackPanel)f("timerIdle"); timerRun = (StackPanel)f("timerRun");
            btnTimerPause = (Button)f("btnTimerPause"); btnSwStart = (Button)f("btnSwStart"); btnSwLap = (Button)f("btnSwLap");

            Win.Closing += (s, e) => { if (!quitting) { e.Cancel = true; Win.Hide(); } };
            ((Button)f("btnAdd")).Click += (s, e) => EditAlarm(null);

            LockToast.Init();
            Ringer = new Ringer(this);
            wake.Fired += () => Win.Dispatcher.BeginInvoke(new Action(() => { Power.WakeDisplay(); Tick(); }));

            BuildClockFace();
            SetupTabs();
            SetupSettings();
            SetupTimer();
            SetupStopwatch();
            SetupTray();
            AutoStart.RefreshPath();
            RenderAlarms();
            HookPower();

            var tick = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(200) };
            tick.Tick += (s, e) => Tick();
            tick.Start();
            Tick();

            if (!startHidden) Win.Show();
        }

        // ======================= 更新 =======================
        void SetupUpdates()
        {
            Updater.CleanupOld();
            txtVersion.Text = "版本 " + Updater.Current + (Store.IsPortable ? "（便攜版）" : Install.IsInstalled ? "（安裝版）" : "");
            swAutoUpdate.IsChecked = S.UpdateAsked && !S.NoAutoUpdate;
            swAutoUpdate.Click += (s, e) => { S.NoAutoUpdate = swAutoUpdate.IsChecked != true; S.UpdateAsked = true; SaveSettings(); };
            swBeta.IsChecked = S.BetaUpdates;
            swBeta.Click += (s, e) => { S.BetaUpdates = swBeta.IsChecked == true; S.SkipVersion = null; SaveSettings(); };
            btnUpdate.Click += (s, e) => CheckUpdate(true);
            ((Button)Win.FindName("btnAbout")).Click += (s, e) => About.Show(Win, Updater.Current);
            if (Store.IsTestProfile) return;
            // 開啟 20 秒後檢查一次，之後每 12 小時
            updateTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(20) };
            updateTimer.Tick += (s, e) =>
            {
                if (!S.UpdateAsked)
                {
                    // 第一次：先徵求同意（沒同意就不連網）；視窗沒開或正在響就晚點再問
                    if (!Win.IsVisible || Ringer.Active) { updateTimer.Interval = TimeSpan.FromMinutes(1); return; }
                    S.UpdateAsked = true;
                    S.NoAutoUpdate = MessageBox.Show(Win, "要讓鬧鐘自動檢查新版嗎？\n\n每天連到 GitHub 查一次有沒有新版本，有的話會先問你要不要更新。只會送出一般的網路請求，不包含你的鬧鐘或任何個人資料。之後可以在設定裡關掉。", "鬧鐘 - 更新", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes;
                    swAutoUpdate.IsChecked = !S.NoAutoUpdate;
                    SaveSettings();
                }
                updateTimer.Interval = TimeSpan.FromHours(12);
                if (!S.NoAutoUpdate) CheckUpdate(false);
            };
            updateTimer.Start();
        }

        /// <summary>manual = true：使用者按「檢查更新」，連不上或已是最新都要告訴他</summary>
        public void CheckUpdate(bool manual)
        {
            if (updating) return;
            updating = true;
            btnUpdate.IsEnabled = false;
            if (manual) txtUpdate.Text = "檢查中…";
            bool beta = S.BetaUpdates;
            var th = new System.Threading.Thread(() =>
            {
                Updater.Release r = null; Exception err = null;
                try { r = Updater.Check(beta); } catch (Exception ex) { err = ex; }
                Win.Dispatcher.BeginInvoke(new Action(() =>
                {
                    updating = false;
                    btnUpdate.IsEnabled = true;
                    if (err != null) { if (manual) txtUpdate.Text = "連不上 GitHub，稍後再試"; return; }
                    if (r == null) { txtUpdate.Text = manual ? "已經是最新版" : ""; return; }
                    txtUpdate.Text = "有新版 " + r.Version;
                    if (!manual && (S.SkipVersion == r.Version || Ringer.Active)) return;
                    if (!manual && !Win.IsVisible) { pendingUpdate = r; if (tray != null) tray.ShowBalloonTip(5000, "鬧鐘有新版 " + r.Version, "點這裡更新", WF.ToolTipIcon.Info); return; }
                    AskUpdate(r);
                }));
            });
            th.IsBackground = true;
            th.Start();
        }

        Updater.Release pendingUpdate;

        void AskUpdate(Updater.Release r)
        {
            ShowMain();
            string notes = (r.Notes ?? "").Replace("\r", "");
            if (notes.Length > 700) notes = notes.Substring(0, 700) + "…";
            var res = MessageBox.Show(Win, "有新版 " + r.Version + (r.Pre ? "（beta）" : "") + "，目前是 " + Updater.Current + "。\n\n" + notes + "\n\n要現在更新嗎？更新完會自動重新開啟。",
                "鬧鐘 - 更新", MessageBoxButton.YesNo, MessageBoxImage.Information);
            if (res != MessageBoxResult.Yes) { S.SkipVersion = r.Version; SaveSettings(); return; }
            InstallUpdate(r);
        }

        void InstallUpdate(Updater.Release r)
        {
            updating = true;
            btnUpdate.IsEnabled = false;
            var th = new System.Threading.Thread(() =>
            {
                Exception err = null;
                try { Updater.Download(r, p => Win.Dispatcher.BeginInvoke(new Action(() => txtUpdate.Text = "下載中 " + p + "%"))); }
                catch (Exception ex) { err = ex; Program.Log(ex); }
                Win.Dispatcher.BeginInvoke(new Action(() =>
                {
                    updating = false;
                    btnUpdate.IsEnabled = true;
                    if (err != null)
                    {
                        txtUpdate.Text = "更新失敗";
                        if (MessageBox.Show(Win, "自動更新失敗：" + err.Message + "\n\n要開啟下載頁面手動下載嗎？", "鬧鐘 - 更新", MessageBoxButton.YesNo, MessageBoxImage.Warning) == MessageBoxResult.Yes)
                            try { System.Diagnostics.Process.Start(r.Html ?? Updater.Page); } catch { }
                        return;
                    }
                    if (Ringer.Active) { txtUpdate.Text = "已下載，關掉鬧鐘後重新開啟就是新版"; return; }
                    Updater.Restart();
                    Quit();
                }));
            });
            th.IsBackground = true;
            th.Start();
        }

        // ======================= 共用 =======================
        public void SaveAlarms() { Store.Save("alarms.json", Alarms); }
        public void SaveSettings() { Store.Save("settings.json", S); }

        public void ShowMain()
        {
            Win.Show();
            if (Win.WindowState == WindowState.Minimized) Win.WindowState = WindowState.Normal;
            // 從背景叫出來時 Windows 常不給前景：先暫時置頂把它拉到最上層，再取消置頂
            Win.Topmost = true;
            Win.Activate();
            Win.Topmost = false;
            Win.Focus();
        }

        /// <summary>主視窗開著就顯示小提示，否則用系統匣通知</summary>
        public void Notify(string msg)
        {
            if (Win.IsVisible && Win.WindowState != WindowState.Minimized)
            {
                txtToast.Text = msg;
                var a = new DoubleAnimationUsingKeyFrames();
                a.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(200))));
                a.KeyFrames.Add(new LinearDoubleKeyFrame(1, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(2600))));
                a.KeyFrames.Add(new LinearDoubleKeyFrame(0, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(2900))));
                toast.BeginAnimation(UIElement.OpacityProperty, a);
            }
            else if (tray != null) tray.ShowBalloonTip(3000, "鬧鐘", msg, WF.ToolTipIcon.None);
        }

        public void TrayText(string t) { if (tray != null) tray.Text = t.Length > 63 ? t.Substring(0, 63) : t; }

        public void Quit()
        {
            quitting = true;
            BackupTask.Remove(); // 使用者自己結束：不要再被備援叫起來（更新重開時新版會重新登記）
            Ringer.Stop(true, true);
            Sound.Stop();
            if (tray != null) { tray.Visible = false; tray.Dispose(); }
            Application.Current.Shutdown();
        }

        void SetupTray()
        {
            tray = new WF.NotifyIcon();
            using (var s = Ui.Resource("icon.ico")) tray.Icon = new System.Drawing.Icon(s, WF.SystemInformation.SmallIconSize);
            tray.Text = "鬧鐘";
            tray.BalloonTipClicked += (s2, e2) => { if (pendingUpdate != null) { var r = pendingUpdate; pendingUpdate = null; AskUpdate(r); } };
            var menu = new WF.ContextMenuStrip();
            menu.Items.Add("開啟鬧鐘", null, (s, e) => ShowMain());
            menu.Items.Add(new WF.ToolStripSeparator());
            var auto = new WF.ToolStripMenuItem("開機時自動啟動") { CheckOnClick = true };
            auto.Click += (s, e) => { AutoStart.Set(auto.Checked); swAutostart.IsChecked = AutoStart.Get(); };
            menu.Items.Add(auto);
            menu.Items.Add(new WF.ToolStripSeparator());
            menu.Items.Add("結束", null, (s, e) => Quit());
            menu.Opening += (s, e) => auto.Checked = AutoStart.Get();
            tray.ContextMenuStrip = menu;
            tray.MouseClick += (s, e) => { if (e.Button == WF.MouseButtons.Left) ShowMain(); };
            tray.BalloonTipClicked += (s, e) => ShowMain();
            tray.Visible = true;
        }

        // ======================= 主迴圈 =======================
        public void Tick()
        {
            var now = DateTime.Now;
            if (Win.IsVisible)
            {
                if (pageAlarm.Visibility == Visibility.Visible) UpdateClock(now);
                if (pageTimer.Visibility == Visibility.Visible) RenderTimer();
            }
            TimerTick(now);

            // 每分鐘檢查一次；電腦剛從睡眠醒來時，補檢查最近 15 分鐘內錯過的鬧鐘
            var cur = new DateTime(now.Year, now.Month, now.Day, now.Hour, now.Minute, 0);
            if (lastCheckedMinute == DateTime.MinValue) lastCheckedMinute = cur.AddMinutes(-1);
            if (cur <= lastCheckedMinute) return;
            var from = lastCheckedMinute.AddMinutes(1);
            if ((cur - from).TotalMinutes > 15) from = cur.AddMinutes(-15);
            lastCheckedMinute = cur;

            Alarm due = null;
            bool changed = false;
            for (var m = from; m <= cur; m = m.AddMinutes(1))
                foreach (var a in Alarms)
                {
                    bool skip;
                    if (Sched.IsDue(a, m, out skip)) { if (due == null) due = a; }
                    else if (skip) { a.SkipDate = null; changed = true; }
                }
            if (changed) SaveAlarms();
            RenderAlarms();
            if (due != null && !Ringer.Active) Ringer.Ring(false, due);
        }

        // ======================= 時鐘 =======================
        void BuildClockFace()
        {
            const double C = 80;
            var face = new Ellipse { Width = 160, Height = 160, StrokeThickness = 1.5, Fill = new SolidColorBrush(Color.FromArgb(0x0A, 255, 255, 255)) };
            face.SetResourceReference(Shape.StrokeProperty, "BrLine");
            clockFace.Children.Add(face);
            for (int i = 0; i < 60; i++)
            {
                bool major = i % 5 == 0;
                double a = i * 6 * Math.PI / 180, r1 = major ? 63 : 68, r2 = 72;
                var l = new Line
                {
                    X1 = C + Math.Sin(a) * r1, Y1 = C - Math.Cos(a) * r1, X2 = C + Math.Sin(a) * r2, Y2 = C - Math.Cos(a) * r2,
                    StrokeThickness = major ? 2.6 : 1, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round
                };
                l.SetResourceReference(Shape.StrokeProperty, major ? "BrText" : "BrMuted");
                clockFace.Children.Add(l);
            }
            hRot = AddHand(C - 36, 4.5, "BrText", 0);
            mRot = AddHand(C - 56, 3, "BrText", 0);
            sRot = AddHand(C - 62, 1.4, "Accent", 13);
            var hub = new Ellipse { Width = 9, Height = 9 };
            hub.SetResourceReference(Shape.FillProperty, "Accent");
            Canvas.SetLeft(hub, C - 4.5); Canvas.SetTop(hub, C - 4.5);
            clockFace.Children.Add(hub);
        }

        RotateTransform AddHand(double tipY, double width, string brush, double tail)
        {
            var l = new Line { X1 = 80, Y1 = 80 + tail, X2 = 80, Y2 = tipY, StrokeThickness = width, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
            l.SetResourceReference(Shape.StrokeProperty, brush);
            var rt = new RotateTransform(0, 80, 80);
            l.RenderTransform = rt;
            clockFace.Children.Add(l);
            return rt;
        }

        void UpdateClock(DateTime now)
        {
            double s = now.Second + now.Millisecond / 1000.0;
            hRot.Angle = (now.Hour % 12) * 30 + now.Minute * 0.5;
            mRot.Angle = now.Minute * 6 + s * 0.1;
            sRot.Angle = s * 6;
            txtNowHM.Text = now.ToString("HH:mm");
            txtNowS.Text = ":" + now.ToString("ss");
            txtDate.Text = now.ToString("M月d日 dddd", new System.Globalization.CultureInfo("zh-TW"));
        }

        // ======================= 分頁 =======================
        void SetupTabs()
        {
            RoutedEventHandler sw = (s, e) =>
            {
                pageAlarm.Visibility = tabAlarm.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
                pageTimer.Visibility = tabTimer.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
                pageSw.Visibility = tabSw.IsChecked == true ? Visibility.Visible : Visibility.Collapsed;
                bool set = tabSet.IsChecked == true;
                pageSettings.Visibility = set ? Visibility.Visible : Visibility.Collapsed;
                if (btnGear != null)
                {
                    btnGear.Tag = set ? "Accent" : null;
                    ((TextBlock)btnGear.Child).SetResourceReference(TextBlock.ForegroundProperty, set ? "Accent" : "BrMuted");
                }
                Tick();
            };
            tabAlarm.Checked += sw; tabTimer.Checked += sw; tabSw.Checked += sw; tabSet.Checked += sw;
            // 右上角齒輪：開關設定頁（再按一次回到鬧鐘）
            btnGear = Ui.AddCaptionIcon(Win, "", "設定", 48, () =>
            {
                if (tabSet.IsChecked == true) tabAlarm.IsChecked = true;
                else tabSet.IsChecked = true;
            });
        }

        public void SelectTab(int i)
        {
            (i == 0 ? tabAlarm : i == 1 ? tabTimer : i == 2 ? tabSw : tabSet).IsChecked = true;
        }

        // ======================= 鬧鐘列表 =======================
        public void RenderAlarms()
        {
            var now = DateTime.Now;
            Alarms.Sort((x, y) => string.CompareOrdinal(x.Time, y.Time));
            listAlarms.Children.Clear();
            if (Alarms.Count == 0)
            {
                var empty = Ui.Text("還沒有鬧鐘\n按右下角 + 新增一個", 14, "BrMuted");
                empty.TextAlignment = TextAlignment.Center;
                empty.HorizontalAlignment = HorizontalAlignment.Center;
                empty.Margin = new Thickness(0, 30, 0, 30);
                listAlarms.Children.Add(empty);
            }
            foreach (var a in Alarms) listAlarms.Children.Add(AlarmCard(a, now));

            DateTime? best = null;
            foreach (var a in Alarms) { var d = Sched.Next(a, now); if (d != null && (best == null || d < best)) best = d; }
            if (best != null)
            {
                txtNext.Text = "下次鬧鐘 " + Sched.When(best.Value, now) + " · 還有 " + Sched.Until(best.Value, now);
                txtNext.SetResourceReference(TextBlock.ForegroundProperty, "BrText");
                nextPill.SetResourceReference(Border.BackgroundProperty, "AccentSoft");
                nextPill.SetResourceReference(Border.BorderBrushProperty, "Accent");
            }
            else
            {
                txtNext.Text = "沒有開啟的鬧鐘";
                txtNext.SetResourceReference(TextBlock.ForegroundProperty, "BrMuted");
                nextPill.SetResourceReference(Border.BackgroundProperty, "BrCard");
                nextPill.SetResourceReference(Border.BorderBrushProperty, "BrLine");
            }

            // 從睡眠喚醒：記下最近要響的時間
            DateTime? wakeAt = best;
            if (timerState == TimerState.Running && (wakeAt == null || timerEnd < wakeAt)) wakeAt = timerEnd;
            nextRing = S.WakeFromSleep ? wakeAt : null;
            ArmWake(false);
            // 備援：程式萬一沒在跑，Windows 工作排程器會在鬧鐘前把它叫起來
            BackupTask.Schedule(best, S.WakeFromSleep);
        }

        DateTime? nextRing;

        /// <summary>
        /// 設定喚醒計時器：平常提前 45 秒叫醒電腦；
        /// 如果提前的時間已經過了（例如離鬧鐘不到 45 秒才睡），就改成在鬧鐘那一刻叫醒。
        /// force = 電腦正要睡眠，一定要重新設定。
        /// </summary>
        void ArmWake(bool force)
        {
            var now = DateTime.Now;
            if (nextRing == null || nextRing.Value <= now.AddSeconds(1)) { wake.Arm(null, force); return; }
            var at = nextRing.Value.AddSeconds(-45);
            // 進入睡眠要花幾秒，太接近的提前時間可能在睡著前就過了
            if (at <= now.AddSeconds(force ? 30 : 5)) at = nextRing.Value;
            wake.Arm(at, force);
        }

        /// <summary>系統要進入睡眠時重新設定喚醒計時器（確保時間在未來）</summary>
        void HookPower()
        {
            var hwnd = new System.Windows.Interop.WindowInteropHelper(Win).EnsureHandle();
            var src = System.Windows.Interop.HwndSource.FromHwnd(hwnd);
            if (src == null) return;
            src.AddHook((IntPtr h, int msg, IntPtr wp, IntPtr lp, ref bool handled) =>
            {
                const int WM_POWERBROADCAST = 0x218, PBT_APMSUSPEND = 0x4;
                if (msg == WM_POWERBROADCAST && wp.ToInt32() == PBT_APMSUSPEND)
                {
                    try { ArmWake(true); }
                    catch (Exception e) { Program.Log(e); }
                }
                return IntPtr.Zero;
            });
        }

        FrameworkElement AlarmCard(Alarm a, DateTime now)
        {
            var card = new Border
            {
                CornerRadius = new CornerRadius(16), BorderThickness = new Thickness(1), Padding = new Thickness(18, 14, 16, 14),
                Margin = new Thickness(0, 0, 0, 10), Cursor = Cursors.Hand, Opacity = a.Enabled ? 1 : 0.45
            };
            card.SetResourceReference(Border.BackgroundProperty, "BrCard");
            card.SetResourceReference(Border.BorderBrushProperty, "BrLine");
            card.MouseEnter += (s, e) => card.SetResourceReference(Border.BackgroundProperty, "BrCardHover");
            card.MouseLeave += (s, e) => card.SetResourceReference(Border.BackgroundProperty, "BrCard");
            card.MouseLeftButtonUp += (s, e) => EditAlarm(a);

            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition());
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            card.Child = grid;

            var left = new StackPanel();
            grid.Children.Add(left);

            var top = new StackPanel { Orientation = Orientation.Horizontal };
            var time = Ui.Text(a.Time, 32, null);
            time.FontWeight = FontWeights.Light;
            time.SetResourceReference(TextBlock.FontFamilyProperty, "NumFont");
            top.Children.Add(time);
            var label = Ui.Text(a.DisplayLabel, 14, null);
            label.VerticalAlignment = VerticalAlignment.Bottom;
            label.Margin = new Thickness(10, 0, 0, 8);
            label.TextTrimming = TextTrimming.CharacterEllipsis;
            label.MaxWidth = 220;
            top.Children.Add(label);
            left.Children.Add(top);

            // 星期
            var days = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(0, 4, 0, 0) };
            if (a.Days.Count == 0) days.Children.Add(Chip("只響一次", false));
            else
                for (int i = 0; i < 7; i++)
                {
                    bool on = a.Days.Contains(i);
                    var d = new Border { Width = 21, Height = 21, CornerRadius = new CornerRadius(10.5), Margin = new Thickness(0, 0, 4, 0) };
                    var t = Ui.Text(Sched.DayNames[i], 11, on ? "Accent" : "BrMuted");
                    t.HorizontalAlignment = HorizontalAlignment.Center; t.VerticalAlignment = VerticalAlignment.Center;
                    if (on) { d.SetResourceReference(Border.BackgroundProperty, "AccentSoft"); t.FontWeight = FontWeights.Bold; }
                    d.Child = t;
                    days.Children.Add(d);
                }
            left.Children.Add(days);

            // 標籤
            var tags = new WrapPanel { Margin = new Thickness(0, 6, 0, 0) };
            if (a.SnoozeLimit == 0) tags.Children.Add(Chip("不能貪睡", true));
            else if (a.SnoozeLimit > 0) tags.Children.Add(Chip("貪睡最多 " + a.SnoozeLimit + " 次", false));
            if (a.Escalate) tags.Children.Add(Chip("越響越大聲", false));
            if (a.FadeIn) tags.Children.Add(Chip("溫和喚醒", false));
            if (a.Enabled && !string.IsNullOrEmpty(a.SkipDate)) tags.Children.Add(Chip("跳過 " + a.SkipDate.Substring(5).Replace('-', '/'), true));
            if (tags.Children.Count > 0) left.Children.Add(tags);

            var sub = "♪ " + AlarmSound.Name(a.Sound);
            var nf = Sched.Next(a, now);
            if (!string.IsNullOrEmpty(a.SnoozeUntil)) sub += " · 貪睡至 " + a.SnoozeUntil;
            else if (nf != null) sub += " · 還有 " + Sched.Until(nf.Value, now);
            var subT = Ui.Text(sub, 12, "BrMuted");
            subT.Margin = new Thickness(0, 6, 0, 0);
            subT.TextTrimming = TextTrimming.CharacterEllipsis;
            left.Children.Add(subT);

            var sw = new CheckBox { Style = Ui.St("Switch"), IsChecked = a.Enabled, Margin = new Thickness(10, 0, 0, 0) };
            Grid.SetColumn(sw, 1);
            sw.Click += (s, e) =>
            {
                a.Enabled = sw.IsChecked == true;
                a.SnoozeUntil = null; a.SnoozeCount = 0; a.SkipDate = null;
                SaveAlarms(); RenderAlarms();
                if (a.Enabled) { var n = Sched.Next(a, DateTime.Now); if (n != null) Notify("鬧鐘將在 " + Sched.Until(n.Value, DateTime.Now) + "後響起"); }
            };
            grid.Children.Add(sw);
            return card;
        }

        static Border Chip(string text, bool hot)
        {
            var b = new Border { CornerRadius = new CornerRadius(10), BorderThickness = new Thickness(1), Padding = new Thickness(8, 1, 8, 2), Margin = new Thickness(0, 0, 6, 4) };
            b.SetResourceReference(Border.BackgroundProperty, "BrCard");
            if (hot) b.BorderBrush = new SolidColorBrush(Color.FromArgb(0x66, 0xFF, 0x9F, 0x0A));
            else b.SetResourceReference(Border.BorderBrushProperty, "BrLine");
            b.Child = Ui.Text(text, 11, hot ? "BrWarn" : "BrMuted");
            return b;
        }

        public void EditAlarm(Alarm a)
        {
            if (OpenEditor != null) return;
            StopPreview();
            var ed = new Editor(this, a);
            OpenEditor = ed;
            var result = ed.ShowDialog();
            OpenEditor = null;
            StopPreview();
            if (result == Editor.Result.Deleted)
            {
                Alarms.Remove(a);
                SaveAlarms(); RenderAlarms(); Notify("已刪除");
            }
            else if (result == Editor.Result.Saved)
            {
                if (a == null) Alarms.Add(ed.Value);
                SaveAlarms(); RenderAlarms();
                var n = Sched.Next(ed.Value, DateTime.Now);
                if (n != null) Notify("鬧鐘將在 " + Sched.Until(n.Value, DateTime.Now) + "後響起");
            }
        }

        public void CloseEditor() { if (OpenEditor != null) OpenEditor.Cancel(); }

        // ======================= 鈴聲選單 / 試聽 =======================
        public const string ImportTag = "__import";

        public bool FillingSounds; // 重建選單時不要觸發試聽

        public void FillSounds(ComboBox cb, string selected, bool withImport)
        {
            FillingSounds = true;
            cb.Items.Clear();
            Action<string> header = t => cb.Items.Add(new ComboBoxItem { Content = t, IsEnabled = false });
            header("強力叫醒（推薦）");
            foreach (var t in Tones.All) if (t.Loud) cb.Items.Add(new ComboBoxItem { Content = t.Name, Tag = "tone:" + t.Key });
            header("一般");
            foreach (var t in Tones.All) if (!t.Loud) cb.Items.Add(new ComboBoxItem { Content = t.Name, Tag = "tone:" + t.Key });
            var win = AlarmSound.WindowsSounds();
            if (win.Count > 0)
            {
                header("Windows 內建");
                foreach (var w in win) cb.Items.Add(new ComboBoxItem { Content = w.Value, Tag = w.Key });
            }
            var music = AlarmSound.MusicFiles();
            if (music.Count > 0)
            {
                header("我的音樂");
                foreach (var m in music) cb.Items.Add(new ComboBoxItem { Content = "♪ " + System.IO.Path.GetFileNameWithoutExtension(m), Tag = "file:" + m });
            }
            if (withImport) cb.Items.Add(new ComboBoxItem { Content = "＋ 匯入音樂檔…", Tag = ImportTag });
            SelectSound(cb, selected);
            FillingSounds = false;
        }

        public static void SelectSound(ComboBox cb, string id)
        {
            foreach (ComboBoxItem it in cb.Items) if ((string)it.Tag == id) { cb.SelectedItem = it; return; }
            foreach (ComboBoxItem it in cb.Items) if ((string)it.Tag == "tone:classic") { cb.SelectedItem = it; return; }
        }

        public static string SelectedSound(ComboBox cb)
        {
            var it = cb.SelectedItem as ComboBoxItem;
            return it != null ? (string)it.Tag : "tone:classic";
        }

        Button previewBtn;
        DispatcherTimer previewTimer;

        public void TogglePreview(Button btn, string soundId, double volume, bool systemVolume = false)
        {
            bool same = previewBtn == btn;
            StopPreview();
            if (!same) StartPreview(btn, soundId, volume, systemVolume);
        }

        // 試聽鬧鐘時把電腦音量暫時調成鬧鐘音量（跟真的響時一樣大聲），停下來再還原
        bool previewVolSaved; float previewPrevVol; bool previewPrevMute; string previewVolDev;

        /// <summary>systemVolume = true：volume 是電腦實際音量（鬧鐘用）；false：只是這個 App 的音量</summary>
        public void StartPreview(Button btn, string soundId, double volume, bool systemVolume = false)
        {
            StopPreview();
            if (soundId == ImportTag) return;
            if (systemVolume && !Ringer.Active && !AlarmSound.Muted)
            {
                float lv = S.MaxVolume ? 1f : (float)volume;
                Sound.Start(soundId, 1, false, S.HeadphoneMode, lv);
                previewVolDev = AudioDevices.DefaultId();
                if (!previewVolSaved) previewVolSaved = SysVolume.TryGet(out previewPrevVol, out previewPrevMute, previewVolDev);
                SysVolume.TrySet(lv, false, previewVolDev);
            }
            else Sound.Start(soundId, volume, false);
            previewBtn = btn;
            btn.Content = "■";
            btn.SetResourceReference(Control.BackgroundProperty, "Accent");
            previewTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(8) };
            previewTimer.Tick += (s, e) => StopPreview();
            previewTimer.Start();
        }

        public void StopPreview()
        {
            if (previewBtn == null) return;
            if (previewTimer != null) previewTimer.Stop();
            if (!Ringer.Active) Sound.Stop();
            if (previewVolSaved && !Ringer.Active) SysVolume.TrySet(previewPrevVol, previewPrevMute, previewVolDev);
            previewVolSaved = false;
            previewBtn.Content = "▶";
            previewBtn.ClearValue(Control.BackgroundProperty);
            previewBtn = null;
        }

        /// <summary>匯入音樂：複製到資料夾，回傳鈴聲 id（取消則 null）</summary>
        public string ImportMusic(Window owner)
        {
            var dlg = new Microsoft.Win32.OpenFileDialog
            {
                Title = "選擇音樂檔",
                Filter = "音樂檔|*.mp3;*.wav;*.wma;*.m4a;*.aac;*.flac|所有檔案|*.*"
            };
            if (dlg.ShowDialog(owner) != true) return null;
            try
            {
                var name = System.IO.Path.GetFileName(dlg.FileName);
                var dest = System.IO.Path.Combine(Store.MusicDir, name);
                int n = 2;
                while (File.Exists(dest) && !string.Equals(dest, dlg.FileName, StringComparison.OrdinalIgnoreCase))
                    dest = System.IO.Path.Combine(Store.MusicDir, System.IO.Path.GetFileNameWithoutExtension(name) + " (" + n++ + ")" + System.IO.Path.GetExtension(name));
                File.Copy(dlg.FileName, dest, true);
                RenderMusic();
                Notify("已匯入「" + System.IO.Path.GetFileNameWithoutExtension(dest) + "」");
                return "file:" + System.IO.Path.GetFileName(dest);
            }
            catch (Exception e)
            {
                MessageBox.Show(owner, "匯入失敗：" + e.Message, "鬧鐘", MessageBoxButton.OK, MessageBoxImage.Warning);
                return null;
            }
        }

        // ======================= 設定 =======================
        void SetupSettings()
        {
            foreach (var m in new[] { 3, 5, 10, 15 }) cbSnooze.Items.Add(new ComboBoxItem { Content = m + " 分鐘", Tag = m });
            foreach (ComboBoxItem it in cbSnooze.Items) if ((int)it.Tag == S.SnoozeMin) cbSnooze.SelectedItem = it;
            if (cbSnooze.SelectedItem == null) cbSnooze.SelectedIndex = 1;
            cbSnooze.SelectionChanged += (s, e) => { S.SnoozeMin = (int)((ComboBoxItem)cbSnooze.SelectedItem).Tag; SaveSettings(); };
            foreach (var n in new[] { "耳機和喇叭都響", "只從耳機", "只從喇叭" }) cbHeadphone.Items.Add(new ComboBoxItem { Content = n });
            cbHeadphone.SelectedIndex = Math.Max(0, Math.Min(2, S.HeadphoneMode));
            cbHeadphone.SelectionChanged += (s, e) => { S.HeadphoneMode = cbHeadphone.SelectedIndex; SaveSettings(); };

            swMaxVol.IsChecked = S.MaxVolume;
            swMaxVol.Click += (s, e) => { S.MaxVolume = swMaxVol.IsChecked == true; SaveSettings(); };
            swFullscreen.IsChecked = S.Fullscreen;
            swFullscreen.Click += (s, e) => { S.Fullscreen = swFullscreen.IsChecked == true; SaveSettings(); };
            swSecondary.IsChecked = S.SecondaryOff;
            swSecondary.Click += (s, e) => { S.SecondaryOff = swSecondary.IsChecked == true; SaveSettings(); };
            swWake.IsChecked = S.WakeFromSleep;
            swWake.Click += (s, e) => { S.WakeFromSleep = swWake.IsChecked == true; SaveSettings(); RenderAlarms(); };
            swAutostart.IsChecked = AutoStart.Get();
            swAutostart.Click += (s, e) => { AutoStart.Set(swAutostart.IsChecked == true); swAutostart.IsChecked = AutoStart.Get(); };
            // 區網同步：打開時沒有配對碼就自動產生一組，手機上輸入同一組即可
            swLan.IsChecked = S.LanSync;
            tbLanCode.Text = S.LanCode ?? "";
            tbLanCode.IsEnabled = S.LanSync;
            swLan.Click += (s, e) =>
            {
                S.LanSync = swLan.IsChecked == true;
                if (S.LanSync && string.IsNullOrWhiteSpace(S.LanCode)) S.LanCode = LanSync.NewCode();
                tbLanCode.Text = S.LanCode; tbLanCode.IsEnabled = S.LanSync;
                SaveSettings(); LanSync.Configure(S.LanSync, S.LanCode);
            };
            tbLanCode.LostKeyboardFocus += (s, e) =>
            {
                var v = tbLanCode.Text.Trim();
                if (v.Length == 0) { tbLanCode.Text = S.LanCode; return; }
                if (v == S.LanCode) return;
                S.LanCode = v; SaveSettings(); LanSync.Configure(S.LanSync, S.LanCode);
            };
            tbLanCode.KeyDown += (s, e) => { if (e.Key == System.Windows.Input.Key.Enter) Keyboard.ClearFocus(); };
            remoteRings = new RemoteRings();
            LanSync.Configure(S.LanSync, S.LanCode);
            SetupUpdates();

            foreach (var hex in Themes)
            {
                var c = Ui.ParseColor(hex);
                var b = new Button { Width = 26, Height = 26, Margin = new Thickness(4, 0, 0, 0), Cursor = Cursors.Hand, Tag = hex, FocusVisualStyle = null };
                var ring = new Border { CornerRadius = new CornerRadius(13), Background = new SolidColorBrush(c), BorderThickness = new Thickness(2.5) };
                b.Template = MakeContentTemplate();
                b.Content = ring;
                b.Click += (s, e) => { S.Accent = (string)((Button)s).Tag; SaveSettings(); Ui.SetAccent(S.Accent); MarkSwatch(); };
                swatches.Children.Add(b);
            }
            MarkSwatch();

            ((Button)Win.FindName("btnImport")).Click += (s, e) => ImportMusic(Win);
            RenderMusic();
        }

        static ControlTemplate MakeContentTemplate()
        {
            var t = new ControlTemplate(typeof(Button));
            t.VisualTree = new FrameworkElementFactory(typeof(ContentPresenter));
            return t;
        }

        void MarkSwatch()
        {
            foreach (Button b in swatches.Children)
                ((Border)b.Content).BorderBrush = string.Equals((string)b.Tag, S.Accent, StringComparison.OrdinalIgnoreCase) ? Brushes.White : Brushes.Transparent;
        }

        void RenderMusic()
        {
            musicList.Children.Clear();
            var files = AlarmSound.MusicFiles();
            if (files.Count == 0) { musicList.Children.Add(Ui.Text("可以匯入 MP3、WAV 等音樂檔當鈴聲", 13, "BrMuted")); }
            foreach (var f in files)
            {
                var row = new DockPanel { Margin = new Thickness(0, 2, 0, 2) };
                var del = new Button { Content = "✕", Style = Ui.St("IconBtn"), ToolTip = "刪除" };
                DockPanel.SetDock(del, Dock.Right);
                var file = f;
                del.Click += (s, e) =>
                {
                    var name = System.IO.Path.GetFileNameWithoutExtension(file);
                    if (MessageBox.Show(Win, "刪除「" + name + "」？\n使用它的鬧鐘會改回預設鈴聲。", "鬧鐘", MessageBoxButton.OKCancel, MessageBoxImage.Question) != MessageBoxResult.OK) return;
                    Sound.Stop();
                    try { File.Delete(System.IO.Path.Combine(Store.MusicDir, file)); } catch (Exception ex) { Program.Log(ex); }
                    foreach (var a in Alarms) if (a.Sound == "file:" + file) a.Sound = "tone:classic";
                    if (S.TimerSound == "file:" + file) { S.TimerSound = "tone:digital"; SaveSettings(); }
                    SaveAlarms(); RenderMusic(); RenderAlarms();
                };
                row.Children.Add(del);
                var t = Ui.Text("♪ " + System.IO.Path.GetFileNameWithoutExtension(f), 13, null);
                t.TextTrimming = TextTrimming.CharacterEllipsis;
                t.VerticalAlignment = VerticalAlignment.Center;
                row.Children.Add(t);
                musicList.Children.Add(row);
            }
            FillSounds(cbTimerSound, S.TimerSound, true);
        }

        // ======================= 計時器 =======================
        enum TimerState { Idle, Running, Paused }
        TimerState timerState = TimerState.Idle;
        DateTime timerEnd;
        TimeSpan timerRemain, timerTotal;
        Spin tH, tM, tS;

        void SetupTimer()
        {
            var spins = (StackPanel)Win.FindName("timerSpins");
            tH = new Spin(23, "時"); tM = new Spin(59, "分"); tS = new Spin(59, "秒");
            tM.Value = 5;
            spins.Children.Add(tH.Root); spins.Children.Add(Spin.Colon());
            spins.Children.Add(tM.Root); spins.Children.Add(Spin.Colon());
            spins.Children.Add(tS.Root);

            var presets = (WrapPanel)Win.FindName("timerPresets");
            foreach (var m in new[] { 1, 3, 5, 10, 15, 25, 30, 60 })
            {
                var b = new Button { Content = m == 60 ? "1 小時" : m + " 分", Style = Ui.St("ChipBtn"), Tag = m };
                b.Click += (s, e) =>
                {
                    int mm = (int)((Button)s).Tag;
                    tH.Value = mm / 60; tM.Value = mm % 60; tS.Value = 0;
                    TimerStart(TimeSpan.FromMinutes(mm));
                };
                presets.Children.Add(b);
            }

            FillSounds(cbTimerSound, S.TimerSound, true);
            var play = (Button)Win.FindName("btnTimerPlay");
            cbTimerSound.SelectionChanged += (s, e) =>
            {
                if (FillingSounds || cbTimerSound.SelectedItem == null) return;
                var id = SelectedSound(cbTimerSound);
                if (id == ImportTag)
                {
                    var got = ImportMusic(Win);
                    FillSounds(cbTimerSound, got ?? S.TimerSound, true);
                    if (got == null) return;
                    id = got;
                }
                S.TimerSound = id; SaveSettings();
                StartPreview(play, id, 0.7);
            };
            play.Click += (s, e) => TogglePreview(play, SelectedSound(cbTimerSound), 0.7);

            ((Button)Win.FindName("btnTimerStart")).Click += (s, e) =>
            {
                var t = new TimeSpan(tH.Value, tM.Value, tS.Value);
                if (t <= TimeSpan.Zero) { Notify("請設定時間"); return; }
                StopPreview();
                TimerStart(t);
            };
            btnTimerPause.Click += (s, e) =>
            {
                if (timerState == TimerState.Running) { timerRemain = timerEnd - DateTime.Now; timerState = TimerState.Paused; }
                else if (timerState == TimerState.Paused) { timerEnd = DateTime.Now + timerRemain; timerState = TimerState.Running; }
                RenderTimer(); RenderAlarms();
            };
            ((Button)Win.FindName("btnTimerAdd")).Click += (s, e) =>
            {
                timerTotal += TimeSpan.FromMinutes(1);
                if (timerState == TimerState.Running) timerEnd = timerEnd.AddMinutes(1); else timerRemain += TimeSpan.FromMinutes(1);
                RenderTimer(); RenderAlarms();
            };
            ((Button)Win.FindName("btnTimerCancel")).Click += (s, e) => TimerReset();
            RenderTimer();
        }

        public void TimerStart(TimeSpan t)
        {
            timerTotal = t; timerRemain = t; timerEnd = DateTime.Now + t;
            timerState = TimerState.Running;
            RenderTimer(); RenderAlarms();
        }

        public void TimerReset()
        {
            timerState = TimerState.Idle;
            RenderTimer(); RenderAlarms();
        }

        void TimerTick(DateTime now)
        {
            if (timerState != TimerState.Running || now < timerEnd) return;
            timerState = TimerState.Idle;
            if (Ringer.Active) { Notify("計時結束"); RenderTimer(); }
            else Ringer.Ring(true, null);
        }

        void RenderTimer()
        {
            bool active = timerState != TimerState.Idle;
            timerIdle.Visibility = active ? Visibility.Collapsed : Visibility.Visible;
            timerRun.Visibility = active ? Visibility.Visible : Visibility.Collapsed;
            if (!active) return;
            var remain = timerState == TimerState.Running ? timerEnd - DateTime.Now : timerRemain;
            txtTimerRemain.Text = Sched.Duration(remain, timerTotal.TotalHours >= 1);
            txtTimerEnd.Text = timerState == TimerState.Running ? "鈴響時間 " + Sched.HM(timerEnd) : "已暫停";
            btnTimerPause.Content = timerState == TimerState.Running ? "暫停" : "繼續";
            double frac = timerTotal.TotalMilliseconds > 0 ? Math.Max(0, remain.TotalMilliseconds) / timerTotal.TotalMilliseconds : 0;
            timerArc.Data = Arc(130, 130, 125, frac);
        }

        static Geometry Arc(double cx, double cy, double r, double frac)
        {
            if (frac <= 0.0005) return Geometry.Empty;
            if (frac >= 0.9995) return new EllipseGeometry(new Point(cx, cy), r, r);
            double ang = frac * 2 * Math.PI;
            var start = new Point(cx, cy - r);
            var end = new Point(cx + r * Math.Sin(ang), cy - r * Math.Cos(ang));
            var fig = new PathFigure { StartPoint = start, IsClosed = false };
            fig.Segments.Add(new ArcSegment(end, new Size(r, r), 0, frac > 0.5, SweepDirection.Clockwise, true));
            var g = new PathGeometry();
            g.Figures.Add(fig);
            return g;
        }

        // ======================= 碼錶 =======================
        readonly Stopwatch sw = new Stopwatch();
        readonly List<TimeSpan> laps = new List<TimeSpan>();
        DispatcherTimer swTimer;

        void SetupStopwatch()
        {
            swTimer = new DispatcherTimer(DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(30) };
            swTimer.Tick += (s, e) => RenderSw();
            btnSwStart.Click += (s, e) =>
            {
                if (sw.IsRunning) { sw.Stop(); swTimer.Stop(); } else { sw.Start(); swTimer.Start(); }
                btnSwStart.Content = sw.IsRunning ? "暫停" : "繼續";
                btnSwLap.Content = sw.IsRunning ? "計圈" : "重設";
                btnSwLap.IsEnabled = true;
                RenderSw();
            };
            btnSwLap.Click += (s, e) =>
            {
                if (sw.IsRunning) { laps.Add(sw.Elapsed); RenderLaps(); return; }
                sw.Reset(); laps.Clear();
                btnSwStart.Content = "開始"; btnSwLap.Content = "計圈"; btnSwLap.IsEnabled = false;
                RenderLaps(); RenderSw();
            };
        }

        static void FmtSw(TimeSpan t, out string main, out string cs)
        {
            main = (t.Hours > 0 ? (int)t.TotalHours + ":" : "") + t.Minutes.ToString("00") + ":" + t.Seconds.ToString("00");
            cs = "." + (t.Milliseconds / 10).ToString("00");
        }

        void RenderSw()
        {
            string m, c;
            FmtSw(sw.Elapsed, out m, out c);
            txtSwMain.Text = m; txtSwCs.Text = c;
        }

        void RenderLaps()
        {
            swLaps.Children.Clear();
            var splits = new List<TimeSpan>();
            for (int i = 0; i < laps.Count; i++) splits.Add(laps[i] - (i > 0 ? laps[i - 1] : TimeSpan.Zero));
            TimeSpan best = splits.Count > 1 ? splits.Min() : TimeSpan.MinValue, worst = splits.Count > 1 ? splits.Max() : TimeSpan.MinValue;
            for (int i = splits.Count - 1; i >= 0; i--)
            {
                string m1, c1, m2, c2;
                FmtSw(splits[i], out m1, out c1); FmtSw(laps[i], out m2, out c2);
                var g = new Grid { Margin = new Thickness(4, 0, 4, 0) };
                g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
                var a = Ui.Text("第 " + (i + 1) + " 圈", 15, "BrMuted");
                var b = Ui.Text(m1 + c1, 15, null);
                b.HorizontalAlignment = HorizontalAlignment.Center;
                if (splits[i] == best) b.Foreground = new SolidColorBrush(Color.FromRgb(0x34, 0xC7, 0x59));
                else if (splits[i] == worst) b.SetResourceReference(TextBlock.ForegroundProperty, "BrDanger");
                var c = Ui.Text(m2 + c2, 15, "BrMuted");
                c.HorizontalAlignment = HorizontalAlignment.Right;
                Grid.SetColumn(b, 1); Grid.SetColumn(c, 2);
                foreach (var t in new[] { b, c }) t.SetResourceReference(TextBlock.FontFamilyProperty, "NumFont");
                g.Children.Add(a); g.Children.Add(b); g.Children.Add(c);
                var row = new Border { Padding = new Thickness(0, 11, 0, 11), BorderThickness = new Thickness(0, 0, 0, 1), Child = g };
                row.SetResourceReference(Border.BorderBrushProperty, "BrLine");
                swLaps.Children.Add(row);
            }
        }
    }
}
