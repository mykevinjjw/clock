using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using System.Windows.Threading;

namespace Clock
{
    /// <summary>響鈴畫面與響鈴流程（貪睡、關閉、越響越大聲、系統音量）</summary>
    public class Ringer
    {
        readonly MainController c;
        Window w;
        DispatcherTimer watch;
        bool isTimer, escalated, allowClose, volSaved, prevMute, displaySwitched;
        float prevVol;
        string prevVolDev; // 調音量的是哪個裝置（切換耳機／喇叭後預設裝置會變）
        Alarm alarm;
        DateTime started;
        Button btnSnooze;
        TextBlock txtTime, txtNote;
        Border strobe;

        public Ringer(MainController controller)
        {
            c = controller;
            // 鎖定畫面上的通知按「關閉」
            LockToast.Answered += snooze => { if (Active) Dismiss(); };
            LanSync.Received += m => { if (m.Type == "dismiss" || m.Type == "snooze") Later(() => OnRemote(m)); };
        }

        public bool Active { get { return w != null; } }
        public Window Window { get { return w; } }

        public void Ring(bool timer, Alarm a)
        {
            if (Active) return;
            c.StopPreview();
            c.CloseEditor();
            isTimer = timer; alarm = a; started = DateTime.Now; escalated = false; allowClose = false;
            string label = timer ? "計時結束" : a.DisplayLabel;

            w = (Window)Ui.Load("Ring.xaml");
            w.Icon = Ui.IconImage();
            w.Title = "鬧鐘 - " + label;
            Func<string, object> f = n => w.FindName(n);
            txtTime = (TextBlock)f("txtTime");
            txtNote = (TextBlock)f("txtNote");
            strobe = (Border)f("strobe");
            btnSnooze = (Button)f("btnSnooze");
            ((TextBlock)f("txtLabel")).Text = label;
            txtTime.Text = Sched.HM(DateTime.Now);

            // 背景：主題色的放射漸層
            var acc = ((SolidColorBrush)Application.Current.Resources["Accent"]).Color;
            var bg = new RadialGradientBrush { Center = new Point(0.5, 0.4), GradientOrigin = new Point(0.5, 0.4), RadiusX = 0.75, RadiusY = 0.75 };
            bg.GradientStops.Add(new GradientStop(Ui.Mix(Color.FromRgb(0x0B, 0x0D, 0x14), acc, 0.32), 0));
            bg.GradientStops.Add(new GradientStop(Color.FromRgb(0x07, 0x08, 0x0C), 1));
            ((Grid)f("root")).Background = bg;

            BuildAnimations((Grid)f("pulse"), (Image)f("bell"));

            if (isTimer)
            {
                btnSnooze.Content = "再 1 分鐘";
                btnSnooze.Visibility = Visibility.Visible;
            }
            else UpdateSnoozeButton();
            btnSnooze.Click += (s, e) => Snooze(false);
            SetupSlider((Thumb)f("slideKnob"), (Border)f("slideFill"), (TextBlock)f("slideText"), (Grid)f("slideTrack"));
            w.Closing += (s, e) => { if (!allowClose) e.Cancel = true; };

            // 關閉副螢幕（在顯示響鈴視窗之前切換，視窗才會出現在主螢幕上）
            displaySwitched = c.S.SecondaryOff && !AlarmSound.Muted && Display.PrimaryOnly();

            if (c.S.Fullscreen)
            {
                // 無邊框 + 最大化 = 蓋住整個螢幕（含工作列）
                w.WindowStartupLocation = WindowStartupLocation.CenterScreen;
                w.WindowState = WindowState.Maximized;
            }
            else
            {
                w.Width = 460; w.Height = 600;
                w.WindowStartupLocation = WindowStartupLocation.CenterScreen;
            }

            w.Show();
            w.Activate();
            w.Topmost = true;
            w.Focus();

            if (isTimer) c.Sound.Start(c.S.TimerSound, 0.7, false, c.S.HeadphoneMode, SysLevel());
            else c.Sound.Start(a.Sound, 1, a.FadeIn, c.S.HeadphoneMode, SysLevel()); // 鬧鐘音量 = 電腦實際音量，App 本身開滿
            SetSysVolume();
            Power.KeepAwake(true);
            Power.WakeDisplay();
            c.TrayText("鬧鐘 — " + label);
            LockToast.Show(label, Sched.HM(DateTime.Now));
            // 區網：每 2 秒廣播「我正在響」，其他裝置可以遠端關掉
            ringId = LanSync.NewId(); ringLabel = label;
            beacon = new DispatcherTimer { Interval = TimeSpan.FromSeconds(2) };
            beacon.Tick += (s, e) => Beacon();
            beacon.Start();
            Beacon();

            watch = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
            watch.Tick += (s, e) => Watch();
            watch.Start();
        }

