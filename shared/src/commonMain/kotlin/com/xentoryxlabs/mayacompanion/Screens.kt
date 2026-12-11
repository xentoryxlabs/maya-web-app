package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Two or three cards side by side when there is room, one under the other when there is not. */
@Composable
private fun Cols(wide: Boolean, vararg weights: Float, content: List<@Composable () -> Unit>) {
    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        content.forEachIndexed { i, c -> Box(Modifier.weight(weights.getOrElse(i) { 1f })) { c() } }
    } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { content.forEach { it() } }
}

private const val DAILY_GOAL = 40

private val MOODS = listOf("HAPPY" to "Happy", "LOVE" to "Love", "SLEEPY" to "Sleepy", "PLAYFUL" to "Playful", "WELLNESS" to "Calm", "SAD" to "Sad", "ANNOYED" to "Annoyed", "ANGRY" to "Angry")

/** What Maya's own screen shows right now: her eyes, the clock, the focus timer or the weather. */
@Composable
private fun ScreenPreview(key: String, d: DeviceDto, wx: CurrentWx?, pomo: Pomo) {
    Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(116.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
        when (key) {
            "CLOCK" -> {
                var now by remember { mutableStateOf(clockNow()) }
                LaunchedEffect(Unit) { while (true) { now = clockNow(); kotlinx.coroutines.delay(1000) } }
                val h = if (now.first % 12 == 0) 12 else now.first % 12
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T("$h:${now.second.toString().padStart(2, '0')}", 46.sp, FontWeight.Bold, Color.White, spacing = (-1).sp)
                    T((if (now.first < 12) "AM" else "PM") + " · ${now.third.toString().padStart(2, '0')}s", 12.sp, color = Color.White.copy(alpha = .55f))
                }
            }
            "POMO" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T("${(pomo.remaining / 60).toString().padStart(2, '0')}:${(pomo.remaining % 60).toString().padStart(2, '0')}", 46.sp, FontWeight.Bold, if (pomo.breakMode) Pal.Teal else Pal.Lime, spacing = (-1).sp)
                T((if (pomo.breakMode) "BREAK" else "FOCUS") + if (pomo.running) " · RUNNING" else " · PAUSED", 11.sp, FontWeight.Bold, Color.White.copy(alpha = .55f), spacing = 2.sp)
            }
            "WEATHER" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(wx?.temp?.let { "${it.toInt()}°" } ?: "--°", 46.sp, FontWeight.Bold, Color.White, spacing = (-1).sp)
                    T(if (wx != null) skyName(wx.code) else if (d.locationCity.isNullOrBlank()) "Set a location" else "Loading…", 12.sp, color = Color.White.copy(alpha = .6f))
                }
                T(d.locationCity.orEmpty(), 14.sp, FontWeight.SemiBold, Pal.Teal, maxLines = 1, modifier = Modifier.widthIn(max = 120.dp))
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) { repeat(2) { Box(Modifier.size(width = 20.dp, height = 28.dp).clip(RoundedCornerShape(7.dp)).background(Color.White)) } }
        }
    }
}

/** Start / pause / reset / break, and the length of the focus timer: the same controls as the phone app. */
@Composable
private fun FocusTime(model: Model, d: DeviceDto) {
    val scope = rememberCoroutineScope()
    val online = d.isOnline
    val pomo = model.pomoOf(d.id)
    var custom by remember { mutableStateOf("") }
    fun apply(m: Int) { scope.launch { model.setFocusMinutes(m) } }
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (pomo.running) "Pause" else "Start", { scope.launch { if (pomo.running) model.pomoPause() else model.pomoStart() } }, Modifier.weight(1f), icon = if (pomo.running) Ic.Pause else Ic.Play, enabled = online)
            Btn("Reset", { scope.launch { model.pomoReset() } }, dark = false, enabled = online)
            Btn(if (pomo.breakMode) "Focus" else "Break", { scope.launch { model.pomoToggleBreak() } }, dark = false, enabled = online)
        }
        T("Focus time", 12.5.sp, FontWeight.Bold, Pal.Dim)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(15, 25, 45, 60).forEach { m -> Chip("$m min", !pomo.breakMode && pomo.total == m, enabled = online, onClick = { apply(m) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field("Custom minutes (1-180)", custom, { v -> custom = v.filter { it.isDigit() }.take(3) }, onEnter = { custom.toIntOrNull()?.let { apply(it); custom = "" } }) }
            Btn("Set", { custom.toIntOrNull()?.let { apply(it); custom = "" } }, enabled = online && custom.toIntOrNull() != null)
        }
    }
}

