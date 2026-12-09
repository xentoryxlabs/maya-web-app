// Bluetooth helper for the Maya desktop app. The app compiles this once with the C# compiler that ships with Windows
// (no installs) and runs it. It only moves bytes: scan, connect, read, write. The pairing protocol and all cryptography
// live in the app. One command per stdin line (tab separated), one answer per line: "<id>\tOK\t<data>" or "<id>\tERR\t<text>".
using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using System.Threading;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Advertisement;
using Windows.Devices.Bluetooth.GenericAttributeProfile;
using Windows.Devices.Enumeration;
using Windows.Foundation;
using Windows.Storage.Streams;

static class MayaBle {
    static readonly Guid Service = new Guid("4d415941-0001-1000-8000-00805f9b34fb");
    static BluetoothLEDevice dev;
    static GattDeviceService svc;
    static readonly Dictionary<string, GattCharacteristic> chars = new Dictionary<string, GattCharacteristic>();

    // Waits by polling the operation's status (no event or Task plumbing needed).
    static T Await<T>(IAsyncOperation<T> op, int ms, string what = "") {
        var end = DateTime.UtcNow.AddMilliseconds(ms);
        while (op.Status == AsyncStatus.Started) {
            if (DateTime.UtcNow > end) { try { op.Cancel(); } catch { } throw new Exception("Bluetooth did not answer in time" + (what != "" ? " while " + what : "") + ". Keep Maya close and try again."); }
            Thread.Sleep(25);
        }
        if (op.Status != AsyncStatus.Completed) throw new Exception("Bluetooth request failed (" + op.Status + ").");
        return op.GetResults();
    }
    static string Scan(int seconds, bool early) {
        var found = new Dictionary<ulong, string>();
        var w = new BluetoothLEAdvertisementWatcher();
        w.ScanningMode = BluetoothLEScanningMode.Active;
        var h = new TypedEventHandler<BluetoothLEAdvertisementWatcher, BluetoothLEAdvertisementReceivedEventArgs>((s, a) => {
            foreach (var u in a.Advertisement.ServiceUuids) {
                if (u == Service) {
                    lock (found) {
                        string old; found.TryGetValue(a.BluetoothAddress, out old);
                        string name = a.Advertisement.LocalName;
                        if (string.IsNullOrEmpty(name) && old != null) name = old.Split('|')[0];
                        found[a.BluetoothAddress] = name + "|" + a.RawSignalStrengthInDBm;
                    }
                }
            }
        });
        var addM = typeof(BluetoothLEAdvertisementWatcher).GetMethod("add_Received");
        var remM = typeof(BluetoothLEAdvertisementWatcher).GetMethod("remove_Received");
        var add = (Func<TypedEventHandler<BluetoothLEAdvertisementWatcher, BluetoothLEAdvertisementReceivedEventArgs>, EventRegistrationToken>)
            Delegate.CreateDelegate(typeof(Func<TypedEventHandler<BluetoothLEAdvertisementWatcher, BluetoothLEAdvertisementReceivedEventArgs>, EventRegistrationToken>), w, addM);
        var rem = (Action<EventRegistrationToken>)Delegate.CreateDelegate(typeof(Action<EventRegistrationToken>), w, remM);
        WindowsRuntimeMarshal.AddEventHandler(add, rem, h);
        w.Start();
        // Listen up to the limit, but stop soon after the first Maya answers.
        var end = DateTime.UtcNow.AddSeconds(seconds); DateTime? first = null;
        while (DateTime.UtcNow < end) {
            Thread.Sleep(100);
            lock (found) { if (found.Count > 0 && first == null) first = DateTime.UtcNow; }
            if (early && first != null && DateTime.UtcNow - first.Value > TimeSpan.FromSeconds(1.5)) break;
        }
        w.Stop();
        var sb = new StringBuilder();
        lock (found) foreach (var k in found) { if (sb.Length > 0) sb.Append(';'); sb.Append(k.Key).Append('|').Append(k.Value); }
        return sb.ToString();
    }

    static void Close() {
        chars.Clear();
        try { if (svc != null) svc.Dispose(); } catch { }
        try { if (dev != null) dev.Dispose(); } catch { }
        svc = null; dev = null;
    }

    static string pairKind = "";
    // Bonds with Maya, accepting the "confirm" step by itself (Maya has no keyboard).
    static void Pair() {
        var cp = dev.DeviceInformation.Pairing.Custom;
        var h = new TypedEventHandler<DeviceInformationCustomPairing, DevicePairingRequestedEventArgs>((s, a) => { pairKind = a.PairingKind.ToString(); try { a.Accept(); } catch { } });
        var add = (Func<TypedEventHandler<DeviceInformationCustomPairing, DevicePairingRequestedEventArgs>, EventRegistrationToken>)
            Delegate.CreateDelegate(typeof(Func<TypedEventHandler<DeviceInformationCustomPairing, DevicePairingRequestedEventArgs>, EventRegistrationToken>), cp, typeof(DeviceInformationCustomPairing).GetMethod("add_PairingRequested"));
        var rem = (Action<EventRegistrationToken>)Delegate.CreateDelegate(typeof(Action<EventRegistrationToken>), cp, typeof(DeviceInformationCustomPairing).GetMethod("remove_PairingRequested"));
        WindowsRuntimeMarshal.AddEventHandler(add, rem, h);
        var kinds = DevicePairingKinds.ConfirmOnly | DevicePairingKinds.DisplayPin | DevicePairingKinds.ConfirmPinMatch;
        var pr = Await(cp.PairAsync(kinds, DevicePairingProtectionLevel.Encryption), 60000, "pairing with Maya");
        var ps = pr.Status.ToString();
        if (ps != "Paired" && ps != "AlreadyPaired")
            throw new Exception("Windows could not pair with Maya (" + ps + (pairKind != "" ? ", asked for " + pairKind : "") + "). Accept the Windows pairing request if one appears, then try again.");
    }
    static void Connect_Forget(string address) {
        var d = Await(BluetoothLEDevice.FromBluetoothAddressAsync(ulong.Parse(address)), 15000, "reaching Maya");
        if (d != null && d.DeviceInformation.Pairing.IsPaired) Await(d.DeviceInformation.Pairing.UnpairAsync(), 15000, "clearing the old pairing");
    }

