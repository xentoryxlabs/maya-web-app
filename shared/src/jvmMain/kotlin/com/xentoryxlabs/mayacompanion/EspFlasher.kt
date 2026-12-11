package com.xentoryxlabs.mayacompanion

import com.fazecast.jSerialComm.SerialPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/*
 * Maya's firmware update over USB-C, from the desktop app. The same job as themaya.site/flash, done without a browser:
 * the ESP32-C3's built-in ROM loader is spoken to directly (SLIP frames over the serial port), so no esptool,
 * Python or driver-side tool is needed.
 *
 * Rules (the same as the web flasher):
 *  - only a chip the factory registered gets the firmware (the server decides, see /api/firmware/check);
 *  - the four parts are written at their own addresses and the chip is NOT erased: NVS (0x9000-0xDFFF) holds the
 *    unit's factory secret, Wi-Fi and pairing, and must survive an update.
 * Keep PARTS in step with website/src/lib/firmware-release.ts.
 */
private const val FW_VERSION = "1.0.1"
private class Part(val name: String, val address: Int, val sha256: String)
private val PARTS = listOf(
    Part("bootloader.bin", 0x0, "41c3e57e9942de98fddff1a8a0a2e72bc72b25c36e354e7b8130d116662d6451"),
    Part("partitions.bin", 0x8000, "aa253805fe4f12d3db01ef5828e83c8121ce463ef4ec7d9ed3b589e0a236bb45"),
    Part("boot_app0.bin", 0xe000, "f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0"),
    Part("firmware.bin", 0x10000, "82e52116c630138b4ffe86c45988ebe75401fe1db9b19974f6c6c524fdca6e9d"),
)

private class FlashError(message: String) : Exception(message)

object EspFlasher : MayaFlasher {
    override fun ports(): List<UsbPort> =
        SerialPort.getCommPorts().map { UsbPort(it.systemPortName, it.descriptivePortName) }