private val GAMES = listOf("MENU" to "Games menu", "FLAPPY" to "Flappy", "DINO" to "Dino", "SHOOTER" to "Shooter", "STACK" to "Stack", "PONG" to "Pong", "REFLEX" to "Reflex", "BRICK" to "Brick")

@Composable
private fun GamesCard(model: Model, d: DeviceDto) {
    val scope = rememberCoroutineScope()
    Card(Modifier.fillMaxWidth(), Pal.Lilac) {
        T("Games", 16.sp, FontWeight.Bold)
        T(if (d.isOnline) "Start an arcade game on ${d.name.ifBlank { "Maya" }}" else "${d.name.ifBlank { "Maya" }} is offline", 12.5.sp, color = Pal.Dim)
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GAMES.forEach { (key, label) -> Chip(label, false, enabled = d.isOnline, onClick = { scope.launch { model.launchGame(key) } }) }
        }
    }
}

private fun skyName(code: Int?) = when (code) {
    0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
    in 51..57 -> "Drizzle"; in 61..67, in 80..82 -> "Rain"; in 71..77, 85, 86 -> "Snow"; in 95..99 -> "Thunderstorm"; else -> "Weather"
}

/** The place Maya's weather screen shows, with today's weather there; tap it to change the place. */
@Composable
private fun LocationRow(model: Model, d: DeviceDto, wx: CurrentWx?) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(20.dp)).background(Pal.Sky).clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Ic.Pin, 18.dp)
        Column(Modifier.weight(1f)) {
            T(d.locationCity?.takeIf { it.isNotBlank() } ?: "Set location", 14.sp, FontWeight.Bold, maxLines = 1)
            T(wx?.temp?.let { "${it.toInt()}°C · ${skyName(wx?.code)}" } ?: if (d.locationCity.isNullOrBlank()) "Weather needs a place" else "Weather unavailable", 12.sp, color = Pal.Dim, maxLines = 1)
        }
        Icon(Ic.Arrow, 16.dp, Pal.Dim)
    }
    if (open) LocationDialog(model, d) { open = false }
}

