package com.mediumdev.tvremote.sony

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

data class BraviaApp(val title: String, val uri: String, val icon: String)
data class BraviaInput(val title: String, val label: String, val uri: String, val connected: Boolean)
data class BraviaSession(val cookie: String, val until: Long)

class NotRegistered : IOException("Not registered")

/**
 * Sony's own control API, which BRAVIA televisions answer on port 80 besides Google's remote
 * service. It adds the exact volume, the list of apps with their banners, HDMI inputs, the sound
 * output and turning only the picture off. Everything blocks: call it off the main thread.
 */
class Bravia(private val host: String, private val clientId: String, private val nickname: String, var cookie: String?) {

    // ------------------------------------------------------------ registering

    /** Asks to be registered: the TV shows a four-digit code. A session when it already knows this phone. */
    fun register(code: String? = null): BraviaSession? {
        val me = JSONObject().put("clientid", clientId).put("nickname", nickname).put("level", "private")
        val functions = JSONArray().put(JSONObject().put("value", "yes").put("function", "WOL"))
        val body = envelope("actRegister", "1.0", me, functions)
        val request = post("accessControl")
        if (code != null) request.setRequestProperty(
            "Authorization", "Basic " + Base64.getEncoder().encodeToString(":$code".toByteArray())
        )
        request.write(body)
        // (Older systems throw on a 401 that names no way to sign in.)
        val status = try { request.responseCode } catch (_: IOException) { 401 }
        if (status == 401) return null
        if (status != 200) throw IOException("The TV answered $status")
        val answer = JSONObject(request.inputStream.use { it.readBytes() }.decodeToString())
        if (answer.has("error")) throw IOException(answer.getJSONArray("error").optString(1))
        val set = request.headerFields.entries.firstOrNull { it.key.equals("Set-Cookie", true) }?.value
            ?.firstOrNull { it.startsWith("auth=") } ?: throw IOException("No session")
        val seconds = Regex("(?i)max-age=(\\d+)").find(set)?.groupValues?.get(1)?.toLongOrNull() ?: 1_209_600
        return BraviaSession(set.substringBefore(';'), System.currentTimeMillis() + seconds * 1000).also { cookie = it.cookie }
    }

    // ------------------------------------------------------------ apps and inputs

    fun apps(): List<BraviaApp> = call("appControl", "getApplicationList").getJSONArray(0).objects().map {
        BraviaApp(it.optString("title").trim(), it.getString("uri"), it.optString("icon"))
    }

    fun open(app: String) { call("appControl", "setActiveApp", "1.0", JSONObject().put("uri", app)) }

    fun inputs(): List<BraviaInput> = call("avContent", "getCurrentExternalInputsStatus", "1.1").getJSONArray(0).objects()
        .filter { !it.getString("uri").startsWith("extInput:cec") }
        .map { BraviaInput(it.optString("title"), it.optString("label"), it.getString("uri"), it.optBoolean("connection")) }

    fun show(input: String) { call("avContent", "setPlayContent", "1.0", JSONObject().put("uri", input)) }

    // ------------------------------------------------------------ sound and picture

    fun volume(level: Int) {
        call("audio", "setAudioVolume", "1.0", JSONObject().put("target", "speaker").put("volume", level.toString()))
    }

    fun output(): String = call("audio", "getSoundSettings", "1.1", JSONObject().put("target", "outputTerminal"))
        .getJSONArray(0).getJSONObject(0).optString("currentValue")

    fun output(value: String) {
        val setting = JSONObject().put("target", "outputTerminal").put("value", value)
        call("audio", "setSoundSettings", "1.1", JSONObject().put("settings", JSONArray().put(setting)))
    }

    /** "off", "low", "high" or "pictureOff". */
    fun saving(): String = call("system", "getPowerSavingMode").getJSONObject(0).optString("mode")
    fun saving(mode: String) { call("system", "setPowerSavingMode", "1.0", JSONObject().put("mode", mode)) }

    fun power(on: Boolean) { call("system", "setPowerStatus", "1.0", JSONObject().put("status", on)) }

    fun mac(): String = call("system", "getSystemInformation").getJSONObject(0).optString("macAddr")

    // ------------------------------------------------------------ the wire

    private fun call(service: String, method: String, version: String = "1.0", vararg params: Any): JSONArray {
        val request = post(service)
        cookie?.let { request.setRequestProperty("Cookie", it) }
        request.write(envelope(method, version, *params))
        val status = try { request.responseCode } catch (_: IOException) { 401 }
        if (status == 401 || status == 403) throw NotRegistered()
        val stream = if (status < 400) request.inputStream else request.errorStream ?: throw IOException("The TV answered $status")
        val answer = JSONObject(stream.use { it.readBytes() }.decodeToString())
        answer.optJSONArray("error")?.let {
            if (it.optInt(0) == 401 || it.optInt(0) == 403) throw NotRegistered()
            throw IOException("$method: ${it.optString(1)}")
        }
        return answer.optJSONArray("result") ?: JSONArray()
    }

    private fun post(service: String) = request(host, service)

    companion object {
        /** The model when the TV at this address is a BRAVIA that can be controlled, else null. */
        fun model(host: String): String? = runCatching {
            val request = request(host, "system", 1800)
            request.write(envelope("getInterfaceInformation", "1.0"))
            if (request.responseCode != 200) return null
            val info = JSONObject(request.inputStream.use { it.readBytes() }.decodeToString()).getJSONArray("result").getJSONObject(0)
            info.optString("modelName").takeIf { info.optString("productName") == "BRAVIA" }
        }.getOrNull()

        private fun request(host: String, service: String, timeout: Int = 5000): HttpURLConnection {
            val address = if (':' in host) "[$host]" else host
            return (URL("http://$address/sony/$service").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeout
                readTimeout = timeout
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }

        private fun envelope(method: String, version: String, vararg params: Any) = JSONObject()
            .put("method", method).put("id", 1).put("version", version)
            .put("params", JSONArray().apply { params.forEach { put(it) } }).toString()

        private fun HttpURLConnection.write(body: String) = outputStream.use { it.write(body.toByteArray()) }
        private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    }
}
