package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ───────────────────────────── Sharing ─────────────────────────────

/** Who else can use this Maya: invite someone by email, or take their access away. */
@Composable
fun ShareCard(model: Model, scope: CoroutineScope, deviceId: String) {
    val d = model.devices.firstOrNull { it.id == deviceId }
    var list by remember { mutableStateOf<List<ShareDto>?>(null) }
    var email by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    suspend fun reload() {
        when (val r = model.api.shares(deviceId)) { is Outcome.Ok -> list = r.value; is Outcome.Fail -> { note = r.message; if (list == null) list = emptyList() } }
    }
    LaunchedEffect(deviceId) { reload() }
    CardShell {
        T("Share ${d?.name?.ifBlank { "Maya" } ?: "Maya"}", 20.sp, FontWeight.Bold)
        T("People you add can see and use this Maya from their own account. Only you can change her Wi-Fi or remove her.", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
        val people = list
        if (people == null) T("Loading…", 13.sp, color = Pal.Dim)
        else if (people.isEmpty()) T("Not shared with anyone yet.", 13.sp, color = Pal.Dim)
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            people.forEach { p ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Sunk).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        T(p.fullName.ifBlank { p.email }, 14.sp, FontWeight.SemiBold, maxLines = 1)
                        T(p.email + if (p.permissionLevel == "OWNER") "  ·  owner" else "", 12.sp, color = Pal.Dim, maxLines = 1)
                    }
                    if (p.permissionLevel != "OWNER") Chip("Remove", enabled = !busy, onClick = {
                        busy = true; note = null
                        scope.launch { when (val r = model.api.unshare(deviceId, p.userId)) { is Outcome.Ok -> reload(); is Outcome.Fail -> note = r.message }; busy = false }
                    })
                }
            }
        }
        Field("Their email", email, { email = it })
        note?.let { T(it, 13.sp, color = Pal.Bad) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (busy) "Working…" else "Share with them", {
                busy = true; note = null
                scope.launch { when (val r = model.api.invite(deviceId, email)) { is Outcome.Ok -> { email = ""; reload() }; is Outcome.Fail -> note = r.message }; busy = false }
            }, enabled = !busy && email.contains("@"))
            Btn("Close", { model.overlay = null }, dark = false)
        }
    }
}

// ───────────────────────────── Day schedule ─────────────────────────────

data class Slot(val time: String, val mode: String)

/**
 * Maya's screen changing by itself at set times of day, like the phone app. The schedule is kept on this device and sent as the
 * same SCREEN command, but only while this app (or this browser tab) is open and Maya is online.
 */
object Schedules {
    val DEFAULT = listOf(Slot("07:00", "EYES"), Slot("09:00", "POMO"), Slot("13:00", "WEATHER"), Slot("18:00", "CLOCK"), Slot("23:00", "EYES"))
    val MODES = listOf("EYES" to "Eyes", "CLOCK" to "Clock", "POMO" to "Focus", "WEATHER" to "Weather")

    fun minutes(t: String): Int? {
        val p = t.trim().split(":"); if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null; val m = p[1].toIntOrNull() ?: return null
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }
    fun norm(t: String): String? = minutes(t)?.let { (it / 60).toString().padStart(2, '0') + ":" + (it % 60).toString().padStart(2, '0') }

    fun slots(api: MayaApi, id: String): List<Slot> =
        api.pref("sched.$id")?.split(";")?.mapNotNull { part ->
            val p = part.split("="); if (p.size == 2 && minutes(p[0]) != null && MODES.any { it.first == p[1] }) Slot(norm(p[0])!!, p[1]) else null
        }?.sortedBy { minutes(it.time) }?.takeIf { it.isNotEmpty() } ?: DEFAULT
    fun save(api: MayaApi, id: String, s: List<Slot>) = api.setPref("sched.$id", s.sortedBy { minutes(it.time) }.joinToString(";") { "${it.time}=${it.mode}" })
    fun enabled(api: MayaApi, id: String) = api.pref("schedOn.$id") == "1"
    fun setEnabled(api: MayaApi, id: String, on: Boolean) = api.setPref("schedOn.$id", if (on) "1" else null)
}

/** Checks the schedule twice a minute while the app is open. */
@Composable
fun ScheduleRunner(model: Model) {
    LaunchedEffect(model.signedIn) {
        val fired = mutableMapOf<String, String>()
        while (model.signedIn) {
            val (h, m, _) = clockNow(); val now = h * 60 + m
            model.devices.forEach { d ->
                if (d.isOnline && Schedules.enabled(model.api, d.id)) {
                    val due = Schedules.slots(model.api, d.id).lastOrNull { val t = Schedules.minutes(it.time) ?: -1; t in 0..now && t > now - 20 }
                    if (due == null) fired.remove(d.id)
                    else if (fired[d.id] != due.time) { fired[d.id] = due.time; model.api.sendScreen(d.id, due.mode) }
                }
            }
            delay(30_000)
        }
    }
}

@Composable
fun ScheduleCard(model: Model, deviceId: String) {
    val d = model.devices.firstOrNull { it.id == deviceId }
    val slots = remember(deviceId) { mutableStateListOf<Slot>().also { it.addAll(Schedules.slots(model.api, deviceId)) } }
    var on by remember(deviceId) { mutableStateOf(Schedules.enabled(model.api, deviceId)) }
    var note by remember { mutableStateOf<String?>(null) }
    fun persist(): Boolean {
        if (slots.any { Schedules.norm(it.time) == null }) { note = "Write each time like 07:30."; return false }
        val fixed = slots.map { Slot(Schedules.norm(it.time)!!, it.mode) }
        slots.clear(); slots.addAll(fixed.sortedBy { Schedules.minutes(it.time) })
        Schedules.save(model.api, deviceId, slots.toList()); Schedules.setEnabled(model.api, deviceId, on)
        return true
    }
    CardShell {
        T("${d?.name?.ifBlank { "Maya" } ?: "Maya"}'s day", 20.sp, FontWeight.Bold)
        T("Her screen changes by itself at these times. This runs only while this app is open and she is online; the phone app keeps its own schedule.", 13.sp, color = Pal.Dim, lineHeight = 19.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Schedule off", !on, onClick = { on = false })
            Chip("Schedule on", on, onClick = { on = true })
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slots.forEachIndexed { i, s ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Sunk).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.width(88.dp)) { Field("07:00", s.time, { v -> slots[i] = s.copy(time = v.filter { c -> c.isDigit() || c == ':' }.take(5)) }) }
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Schedules.MODES.forEach { (key, label) -> Chip(label, s.mode == key, onClick = { slots[i] = s.copy(mode = key) }) }
                    }
                    Chip("✕", onClick = { if (slots.size > 1) slots.removeAt(i) })
                }
            }
        }
        note?.let { T(it, 13.sp, color = if (it.startsWith("Saved")) Pal.Dim else Pal.Bad) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Add a time", { if (slots.size < 12) slots.add(Slot("12:00", "EYES")) }, dark = false)
            Btn("Save", { if (persist()) note = "Saved." })
            Btn("Close", { model.overlay = null }, dark = false)
        }
    }
}
