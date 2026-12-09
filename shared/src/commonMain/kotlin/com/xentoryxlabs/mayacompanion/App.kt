package com.xentoryxlabs.mayacompanion

import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** How much room the window has: a phone-sized strip, a tablet or small window, or a full desktop / browser window. */
enum class WinSize { Compact, Medium, Expanded }
val LocalWin = androidx.compose.runtime.compositionLocalOf { WinSize.Expanded }

enum class Screen(val title: String, val icon: ImageVector) {
    Home("Home", Ic.Home), Love("Love", Ic.Heart), Stats("Stats", Ic.Bars), Inbox("Inbox", Ic.Bell), Update("Update", Ic.Download), Settings("Settings", Ic.Gear),
}

/** Everything the screens show: who is signed in, the Mayas, and the selected one's numbers. */
/** Something drawn over the whole window: a picture menu, the picture editor, or the full-screen viewer. */
/** How a picture was placed: zoom (1 = just covers the frame), the point of the picture (0..1 across, 0..1 down) at the middle of the frame, turn in degrees. */
data class Tf(val zoom: Float, val fx: Float, val fy: Float, val rot: Float)

sealed interface Overlay {
    data class Menu(val deviceId: String) : Overlay
    data class Edit(val deviceId: String, val source: ByteArray, val init: Tf? = null, val isNew: Boolean = false) : Overlay
    data class View(val deviceId: String) : Overlay
    data class EditProfile(val source: ByteArray, val init: Tf? = null) : Overlay
    data object AddMaya : Overlay
    data class Wifi(val deviceId: String, val bluetooth: Boolean = false) : Overlay
    data class Rename(val deviceId: String) : Overlay
    data class Share(val deviceId: String) : Overlay
    data class Personalize(val deviceId: String) : Overlay
    data class Schedule(val deviceId: String) : Overlay
}

data class Pomo(val total: Int = 25, val remaining: Int = 1500, val running: Boolean = false, val breakMode: Boolean = false, val focusTotal: Int = 25)

class Model(val api: MayaApi, val flasher: MayaFlasher?) {
    var signedIn by mutableStateOf(api.signedIn)
    var screen by mutableStateOf(Screen.Home)
    /** True in the browser version. */
    var web = false
    val setup = SetupFlow(this)
    var devices by mutableStateOf<List<DeviceDto>>(emptyList())
    var selectedId by mutableStateOf<String?>(null)
    val photos = Photos()
    var userName by mutableStateOf(api.userName)
    var userVerified by mutableStateOf(true)
    var profileNote by mutableStateOf<String?>(null)
    var profileBusy by mutableStateOf(false)

    private suspend fun syncPhotos() {
        for (d in devices) photos.sync("dev:${d.id}", d.photoVersion) { api.photo("/devices/${d.id}/photo") }
        (api.me() as? Outcome.Ok)?.value?.let { me ->
            userName = me.fullName.ifBlank { userName }; userVerified = me.emailVerified
            photos.sync("user", me.photoVersion) { api.photo("/auth/me/photo") }
        }
    }

    private fun <T> done(r: Outcome<T>, ok: String): T? = when (r) {
        is Outcome.Ok -> { profileNote = ok; r.value }
        is Outcome.Fail -> { if (r.unauthorized) signedIn = false else profileNote = r.message; null }
    }

    suspend fun pickProfilePhoto() {
        val raw = pickImageRaw() ?: return
        overlay = Overlay.EditProfile(raw)
    }
    /** The pictures as first chosen, and how they were placed, so placing them again starts from the whole picture. */
    val originals = HashMap<String, Pair<ByteArray, Tf>>()
    fun adjustProfilePhoto() {
        val o = originals["user"]
        overlay = if (o != null) Overlay.EditProfile(o.first, o.second) else photos.bytesOf("user")?.let { Overlay.EditProfile(it) }
    }
    suspend fun saveEditedProfilePhoto(bytes: ByteArray, source: ByteArray, tf: Tf) {
        originals["user"] = source to tf
        overlay = null
        profileBusy = true; profileNote = null
        done(api.uploadPhoto("/auth/me/photo", bytes), "Profile picture updated.")?.let { photos.put("user", it, bytes) }
        profileBusy = false
    }
    suspend fun removeProfilePhoto() {
        profileBusy = true; profileNote = null
        if (done(api.deletePhoto("/auth/me/photo"), "Profile picture removed.") != null) photos.drop("user")
        profileBusy = false
    }
    var overlay by mutableStateOf<Overlay?>(null)

