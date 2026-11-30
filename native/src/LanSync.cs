using System;
using System.Collections.Generic;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Threading;

namespace Clock
{
    /// <summary>
    /// 區網同步（UDP 廣播 port 47321，用配對碼做 HMAC 驗證，跟 Android 版 LanSync.java 格式相同）：
    /// - 響鈴中的裝置每 2 秒廣播 ring（target = 這次響鈴的 id），結束時廣播 stopped
    /// - 其他裝置收到 ring 就顯示「某某正在響」，按「關閉／貪睡」送出 dismiss／snooze（target = 那次響鈴的 id）
    /// - 自己關掉鬧鐘時也送出 target = "*" 的 dismiss／snooze，同一時間在響的其他裝置一起處理
    /// 訊息：CLK2|type|HH:mm|時間戳|nonce|裝置id|target|裝置名稱|標籤|HMAC
    /// </summary>
    public static class LanSync
    {
        public const int Port = 47321;
        public static readonly string Dev = Guid.NewGuid().ToString("N").Substring(0, 8);
        static UdpClient rx;
        static string key = "";
        static readonly HashSet<string> seen = new HashSet<string>();

        public class Msg { public string Type, Hm, Dev, Target, Name, Label; }

        /// <summary>收到其他裝置的訊息（在背景執行緒觸發）</summary>
        public static event Action<Msg> Received;

        public static bool On { get { return rx != null; } }

        public static void Configure(bool on, string code)
        {
            Stop();
            key = code ?? "";
            if (!on || key.Length == 0) return;
            try
            {
                var c = new UdpClient();
                c.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                c.Client.Bind(new IPEndPoint(IPAddress.Any, Port));
                rx = c;
                new Thread(() => Loop(c)) { IsBackground = true, Name = "LanSync" }.Start();
            }
            catch (Exception e) { Program.Log(new Exception("區網同步無法啟動", e)); Stop(); }
        }

        public static void Stop()
        {
            var c = rx; rx = null;
            if (c != null) try { c.Close(); } catch { }
        }

        static void Loop(UdpClient c)
        {
            while (rx == c)
            {
                try
                {
                    var from = new IPEndPoint(IPAddress.Any, 0);
                    var data = c.Receive(ref from);
                    var m = Parse(Encoding.UTF8.GetString(data));
                    var h = Received;
                    if (m != null && h != null) h(m);
                }
                catch (SocketException) { if (rx != c) return; }
                catch (ObjectDisposedException) { return; }
                catch (Exception e) { Program.Log(e); }
            }
        }

        /// <summary>廣播訊息；repeats 次、每次間隔 intervalMs（同一個 nonce，對方只處理一次）</summary>
        public static void Send(string type, string hm, string target, string label, int repeats, int intervalMs)
        {
            if (rx == null || key.Length == 0) return;
            string nonce = Guid.NewGuid().ToString("N").Substring(0, 12);
            lock (seen) seen.Add(nonce);
            string k = key, name = Clean(Environment.MachineName), lb = Clean(label);
            new Thread(() =>
            {
                try
                {
                    using (var u = new UdpClient())
                    {
                        u.EnableBroadcast = true;
                        for (int i = 0; i < repeats; i++)
                        {
                            var body = "CLK2|" + type + "|" + hm + "|" + Now() + "|" + nonce + "|" + Dev + "|" + target + "|" + name + "|" + lb;
                            var bytes = Encoding.UTF8.GetBytes(body + "|" + Mac(k, body));
                            foreach (var ip in Targets())
                                try { u.Send(bytes, bytes.Length, new IPEndPoint(ip, Port)); } catch { }
                            if (i < repeats - 1) Thread.Sleep(intervalMs);
                        }
                    }
                }
                catch (Exception e) { Program.Log(e); }
            }) { IsBackground = true }.Start();
        }

        static string Clean(string s)
        {
            s = (s ?? "").Replace('|', '/').Replace('\r', ' ').Replace('\n', ' ');
            return s.Length > 40 ? s.Substring(0, 40) : s;
        }

        static long Now() { return (long)(DateTime.UtcNow - new DateTime(1970, 1, 1)).TotalMilliseconds; }

        static string Mac(string k, string body)
        {
            using (var h = new HMACSHA256(Encoding.UTF8.GetBytes(k)))
                return Convert.ToBase64String(h.ComputeHash(Encoding.UTF8.GetBytes(body)));
        }

        static Msg Parse(string s)
        {
            var p = s.Split('|');
            if (p.Length != 10 || p[0] != "CLK2" || p[5] == Dev) return null;
            if (!FixedEquals(Mac(key, string.Join("|", p, 0, 9)), p[9])) return null;
            long ts;
            if (!long.TryParse(p[3], out ts) || Math.Abs(Now() - ts) > 5 * 60000) return null; // 太舊的不理
            lock (seen) { if (!seen.Add(p[4])) return null; if (seen.Count > 2000) seen.Clear(); }
            if (p[1] != "ring" && p[1] != "stopped" && p[1] != "dismiss" && p[1] != "snooze") return null;
            return new Msg { Type = p[1], Hm = p[2], Dev = p[5], Target = p[6], Name = p[7], Label = p[8] };
        }

        static bool FixedEquals(string a, string b)
        {
            if (a == null || b == null || a.Length != b.Length) return false;
            int d = 0;
            for (int i = 0; i < a.Length; i++) d |= a[i] ^ b[i];
            return d == 0;
        }

        /// <summary>全域廣播＋每張網卡的子網路廣播位址</summary>
        static List<IPAddress> Targets()
        {
            var r = new List<IPAddress> { IPAddress.Broadcast };
            try
            {
                foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                    foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                    {
                        if (ua.Address.AddressFamily != AddressFamily.InterNetwork || ua.IPv4Mask == null) continue;
                        var ip = ua.Address.GetAddressBytes(); var m = ua.IPv4Mask.GetAddressBytes();
                        var b = new byte[4];
                        for (int i = 0; i < 4; i++) b[i] = (byte)(ip[i] | ~m[i]);
                        var a = new IPAddress(b);
                        if (!r.Contains(a)) r.Add(a);
                    }
                }
            }
            catch { }
            return r;
        }

        /// <summary>兩個「HH:mm」相差幾分鐘以內（跨午夜也算）</summary>
        public static bool Near(string a, string b, int minutes)
        {
            TimeSpan x, y;
            if (!TimeSpan.TryParse(a, out x) || !TimeSpan.TryParse(b, out y)) return false;
            double d = Math.Abs((x - y).TotalMinutes);
            return Math.Min(d, 1440 - d) <= minutes;
        }

        public static string NewCode()
        {
            var b = new byte[4];
            using (var r = RandomNumberGenerator.Create()) r.GetBytes(b);
            return ((BitConverter.ToUInt32(b, 0) % 900000) + 100000).ToString();
        }

        public static string NewId() { return Guid.NewGuid().ToString("N").Substring(0, 10); }
    }
}
