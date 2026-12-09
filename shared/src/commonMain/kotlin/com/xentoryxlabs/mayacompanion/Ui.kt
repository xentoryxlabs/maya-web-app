package com.xentoryxlabs.mayacompanion

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mayacompanion.shared.generated.resources.Res
import mayacompanion.shared.generated.resources.art_bunny
import mayacompanion.shared.generated.resources.art_beats
import mayacompanion.shared.generated.resources.art_explorer
import mayacompanion.shared.generated.resources.art_panda
import mayacompanion.shared.generated.resources.art_royal
import mayacompanion.shared.generated.resources.art_sprout
import mayacompanion.shared.generated.resources.edition_anton
import mayacompanion.shared.generated.resources.edition_archivo
import mayacompanion.shared.generated.resources.edition_fraunces
import mayacompanion.shared.generated.resources.edition_fredoka
import mayacompanion.shared.generated.resources.edition_grotesk
import mayacompanion.shared.generated.resources.edition_playfair
import mayacompanion.shared.generated.resources.studio_400
import mayacompanion.shared.generated.resources.studio_500
import mayacompanion.shared.generated.resources.studio_600
import mayacompanion.shared.generated.resources.studio_700
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.max

// The look of Maya Studio: a soft landscape, big rounded white cards, black for the active choice, lime for what
// matters. The banner and the Maya pills carry the selected Maya's edition colours, the same as the Android app.

/** Light, dark, or the system's choice, saved between runs. */
object Theming {
    var mode by androidx.compose.runtime.mutableStateOf("system") // system | light | dark
    var systemDark by androidx.compose.runtime.mutableStateOf(false)
    val dark: Boolean get() = mode == "dark" || (mode == "system" && systemDark)
}

object Pal {
    private fun pick(light: Long, dark: Long) = Color(if (Theming.dark) dark else light)
    val Ink get() = pick(0xFF0E0F10, 0xFFF2F3F5)
    /** Text and icons that sit on an [Ink] fill. */
    val OnInk get() = pick(0xFFFFFFFF, 0xFF0E0F10)
    val Dim get() = pick(0xFF5F6267, 0xFFA6A9B0)
    val Faint get() = pick(0xFF9A9DA2, 0xFF71757D)
    val Card get() = pick(0xFFFFFFFF, 0xFF191A1E)
    val Sunk get() = pick(0xFFF2F3F0, 0xFF24262B)
    val Line get() = pick(0xFFE7E8E4, 0xFF2C2E34)
    val Panel get() = if (Theming.dark) Color(0x99141518) else Color(0x9EFFFFFF)
    val Lime = Color(0xFFD9F26B)
    val OnLime = Color(0xFF12150A)
    val Teal = Color(0xFF6FD3CE)
    val Mint get() = pick(0xFFE7F6EC, 0xFF14291C)
    val Blush get() = pick(0xFFFCECF0, 0xFF3A1A24)
    val Sky get() = pick(0xFFE4F5F5, 0xFF12292B)
    val Lilac get() = pick(0xFFF1EEFA, 0xFF261F3B)
    val Butter get() = pick(0xFFFFF4D6, 0xFF332A12)
    val SkyTop get() = pick(0xFFD4DEE2, 0xFF12161B)
    val SkyLow get() = pick(0xFFF1EFEA, 0xFF15161A)
    val Sand get() = pick(0xFFE3D0C1, 0xFF211C1A)
    val Rock get() = pick(0xFFCDB29F, 0xFF332A25)
    val Good get() = pick(0xFF2FB36A, 0xFF5BC98A)
    val Bad get() = pick(0xFFE5483F, 0xFFFF7B6E)
    val Pink get() = pick(0xFFD63A62, 0xFFFF6B8E)
}

