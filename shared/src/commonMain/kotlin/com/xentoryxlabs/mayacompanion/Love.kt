package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the Love page knows about the selected Maya's pairing. */
class LoveModel(private val api: MayaApi, private val onSignedOut: () -> Unit) {
    var deviceId by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)
    var bond by mutableStateOf<BondDto?>(null)
    var notes by mutableStateOf<List<NoteDto>>(emptyList())
    var touches by mutableStateOf<List<TouchLogDto>>(emptyList())
    var invite by mutableStateOf<InviteDto?>(null)
    var busy by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    private fun <T> handle(r: Outcome<T>): T? = when (r) {
        is Outcome.Ok -> r.value
        is Outcome.Fail -> { if (r.unauthorized) onSignedOut() else error = r.message; null }
    }

    suspend fun load(id: String, quiet: Boolean = false) {
        if (deviceId != id) { deviceId = id; loaded = false; bond = null; notes = emptyList(); touches = emptyList(); invite = null; notice = null; error = null }
        val r = api.bond(id)
        if (r is Outcome.Fail) {
            // a blip while refreshing quietly in the background is not worth a red card
            if (r.unauthorized) onSignedOut() else if (!quiet) error = r.message
            loaded = true; return
        }
        error = null
        val b = (r as Outcome.Ok).value
        bond = b
        if (b != null) {
            (api.bondNotes(id) as? Outcome.Ok)?.let { notes = it.value }
            (api.bondTouches(id) as? Outcome.Ok)?.let { touches = it.value }
        }
        loaded = true
    }

    suspend fun createInvite(id: String) { busy = true; error = null; handle(api.bondInvite(id))?.let { invite = it }; busy = false }
    suspend fun join(id: String, code: String) {
        busy = true; error = null
        handle(api.bondJoin(id, code.trim().uppercase()))?.let { bond = it; invite = null; notice = "Paired. You are now together with ${it.partner.name}." ; load(id, true) }
        busy = false
    }
    suspend fun unlink(id: String) {
        busy = true; error = null
        val r = api.bondUnlink(id)
        if (r is Outcome.Ok) { bond = null; notes = emptyList(); touches = emptyList(); notice = "Pairing removed." } else handle(r)
        busy = false
    }
    suspend fun hug(id: String) {
        busy = true; error = null
        handle(api.bondTouch(id))?.let { notice = if (it.together) "You both hugged today. Streak ${it.streak}." else "Hug sent." ; load(id, true) }
        busy = false
    }
    suspend fun sendNote(id: String, text: String): Boolean {
        busy = true; error = null
        val ok = handle(api.bondSendNote(id, text.trim())) != null
        if (ok) load(id, true)
        busy = false
        return ok
    }
    suspend fun setDates(id: String, anniversary: String?, meetup: String?) {
        busy = true; error = null
        handle(api.bondDates(id, anniversary, meetup))?.let { bond = it }
        busy = false
    }
}

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "2026-12-09..." as "9 Dec 2026". */
private fun niceDate(iso: String?): String {
    val p = iso?.take(10)?.split("-") ?: return "Not set"
    val y = p.getOrNull(0); val m = p.getOrNull(1)?.toIntOrNull(); val d = p.getOrNull(2)?.toIntOrNull()
    return if (y != null && m != null && d != null && m in 1..12) "$d ${MONTHS[m - 1]} $y" else iso.orEmpty()
}