@Composable
private fun LocationDialog(model: Model, d: DeviceDto, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlaceDto>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var gps by remember { mutableStateOf<PlaceDto?>(null) }
    var gpsState by remember { mutableStateOf(if (model.canGps) "checking" else "none") } // checking | found | none
    LaunchedEffect(Unit) {
        if (!model.canGps) return@LaunchedEffect
        val pos = platformLocation()
        if (pos == null) gpsState = "none" else { gps = model.api.placeAt(pos.first, pos.second); gpsState = "found" }
    }
    fun save(p: PlaceDto) {
        scope.launch {
            val err = model.setLocation(p)
            if (err == null) onClose() else note = err
        }
    }
    fun search() {
        if (q.isBlank() || busy) return
        busy = true; note = null
        scope.launch {
            when (val r = model.api.searchPlaces(q)) {
                is Outcome.Ok -> { results = r.value; if (r.value.isEmpty()) note = "No city found. Try another spelling." }
                is Outcome.Fail -> note = r.message
            }
            busy = false
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T("${d.name.ifBlank { "Maya" }}'s location", 18.sp, FontWeight.Bold); T("Her weather screen shows this place", 12.5.sp, color = Pal.Dim) }
                Box(Modifier.size(36.dp).clip(CircleShape).background(Pal.Sunk).clickable(onClick = onClose), contentAlignment = Alignment.Center) { T("✕", 14.sp, FontWeight.Bold) }
            }
            if (model.canGps) {
                val g = gps
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (gpsState == "found") Pal.Lime else Pal.Sunk)
                        .let { if (gpsState == "found" && g != null) it.clickable { save(g) } else it }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Ic.Pin, 20.dp, if (gpsState == "found") Pal.OnLime else Pal.Dim)
                    Column {
                        when (gpsState) {
                            "checking" -> { T("Finding your location…", 14.sp, FontWeight.Bold); T("Asking this computer's location service", 12.sp, color = Pal.Dim) }
                            "found" -> { T("Use my location", 14.sp, FontWeight.Bold, Pal.OnLime); T(g?.label ?: "", 12.sp, color = Pal.OnLime.copy(alpha = .7f), maxLines = 1) }
                            else -> { T("This computer has no location", 14.sp, FontWeight.Bold); T("Turn on Windows Settings > Privacy > Location, or search a city below", 12.sp, color = Pal.Dim) }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Field("Search a city", q, { q = it }, onEnter = ::search) }
                Btn(if (busy) "…" else "Search", ::search, enabled = !busy && q.isNotBlank())
            }
            note?.let { T(it, 12.5.sp, color = Pal.Bad) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                results.forEach { p ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Sunk).clickable { save(p) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Ic.Pin, 16.dp, Pal.Dim); T(p.label, 13.5.sp, FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

private val SCREENS = listOf("EYES" to "Eyes", "CLOCK" to "Clock", "POMO" to "Focus", "WEATHER" to "Weather")

@Composable
private fun HomeSkeleton(wide: Boolean) {
    Cols(wide, 2f, 1f, content = listOf({ Skel(Modifier.fillMaxWidth().height(240.dp), 30.dp) }, { Skel(Modifier.fillMaxWidth().height(240.dp), 30.dp) }))
    Cols(wide, 2f, 1f, content = listOf({ Skel(Modifier.fillMaxWidth().height(230.dp), 30.dp) }, { Skel(Modifier.fillMaxWidth().height(230.dp), 30.dp) }))
    Skel(Modifier.fillMaxWidth().height(120.dp), 30.dp)
}

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun moodName(m: String?) = when (m?.lowercase()) {
    null, "" -> "Happy"; else -> m.lowercase().replaceFirstChar { it.uppercase() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(model: Model, wide: Boolean) {
    val d = model.selected
    if (d == null) {
        if (model.loading) HomeSkeleton(wide) else EmptyCard("No Maya on this account yet. Set one up from the phone app.")
        return
    }
    val st = model.stats
    val today = st?.focusMinutesToday ?: 0
    val week = st?.weekMinutes ?: emptyList()
    val next = if (model.devices.size > 1) ({ model.select(model.devices[(model.devices.indexOf(d) + 1) % model.devices.size]) }) else null
    val screenKey = when (d.liveStatus?.screen?.uppercase()) { "CLOCK" -> "CLOCK"; "POMO", "FOCUS", "POMODORO" -> "POMO"; "WEATHER" -> "WEATHER"; "GAME" -> "GAME"; else -> "EYES" }
    val screenName = SCREENS.firstOrNull { it.first == screenKey }?.second ?: "Game"
    val scope0 = rememberCoroutineScope()
    var wx by remember(d.id, d.latitude, d.longitude) { mutableStateOf<CurrentWx?>(null) }
    LaunchedEffect(d.id, d.latitude, d.longitude) {
        val la = d.latitude; val lo = d.longitude
        wx = if (la != null && lo != null) model.api.weather(la, lo) else null
    }

    val scope = rememberCoroutineScope()
    val bannerB: @Composable () -> Unit = {
        Banner(d, today, moodName(d.liveStatus?.mood), if (LocalWin.current == WinSize.Compact) 200.dp else 240.dp, next, onPhoto = if (canPickImage) ({ scope.launch { model.cameraButton(d.id) } }) else null, onRename = { model.overlay = Overlay.Rename(d.id) })
    }
    val gaugeB: @Composable () -> Unit = {
            Card(Modifier.fillMaxWidth(), Color(0xFF0E0F10)) {
                T("Focus today", 16.sp, FontWeight.Bold, Color.White)
                T("goal $DAILY_GOAL min", 12.5.sp, color = Color.White.copy(alpha = .6f))
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Gauge((today.toFloat() / DAILY_GOAL), (week.sum().toFloat() / (DAILY_GOAL * 7)), 170.dp, mins(today), "of ${DAILY_GOAL}m")
                }
            }
    }
    val shelfB: @Composable () -> Unit = {
        val e = editionOf(d.edition)
        val rssi = d.liveStatus?.rssi
        val wifi = when { !d.isOnline || rssi == null -> "Offline"; rssi >= -60 -> "Strong"; rssi >= -75 -> "Good"; else -> "Weak" }
        val tiles: List<@Composable (Modifier) -> Unit> = listOf(
            { m -> InfoTile(m, "Wi-Fi", wifi, if (d.isOnline && rssi != null) "$rssi dBm" else "not connected", Pal.Sky, onEdit = { model.overlay = Overlay.Wifi(d.id) }) },
            { m -> InfoTile(m, "Firmware", d.fwVersion.ifBlank { "1.0.0" }, "see Update", Pal.Mint) },
            { m -> InfoTile(m, "Edition", e.word.lowercase().replaceFirstChar { it.uppercase() }, "Maya " + (d.name.ifBlank { "" }), Pal.Butter) },
            { m -> InfoTile(m, "Place", d.locationCity?.takeIf { it.isNotBlank() } ?: "Not set", wx?.temp?.let { "${it.toInt()}°C" } ?: "no weather yet", Pal.Lilac) },
        )
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            // four across when there is room, else two by two
            val perRow = if (maxWidth < 560.dp) 2 else 4
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles.chunked(perRow).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { t -> t(Modifier.weight(1f)) } } }
            }
        }
    }
    val screenB: @Composable () -> Unit = {
            Card(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Badge(Ic.Bolt)
                    Column { T("Maya's screen", 16.sp, FontWeight.Bold); T(if (d.isOnline) "Now · $screenName" else "Offline", 12.5.sp, color = Pal.Dim) }
                }
                ScreenPreview(screenKey, d, wx, model.pomoOf(d.id))
                androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { SCREENS.forEach { (key, label) -> Chip(label, key == screenKey, enabled = d.isOnline, onClick = { scope0.launch { model.setScreen(key) } }) } }
                model.screenNote?.let { T(it, 12.5.sp, color = Pal.Bad, modifier = Modifier.padding(top = 8.dp)) }
                if (screenKey == "POMO") FocusTime(model, d)
                LocationRow(model, d, wx)
            }
    }
    val moodB: @Composable () -> Unit = {
    Card(Modifier.fillMaxWidth(), Pal.Blush) {
        T("Maya's mood", 16.sp, FontWeight.Bold)
        T(if (d.isOnline) "Tap one and ${d.name.ifBlank { "Maya" }} shows it on her face" else "${d.name.ifBlank { "Maya" }} is offline. Turn her on and connect Wi-Fi to change her mood.", 12.5.sp, color = Pal.Dim)
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MOODS.forEach { (key, label) -> Chip(label, on = d.liveStatus?.mood.equals(key, true), enabled = d.isOnline, onClick = { scope.launch { model.setMood(key) } }) }
        }
        model.moodNote?.let { T(it, 12.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 10.dp)) }
    }
    }
    val weekB: @Composable () -> Unit = {
            Card(Modifier.fillMaxWidth(), Color(0xFF0E0F10)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T("Focus, this week", 16.sp, FontWeight.Bold, Color.White); T("minutes a day", 12.5.sp, color = Color.White.copy(alpha = .6f)) }
                    T(mins(week.sum()), 36.sp, FontWeight.Bold, Color.White)
                }
                Box(Modifier.padding(top = 16.dp)) { BarChart(if (week.isEmpty()) List(7) { 0 } else week.takeLast(7), 110.dp, DAYS) }
            }
    }
    val streakB: @Composable () -> Unit = {
            Card(Modifier.fillMaxWidth(), Pal.Mint) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(Pal.Card), contentAlignment = Alignment.Center) { Icon(Ic.Flame, 22.dp) }
                    Column { T("${st?.streakDays ?: 0} days", 32.sp, FontWeight.Bold, spacing = (-1).sp); T("Streak", 12.5.sp, color = Pal.Dim) }
                }
                T("${st?.completedSessions ?: 0} focus sessions in total", 13.sp, color = Pal.Dim, modifier = Modifier.padding(top = 16.dp))
            }
    }
    val gamesB: @Composable () -> Unit = { GamesCard(model, d) }
    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(16.dp)) { bannerB(); shelfB(); moodB(); gamesB(); weekB() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { gaugeB(); screenB(); streakB() }
    } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { bannerB(); gaugeB(); screenB(); gamesB(); shelfB(); moodB(); weekB(); streakB() }
}