/** Pictures downloaded from the server (the profile and each Maya), kept as images ready to draw. */
class Photos {
    var images by mutableStateOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap())
    /** Where each Maya's picture was placed on THIS computer (the picture on the server is always the whole one). */
    var places by mutableStateOf<Map<String, Tf>>(emptyMap())
    private val versions = HashMap<String, String>()
    private val raw = HashMap<String, ByteArray>()
    /** Width / height of the Maya card as last drawn, so the picture editor frames the picture the way the card shows it. */
    var bannerAspect = 1.6f
    fun of(key: String) = images[key]
    fun tfOf(key: String): Tf? = places[key]
    /** The whole picture, for placing it again or showing it large. */
    fun bytesOf(key: String): ByteArray? = raw[key]

    fun setTf(key: String, tf: Tf) {
        places = places + (key to tf)
        cacheWrite("pos2_$key.txt", "${tf.zoom},${tf.fx},${tf.fy},${tf.rot}".encodeToByteArray())
    }
    private fun loadTf(key: String) {
        val t = cacheRead("pos2_$key.txt")?.decodeToString()?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: return
        if (t.size == 4) places = places + (key to Tf(t[0], t[1], t[2], t[3]))
    }
    private fun show(key: String, version: String, bytes: ByteArray): Boolean {
        val bmp = runCatching { bytes.decodeToImageBitmap() }.getOrNull() ?: return false
        images = images + (key to bmp); versions[key] = version; raw[key] = bytes
        if (!places.containsKey(key)) loadTf(key)
        return true
    }

    suspend fun sync(key: String, version: String?, fetch: suspend () -> ByteArray?) {
        if (version == null) { drop(key); return }
        if (versions[key] == version && images.containsKey(key)) return
        // already saved on this computer at this version: no need to ask the server again
        val saved = cacheRead("photo_$key.jpg")
        if (saved != null && cacheRead("photo_$key.v")?.decodeToString() == version && show(key, version, saved)) return
        val bytes = fetch() ?: return
        if (show(key, version, bytes)) { cacheWrite("photo_$key.jpg", bytes); cacheWrite("photo_$key.v", version.encodeToByteArray()) }
    }
    fun put(key: String, version: String, bytes: ByteArray) {
        if (show(key, version, bytes)) { cacheWrite("photo_$key.jpg", bytes); cacheWrite("photo_$key.v", version.encodeToByteArray()) }
    }
    fun drop(key: String) {
        images = images - key; versions.remove(key); raw.remove(key); places = places - key
        cacheWrite("photo_$key.jpg", null); cacheWrite("photo_$key.v", null); cacheWrite("pos2_$key.txt", null)
    }
}

val LocalPhotos = androidx.compose.runtime.staticCompositionLocalOf { Photos() }

val LocalUiFont = compositionLocalOf<FontFamily> { FontFamily.Default }

@Composable
fun uiFont(): FontFamily = FontFamily(
    Font(Res.font.studio_400, FontWeight.Normal),
    Font(Res.font.studio_500, FontWeight.Medium),
    Font(Res.font.studio_600, FontWeight.SemiBold),
    Font(Res.font.studio_700, FontWeight.Bold),
)

@Composable
fun UiTheme(content: @Composable () -> Unit) {
    val f = uiFont()
    val sys = androidx.compose.foundation.isSystemInDarkTheme()
    androidx.compose.runtime.SideEffect { Theming.systemDark = sys }
    CompositionLocalProvider(LocalUiFont provides f, content = content)
}

