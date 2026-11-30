using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;

namespace Clock
{
    /// <summary>
    /// 區網上其他裝置正在響時，在右下角顯示小視窗「某某正在響」，可以直接遠端關閉或貪睡。
    /// 對方停止響鈴（或 8 秒沒收到訊號）就自動收起。
    /// </summary>
    public class RemoteRings
    {
        class Item { public Window W; public DateTime Seen; public string Hm; }
        readonly Dictionary<string, Item> items = new Dictionary<string, Item>();
        readonly DispatcherTimer sweep;

        public RemoteRings()
        {
            LanSync.Received += m =>
            {
                if (m.Type != "ring" && m.Type != "stopped") return;
                Application.Current.Dispatcher.BeginInvoke(new Action(() => On(m)));
            };
            sweep = new DispatcherTimer { Interval = TimeSpan.FromSeconds(2) };
            sweep.Tick += (s, e) =>
            {
                foreach (var k in new List<string>(items.Keys))
                    if ((DateTime.Now - items[k].Seen).TotalSeconds > 8) Close(k);
                if (items.Count == 0) sweep.Stop();
            };
        }

        void On(LanSync.Msg m)
        {
            string key = m.Dev + ":" + m.Target;
            if (m.Type == "stopped") { Close(key); return; }
            Item it;
            if (items.TryGetValue(key, out it)) { it.Seen = DateTime.Now; return; }
            it = new Item { Seen = DateTime.Now, Hm = m.Hm };
            it.W = Build(m, key);
            items[key] = it;
            Layout();
            it.W.Show();
            sweep.Start();
            System.Media.SystemSounds.Asterisk.Play();
        }

        void Close(string key)
        {
            Item it;
            if (!items.TryGetValue(key, out it)) return;
            items.Remove(key);
            try { it.W.Close(); } catch { }
            Layout();
        }

        /// <summary>右下角由下往上排</summary>
        void Layout()
        {
            var wa = SystemParameters.WorkArea;
            double y = wa.Bottom - 16;
            foreach (var it in items.Values)
            {
                y -= 132;
                it.W.Left = wa.Right - 340 - 16;
                it.W.Top = y;
                y -= 10;
            }
        }

        Window Build(LanSync.Msg m, string key)
        {
            var w = new Window
            {
                Width = 340, Height = 132, WindowStyle = WindowStyle.None, ResizeMode = ResizeMode.NoResize,
                AllowsTransparency = true, Background = Brushes.Transparent, Topmost = true, ShowInTaskbar = false,
                ShowActivated = false, Title = "鬧鐘 - 其他裝置正在響"
            };
            var title = Ui.Text("🔔 「" + (m.Name.Length > 0 ? m.Name : "其他裝置") + "」正在響", 13, "BrMuted");
            var body = Ui.Text(m.Hm + "  " + (m.Label.Length > 0 ? m.Label : "鬧鐘"), 22, "BrText");
            body.FontWeight = FontWeights.SemiBold;
            body.Margin = new Thickness(0, 4, 0, 10);
            body.TextTrimming = TextTrimming.CharacterEllipsis;

            Func<string, bool, Button> btn = (text, primary) =>
            {
                var b = new Button { Content = text, Height = 34, MinWidth = 96, Margin = new Thickness(0, 0, 8, 0) };
                b.Style = Ui.St(primary ? "Btn" : "GhostBtn");
                return b;
            };
            var off = btn("關閉", true);
            var snooze = btn("貪睡", false);
            off.Click += (s, e) => { LanSync.Send("dismiss", m.Hm, m.Target, "", 4, 500); Close(key); };
            snooze.Click += (s, e) => { LanSync.Send("snooze", m.Hm, m.Target, "", 4, 500); Close(key); };
            var row = new StackPanel { Orientation = Orientation.Horizontal };
            row.Children.Add(off); row.Children.Add(snooze);

            var stack = new StackPanel();
            stack.Children.Add(title); stack.Children.Add(body); stack.Children.Add(row);
            var bd = new Border { CornerRadius = new CornerRadius(14), Padding = new Thickness(18, 14, 18, 14), Child = stack, BorderThickness = new Thickness(1) };
            bd.Background = new SolidColorBrush(Color.FromRgb(0x17, 0x1C, 0x2B));
            bd.SetResourceReference(Border.BorderBrushProperty, "Accent");
            w.Content = bd;
            return w;
        }
    }
}