private fun partnerClock(offsetMin: Int?): String? {
    offsetMin ?: return null
    val t = ((utcMinutesOfDay() + offsetMin) % 1440 + 1440) % 1440
    val h = t / 60; val m = t % 60
    return "${if (h % 12 == 0) 12 else h % 12}:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

private fun moodWord(m: String?) = when (m?.uppercase()) {
    "LOVE" -> "in love"; "WELLNESS" -> "calm"; null, "" -> null; else -> m.lowercase()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoveScreen(model: Model, wide: Boolean) {
    val d = model.selected
    val love = model.love
    if (d == null) { EmptyCard(if (model.loading) "Loading your Mayas…" else "Add a Maya first. Love pairs one Maya with someone you miss."); return }
    LaunchedEffect(d.id) {
        love.load(d.id)
        while (true) { delay(8000); love.load(d.id, quiet = true) }
    }
    LaunchedEffect(love.notice) { if (love.notice != null) { delay(4500); love.notice = null } }
    if (!love.loaded || love.deviceId != d.id) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Skel(Modifier.fillMaxWidth().height(170.dp), 30.dp)
            Skel(Modifier.fillMaxWidth().height(380.dp), 30.dp)
        }
        return
    }
    val bond = love.bond
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        love.error?.let { Card(Modifier.fillMaxWidth(), Pal.Blush, pad = 14.dp) { T(it, 13.sp, color = Pal.Bad) } }
        love.notice?.let { Card(Modifier.fillMaxWidth(), Pal.Mint, pad = 14.dp) { T(it, 13.sp, FontWeight.SemiBold) } }
        if (bond == null) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) { NotPaired(model, d) }
        else Paired(model, d, bond, wide, Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotPaired(model: Model, d: DeviceDto) {
    val love = model.love
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var code by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth(), Pal.Lilac) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DeviceAvatar(d, 64.dp)
            Column {
                T("Pair ${d.name.ifBlank { "Maya" }} with someone you miss", 18.sp, FontWeight.Bold)
                T("Hugs that light up their Maya, little notes, and a streak you keep together.", 13.sp, color = Pal.Dim, lineHeight = 18.sp)
            }
        }
    }
    val inv = love.invite
    Card(Modifier.fillMaxWidth()) {
        T("Invite someone", 16.sp, FontWeight.Bold)
        T("Get a 6-letter code and send it to them. They enter it in their app.", 12.5.sp, color = Pal.Dim)
        if (inv == null) {
            Box(Modifier.padding(top = 14.dp)) { Btn(if (love.busy) "Making a code…" else "Get a code", { scope.launch { love.createInvite(d.id) } }, icon = Ic.Heart, enabled = !love.busy) }
        } else {
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Pal.Lime).padding(horizontal = 24.dp, vertical = 14.dp)) { T(inv.code, 34.sp, FontWeight.Bold, Pal.OnLime, spacing = 6.sp) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Copy code", { clip.setText(AnnotatedString(inv.code)); love.notice = "Code copied." }, dark = false)
                    T("Valid until ${formatLocal(inv.expiresAt)}", 12.sp, color = Pal.Dim)
                }
            }
            T("Waiting for them to join…", 12.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 10.dp))
        }
    }
    Card(Modifier.fillMaxWidth()) {
        T("Got a code?", 16.sp, FontWeight.Bold)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field("ABC123", code, { code = it.filter { c -> c.isLetterOrDigit() }.uppercase().take(6) }, onEnter = { if (code.length == 6) scope.launch { love.join(d.id, code) } }) }
            Btn(if (love.busy) "Joining…" else "Join", { scope.launch { love.join(d.id, code) } }, enabled = !love.busy && code.length == 6)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Triple("Hugs", "Tap once and their Maya plays a hug.", Pal.Blush), Triple("Notes", "Short words that show on their screen.", Pal.Sky), Triple("Streaks", "Hug each other every day to keep it going.", Pal.Butter)).forEach { (t, b, c) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(c).padding(18.dp)) { T(t, 14.sp, FontWeight.Bold); T(b, 12.sp, color = Pal.Dim, modifier = Modifier.padding(top = 4.dp), lineHeight = 16.sp) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Paired(model: Model, d: DeviceDto, bond: BondDto, wide: Boolean, modifier: Modifier) {
    val love = model.love
    val scope = rememberCoroutineScope()
    var askUnlink by remember { mutableStateOf(false) }
    var datesFor by remember { mutableStateOf<String?>(null) } // "anniversary" | "meetup"

    val hero: @Composable () -> Unit = { Hero(d, bond) }
    val hug: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth(), Pal.Lime, pad = 18.dp) {
            val status = when {
                bond.touchedToday && bond.partnerTouchedToday -> "You both hugged today. Your streak is safe."
                bond.touchedToday -> "You hugged today. Waiting for ${bond.partner.name}."
                bond.partnerTouchedToday -> "${bond.partner.name} hugged you today. Hug back!"
                else -> "Hug each other today to keep the streak."
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Badge(Ic.Heart, dark = true, size = 48.dp)
                Column(Modifier.weight(1f)) { T("Send a hug", 16.sp, FontWeight.Bold, Pal.OnLime); T(status, 13.sp, color = Pal.OnLime.copy(alpha = .75f), lineHeight = 18.sp) }
                Btn(if (love.busy) "…" else "Hug", { scope.launch { love.hug(d.id) } }, icon = Ic.Heart, enabled = !love.busy)
            }
        }
    }
    val side: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LoveTile(Modifier.weight(1f), "Days together", "${bond.daysTogether}", Pal.Sky)
            LoveTile(Modifier.weight(1f), "Streak", "${bond.streak}", Pal.Butter, "best ${bond.bestStreak}")
        }
        Card(Modifier.fillMaxWidth()) {
            T("Special days", 16.sp, FontWeight.Bold)
            DateRow("Anniversary", bond.anniversary, onSet = { datesFor = "anniversary" }, onClear = if (bond.anniversary != null) ({ scope.launch { love.setDates(d.id, null, bond.meetupAt) } }) else null)
            DateRow("Next meetup", bond.meetupAt, extra = bond.daysToMeetup?.let { if (it == 0) "today!" else "in $it days" }, onSet = { datesFor = "meetup" }, onClear = if (bond.meetupAt != null) ({ scope.launch { love.setDates(d.id, bond.anniversary, null) } }) else null)
        }
        Card(Modifier.fillMaxWidth(), Pal.Sunk) {
            T("Remove the pairing", 14.sp, FontWeight.Bold)
            T("Both Mayas stop sharing hugs and notes. You can pair again with a new code.", 12.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 4.dp), lineHeight = 17.sp)
            Box(Modifier.padding(top = 12.dp)) { Btn("Unlink", { askUnlink = true }, dark = false, icon = Ic.Out) }
        }
    }
    if (wide) {
        // The notes stay put at the bottom, filling what is left of the window; only the right-hand column scrolls.
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(2f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                hero(); hug()
                Chat(model, d, bond, Modifier.weight(1f).fillMaxWidth(), fill = true)
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) { side() }
        }
    } else {
        Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            hero(); hug(); Chat(model, d, bond, Modifier.fillMaxWidth(), fill = false); side()
        }
    }

    if (askUnlink) Dialog(onDismissRequest = { askUnlink = false }) {
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Remove the pairing?", 18.sp, FontWeight.Bold)
            T("Both Mayas stop sharing hugs and notes with each other.", 13.5.sp, color = Pal.Dim, lineHeight = 19.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Unlink", { askUnlink = false; scope.launch { love.unlink(d.id) } })
                Btn("Keep", { askUnlink = false }, dark = false)
            }
        }
    }
    datesFor?.let { which ->
        DateDialog(
            title = if (which == "anniversary") "Anniversary" else "Next meetup",
            initial = (if (which == "anniversary") bond.anniversary else bond.meetupAt)?.take(10).orEmpty(),
            onDismiss = { datesFor = null },
            onSave = { v ->
                datesFor = null
                scope.launch { if (which == "anniversary") love.setDates(d.id, v, bond.meetupAt) else love.setDates(d.id, bond.anniversary, v) }
            },
        )
    }
}

