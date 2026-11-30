using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;

namespace Clock
{
    /// <summary>新增 / 編輯鬧鐘的對話框</summary>
    public class Editor
    {
        public enum Result { Cancelled, Saved, Deleted }

        readonly MainController c;
        readonly Alarm original;
        public Alarm Value { get; private set; }
        readonly Window w;
        Result result = Result.Cancelled;

        readonly Spin hour, minute;
        readonly TextBox tbLabel;
        readonly ToggleButton[] dayBtns = new ToggleButton[7];
        readonly ComboBox cbSound, cbSnoozeLimit;
        readonly Button btnPlay;
        readonly Slider sVolume;
        readonly TextBlock txtVol, txtSkip;
        readonly CheckBox ckEscalate, ckFade, ckSkip;
        string skipDateCandidate;

        public Editor(MainController controller, Alarm alarm)
        {
            c = controller;
            original = alarm;
            var src = alarm ?? Alarm.CreateNew();

            w = (Window)Ui.Load("Editor.xaml");
            if (c.Win.IsVisible) w.Owner = c.Win; else w.WindowStartupLocation = WindowStartupLocation.CenterScreen;
            Func<string, object> f = n => w.FindName(n);

            ((TextBlock)f("txtTitle")).Text = alarm == null ? "新增鬧鐘" : "編輯鬧鐘";
            ((Border)f("root")).MouseLeftButtonDown += (s, e) => { try { w.DragMove(); } catch { } };

            // 時間
            hour = new Spin(23, null); minute = new Spin(59, null);
            var spins = (StackPanel)f("timeSpins");
            spins.Children.Add(hour.Root); spins.Children.Add(Spin.Colon()); spins.Children.Add(minute.Root);
            var hm = src.Time.Split(':');
            hour.Value = int.Parse(hm[0]); minute.Value = int.Parse(hm[1]);
            hour.Changed += UpdateSkip; minute.Changed += UpdateSkip;

            tbLabel = (TextBox)f("tbLabel");
            tbLabel.Text = src.Label;

            // 星期
            var days = (UniformGrid)f("days");
            for (int i = 0; i < 7; i++)
            {
                var b = new ToggleButton { Content = Sched.DayNames[i], Style = Ui.St("DayToggle"), IsChecked = src.Days.Contains(i) };
                b.Click += (s, e) => UpdateSkip();
                dayBtns[i] = b;
                days.Children.Add(b);
            }
            var presets = (WrapPanel)f("dayPresets");
            foreach (var p in new[] { new[] { "只響一次", "" }, new[] { "平日", "12345" }, new[] { "週末", "06" }, new[] { "每天", "0123456" } })
            {
                var set = p[1];
                var b = new Button { Content = p[0], Style = Ui.St("ChipBtn") };
                b.Click += (s, e) => { for (int i = 0; i < 7; i++) dayBtns[i].IsChecked = set.Contains((char)('0' + i)); UpdateSkip(); };
                presets.Children.Add(b);
            }

            // 鈴聲 / 音量
            cbSound = (ComboBox)f("cbSound");
            btnPlay = (Button)f("btnPlay");
            sVolume = (Slider)f("sVolume");
            txtVol = (TextBlock)f("txtVol");
            c.FillSounds(cbSound, src.Sound, true);
            string lastSound = MainController.SelectedSound(cbSound);
            cbSound.SelectionChanged += (s, e) =>
            {
                if (c.FillingSounds || cbSound.SelectedItem == null) return;
                var id = MainController.SelectedSound(cbSound);
                if (id == MainController.ImportTag)
                {
                    var got = c.ImportMusic(w);
                    c.FillSounds(cbSound, got ?? lastSound, true);
                    if (got == null) return;
                    id = got;
                }
                lastSound = id;
                c.StartPreview(btnPlay, id, sVolume.Value / 100, true);
            };
            btnPlay.Click += (s, e) => c.TogglePreview(btnPlay, MainController.SelectedSound(cbSound), sVolume.Value / 100, true);
            sVolume.Value = Math.Round(src.Volume * 100);
            txtVol.Text = (int)sVolume.Value + "%";
            sVolume.ValueChanged += (s, e) => { sVolume.Value = Math.Round(sVolume.Value / 5) * 5; txtVol.Text = (int)sVolume.Value + "%"; };
            sVolume.PreviewMouseLeftButtonUp += (s, e) => c.StartPreview(btnPlay, MainController.SelectedSound(cbSound), sVolume.Value / 100, true);

            // 叫醒強度
            cbSnoozeLimit = (ComboBox)f("cbSnoozeLimit");
            foreach (var o in new[] { new object[] { "不限次數", -1 }, new object[] { "最多 3 次", 3 }, new object[] { "最多 1 次", 1 }, new object[] { "不允許貪睡", 0 } })
                cbSnoozeLimit.Items.Add(new ComboBoxItem { Content = o[0], Tag = o[1] });
            foreach (ComboBoxItem it in cbSnoozeLimit.Items) if ((int)it.Tag == src.SnoozeLimit) cbSnoozeLimit.SelectedItem = it;
            if (cbSnoozeLimit.SelectedItem == null) cbSnoozeLimit.SelectedIndex = 0;
            ckEscalate = (CheckBox)f("ckEscalate"); ckEscalate.IsChecked = src.Escalate;
            ckFade = (CheckBox)f("ckFade"); ckFade.IsChecked = src.FadeIn;

            ckSkip = (CheckBox)f("ckSkip"); txtSkip = (TextBlock)f("txtSkip");
            UpdateSkip();
            ckSkip.IsChecked = alarm != null && alarm.SkipDate != null && alarm.SkipDate == skipDateCandidate;

            // 按鈕
            var del = (Button)f("btnDelete");
            del.Visibility = alarm == null ? Visibility.Collapsed : Visibility.Visible;
            del.Click += (s, e) =>
            {
                if (MessageBox.Show(w, "刪除這個鬧鐘？", "鬧鐘", MessageBoxButton.OKCancel, MessageBoxImage.Question) != MessageBoxResult.OK) return;
                result = Result.Deleted; w.Close();
            };
            ((Button)f("btnCancel")).Click += (s, e) => w.Close();
            ((Button)f("btnSave")).Click += (s, e) => Save();
            w.PreviewKeyDown += (s, e) => { if (e.Key == Key.Escape) w.Close(); };
            w.Closed += (s, e) => c.StopPreview();
        }

