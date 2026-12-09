package com.xentoryxlabs.mayacompanion

actual class SessionStore actual constructor() {
    // Kept in memory for this tab; the sign-in is asked again after a reload.
    private val mem = HashMap<String, String>()
    actual fun get(key: String): String? = mem[key]
    actual fun put(key: String, value: String?) { if (value == null) mem.remove(key) else mem[key] = value }
}

actual fun platformFlasher(): MayaFlasher? = null

actual suspend fun platformLocation(): Pair<Double, Double>? = null

private fun jsHours(): Int = js("new Date().getHours()")
private fun jsMinutes(): Int = js("new Date().getMinutes()")
private fun jsSeconds(): Int = js("new Date().getSeconds()")
actual fun clockNow(): Triple<Int, Int, Int> = Triple(jsHours(), jsMinutes(), jsSeconds())

private fun jsFormat(s: String): String = js("new Date(s).toLocaleString('en-GB', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })")
actual fun formatLocal(iso: String): String = runCatching { jsFormat(iso) }.getOrDefault(iso.take(16).replace('T', ' '))
private fun jsUtcMinutes(): Int = js("new Date().getUTCHours() * 60 + new Date().getUTCMinutes()")
actual fun utcMinutesOfDay(): Int = jsUtcMinutes()

actual suspend fun pickImageForUpload(): ByteArray? = null
actual val canPickImage: Boolean = false

actual suspend fun pickImageRaw(): ByteArray? = null
actual fun renderCrop(src: ByteArray, aspect: Float, zoom: Float, fx: Float, fy: Float, rotationDeg: Float, outW: Int): ByteArray? = null

actual fun cacheRead(name: String): ByteArray? = null
actual fun cacheWrite(name: String, data: ByteArray?) {}
