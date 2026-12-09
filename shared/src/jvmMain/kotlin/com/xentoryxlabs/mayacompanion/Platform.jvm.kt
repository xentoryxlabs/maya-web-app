package com.xentoryxlabs.mayacompanion

import java.util.prefs.Preferences

actual class SessionStore actual constructor() {
    private val prefs = Preferences.userRoot().node("com/xentoryxlabs/mayacompanion")
    actual fun get(key: String): String? = prefs.get(key, null)
    actual fun put(key: String, value: String?) {
        if (value == null) prefs.remove(key) else prefs.put(key, value)
        runCatching { prefs.flush() }
    }
}

actual fun platformFlasher(): MayaFlasher? = EspFlasher

/** Windows only: asks the Windows location service (GPS, Wi-Fi) through PowerShell; any other OS has none. */
actual suspend fun platformLocation(): Pair<Double, Double>? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    if (!System.getProperty("os.name").startsWith("Windows")) return@withContext null
    val script = "Add-Type -AssemblyName System.Device; \$w = New-Object System.Device.Location.GeoCoordinateWatcher('High'); [void]\$w.TryStart(\$false, [TimeSpan]::FromSeconds(8)); " +
        "\$t = 0; while (\$w.Status -ne 'Ready' -and \$t -lt 90) { Start-Sleep -Milliseconds 100; \$t++ }; " +
        "\$l = \$w.Position.Location; if (-not \$l.IsUnknown) { [string]::Format([Globalization.CultureInfo]::InvariantCulture, '{0},{1}', \$l.Latitude, \$l.Longitude) }"
    runCatching {
        val proc = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script).redirectErrorStream(true).start()
        if (!proc.waitFor(14, java.util.concurrent.TimeUnit.SECONDS)) { proc.destroyForcibly(); return@runCatching null }
        val out = proc.inputStream.bufferedReader().readText().trim().lines().lastOrNull().orEmpty()
        val parts = out.split(",")
        if (parts.size == 2) parts[0].toDoubleOrNull()?.let { la -> parts[1].toDoubleOrNull()?.let { lo -> la to lo } } else null
    }.getOrNull()
}

actual fun todayYmd(): Triple<Int, Int, Int> = java.time.LocalDate.now().let { Triple(it.year, it.monthValue, it.dayOfMonth) }

actual suspend fun saveFile(suggestedName: String, mime: String, data: ByteArray): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    var file: java.io.File? = null
    javax.swing.SwingUtilities.invokeAndWait {
        val chooser = javax.swing.JFileChooser().apply { dialogTitle = "Save as"; selectedFile = java.io.File(suggestedName) }
        if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) file = chooser.selectedFile
    }
    val f = file ?: return@withContext false
    runCatching { f.writeBytes(data) }.isSuccess
}

actual fun clockNow(): Triple<Int, Int, Int> = java.time.LocalTime.now().let { Triple(it.hour, it.minute, it.second) }

actual fun formatLocal(iso: String): String = runCatching {
    java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.ENGLISH))
}.getOrDefault(iso.take(16).replace('T', ' '))

actual fun utcMinutesOfDay(): Int = java.time.LocalTime.now(java.time.ZoneOffset.UTC).let { it.hour * 60 + it.minute }

actual val canPickImage: Boolean = true