@Composable
private fun InfoTile(modifier: Modifier, label: String, value: String, sub: String, color: Color, onEdit: (() -> Unit)? = null) {
    Box(modifier.clip(RoundedCornerShape(26.dp)).background(color)) {
        Column(Modifier.padding(18.dp)) {
            T(label, 12.sp, FontWeight.SemiBold, Pal.Dim)
            T(value, 20.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
            T(sub, 11.5.sp, color = Pal.Dim, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
        if (onEdit != null) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(32.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White.copy(alpha = .7f)).clickable(onClick = onEdit), contentAlignment = Alignment.Center) {
            Icon(Ic.Edit, 16.dp)
        }
    }
}

@Composable
private fun Shelf(d: DeviceDto, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val e = editionOf(d.edition)
    val shape = RoundedCornerShape(80.dp, 80.dp, 22.dp, 22.dp)
    Box(modifier.height(176.dp).clip(shape).background(if (chosen) Color.White else Color.White.copy(alpha = .5f)).let { if (chosen) it.border(3.dp, Pal.Ink, shape) else it }.clickable(onClick = onClick)) {
        androidx.compose.foundation.Image(org.jetbrains.compose.resources.painterResource(e.art), null, Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).height(126.dp))
        T(d.name, 12.sp, FontWeight.Bold, Pal.OnLime, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), maxLines = 1)
    }
}

