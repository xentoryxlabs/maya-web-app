package com.xentoryxlabs.mayacompanion

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
private val frameworkDir: File? = System.getenv("WINDIR")?.let { File(it, "Microsoft.NET/Framework64/v4.0.30319") }?.takeIf { File(it, "csc.exe").exists() }

/** Real Bluetooth on Windows (a small helper the app builds once with the C# compiler that ships with Windows). Elsewhere: none. */
actual fun platformBle(): MayaBle? = if (isWindows && frameworkDir != null) DesktopBle else null

/**
 * The same "S2" nearby pairing the phone and the website do: ECDH P-256 with commit-reveal, a 6-digit code both sides show,
 * T1 pressed on Maya, AES-GCM for the claim code and the Wi-Fi. The helper only reads and writes Maya's characteristics.
 */
internal object DesktopBle : MayaBle {
    private val json = Json { ignoreUnknownKeys = true }
    private val gate = Mutex()
    private val rnd = SecureRandom()
    private var helper: Helper? = null

    // Session
    private var hasList = false
    private var key: ByteArray? = null
    private var transcript = ""
    private var confirmed = false
    private var lastFailure: Int? = null

    // ---------- helper process ----------
    private class Helper(val proc: Process) {
        val out = OutputStreamWriter(proc.outputStream, Charsets.UTF_8)
        val inp = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
        var seq = 0
        fun call(args: String, timeoutMs: Long): String {
            val id = ++seq
            out.write("$id\t$args\n"); out.flush()
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                if (System.currentTimeMillis() > deadline) throw BleException("Bluetooth did not answer in time. Keep Maya close and try again.")
                val line = inp.readLine() ?: throw BleException("Bluetooth stopped working. Try again.")
                val p = line.split('\t', limit = 3)
                if (p.size < 2 || p[0] != id.toString()) continue
                if (p[1] == "OK") return p.getOrElse(2) { "" }
                throw BleException(p.getOrElse(2) { "Bluetooth failed." })
            }
        }
        fun stop() { runCatching { out.write("0\tquit\n"); out.flush() }; runCatching { proc.destroy() } }
    }

    private fun buildHelper(): File {
        val fw = frameworkDir ?: throw BleException("Bluetooth is not available on this computer.")
        val src = DesktopBle::class.java.classLoader.getResourceAsStream("maya-ble.cs")?.use { it.readBytes() } ?: throw BleException("Bluetooth helper is missing.")
        val sum = MessageDigest.getInstance("SHA-256").digest(src).take(6).joinToString("") { "%02x".format(it) }
        val dir = File(System.getProperty("user.home"), ".mayacompanion/ble").apply { mkdirs() }
        val exe = File(dir, "maya-ble-$sum.exe")
        if (exe.exists()) return exe
        val cs = File(dir, "maya-ble-$sum.cs").apply { writeBytes(src) }
        val wm = File(System.getenv("WINDIR"), "System32/WinMetadata")
        val cmd = listOf(
            File(fw, "csc.exe").path, "/nologo", "/target:exe", "/out:${exe.path}",
            "/r:${File(wm, "Windows.Devices.winmd").path}", "/r:${File(wm, "Windows.Foundation.winmd").path}", "/r:${File(wm, "Windows.Storage.winmd").path}",
            "/r:${File(fw, "System.Runtime.dll").path}", "/r:${File(fw, "System.Runtime.WindowsRuntime.dll").path}",
            "/r:${File(fw, "System.Runtime.InteropServices.WindowsRuntime.dll").path}", cs.path,
        )
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0 || !exe.exists()) throw BleException("Could not prepare Bluetooth on this computer. ${log.lines().firstOrNull { "error" in it }.orEmpty()}".trim())
        return exe
    }

    private fun helperOrStart(): Helper {
        helper?.let { if (it.proc.isAlive) return it }
        val exe = buildHelper()
        val h = Helper(ProcessBuilder(exe.path).redirectErrorStream(false).start())
        h.inp.readLine() // "0\tOK\tready"
        helper = h
        return h
    }

    private suspend fun raw(args: String, timeoutMs: Long = 25_000): String = withContext(Dispatchers.IO) { helperOrStart().call(args, timeoutMs) }
    private suspend fun read(code: String): ByteArray = Base64.getDecoder().decode(raw("read\t$code"))
    private suspend fun readText(code: String): String = read(code).decodeToString()
    private suspend fun write(code: String, text: String) { raw("write\t$code\t" + Base64.getEncoder().encodeToString(text.encodeToByteArray())) }

    // ---------- crypto ----------
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hmac(k: ByteArray, d: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").also { it.init(SecretKeySpec(k, "HmacSHA256")) }.doFinal(d)
    private fun fixed32(v: BigInteger): ByteArray { val b = v.toByteArray(); return ByteArray(32).also { val src = if (b.size > 32) b.copyOfRange(b.size - 32, b.size) else b; System.arraycopy(src, 0, it, 32 - src.size, src.size) } }
    private val curve: ECParameterSpec = AlgorithmParameters.getInstance("EC").also { it.init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    private fun rawPoint(pub: ECPublicKey) = byteArrayOf(4) + fixed32(pub.w.affineX) + fixed32(pub.w.affineY)
    private fun pointToKey(raw: ByteArray): ECPublicKey {
        require(raw.size == 65 && raw[0] == 4.toByte()) { "bad point" }
        val x = BigInteger(1, raw.copyOfRange(1, 33)); val y = BigInteger(1, raw.copyOfRange(33, 65))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), curve)) as ECPublicKey
    }
    private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, aad: String, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").also { it.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); it.updateAAD(aad.encodeToByteArray()) }.doFinal(data)

    private fun reset() { key = null; transcript = ""; confirmed = false; lastFailure = null; hasList = false }

    private fun str(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.content

    // ---------- the pairing ----------
    override suspend fun nearby(): List<NearbyMaya>? = gate.withLock {
        try {
            reset()
            // Maya's signal can be faint and her advertising sparse, so listen long and try again once before giving up.
            var heard = ""
            for (round in 1..2) { heard = raw("scan\t12\tall", 30_000); if (heard.isNotBlank()) break }
            heard.split(';').filter { it.isNotBlank() }.mapNotNull {
                val p = it.split('|'); if (p.size < 3) return@mapNotNull null
                val tail = p[0].toLongOrNull()?.toString(16)?.uppercase()?.takeLast(4) ?: p[0].takeLast(4)
                NearbyMaya(p[0], (p[1].ifBlank { "Maya" }) + " · " + tail, p[2].toIntOrNull() ?: -100)
            }.sortedByDescending { it.rssi }
        } catch (e: BleException) { throw e }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; throw BleException(e.message ?: "Bluetooth failed.") }
    }

    override suspend fun start(pick: String?): BleHello = gate.withLock {
        try { doStart(pick) } catch (e: BleException) { shut(); throw e }
        catch (e: Exception) { shut(); if (e is kotlinx.coroutines.CancellationException) throw e; throw BleException(e.message ?: "Bluetooth failed.") }
    }

    private suspend fun doStart(pick: String?): BleHello {
        reset()
        // Find Mayas nearby (the strongest one wins when several answer).
        var best: Pair<String, Int>? = pick?.let { it to 0 }
        if (best == null) for (round in 1..2) {
            val found = raw("scan\t12", 30_000).split(';').filter { it.isNotBlank() }.mapNotNull {
                val p = it.split('|'); if (p.size < 3) null else p[0] to (p[2].toIntOrNull() ?: -100)
            }
            best = found.maxByOrNull { it.second }
            if (best != null) break
        }
        val (address, _) = best ?: throw BleException("No Maya found nearby. Switch Maya on, open her Setup screen, keep her close to this computer and try again.")
        hasList = raw("connect\t$address", 60_000) == "list"
        val hello = json.parseToJsonElement(readText("0009")).jsonObject
        if (str(hello, "version") != "1") throw BleException("Unknown Maya setup version.")
        val modes = (str(hello, "modes") ?: "").split(',').map { it.trim() }
        val commit = str(hello, "s2Commit")
        if ("S2" !in modes || commit.isNullOrEmpty()) throw BleException("This Maya needs a firmware update for nearby setup.")
        val deviceId = str(hello, "deviceId")!!; val devicePub = str(hello, "publicKey")!!; val nonce = str(hello, "nonce")!!

        val kp = KeyPairGenerator.getInstance("EC").also { it.initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val phonePub = hex(rawPoint(kp.public as ECPublicKey))
        write("000a", """{"mode":"S2","publicKey":"$phonePub"}""")
        val reply = json.parseToJsonElement(readText("000a")).jsonObject
        val r = str(reply, "reveal") ?: ""
        if (!Regex("^[0-9a-f]{32}$").matches(r)) throw BleException("Invalid answer from Maya.")
        if (!MessageDigest.isEqual(sha256("maya-s2-commit|$r".encodeToByteArray()), unhex(commit))) throw BleException("Maya's pairing answer didn't match. Try again.")
        val secret = KeyAgreement.getInstance("ECDH").also { it.init(kp.private); it.doPhase(pointToKey(unhex(devicePub)), true) }.generateSecret()
        transcript = "maya-provision-v2|$deviceId|$devicePub|$phonePub|$nonce|$r"
        val salt = sha256("maya-s2|$r".encodeToByteArray())
        val prk = hmac(salt, secret)
        val k = hmac(prk, transcript.encodeToByteArray() + byteArrayOf(1))
        key = k
        val mac = hmac(k, "sas|$transcript".encodeToByteArray())
        val n = ((mac[0].toLong() and 0xff) shl 24) or ((mac[1].toLong() and 0xff) shl 16) or ((mac[2].toLong() and 0xff) shl 8) or (mac[3].toLong() and 0xff)
        val sas = (n % 1_000_000).toString().padStart(6, '0')
        val robotProof = str(reply, "robotProof")
        val approval = if (robotProof != null) BleApprovalInfo(devicePub, phonePub, nonce, r, robotProof) else null
        return BleHello(deviceId, str(hello, "edition")?.takeIf { it != "null" }, sas, approval)
    }

    override suspend fun ownerProof(proof: String) = gate.withLock {
        try { write("000a", """{"ownerProof":"$proof"}"""); Unit } catch (e: BleException) { throw e }
    }

    override suspend fun awaitConfirm(): String = gate.withLock {
        try { doConfirm() } catch (e: BleException) { shut(); throw e }
        catch (e: Exception) { shut(); if (e is kotlinx.coroutines.CancellationException) throw e; throw BleException(e.message ?: "Bluetooth failed.") }
    }

    private suspend fun doConfirm(): String {
        val k = key ?: throw BleException("Start again.")
        val end = System.currentTimeMillis() + 62_000
        while (System.currentTimeMillis() < end) {
            val st = json.parseToJsonElement(readText("000a")).jsonObject
            when (str(st, "state")) {
                "confirmed" -> {
                    val expected = hmac(k, "server|$transcript".encodeToByteArray())
                    if (!MessageDigest.isEqual(expected, unhex(str(st, "proof") ?: ""))) throw BleException("Maya's confirmation didn't verify. Try again.")
                    val claim = st["claim"]!!.jsonObject
                    val plain = gcm(Cipher.DECRYPT_MODE, k, unhex(str(claim, "nonce")!!), "claim|$transcript", unhex(str(claim, "data")!!)).decodeToString()
                    if (!Regex("^[0-9a-f]{32}$").matches(plain)) throw BleException("Invalid claim code from Maya.")
                    confirmed = true
                    return plain
                }
                "rejected" -> throw BleException("Pairing was cancelled on Maya, or the code wasn't confirmed in time. Try again.")
            }
            delay(500)
        }
        throw BleException("Maya's T1 button wasn't pressed in time. Try again.")
    }

    override suspend fun networks(): List<WifiNet> = gate.withLock {
        if (!hasList) return@withLock emptyList()
        runCatching {
            json.parseToJsonElement(readText("000c")).jsonObject["networks"]!!.jsonArray.mapNotNull {
                val o = it.jsonObject; val ssid = str(o, "ssid") ?: return@mapNotNull null
                if (ssid.isEmpty()) null else WifiNet(ssid, o["rssi"]?.jsonPrimitive?.content?.toIntOrNull() ?: -90, str(o, "secure") != "false")
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun sendWifi(ssid: String, password: String, name: String): WifiResult = gate.withLock {
        try { doSend(ssid, password, name) } catch (e: BleException) { throw e }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; throw BleException(e.message ?: "Bluetooth failed.") }
    }

    private suspend fun doSend(ssid: String, password: String, name: String): WifiResult {
        val k = key
        if (!confirmed || k == null) throw BleException("Confirm the code on Maya first.")
        val n = ssid.encodeToByteArray(); val p = password.encodeToByteArray(); val nick = name.encodeToByteArray()
        if (n.isEmpty() || n.size > 32 || p.size > 64 || nick.size > 48) throw BleException("Wi-Fi name, password or Maya name is too long.")
        if ((n + p + nick).any { it == 0.toByte() }) throw BleException("Those characters are not allowed.")
        val plain = byteArrayOf(n.size.toByte(), p.size.toByte(), nick.size.toByte()) + n + p + nick
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val ct = gcm(Cipher.ENCRYPT_MODE, k, iv, "credentials|$transcript", plain)
        val retry = lastFailure != null; val sentAt = System.currentTimeMillis(); var joining = false
        write("000b", """{"nonce":"${hex(iv)}","data":"${hex(ct)}"}""")
        val end = System.currentTimeMillis() + 65_000
        while (System.currentTimeMillis() < end) {
            delay(1000)
            val st = read("0007").firstOrNull()?.toInt()?.and(0xff) ?: continue
            if (retry && !joining && st == lastFailure && System.currentTimeMillis() - sentAt < 4000) continue
            when (st) {
                1 -> joining = true
                2, 4 -> { shut(); return WifiResult.Ok }
                5 -> { lastFailure = 5; return WifiResult.Wrong }
                3 -> { lastFailure = 3; return WifiResult.Failed }
            }
        }
        shut()
        throw BleException("Maya did not answer in time. Check her Wi-Fi and try again.")
    }

    private fun shut() {
        reset()
        helper?.let { h -> runCatching { h.out.write("0\tclose\n"); h.out.flush() } }
    }

    override fun close() {
        reset()
        helper?.stop(); helper = null
    }
}
