package com.mediumdev.tvremote

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings.Global
import androidx.compose.runtime.Immutable
import com.mediumdev.tvremote.atv.AtvClient
import com.mediumdev.tvremote.atv.Edit
import com.mediumdev.tvremote.atv.Identity
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.atv.Pairing
import com.mediumdev.tvremote.atv.Press
import com.mediumdev.tvremote.atv.TvField
import com.mediumdev.tvremote.data.KnownApps
import com.mediumdev.tvremote.data.Settings
import com.mediumdev.tvremote.data.Store
import com.mediumdev.tvremote.data.Tv
import com.mediumdev.tvremote.data.TvApp
import com.mediumdev.tvremote.data.TvInput
import com.mediumdev.tvremote.net.Discovery
import com.mediumdev.tvremote.net.Links
import com.mediumdev.tvremote.net.WakeOnLan
import com.mediumdev.tvremote.sony.Bravia
import com.mediumdev.tvremote.sony.BraviaSession
import com.mediumdev.tvremote.sony.NotRegistered
import com.mediumdev.tvremote.system.SleepTimer
import com.mediumdev.tvremote.system.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import javax.net.ssl.SSLException
import kotlin.math.abs

class RemoteApp : Application() {
    val remote by lazy { Remote(this) }
}

val Context.remote: Remote get() = (applicationContext as RemoteApp).remote

enum class Link { Off, Connecting, On, Away, Forgotten }

/** Everything the screens show. */
@Immutable
data class RemoteState(
    val tvs: List<Tv> = emptyList(),
    val tv: Tv? = null,
    val link: Link = Link.Off,
    /** The TV's screen is on. */
    val on: Boolean = false,
    val volume: Int = -1,
    val maxVolume: Int = 100,
    val muted: Boolean = false,
    /** The app in front, by package. */
    val app: String = "",
    val field: TvField? = null,
    val typed: String = "",
    val recent: List<String> = emptyList(),
    val canTalk: Boolean = false,
    val talking: Boolean = false,
    val output: String = "",
    val pictureOff: Boolean = false,
    val sleepAt: Long = 0,
    val settings: Settings = Settings()
) {
    val openApp: TvApp? get() = if (app.isEmpty()) null else tv?.apps?.firstOrNull { it.isPackage(app) }
    val appName: String get() = openApp?.name ?: KnownApps.name(app) ?: if (KnownApps.isSystem(app)) "" else KnownApps.guess(app)
}