    /** Words under the "Add a Maya" dialog's check button. */
    var addNote by mutableStateOf<String?>(null)
    suspend fun checkForNewMaya() {
        val before = devices.map { it.id }.toSet()
        addNote = "Looking…"
        load()
        val fresh = devices.filter { it.id !in before }
        addNote = if (fresh.isNotEmpty()) "Found ${fresh.joinToString { it.name.ifBlank { "a new Maya" } }}. It is on your list now." else "No new Maya yet. Finish the setup on your phone, then check again."
        if (fresh.isNotEmpty()) { selectedId = fresh.first().id; overlay = null }
    }

    /** The camera button: a menu when the Maya already has a picture, else straight to choosing one. */
    suspend fun cameraButton(id: String) {
        if (photos.bytesOf("dev:$id") != null) overlay = Overlay.Menu(id) else chooseDevicePhoto(id)
    }
    suspend fun chooseDevicePhoto(id: String) {
        overlay = null
        val raw = pickImageRaw() ?: return
        overlay = Overlay.Edit(id, raw, null, true)
    }
    fun adjustDevicePhoto(id: String) {
        val key = "dev:$id"
        overlay = photos.bytesOf(key)?.let { Overlay.Edit(id, it, photos.tfOf(key), false) }
    }
    fun viewDevicePhoto(id: String) { overlay = Overlay.View(id) }
    /** The whole picture goes to the server (only when it is a new one); where it sits stays on this computer. */
    suspend fun saveEditedDevicePhoto(id: String, source: ByteArray, tf: Tf, isNew: Boolean) {
        val key = "dev:$id"
        overlay = null
        if (isNew) {
            profileBusy = true; profileNote = null
            done(api.uploadPhoto("/devices/$id/photo", source), "Maya's picture updated.")?.let { v ->
                photos.put(key, v, source); devices = devices.map { if (it.id == id) it.copy(photoVersion = v) else it }
                photos.setTf(key, tf)
            }
            profileBusy = false
        } else photos.setTf(key, tf)
    }

    suspend fun pickDevicePhoto(id: String) {
        val bytes = pickImageForUpload() ?: return
        profileBusy = true; profileNote = null
        done(api.uploadPhoto("/devices/$id/photo", bytes), "Maya's picture updated.")?.let { v ->
            photos.put("dev:$id", v, bytes); devices = devices.map { if (it.id == id) it.copy(photoVersion = v) else it }
        }
        profileBusy = false
    }
    suspend fun saveName(name: String) {
        if (name.isBlank()) { profileNote = "Type your name first."; return }
        profileBusy = true; profileNote = null
        if (done(api.updateName(name), "Name saved.") != null) userName = name.trim()
        profileBusy = false
    }
    suspend fun changePassword(cur: String, new: String): Boolean {
        if (new.length < 8) { profileNote = "The new password needs at least 8 characters."; return false }
        profileBusy = true; profileNote = null
        val ok = done(api.changePassword(cur, new), "Password changed.") != null
        profileBusy = false
        return ok
    }

    val love: LoveModel = LoveModel(api) { signedIn = false }
    var stats by mutableStateOf<FocusStatsDto?>(null)
    val canGps = flasher != null // the desktop build can ask the computer for its position
    var loading by mutableStateOf(false)
    var statsLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    val selected: DeviceDto? get() = devices.firstOrNull { it.id == selectedId } ?: devices.firstOrNull()