    override fun flash(port: String, api: MayaApi): Flow<FlashEvent> = flow {
        val sp = SerialPort.getCommPort(port)
        try {
            emit(FlashEvent.Progress(FlashProgress("Opening the cable", 0.02)))
            if (!sp.openPort()) throw FlashError("The USB port can't be opened. Close anything else using it (Arduino IDE, a serial monitor, the website flasher), unplug the cable and plug it in again.")
            val esp = Esp(sp)

            emit(FlashEvent.Progress(FlashProgress("Waking Maya", 0.05, "Hold on, this takes a few seconds")))
            esp.connect()
            val magic = esp.readReg(0x40001000)
            if (magic !in C3_MAGIC) throw FlashError("This is not a Maya chip (ESP32-C3). Nothing was changed.")
            val id = "MAYA-" + esp.mac()

            emit(FlashEvent.Progress(FlashProgress("Checking it is a registered Maya", 0.1, id)))
            when (val code = api.firmwareCheck(id)) {
                204 -> {}
                403 -> throw FlashError("This chip is not registered at our factory, so the firmware can't be given to it. Nothing was changed.")
                -1 -> throw FlashError("Could not reach themaya.site. Check your internet and try again.")
                else -> throw FlashError("The server could not confirm this chip right now ($code). Try again in a minute.")
            }

            val files = ArrayList<Pair<Part, ByteArray>>()
            PARTS.forEachIndexed { i, part ->
                emit(FlashEvent.Progress(FlashProgress("Downloading firmware $FW_VERSION", 0.12 + 0.08 * i / PARTS.size, part.name)))
                val bytes = api.firmwarePart(part.name, id) ?: throw FlashError("Could not download ${part.name}. Try again.")
                if (sha256(bytes) != part.sha256) throw FlashError("${part.name} did not download correctly. Try again.")
                files += part to bytes
            }

            emit(FlashEvent.Progress(FlashProgress("Preparing the chip", 0.22)))
            esp.attachFlash()
            esp.changeBaud(460800)

            val total = files.sumOf { it.second.size }.toDouble()
            var done = 0
            for ((part, bytes) in files) {
                emit(FlashEvent.Progress(FlashProgress("Writing ${part.name}", 0.25 + 0.65 * done / total, "Please don't unplug")))
                esp.flashBegin(bytes.size, part.address)
                var seq = 0
                var off = 0
                var lastEmit = 0L
                while (off < bytes.size) {
                    val n = minOf(BLOCK, bytes.size - off)
                    esp.flashBlock(bytes, off, n, seq++)
                    off += n
                    val now = System.currentTimeMillis()
                    if (now - lastEmit > 200) {
                        lastEmit = now
                        emit(FlashEvent.Progress(FlashProgress("Writing ${part.name}", 0.25 + 0.65 * (done + off) / total, "Please don't unplug")))
                    }
                }
                done += bytes.size
            }

            emit(FlashEvent.Progress(FlashProgress("Checking what was written", 0.92)))
            for ((part, bytes) in files) {
                val md5 = esp.md5(part.address, bytes.size)
                if (!md5.equals(md5Hex(bytes), ignoreCase = true)) throw FlashError("${part.name} was not written correctly. Run the update again.")
            }

            esp.flashEnd()
            esp.hardReset()
            emit(FlashEvent.Progress(FlashProgress("Restarting Maya", 0.99)))
            emit(FlashEvent.Done(id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: FlashError) {
            emit(FlashEvent.Failed(e.message ?: "The update stopped."))
        } catch (e: Exception) {
            emit(FlashEvent.Failed("The update stopped: ${e.message ?: e::class.simpleName}. Unplug the cable, plug it in and try again."))
        } finally {
            runCatching { sp.closePort() }
        }
    }.flowOn(Dispatchers.IO)

    private val C3_MAGIC = setOf(0x6921506f, 0x1b31506f, 0x4881506f, 0x4361506f)
    private const val BLOCK = 0x400
}

private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
private fun md5Hex(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

/** The ESP ROM serial loader: SLIP-framed command/response, one request at a time. */
private class Esp(private val sp: SerialPort) {
    private val rx = ArrayDeque<Byte>()

    init {
        sp.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY)
        sp.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING, 0, 0)
    }

    private fun fill(): Boolean {
        val n = sp.bytesAvailable()
        if (n <= 0) return false
        val b = ByteArray(n)
        val r = sp.readBytes(b, n)
        for (i in 0 until r) rx.addLast(b[i])
        return r > 0
    }

    private fun readFrame(timeoutMs: Long): ByteArray? {
        val end = System.currentTimeMillis() + timeoutMs
        var inFrame = false
        var esc = false
        val out = ByteArrayOutputStream()
        while (System.currentTimeMillis() < end) {
            if (rx.isEmpty() && !fill()) { Thread.sleep(1); continue }
            val b = rx.removeFirst().toInt() and 0xFF
            if (!inFrame) { if (b == 0xC0) inFrame = true; continue }
            if (b == 0xC0) { if (out.size() == 0) continue; return out.toByteArray() }
            if (esc) { out.write(if (b == 0xDD) 0xDB else if (b == 0xDC) 0xC0 else b); esc = false }
            else if (b == 0xDB) esc = true
            else out.write(b)
        }
        return null
    }

    private fun send(cmd: Int, data: ByteArray, checksum: Int) {
        val pkt = ByteArrayOutputStream()
        pkt.write(0x00); pkt.write(cmd)
        pkt.write(data.size and 0xFF); pkt.write((data.size shr 8) and 0xFF)
        pkt.write(le32(checksum)); pkt.write(data)
        val framed = ByteArrayOutputStream()
        framed.write(0xC0)
        for (x in pkt.toByteArray()) {
            when (x.toInt() and 0xFF) {
                0xC0 -> { framed.write(0xDB); framed.write(0xDC) }
                0xDB -> { framed.write(0xDB); framed.write(0xDD) }
                else -> framed.write(x.toInt())
            }
        }
        framed.write(0xC0)
        val bytes = framed.toByteArray()
        sp.writeBytes(bytes, bytes.size)
    }

    private class Resp(val value: Int, val data: ByteArray)

    private fun command(cmd: Int, data: ByteArray = ByteArray(0), checksum: Int = 0, timeoutMs: Long = 3000): Resp {
        send(cmd, data, checksum)
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) throw FlashError("Maya did not answer (command 0x%02X). Unplug the cable, plug it in and try again.".format(cmd))
            val f = readFrame(left) ?: continue
            if (f.size < 8 || f[0].toInt() != 1 || (f[1].toInt() and 0xFF) != cmd) continue
            val value = (f[4].toInt() and 0xFF) or ((f[5].toInt() and 0xFF) shl 8) or ((f[6].toInt() and 0xFF) shl 16) or ((f[7].toInt() and 0xFF) shl 24)
            val payload = f.copyOfRange(8, f.size)
            // The status (failed flag, error code) is what comes last in the data; for these commands it is all of it.
            if (cmd != 0x08 && cmd != 0x13 && payload.size >= 2 && payload[0].toInt() != 0)
                throw FlashError("Maya refused the step (command 0x%02X, error %d). Try again.".format(cmd, payload[1].toInt() and 0xFF))
            return Resp(value, payload)
        }
    }

    private fun setLines(dtr: Boolean, rts: Boolean) {
        if (dtr) sp.setDTR() else sp.clearDTR()
        if (rts) sp.setRTS() else sp.clearRTS()
    }

    /** Into the ROM loader with the USB-C chip's own USB-serial reset sequence, or the classic DTR/RTS one. */
    private fun resetIntoLoader(usbJtag: Boolean) {
        if (usbJtag) {
            setLines(false, false); Thread.sleep(100)
            setLines(true, false); Thread.sleep(100)
            setLines(false, true); setLines(false, true); Thread.sleep(100)
            setLines(false, false)
        } else {
            setLines(false, true); Thread.sleep(100)
            setLines(true, false); Thread.sleep(50)
            setLines(false, false)
        }
        Thread.sleep(100)
    }

    fun hardReset() {
        setLines(false, true); Thread.sleep(100)
        setLines(false, false)
    }

    private fun trySync(): Boolean {
        val data = byteArrayOf(0x07, 0x07, 0x12, 0x20) + ByteArray(32) { 0x55 }
        repeat(6) {
            rx.clear()
            send(0x08, data, 0)
            val end = System.currentTimeMillis() + 150
            while (System.currentTimeMillis() < end) {
                val f = readFrame(end - System.currentTimeMillis()) ?: break
                if (f.size >= 8 && f[0].toInt() == 1 && (f[1].toInt() and 0xFF) == 0x08) {
                    Thread.sleep(50); rx.clear() // the ROM answers a sync several times
                    return true
                }
            }
        }
        return false
    }

    fun connect() {
        repeat(6) { attempt ->
            resetIntoLoader(usbJtag = attempt % 2 == 0)
            if (trySync()) return
        }
        throw FlashError("Maya did not answer. Use the USB-C cable that came with it (a charge-only cable won't work), plug it straight into the computer, and try again.")
    }

    fun readReg(addr: Int): Int = command(0x0A, le32(addr)).value

    fun mac(): String {
        val mac0 = readReg(0x60008800 + 0x44)
        val mac1 = readReg(0x60008800 + 0x48)
        val bytes = ByteArray(8)
        for (i in 0 until 4) { bytes[3 - i] = (mac1 shr (8 * i)).toByte(); bytes[7 - i] = (mac0 shr (8 * i)).toByte() }
        return bytes.copyOfRange(2, 8).joinToString("") { "%02X".format(it) }
    }

    fun attachFlash() {
        command(0x0D, ByteArray(8))
        command(0x0B, le32(0) + le32(0x400000) + le32(0x10000) + le32(0x1000) + le32(0x100) + le32(0xFFFF))
    }

    fun changeBaud(baud: Int) {
        command(0x0F, le32(baud) + le32(0))
        Thread.sleep(60)
        sp.setBaudRate(baud)
        Thread.sleep(60)
        rx.clear(); while (fill()) rx.clear()
    }

    fun flashBegin(size: Int, offset: Int) {
        val blocks = (size + 0x400 - 1) / 0x400
        val timeout = maxOf(3000L, 3000L + size.toLong() * 30000L / 1_000_000L)
        command(0x02, le32(size) + le32(blocks) + le32(0x400) + le32(offset), timeoutMs = timeout)
    }

    fun flashBlock(src: ByteArray, off: Int, len: Int, seq: Int) {
        val block = ByteArray(0x400) { 0xFF.toByte() }
        System.arraycopy(src, off, block, 0, len)
        var chk = 0xEF
        for (b in block) chk = chk xor (b.toInt() and 0xFF)
        command(0x03, le32(block.size) + le32(seq) + le32(0) + le32(0) + block, checksum = chk, timeoutMs = 5000)
    }

    fun flashEnd() { command(0x04, le32(1)) }

    fun md5(addr: Int, size: Int): String {
        val r = command(0x13, le32(addr) + le32(size) + le32(0) + le32(0), timeoutMs = 3000L + size.toLong() * 8000L / 1_000_000L)
        return String(r.data, 0, minOf(32, r.data.size), Charsets.US_ASCII)
    }
}