/** The remote: which TV, the connection to it, and everything a button can do. */
class Remote(private val context: Context) {
    val store = Store(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(
        store.tvs.let { tvs -> RemoteState(tvs = tvs, tv = tvs.firstOrNull { it.id == store.current } ?: tvs.firstOrNull(), recent = store.recent, settings = store.settings, sleepAt = store.sleepAt) }
    )
    val state: StateFlow<RemoteState> = _state.asStateFlow()
    private val now get() = _state.value

    // ------------------------------------------------------------ the connection

    private val holders = HashSet<String>()
    private var loop: Job? = null
    @Volatile private var client: AtvClient? = null
    private val retry = Channel<Unit>(Channel.CONFLATED)

    /** Keeps the TV connected for as long as anyone (the screen, the lock screen) holds it. */
    fun hold(who: String) { if (holders.add(who) && holders.size == 1) connect() }
    fun release(who: String) { if (holders.remove(who) && holders.isEmpty()) disconnect() }

    /** Tries again at once, instead of when the wait is over. */
    fun nudge() { if (loop == null && holders.isNotEmpty()) connect() else retry.trySend(Unit) }

    private fun connect() {
        loop?.cancel()
        val tv = now.tv ?: return
        loop = scope.launch { stay(tv.id) }
    }

    private fun disconnect() {
        loop?.cancel(); loop = null
        client?.close(); client = null
        _state.update { it.copy(link = Link.Off, field = null, typed = "", talking = false) }
    }

    private suspend fun stay(id: String) {
        var wait = 400L
        while (true) {
            val tv = now.tvs.firstOrNull { it.id == id } ?: return
            if (now.link != Link.Away) _state.update { it.copy(link = Link.Connecting) }
            var ready = false
            val listener = listener { ready = true; wait = 400L }
            val next = AtvClient(withContext(Dispatchers.IO) { store.identity }, tv.host, tv.pin.ifEmpty { null }, listener)
            client = next
            val error = try {
                runInterruptible(Dispatchers.IO) { next.run() }
                null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) { next.close(); throw e }
                e
            }
            if (BuildConfig.DEBUG) android.util.Log.i("Remote", "Ended, ready=$ready", error)
            if (client === next) client = null
            // The TV turns away a phone it does not know (any more) by its certificate.
            if (!ready && error is SSLException && refused(error)) {
                _state.update { it.copy(link = Link.Forgotten, on = false) }
                return
            }
            _state.update { it.copy(link = if (ready) Link.Connecting else Link.Away, on = if (ready) it.on else false, field = null, talking = false) }
            if (!ready && tv.service.isNotEmpty()) {
                val host = Discovery.find(context, tv.service, 4000)
                if (host != null && host != tv.host) { change(id) { it.copy(host = host) }; continue }
            }
            withTimeoutOrNull(wait) { retry.receive() }
            wait = (wait * 2).coerceAtMost(8000)
        }
    }

    private fun refused(error: Throwable): Boolean = generateSequence(error) { it.cause }.any { e ->
        val text = e.message.orEmpty().lowercase()
        Identity.CHANGED.lowercase() in text || "certificate" in text || "alert" in text && "handshake" in text
    }

    private fun listener(ready: () -> Unit) = object : AtvClient.Listener {
        override fun onReady() { ready(); _state.update { it.copy(link = Link.On, canTalk = client?.canTalk == true) }; scope.launch { refresh() } }
        override fun onPower(on: Boolean) { _state.update { it.copy(on = on, pictureOff = it.pictureOff && on) } }
        override fun onVolume(level: Int, max: Int, muted: Boolean) {
            _state.update { it.copy(volume = level, maxVolume = if (max > 0) max else 100, muted = muted) }
        }
        override fun onApp(packageName: String) { _state.update { it.copy(app = packageName) }; scope.launch { learn(packageName) } }
        override fun onField(field: TvField?) {
            _state.update {
                // (While typing, the TV repeats what was just sent: the phone's own text is newer.)
                if (field?.counter == it.field?.counter) it.copy(field = field)
                else it.copy(field = field, typed = field?.value.orEmpty())
            }
        }
        override fun onVoice(session: Int) { voice.begin(session) }
    }

    // ------------------------------------------------------------ the TVs

    private fun change(id: String, edit: (Tv) -> Tv) {
        _state.update { s -> s.copy(tvs = s.tvs.map { if (it.id == id) edit(it) else it }, tv = s.tv?.let { if (it.id == id) edit(it) else it }) }
        store.tvs = now.tvs
    }

    fun choose(id: String) {
        val tv = now.tvs.firstOrNull { it.id == id } ?: return
        store.current = id
        client?.close()
        _state.update { RemoteState(tvs = it.tvs, tv = tv, recent = it.recent, settings = it.settings, sleepAt = it.sleepAt) }
        if (holders.isNotEmpty()) connect()
    }

    fun rename(id: String, name: String) { if (name.isNotBlank()) change(id) { it.copy(name = name.trim()) } }

    fun remove(id: String) {
        val was = now.tv?.id == id
        _state.update { s -> s.copy(tvs = s.tvs.filter { it.id != id }) }
        store.tvs = now.tvs
        if (was) {
            disconnect()
            val next = now.tvs.firstOrNull()
            if (next != null) choose(next.id) else _state.update { RemoteState(settings = it.settings, recent = it.recent) }
        }
    }

