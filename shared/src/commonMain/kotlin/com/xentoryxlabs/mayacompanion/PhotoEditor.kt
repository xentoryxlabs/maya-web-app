package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.max
import androidx.compose.ui.draw.clipToBounds
import kotlin.math.roundToInt
import androidx.compose.runtime.LaunchedEffect

/** The picture menu, the editor and the full-screen viewer, laid over everything. */
@Composable
fun PhotoOverlays(model: Model, o: Overlay) {
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .72f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { }, contentAlignment = Alignment.Center) {
        when (o) {
            is Overlay.Menu -> Column(Modifier.widthIn(max = 380.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("Maya's picture", 18.sp, FontWeight.Bold)
                Btn("Change picture", { scope.launch { model.chooseDevicePhoto(o.deviceId) } }, Modifier.fillMaxWidth(), icon = Ic.Camera)
                Btn("Fix position", { model.adjustDevicePhoto(o.deviceId) }, Modifier.fillMaxWidth(), dark = false)
                Btn("View full image", { model.viewDevicePhoto(o.deviceId) }, Modifier.fillMaxWidth(), dark = false)
                Btn("Close", { model.overlay = null }, Modifier.fillMaxWidth(), dark = false)
            }
            is Overlay.Edit -> PhotoEditor(o.source, aspect = model.photos.bannerAspect.coerceIn(1f, 4f), outW = 1600, onCancel = { model.overlay = null }, initial = o.init, onSave = { _, tf -> scope.launch { model.saveEditedDevicePhoto(o.deviceId, o.source, tf, o.isNew) } })
            is Overlay.EditProfile -> PhotoEditor(o.source, aspect = 1f, circle = true, outW = 800, onCancel = { model.overlay = null }, initial = o.init, onSave = { jpeg, tf -> scope.launch { model.saveEditedProfilePhoto(jpeg, o.source, tf) } })
            is Overlay.View -> PhotoViewer(model.photos.of("dev:${o.deviceId}"), onClose = { model.overlay = null })
        }
    }
}

/**
 * Drag to move, scroll or pinch to zoom, two fingers or the buttons to turn. What is inside the frame is exactly
 * what the Maya card shows, and what gets uploaded.
 */
@Composable
fun PhotoEditor(source: ByteArray, aspect: Float, onCancel: () -> Unit, onSave: (ByteArray, Tf) -> Unit, circle: Boolean = false, outW: Int = 1200, initial: Tf? = null) {
    val bmp = remember(source) { runCatching { source.decodeToImageBitmap() }.getOrNull() }
    if (bmp == null) { Column(Modifier.clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp)) { T("This picture can't be opened.", 14.sp); Btn("Close", onCancel, dark = false) }; return }
    var zoom by remember { mutableStateOf(initial?.zoom ?: 1f) }
    var rot by remember { mutableStateOf(initial?.rot ?: 0f) }
    var fx by remember { mutableStateOf(initial?.fx ?: 0f) }
    var fy by remember { mutableStateOf(initial?.fy ?: 0f) }
    var busy by remember { mutableStateOf(false) }
    // The picture may be moved only as far as it still covers the whole frame, so no empty strip is ever saved.
    val turned = (((rot / 90f).roundToInt() % 2) + 2) % 2 == 1
    val iw = (if (turned) bmp.height else bmp.width).toFloat()
    val ih = (if (turned) bmp.width else bmp.height).toFloat()
    fun settle() {
        zoom = zoom.coerceIn(1f, 8f)
        val cover = max(aspect / iw, 1f / ih) * zoom
        val mx = ((iw * cover - aspect) / 2f / aspect).coerceAtLeast(0f)
        val my = ((ih * cover - 1f) / 2f).coerceAtLeast(0f)
        fx = fx.coerceIn(-mx, mx); fy = fy.coerceIn(-my, my)
    }
    LaunchedEffect(Unit) { settle() }
    fun reset() { zoom = 1f; rot = 0f; fx = 0f; fy = 0f }

    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(.92f).clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            T("Fix position", 18.sp, FontWeight.Bold)
            T("Drag to move · scroll to zoom · use the buttons to turn. This is what the Maya card will show.", 12.5.sp, color = Pal.Dim)
        }
        Box(
            (if (circle) Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(aspect).clip(CircleShape) else Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(22.dp))).background(Color(0xFF111111))
                .panZoom(turned) { d, size, z ->
                    if (d != Offset.Zero) { fx += d.x / size.width; fy += d.y / size.height }
                    if (z != 1f) zoom = zoom * z
                    settle()
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height
                val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
                val s = max(w / iw, h / ih) * zoom
                withTransform({
                    translate(w / 2f + fx * w, h / 2f + fy * h)
                    rotate(rot, Offset.Zero)
                    scale(s, s, Offset.Zero)
                }) { drawImage(bmp, topLeft = Offset(-bw / 2f, -bh / 2f)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("−", onClick = { zoom /= 1.15f; settle() })
            Chip("+", onClick = { zoom *= 1.15f; settle() })
            Chip("↺ Turn left", onClick = { rot -= 90f; fx = 0f; fy = 0f; settle() })
            Chip("↻ Turn right", onClick = { rot += 90f; fx = 0f; fy = 0f; settle() })
            Chip("Reset", onClick = ::reset)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn(if (busy) "Saving…" else "Save", {
                busy = true
                val jpeg = renderCrop(source, aspect, zoom, fx, fy, rot, outW)
                if (jpeg != null) onSave(jpeg, Tf(zoom, fx, fy, rot)) else busy = false
            }, enabled = !busy)
            Btn("Cancel", onCancel, dark = false, enabled = !busy)
        }
    }
}