        List<int> Days()
        {
            var d = new List<int>();
            for (int i = 0; i < 7; i++) if (dayBtns[i].IsChecked == true) d.Add(i);
            return d;
        }

        string TimeText() { return hour.Value.ToString("00") + ":" + minute.Value.ToString("00"); }

        /// <summary>只有「編輯中的重複鬧鐘」可以跳過下一次</summary>
        void UpdateSkip()
        {
            if (ckSkip == null) return;
            var days = Days();
            skipDateCandidate = null;
            if (original != null && days.Count > 0)
            {
                var draft = new Alarm { Time = TimeText(), Days = days, Enabled = true };
                var occ = Sched.Occurrences(draft, DateTime.Now, 1);
                if (occ.Count > 0)
                {
                    skipDateCandidate = Sched.DateKey(occ[0]);
                    txtSkip.Text = "跳過下一次（" + Sched.When(occ[0], DateTime.Now) + "）";
                }
            }
            ckSkip.Visibility = skipDateCandidate != null ? Visibility.Visible : Visibility.Collapsed;
        }

        void Save()
        {
            var a = original ?? Alarm.CreateNew();
            a.Time = TimeText();
            a.Label = tbLabel.Text.Trim();
            a.Days = Days();
            var snd = MainController.SelectedSound(cbSound);
            a.Sound = snd == MainController.ImportTag ? "tone:classic" : snd;
            a.Volume = sVolume.Value / 100;
            a.Escalate = ckEscalate.IsChecked == true;
            a.FadeIn = ckFade.IsChecked == true;
            a.SnoozeLimit = (int)((ComboBoxItem)cbSnoozeLimit.SelectedItem).Tag;
            a.Enabled = true; a.SnoozeUntil = null; a.SnoozeCount = 0;
            a.SkipDate = skipDateCandidate != null && ckSkip.IsChecked == true ? skipDateCandidate : null;
            Value = a;
            result = Result.Saved;
            w.Close();
        }

        public Result ShowDialog()
        {
            w.ShowDialog();
            return result;
        }

        public void Cancel() { result = Result.Cancelled; w.Close(); }

        public Window Window { get { return w; } }
    }
}
