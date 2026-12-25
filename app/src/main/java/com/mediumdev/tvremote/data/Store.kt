package com.mediumdev.tvremote.data

import android.content.Context
import androidx.compose.runtime.Immutable
import com.mediumdev.tvremote.atv.Identity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Immutable
data class TvApp(val name: String, val link: String, val packageName: String = "", val icon: String = "", val pinned: Boolean = false) {
    /** A BRAVIA names an app "com.sony.dtv.<package>.<activity>". */
    fun isPackage(name: String) = packageName == name || link.startsWith("com.sony.dtv.$name.")
}
@Immutable
data class TvInput(val name: String, val uri: String, val connected: Boolean)

@Immutable
data class Tv(
    val id: String,
    val name: String,
    val host: String,
    /** Its name on the network, to find it again at another address. */
    val service: String = "",
    /** Its certificate when it was paired. */
    val pin: String = "",
    val sony: Boolean = false,
    val cookie: String = "",
    val cookieUntil: Long = 0,
    val mac: String = "",
    val apps: List<TvApp> = emptyList(),
    val inputs: List<TvInput> = emptyList()
)

enum class PadStyle { Swipe, Buttons }
enum class ThemeMode { System, Light, Dark, Black }

@Immutable
data class Settings(
    val pad: PadStyle = PadStyle.Swipe,
    val speed: Int = 1,
    val volumeLeft: Boolean = false,
    val volumeKeys: Boolean = true,
    val haptics: Boolean = true,
    val keepOn: Boolean = false,
    val lockScreen: Boolean = true,
    val theme: ThemeMode = ThemeMode.System
)

/** Everything the app remembers, on this phone only (and left out of backups: it holds the pairing). */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val folder = context.filesDir

    val identity: Identity by lazy {
        val key = File(folder, "phone.key")
        val certificate = File(folder, "phone.crt")
        runCatching { Identity.load(key.readBytes(), certificate.readBytes()) }.getOrElse {
            Identity.create().also { key.writeBytes(it.key.encoded); certificate.writeBytes(it.certificate.encoded) }
        }
    }

    /** How Sony's API knows this phone. */
    val clientId: String
        get() = prefs.getString("client", null) ?: "tvremote:${java.util.UUID.randomUUID()}".also { prefs.edit().putString("client", it).apply() }

    var tvs: List<Tv>
        get() = list("tvs") { readTv(it) }
        set(value) = put("tvs", value.map(::writeTv))

    var current: String
        get() = prefs.getString("current", "") ?: ""
        set(value) = prefs.edit().putString("current", value).apply()

    /** Texts sent to the TV lately, newest first. */
    var recent: List<String>
        get() = runCatching { JSONArray(prefs.getString("recent", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        set(value) = prefs.edit().putString("recent", JSONArray(value).toString()).apply()

    var sleepAt: Long
        get() = prefs.getLong("sleepAt", 0)
        set(value) = prefs.edit().putLong("sleepAt", value).apply()

    var settings: Settings
        get() = runCatching {
            val o = JSONObject(prefs.getString("settings", "{}")!!)
            val d = Settings()
            Settings(
                pad = PadStyle.entries.getOrElse(o.optInt("pad", d.pad.ordinal)) { d.pad },
                speed = o.optInt("speed", d.speed),
                volumeLeft = o.optBoolean("volumeLeft", d.volumeLeft),
                volumeKeys = o.optBoolean("volumeKeys", d.volumeKeys),
                haptics = o.optBoolean("haptics", d.haptics),
                keepOn = o.optBoolean("keepOn", d.keepOn),
                lockScreen = o.optBoolean("lockScreen", d.lockScreen),
                theme = ThemeMode.entries.getOrElse(o.optInt("theme", d.theme.ordinal)) { d.theme }
            )
        }.getOrDefault(Settings())
        set(s) = prefs.edit().putString(
            "settings",
            JSONObject().put("pad", s.pad.ordinal).put("speed", s.speed).put("volumeLeft", s.volumeLeft).put("volumeKeys", s.volumeKeys)
                .put("haptics", s.haptics).put("keepOn", s.keepOn).put("lockScreen", s.lockScreen).put("theme", s.theme.ordinal).toString()
        ).apply()

    private fun <T> list(key: String, read: (JSONObject) -> T): List<T> = runCatching {
        val a = JSONArray(prefs.getString(key, "[]"))
        List(a.length()) { read(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun put(key: String, value: List<JSONObject>) = prefs.edit().putString(key, JSONArray(value).toString()).apply()

    private fun readTv(o: JSONObject) = Tv(
        id = o.getString("id"), name = o.getString("name"), host = o.getString("host"),
        service = o.optString("service"), pin = o.optString("pin"), sony = o.optBoolean("sony"),
        cookie = o.optString("cookie"), cookieUntil = o.optLong("cookieUntil"), mac = o.optString("mac"),
        apps = o.optJSONArray("apps").map { TvApp(it.getString("name"), it.getString("link"), it.optString("package"), it.optString("icon"), it.optBoolean("pinned")) },
        inputs = o.optJSONArray("inputs").map { TvInput(it.getString("name"), it.getString("uri"), it.optBoolean("connected")) }
    )

    private fun writeTv(t: Tv) = JSONObject()
        .put("id", t.id).put("name", t.name).put("host", t.host).put("service", t.service).put("pin", t.pin).put("sony", t.sony)
        .put("cookie", t.cookie).put("cookieUntil", t.cookieUntil).put("mac", t.mac)
        .put("apps", JSONArray(t.apps.map { JSONObject().put("name", it.name).put("link", it.link).put("package", it.packageName).put("icon", it.icon).put("pinned", it.pinned) }))
        .put("inputs", JSONArray(t.inputs.map { JSONObject().put("name", it.name).put("uri", it.uri).put("connected", it.connected) }))

    private fun <T> JSONArray?.map(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { read(getJSONObject(it)) }
}
