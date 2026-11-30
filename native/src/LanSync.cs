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
    /// 區網同步：在一台裝置關掉／貪睡鬧鐘，同一個區網、設了同一組配對碼的其他裝置上
    /// 同時在響的鬧鐘也會跟著關掉／貪睡。
    /// 用 UDP 廣播（port 47321），訊息以配對碼做 HMAC 驗證，沒有配對碼的人無法冒充。
    /// 送出的一方會在 60 秒內每 2 秒重送一次，晚幾秒才開始響的裝置也收得到。
    /// 跟 Android 版的 LanSync.java 使用相同格式。
    /// </summary>
    public static class LanSync
    {
        public const int Port = 47321;
        static readonly string Dev = Guid.NewGuid().ToString("N").Substring(0, 8);
        static UdpClient rx;
        static Thread rxThread;
        static string key = "";
        static readonly HashSet<string> seen = new HashSet<string>();
        /// <summary>收到其他裝置的動作（type = "dismiss" 或 "snooze"，hm = 對方開始響的時間）</summary>
        public static event Action<string, string> Received;

        public static void Configure(bool on, string code)
        {
            Stop();
            key = code ?? "";
            if (!on || key.Length == 0) return;
            try
            {
                rx = new UdpClient();
                rx.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
                rx.Client.Bind(new IPEndPoint(IPAddress.Any, Port));
                var c = rx;
                rxThread = new Thread(() => Loop(c)) { IsBackground = true, Name = "LanSync" };
                rxThread.Start();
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
                    string type, hm;
                    if (Parse(Encoding.UTF8.GetString(data), out type, out hm))
                    {
                        var h = Received;
                        if (h != null) h(type, hm);
                    }
                }
                catch (SocketException) { if (rx != c) return; }
                catch (ObjectDisposedException) { return; }
                catch (Exception e) { Program.Log(e); }
            }
        }

        /// <summary>廣播這台裝置的動作</summary>
        public static void Send(string type, DateTime ringStarted)
        {
            if (rx == null || key.Length == 0) return;
            string nonce = Guid.NewGuid().ToString("N").Substring(0, 12);
            lock (seen) seen.Add(nonce);
            string hm = ringStarted.ToString("HH:mm");
            var t = new Thread(() =>
            {
                try
                {
                    using (var u = new UdpClient())
                    {
                        u.EnableBroadcast = true;
                        for (int i = 0; i < 30; i++)
                        {
                            var body = "CLK1|" + type + "|" + hm + "|" + Now() + "|" + nonce + "|" + Dev;
                            var bytes = Encoding.UTF8.GetBytes(body + "|" + Mac(body));
                            foreach (var ip in Targets())
                                try { u.Send(bytes, bytes.Length, new IPEndPoint(ip, Port)); } catch { }
                            Thread.Sleep(2000);
                        }
                    }
                }
                catch (Exception e) { Program.Log(e); }
            }) { IsBackground = true };
            t.Start();
        }

        static long Now() { return (long)(DateTime.UtcNow - new DateTime(1970, 1, 1)).TotalMilliseconds; }

        static string Mac(string body)
        {
            using (var h = new HMACSHA256(Encoding.UTF8.GetBytes(key)))
                return Convert.ToBase64String(h.ComputeHash(Encoding.UTF8.GetBytes(body)));
        }

        static bool Parse(string s, out string type, out string hm)
        {
            type = hm = null;
            var p = s.Split('|');
            if (p.Length != 7 || p[0] != "CLK1" || p[5] == Dev) return false;
            var body = string.Join("|", p, 0, 6);
            if (!FixedEquals(Mac(body), p[6])) return false;
            long ts;
            if (!long.TryParse(p[3], out ts) || Math.Abs(Now() - ts) > 5 * 60000) return false; // 太舊的訊息不理
            lock (seen) { if (!seen.Add(p[4])) return false; if (seen.Count > 500) seen.Clear(); }
            if (p[1] != "dismiss" && p[1] != "snooze") return false;
            type = p[1]; hm = p[2];
            return true;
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

        /// <summary>產生 6 位數配對碼</summary>
        public static string NewCode()
        {
            var b = new byte[4];
            using (var r = RandomNumberGenerator.Create()) r.GetBytes(b);
            return ((BitConverter.ToUInt32(b, 0) % 900000) + 100000).ToString();
        }
    }
}
