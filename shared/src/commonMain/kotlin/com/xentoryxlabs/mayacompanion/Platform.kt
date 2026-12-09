package com.xentoryxlabs.mayacompanion

import kotlinx.coroutines.flow.Flow

/** Where the sign-in lives: user preferences on desktop, this tab only on the web. */
expect class SessionStore() {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** What a flash is told while it runs. */
data class FlashProgress(val step: String, val fraction: Double, val detail: String = "")

sealed interface FlashEvent {
    data class Progress(val p: FlashProgress) : FlashEvent
    data class Done(val deviceId: String) : FlashEvent
    data class Failed(val message: String) : FlashEvent
}

/** One USB serial port. */
data class UsbPort(val name: String, val description: String)

/** What Maya's firmware update needs from the computer: serial ports and the ESP chip protocol. */
interface MayaFlasher {
    fun ports(): List<UsbPort>
    /**
     * Updates the Maya on [port]: reads the chip, asks the server (through [api]) whether it is a registered Maya,
     * downloads the firmware, writes it at its addresses WITHOUT erasing the chip (Wi-Fi, pairing and the factory
     * secret live in the NVS area and must survive), and checks what was written.
     */
    fun flash(port: String, api: MayaApi): Flow<FlashEvent>
}

/** Null on the web: the browser cannot open a serial port from this build; the website's /flash page does that. */
expect fun platformFlasher(): MayaFlasher?

/** This computer's own position (GPS / Windows location service), or null when it has none or it is off. Null on the web build. */
expect suspend fun platformLocation(): Pair<Double, Double>?

/** The computer's clock now, as hour (0-23), minute, second. */
expect fun clockNow(): Triple<Int, Int, Int>

/** An ISO timestamp from the server shown in this computer's time zone, like "9 Dec, 3:45 PM". */
expect fun formatLocal(iso: String): String

/** Minutes since midnight, UTC, right now (to work out a partner's local time from their offset). */
expect fun utcMinutesOfDay(): Int

/** Today's date on this computer: year, month (1-12), day. */
expect fun todayYmd(): Triple<Int, Int, Int>

/** Saves a file the person asked for: a "Save as" window on the desktop, a download in the browser. False when they cancel. */
expect suspend fun saveFile(suggestedName: String, mime: String, data: ByteArray): Boolean

/** Lets the person choose a picture file and returns it ready to upload (square, small JPEG), or null if cancelled / not possible. */
expect suspend fun pickImageForUpload(): ByteArray?

/** Whether this build can open a file chooser for a picture. */
expect val canPickImage: Boolean

/** Lets the person choose a picture file and returns it (upright JPEG, at most 1600 px) for the editor, or null if cancelled. */
expect suspend fun pickImageRaw(): ByteArray?

/**
 * Cuts the picture the way the editor showed it: [aspect] is the frame's width / height, [zoom] 1 = the picture just covers the frame,
 * [fx]/[fy] move it by that share of the frame's width/height, [rotationDeg] turns it. Returns a JPEG [outW] wide.
 */
expect fun renderCrop(src: ByteArray, aspect: Float, zoom: Float, fx: Float, fy: Float, rotationDeg: Float, outW: Int): ByteArray?

/** Small files kept on this computer (pictures from the server, where each picture was placed). Null / no-op where there is no disk. */
expect fun cacheRead(name: String): ByteArray?
expect fun cacheWrite(name: String, data: ByteArray?)