        void BuildAnimations(Grid pulse, Image bell)
        {
            bell.Source = Ui.IconImage();
            for (int i = 0; i < 3; i++)
            {
                var el = new Ellipse { StrokeThickness = 2, Opacity = 0, RenderTransformOrigin = new Point(0.5, 0.5) };
                el.SetResourceReference(Shape.StrokeProperty, "Accent");
                var st = new ScaleTransform(0.35, 0.35);
                el.RenderTransform = st;
                pulse.Children.Insert(0, el);
                var begin = TimeSpan.FromSeconds(i * 0.8);
                var scale = new DoubleAnimation(0.35, 1.15, TimeSpan.FromSeconds(2.4)) { BeginTime = begin, RepeatBehavior = RepeatBehavior.Forever, EasingFunction = new QuadraticEase { EasingMode = EasingMode.EaseOut } };
                var fade = new DoubleAnimation(0.9, 0, TimeSpan.FromSeconds(2.4)) { BeginTime = begin, RepeatBehavior = RepeatBehavior.Forever };
                st.BeginAnimation(ScaleTransform.ScaleXProperty, scale);
                st.BeginAnimation(ScaleTransform.ScaleYProperty, scale);
                el.BeginAnimation(UIElement.OpacityProperty, fade);
            }
            var rot = new RotateTransform();
            bell.RenderTransform = rot;
            rot.BeginAnimation(RotateTransform.AngleProperty, new DoubleAnimation(-14, 14, TimeSpan.FromSeconds(0.25)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever });
        }

        // ---------- 滑動關閉 ----------
        const double KnobMin = 4;
        Thumb knob;
        Border fill;
        TextBlock slideText;
        double knobMax;

        void SetupSlider(Thumb k, Border f, TextBlock t, Grid track)
        {
            knob = k; fill = f; slideText = t;
            knobMax = track.Width - k.Width - KnobMin;
            // 提示文字一明一暗
            t.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(1, 0.35, TimeSpan.FromSeconds(1.1)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever });
            k.DragDelta += (s, e) => SetKnob(Canvas.GetLeft(k) + e.HorizontalChange);
            k.DragCompleted += (s, e) => SlideReleased();
        }

        void SetKnob(double x)
        {
            knob.BeginAnimation(Canvas.LeftProperty, null);
            fill.BeginAnimation(FrameworkElement.WidthProperty, null);
            x = Math.Max(KnobMin, Math.Min(knobMax, x));
            Canvas.SetLeft(knob, x);
            fill.Width = x + knob.Width + KnobMin;
            double p = (x - KnobMin) / (knobMax - KnobMin);
            slideText.Visibility = p > 0.05 ? Visibility.Hidden : Visibility.Visible;
        }

        /// <summary>放開時：拉到底就關閉，沒拉到底就彈回去</summary>
        void SlideReleased()
        {
            if (!Active) return;
            double x = Canvas.GetLeft(knob);
            if (x >= knobMax - 6) { Dismiss(); return; }
            var dur = TimeSpan.FromMilliseconds(220);
            var ease = new QuadraticEase { EasingMode = EasingMode.EaseOut };
            var a1 = new DoubleAnimation(x, KnobMin, dur) { EasingFunction = ease };
            a1.Completed += (s, e) => SetKnob(KnobMin);
            knob.BeginAnimation(Canvas.LeftProperty, a1);
            fill.BeginAnimation(FrameworkElement.WidthProperty, new DoubleAnimation(fill.Width, knob.Width + 2 * KnobMin, dur) { EasingFunction = ease });
            slideText.Visibility = Visibility.Visible;
        }

        /// <summary>測試用：模擬把滑塊拖到 fraction（0~1）的位置再放開</summary>
        public void SimulateSlide(double fraction)
        {
            knob.RaiseEvent(new DragDeltaEventArgs((knobMax - KnobMin) * fraction, 0));
            SlideReleased();
        }

        void UpdateSnoozeButton()
        {
            int left = alarm.SnoozeLimit < 0 ? int.MaxValue : alarm.SnoozeLimit - alarm.SnoozeCount;
            btnSnooze.Visibility = left > 0 ? Visibility.Visible : Visibility.Collapsed;
            btnSnooze.Content = left == int.MaxValue ? "貪睡 " + c.S.SnoozeMin + " 分鐘" : "貪睡（剩 " + left + " 次）";
        }

        /// <summary>響鈴時要把電腦音量調到多少（-1 = 不調）</summary>
        float SysLevel()
        {
            if (AlarmSound.Muted || !(c.S.MaxVolume || !isTimer)) return -1;
            return c.S.MaxVolume ? 1f : (float)alarm.Volume;
        }

        void SetSysVolume()
        {
            float lv = SysLevel();
            if (lv < 0) return;
            string dev = AudioDevices.DefaultId();
            if (!volSaved || dev != prevVolDev)
            {
                if (volSaved && prevVolDev != null) SysVolume.TrySet(prevVol, prevMute, prevVolDev);
                prevVolDev = dev;
                volSaved = SysVolume.TryGet(out prevVol, out prevMute, dev);
            }
            SysVolume.TrySet(lv, false, dev);
        }

