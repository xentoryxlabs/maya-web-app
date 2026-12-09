package com.xentoryxlabs.mayacompanion

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Same server and same shapes as the Android app (api.themaya.site); only what the desktop/web app shows.

const val API_URL = "https://api.themaya.site"
/** The website that serves firmware files (only to chips registered at the factory). */
const val SITE_URL = "https://themaya.site"

@Serializable data class LoginRequest(val email: String, val password: String, val deviceInfo: String)
@Serializable data class UserDto(val id: String, val email: String, val fullName: String, val emailVerified: Boolean = true)
@Serializable data class AuthResponse(val user: UserDto, val accessToken: String, val refreshToken: String)
@Serializable data class LocationRequest(val city: String, val latitude: Double, val longitude: Double)
@Serializable data class RefreshRequest(val refreshToken: String)
@Serializable data class RefreshResponse(val accessToken: String, val refreshToken: String)

@Serializable
data class LiveStatus(val rssi: Int? = null, val mood: String? = null, val screen: String? = null, val fwVersion: String? = null)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val fwVersion: String = "1.0.0",
    val isOnline: Boolean = false,
    val lastSeenAt: String? = null,
    val liveStatus: LiveStatus? = null,
    val edition: String? = null,
    val photoVersion: String? = null,
    val permissionLevel: String? = null,
    val locationCity: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

@Serializable
data class FocusStatsDto(
    val focusMinutesToday: Int = 0,
    val streakDays: Int = 0,
    val totalFocusHours: Double = 0.0,
    val completedSessions: Int = 0,
    val weekMinutes: List<Int> = emptyList(),
    val lastWeekMinutes: Int = 0,
    val dayMinutes: Map<String, Int> = emptyMap(),
)

@Serializable data class PlaceDto(val name: String, val latitude: Double, val longitude: Double, val country: String? = null, val admin1: String? = null) {
    val label: String get() = listOfNotNull(name, admin1, country).distinct().joinToString(", ")
}
@Serializable data class GeoResponse(val results: List<PlaceDto>? = null)

@Serializable data class ReverseDto(val city: String? = null, val locality: String? = null, val principalSubdivision: String? = null, val countryName: String? = null)
@Serializable data class CurrentWx(@kotlinx.serialization.SerialName("temperature_2m") val temp: Double? = null, @kotlinx.serialization.SerialName("weather_code") val code: Int? = null)
@Serializable data class WxResponse(val current: CurrentWx? = null)

// ── Love (Maya Bond): the same endpoints as the phone app ──
@Serializable data class BondSideDto(val deviceId: String, val name: String = "", val edition: String? = null, val isOnline: Boolean = false, val mood: String? = null, val city: String? = null, val utcOffsetMin: Int? = null)
@Serializable data class BondDto(
    val id: String, val since: String, val daysTogether: Int = 0, val anniversary: String? = null, val meetupAt: String? = null, val daysToMeetup: Int? = null,
    val streak: Int = 0, val bestStreak: Int = 0, val touchedToday: Boolean = false, val partnerTouchedToday: Boolean = false, val me: BondSideDto, val partner: BondSideDto,
)
@Serializable data class NoteDto(val id: String, val fromMe: Boolean, val text: String, val createdAt: String, val deliveredAt: String? = null, val readAt: String? = null)
@Serializable data class TouchLogDto(val id: String, val fromMe: Boolean, val together: Boolean = false, val createdAt: String)
@Serializable data class InviteDto(val code: String, val expiresAt: String)
@Serializable data class JoinRequest(val code: String)
@Serializable data class TouchDto(val together: Boolean = false, val streak: Int = 0)
@Serializable data class NoteRequest(val text: String)
/** No defaults on purpose: both fields are always sent, so a null clears that date. */
@Serializable data class BondPatchRequest(val anniversary: String?, val meetupAt: String?)

@Serializable data class MeDto(val id: String = "", val email: String = "", val fullName: String = "", val emailVerified: Boolean = true, val photoVersion: String? = null)
@Serializable data class PhotoVersionDto(val photoVersion: String)
@Serializable data class NameRequest(val fullName: String)
@Serializable data class PasswordRequest(val currentPassword: String, val newPassword: String)

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Fail(val message: String, val unauthorized: Boolean = false) : Outcome<Nothing>
}

