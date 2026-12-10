using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Effects;

namespace Clock
{
    /// <summary>「關於」視窗：授權聲明、原始碼說明、使用的套件。內容與手機版 About.java 相同。</summary>
    public static class About
    {
        public const string Source = "https://github.com/" + Updater.Repo;

        const string Mit =
            "MIT License\n\n" +
            "Copyright (c) 2026 kevinjj\n\n" +
            "Permission is hereby granted, free of charge, to any person obtaining a copy " +
            "of this software and associated documentation files (the \"Software\"), to deal " +
            "in the Software without restriction, including without limitation the rights " +
            "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell " +
            "copies of the Software, and to permit persons to whom the Software is " +
            "furnished to do so, subject to the following conditions:\n\n" +
            "The above copyright notice and this permission notice shall be included in all " +
            "copies or substantial portions of the Software.\n\n" +
            "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR " +
            "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, " +
            "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE " +
            "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER " +
            "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, " +
            "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE " +
            "SOFTWARE.";

        public static string Text(string version)
        {
            return "鬧鐘 " + version + "\n" +
                "Copyright (c) 2026 kevinjj\n\n" +
                "【授權聲明】\n" +
                "本程式以 MIT 授權釋出：可以免費使用、複製、修改、散布，包括商業用途；" +
                "散布時須保留下方的版權與授權聲明。本程式「按現狀」提供，不附任何保證，" +
                "作者不對使用本程式造成的任何損失負責。以下英文原文為正式條款：\n\n" +
                Mit + "\n\n" +
                "【原始碼】\n" +
                "完整原始碼公開在 GitHub：\n" + Source + "\n" +
                "・手機版（Android，Java）在 android 資料夾；電腦版（Windows，C# + WPF）在 native 資料夾\n" +
                "・每個版本都有對應的 Git 標籤（例如 v" + version + "），可以自己從原始碼建置\n" +
                "・電腦版由 GitHub Actions 從原始碼自動建置後發布\n" +
                "・手機版 APK 都用同一把金鑰簽章；App 內更新只接受簽章相同的 APK\n\n" +
                "【使用的套件】\n" +
                "・沒有使用任何第三方函式庫，沒有廣告，也沒有追蹤或統計程式\n" +
                "・手機版：只用 Android 系統內建的功能（Android SDK）\n" +
                "・電腦版：只用 Windows 內建的 .NET Framework 4.8 與 WPF\n" +
                "・電腦安裝版的安裝精靈：Inno Setup（Copyright (C) Jordan Russell 與 Martijn Laan，依 Inno Setup 授權使用）；" +
                "繁體中文介面翻譯由 Enfeng Tsao、Samuel Lee 提供\n" +
                "・鈴聲全部由程式即時合成，沒有使用錄音檔；介面使用系統字型\n\n" +
                "【網路與資料】\n" +
                "・鬧鐘資料只存在這台電腦上\n" +
                "・只有兩種連線：向 GitHub 檢查更新（可以在設定關掉），以及在同一個區網內和其他裝置同步關鬧鐘\n" +
                "・不會傳送任何個人資料";
        }

        public static void Show(Window owner, string version)
        {
            var w = new Window
            {
                Title = "關於鬧鐘", Width = 520, SizeToContent = SizeToContent.Height, ResizeMode = ResizeMode.NoResize,
                WindowStyle = WindowStyle.None, AllowsTransparency = true, Background = Brushes.Transparent,
                ShowInTaskbar = false, FontSize = 14, UseLayoutRounding = true,
            };
            w.SetResourceReference(Control.ForegroundProperty, "BrText");
            w.SetResourceReference(Control.FontFamilyProperty, "UiFont");
            if (owner != null && owner.IsVisible) { w.Owner = owner; w.WindowStartupLocation = WindowStartupLocation.CenterOwner; }
            else w.WindowStartupLocation = WindowStartupLocation.CenterScreen;

            var root = new Border { Margin = new Thickness(12), CornerRadius = new CornerRadius(20), BorderThickness = new Thickness(1), Padding = new Thickness(22, 18, 22, 22) };
            root.SetResourceReference(Border.BackgroundProperty, "DialogBg");
            root.SetResourceReference(Border.BorderBrushProperty, "BrLine");
            root.Effect = new DropShadowEffect { BlurRadius = 24, ShadowDepth = 4, Opacity = 0.6 };
            root.MouseLeftButtonDown += (s, e) => { try { w.DragMove(); } catch { } };

            var stack = new StackPanel();
            stack.Children.Add(new TextBlock { Text = "關於", FontSize = 17, FontWeight = FontWeights.SemiBold, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 0, 0, 12) });
            var body = new TextBox
            {
                Text = Text(version), IsReadOnly = true, TextWrapping = TextWrapping.Wrap, BorderThickness = new Thickness(0),
                Background = Brushes.Transparent, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Height = 440, FontSize = 13,
            };
            body.SetResourceReference(Control.ForegroundProperty, "BrText");
            stack.Children.Add(body);

            var btns = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 16, 0, 0) };
            var src = new Button { Content = "開啟原始碼網頁", Style = Ui.St("GhostBtn"), Margin = new Thickness(0, 0, 10, 0) };
            src.Click += (s, e) => { try { System.Diagnostics.Process.Start(Source); } catch { } };
            var close = new Button { Content = "關閉", Style = Ui.St("Btn"), IsDefault = true, IsCancel = true };
            close.Click += (s, e) => w.Close();
            btns.Children.Add(src);
            btns.Children.Add(close);
            stack.Children.Add(btns);

            root.Child = stack;
            w.Content = root;
            w.ShowDialog();
        }
    }
}