    suspend fun load() {
        loading = true; error = null
        when (val r = api.devices()) {
            is Outcome.Ok -> { devices = r.value; if (selectedId == null || devices.none { it.id == selectedId }) selectedId = devices.firstOrNull()?.id }
            is Outcome.Fail -> { if (r.unauthorized) { signedIn = false } else error = r.message }
        }
        loading = false
        loadStats()
        syncPhotos()
    }

    suspend fun loadStats() {
        val id = selected?.id ?: run { stats = null; return }
        statsLoading = true
        when (val r = api.focusStats(id)) {
            is Outcome.Ok -> stats = r.value
            is Outcome.Fail -> if (r.unauthorized) signedIn = false
        }
        statsLoading = false
    }

    var moodNote by mutableStateOf<String?>(null)
    suspend fun setMood(mood: String) {
        val d = selected ?: return
        moodNote = null
        val before = devices
        devices = devices.map { if (it.id == d.id) it.copy(liveStatus = (it.liveStatus ?: LiveStatus()).copy(mood = mood)) else it }
        when (val r = api.sendMood(d.id, mood)) {
            is Outcome.Ok -> moodNote = "Maya now feels ${mood.lowercase()}."
            is Outcome.Fail -> { devices = before; if (r.unauthorized) signedIn = false else moodNote = r.message }
        }
    }

    // Focus timer per Maya, counted down here the way the phone app does (the robot counts on its own too).
    var pomos by mutableStateOf<Map<String, Pomo>>(emptyMap())
    fun pomoOf(id: String): Pomo = pomos[id] ?: Pomo()
    private fun putPomo(id: String, p: Pomo) { pomos = pomos + (id to p) }
    fun tick() {
        pomos.forEach { (id, p) ->
            if (!p.running) return@forEach
            val left = p.remaining - 1
            if (left > 0) putPomo(id, p.copy(remaining = left))
            else if (!p.breakMode) putPomo(id, Pomo(total = 5, remaining = 300, running = false, breakMode = true, focusTotal = p.focusTotal))
            else putPomo(id, Pomo(total = p.focusTotal, remaining = p.focusTotal * 60, running = false, breakMode = false, focusTotal = p.focusTotal))
        }
    }

    /** Sends [action] on the Focus screen; if Maya is on another screen she is moved there first. */
    private suspend fun onFocusScreen(d: DeviceDto): Boolean {
        val on = d.liveStatus?.screen.let { it.equals("POMO", true) || it.equals("FOCUS", true) }
        if (on) return true
        setScreen("POMO"); if (screenNote != null) return false
        kotlinx.coroutines.delay(650)
        return true
    }
    private fun fail(r: Outcome<Unit>) { if (r is Outcome.Fail) { if (r.unauthorized) signedIn = false else screenNote = r.message } }

