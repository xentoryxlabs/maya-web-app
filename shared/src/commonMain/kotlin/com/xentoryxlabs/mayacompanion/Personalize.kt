package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GfxCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

// ───────────────────────────── Moods ─────────────────────────────

class Mood(val key: String, val label: String, val accent: Color)

val CARD_MOODS = listOf(
    Mood("HAPPY", "Happy", Color(0xFFFBBF24)), Mood("LOVE", "Love", Color(0xFFF43F5E)), Mood("SLEEPY", "Sleepy", Color(0xFF8B5CF6)), Mood("PLAYFUL", "Playful", Color(0xFF22C55E)),
    Mood("WELLNESS", "Calm", Color(0xFF22D3EE)), Mood("SAD", "Sad", Color(0xFF448AFF)), Mood("ANNOYED", "Annoyed", Color(0xFFFF9100)), Mood("ANGRY", "Angry", Color(0xFFEF4444)),
)
fun moodOf(key: String?) = CARD_MOODS.firstOrNull { it.key.equals(key, true) }

// ───────────────────── Text to Maya's 1-bit card picture ─────────────────────

const val CARD_W = 188
const val CARD_H = 120
private const val WRAP = 172
/** Maya's dialogue card shows only the middle 44 rows of the picture. */
const val CARD_VISIBLE = 44

class CardImage(val base64: String, val textHeight: Int) { val fits: Boolean get() = textHeight <= CARD_VISIBLE }

/** A text measurer that works in real pixels (so "22.sp" is 22 pixels, like the phone app's renderer). */
@Composable
fun rememberPixelMeasurer(): TextMeasurer {
    val resolver = LocalFontFamilyResolver.current
    return remember(resolver) { TextMeasurer(resolver, Density(1f), LayoutDirection.Ltr) }
}

/**
 * Draws [text] centred in white on black (largest size from 22 down to 16 that fits the 44-row window), then packs it the way
 * Maya's firmware expects: an 8-byte two-colour palette followed by 1 bit per pixel, rows padded to whole bytes, top bit first.
 */
@OptIn(ExperimentalEncodingApi::class)
fun renderDialogueCard(text: String, measurer: TextMeasurer): CardImage {
    fun layout(size: Int) = measurer.measure(
        text, TextStyle(fontSize = size.sp, color = Color.White, textAlign = TextAlign.Center), constraints = Constraints(minWidth = WRAP, maxWidth = WRAP),
    )
    var chosen = layout(16)
    for (s in 22 downTo 16) { val l = layout(s); if (l.size.height <= CARD_VISIBLE) { chosen = l; break } }
    val img = ImageBitmap(CARD_W, CARD_H)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, GfxCanvas(img), Size(CARD_W.toFloat(), CARD_H.toFloat())) {
        drawRect(Color.Black)
        drawText(chosen, topLeft = Offset((CARD_W - WRAP) / 2f, ((CARD_H - chosen.size.height) / 2).coerceAtLeast(0).toFloat()))
    }
    val px = IntArray(CARD_W * CARD_H)
    img.readPixels(px)
    val perRow = (CARD_W + 7) / 8
    val bits = ByteArray(perRow * CARD_H)
    for (y in 0 until CARD_H) for (x in 0 until CARD_W) if (((px[y * CARD_W + x] shr 16) and 255) > 127) {
        val i = y * perRow + x / 8
        bits[i] = (bits[i].toInt() or (1 shl (7 - x % 8))).toByte()
    }
    val palette = byteArrayOf(0, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
    return CardImage(Base64.encode(palette + bits), chosen.size.height)
}

