package com.xentoryxlabs.mayacompanion

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the Bluetooth link to a nearby Maya gives after the key exchange. [approval] is only there for a Maya that already has an owner. */
data class BleHello(val deviceId: String, val edition: String?, val sas: String, val approval: BleApprovalInfo?)
data class BleApprovalInfo(val devicePub: String, val phonePub: String, val nonce: String, val reveal: String, val robotProof: String)
data class WifiNet(val ssid: String, val rssi: Int, val secure: Boolean)
enum class WifiResult { Ok, Wrong, Failed }
class BleException(message: String) : Exception(message)
/** A Maya found nearby by the computer itself ([id] is what to pass to start). */
data class NearbyMaya(val id: String, val label: String, val rssi: Int)

/** Setup over Bluetooth (the same "nearby" pairing as the phone app). Only where the browser or computer has Bluetooth. */
interface MayaBle {
    /** Mayas found nearby, for the app to show a list. Null where the browser shows its own chooser. */
    suspend fun nearby(): List<NearbyMaya>? = null
    /** Links up with the Maya chosen from [nearby] (or, in a browser, chosen in its own window) and swaps keys. Returns the 6-digit code that Maya shows too. */
    suspend fun start(pick: String? = null): BleHello
    /** For a Maya that is already yours: the server's proof, taken by Maya in place of pressing T1. */
    suspend fun ownerProof(proof: String)
    /** Waits for T1 on Maya (or the owner proof) and returns her claim code. */
    suspend fun awaitConfirm(): String
    suspend fun networks(): List<WifiNet>
    suspend fun sendWifi(ssid: String, password: String, name: String): WifiResult
    fun close()
}

/** Null where Bluetooth cannot be used (the desktop app, Firefox, a page without https). */
expect fun platformBle(): MayaBle?

/** Opens an address in the person's own browser. */
expect fun openUrl(url: String)

// The Bluetooth code (maya-ble.js) answers with JSON text: {"ok":true,...} or {"err":"words for the person"}.
private val bleJson = Json { ignoreUnknownKeys = true }

internal fun bleObj(text: String): JsonObject {
    val o = bleJson.parseToJsonElement(text).jsonObject
    o["err"]?.jsonPrimitive?.content?.let { throw BleException(it) }
    return o
}

internal fun parseHello(text: String): BleHello {
    val o = bleObj(text)
    val ap = (o["approval"] as? JsonObject)
    return BleHello(
        o["deviceId"]!!.jsonPrimitive.content, o["edition"]?.jsonPrimitive?.content?.takeIf { it != "null" }, o["sas"]!!.jsonPrimitive.content,
        ap?.let { BleApprovalInfo(it["devicePub"]!!.jsonPrimitive.content, it["phonePub"]!!.jsonPrimitive.content, it["nonce"]!!.jsonPrimitive.content, it["reveal"]!!.jsonPrimitive.content, it["robotProof"]!!.jsonPrimitive.content) },
    )
}
internal fun parseClaim(text: String): String = bleObj(text)["claimCode"]!!.jsonPrimitive.content
internal fun parseNetworks(text: String): List<WifiNet> =
    bleObj(text)["networks"]!!.jsonArray.map { WifiNet(it.jsonObject["ssid"]!!.jsonPrimitive.content, it.jsonObject["rssi"]!!.jsonPrimitive.int, it.jsonObject["secure"]!!.jsonPrimitive.boolean) }
internal fun parseWifi(text: String): WifiResult =
    when (bleObj(text)["status"]!!.jsonPrimitive.content) { "ok" -> WifiResult.Ok; "wrong" -> WifiResult.Wrong; else -> WifiResult.Failed }