    suspend fun setFocusMinutes(minutes: Int) {
        val d = selected ?: return
        screenNote = null
        val m = minutes.coerceIn(1, 180)
        if (!onFocusScreen(d)) return
        val r = api.sendPomo(d.id, "SET_TIME", m); fail(r)
        if (r is Outcome.Ok) putPomo(d.id, Pomo(total = m, remaining = m * 60, running = false, breakMode = false, focusTotal = m))
    }
    suspend fun pomoStart() {
        val d = selected ?: return
        screenNote = null
        val p = pomoOf(d.id)
        if (!onFocusScreen(d)) return
        val r = api.sendPomo(d.id, "START", p.total); fail(r)
        if (r is Outcome.Ok) putPomo(d.id, p.copy(running = true))
    }
    suspend fun pomoPause() {
        val d = selected ?: return
        screenNote = null
        val r = api.sendPomo(d.id, "PAUSE"); fail(r)
        if (r is Outcome.Ok) putPomo(d.id, pomoOf(d.id).copy(running = false))
    }
    suspend fun pomoReset() {
        val d = selected ?: return
        screenNote = null
        val p = pomoOf(d.id)
        val m = if (p.breakMode) 5 else p.total
        val r = api.sendPomo(d.id, "RESET", m); fail(r)
        if (r is Outcome.Ok) putPomo(d.id, p.copy(remaining = m * 60, running = false))
    }
    suspend fun pomoToggleBreak() {
        val d = selected ?: return
        screenNote = null
        val p = pomoOf(d.id)
        val toBreak = !p.breakMode
        val m = if (toBreak) 5 else p.focusTotal
        val r = api.sendPomo(d.id, if (toBreak) "BREAK" else "FOCUS", m); fail(r)
        if (r is Outcome.Ok) putPomo(d.id, Pomo(total = m, remaining = m * 60, running = false, breakMode = toBreak, focusTotal = p.focusTotal))
    }
    suspend fun launchGame(game: String) {
        val d = selected ?: return
        screenNote = null
        val before = devices
        devices = devices.map { if (it.id == d.id) it.copy(liveStatus = (it.liveStatus ?: LiveStatus()).copy(screen = "GAME")) else it }
        val r = api.sendGame(d.id, game)
        if (r is Outcome.Fail) { devices = before; fail(r) }
    }

    var screenNote by mutableStateOf<String?>(null)
    suspend fun setScreen(screen: String) {
        val d = selected ?: return
        screenNote = null
        val before = devices
        devices = devices.map { if (it.id == d.id) it.copy(liveStatus = (it.liveStatus ?: LiveStatus()).copy(screen = screen)) else it }
        when (val r = api.sendScreen(d.id, screen)) {
            is Outcome.Ok -> {}
            is Outcome.Fail -> { devices = before; if (r.unauthorized) signedIn = false else screenNote = r.message }
        }
    }

    suspend fun setLocation(p: PlaceDto): String? {
        val d = selected ?: return null
        return when (val r = api.setLocation(d.id, p)) {
            is Outcome.Ok -> { devices = devices.map { if (it.id == d.id) it.copy(locationCity = p.name, latitude = p.latitude, longitude = p.longitude) else it }; null }
            is Outcome.Fail -> { if (r.unauthorized) signedIn = false; r.message }
        }
    }

    fun select(d: DeviceDto) { selectedId = d.id; stats = null }
    fun signOut() { api.signOut(); signedIn = false; devices = emptyList(); stats = null; selectedId = null; screen = Screen.Home }
}

/** [web] picks the layout: a sidebar on the desktop, a floating bar along the top in the browser. */
@Composable
fun CompanionApp(web: Boolean) {
    UiTheme {
        val model = remember { Model(MayaApi(SessionStore()), platformFlasher()).also { it.web = web; Theming.mode = it.api.pref("theme") ?: "system" } }
        val scope = rememberCoroutineScope()
        LaunchedEffect(model.signedIn) { if (model.signedIn) model.load() }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); model.tick() } }
        LaunchedEffect(model.selectedId) { if (model.signedIn) model.loadStats() }
        androidx.compose.runtime.CompositionLocalProvider(LocalPhotos provides model.photos) {
        Landscape(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val win = when { maxWidth < 600.dp -> WinSize.Compact; maxWidth < 1000.dp -> WinSize.Medium; else -> WinSize.Expanded }
                androidx.compose.runtime.CompositionLocalProvider(LocalWin provides win) {
                    if (model.signedIn) ScheduleRunner(model)
                    if (!model.signedIn) LoginScreen(model, web, onDone = { model.signedIn = true })
                    else when {
                        win == WinSize.Compact -> CompactShell(model, web)
                        win == WinSize.Medium -> DesktopShell(model, rail = true)
                        web -> WebShell(model)
                        else -> DesktopShell(model, rail = false)
                    }
                    model.overlay?.let { PhotoOverlays(model, it) }
                }
            }
        }
        }
    }
}

