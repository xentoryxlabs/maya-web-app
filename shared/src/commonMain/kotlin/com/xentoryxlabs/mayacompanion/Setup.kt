package com.xentoryxlabs.mayacompanion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Adding a Maya and changing her Wi-Fi: through the server when she is online, over Bluetooth when she is not (or is new). */
class SetupFlow(private val m: Model) {
    var step by mutableStateOf("intro") // intro, searching, code, wifi, sending, claiming, done, error
    var note by mutableStateOf<String?>(null)
    var sas by mutableStateOf("")
    var deviceId by mutableStateOf("")
    var owned by mutableStateOf(false)
    var networks by mutableStateOf<List<WifiNet>>(emptyList())
    var existingId: String? = null
    private var ble: MayaBle? = null
    private var claimCode = ""

    // through the server
    var serverNote by mutableStateOf<String?>(null)
    var serverBusy by mutableStateOf(false)

    fun reset(existing: String?) {
        close(); step = "intro"; note = null; sas = ""; deviceId = ""; networks = emptyList(); owned = false; existingId = existing
        serverNote = null; serverBusy = false
    }
    fun close() { ble?.close(); ble = null }
    private fun fail(msg: String?) { close(); step = "error"; note = msg ?: "Something went wrong. Try again." }

    var found by mutableStateOf<List<NearbyMaya>>(emptyList())

    /** Looks for Mayas nearby and shows them to pick from; in a browser its own chooser does that, so go straight on. */
    suspend fun find() {
        val b = platformBle() ?: return
        ble = b; step = "searching"; note = null
        val list = try { b.nearby() } catch (e: Exception) { if (e is CancellationException) throw e; fail(e.message); return }
        if (list == null) { link(null); return }
        if (list.isEmpty()) { fail("No Maya found nearby. Switch Maya on, open her Setup screen, keep her close to this computer and try again."); return }
        found = list; step = "pick"
    }

    suspend fun link(pick: String?) {
        val b = ble ?: platformBle()?.also { ble = it } ?: return
        step = "linking"; note = null
        try {
            val hello = b.start(pick)
            deviceId = hello.deviceId
            val want = existingId
            if (want != null && !hello.deviceId.equals(want, true)) throw BleException("That is a different Maya (${hello.deviceId}). Choose the one you want to change.")
            owned = m.devices.any { it.id.equals(hello.deviceId, true) }
            sas = hello.sas; step = "code"
            val approval = hello.approval
            if (owned && approval != null) {
                when (val r = m.api.bleApproval(hello.deviceId, approval)) {
                    is Outcome.Ok -> b.ownerProof(r.value.ownerProof)
                    is Outcome.Fail -> note = "The server could not vouch for you, so press T1 on Maya instead."
                }
            }
            claimCode = b.awaitConfirm()
            networks = b.networks().sortedByDescending { it.rssi }
            step = "wifi"; note = null
        } catch (e: Exception) { if (e is CancellationException) throw e; fail(e.message) }
    }

    suspend fun send(ssid: String, password: String, name: String) {
        val b = ble ?: return
        step = "sending"; note = null
        try {
            when (b.sendWifi(ssid, password, name)) {
                WifiResult.Wrong -> { step = "wifi"; note = "Wrong Wi-Fi password. Check it and send again." }
                WifiResult.Failed -> { step = "wifi"; note = "Maya couldn't join this Wi-Fi. It must be 2.4 GHz and in range." }
                WifiResult.Ok -> {
                    b.close(); ble = null
                    if (owned) { m.load(); step = "done"; note = "Maya joined the new Wi-Fi." } else claim(name)
                }
            }
        } catch (e: Exception) { if (e is CancellationException) throw e; fail(e.message) }
    }

    // Maya registers her claim code only once she is online, so an early claim is refused: keep trying for about 3 minutes.
    private suspend fun claim(name: String) {
        step = "claiming"
        repeat(60) {
            val status = m.api.claim(deviceId, claimCode, name)
            if (status in 200..299) { finish(); return }
            if (status == 409) { fail("This Maya already belongs to another account."); return }
            m.load()
            if (m.devices.any { it.id.equals(deviceId, true) && it.isOnline }) { finish(); return }
            delay(3000)
        }
        fail("Maya joined your Wi-Fi, but she could not be linked to your account yet. Wait a minute and use Check for new Maya.")
    }
    private suspend fun finish() {
        m.load()
        m.devices.firstOrNull { it.id.equals(deviceId, true) }?.let { m.selectedId = it.id }
        step = "done"; note = "Maya is on your list."
    }