        void Watch()
        {
            if (!Active) return;
            txtTime.Text = Sched.HM(DateTime.Now);
            double sec = (DateTime.Now - started).TotalSeconds;
            // 越響越大聲：1 分鐘後換成最強警報、畫面閃爍（音量維持鬧鐘設定）
            if (!isTimer && alarm.Escalate && !escalated && sec >= 60)
            {
                escalated = true;
                c.Sound.Start(Tones.Loudest, 1, false, c.S.HeadphoneMode, SysLevel());
                SetSysVolume();
                strobe.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 0.55, TimeSpan.FromSeconds(0.25)) { AutoReverse = true, RepeatBehavior = RepeatBehavior.Forever });
                txtNote.Text = "已切換成警報聲";
            }
            Power.KeepAwake(true);
            // 5 分鐘都沒反應：可以貪睡就自動貪睡，不能就繼續響
            if (sec >= 300 && btnSnooze.Visibility == Visibility.Visible) Snooze(true);
        }

        bool remote; // 這次動作是其他裝置傳來的（不要再廣播回去）
        string ringId, ringLabel;
        DispatcherTimer beacon;

        void Beacon()
        {
            if (Active && ringId != null) LanSync.Send("ring", Sched.HM(started), ringId, ringLabel, 1, 0);
        }

        /// <summary>
        /// 區網上其他裝置送來關閉／貪睡：指名這次響鈴（遠端按的），
        /// 或是 "*"（對方自己同時間的鬧鐘被關掉，這邊同時間在響的也一起處理）
        /// </summary>
        void OnRemote(LanSync.Msg m)
        {
            if (!Active) return;
            bool mine = m.Target == ringId;
            if (!mine && !(m.Target == "*" && !isTimer && LanSync.Near(m.Hm, Sched.HM(started), 2))) return;
            remote = true;
            try
            {
                if (m.Type == "snooze" && btnSnooze.Visibility == Visibility.Visible) Snooze(false);
                else Dismiss();
            }
            finally { remote = false; }
            if (mine) c.Notify("已由「" + m.Name + "」遠端" + (m.Type == "snooze" ? "貪睡" : "關閉"));
        }

        void Dismiss()
        {
            // 先關掉響鈴畫面，存檔和重畫清單之後再做
            bool timer = isTimer; var a = alarm;
            if (!timer && !remote) LanSync.Send("dismiss", Sched.HM(started), "*", "", 30, 2000);
            Stop(true);
            Later(() =>
            {
                if (timer) c.TimerReset();
                else
                {
                    a.SnoozeUntil = null; a.SnoozeCount = 0;
                    if (a.Days.Count == 0) a.Enabled = false;
                    c.SaveAlarms(); c.RenderAlarms();
                }
                c.Notify(timer ? "計時結束" : "早安！");
            });
        }

        static void Later(Action act)
        {
            Application.Current.Dispatcher.BeginInvoke(act, DispatcherPriority.Background);
        }

        void Snooze(bool auto)
        {
            if (isTimer)
            {
                Stop(true);
                c.TimerStart(TimeSpan.FromMinutes(1));
                c.Notify("再計時 1 分鐘");
                return;
            }
            if (!auto && !remote) LanSync.Send("snooze", Sched.HM(started), "*", "", 30, 2000);
            alarm.SnoozeCount++;
            alarm.SnoozeUntil = Sched.HM(DateTime.Now.AddMinutes(c.S.SnoozeMin));
            Stop(true);
            Later(() =>
            {
                c.SaveAlarms(); c.RenderAlarms();
                c.Notify((auto ? "沒有回應，" : "") + c.S.SnoozeMin + " 分鐘後再響");
            });
        }

        /// <summary>結束響鈴並恢復系統狀態</summary>
        public void Stop(bool restoreVolume) { Stop(restoreVolume, false); }

        /// <summary>
        /// 先停聲音、立刻關掉視窗，再到背景恢復音量和螢幕（切換螢幕要 1~3 秒，放在介面執行緒會卡住）。
        /// wait = true 時（結束程式）等恢復做完。
        /// </summary>
        public void Stop(bool restoreVolume, bool wait)
        {
            if (!Active) return;
            if (watch != null) watch.Stop();
            if (beacon != null) { beacon.Stop(); beacon = null; }
            if (ringId != null) { LanSync.Send("stopped", Sched.HM(started), ringId, "", 3, 700); ringId = null; }
            c.Sound.Stop();
            allowClose = true;
            var win = w;
            w = null;
            win.Close();
            c.TrayText("鬧鐘");
            LockToast.Hide();
            Power.KeepAwake(false);

            bool vol = volSaved && restoreVolume, disp = displaySwitched;
            float pv = prevVol; bool pm = prevMute; string pd = prevVolDev;
            volSaved = false; displaySwitched = false;
            if (!vol && !disp) return;
            Action restore = () =>
            {
                if (vol) SysVolume.TrySet(pv, pm, pd);
                if (disp) Display.Restore();
            };
            if (wait) { restore(); return; }
            var th = new System.Threading.Thread(() => restore());
            th.IsBackground = false; // 程式結束前也要做完
            th.SetApartmentState(System.Threading.ApartmentState.MTA);
            th.Start();
        }
    }
}
