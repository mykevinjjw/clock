using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices;

namespace Clock
{
    // ================= 播放裝置（耳機／喇叭）與切換 =================
    [Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceEnumeratorFull
    {
        int EnumAudioEndpoints(int dataFlow, int stateMask, out IMMDeviceCollection devices);
        int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDeviceFull ep);
        int GetDevice([MarshalAs(UnmanagedType.LPWStr)] string id, out IMMDeviceFull dev);
    }
    [Guid("0BD7A1BE-7A1A-44DB-8397-CC5392387B5E"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceCollection
    {
        int GetCount(out int n);
        int Item(int i, out IMMDeviceFull dev);
    }
    [Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceFull
    {
        int Activate(ref Guid id, int clsCtx, int p, out IAudioEndpointVolume aev);
        int OpenPropertyStore(int access, out IPropertyStore store);
        int GetId([MarshalAs(UnmanagedType.LPWStr)] out string id);
        int GetState(out int state);
    }
    [Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IPropertyStore
    {
        int GetCount(out int n);
        int GetAt(int i, out PropKey key);
        int GetValue(ref PropKey key, out PropVar v);
    }
    [StructLayout(LayoutKind.Sequential)] struct PropKey { public Guid fmtid; public int pid; }
    [StructLayout(LayoutKind.Explicit, Size = 24)]
    struct PropVar
    {
        [FieldOffset(0)] public ushort vt;
        [FieldOffset(8)] public uint u;
        [FieldOffset(8)] public IntPtr p;
    }
    // Windows 內部用來切換「預設播放裝置」的介面（音效設定面板也是用它）
    [Guid("F8679F50-850A-41CF-9C72-430F290290C8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IPolicyConfig
    {
        int a(); int b(); int c(); int d(); int e(); int f(); int g(); int h(); int i(); int j();
        int SetDefaultEndpoint([MarshalAs(UnmanagedType.LPWStr)] string id, int role);
    }
    [ComImport, Guid("870AF99C-171D-4F9E-AF0D-E63DF40C2BC9")] class PolicyConfigCom { }

    public static class AudioDevices
    {
        public class Dev { public string Id, Name; public bool Headphone; public uint Form = 10; }

        [DllImport("ole32.dll")] static extern int PropVariantClear(ref PropVar v);

        static IMMDeviceEnumeratorFull En() { return (IMMDeviceEnumeratorFull)new MMDeviceEnumeratorCom(); }

        /// <summary>目前可用的播放裝置；Headphone = 耳機／耳麥（有線或藍牙）</summary>
        public static List<Dev> Outputs()
        {
            var r = new List<Dev>();
            try
            {
                IMMDeviceCollection col;
                Marshal.ThrowExceptionForHR(En().EnumAudioEndpoints(0, 1, out col));
                int n; col.GetCount(out n);
                for (int i = 0; i < n; i++)
                {
                    IMMDeviceFull d;
                    if (col.Item(i, out d) != 0) continue;
                    var dev = new Dev();
                    d.GetId(out dev.Id);
                    IPropertyStore ps;
                    if (d.OpenPropertyStore(0, out ps) == 0)
                    {
                        var kName = new PropKey { fmtid = new Guid("A45C254E-DF1C-4EFD-8020-67D146A850E0"), pid = 14 };
                        var kForm = new PropKey { fmtid = new Guid("1DA5D803-D492-4EDD-8C23-E0C0FFEE7F0E"), pid = 0 };
                        PropVar v;
                        if (ps.GetValue(ref kName, out v) == 0) { if (v.vt == 31) dev.Name = Marshal.PtrToStringUni(v.p); PropVariantClear(ref v); }
                        if (ps.GetValue(ref kForm, out v) == 0) { if (v.vt == 19) { dev.Form = v.u; dev.Headphone = v.u == 3 || v.u == 5 || v.u == 6; } PropVariantClear(ref v); }
                    }
                    r.Add(dev);
                }
            }
            catch (Exception e) { Program.Log(e); }
            return r;
        }

        public static string DefaultId()
        {
            try
            {
                IMMDeviceFull d;
                if (En().GetDefaultAudioEndpoint(0, 1, out d) != 0) return null;
                string id; d.GetId(out id);
                return id;
            }
            catch { return null; }
        }

        public static void SetDefault(string id)
        {
            try
            {
                var pc = (IPolicyConfig)new PolicyConfigCom();
                pc.SetDefaultEndpoint(id, 0); // 主控台
                pc.SetDefaultEndpoint(id, 1); // 多媒體
            }
            catch (Exception e) { Program.Log(e); }
        }

        internal static IAudioEndpointVolume Volume(string id)
        {
            IMMDeviceFull d;
            Marshal.ThrowExceptionForHR(id == null ? En().GetDefaultAudioEndpoint(0, 1, out d) : En().GetDevice(id, out d));
            IAudioEndpointVolume v;
            var g = typeof(IAudioEndpointVolume).GUID;
            Marshal.ThrowExceptionForHR(d.Activate(ref g, 23, 0, out v));
            return v;
        }
    }

    /// <summary>
    /// 有接耳機時決定鈴聲從哪裡出來。mode：0 = 耳機和喇叭都響、1 = 只從耳機、2 = 只從喇叭。
    /// 只從耳機／喇叭：暫時把 Windows 預設播放裝置切過去，停止後切回來。
    /// 兩者都響：主要聲音走預設裝置，另一個裝置另外播一份（只支援 WAV 鈴聲：內建鈴聲和 Windows 鈴聲都是）。
    /// </summary>
    public class AudioRoute
    {
        string restoreDefault;
        WaveLoop extra;
        string extraDev; float extraPrevVol; bool extraPrevMute, extraVolSaved;

        public static AudioRoute Begin(int mode, string wavPath, float sysLevel, double gain)
        {
            var outs = AudioDevices.Outputs();
            var phones = outs.FindAll(d => d.Headphone);
            var speakers = outs.FindAll(d => !d.Headphone);
            if (phones.Count == 0 || speakers.Count == 0) return null; // 沒接耳機（或只有耳機）：照原本
            var r = new AudioRoute();
            string cur = AudioDevices.DefaultId();
            bool curIsPhone = phones.Exists(d => d.Id == cur);
            if (mode == 1 && !curIsPhone) { r.restoreDefault = cur; AudioDevices.SetDefault(phones[0].Id); }
            else if (mode == 2 && curIsPhone) { r.restoreDefault = cur; AudioDevices.SetDefault(Best(speakers).Id); }
            else if (mode == 0 && wavPath != null && wavPath.EndsWith(".wav", StringComparison.OrdinalIgnoreCase))
            {
                var other = curIsPhone ? Best(speakers) : (cur == null ? null : phones[0]);
                if (other != null && other.Id != cur)
                {
                    r.extraDev = other.Id;
                    if (sysLevel >= 0)
                        try
                        {
                            var v = AudioDevices.Volume(other.Id);
                            v.GetMasterVolumeLevelScalar(out r.extraPrevVol); v.GetMute(out r.extraPrevMute);
                            r.extraVolSaved = true;
                            v.SetMute(false, Guid.Empty); v.SetMasterVolumeLevelScalar(sysLevel, Guid.Empty);
                        }
                        catch (Exception e) { Program.Log(e); }
                    r.extra = WaveLoop.Open(other.Id, wavPath, gain);
                }
            }
            return r;
        }

        /// <summary>喇叭優先選真的喇叭（不是螢幕 HDMI 之類）</summary>
        static AudioDevices.Dev Best(List<AudioDevices.Dev> speakers) { return speakers.Find(d => d.Form == 1) ?? speakers[0]; }

        /// <summary>溫和喚醒時跟著調大另一個裝置的聲音（0~1）</summary>
        public void SetGain(double g) { if (extra != null) extra.SetGain(g); }

        public void End()
        {
            if (extra != null) { extra.Close(); extra = null; }
            if (extraVolSaved)
            {
                try { var v = AudioDevices.Volume(extraDev); v.SetMute(extraPrevMute, Guid.Empty); v.SetMasterVolumeLevelScalar(extraPrevVol, Guid.Empty); }
                catch (Exception e) { Program.Log(e); }
                extraVolSaved = false;
            }
            if (restoreDefault != null) { AudioDevices.SetDefault(restoreDefault); restoreDefault = null; }
        }
    }

    /// <summary>在指定的播放裝置上重複播放一個 WAV 檔（waveOut）</summary>
    class WaveLoop
    {
        [DllImport("winmm.dll")] static extern int waveOutGetNumDevs();
        [DllImport("winmm.dll")] static extern int waveOutMessage(IntPtr dev, int msg, IntPtr p1, IntPtr p2);
        [DllImport("winmm.dll")] static extern int waveOutOpen(out IntPtr h, int dev, IntPtr fmt, IntPtr cb, IntPtr inst, int flags);
        [DllImport("winmm.dll")] static extern int waveOutPrepareHeader(IntPtr h, IntPtr hdr, int size);
        [DllImport("winmm.dll")] static extern int waveOutUnprepareHeader(IntPtr h, IntPtr hdr, int size);
        [DllImport("winmm.dll")] static extern int waveOutWrite(IntPtr h, IntPtr hdr, int size);
        [DllImport("winmm.dll")] static extern int waveOutReset(IntPtr h);
        [DllImport("winmm.dll")] static extern int waveOutClose(IntPtr h);
        [DllImport("winmm.dll")] static extern int waveOutSetVolume(IntPtr h, uint v);

        [StructLayout(LayoutKind.Sequential)]
        struct WaveHdr
        {
            public IntPtr lpData; public int dwBufferLength, dwBytesRecorded; public IntPtr dwUser;
            public int dwFlags, dwLoops; public IntPtr lpNext, reserved;
        }

        IntPtr h, fmt, data, hdr;
        int hdrSize;

        /// <summary>endpoint id 對應到 waveOut 的裝置編號</summary>
        static int DeviceIndex(string endpointId)
        {
            int n = waveOutGetNumDevs();
            for (int i = 0; i < n; i++)
            {
                IntPtr sizeBuf = Marshal.AllocHGlobal(8);
                try
                {
                    if (waveOutMessage((IntPtr)i, 0x812, sizeBuf, IntPtr.Zero) != 0) continue; // DRV_QUERYFUNCTIONINSTANCEIDSIZE
                    int size = Marshal.ReadInt32(sizeBuf);
                    IntPtr buf = Marshal.AllocHGlobal(size);
                    try
                    {
                        if (waveOutMessage((IntPtr)i, 0x811, buf, (IntPtr)size) != 0) continue; // DRV_QUERYFUNCTIONINSTANCEID
                        if (string.Equals(Marshal.PtrToStringUni(buf), endpointId, StringComparison.OrdinalIgnoreCase)) return i;
                    }
                    finally { Marshal.FreeHGlobal(buf); }
                }
                finally { Marshal.FreeHGlobal(sizeBuf); }
            }
            return -1;
        }

        public static WaveLoop Open(string endpointId, string path, double gain = 1)
        {
            var w = new WaveLoop();
            try
            {
                int dev = DeviceIndex(endpointId);
                if (dev < 0) return null;
                byte[] fmtBytes = null, pcm = null;
                using (var r = new BinaryReader(File.OpenRead(path)))
                {
                    if (new string(r.ReadChars(4)) != "RIFF") return null;
                    r.ReadInt32();
                    if (new string(r.ReadChars(4)) != "WAVE") return null;
                    while (r.BaseStream.Position + 8 <= r.BaseStream.Length && (fmtBytes == null || pcm == null))
                    {
                        string id = new string(r.ReadChars(4));
                        int len = r.ReadInt32();
                        if (id == "fmt ") fmtBytes = r.ReadBytes(len);
                        else if (id == "data") pcm = r.ReadBytes((int)Math.Min(len, r.BaseStream.Length - r.BaseStream.Position));
                        else r.BaseStream.Position += len;
                        if ((len & 1) == 1 && r.BaseStream.Position < r.BaseStream.Length) r.BaseStream.Position++;
                    }
                }
                if (fmtBytes == null || pcm == null || pcm.Length == 0) return null;
                w.fmt = Marshal.AllocHGlobal(Math.Max(18, fmtBytes.Length));
                for (int i = 0; i < Math.Max(18, fmtBytes.Length); i++) Marshal.WriteByte(w.fmt, i, i < fmtBytes.Length ? fmtBytes[i] : (byte)0);
                if (waveOutOpen(out w.h, dev, w.fmt, IntPtr.Zero, IntPtr.Zero, 0) != 0) { w.h = IntPtr.Zero; w.Close(); return null; }
                w.SetGain(gain);
                w.data = Marshal.AllocHGlobal(pcm.Length);
                Marshal.Copy(pcm, 0, w.data, pcm.Length);
                var hd = new WaveHdr { lpData = w.data, dwBufferLength = pcm.Length, dwFlags = 4 | 8, dwLoops = int.MaxValue }; // BEGINLOOP | ENDLOOP
                w.hdrSize = Marshal.SizeOf(typeof(WaveHdr));
                w.hdr = Marshal.AllocHGlobal(w.hdrSize);
                Marshal.StructureToPtr(hd, w.hdr, false);
                waveOutPrepareHeader(w.h, w.hdr, w.hdrSize);
                // 準備後旗標會被改掉，再補上迴圈旗標
                Marshal.WriteInt32(w.hdr, (int)Marshal.OffsetOf(typeof(WaveHdr), "dwFlags"), Marshal.ReadInt32(w.hdr, (int)Marshal.OffsetOf(typeof(WaveHdr), "dwFlags")) | 4 | 8);
                waveOutWrite(w.h, w.hdr, w.hdrSize);
                return w;
            }
            catch (Exception e) { Program.Log(e); w.Close(); return null; }
        }

        public void SetGain(double g)
        {
            if (h == IntPtr.Zero) return;
            uint v = (uint)(Math.Max(0, Math.Min(1, g)) * 0xFFFF);
            waveOutSetVolume(h, v | (v << 16));
        }

        public void Close()
        {
            if (h != IntPtr.Zero)
            {
                waveOutReset(h);
                if (hdr != IntPtr.Zero) waveOutUnprepareHeader(h, hdr, hdrSize);
                waveOutClose(h);
                h = IntPtr.Zero;
            }
            if (hdr != IntPtr.Zero) { Marshal.FreeHGlobal(hdr); hdr = IntPtr.Zero; }
            if (data != IntPtr.Zero) { Marshal.FreeHGlobal(data); data = IntPtr.Zero; }
            if (fmt != IntPtr.Zero) { Marshal.FreeHGlobal(fmt); fmt = IntPtr.Zero; }
        }
    }
}