/** The two Mayas side by side in their editions' colours, with a beating heart between them. */
@Composable
private fun Hero(d: DeviceDto, bond: BondDto) {
    val me = editionOf(bond.me.edition ?: d.edition)
    val her = editionOf(bond.partner.edition)
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition().animateFloat(1f, 1.22f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(800, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(me.from, her.from)))) {
        Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .9f)).padding(4.dp)) { DeviceAvatar(d, 76.dp) }
            Box(Modifier.size(34.dp).graphicsLayerScale(pulse), contentAlignment = Alignment.Center) { Icon(Ic.Heart, 30.dp, Color.White) }
            Box(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .9f)).padding(4.dp)) { Avatar(her, 76.dp) }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                T("${bond.me.name.ifBlank { d.name }} + ${bond.partner.name}", 22.sp, FontWeight.Bold, Color.White, maxLines = 1)
                T("Together since ${niceDate(bond.since)}", 13.sp, color = Color.White.copy(alpha = .85f))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val bits = listOfNotNull(
                        if (bond.partner.isOnline) "online" else "offline",
                        moodWord(bond.partner.mood)?.let { "feeling $it" },
                        bond.partner.city?.takeIf { it.isNotBlank() }?.let { c -> partnerClock(bond.partner.utcOffsetMin)?.let { "$c · $it" } ?: c },
                    )
                    Box(Modifier.clip(CircleShape).background(Color.White.copy(alpha = .22f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (bond.partner.isOnline) Color(0xFF7BF0AE) else Color(0xFFFF8A80)))
                            T("${bond.partner.name} " + bits.joinToString(" · "), 12.sp, FontWeight.SemiBold, Color.White, maxLines = 1)
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T("${bond.daysTogether}", 40.sp, FontWeight.Bold, Color.White, spacing = (-1).sp)
                T("days", 12.sp, color = Color.White.copy(alpha = .85f))
            }
        }
    }
}

private fun Modifier.graphicsLayerScale(s: Float) = this.graphicsLayer { scaleX = s; scaleY = s }

@Composable
private fun LoveTile(modifier: Modifier, label: String, value: String, color: Color, sub: String? = null) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(color).padding(18.dp)) {
        T(label, 12.sp, FontWeight.SemiBold, Pal.Dim)
        T(value, 30.sp, FontWeight.Bold, modifier = Modifier.padding(top = 4.dp), spacing = (-.8).sp)
        if (sub != null) T(sub, 11.5.sp, color = Pal.Dim)
    }
}

