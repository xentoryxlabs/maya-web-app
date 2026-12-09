package com.xentoryxlabs.mayacompanion

import kotlinx.coroutines.await
import kotlin.js.Promise

private fun jsSupported(): Boolean = js("typeof window.mayaBleSupported === 'function' && window.mayaBleSupported()")
private fun jsStart(): Promise<JsString> = js("window.mayaBleStart()")
private fun jsProof(p: String): Promise<JsString> = js("window.mayaBleOwnerProof(p)")
private fun jsConfirm(): Promise<JsString> = js("window.mayaBleAwaitConfirm()")
private fun jsNetworks(): Promise<JsString> = js("window.mayaBleNetworks()")
private fun jsSend(ssid: String, pass: String, name: String): Promise<JsString> = js("window.mayaBleSendWifi(ssid, pass, name)")
private fun jsClose(): Boolean = js("window.mayaBleClose()")
private fun jsOpen(u: String): JsAny? = js("window.open(u, '_blank')")

actual fun platformBle(): MayaBle? = if (runCatching { jsSupported() }.getOrDefault(false)) WebBle else null
actual fun openUrl(url: String) { runCatching { jsOpen(url) } }

private object WebBle : MayaBle {
    override suspend fun start(pick: String?): BleHello = parseHello(jsStart().await<JsString>().toString())
    override suspend fun ownerProof(proof: String) { bleObj(jsProof(proof).await<JsString>().toString()) }
    override suspend fun awaitConfirm(): String = parseClaim(jsConfirm().await<JsString>().toString())
    override suspend fun networks(): List<WifiNet> = runCatching { parseNetworks(jsNetworks().await<JsString>().toString()) }.getOrDefault(emptyList())
    override suspend fun sendWifi(ssid: String, password: String, name: String): WifiResult = parseWifi(jsSend(ssid, password, name).await<JsString>().toString())
    override fun close() { runCatching { jsClose() } }
}