@Composable
fun StatsScreen(model: Model, wide: Boolean) {
    val st = model.stats
    if (st == null && model.statsLoading) {
        Skel(Modifier.fillMaxWidth().height(300.dp), 30.dp)
        Cols(wide, 1f, 1f, 1f, content = List(3) { { Skel(Modifier.fillMaxWidth().height(110.dp), 30.dp) } })
        return
    }
    FocusCalendar(model.selected?.name.orEmpty(), st, DAILY_GOAL)
    Cols(wide, 1f, 1f, 1f, content = listOf(
        { Tile("This week", mins(st?.weekMinutes?.sum() ?: 0), Pal.Mint) },
        { Tile("Last week", mins(st?.lastWeekMinutes ?: 0), Pal.Sky) },
        { Tile("All time", "${(st?.totalFocusHours ?: 0.0).let { if (it >= 10) it.toInt().toString() else ((it * 10).toInt() / 10.0).toString() }}h", Pal.Lilac) },
    ))
}

@Composable
private fun Tile(label: String, value: String, color: Color) {
    Card(Modifier.fillMaxWidth(), color) { T(label, 12.5.sp, color = Pal.Dim); T(value, 36.sp, FontWeight.Bold, modifier = Modifier.padding(top = 8.dp), spacing = (-1).sp) }
}

/** One square a day, newest at the right; the more minutes, the more lime. */
@Composable
private fun Heat(days: Map<String, Int>) {
    val weeks = 20
    val keys = days.keys.sorted()
    val last = keys.lastOrNull()
    val values: List<Int> = if (last == null) List(weeks * 7) { 0 } else {
        // Without a date library: walk back through the sorted keys by position of the day string.
        val byDay = days
        (0 until weeks * 7).map { 0 }.also { }.let { empty ->
            val tail = keys.takeLast(weeks * 7).map { byDay[it] ?: 0 }
            List(weeks * 7 - tail.size) { 0 } + tail
        }
    }
    val top = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (w in 0 until weeks) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (r in 0 until 7) {
                val v = values[w * 7 + r]
                val c = when { v == 0 -> Color.White.copy(alpha = .08f); v * 3 < top -> Pal.Lime.copy(alpha = .35f); v * 3 < top * 2 -> Pal.Lime.copy(alpha = .7f); else -> Pal.Lime }
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(c))
            }
        }
    }
}