    /** What TVs call this phone. */
    val phoneName: String = (Global.getString(context.contentResolver, Global.DEVICE_NAME) ?: Build.MODEL).take(40)

    fun pairing(host: String) = Pairing(store.identity, host)

    /** Paired: the TV is remembered (again, when only its pairing was lost) and chosen. */
    suspend fun add(name: String, host: String, service: String, pairing: Pairing): Tv {
        val pin = Identity.fingerprint(pairing.certificate)
        val sony = withContext(Dispatchers.IO) { Bravia.model(host) } != null
        val known = now.tvs.firstOrNull { it.pin == pin }
        val tv = known?.copy(host = host, service = service.ifEmpty { known.service }, sony = sony)
            ?: Tv(UUID.randomUUID().toString(), name, host, service, pin, sony, apps = KnownApps.starting())
        _state.update { s -> s.copy(tvs = s.tvs.filter { it.id != tv.id } + tv) }
        store.tvs = now.tvs
        choose(tv.id)
        return tv
    }

    // ------------------------------------------------------------ keys

    fun key(code: Int, press: Press = Press.Short) {
        client?.key(code, press) ?: nudge()
    }

    fun power() {
        val tv = now.tv ?: return
        if (now.link == Link.On) { key(Keys.POWER); return }
        // Fully asleep: it only listens to Wake-on-LAN, and a BRAVIA to its own API.
        scope.launch(Dispatchers.IO) {
            if (tv.mac.isNotEmpty()) runCatching { WakeOnLan.send(tv.mac, tv.host) }
            if (tv.cookie.isNotEmpty()) runCatching { bravia(tv).power(true) }
        }
        nudge()
    }

    fun open(app: TvApp) {
        val tv = now.tv ?: return
        if (app.packageName.isNotEmpty()) _state.update { it.copy(app = app.packageName) }
        if (app.link.startsWith("com.sony.dtv")) sony(tv) { it.open(app.link) } else open(app.link)
    }

    fun open(link: String) { client?.open(link) ?: nudge() }

    // ------------------------------------------------------------ volume

    private var target = -1
    private var volumeJob: Job? = null

    fun volumeStep(up: Boolean) {
        target = -1
        key(if (up) Keys.VOLUME_UP else Keys.VOLUME_DOWN)
    }

    fun mute() = key(Keys.MUTE)

    /** To an exact level: a BRAVIA is told the number, any other TV is stepped there. */
    fun volume(level: Int) {
        target = level.coerceIn(0, now.maxVolume)
        _state.update { it.copy(volume = target, muted = it.muted && target == 0) }
        if (volumeJob?.isActive == true) return
        volumeJob = scope.launch {
            var real = -1
            while (target >= 0) {
                val aim = target
                val tv = now.tv ?: break
                if (tv.cookie.isNotEmpty()) {
                    val done = withContext(Dispatchers.IO) { runCatching { bravia(tv).volume(aim) } }
                    if (done.isSuccess) { if (target == aim) target = -1; continue }
                }
                if (real < 0) real = lastHeard
                if (real < 0 || real == aim) { target = -1; continue }
                key(if (aim > real) Keys.VOLUME_UP else Keys.VOLUME_DOWN)
                real += if (aim > real) 1 else -1
                delay(if (abs(aim - real) > 6) 45 else 70)
            }
        }
    }
    /** The level the TV itself last said, which dragging must not overwrite. */
    private var lastHeard = -1
    init { scope.launch { state.collect { if (volumeJob?.isActive != true) lastHeard = it.volume } } }

    // ------------------------------------------------------------ typing

    fun type(text: String) {
        val edit = Edit.between(now.typed, text)
        val tv = client
        if (tv == null) { nudge(); return }
        repeat(edit.delete) { tv.key(Keys.DELETE) }
        if (edit.insert.isNotEmpty()) {
            if (now.field != null) tv.type(edit.insert) else edit.insert.forEach { c -> Keys.typing(c)?.let { tv.key(it) } }
        }
        _state.update { it.copy(typed = text) }
    }