@Composable
private fun DesktopShell(model: Model, rail: Boolean) {
    val pad = if (rail) 8.dp else 14.dp
    Row(Modifier.fillMaxSize().padding(pad).clip(RoundedCornerShape(if (rail) 28.dp else 36.dp)).background(Pal.Panel)) {
        Column(Modifier.width(if (rail) 72.dp else 232.dp).fillMaxHeight().padding(horizontal = if (rail) 10.dp else 14.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = if (rail) Alignment.CenterHorizontally else Alignment.Start) {
            Row(Modifier.padding(start = if (rail) 0.dp else 10.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Logo(if (rail) 34 else 38); if (!rail) T("MAYA", 24.sp, FontWeight.Bold) }
            Screen.entries.forEach { s -> if (s != Screen.Settings) NavItem(s, model.screen == s, rail) { model.screen = s } }
            Spacer(Modifier.weight(1f))
            NavItem(Screen.Settings, model.screen == Screen.Settings, rail) { model.screen = Screen.Settings }
            if (rail) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable { model.signOut() }, contentAlignment = Alignment.Center) { Icon(Ic.Out, 20.dp, Pal.Bad) }
                UserAvatar(model, 40.dp)
            } else {
                Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { model.signOut() }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(Ic.Out, 18.dp, Pal.Bad); T("Sign out", 14.sp, FontWeight.SemiBold, Pal.Bad) }
                Row(Modifier.fillMaxWidth().clip(CircleShape).background(Pal.Card).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UserAvatar(model, 36.dp)
                    Column { T(model.userName.ifBlank { "You" }, 13.5.sp, FontWeight.Bold, maxLines = 1); T(model.api.userEmail, 11.5.sp, color = Pal.Dim, maxLines = 1) }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) { Content(model, web = false) }
    }
}

/** A narrow window or a phone browser: a slim top bar, the page, and the pages as tabs along the bottom. */
@Composable
private fun CompactShell(model: Model, web: Boolean) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Logo(32); T("MAYA", 20.sp, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            UserAvatar(model, 34.dp)
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { model.signOut() }, contentAlignment = Alignment.Center) { Icon(Ic.Out, 19.dp, Pal.Bad) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { Content(model, web) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).clip(RoundedCornerShape(26.dp)).background(Pal.Panel).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Screen.entries.filter { web.not() || it != Screen.Update }.forEach { s ->
                val on = model.screen == s
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (on) Pal.Ink else Color.Transparent).clickable { model.screen = s }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                ) { Icon(s.icon, 20.dp, if (on) Pal.OnInk else Pal.Dim); T(s.title, 10.5.sp, FontWeight.SemiBold, if (on) Pal.OnInk else Pal.Dim, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun WebShell(model: Model) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 28.dp, vertical = 16.dp).fillMaxWidth().clip(CircleShape).background(Pal.Panel).padding(start = 20.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Logo(34); Spacer(Modifier.width(8.dp)); T("MAYA", 22.sp, FontWeight.Bold); Spacer(Modifier.width(16.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Screen.entries.filter { it != Screen.Update }.forEach { s -> NavTab(s, model.screen == s) { model.screen = s } }
            }
            UserAvatar(model, 40.dp)
            Row(Modifier.clip(CircleShape).clickable { model.signOut() }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Ic.Out, 16.dp, Pal.Bad); T("Sign out", 13.5.sp, FontWeight.SemiBold, Pal.Bad) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { Content(model, web = true) }
    }
}

/** The signed-in person: their picture if they set one, else their initial. */
@Composable
fun UserAvatar(model: Model, size: androidx.compose.ui.unit.Dp) {
    val photo = model.photos.of("user")
    Box(Modifier.size(size).clip(CircleShape).background(Pal.Lime), contentAlignment = Alignment.Center) {
        if (photo != null) androidx.compose.foundation.Image(photo, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else T(model.userName.take(1).uppercase().ifBlank { "M" }, (size.value * .4f).sp, FontWeight.Bold, Pal.OnLime)
    }
}

@Composable
private fun Logo(size: Int = 38) { MayaLogo(size.dp) }

@Composable
private fun NavItem(s: Screen, on: Boolean, rail: Boolean = false, onClick: () -> Unit) {
    if (rail) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (on) Pal.Ink else Color.Transparent).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(s.icon, 20.dp, if (on) Pal.OnInk else Pal.Dim) }
        return
    }
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(if (on) Pal.Ink else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { Icon(s.icon, 18.dp, if (on) Pal.OnInk else Pal.Dim); T(s.title, 14.sp, FontWeight.SemiBold, if (on) Pal.OnInk else Pal.Dim) }
}

@Composable
private fun NavTab(s: Screen, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (on) Pal.Ink else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { Icon(s.icon, 17.dp, if (on) Pal.OnInk else Pal.Dim); T(s.title, 14.sp, FontWeight.SemiBold, if (on) Pal.OnInk else Pal.Dim) }
}

/** The screen's own scroll, a big title, the Maya pills, then the page. */
@Composable
private fun Content(model: Model, web: Boolean) {
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 820.dp
        val win = LocalWin.current
        val hPad = when (win) { WinSize.Compact -> 14.dp; WinSize.Medium -> 22.dp; else -> 30.dp }
        val vPad = when (win) { WinSize.Compact -> 12.dp; WinSize.Medium -> 20.dp; else -> 26.dp }
        Column(Modifier.fillMaxSize().let { if (model.screen == Screen.Love) it else it.verticalScroll(rememberScrollState()) }.padding(horizontal = hPad, vertical = vPad), verticalArrangement = Arrangement.spacedBy(if (win == WinSize.Compact) 14.dp else 18.dp)) {
            val title = if (model.screen == Screen.Home && web) "Good morning, ${model.userName.substringBefore(' ')}" else model.screen.title
            val sel = model.selected
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    T(title, when (win) { WinSize.Compact -> 28.sp; WinSize.Medium -> 34.sp; else -> 40.sp }, FontWeight.Bold, spacing = (-1.2).sp, maxLines = 2)
                    T(subtitle(model), if (win == WinSize.Compact) 12.5.sp else 14.sp, color = Pal.Dim)
                }
                if (win == WinSize.Compact) Box(Modifier.size(42.dp).clip(CircleShape).background(Pal.Card).clickable { scope.launch { model.load() } }, contentAlignment = Alignment.Center) { Icon(Ic.Refresh, 18.dp) }
                else Btn("Refresh", { scope.launch { model.load() } }, dark = false, icon = Ic.Refresh)
            }
            if (model.devices.isEmpty() && model.loading && model.screen != Screen.Settings) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(3) { Skel(Modifier.size(width = 150.dp, height = 48.dp), 24.dp) } }
            }
            if (model.devices.isNotEmpty() && model.screen != Screen.Settings) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    model.devices.forEach { d -> MayaPill(d, d.id == sel?.id) { model.select(d) } }
                    AddPill { model.overlay = Overlay.AddMaya }
                }
            }
            if (model.devices.isEmpty() && !model.loading && model.screen != Screen.Settings && model.screen != Screen.Update) AddPill("Add a Maya") { model.overlay = Overlay.AddMaya }
            model.error?.let { T(it, 13.sp, color = Pal.Bad) }
            when (model.screen) {
                Screen.Home -> HomeScreen(model, wide)
                Screen.Love -> Box(Modifier.weight(1f).fillMaxWidth()) { LoveScreen(model, wide) }
                Screen.Stats -> StatsScreen(model, wide)
                Screen.Inbox -> InboxScreen()
                Screen.Update -> UpdateScreen(model)
                Screen.Settings -> SettingsScreen(model, web, wide)
            }
            if (model.screen != Screen.Love) Spacer(Modifier.height(24.dp))
        }
    }
}