@Composable
fun InboxScreen() {
    EmptyCard("No news yet. Updates about Maya will show up here.")
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(model: Model, web: Boolean, wide: Boolean = true) {
    val scope = rememberCoroutineScope()
    var name by remember(model.userName) { mutableStateOf(model.userName) }
    var cur by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    val left: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            T("Profile", 16.sp, FontWeight.Bold)
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                UserAvatar(model, 84.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(model.userName.ifBlank { "You" }, 18.sp, FontWeight.Bold)
                    T(model.api.userEmail + if (model.userVerified) "" else "  ·  not verified", 13.sp, color = Pal.Dim)
                    if (canPickImage) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn(if (model.photos.of("user") == null) "Add a picture" else "Change picture", { scope.launch { model.pickProfilePhoto() } }, icon = Ic.Camera, enabled = !model.profileBusy)
                        if (model.photos.of("user") != null) Btn("Remove", { scope.launch { model.removeProfilePhoto() } }, dark = false, enabled = !model.profileBusy)
                    } else T("Change your picture in the desktop or phone app.", 12.sp, color = Pal.Dim)
                }
            }
            T("Your name", 12.5.sp, FontWeight.SemiBold, Pal.Dim, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Field("Your name", name, { name = it.take(60) }, onEnter = { scope.launch { model.saveName(name) } }) }
                Btn("Save", { scope.launch { model.saveName(name) } }, enabled = !model.profileBusy && name.isNotBlank() && name.trim() != model.userName)
            }
            model.profileNote?.let { T(it, 13.sp, color = Pal.Dim, modifier = Modifier.padding(top = 12.dp)) }
        }
        Card(Modifier.fillMaxWidth()) {
            T("Password", 16.sp, FontWeight.Bold)
            T("At least 8 characters", 12.5.sp, color = Pal.Dim)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Current password", cur, { cur = it }, password = true)
                Field("New password", new, { new = it }, password = true, onEnter = { scope.launch { if (model.changePassword(cur, new)) { cur = ""; new = "" } } })
                Box { Btn("Change password", { scope.launch { if (model.changePassword(cur, new)) { cur = ""; new = "" } } }, enabled = !model.profileBusy && cur.isNotBlank() && new.isNotBlank()) }
            }
        }
        if (!model.userVerified) VerifyEmailCard(model)
    }
    val right: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            T("Your Mayas", 16.sp, FontWeight.Bold)
            T("Give each one a picture", 12.5.sp, color = Pal.Dim)
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (model.devices.isEmpty()) T("No Maya on this account yet.", 13.sp, color = Pal.Dim)
                model.devices.forEach { d ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Pal.Sunk).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DeviceAvatar(d, 48.dp)
                            Column(Modifier.weight(1f)) {
                                T(d.name.ifBlank { "Maya" }, 14.5.sp, FontWeight.Bold, maxLines = 1)
                                T(editionOf(d.edition).word.lowercase().replaceFirstChar { it.uppercase() } + " · " + (if (d.isOnline) "online" else "offline"), 12.sp, color = Pal.Dim)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Rename", onClick = { model.overlay = Overlay.Rename(d.id) })
                            Chip("Wi-Fi", onClick = { model.overlay = Overlay.Wifi(d.id) })
                            Chip("Schedule", onClick = { model.overlay = Overlay.Schedule(d.id) })
                            if (d.permissionLevel == null || d.permissionLevel == "OWNER") Chip("Personalize", onClick = { model.overlay = Overlay.Personalize(d.id) })
                            if (d.permissionLevel == null || d.permissionLevel == "OWNER") Chip("Share", onClick = { model.overlay = Overlay.Share(d.id) })
                            if (canPickImage) Chip(if (LocalPhotos.current.of("dev:${d.id}") == null) "Add picture" else "Change picture", on = true, onClick = { scope.launch { model.pickDevicePhoto(d.id) } })
                        }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            T("Appearance", 16.sp, FontWeight.Bold)
            T("Light, dark, or follow your computer", 12.5.sp, color = Pal.Dim)
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (key, label) ->
                    Chip(label, Theming.mode == key, onClick = { Theming.mode = key; model.api.setPref("theme", key) })
                }
            }
        }
        Card(Modifier.fillMaxWidth(), Pal.Butter) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Maya for ${if (web) "the web" else "desktop"}", 15.sp, FontWeight.Bold)
                    T("Version 1.0.1", 12.5.sp, color = Pal.Dim)
                }
                Btn("Sign out", { model.signOut() }, dark = false, icon = Ic.Out)
            }
        }
        DeleteAccountCard(model)
    }
    if (wide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { left() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { right() }
    } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { left(); right() }
}

@Composable
fun EmptyCard(text: String) {
    Card(Modifier.fillMaxWidth(), Pal.Sunk) { T(text, 14.sp, color = Pal.Dim) }
}

// ── Update Maya over USB-C ───────────────────────────────────────────────────────────────────

