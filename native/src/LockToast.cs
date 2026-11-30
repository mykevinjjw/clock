using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using Microsoft.Win32;
using Windows.Data.Xml.Dom;
using Windows.UI.Notifications;

namespace Clock
{
    /// <summary>
    /// 鬧鐘型通知（scenario="alarm"）：會顯示在 Windows 鎖定畫面上，
    /// 不用登入就能按「關閉」或「貪睡」（這兩個是系統按鈕，由 Windows 處理，不需解鎖）。
    /// </summary>
    public static class LockToast
    {
        public const string AppId = "ClockAlarm.Clock";
        [DllImport("shell32.dll")] static extern int SetCurrentProcessExplicitAppUserModelID([MarshalAs(UnmanagedType.LPWStr)] string id);

        static ToastNotifier notifier;
        static ToastNotification current;
        /// <summary>使用者在通知上按了關閉（snooze = false）或貪睡（snooze = true）</summary>
        public static event Action<bool> Answered;

        /// <summary>程式啟動時呼叫一次：登記 App 名稱和圖示，讓通知可以顯示</summary>
        public static void Init()
        {
            try
            {
                SetCurrentProcessExplicitAppUserModelID(AppId);
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ClockAlarm");
                Directory.CreateDirectory(dir);
                string icon = Path.Combine(dir, "icon.png");
                using (var s = Ui.Resource("icon.png"))
                using (var o = File.Create(icon)) s.CopyTo(o);
                using (var k = Registry.CurrentUser.CreateSubKey(@"Software\Classes\AppUserModelId\" + AppId))
                {
                    k.SetValue("DisplayName", "鬧鐘");
                    k.SetValue("IconUri", icon);
                    k.SetValue("ShowInSettings", 1, RegistryValueKind.DWord);
                }
                notifier = ToastNotificationManager.CreateToastNotifier(AppId);
            }
            catch (Exception e) { Program.Log(e); notifier = null; }
        }

        static string Esc(string s) { return System.Security.SecurityElement.Escape(s ?? ""); }

        /// <summary>
        /// 顯示鎖定畫面上的鬧鐘通知。只放「關閉」：系統按鈕不用解鎖，
        /// 而 Windows 的系統貪睡不會通知程式（鈴聲會停掉卻不會再響），所以不放貪睡。
        /// </summary>
        public static void Show(string title, string time)
        {
            if (notifier == null) return;
            try
            {
                Hide();
                string xml =
                    "<toast scenario='alarm' launch='open'>" +
                    "<visual><binding template='ToastGeneric'>" +
                    "<text>" + Esc(title) + "</text><text>" + Esc(time) + "　按「關閉」停止鬧鐘</text>" +
                    "</binding></visual>" +
                    "<audio silent='true'/>" +
                    "<actions><action activationType='system' arguments='dismiss' content='關閉'/></actions></toast>";
                var doc = new XmlDocument();
                doc.LoadXml(xml);
                var t = new ToastNotification(doc) { Tag = "ring", Group = "ring" };
                t.Dismissed += (s, e) =>
                {
                    // 只有使用者按的才算（程式自己收掉的不算）
                    if (e.Reason != ToastDismissalReason.UserCanceled || s != current) return;
                    current = null;
                    Raise(false);
                };
                current = t;
                notifier.Show(t);
            }
            catch (Exception e) { Program.Log(e); }
        }
        static void Raise(bool snooze)
        {
            var h = Answered;
            if (h != null) Application.Current.Dispatcher.BeginInvoke(new Action(() => h(snooze)));
        }

        public static void Hide()
        {
            var t = current;
            current = null;
            if (t == null || notifier == null) return;
            try { notifier.Hide(t); } catch (Exception e) { Program.Log(e); }
        }
    }
}