@Composable
fun T(
    text: String,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    color: Color = Pal.Ink,
    modifier: Modifier = Modifier,
    font: FontFamily? = null,
    align: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    spacing: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    BasicText(
        text,
        modifier,
        TextStyle(fontFamily = font ?: LocalUiFont.current, fontSize = size, fontWeight = weight, color = color, textAlign = align ?: TextAlign.Unspecified, letterSpacing = spacing, lineHeight = lineHeight),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// ── editions ───────────────────────────────────────────────────────────────────────────────

class Edition(
    val id: String, val word: String, val label: String,
    val from: Color, val to: Color, val fg: Color, val soft: Color, val art: DrawableResource,
)

val EDITIONS = listOf(
    Edition("bunny", "BUNNY", "BUNNY EDITION", Color(0xFFFF9DBB), Color(0xFFC2456A), Color.White, Color(0xFFF6C1CC), Res.drawable.art_bunny),
    Edition("panda", "PANDA", "PANDA EDITION", Color(0xFF161314), Color(0xFF4A4640), Color.White, Color(0xFFE5E1D9), Res.drawable.art_panda),
    Edition("royal", "ROYAL", "ROYAL EDITION", Color(0xFF2E1F5E), Color(0xFF7B5FD0), Color.White, Color(0xFFDACFF5), Res.drawable.art_royal),
    Edition("sprout", "SPROUT", "SPROUT EDITION", Color(0xFF2F6B33), Color(0xFF6BAF5B), Color.White, Color(0xFFCFE6C6), Res.drawable.art_sprout),
    Edition("beats", "BEATS", "BEATS EDITION", Color(0xFFFFE27A), Color(0xFFFFB938), Color(0xFF1D1D1F), Color(0xFFFFE27A), Res.drawable.art_beats),
    Edition("explorer", "EXPLORE", "EXPLORER EDITION", Color(0xFF1F3A5F), Color(0xFF3F74B4), Color.White, Color(0xFFCFDDEF), Res.drawable.art_explorer),
)

/** A Maya with no (or an unknown) edition wears Sprout, like the Android app. */
fun editionOf(id: String?): Edition = EDITIONS.firstOrNull { it.id.equals(id?.trim(), true) } ?: EDITIONS[3]

@Composable
fun Edition.displayFont(): FontFamily = when (id) {
    "bunny" -> FontFamily(Font(Res.font.edition_fredoka, FontWeight.Bold))
    "panda" -> FontFamily(Font(Res.font.edition_archivo, FontWeight.Bold))
    "royal" -> FontFamily(Font(Res.font.edition_playfair, FontWeight.Bold))
    "sprout" -> FontFamily(Font(Res.font.edition_fraunces, FontWeight.Bold))
    "beats" -> FontFamily(Font(Res.font.edition_anton, FontWeight.Normal))
    else -> FontFamily(Font(Res.font.edition_grotesk, FontWeight.Bold))
}

// ── icons (line, 24 grid) ───────────────────────────────────────────────────────────────────

object Ic {
    private fun line(name: String, d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(pathData = addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            .build()

    val Home = line("home", "M3 11l9-8 9 8v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z")
    val Heart = line("heart", "M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1-1.1a5.5 5.5 0 0 0-7.8 7.8l1 1.1L12 21l7.8-7.5 1-1.1a5.5 5.5 0 0 0 0-7.8z")
    val Bars = line("bars", "M5 21V10M12 21V3M19 21v-7")
    val Bell = line("bell", "M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9M13.7 21a2 2 0 0 1-3.4 0")
    val Gear = line("gear", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z")
    val Edit = line("edit", "M4 20h4L18.5 9.5a2.1 2.1 0 0 0-4-4L4 16v4zM13.5 6.5l4 4")
    val Bluetooth = line("bluetooth", "M7 7l10 10-5 5V2l5 5L7 17")
    val Wifi = line("wifi", "M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 20h.01")
    val Plus = line("plus", "M12 5v14M5 12h14")
    val Refresh = line("refresh", "M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5")
    val Bolt = line("bolt", "M13 2L3 14h8l-1 8 10-12h-8z")
    val Flame = line("flame", "M12 22c4 0 7-3 7-7 0-3-2-5-3-7-1 2-2 3-3 3 0-3-1-6-4-9 0 4-4 6-4 12 0 4 3 8 7 8z")
    val Download = line("download", "M12 3v12M7 10l5 5 5-5M4 21h16")
    val Camera = line("camera", "M9 3L7.2 5H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-3.2L15 3zM12 17a4 4 0 1 0 0-8 4 4 0 0 0 0 8")
    val Arrow = line("arrow", "M5 12h14M13 6l6 6-6 6")
    val Usb = line("usb", "M12 3v14M8 7l4-4 4 4M5 13a2 2 0 1 0 0 .01M19 11h-4l-3 4M12 21a2 2 0 1 0 0-.01")
    val Out = line("out", "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9")
    val Pin = line("pin", "M12 22s7-6.2 7-12a7 7 0 1 0-14 0c0 5.8 7 12 7 12M12 12.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5")
    val Play = line("play", "M7 4.5v15l12-7.5z")
    val Pause = line("pause", "M8 5v14M16 5v14")
    val Check = line("check", "M5 13l4 4L19 7")
}

@Composable
fun Icon(v: ImageVector, size: Dp = 18.dp, tint: Color = Pal.Ink, modifier: Modifier = Modifier) {
    Image(rememberVectorPainter(v), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

// ── building blocks ─────────────────────────────────────────────────────────────────────────

@Composable
fun Landscape(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier.background(Brush.verticalGradient(listOf(Pal.SkyTop, Pal.SkyLow))).drawBehind {
            drawCircle(Brush.radialGradient(listOf(Pal.Sand, Color.Transparent), Offset(size.width * .14f, size.height * 1.05f), size.width * .55f), size.width * .55f, Offset(size.width * .14f, size.height * 1.05f))
            drawCircle(Brush.radialGradient(listOf(Pal.Rock, Color.Transparent), Offset(size.width * .84f, size.height * 1.08f), size.width * .6f), size.width * .6f, Offset(size.width * .84f, size.height * 1.08f))
        },
        content = content,
    )
}

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = Pal.Card, pad: Dp = 22.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(30.dp)).background(color).padding(pad), content = content)
}

@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = true, icon: ImageVector? = null, enabled: Boolean = true) {
    val fg = if (dark) Pal.OnInk else Pal.Ink
    Row(
        modifier.clip(CircleShape).let { if (dark) it.background(Pal.Ink.copy(alpha = if (enabled) 1f else .35f)) else it.background(Pal.Card.copy(alpha = if (enabled) .85f else .4f)) }.let { if (!dark) it.border(1.5.dp, Pal.Ink.copy(alpha = .15f), CircleShape) else it }
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, 16.dp, fg)
        T(text, 13.5.sp, FontWeight.SemiBold, fg.copy(alpha = if (enabled) 1f else .6f))
    }
}

@Composable
fun Chip(text: String, on: Boolean = false, onClick: (() -> Unit)? = null, dark: Boolean = false, enabled: Boolean = true) {
    val bg = if (on) (if (dark) Pal.Lime else Pal.Ink) else if (dark) Color.White.copy(alpha = .11f) else Pal.Sunk
    val fg = if (on) (if (dark) Pal.OnLime else Pal.OnInk) else if (dark) Color.White else Pal.Ink
    Box(Modifier.graphicsLayer { alpha = if (enabled) 1f else .45f }.clip(CircleShape).background(bg).let { if (onClick != null && enabled) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 8.dp)) {
        T(text, 12.5.sp, FontWeight.SemiBold, fg)
    }
}

@Composable
fun StatusChip(online: Boolean) {
    val c = if (online) Color(0xFF128A4A) else Color(0xFFD71920)
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).border(1.dp, c.copy(alpha = .5f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c))
        T(if (online) "ONLINE" else "OFFLINE", 11.sp, FontWeight.Bold, c, spacing = 1.sp)
    }
}