@Composable
fun UpdateScreen(model: Model) {
    val flasher = model.flasher
    if (flasher == null) {
        Card(Modifier.fillMaxWidth(), Pal.Butter) {
            T("Update from your browser", 16.sp, FontWeight.Bold)
            T("This page works in the desktop app. In the browser, open themaya.site/flash (Chrome or Edge) and follow the steps there.", 13.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 8.dp), lineHeight = 19.sp)
        }
        return
    }
    val scope = rememberCoroutineScope()
    var ports by remember { mutableStateOf(flasher.ports()) }
    var port by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<FlashProgress?>(null) }
    var result by remember { mutableStateOf<FlashEvent?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val running = job?.isActive == true
    LaunchedEffect(Unit) { if (port == null) port = ports.firstOrNull()?.name }

    Card(Modifier.fillMaxWidth(), Pal.Lime) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Badge(Ic.Usb, dark = true, size = 52.dp)
            Column {
                T("Update your Maya", 18.sp, FontWeight.Bold, Pal.OnLime)
                T("Firmware 1.0.1 · over the USB-C cable · your Wi-Fi and pairing stay as they are", 13.sp, color = Pal.OnLime.copy(alpha = .7f))
            }
        }
        T("Plug your Maya into this computer with its USB-C cable, then choose it below. Don't unplug until it says done.", 13.5.sp, color = Pal.OnLime.copy(alpha = .8f), modifier = Modifier.padding(top = 16.dp), lineHeight = 19.sp)
    }
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("USB ports", 16.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
            Btn("Look again", { ports = flasher.ports(); if (port == null || ports.none { it.name == port }) port = ports.firstOrNull()?.name }, dark = false, icon = Ic.Refresh, enabled = !running)
        }
        if (ports.isEmpty()) T("No USB device found. Plug Maya in with a USB-C data cable (a charge-only cable won't work), then press Look again.", 13.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 14.dp), lineHeight = 19.sp)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ports.forEach { p ->
                val on = p.name == port
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (on) Pal.Ink else Pal.Sunk).clickable(enabled = !running) { port = p.name }.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Ic.Usb, 18.dp, if (on) Pal.OnInk else Pal.Ink)
                    Column { T(p.name, 14.sp, FontWeight.Bold, if (on) Pal.OnInk else Pal.Ink); T(p.description, 12.sp, color = if (on) Color.White.copy(alpha = .7f) else Pal.Dim, maxLines = 1) }
                }
            }
        }
        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn(if (running) "Updating…" else "Update Maya", {
                val p = port ?: return@Btn
                result = null; progress = FlashProgress("Starting", 0.0)
                job = scope.launch {
                    flasher.flash(p, model.api).collect { ev ->
                        when (ev) { is FlashEvent.Progress -> progress = ev.p; else -> result = ev }
                    }
                    if (result is FlashEvent.Done) model.load()
                }
            }, icon = Ic.Download, enabled = port != null && !running)
            if (running) Btn("Stop", { job?.cancel(); progress = null; result = FlashEvent.Failed("Stopped. If Maya looks stuck, unplug the cable and plug it in again, then update again.") }, dark = false)
        }
    }
    val pr = progress
    if (running && pr != null) Card(Modifier.fillMaxWidth(), Color(0xFF0E0F10)) {
        T(pr.step, 16.sp, FontWeight.Bold, Color.White)
        if (pr.detail.isNotEmpty()) T(pr.detail, 12.5.sp, color = Color.White.copy(alpha = .6f))
        Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(12.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))) {
            Box(Modifier.fillMaxWidth(pr.fraction.toFloat().coerceIn(0.02f, 1f)).height(12.dp).clip(CircleShape).background(Pal.Lime))
        }
    }
    when (val r = result) {
        is FlashEvent.Done -> Card(Modifier.fillMaxWidth(), Pal.Mint) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Badge(Ic.Check, size = 48.dp)
                Column { T("Done. Maya is restarting.", 16.sp, FontWeight.Bold); T("${r.deviceId} now runs firmware 1.0.1. Her Wi-Fi and pairing were not touched.", 13.sp, color = Pal.Dim) }
            }
        }
        is FlashEvent.Failed -> Card(Modifier.fillMaxWidth(), Pal.Blush) { T("The update did not finish", 16.sp, FontWeight.Bold); T(r.message, 13.5.sp, color = Pal.Dim, modifier = Modifier.padding(top = 6.dp), lineHeight = 19.sp) }
        else -> {}
    }
}