    /** Online Maya: the server passes the new Wi-Fi to her. */
    suspend fun serverWifi(id: String, ssid: String, password: String) {
        serverBusy = true; serverNote = "Sending to Maya…"
        try {
            val sent = m.api.sendWifi(id, ssid, password)
            if (sent is Outcome.Fail) { serverNote = sent.message; return }
            val req = (sent as Outcome.Ok).value.requestId
            var sawTrying = false
            for (i in 1..60) {
                delay(2000)
                val st = (m.api.wifiState(id, req) as? Outcome.Ok)?.value?.state
                when {
                    st == "OK" -> { serverNote = "Maya joined the new Wi-Fi."; m.load(); return }
                    st == "WRONG_PASSWORD" -> { serverNote = "Wrong Wi-Fi password. Check it and try again."; return }
                    st == "FAILED" -> { serverNote = "Maya couldn't join this Wi-Fi. It must be 2.4 GHz and in range."; return }
                    st == "TRYING" -> { sawTrying = true; serverNote = "Maya is joining the Wi-Fi…" }
                    !sawTrying && i >= 5 -> { serverNote = "Maya did not react. Use Bluetooth below to change her Wi-Fi."; return }
                }
            }
            serverNote = "No answer from Maya yet. Check her screen."
        } catch (e: Exception) { if (e is CancellationException) throw e; serverNote = "Something went wrong. Try again." }
        finally { serverBusy = false }
    }
}

/** Rings spreading out from a Bluetooth badge while the app is working with Maya. */
@Composable
private fun Radar(icon: ImageVector = Ic.Bluetooth) {
    val t = rememberInfiniteTransition(label = "radar")
    val ph by t.animateFloat(initialValue = 0f, targetValue = 1f, animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "ph")
    Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(140.dp)) {
            for (i in 0..2) {
                val p = (ph + i / 3f) % 1f
                drawCircle(Pal.Ink.copy(alpha = (1f - p) * .30f), radius = size.minDimension / 2 * (.38f + .62f * p), style = Stroke(2.dp.toPx()))
            }
        }
        Badge(icon, dark = true, size = 56.dp)
    }
}

private fun signalWord(rssi: Int) = when { rssi >= -60 -> "Strong signal"; rssi >= -80 -> "Good signal"; else -> "Weak signal, bring Maya closer" }

private val cardMod = Modifier.widthIn(max = 520.dp).fillMaxWidth(.92f)