private fun subtitle(m: Model): String {
    val d = m.selected
    return when (m.screen) {
        Screen.Home -> if (d == null) (if (m.loading) "Loading your Mayas…" else "No Maya on this account yet") else "${d.name} is ${if (d.isOnline) "online" else "offline"}"
        Screen.Love -> "Hugs and notes for someone you miss"
        Screen.Stats -> "Every day you focus fills a square"
        Screen.Inbox -> "News from Maya"
        Screen.Update -> "Keep your Maya up to date over USB-C"
        Screen.Settings -> "Your account and this app"
    }
}

// ── sign in ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun LoginScreen(model: Model, web: Boolean, onDone: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf("login") }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (busy || email.isBlank() || pass.isBlank()) return
        busy = true; err = null
        scope.launch {
            when (val r = model.api.login(email, pass)) { is Outcome.Ok -> onDone(); is Outcome.Fail -> err = r.message }
            busy = false
        }
    }
    val compact = LocalWin.current == WinSize.Compact
    Box(Modifier.fillMaxSize().let { if (compact) it.verticalScroll(rememberScrollState()) else it }, contentAlignment = Alignment.Center) {
        val form: @Composable (Modifier, Dp) -> Unit = { mod, pad ->
            Column(mod.padding(pad), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                if (compact) Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Logo(); T("MAYA", 26.sp, FontWeight.Bold) }
                if (mode != "login") AuthExtra(model, mode, email, { m, n, e -> mode = m; notice = n; err = null; if (e.isNotBlank()) email = e }, onDone)
                else {
                    T("Sign in", 32.sp, FontWeight.Bold, spacing = (-.8).sp)
                    notice?.let { T(it, 13.sp, color = Pal.Dim) }
                    Field("Email", email, { email = it })
                    Field("Password", pass, { pass = it }, password = true, onEnter = ::submit)
                    err?.let { T(it, 13.sp, color = Pal.Bad) }
                    Btn(if (busy) "Signing in…" else "Sign in", ::submit, Modifier.fillMaxWidth(), enabled = !busy && email.isNotBlank() && pass.isNotBlank())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        T("Forgot password?", 13.sp, FontWeight.SemiBold, Pal.Dim, Modifier.clickable { mode = "forgot"; notice = null; err = null })
                        T("Create account", 13.sp, FontWeight.SemiBold, Pal.Ink, Modifier.clickable { mode = "register"; notice = null; err = null })
                    }
                    T("A new Maya is added after you sign in: with Bluetooth from the phone app, or from Chrome or Edge here.", 12.sp, color = Pal.Dim, lineHeight = 17.sp)
                }
            }
        }
        if (compact) form(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(30.dp)).background(Pal.Card), 24.dp)
        else Row(Modifier.widthIn(max = 940.dp).fillMaxWidth().padding(24.dp).height(540.dp).clip(RoundedCornerShape(36.dp)).background(Pal.Card)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(Brush.linearGradient(listOf(Color(0xFF0E0F10), Color(0xFF2A2D31)))).padding(44.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Logo(); T("MAYA", 26.sp, FontWeight.Bold, Color.White) }
                Column(Modifier.align(Alignment.CenterStart), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T(if (web) "Your Maya, from any browser." else "Your Maya, on your computer.", 38.sp, FontWeight.Bold, Color.White, spacing = (-1.2).sp, lineHeight = 42.sp)
                    T("Sign in with the same account as your phone app.", 14.sp, color = Color.White.copy(alpha = .7f))
                }
            }
            form(Modifier.weight(1f).fillMaxHeight(), 44.dp)
        }
    }
}

@Composable
fun Field(hint: String, value: String, onChange: (String) -> Unit, password: Boolean = false, onEnter: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Pal.Sunk).padding(horizontal = 18.dp, vertical = 16.dp)) {
        if (value.isEmpty()) T(hint, 14.sp, color = Pal.Faint)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(fontFamily = LocalUiFont.current, fontSize = 14.sp, color = Pal.Ink),
            cursorBrush = SolidColor(Pal.Ink),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onEnter?.invoke() }, onGo = { onEnter?.invoke() }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
        )
    }
}