actual suspend fun pickImageForUpload(): ByteArray? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    var file: java.io.File? = null
    javax.swing.SwingUtilities.invokeAndWait {
        val chooser = javax.swing.JFileChooser().apply {
            dialogTitle = "Choose a picture"
            fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Pictures (jpg, png, webp)", "jpg", "jpeg", "png", "webp")
        }
        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) file = chooser.selectedFile
    }
    val f = file ?: return@withContext null
    runCatching {
        val src = javax.imageio.ImageIO.read(f) ?: return@runCatching null
        // centre square, at most 512 px, as JPEG: well under the server's 1 MB limit
        val side = minOf(src.width, src.height)
        val crop = src.getSubimage((src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = minOf(side, 512)
        val img = java.awt.image.BufferedImage(out, out, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = java.awt.Color.WHITE; g.fillRect(0, 0, out, out)
        g.drawImage(crop, 0, 0, out, out, null); g.dispose()
        val writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next()
        val params = writer.defaultWriteParam.apply { compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = 0.86f }
        val bos = java.io.ByteArrayOutputStream()
        javax.imageio.stream.MemoryCacheImageOutputStream(bos).use { ios -> writer.output = ios; writer.write(null, javax.imageio.IIOImage(img, null, null), params) }
        writer.dispose()
        bos.toByteArray()
    }.getOrNull()
}

actual suspend fun pickImageRaw(): ByteArray? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    var file: java.io.File? = null
    javax.swing.SwingUtilities.invokeAndWait {
        val chooser = javax.swing.JFileChooser().apply {
            dialogTitle = "Choose a picture"
            fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Pictures (jpg, png, webp)", "jpg", "jpeg", "png", "webp")
        }
        if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) file = chooser.selectedFile
    }
    val f = file ?: return@withContext null
    runCatching {
        val src = javax.imageio.ImageIO.read(f) ?: return@runCatching null
        val k = minOf(1.0, 1400.0 / maxOf(src.width, src.height))
        val w = (src.width * k).toInt().coerceAtLeast(1); val h = (src.height * k).toInt().coerceAtLeast(1)
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.drawImage(src, 0, 0, w, h, null); g.dispose()
        var q = 0.9f
        var bytes = encodeJpeg(img, q)
        while (bytes.size > 900_000 && q > 0.4f) { q -= 0.1f; bytes = encodeJpeg(img, q) }
        bytes
    }.getOrNull()
}

private fun encodeJpeg(img: java.awt.image.BufferedImage, quality: Float): ByteArray {
    val writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next()
    val params = writer.defaultWriteParam.apply { compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
    val bos = java.io.ByteArrayOutputStream()
    javax.imageio.stream.MemoryCacheImageOutputStream(bos).use { ios -> writer.output = ios; writer.write(null, javax.imageio.IIOImage(img, null, null), params) }
    writer.dispose()
    return bos.toByteArray()
}

actual fun renderCrop(src: ByteArray, aspect: Float, zoom: Float, fx: Float, fy: Float, rotationDeg: Float, outW: Int): ByteArray? = runCatching {
    val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(src)) ?: return@runCatching null
    val outH = (outW / aspect).toInt().coerceAtLeast(1)
    val out = java.awt.image.BufferedImage(outW, outH, java.awt.image.BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
    g.color = java.awt.Color(0x11, 0x11, 0x11); g.fillRect(0, 0, outW, outH)
    val turned = (((Math.round(rotationDeg / 90f) % 2) + 2) % 2) == 1
    val iw = if (turned) img.height else img.width
    val ih = if (turned) img.width else img.height
    val sc = maxOf(outW.toDouble() / iw, outH.toDouble() / ih) * zoom
    fun clampC(c: Double, vis: Double) = if (vis >= 1.0) 0.5 else c.coerceIn(vis / 2, 1 - vis / 2)
    val cu = clampC(fx.toDouble(), outW / (sc * iw)); val cv = clampC(fy.toDouble(), outH / (sc * ih))
    g.translate(outW / 2.0, outH / 2.0)
    g.scale(sc, sc)
    g.translate(-(cu - 0.5) * iw, -(cv - 0.5) * ih)
    g.rotate(Math.toRadians(rotationDeg.toDouble()))
    g.translate(-img.width / 2.0, -img.height / 2.0)
    g.drawImage(img, 0, 0, null); g.dispose()
    encodeJpeg(out, 0.86f)
}.getOrNull()

private fun cacheFile(name: String): java.io.File {
    val dir = java.io.File(System.getProperty("user.home"), ".mayacompanion/cache").apply { mkdirs() }
    return java.io.File(dir, name.replace(Regex("[^a-zA-Z0-9_.-]"), "_"))
}
actual fun cacheRead(name: String): ByteArray? = runCatching { cacheFile(name).takeIf { it.exists() }?.readBytes() }.getOrNull()
actual fun cacheWrite(name: String, data: ByteArray?) {
    runCatching { val f = cacheFile(name); if (data == null) f.delete() else f.writeBytes(data) }
}

actual fun openUrl(url: String) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) } }