@Composable
internal fun CardShell(content: @Composable () -> Unit) {
    Column(cardMod.clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** Add a new Maya ([existing] null) or change an owned Maya's Wi-Fi over Bluetooth. */
@Composable
fun SetupCard(model: Model, scope: CoroutineScope, existing: String?, embedded: Boolean = false) {
    val f = model.setup
    LaunchedEffect(existing) { f.reset(existing) }
    DisposableEffect(Unit) { onDispose { f.close() } }
    val ble = remember { platformBle() }
    val body: @Composable () -> Unit = {
        T(if (existing == null) "Add a Maya" else "Change Wi-Fi over Bluetooth", 20.sp, FontWeight.Bold)
        if (ble == null) {
            if (model.web) T("This browser can't use Bluetooth, so a new Maya or her Wi-Fi can't be set up here. Open this page in Chrome or Edge (on https), or use the Maya phone app.", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
            else {
                T("Bluetooth is not available here. Open Maya in your browser (Chrome or Edge) and set her up there, or use the phone app.", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
                Btn("Open app.themaya.site", { openUrl("https://app.themaya.site") })
            }
        } else when (f.step) {
            "intro" -> {
                T("Switch Maya on and open her Setup screen, then keep her close to this computer. " + (if (model.web) "Your browser will ask which Bluetooth device to use." else "This app finds Maya over Bluetooth by itself.") + "", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
                Btn("Find my Maya", { scope.launch { f.find() } }, icon = Ic.Bluetooth)
            }
            "searching" -> { Radar(); T("Looking for Maya nearby…", 14.sp, FontWeight.SemiBold); T("Keep her on her Setup screen, close to this computer.", 13.sp, color = Pal.Dim) }
            "pick" -> {
                T("Choose your Maya", 14.sp, FontWeight.SemiBold)
                f.found.forEach { m ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Ink.copy(alpha = .06f)).clickable { scope.launch { f.link(m.id) } }.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Badge(Ic.Bluetooth, dark = true, size = 40.dp)
                        Column(Modifier.weight(1f)) { T(m.label, 15.sp, FontWeight.SemiBold); T(signalWord(m.rssi), 12.sp, color = Pal.Dim) }
                    }
                }
                Btn("Search again", { f.reset(existing); scope.launch { f.find() } }, dark = false)
            }
            "linking" -> {
                Radar()
                T("Connecting to Maya…", 14.sp, FontWeight.SemiBold)
                T(if (model.web) "Choose your Maya in the Bluetooth window your browser opened." else "If Windows asks to pair, accept it. This can take up to a minute.", 13.sp, color = Pal.Dim)
            }
            "code" -> {
                T("Maya's screen must show this same code:", 13.5.sp, color = Pal.Dim)
                T(f.sas, 44.sp, FontWeight.Bold, spacing = 4.sp)
                T(if (f.owned && f.note == null) "She is yours, so the server is vouching for you. Wait a moment…" else "If the codes match, press T1 on Maya to confirm.", 13.sp, color = Pal.Dim)
            }
            "wifi" -> {
                var ssid by remember { mutableStateOf("") }
                var pass by remember { mutableStateOf("") }
                val own = model.devices.firstOrNull { it.id.equals(f.deviceId, true) }
                var name by remember { mutableStateOf(own?.name?.ifBlank { null } ?: "MAYA") }
                T("Which Wi-Fi should Maya use? It must be a 2.4 GHz network.", 13.5.sp, color = Pal.Dim)
                if (f.networks.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    f.networks.take(8).forEach { n -> Chip(n.ssid, ssid == n.ssid, onClick = { ssid = n.ssid }) }
                }
                Field("Wi-Fi name", ssid, { ssid = it })
                Field("Wi-Fi password", pass, { pass = it }, password = true)
                if (!f.owned) Field("Name for Maya", name, { name = it })
                f.note?.let { T(it, 13.sp, color = Pal.Bad) }
                Btn("Send to Maya", { scope.launch { f.send(ssid, pass, name.ifBlank { "MAYA" }) } }, enabled = ssid.isNotBlank())
            }
            "sending" -> { Radar(Ic.Wifi); T("Sending the Wi-Fi to Maya…", 14.sp, FontWeight.SemiBold); T("She is joining it now. This can take up to a minute.", 13.sp, color = Pal.Dim) }
            "claiming" -> { Radar(Ic.Wifi); T("Maya is online. Linking her to your account…", 14.sp, FontWeight.SemiBold) }
            "done" -> {
                T(f.note ?: "Done.", 14.sp, FontWeight.SemiBold)
                Btn("Close", { model.overlay = null }, dark = false)
            }
            else -> {
                T(f.note ?: "Something went wrong.", 13.sp, color = Pal.Bad)
                Btn("Try again", { f.reset(existing); scope.launch { f.find() } })
            }
        }
        if (f.step != "done") Btn("Close", { f.close(); model.overlay = null }, dark = false)
    }
    if (embedded) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { body() } else CardShell { body() }
}

/** Change an owned Maya's Wi-Fi: through the server when she is online, over Bluetooth when she is not. */
@Composable
fun WifiCard(model: Model, scope: CoroutineScope, deviceId: String, bluetooth: Boolean) {
    val d = model.devices.firstOrNull { it.id == deviceId }
    var useBle by remember { mutableStateOf(bluetooth || d?.isOnline != true) }
    if (useBle) { SetupCard(model, scope, deviceId); return }
    val f = model.setup
    LaunchedEffect(deviceId) { f.reset(deviceId) }
    var ssid by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    CardShell {
        T("Change ${d?.name?.ifBlank { "Maya" } ?: "Maya"}'s Wi-Fi", 20.sp, FontWeight.Bold)
        T("Maya is online, so the server passes the new Wi-Fi to her. It must be a 2.4 GHz network.", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
        Field("Wi-Fi name", ssid, { ssid = it })
        Field("Wi-Fi password", pass, { pass = it }, password = true, onEnter = { if (ssid.isNotBlank() && !f.serverBusy) scope.launch { f.serverWifi(deviceId, ssid, pass) } })
        f.serverNote?.let { T(it, 13.sp, color = if (it.startsWith("Maya joined")) Pal.Dim else Pal.Bad) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (f.serverBusy) "Working…" else "Send to Maya", { scope.launch { f.serverWifi(deviceId, ssid, pass) } }, enabled = ssid.isNotBlank() && !f.serverBusy)
            Btn("Use Bluetooth instead", { useBle = true }, dark = false)
            Btn("Close", { model.overlay = null }, dark = false)
        }
    }
}

/** Gives one of your Mayas a new name (the server keeps it, so every device sees it). */
@Composable
fun RenameCard(model: Model, scope: CoroutineScope, deviceId: String) {
    val d = model.devices.firstOrNull { it.id == deviceId }
    var name by remember { mutableStateOf(d?.name.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun save() {
        val n = name.trim()
        if (n.isEmpty() || busy) return
        busy = true; note = null
        scope.launch {
            when (val r = model.api.rename(deviceId, n)) {
                is Outcome.Ok -> { model.load(); model.overlay = null }
                is Outcome.Fail -> { note = r.message; busy = false }
            }
        }
    }
    CardShell {
        T("Rename Maya", 20.sp, FontWeight.Bold)
        T("This name shows on every device you sign in on.", 13.sp, color = Pal.Dim)
        Field("Maya's name", name, { if (it.length <= 24) name = it }, onEnter = { save() })
        note?.let { T(it, 13.sp, color = Pal.Bad) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (busy) "Saving…" else "Save", { save() }, enabled = name.isNotBlank() && !busy)
            Btn("Close", { model.overlay = null }, dark = false)
        }
    }
}
