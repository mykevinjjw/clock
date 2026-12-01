using System;
using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace Clock
{
    public static class Ui
    {
        public static Stream Resource(string name)
        {
            return Assembly.GetExecutingAssembly().GetManifestResourceStream("Clock." + name);
        }

        /// <summary>從內嵌資源載入 XAML</summary>
        public static object Load(string name)
        {
            object o;
            using (var s = Resource(name)) o = XamlReader.Load(s);
            var w = o as Window;
            if (w != null) w.SourceInitialized += (x, e) => DarkTitleBar(w);
            return o;
        }

        /// <summary>
        /// 自己畫的標題列：背景跟視窗連成一片，左邊小圖示和標題，右邊扁平的最小化／最大化／關閉。
        /// 拖曳、雙擊最大化、貼齊都還是交給 Windows 處理（WindowChrome）。
        /// </summary>
        public static void CustomChrome(Window w)
        {
            // 沒有標題列：只保留邊緣調整大小，Windows 11 的圓角和陰影
            System.Windows.Shell.WindowChrome.SetWindowChrome(w, new System.Windows.Shell.WindowChrome
            {
                CaptionHeight = 0, ResizeBorderThickness = new Thickness(6),
                GlassFrameThickness = new Thickness(0), CornerRadius = new CornerRadius(0), UseAeroCaptionButtons = false
            });

            var old = (FrameworkElement)w.Content;
            w.Content = null;
            var root = new Grid();
            root.Children.Add(old);

            // 右上角一顆小圓鈕：收到系統匣
            var t = new TextBlock
            {
                Text = "\uE8BB", FontSize = 9, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
                FontFamily = new FontFamily("Segoe Fluent Icons, Segoe MDL2 Assets")
            };
            t.SetResourceReference(TextBlock.ForegroundProperty, "BrMuted");
            var close = new Border
            {
                Width = 28, Height = 28, CornerRadius = new CornerRadius(14), Child = t, Cursor = Cursors.Hand,
                HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 22, 14, 0),
                Background = Brushes.Transparent, ToolTip = "收到系統匣（Esc）"
            };
            close.MouseEnter += (s, e) => { close.Background = new SolidColorBrush(Color.FromArgb(0x22, 0xFF, 0xFF, 0xFF)); t.SetResourceReference(TextBlock.ForegroundProperty, "BrText"); };
            close.MouseLeave += (s, e) => { close.Background = Brushes.Transparent; t.SetResourceReference(TextBlock.ForegroundProperty, "BrMuted"); };
            close.MouseLeftButtonDown += (s, e) => e.Handled = true;
            close.MouseLeftButtonUp += (s, e) => { e.Handled = true; if (close.IsMouseOver) w.Close(); };
            root.Children.Add(close);
            w.Content = root;

            // 拖曳空白處移動視窗（按鈕、輸入框等會自己處理點擊，不會被拖走）
            // 只有真的拖動超過幾個像素才移動視窗，單純點一下照常傳給卡片／按鈕
            Point? down = null;
            // 只有視窗最上方（分頁列那一帶）可以拖動
            w.PreviewMouseLeftButtonDown += (s, e) => { var p = e.GetPosition(w); down = p.Y <= 64 ? p : (Point?)null; };
            w.PreviewMouseLeftButtonUp += (s, e) => down = null;
            w.MouseMove += (s, e) =>
            {
                if (down == null || e.LeftButton != MouseButtonState.Pressed) { down = null; return; }
                if (Mouse.Captured != null) return; // 正在拖滑桿、捲軸或選文字
                var d = e.GetPosition(w) - down.Value;
                if (Math.Abs(d.X) < 5 && Math.Abs(d.Y) < 5) return;
                down = null;
                try { w.DragMove(); } catch (InvalidOperationException) { }
            };
            w.KeyDown += (s, e) => { if (e.Key == Key.Escape) w.Close(); };
            w.StateChanged += (s, e) => root.Margin = w.WindowState == WindowState.Maximized ? new Thickness(7) : new Thickness(0);
        }

        /// <summary>在視窗右上角（關閉鈕左邊）加一顆小圓形圖示按鈕；回傳按鈕本身方便切換外觀</summary>
        public static Border AddCaptionIcon(Window w, string glyph, string tip, double right, Action act)
        {
            var root = (Grid)w.Content;
            var t = new TextBlock
            {
                Text = glyph, FontSize = 13, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
                FontFamily = new FontFamily("Segoe Fluent Icons, Segoe MDL2 Assets")
            };
            t.SetResourceReference(TextBlock.ForegroundProperty, "BrMuted");
            var b = new Border
            {
                Width = 28, Height = 28, CornerRadius = new CornerRadius(14), Child = t, Cursor = Cursors.Hand,
                HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 22, right, 0),
                Background = Brushes.Transparent, ToolTip = tip
            };
            b.MouseEnter += (s, e) => { b.Background = new SolidColorBrush(Color.FromArgb(0x22, 0xFF, 0xFF, 0xFF)); t.SetResourceReference(TextBlock.ForegroundProperty, "BrText"); };
            b.MouseLeave += (s, e) => { b.Background = Brushes.Transparent; t.SetResourceReference(TextBlock.ForegroundProperty, b.Tag as string ?? "BrMuted"); };
            b.MouseLeftButtonDown += (s, e) => e.Handled = true;
            b.MouseLeftButtonUp += (s, e) => { e.Handled = true; if (b.IsMouseOver) act(); };
            root.Children.Add(b);
            return b;
        }

        static Border CaptionButton(string glyph, bool isClose, Action act)
        {
            var t = new TextBlock
            {
                Text = glyph, FontSize = 10, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
                FontFamily = new FontFamily("Segoe Fluent Icons, Segoe MDL2 Assets")
            };
            t.SetResourceReference(TextBlock.ForegroundProperty, "BrText");
            var b = new Border { Width = 46, Background = Brushes.Transparent, Child = t };
            System.Windows.Shell.WindowChrome.SetIsHitTestVisibleInChrome(b, true);
            var hover = isClose ? (Brush)new SolidColorBrush(Color.FromRgb(0xE8, 0x11, 0x23)) : new SolidColorBrush(Color.FromArgb(0x1C, 0xFF, 0xFF, 0xFF));
            b.MouseEnter += (s, e) => { b.Background = hover; if (isClose) t.Foreground = Brushes.White; };
            b.MouseLeave += (s, e) => { b.Background = Brushes.Transparent; if (isClose) t.SetResourceReference(TextBlock.ForegroundProperty, "BrText"); };
            b.MouseLeftButtonDown += (s, e) => { e.Handled = true; b.CaptureMouse(); };
            b.MouseLeftButtonUp += (s, e) =>
            {
                bool inside = b.IsMouseOver;
                b.ReleaseMouseCapture();
                b.Background = Brushes.Transparent;
                if (inside) act();
            };
            return b;
        }

        [System.Runtime.InteropServices.DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr h, int attr, ref int value, int size);

        /// <summary>標題列改成深色、跟視窗背景同色（Windows 11；Windows 10 只會變深色）</summary>
        public static void DarkTitleBar(Window w)
        {
            try
            {
                var h = new System.Windows.Interop.WindowInteropHelper(w).Handle;
                int on = 1, caption = 0x002B1A15 /* #151A2B */, text = 0x00F4ECE8 /* #E8ECF4 */, border = 0x003C2C26 /* #262C3C */;
                DwmSetWindowAttribute(h, 20, ref on, 4);       // DWMWA_USE_IMMERSIVE_DARK_MODE
                DwmSetWindowAttribute(h, 35, ref caption, 4);  // DWMWA_CAPTION_COLOR
                DwmSetWindowAttribute(h, 36, ref text, 4);     // DWMWA_TEXT_COLOR
                DwmSetWindowAttribute(h, 34, ref border, 4);   // DWMWA_BORDER_COLOR
                int round = 2;
                DwmSetWindowAttribute(h, 33, ref round, 4);    // DWMWA_WINDOW_CORNER_PREFERENCE = 圓角
            }
            catch (Exception e) { Program.Log(e); }
        }

        public static T F<T>(FrameworkElement root, string name) where T : class
        {
            var o = root.FindName(name) as T;
            if (o == null) throw new InvalidOperationException("XAML 找不到元件：" + name);
            return o;
        }

        public static Style St(string key) { return (Style)Application.Current.Resources[key]; }

        static ImageSource icon;
        public static ImageSource IconImage()
        {
            if (icon != null) return icon;
            var bi = new BitmapImage();
            bi.BeginInit();
            bi.StreamSource = Resource("icon.png");
            bi.CacheOption = BitmapCacheOption.OnLoad;
            bi.EndInit();
            bi.Freeze();
            return icon = bi;
        }

        public static TextBlock Text(string s, double size, string brushKey)
        {
            var t = new TextBlock { Text = s, FontSize = size };
            if (brushKey != null) t.SetResourceReference(TextBlock.ForegroundProperty, brushKey);
            return t;
        }

        public static Color ParseColor(string hex)
        {
            try { return (Color)ColorConverter.ConvertFromString(hex); }
            catch { return Color.FromRgb(0x4F, 0x9C, 0xFF); }
        }

        /// <summary>切換主題色：所有使用 DynamicResource 的地方會即時更新</summary>
        public static void SetAccent(string hex)
        {
            var c = ParseColor(hex);
            var R = Application.Current.Resources;
            R["Accent"] = Frozen(new SolidColorBrush(c));
            R["AccentSoft"] = Frozen(new SolidColorBrush(Color.FromArgb(0x33, c.R, c.G, c.B)));
            var g = new RadialGradientBrush();
            g.GradientStops.Add(new GradientStop(Color.FromArgb(0x48, c.R, c.G, c.B), 0));
            g.GradientStops.Add(new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 1));
            R["AccentGlow"] = Frozen(g);
        }

        static Freezable Frozen(Freezable f) { f.Freeze(); return f; }

        public static Color Mix(Color a, Color b, double t)
        {
            return Color.FromRgb((byte)(a.R + (b.R - a.R) * t), (byte)(a.G + (b.G - a.G) * t), (byte)(a.B + (b.B - a.B) * t));
        }
    }

    /// <summary>數字轉輪：▲▼（按住會連續跳）、滾輪、鍵盤上下鍵、直接輸入</summary>
    public class Spin
    {
        public readonly StackPanel Root;
        public readonly TextBox Box;
        readonly int max;
        public event Action Changed;

        public Spin(int max, string unit)
        {
            this.max = max;
            var up = new RepeatButton { Content = "▲", Style = Ui.St("SpinBtn") };
            var down = new RepeatButton { Content = "▼", Style = Ui.St("SpinBtn") };
            Box = new TextBox { Style = Ui.St("SpinBox"), Text = "00" };
            up.Click += (s, e) => Value = Value + 1;
            down.Click += (s, e) => Value = Value - 1;
            Box.PreviewTextInput += (s, e) => { foreach (var ch in e.Text) if (!char.IsDigit(ch)) e.Handled = true; };
            DataObject.AddPastingHandler(Box, (s, e) => e.CancelCommand());
            Box.GotKeyboardFocus += (s, e) => Box.Dispatcher.BeginInvoke(new Action(Box.SelectAll));
            // 按住上下拖曳（滑鼠或觸控）調整數字；沒拖動就當成點一下，進入打字
            double dragY = 0; int dragStart = 0; bool pressed = false, dragged = false;
            Box.PreviewMouseLeftButtonDown += (s, e) =>
            {
                if (Box.IsKeyboardFocusWithin) return;
                e.Handled = true;
                pressed = true; dragged = false;
                dragY = e.GetPosition(Box).Y; dragStart = Value;
                Box.CaptureMouse();
            };
            Box.PreviewMouseMove += (s, e) =>
            {
                if (!pressed) return;
                double dy = dragY - e.GetPosition(Box).Y;   // 往上拖 = 變大
                int steps = (int)(dy / 14);
                if (steps != 0) dragged = true;
                if (dragged) { Value = dragStart + steps; e.Handled = true; }
            };
            Box.PreviewMouseLeftButtonUp += (s, e) =>
            {
                if (!pressed) return;
                pressed = false;
                Box.ReleaseMouseCapture();
                e.Handled = true;
                if (!dragged) Box.Focus();
            };
            Box.LostMouseCapture += (s, e) => { pressed = false; };
            Box.Cursor = Cursors.SizeNS;
            Box.GotKeyboardFocus += (s, e) => Box.Cursor = Cursors.IBeam;
            Box.LostKeyboardFocus += (s, e) => Box.Cursor = Cursors.SizeNS;
            Box.ToolTip = "上下拖曳或滾輪調整，點一下可直接輸入";
            Box.LostKeyboardFocus += (s, e) => Value = Value;
            Box.TextChanged += (s, e) => { if (Changed != null) Changed(); };
            Box.PreviewKeyDown += (s, e) =>
            {
                if (e.Key == Key.Up) { Value = Value + 1; e.Handled = true; }
                else if (e.Key == Key.Down) { Value = Value - 1; e.Handled = true; }
            };
            Box.MouseWheel += (s, e) => { Value = Value + (e.Delta > 0 ? 1 : -1); e.Handled = true; };
            Root = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
            Root.Children.Add(up);
            Root.Children.Add(Box);
            Root.Children.Add(down);
            if (unit != null)
            {
                var u = Ui.Text(unit, 12, "BrMuted");
                u.HorizontalAlignment = HorizontalAlignment.Center;
                Root.Children.Add(u);
            }
        }

        public int Value
        {
            get { int v; int.TryParse(Box.Text, out v); return Math.Min(max, Math.Max(0, v)); }
            set { int m = max + 1; Box.Text = (((value % m) + m) % m).ToString("00"); }
        }

        public static TextBlock Colon()
        {
            var t = Ui.Text(":", 44, "BrMuted");
            t.FontWeight = FontWeights.Light;
            t.SetResourceReference(TextBlock.FontFamilyProperty, "NumFont");
            t.VerticalAlignment = VerticalAlignment.Center;
            t.Margin = new Thickness(2, -6, 2, 0);
            return t;
        }
    }
}