    static string Connect(string address) {
        Close();
        // The link can need a few tries; "Unreachable" usually means Maya is too far, busy with the phone app, or not on her Setup screen.
        GattDeviceServicesResult sr = null; string last = "";
        for (int attempt = 1; attempt <= 3; attempt++) {
            try { if (svc != null) svc.Dispose(); } catch { }
            try { if (dev != null) dev.Dispose(); } catch { }
            svc = null;
            dev = Await(BluetoothLEDevice.FromBluetoothAddressAsync(ulong.Parse(address)), 15000, "reaching Maya");
            if (dev == null) { last = "not reachable"; Thread.Sleep(1000); continue; }
            // Maya wants an encrypted link ("Just Works" bonding, like the phone). Windows does it quietly; it may show its own Pair prompt.
            if (!dev.DeviceInformation.Pairing.IsPaired) Pair();
            sr = Await(dev.GetGattServicesForUuidAsync(Service, BluetoothCacheMode.Uncached), 20000, "finding her setup service");
            last = sr.Status.ToString();
            if (sr.Status == GattCommunicationStatus.Success && sr.Services.Count > 0) break;
            sr = null; Thread.Sleep(1200);
        }
        if (sr == null) {
            // A stale Windows pairing (from an earlier try or a reset Maya) can block the link: forget it so the next try starts clean.
            try { if (dev != null && dev.DeviceInformation.Pairing.IsPaired) Await(dev.DeviceInformation.Pairing.UnpairAsync(), 10000, "clearing the old pairing"); } catch { }
            if (last == "Unreachable" || last == "not reachable")
                throw new Exception("Could not connect to Maya. Bring her closer to this computer, close the Maya phone app (it may be holding the link), keep her on her Setup screen and try again.");
            throw new Exception("Maya's setup service was not found (" + last + "). Switch her on, open her Setup screen and try again.");
        }
        svc = sr.Services[0];
        string[] codes = { "0007", "0009", "000a", "000b", "000c" };
        foreach (var c in codes) {
            var cr = Await(svc.GetCharacteristicsForUuidAsync(new Guid("4d415941-" + c + "-1000-8000-00805f9b34fb"), BluetoothCacheMode.Uncached), 15000, "reading her setup details");
            if (cr.Status == GattCommunicationStatus.Success && cr.Characteristics.Count > 0) chars[c] = cr.Characteristics[0];
            else if (c != "000c") throw new Exception("Secure setup is unavailable on this Maya. Update her firmware first.");
        }
        return chars.ContainsKey("000c") ? "list" : "nolist";
    }

    static string Read(string code) {
        GattCharacteristic c;
        if (!chars.TryGetValue(code, out c)) throw new Exception("Not connected to Maya.");
        var r = Await(c.ReadValueAsync(BluetoothCacheMode.Uncached), 15000, "reading from Maya");
        if (r.Status != GattCommunicationStatus.Success) throw new Exception("Maya refused the read (" + r.Status + (r.ProtocolError.HasValue ? ", " + r.ProtocolError.Value : "") + ").");
        var bytes = new byte[r.Value.Length];
        DataReader.FromBuffer(r.Value).ReadBytes(bytes);
        return Convert.ToBase64String(bytes);
    }

    static string Write(string code, string b64) {
        GattCharacteristic c;
        if (!chars.TryGetValue(code, out c)) throw new Exception("Not connected to Maya.");
        var w = new DataWriter();
        w.WriteBytes(Convert.FromBase64String(b64));
        var st = Await(c.WriteValueAsync(w.DetachBuffer(), GattWriteOption.WriteWithResponse), 15000, "sending to Maya");
        if (st != GattCommunicationStatus.Success) throw new Exception("Maya refused the data (" + st + ").");
        return "";
    }

    static void Main() {
        var stdout = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false));
        stdout.AutoFlush = true;
        stdout.WriteLine("0\tOK\tready");
        string line;
        while ((line = Console.In.ReadLine()) != null) {
            var p = line.Split('\t');
            string id = p.Length > 0 ? p[0] : "-1";
            try {
                string cmd = p.Length > 1 ? p[1] : "";
                string o = "";
                if (cmd == "scan") o = Scan(int.Parse(p[2]), !(p.Length > 3 && p[3] == "all"));
                else if (cmd == "connect") o = Connect(p[2]);
                else if (cmd == "read") o = Read(p[2]);
                else if (cmd == "write") o = Write(p[2], p[3]);
                else if (cmd == "close") Close();
                else if (cmd == "forget") { Connect_Forget(p[2]); }
                else if (cmd == "quit") { Close(); return; }
                else throw new Exception("Unknown command");
                stdout.WriteLine(id + "\tOK\t" + o);
            } catch (Exception e) {
                var m = e is AggregateException && e.InnerException != null ? e.InnerException.Message : e.Message;
                stdout.WriteLine(id + "\tERR\t" + m.Replace('\t', ' ').Replace('\r', ' ').Replace('\n', ' '));
            }
        }
        Close();
    }
}