    fun enter() {
        key(Keys.ENTER)
        val text = now.typed.trim()
        if (text.isNotEmpty() && text.length <= 80 && !secret(now.field)) {
            val recent = (listOf(text) + now.recent.filter { !it.equals(text, true) }).take(12)
            store.recent = recent
            _state.update { it.copy(recent = recent) }
        }
    }

    fun clearRecent() { store.recent = emptyList(); _state.update { it.copy(recent = emptyList()) } }
    fun startTyping() { _state.update { it.copy(typed = it.field?.value.orEmpty()) } }

    // ------------------------------------------------------------ voice

    /** How loud the voice is, 0 to 1. Apart from the state, as it changes many times a second. */
    val loudness = MutableStateFlow(0f)
    private val voice = Voice(
        send = { session, samples -> client?.voice(session, samples) },
        begin = { client?.beginVoice(it) },
        end = { client?.endVoice(it) },
        level = { loudness.value = it }
    )

    fun talk() {
        _state.update { it.copy(talking = true) }
        voice.prepare()
        key(Keys.SEARCH)
    }
    fun stopTalking() { voice.stop(); loudness.value = 0f; _state.update { it.copy(talking = false) } }

    // ------------------------------------------------------------ BRAVIA extras

    private fun bravia(tv: Tv) = Bravia(tv.host, store.clientId, phoneName, tv.cookie.ifEmpty { null })
    fun braviaFor(tv: Tv) = bravia(tv)

    fun registered(id: String, session: BraviaSession) {
        change(id) { it.copy(cookie = session.cookie, cookieUntil = session.until) }
        scope.launch { refresh() }
    }