@Composable
private fun DateRow(title: String, iso: String?, onSet: () -> Unit, onClear: (() -> Unit)?, extra: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            T(title, 12.sp, FontWeight.SemiBold, Pal.Dim)
            T(niceDate(iso) + (extra?.let { " · $it" } ?: ""), 14.sp, FontWeight.Bold)
        }
        if (onClear != null) Chip("Clear", onClick = onClear)
        Chip(if (iso == null) "Set" else "Change", on = true, onClick = onSet)
    }
}

@Composable
private fun DateDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val parts = v.split("-")
    val ok = parts.size == 3 && parts[0].length == 4 && parts[0].toIntOrNull() != null && (parts[1].toIntOrNull() ?: 0) in 1..12 && (parts[2].toIntOrNull() ?: 0) in 1..31 && parts[1].length == 2 && parts[2].length == 2
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T(title, 18.sp, FontWeight.Bold)
            T("Type the date as year-month-day, like 2026-12-25.", 12.5.sp, color = Pal.Dim)
            Field("YYYY-MM-DD", v, { v = it.filter { c -> c.isDigit() || c == '-' }.take(10) }, onEnter = { if (ok) onSave(v) })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Save", { onSave(v) }, enabled = ok)
                Btn("Cancel", onDismiss, dark = false)
            }
        }
    }
}

private sealed interface ChatItem { val at: String }
private class NoteItem(val n: NoteDto) : ChatItem { override val at get() = n.createdAt }
private class HugItem(val t: TouchLogDto) : ChatItem { override val at get() = t.createdAt }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chat(model: Model, d: DeviceDto, bond: BondDto, modifier: Modifier, fill: Boolean) {
    val love = model.love
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    val items: List<ChatItem> = (love.notes.map { NoteItem(it) } + love.touches.map { HugItem(it) }).sortedBy { it.at }.takeLast(80)
    val sc = rememberScrollState()
    LaunchedEffect(items.size) { sc.scrollTo(sc.maxValue) }
    fun send(text: String) {
        if (text.isBlank() || love.busy) return
        scope.launch { if (love.sendNote(d.id, text)) draft = "" }
    }
    Card(modifier, pad = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Avatar(editionOf(bond.partner.edition), 36.dp)
            Column(Modifier.weight(1f)) {
                T(bond.partner.name, 15.sp, FontWeight.Bold)
                T("Short words show on their Maya's screen", 12.sp, color = Pal.Dim)
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp).let { if (fill) it.weight(1f) else it.height(320.dp) }.clip(RoundedCornerShape(22.dp)).background(Pal.Sunk).verticalScroll(sc).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    T("No notes yet. Say the first thing, or send a quick one below.", 13.sp, color = Pal.Dim, align = TextAlign.Center)
                }
            }
            items.forEach { it ->
                when (it) {
                    is HugItem -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val t = it.t
                        val who = if (t.fromMe) "You hugged ${bond.partner.name}" else "${bond.partner.name} hugged you"
                        Box(Modifier.clip(CircleShape).background(Pal.Blush).padding(horizontal = 14.dp, vertical = 6.dp)) {
                            T("♥ $who" + (if (t.together) " · together" else "") + " · ${formatLocal(t.createdAt)}", 11.5.sp, FontWeight.SemiBold, Pal.Pink)
                        }
                    }
                    is NoteItem -> {
                        val n = it.n
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (n.fromMe) Alignment.End else Alignment.Start) {
                            Box(Modifier.widthIn(max = 380.dp).clip(RoundedCornerShape(18.dp)).background(if (n.fromMe) Pal.Ink else Pal.Card).padding(horizontal = 14.dp, vertical = 9.dp)) {
                                T(n.text, 14.sp, color = if (n.fromMe) Pal.OnInk else Pal.Ink, lineHeight = 19.sp)
                            }
                            T(formatLocal(n.createdAt) + if (n.fromMe) " · " + (if (n.readAt != null) "Read" else if (n.deliveredAt != null) "Delivered" else "Sent") else "", 10.5.sp, color = Pal.Faint, modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp))
                        }
                    }
                }
            }
        }
        // the bar stays at the bottom: quick words, a hug, and the note field
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Good morning", "Thinking of you", "Did you eat?", "Call me later").forEach { q -> Chip(q, onClick = { send(q) }) }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Pal.Blush).clickable(enabled = !love.busy) { scope.launch { love.hug(d.id) } }, contentAlignment = Alignment.Center) { Icon(Ic.Heart, 20.dp, Pal.Pink) }
            Box(Modifier.weight(1f)) { Field("Write a love note", draft, { draft = it.take(120) }, onEnter = { send(draft) }) }
            Btn(if (love.busy) "…" else "Send", { send(draft) }, enabled = !love.busy && draft.isNotBlank())
        }
    }
}