@Composable
fun Badge(icon: ImageVector, dark: Boolean = false, size: Dp = 48.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(if (dark) Pal.Ink else Pal.Lime), contentAlignment = Alignment.Center) {
        Icon(icon, 22.dp, if (dark) Pal.OnInk else Pal.OnLime)
    }
}

@Composable
fun Avatar(e: Edition, size: Dp, photo: androidx.compose.ui.graphics.ImageBitmap? = null) {
    Box(Modifier.size(size).clip(CircleShape).background(e.soft), contentAlignment = Alignment.BottomCenter) {
        if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Image(painterResource(e.art), null, Modifier.size(size * 1.45f).offset(y = size * .32f), contentScale = ContentScale.Fit)
    }
}

/** A Maya's own picture when it has one, else its edition's art. */
@Composable
fun DeviceAvatar(d: DeviceDto, size: Dp) = Avatar(editionOf(d.edition), size, LocalPhotos.current.of("dev:${d.id}"))

/** One Maya as a pill: its picture and name; the chosen one is filled black. */
@Composable
fun MayaPill(d: DeviceDto, chosen: Boolean, onClick: () -> Unit) {
    val e = editionOf(d.edition)
    Row(
        Modifier.clip(CircleShape).background(if (chosen) Pal.Ink else Pal.Card).let { if (!chosen) it.border(1.dp, Pal.Line, CircleShape) else it }
            .clickable(onClick = onClick).padding(start = 5.dp, end = 18.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DeviceAvatar(d, 38.dp)
        T(d.name.ifBlank { "Maya" }, 14.sp, FontWeight.Bold, if (chosen) Pal.OnInk else Pal.Ink, maxLines = 1)
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (d.isOnline) Pal.Good else Pal.Bad))
    }
}

