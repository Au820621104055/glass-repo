// Minimal ADB client for "network debugging" (adb connect <ip>:5555), so the toolkit works
// without installing adb.exe. Compiled on the fly by Windows PowerShell (Add-Type).
// Implements the classic ADB transport: CNXN / AUTH (RSA) / OPEN / WRTE / OKAY / CLSE.
// Written for the C# 5 compiler that ships with .NET Framework.

using System;
using System.IO;
using System.Net.Sockets;
using System.Numerics;
using System.Security.Cryptography;
using System.Text;

namespace GlassHome
{
    public sealed class AdbLite : IDisposable
    {
        private const uint A_CNXN = 0x4e584e43;
        private const uint A_AUTH = 0x48545541;
        private const uint A_OPEN = 0x4e45504f;
        private const uint A_OKAY = 0x59414b4f;
        private const uint A_CLSE = 0x45534c43;
        private const uint A_WRTE = 0x45545257;
        private const uint A_STLS = 0x534c5453;
        private const uint A_VERSION = 0x01000001;
        private const uint MAX_PAYLOAD = 256 * 1024;
        private const uint AUTH_TOKEN = 1;
        private const uint AUTH_SIGNATURE = 2;
        private const uint AUTH_RSAPUBLICKEY = 3;

        private readonly RSACryptoServiceProvider rsa;
        private readonly byte[] publicKeyPayload;
        private TcpClient client;
        private NetworkStream stream;
        private uint nextLocalId = 1;
        private bool signatureSent;
        private uint deviceMaxPayload = 4096;

        public string Banner { get; private set; }
        public bool IsConnected { get; private set; }

        public AdbLite(string privateKeyXml, string keyName)
        {
            rsa = new RSACryptoServiceProvider();
            rsa.PersistKeyInCsp = false;
            rsa.FromXmlString(privateKeyXml);
            string encoded = EncodePublicKey(rsa.ExportParameters(false));
            publicKeyPayload = Encoding.ASCII.GetBytes(encoded + " " + keyName + "\0");
        }

        public static string NewPrivateKeyXml()
        {
            using (RSACryptoServiceProvider key = new RSACryptoServiceProvider(2048))
            {
                key.PersistKeyInCsp = false;
                return key.ToXmlString(true);
            }
        }

        /// <summary>
        /// Opens the connection. Returns true if the TV already trusts this computer's key, or false
        /// if it needs approval (then call WaitForApproval while the TV shows its prompt).
        /// </summary>
        public bool Connect(string host, int port, int timeoutMs)
        {
            client = new TcpClient();
            IAsyncResult pending = client.BeginConnect(host, port, null, null);
            if (!pending.AsyncWaitHandle.WaitOne(timeoutMs))
            {
                client.Close();
                throw new IOException("No answer from " + host + ":" + port);
            }
            client.EndConnect(pending);
            client.NoDelay = true;
            stream = client.GetStream();

            Send(A_CNXN, A_VERSION, MAX_PAYLOAD, Encoding.ASCII.GetBytes("host::\0"));
            while (true)
            {
                Message m = Read(timeoutMs);
                if (m.Command == A_CNXN) { OnConnected(m); return true; }
                if (m.Command == A_STLS)
                {
                    throw new IOException("The TV asked for TLS (Wireless debugging pairing), which this client does not support.");
                }
                if (m.Command == A_AUTH && m.Arg0 == AUTH_TOKEN)
                {
                    if (!signatureSent)
                    {
                        signatureSent = true;
                        byte[] signature = rsa.SignHash(m.Data, CryptoConfig.MapNameToOID("SHA1"));
                        Send(A_AUTH, AUTH_SIGNATURE, 0, signature);
                        continue;
                    }
                    return false; // key not trusted yet
                }
                throw new IOException("Unexpected reply from the TV: 0x" + m.Command.ToString("X8"));
            }
        }

        /// <summary>Sends this computer's public key; the TV shows "Allow USB debugging?".</summary>
        public bool WaitForApproval(int timeoutMs)
        {
            Send(A_AUTH, AUTH_RSAPUBLICKEY, 0, publicKeyPayload);
            DateTime deadline = DateTime.UtcNow.AddMilliseconds(timeoutMs);
            while (DateTime.UtcNow < deadline)
            {
                Message m;
                try
                {
                    int remaining = (int)Math.Max(1000, (deadline - DateTime.UtcNow).TotalMilliseconds);
                    m = Read(remaining);
                }
                catch (IOException)
                {
                    return false;
                }
                if (m.Command == A_CNXN) { OnConnected(m); return true; }
            }
            return false;
        }

        /// <summary>Runs an ADB service such as "shell:ls" or "reboot:" and returns its output.</summary>
        public string Run(string service, int timeoutMs)
        {
            return Encoding.UTF8.GetString(RunWithInput(service, null, timeoutMs));
        }

        /// <summary>Same as Run, but returns the raw bytes (e.g. "exec:screencap -p").</summary>
        public byte[] RunBytes(string service, int timeoutMs)
        {
            return RunWithInput(service, null, timeoutMs);
        }