/** Maya's screen as she will draw it: the saved 1-bit card, white on black. */
@OptIn(ExperimentalEncodingApi::class)
@Composable
fun CardPreview(data: String?, accent: Color, modifier: Modifier = Modifier) {
    val bytes = remember(data) { data?.let { runCatching { Base64.decode(it) }.getOrNull() } }
    Box(modifier.aspectRatio(CARD_W.toFloat() / CARD_H).clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(CARD_W.toFloat() / CARD_H)) {
            val perRow = (CARD_W + 7) / 8
            val off = if (bytes != null && bytes.size == perRow * CARD_H + 8) 8 else 0
            if (bytes == null || bytes.size < off + perRow * CARD_H) return@Canvas
            val k = size.width / CARD_W
            for (y in 0 until CARD_H) {
                var x = 0
                while (x < CARD_W) {
                    if ((bytes[off + y * perRow + x / 8].toInt() shr (7 - x % 8)) and 1 == 1) {
                        var e = x + 1
                        while (e < CARD_W && (bytes[off + y * perRow + e / 8].toInt() shr (7 - e % 8)) and 1 == 1) e++
                        drawRect(Color.White, Offset(x * k, y * k), Size((e - x) * k, k + .6f))
                        x = e
                    } else x++
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(CircleShape).background(accent).padding(horizontal = 8.dp, vertical = 1.dp)) { }
    }
}

// ───────────────────────────── Screen ─────────────────────────────

private class Editor(val id: String?, mood: String, text: String) {
    var mood by mutableStateOf(mood)
    var text by mutableStateOf(text)
    var image by mutableStateOf<CardImage?>(null)
    var busy by mutableStateOf(false)
}

/** Personalize MAYA: her default mood and the lines she says for each mood (owner only), like the phone app. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PersonalizeCard(model: Model, deviceId: String) {
    val scope = rememberCoroutineScope()
    val measurer = rememberPixelMeasurer()
    val d = model.devices.firstOrNull { it.id == deviceId }
    var info by remember { mutableStateOf<PersonalizationDto?>(null) }
    val cards = remember { mutableStateListOf<OwnerCardDto>() }
    var defaultMood by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<Editor?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }

    LaunchedEffect(deviceId) {
        when (val r = model.api.personalization(deviceId)) {
            is Outcome.Ok -> { info = r.value; cards.clear(); cards.addAll(r.value.cards); defaultMood = r.value.defaultMood }
            is Outcome.Fail -> note = r.message
        }
    }
    val e = editor
    if (e != null) LaunchedEffect(e.text) {
        delay(150)
        val t = e.text.trim()
        e.image = if (t.isEmpty()) null else renderDialogueCard(t, measurer)
    }

    val max = info?.maxCardsPerCategory ?: 6
    val maxText = info?.maxTextLength ?: 160
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(.94f).heightIn(max = 700.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("Personalize ${d?.name?.ifBlank { "Maya" } ?: "Maya"}", 20.sp, FontWeight.Bold)
        if (info == null) { T(note ?: "Loading…", 13.sp, color = if (note != null) Pal.Bad else Pal.Dim) }
        else if (info?.permissionLevel != "OWNER") T("Only the owner of this Maya can personalize her.", 13.sp, color = Pal.Dim)
        else if (e != null) {
            // ── editor ──
            T(if (e.id == null) "New line" else "Edit line", 15.sp, FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CARD_MOODS.forEach { m -> Chip(m.label, e.mood == m.key, onClick = { e.mood = m.key }) }
            }
            Field("What should Maya say?", e.text, { e.text = it.take(maxText) })
            val img = e.image
            CardPreview(img?.base64, moodOf(e.mood)?.accent ?: Color.Gray, Modifier.fillMaxWidth(.7f).align(Alignment.CenterHorizontally))
            T("${e.text.length}/$maxText", 11.5.sp, color = Pal.Dim)
            if (img != null && !img.fits) T("Too long for Maya's little screen. Shorten it.", 13.sp, color = Pal.Bad)
            else T("Only the middle strip of the picture shows on her screen, so keep it short.", 12.sp, color = Pal.Dim)
            if (!CARD_MOODS.first().label.isEmpty() && e.text.any { it.code > 127 } && model.web) T("Browsers may not draw non-English letters here; use the desktop or phone app for those.", 12.sp, color = Pal.Dim)
            note?.let { T(it, 13.sp, color = Pal.Bad) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Show on Maya now", {
                    val im = img ?: return@Btn; busy = true; note = null
                    scope.launch { when (val r = model.api.tryCard(deviceId, e.mood, im.base64)) { is Outcome.Ok -> note = null; is Outcome.Fail -> note = r.message }; delay(1200); busy = false }
                }, dark = false, enabled = !busy && img != null && img.fits && d?.isOnline == true)
                Btn(if (busy) "Saving…" else "Save", {
                    val im = img ?: return@Btn; busy = true; note = null
                    scope.launch {
                        val r = if (e.id == null) model.api.createCard(deviceId, e.mood, e.text.trim(), im.base64) else model.api.updateCard(deviceId, e.id, e.mood, e.text.trim(), im.base64)
                        when (r) {
                            is Outcome.Ok -> { val c = r.value; val at = cards.indexOfFirst { it.id == c.id }; if (at >= 0) cards[at] = c else cards.add(c); dirty = true; editor = null; note = "Saved. Press Send to Maya to put it on her." }
                            is Outcome.Fail -> note = r.message
                        }
                        busy = false
                    }
                }, enabled = !busy && img != null && img.fits && e.text.isNotBlank())
                Btn("Cancel", { editor = null; note = null }, dark = false)
            }
        } else {
            // ── default mood ──
            T("Her usual mood", 15.sp, FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CARD_MOODS.forEach { m ->
                    Chip(m.label, defaultMood.equals(m.key, true), enabled = !busy, onClick = {
                        busy = true; note = null
                        scope.launch {
                            when (val r = model.api.setDefaultMood(deviceId, m.key)) {
                                is Outcome.Ok -> { defaultMood = m.key; note = if (r.value.delivered) "${m.label} is her usual mood now." else "Saved. Maya is offline, she will get it when she is back." }
                                is Outcome.Fail -> note = r.message
                            }
                            busy = false
                        }
                    })
                }
            }
            // ── lines ──
            T("What she says", 15.sp, FontWeight.Bold)
            T("Up to $max lines for each mood. She picks one when she feels that way.", 12.5.sp, color = Pal.Dim)
            CARD_MOODS.forEach { m ->
                val mine = cards.filter { it.category.equals(m.key, true) }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(m.accent))
                    T("${m.label}  ${mine.size}/$max", 13.5.sp, FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Chip("Add", enabled = mine.size < max && !busy, onClick = { note = null; editor = Editor(null, m.key, "") })
                }
                mine.forEach { c ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Sunk).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CardPreview(c.imageData, m.accent, Modifier.size(width = 94.dp, height = 60.dp))
                        T(c.text, 13.sp, modifier = Modifier.weight(1f), maxLines = 3)
                        if (c.canEdit) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("Edit", enabled = !busy, onClick = { note = null; editor = Editor(c.id, c.category.uppercase(), c.text) })
                            Chip("Delete", enabled = !busy, onClick = {
                                busy = true; note = null
                                scope.launch { when (val r = model.api.deleteCard(deviceId, c.id)) { is Outcome.Ok -> { cards.removeAll { it.id == c.id }; dirty = true; note = "Deleted. Press Send to Maya to update her." }; is Outcome.Fail -> note = r.message }; busy = false }
                            })
                        }
                    }
                }
            }
            note?.let { T(it, 13.sp, color = if (it.startsWith("Could") || it.startsWith("Maya is offline,") || it.startsWith("Only") || it.startsWith("That")) Pal.Bad else Pal.Dim) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (busy) "Working…" else if (dirty) "Send to Maya  •" else "Send to Maya", {
                    busy = true; note = null
                    scope.launch {
                        var sent = 0; var failed: String? = null
                        for (m in CARD_MOODS) { when (val r = model.api.syncCards(deviceId, m.key)) { is Outcome.Ok -> sent += r.value.sent; is Outcome.Fail -> { failed = r.message; break } } }
                        if (failed == null) { dirty = false; note = if (sent > 0) "Sent $sent line${if (sent == 1) "" else "s"} to Maya." else "Maya already has everything." } else note = failed
                        busy = false
                    }
                }, enabled = !busy && d?.isOnline == true)
                Btn("Close", { model.overlay = null }, dark = false)
            }
            if (d?.isOnline != true) T("Maya is offline, so she can't take new lines right now.", 12.sp, color = Pal.Dim)
        }
        if (e == null && info?.permissionLevel != "OWNER") Btn("Close", { model.overlay = null }, dark = false)
    }
}