@Composable
fun AddPill(label: String = "Add", onClick: () -> Unit = {}) {
    Row(
        Modifier.height(48.dp).clip(CircleShape).border(1.5.dp, Pal.Ink.copy(alpha = .18f), CircleShape).clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { Icon(Ic.Plus, 16.dp); T(label, 14.sp, FontWeight.Bold) }
}

/** The Cinematic banner: the edition's own colours, its word up the right edge, Maya cut off at the bottom. */
@Composable
fun Banner(d: DeviceDto, focusToday: Int, mood: String, height: Dp, onNext: (() -> Unit)?, onPhoto: (() -> Unit)? = null, modifier: Modifier = Modifier, onRename: (() -> Unit)? = null) {
    val e = editionOf(d.edition)
    val font = e.displayFont()
    val photoStore = LocalPhotos.current
    val photo = photoStore.of("dev:${d.id}")
    val fg = if (photo != null) Color.White else e.fg
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(30.dp)).background(Brush.horizontalGradient(listOf(e.from, e.to))).onSizeChanged { if (it.height > 0) photoStore.bannerAspect = it.width.toFloat() / it.height }) {
        if (photo != null) {
            // the Maya's own picture fills the whole card, with a soft shade so the writing stays readable
            PositionedPhoto(photo, photoStore.tfOf("dev:${d.id}"), Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .55f), Color.Transparent))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .45f)))))
        } else {
            Box(Modifier.align(Alignment.CenterEnd).size(width = 60.dp, height = height), contentAlignment = Alignment.Center) {
                T(e.word, (height.value * .3f).sp, FontWeight.Bold, e.fg.copy(alpha = .13f), font = font, maxLines = 1, spacing = 4.sp,
                    modifier = Modifier.graphicsLayer { rotationZ = 90f; clip = false }.offset(x = 0.dp))
            }
            Image(painterResource(e.art), null, Modifier.align(Alignment.BottomEnd).padding(end = 6.dp).height(height * 1.12f).offset(y = height * .1f), contentScale = ContentScale.Fit, alignment = Alignment.BottomEnd)
        }
        Column(Modifier.align(Alignment.TopStart).padding(start = 26.dp, top = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(e.label, 10.sp, FontWeight.Bold, fg.copy(alpha = .8f), spacing = 2.sp)
            T(d.name.ifBlank { "MAYA" }, (height.value * .22f).sp, FontWeight.Bold, fg, font = font, maxLines = 1)
            StatusChip(d.isOnline)
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column { T(mins(focusToday), 20.sp, FontWeight.Bold, fg); T("Focus today", 11.5.sp, color = fg.copy(alpha = .75f)) }
            Column { T(mood, 20.sp, FontWeight.Bold, fg); T("Mood", 11.5.sp, color = fg.copy(alpha = .75f)) }
        }
        if (onRename != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 64.dp).size(40.dp).clip(CircleShape).background(Color.White).clickable(onClick = onRename), contentAlignment = Alignment.Center) { Icon(Ic.Edit, 18.dp, Color(0xFF0E0F10)) }
        Box(Modifier.align(Alignment.TopEnd).padding(16.dp).size(40.dp).clip(CircleShape).background(Color.White).let { if (onPhoto != null) it.clickable(onClick = onPhoto) else it }, contentAlignment = Alignment.Center) { Icon(Ic.Camera, 18.dp, Color(0xFF0E0F10)) }
        if (onNext != null) Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).size(46.dp).clip(CircleShape).background(fg).clickable(onClick = onNext), contentAlignment = Alignment.Center,
        ) { Icon(Ic.Arrow, 22.dp, e.from) }
    }
}