class MayaApi(private val store: SessionStore, private val base: String = API_URL) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = HttpClient { install(ContentNegotiation) { json(json) }; install(io.ktor.client.plugins.HttpTimeout) { requestTimeoutMillis = 20000; connectTimeoutMillis = 10000 } }
    private val refreshLock = Mutex()

    val signedIn: Boolean get() = store.get("refresh") != null
    val userName: String get() = store.get("name") ?: ""
    val userEmail: String get() = store.get("email") ?: ""
    fun pref(key: String): String? = store.get("pref.$key")
    fun setPref(key: String, value: String?) = store.put("pref.$key", value)

    suspend fun login(email: String, password: String): Outcome<Unit> = try {
        val res = client.post("$base/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(email.trim(), password, "MAYA Desktop Companion"))
        }
        if (res.status.isSuccess()) {
            val a = res.body<AuthResponse>()
            store.put("access", a.accessToken); store.put("refresh", a.refreshToken)
            store.put("name", a.user.fullName); store.put("email", a.user.email)
            Outcome.Ok(Unit)
        } else Outcome.Fail(if (res.status.value == 401 || res.status.value == 400) "Email or password is not right." else "The server said ${res.status.value}. Try again.")
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e;
        Outcome.Fail("Could not reach the server. Check your internet. (If you are on the web version, the server may not allow browsers yet.)")
    }

    fun signOut() { listOf("access", "refresh", "name", "email").forEach { store.put(it, null) } }

    /** One refresh at a time, so the server (which rotates refresh tokens) never sees the same one twice. */
    private suspend fun refresh(refused: String?): Boolean = refreshLock.withLock {
        val current = store.get("access")
        if (current != null && current != refused) return true // another call already refreshed
        val rt = store.get("refresh") ?: return false
        return try {
            val res = client.post("$base/auth/refresh") { contentType(ContentType.Application.Json); setBody(RefreshRequest(rt)) }
            if (res.status.isSuccess()) {
                val r = res.body<RefreshResponse>()
                store.put("access", r.accessToken); store.put("refresh", r.refreshToken); true
            } else { if (res.status.value == 401 || res.status.value == 403) signOut(); false }
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; false }
    }

    private suspend fun authed(path: String): HttpResponse? {
        var token = store.get("access") ?: return null
        var res = client.get("$base$path") { header("Authorization", "Bearer $token") }
        if (res.status.value == 401 && refresh(token)) {
            token = store.get("access") ?: return null
            res = client.get("$base$path") { header("Authorization", "Bearer $token") }
        }
        return res
    }

    private suspend inline fun <reified T> getJson(path: String): Outcome<T> = try {
        val res = authed(path)
        when {
            res == null -> Outcome.Fail("Signed out.", unauthorized = true)
            res.status.isSuccess() -> Outcome.Ok(res.body<T>())
            res.status.value == 401 -> Outcome.Fail("Signed out.", unauthorized = true)
            else -> Outcome.Fail("The server said ${res.status.value}.")
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }

    suspend fun devices() = getJson<List<DeviceDto>>("/devices")
    suspend fun focusStats(deviceId: String) = getJson<FocusStatsDto>("/devices/$deviceId/focus-stats")

    // ── generic authorised call, with the one-at-a-time token refresh ──
    private suspend fun raw(method: io.ktor.http.HttpMethod, path: String, body: String? = null): HttpResponse? {
        var token = store.get("access") ?: return null
        suspend fun go(t: String) = client.request("$base$path") {
            this.method = method; header("Authorization", "Bearer $t")
            if (body != null) { contentType(ContentType.Application.Json); setBody(body) }
        }
        var res = go(token)
        if (res.status.value == 401 && refresh(token)) { token = store.get("access") ?: return null; res = go(token) }
        return res
    }

    private fun whyFailed(code: Int): String = when (code) {
        400 -> "That didn't work. Check it and try again."
        403 -> "You don't have permission for that."
        404 -> "Not found."
        409 -> "That can't be done right now."
        429 -> "Too many tries. Wait a moment."
        else -> "The server said $code."
    }

    private suspend inline fun <reified T> call(method: io.ktor.http.HttpMethod, path: String, body: String? = null): Outcome<T> = try {
        val res = raw(method, path, body)
        when {
            res == null || res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            res.status.isSuccess() -> Outcome.Ok(res.body<T>())
            else -> Outcome.Fail(whyFailed(res.status.value))
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }

    private suspend fun callUnit(method: io.ktor.http.HttpMethod, path: String, body: String? = null): Outcome<Unit> = try {
        val res = raw(method, path, body)
        when {
            res == null || res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            res.status.isSuccess() -> Outcome.Ok(Unit)
            else -> Outcome.Fail(whyFailed(res.status.value))
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }

    /** Ok(null) = this Maya is not paired with anyone. */
    suspend fun bond(id: String): Outcome<BondDto?> = try {
        val res = raw(io.ktor.http.HttpMethod.Get, "/devices/$id/bond")
        when {
            res == null || res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            res.status.value == 404 -> Outcome.Ok(null)
            res.status.isSuccess() -> Outcome.Ok(res.body<BondDto>())
            else -> Outcome.Fail(whyFailed(res.status.value))
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }
    suspend fun bondInvite(id: String) = call<InviteDto>(io.ktor.http.HttpMethod.Post, "/devices/$id/bond/invite")
    suspend fun bondJoin(id: String, code: String) = call<BondDto>(io.ktor.http.HttpMethod.Post, "/devices/$id/bond/join", """{"code":"$code"}""")
    suspend fun bondUnlink(id: String) = callUnit(io.ktor.http.HttpMethod.Delete, "/devices/$id/bond")
    suspend fun bondTouch(id: String) = call<TouchDto>(io.ktor.http.HttpMethod.Post, "/devices/$id/bond/touch")
    suspend fun bondNotes(id: String) = call<List<NoteDto>>(io.ktor.http.HttpMethod.Get, "/devices/$id/bond/notes")
    suspend fun bondTouches(id: String) = call<List<TouchLogDto>>(io.ktor.http.HttpMethod.Get, "/devices/$id/bond/touches")
    suspend fun bondSendNote(id: String, text: String) = call<NoteDto>(io.ktor.http.HttpMethod.Post, "/devices/$id/bond/notes", json.encodeToString(NoteRequest.serializer(), NoteRequest(text)))
    suspend fun bondDates(id: String, anniversary: String?, meetupAt: String?) =
        call<BondDto>(io.ktor.http.HttpMethod.Patch, "/devices/$id/bond", json.encodeToString(BondPatchRequest.serializer(), BondPatchRequest(anniversary, meetupAt)))

    // ── profile and pictures ──
    suspend fun me() = call<MeDto>(io.ktor.http.HttpMethod.Get, "/auth/me")
    suspend fun updateName(name: String): Outcome<Unit> {
        val r = callUnit(io.ktor.http.HttpMethod.Patch, "/auth/me", json.encodeToString(NameRequest.serializer(), NameRequest(name.trim())))
        if (r is Outcome.Ok) store.put("name", name.trim())
        return r
    }
    suspend fun changePassword(current: String, new: String) =
        callUnit(io.ktor.http.HttpMethod.Post, "/auth/change-password", json.encodeToString(PasswordRequest.serializer(), PasswordRequest(current, new)))

    /** A picture's bytes (profile: /auth/me/photo, a Maya: /devices/ID/photo), or null when there is none. */
    suspend fun photo(path: String): ByteArray? = try {
        val res = raw(io.ktor.http.HttpMethod.Get, path)
        if (res != null && res.status.isSuccess()) res.body<ByteArray>() else null
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }

    suspend fun uploadPhoto(path: String, jpeg: ByteArray): Outcome<String> = try {
        var token = store.get("access") ?: return Outcome.Fail("Signed out.", true)
        suspend fun go(t: String) = client.request("$base$path") {
            method = io.ktor.http.HttpMethod.Put; header("Authorization", "Bearer $t"); contentType(ContentType.Image.JPEG); setBody(jpeg)
        }
        var res = go(token)
        if (res.status.value == 401 && refresh(token)) { token = store.get("access") ?: return Outcome.Fail("Signed out.", true); res = go(token) }
        when {
            res.status.isSuccess() -> Outcome.Ok(res.body<PhotoVersionDto>().photoVersion)
            res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            res.status.value == 403 -> Outcome.Fail("Only the Maya's owner can change its picture.")
            res.status.value == 413 -> Outcome.Fail("The picture is larger than 1 MB.")
            else -> Outcome.Fail(whyFailed(res.status.value))
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not upload. Check your internet.") }

    suspend fun deletePhoto(path: String) = callUnit(io.ktor.http.HttpMethod.Delete, path)

    /** Tells Maya to show a mood (HAPPY, LOVE, SLEEPY, PLAYFUL, WELLNESS, SAD, ANNOYED, ANGRY): the same command as the phone app. */
    suspend fun sendMood(deviceId: String, mood: String) = command(deviceId, "MOOD", """{"mood":"$mood"}""", "change mood")
    /** screen: EYES, CLOCK, POMO (focus) or WEATHER; the same command as the phone app. */
    suspend fun sendScreen(deviceId: String, screen: String) = command(deviceId, "SCREEN", """{"screen":"$screen"}""", "change screen")

    /** Sets Maya's focus length (minutes), the same POMO command as the phone app. */
    suspend fun sendFocusMinutes(deviceId: String, minutes: Int) = command(deviceId, "POMO", """{"action":"SET_TIME","minutes":$minutes}""", "change the focus time")

    suspend fun sendPomo(deviceId: String, action: String, minutes: Int? = null) =
        command(deviceId, "POMO", if (minutes != null) """{"action":"$action","minutes":$minutes}""" else """{"action":"$action"}""", "control the timer")
    suspend fun sendGame(deviceId: String, game: String) = command(deviceId, "GAME", """{"game":"$game"}""", "start a game")

    private suspend fun command(deviceId: String, name: String, payload: String, what: String): Outcome<Unit> = try {
        var token = store.get("access") ?: return Outcome.Fail("Signed out.", true)
        suspend fun post(t: String) = client.post("$base/devices/$deviceId/command") {
            header("Authorization", "Bearer $t"); contentType(ContentType.Application.Json)
            setBody("""{"command":"$name","payload":$payload}""")
        }
        var res = post(token)
        if (res.status.value == 401 && refresh(token)) { token = store.get("access") ?: return Outcome.Fail("Signed out.", true); res = post(token) }
        when {
            res.status.isSuccess() -> Outcome.Ok(Unit)
            res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            res.status.value == 409 || res.status.value == 503 -> Outcome.Fail("Maya is offline right now, so she can't $what.")
            res.status.value == 400 -> Outcome.Fail("Too fast. Wait a second and try again.")
            else -> Outcome.Fail("The server said ${res.status.value}.")
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }

    /** City search (open-meteo geocoding, the same one the phone app uses). */
    suspend fun searchPlaces(query: String): Outcome<List<PlaceDto>> = try {
        val res = client.get("https://geocoding-api.open-meteo.com/v1/search") {
            url { parameters.append("name", query.trim()); parameters.append("count", "6"); parameters.append("language", "en"); parameters.append("format", "json") }
        }
        if (res.status.isSuccess()) Outcome.Ok(res.body<GeoResponse>().results ?: emptyList()) else Outcome.Fail("Search failed (${res.status.value}).")
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not search. Check your internet.") }

    /** A readable place for coordinates (the city name Maya will store). */
    suspend fun placeAt(lat: Double, lon: Double): PlaceDto {
        val fallback = PlaceDto("${(lat * 100).toInt() / 100.0}, ${(lon * 100).toInt() / 100.0}", lat, lon)
        return try {
            val r = client.get("https://api.bigdatacloud.net/data/reverse-geocode-client") {
                url { parameters.append("latitude", lat.toString()); parameters.append("longitude", lon.toString()); parameters.append("localityLanguage", "en") }
            }
            if (!r.status.isSuccess()) fallback else {
                val d = r.body<ReverseDto>()
                val name = d.city?.takeIf { it.isNotBlank() } ?: d.locality?.takeIf { it.isNotBlank() } ?: return fallback
                PlaceDto(name, lat, lon, d.countryName, d.principalSubdivision)
            }
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; fallback }
    }

    /** Right-now temperature and sky for a place (open-meteo, as the phone app). */
    suspend fun weather(lat: Double, lon: Double): CurrentWx? = try {
        val r = client.get("https://api.open-meteo.com/v1/forecast") {
            url { parameters.append("latitude", lat.toString()); parameters.append("longitude", lon.toString()); parameters.append("current", "temperature_2m,weather_code") }
        }
        if (r.status.isSuccess()) r.body<WxResponse>().current else null
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }

    /** Where this Maya lives, for her weather screen. */
    suspend fun setLocation(deviceId: String, p: PlaceDto): Outcome<Unit> = try {
        var token = store.get("access") ?: return Outcome.Fail("Signed out.", true)
        suspend fun post(t: String) = client.post("$base/devices/$deviceId/location") {
            header("Authorization", "Bearer $t"); contentType(ContentType.Application.Json)
            setBody(LocationRequest(p.name, p.latitude, p.longitude))
        }
        var res = post(token)
        if (res.status.value == 401 && refresh(token)) { token = store.get("access") ?: return Outcome.Fail("Signed out.", true); res = post(token) }
        when {
            res.status.isSuccess() -> Outcome.Ok(Unit)
            res.status.value == 401 -> Outcome.Fail("Signed out.", true)
            else -> Outcome.Fail("The server said ${res.status.value}.")
        }
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Outcome.Fail("Could not reach the server. Check your internet.") }

    /** Firmware download for the Update page: 204 = this chip may be flashed. */
    suspend fun firmwareCheck(deviceId: String): Int = try {
        client.get("$SITE_URL/api/firmware/check?device=$deviceId").status.value
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; -1 }

    suspend fun firmwarePart(name: String, deviceId: String): ByteArray? = try {
        val res = client.get("$SITE_URL/api/firmware/$name?device=$deviceId")
        if (res.status.isSuccess()) res.body<ByteArray>() else null
    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
}