        /// <summary>
        /// Opens a service, streams [input] to it (e.g. "exec:cmd package install -S n"), and
        /// returns everything the service writes back. Each chunk waits for the TV's OKAY.
        /// </summary>
        public byte[] RunWithInput(string service, byte[] input, int timeoutMs)
        {
            if (!IsConnected) throw new IOException("Not connected");
            if (input == null) input = new byte[0];
            int chunk = (int)Math.Min(deviceMaxPayload, 256 * 1024);
            uint local = nextLocalId++;
            Send(A_OPEN, local, 0, Encoding.UTF8.GetBytes(service + "\0"));
            MemoryStream output = new MemoryStream();
            uint remote = 0;
            int sent = 0;
            bool waitingForAck = true; // until the OKAY that answers OPEN
            while (true)
            {
                if (remote != 0 && !waitingForAck && sent < input.Length)
                {
                    int n = Math.Min(chunk, input.Length - sent);
                    byte[] part = new byte[n];
                    Buffer.BlockCopy(input, sent, part, 0, n);
                    Send(A_WRTE, local, remote, part);
                    sent += n;
                    waitingForAck = true;
                }
                Message m = Read(timeoutMs);
                if (m.Arg1 != local) continue; // not for this stream
                if (m.Command == A_OKAY)
                {
                    remote = m.Arg0;
                    waitingForAck = false;
                    continue;
                }
                if (m.Command == A_WRTE)
                {
                    output.Write(m.Data, 0, m.Data.Length);
                    Send(A_OKAY, local, m.Arg0, null);
                    continue;
                }
                if (m.Command == A_CLSE)
                {
                    if (remote != 0) Send(A_CLSE, local, remote, null);
                    break;
                }
            }
            return output.ToArray();
        }

        public void Dispose()
        {
            IsConnected = false;
            try { if (stream != null) stream.Close(); } catch (Exception) { }
            try { if (client != null) client.Close(); } catch (Exception) { }
            rsa.Clear();
        }

        // ---- Transport ------------------------------------------------------------------

        private sealed class Message
        {
            public uint Command;
            public uint Arg0;
            public uint Arg1;
            public byte[] Data;
        }

        private void OnConnected(Message m)
        {
            Banner = Encoding.ASCII.GetString(m.Data).TrimEnd('\0');
            deviceMaxPayload = Math.Max(4096, m.Arg1);
            IsConnected = true;
        }

        private Message Read(int timeoutMs)
        {
            stream.ReadTimeout = timeoutMs;
            byte[] header = ReadExact(24);
            Message m = new Message();
            m.Command = BitConverter.ToUInt32(header, 0);
            m.Arg0 = BitConverter.ToUInt32(header, 4);
            m.Arg1 = BitConverter.ToUInt32(header, 8);
            uint length = BitConverter.ToUInt32(header, 12);
            if (length > 16 * 1024 * 1024) throw new IOException("Corrupt message from the TV");
            m.Data = length > 0 ? ReadExact((int)length) : new byte[0];
            return m;
        }

        private byte[] ReadExact(int count)
        {
            byte[] buffer = new byte[count];
            int offset = 0;
            while (offset < count)
            {
                int read = stream.Read(buffer, offset, count - offset);
                if (read <= 0) throw new IOException("The TV closed the connection");
                offset += read;
            }
            return buffer;
        }

        private void Send(uint command, uint arg0, uint arg1, byte[] data)
        {
            if (data == null) data = new byte[0];
            uint check = 0;
            foreach (byte b in data) check += b;
            byte[] packet = new byte[24 + data.Length];
            PutUInt(packet, 0, command);
            PutUInt(packet, 4, arg0);
            PutUInt(packet, 8, arg1);
            PutUInt(packet, 12, (uint)data.Length);
            PutUInt(packet, 16, check);
            PutUInt(packet, 20, command ^ 0xFFFFFFFF);
            Buffer.BlockCopy(data, 0, packet, 24, data.Length);
            stream.Write(packet, 0, packet.Length);
        }

        private static void PutUInt(byte[] buffer, int offset, uint value)
        {
            Buffer.BlockCopy(BitConverter.GetBytes(value), 0, buffer, offset, 4);
        }

        // ---- Android public key format (struct RSAPublicKey in libcrypto_utils) ------------

        private static string EncodePublicKey(RSAParameters p)
        {
            BigInteger n = FromBigEndian(p.Modulus);
            BigInteger r32 = BigInteger.One << 32;
            BigInteger n0 = n % r32;
            // Units modulo 2^32 have order 2^31, so n0^(2^31 - 1) is the inverse of n0.
            BigInteger inverse = BigInteger.ModPow(n0, (BigInteger.One << 31) - 1, r32);
            uint n0inv = (uint)((r32 - inverse) % r32);
            BigInteger rr = BigInteger.ModPow(new BigInteger(2), 4096, n);

            using (MemoryStream ms = new MemoryStream())
            using (BinaryWriter w = new BinaryWriter(ms))
            {
                w.Write((uint)64);              // modulus size in 32-bit words (2048-bit key)
                w.Write(n0inv);
                w.Write(LittleEndian(n, 256));
                w.Write(LittleEndian(rr, 256));
                w.Write(BigEndianToUInt(p.Exponent));
                w.Flush();
                return Convert.ToBase64String(ms.ToArray());
            }
        }

        private static BigInteger FromBigEndian(byte[] bigEndian)
        {
            byte[] little = new byte[bigEndian.Length + 1]; // trailing zero keeps it positive
            for (int i = 0; i < bigEndian.Length; i++) little[i] = bigEndian[bigEndian.Length - 1 - i];
            return new BigInteger(little);
        }

        private static byte[] LittleEndian(BigInteger value, int size)
        {
            byte[] raw = value.ToByteArray();
            byte[] result = new byte[size];
            Buffer.BlockCopy(raw, 0, result, 0, Math.Min(raw.Length, size));
            return result;
        }

        private static uint BigEndianToUInt(byte[] bytes)
        {
            uint value = 0;
            foreach (byte b in bytes) value = (value << 8) | b;
            return value;
        }
    }
}