    private fun sony(tv: Tv, act: (Bravia) -> Unit) {
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { act(bravia(tv)) } }
            if (done.exceptionOrNull() is NotRegistered) change(tv.id) { it.copy(cookie = "", cookieUntil = 0) }
        }
    }

    fun show(input: TvInput) { now.tv?.let { tv -> sony(tv) { it.show(input.uri) } } }

    fun output(value: String) {
        val tv = now.tv ?: return
        _state.update { it.copy(output = value) }
        sony(tv) { it.output(value) }
    }

    fun picture(off: Boolean) {
        val tv = now.tv ?: return
        _state.update { it.copy(pictureOff = off) }
        sony(tv) { it.saving(if (off) "pictureOff" else "off") }
    }

    /** The apps, inputs and sound of a BRAVIA, and its session kept fresh. */
    suspend fun refresh() {
        val tv = now.tv ?: return
        if (tv.cookie.isEmpty()) return
        withContext(Dispatchers.IO) {
            val api = bravia(tv)
            if (tv.cookieUntil - System.currentTimeMillis() < RENEW) {
                runCatching { api.register() }.getOrNull()?.let { s -> withContext(Dispatchers.Main) { change(tv.id) { it.copy(cookie = s.cookie, cookieUntil = s.until) } } }
            }
            val apps = runCatching { api.apps() }
            if (apps.exceptionOrNull() is NotRegistered) {
                withContext(Dispatchers.Main) { change(tv.id) { it.copy(cookie = "", cookieUntil = 0) } }
                return@withContext
            }
            val inputs = runCatching { api.inputs() }.getOrNull()
            val mac = if (tv.mac.isEmpty()) runCatching { api.mac() }.getOrNull().orEmpty() else tv.mac
            val output = runCatching { api.output() }.getOrDefault("")
            val dark = runCatching { api.saving() == "pictureOff" }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                change(tv.id) { t ->
                    t.copy(
                        mac = mac,
                        apps = apps.getOrNull()?.let { list -> merge(t.apps, list.map { TvApp(it.title, it.uri, icon = it.icon) }) } ?: t.apps,
                        inputs = inputs?.map { i -> TvInput(if (i.label.isBlank()) i.title.substringBefore(" (") else i.label, i.uri, i.connected) } ?: t.inputs
                    )
                }
                if (now.tv?.id == tv.id) _state.update { it.copy(output = output, pictureOff = dark) }
            }
        }
    }

    /** The TV's list, in the person's own order: pinned first, then as it was, new ones last. */
    private fun merge(old: List<TvApp>, new: List<TvApp>): List<TvApp> {
        val order = old.withIndex().associate { (i, a) -> a.link to i }
        val pins = old.filter { it.pinned }.map { it.link }.toSet()
        // (What the person added by a link of their own stays.)
        val own = old.filter { a -> a.packageName.isEmpty() && !a.link.startsWith("com.sony.dtv") }
        return (new.filter { it.name.isNotEmpty() }.map { it.copy(pinned = it.link in pins) } + own)
            .sortedWith(compareByDescending<TvApp> { it.pinned }.thenBy { order[it.link] ?: Int.MAX_VALUE })
    }

    // ------------------------------------------------------------ apps

    /** Any TV without a list of its own: an app that has been open joins the page by itself. */
    private fun learn(packageName: String) {
        val tv = now.tv ?: return
        if (tv.cookie.isNotEmpty() || KnownApps.isSystem(packageName) || tv.apps.any { it.packageName == packageName }) return
        change(tv.id) { it.copy(apps = it.apps + TvApp(KnownApps.name(packageName) ?: KnownApps.guess(packageName), Links.app(packageName), packageName)) }
    }

    fun pin(app: TvApp) {
        val tv = now.tv ?: return
        change(tv.id) { t ->
            val rest = t.apps.filter { it.link != app.link }
            val at = rest.count { it.pinned }
            t.copy(apps = rest.take(at) + app.copy(pinned = !app.pinned) + rest.drop(at))
        }
    }

    fun removeApp(app: TvApp) { now.tv?.let { tv -> change(tv.id) { t -> t.copy(apps = t.apps.filter { it.link != app.link }) } } }

    fun addApp(name: String, link: String) {
        val tv = now.tv ?: return
        val packageName = link.substringAfter("market://launch?id=", "")
        change(tv.id) { t -> t.copy(apps = t.apps.filter { it.link != link } + TvApp(name, link, packageName)) }
    }

    // ------------------------------------------------------------ sleep timer and settings

    fun sleepIn(minutes: Int) {
        val at = if (minutes == 0) 0 else System.currentTimeMillis() + minutes * 60_000L
        store.sleepAt = at
        _state.update { it.copy(sleepAt = at) }
        SleepTimer.set(context, at)
    }

    fun slept() { store.sleepAt = 0; _state.update { it.copy(sleepAt = 0) } }

    fun set(edit: (Settings) -> Settings) {
        _state.update { it.copy(settings = edit(it.settings)) }
        store.settings = now.settings
    }

    /** Does one thing without the app open (a widget, the timer): connects, acts, lets go. */
    suspend fun once(act: (Remote) -> Unit): Boolean {
        val who = "once-${UUID.randomUUID()}"
        hold(who)
        try {
            val ready = withTimeoutOrNull(7000) { while (now.link != Link.On || now.volume < 0 && !now.on) delay(40); true } ?: (now.link == Link.On)
            if (ready) {
                act(this)
                withContext(Dispatchers.IO) { client?.flush(1500) }
            }
            return ready
        } finally {
            release(who)
        }
    }

    companion object {
        private const val RENEW = 7L * 24 * 60 * 60 * 1000
        /** A field that hides what is typed is never remembered. */
        fun secret(field: TvField?) = field != null && Regex("(?i)pass|pin\\b|code|secret").containsMatchIn(field.label)
    }
}