fun mins(m: Int) = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"

/** Ring for "focus today": lime for today, teal inside for the week. */
@Composable
fun Gauge(fraction: Float, week: Float, size: Dp, label: String, sub: String) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 14.dp.toPx()
            val inset = w / 2 + 2
            val arc = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(Color.White.copy(alpha = .12f), 135f, 270f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(Pal.Lime, 135f, 270f * fraction.coerceIn(0.001f, 1f), false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            val i2 = inset + 20.dp.toPx()
            val arc2 = Size(this.size.width - i2 * 2, this.size.height - i2 * 2)
            drawArc(Pal.Teal, 135f, 270f * week.coerceIn(0.001f, 1f), false, Offset(i2, i2), arc2, style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(label, (size.value * .24f).sp, FontWeight.Bold, Color.White)
            T(sub, 12.sp, color = Color.White.copy(alpha = .6f))
        }
    }
}

@Composable
fun BarChart(values: List<Int>, height: Dp, labels: List<String>) {
    val top = max(1, values.maxOrNull() ?: 1)
    Row(Modifier.fillMaxWidth().height(height + 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().height((height * (v.toFloat() / top)).coerceAtLeast(6.dp)).clip(RoundedCornerShape(9.dp)).background(if (i == values.lastIndex) Pal.Lime else Color.White.copy(alpha = .2f)))
                }
                T(labels.getOrElse(i) { "" }, 11.sp, color = Color.White.copy(alpha = .55f), modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
fun noRipple() = remember { MutableInteractionSource() }

// ── loading skeletons ───────────────────────────────────────────────────────────────────────

/** A soft light sweeping across a grey block, for anything still loading. */
@Composable
fun Modifier.shimmer(): Modifier {
    val t = androidx.compose.animation.core.rememberInfiniteTransition()
    val x by t.animateFloat(-1f, 2f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1300, easing = androidx.compose.animation.core.LinearEasing)))
    return this.drawBehind {
        drawRect(Color(0xFFE6E8E4))
        val w = size.width
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .65f), Color.Transparent), startX = w * x, endX = w * (x + .6f)))
    }
}

@Composable
fun Skel(modifier: Modifier = Modifier, radius: Dp = 18.dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).shimmer())
}

/** Maya's mark for this app: a round "m" in lime on ink, so it is Maya but not the Studio badge. */
val MayaMark: ImageVector = ImageVector.Builder("maya-mark", 48.dp, 48.dp, 48f, 48f)
    .addPath(pathData = addPathNodes("M14 2h20a12 12 0 0 1 12 12v20a12 12 0 0 1-12 12H14A12 12 0 0 1 2 34V14A12 12 0 0 1 14 2z"), fill = SolidColor(Color(0xFF0E0F10)))
    .addPath(pathData = addPathNodes("M13 35V21a5.5 5.5 0 0 1 11 0v14M24 21a5.5 5.5 0 0 1 11 0v14"), fill = null, stroke = SolidColor(Color(0xFFD9F26B)), strokeLineWidth = 4.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    .build()

@Composable
fun MayaLogo(size: Dp = 38.dp) { Image(rememberVectorPainter(MayaMark), "Maya", Modifier.size(size)) }