/** The picture large, uncut: scroll or pinch to zoom, drag to move, press the picture or ✕ to close. */
@Composable
fun PhotoViewer(bmp: androidx.compose.ui.graphics.ImageBitmap?, onClose: () -> Unit) {
    var zoom by remember { mutableStateOf(1f) }
    var rot by remember { mutableStateOf(0f) }
    var ox by remember { mutableStateOf(0f) }
    var oy by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
        if (bmp != null) Image(
            bmp, null,
            Modifier.fillMaxSize().padding(24.dp)
                .panZoom(null) { d, _, z -> ox += d.x; oy += d.y; if (z != 1f) zoom = (zoom * z).coerceIn(.5f, 8f) }
                .graphicsLayer { scaleX = zoom; scaleY = zoom; rotationZ = rot; translationX = ox; translationY = oy },
            contentScale = ContentScale.Fit,
        )
        Row(Modifier.align(Alignment.TopEnd).padding(20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("↺", onClick = { rot -= 90f }); Chip("↻", onClick = { rot += 90f })
            Chip("Reset", onClick = { zoom = 1f; rot = 0f; ox = 0f; oy = 0f })
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White).clickable(onClick = onClose), contentAlignment = Alignment.Center) { T("✕", 15.sp, FontWeight.Bold, Color.Black) }
        }
    }
}

/** Drag with the mouse or one finger to move, scroll the wheel to zoom. [onChange] gets the move in pixels, the frame size and a zoom factor. */
private fun Modifier.panZoom(key: Any?, onChange: (Offset, androidx.compose.ui.unit.IntSize, Float) -> Unit): Modifier = pointerInput(key) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent()
            val c = ev.changes.firstOrNull() ?: continue
            when (ev.type) {
                PointerEventType.Scroll -> { onChange(Offset.Zero, size, 1f - c.scrollDelta.y * .08f); ev.changes.forEach { it.consume() } }
                PointerEventType.Move -> if (c.pressed) {
                    val d = c.positionChange()
                    if (d != Offset.Zero) { onChange(d, size, 1f); c.consume() }
                }
            }
        }
    }
}

/** Draws a picture inside its frame the way the editor showed it: [tf] null = the picture just covering the frame, centred. */
@Composable
fun PositionedPhoto(image: androidx.compose.ui.graphics.ImageBitmap, tf: Tf?, modifier: Modifier = Modifier) {
    Canvas(modifier.androidx_clip()) {
        val zoom = tf?.zoom ?: 1f; val rot = tf?.rot ?: 0f
        val turned = (((rot / 90f).roundToInt() % 2) + 2) % 2 == 1
        val bw = image.width.toFloat(); val bh = image.height.toFloat()
        val iw = if (turned) bh else bw; val ih = if (turned) bw else bh
        val s = max(size.width / iw, size.height / ih) * zoom
        withTransform({
            translate(size.width / 2f + (tf?.fx ?: 0f) * size.width, size.height / 2f + (tf?.fy ?: 0f) * size.height)
            rotate(rot, Offset.Zero)
            scale(s, s, Offset.Zero)
        }) { drawImage(image, topLeft = Offset(-bw / 2f, -bh / 2f)) }
    }
}
private fun Modifier.androidx_clip(): Modifier = this.clipToBounds()
