package com.mediumdev.tvremote.ui
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.mediumdev.tvremote.*
import com.mediumdev.tvremote.R
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.atv.Press
import com.mediumdev.tvremote.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.mediumdev.tvremote.net.Links
import com.mediumdev.tvremote.sony.Bravia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

sealed interface Sheet {
    data object Tvs : Sheet
    data object Playback : Sheet
    data object Numbers : Sheet
    data object AddApp : Sheet
    data object OpenLink : Sheet
    data object Sony : Sheet
    data object Settings : Sheet
    data object NewTv : Sheet
    data object PairAgain : Sheet
    data class App(val app: TvApp) : Sheet
    data class Rename(val tv: Tv) : Sheet
}

/** Rises from the bottom over the page. Goes with a drag, a tap beside it, or back (which it follows). */
@Composable
fun BottomSheet(onGone: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val up = remember { Animatable(0f) }
    var height by remember { mutableIntStateOf(1) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { up.animateTo(1f, spring(.86f, 320f)) }
    fun close() { if (leaving) return; leaving = true; scope.launch { up.animateTo(0f, tween(220, easing = Motion.standard)); onGone() } }
    PredictiveBackHandler { events ->
        try { events.collect { up.snapTo(1f - it.progress * .18f) }; close() }
        catch (e: CancellationException) { scope.launch { up.animateTo(1f, Motion.quick()) }; throw e }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = up.value.coerceIn(0f, 1f) }.background(if (look.dark) Color.Black.copy(alpha = .6f) else Color(0xFF1A1A1F).copy(alpha = .35f))
                .pointerInput(Unit) { detectTapGestures { close() } }.semantics { contentDescription = "Close"; onClick { close(); true } }
        )
        Column(
            Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(10.dp).widthIn(max = 480.dp).fillMaxWidth()
                .graphicsLayer { translationY = (1f - up.value) * (height + 60.dp.toPx()) }
                .onSize { height = it }
                .clip(RoundedCornerShape(32.dp)).background(look.surface).border(1.dp, look.line, RoundedCornerShape(32.dp))
                .pointerInput(Unit) {
                    val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { speed.resetTracking() },
                        onDragEnd = {
                            val v = speed.calculateVelocity().y
                            if (v > 900 || up.value < .7f) close() else scope.launch { up.animateTo(1f, Motion.quick()) }
                        },
                        onDragCancel = { scope.launch { up.animateTo(1f, Motion.quick()) } }
                    ) { change, d -> speed.addPosition(change.uptimeMillis, change.position); change.consume(); scope.launch { up.snapTo((up.value - d / height).coerceIn(0f, 1.02f)) } }
                }
                .padding(20.dp, 12.dp, 20.dp, 20.dp)
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(RoundedCornerShape(50)).background(look.high))
            Spacer(Modifier.height(16.dp))
            val scroll = rememberScrollState()
            Column(Modifier.weight(1f, false).verticalScroll(scroll, enabled = scroll.maxValue > 0)) { content(::close) }
        }
    }
}

private fun Modifier.onSize(tell: (Int) -> Unit) = onSizeChanged { tell(it.height.coerceAtLeast(1)) }

@Composable
private fun SheetTitle(text: String, end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(text, Modifier.weight(1f), 22.sp, display = true); end()
}

@Composable
fun Sheets(remote: Remote, state: RemoteState, sheet: Sheet, go: (Sheet?) -> Unit) = key(sheet) {
    BottomSheet({ go(null) }) { close ->
        when (sheet) {
            Sheet.Tvs -> TvsSheet(remote, state, go, close)
            Sheet.Playback -> PlaybackSheet(remote, state)
            Sheet.Numbers -> NumbersSheet(remote)
            Sheet.AddApp -> AddAppSheet(remote, close)
            Sheet.OpenLink -> LinkSheet(remote, close)
            Sheet.Sony -> SonySheet(remote, state, close)
            is Sheet.App -> AppSheet(remote, sheet.app, close)
            is Sheet.Rename -> {
                SheetTitle("Name")
                Entry(sheet.tv.name, "Name", "Save") { remote.rename(sheet.tv.id, it); close() }
            }
            else -> {}
        }
    }
}

@Composable
private fun TvsSheet(remote: Remote, state: RemoteState, go: (Sheet?) -> Unit, close: () -> Unit) {
    var edit by remember { mutableStateOf<String?>(null) }
    SheetTitle("Your TVs")
    state.tvs.forEach { tv ->
        val here = tv.id == state.tv?.id
        Row(
            Modifier.fillMaxWidth().heightIn(min = 66.dp)
                .pressable(shape = RoundedCornerShape(18.dp), give = .985f, onHold = { edit = if (edit == tv.id) null else tv.id }) { if (!here) remote.choose(tv.id); close() }
                .background(if (here) look.raised else Color.Transparent).padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(R.drawable.ic_tv_minimal, 24.dp); Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Words(tv.name, size = 16.sp, weight = FontWeight.SemiBold)
                if (here) Words(if (state.link == Link.On) (if (state.on) "On" else "Off") else if (state.link == Link.Forgotten) "Not paired" else "Out of reach", size = 13.sp, color = look.muted, weight = FontWeight.Normal)
            }
            Box(Modifier.size(48.dp).pressable("Change ${tv.name}") { edit = if (edit == tv.id) null else tv.id }, Alignment.Center) { Icon(R.drawable.ic_ellipsis, 20.dp, look.muted) }
        }
        androidx.compose.animation.AnimatedVisibility(edit == tv.id) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                Pill("Rename", Modifier.weight(1f), icon = R.drawable.ic_pencil) { go(Sheet.Rename(tv)) }
                Pill("Remove", Modifier.weight(1f), icon = R.drawable.ic_trash) { remote.remove(tv.id); close() }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(10.dp))
    Pill("Add a TV", Modifier.fillMaxWidth(), height = 54.dp, icon = R.drawable.ic_plus) { go(Sheet.NewTv) }
}

@Composable
private fun ColumnScope.PlaybackSheet(remote: Remote, state: RemoteState) {
    Spacer(Modifier.height(8.dp))
    AppArt(state.openApp, state.appName, Modifier.align(Alignment.CenterHorizontally).size(200.dp, 112.dp), 18)
    Spacer(Modifier.height(26.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        @Composable fun key(icon: Int, label: String, code: Int, size: Dp, ground: Color, repeat: Boolean = false) =
            Box(Modifier.size(size).pressable(label, repeat = repeat) { remote.key(code) }.background(ground), Alignment.Center) { Icon(icon, 22.dp) }
        key(R.drawable.ic_skip_back_filled, "Previous", Keys.PREVIOUS, 52.dp, Color.Transparent)
        key(R.drawable.ic_rotate_ccw, "Rewind", Keys.REWIND, 58.dp, look.raised, true)
        Box(Modifier.size(80.dp).pressable("Play or pause") { remote.key(Keys.PLAY_PAUSE) }.background(look.accent), Alignment.Center) { PlayPause(28.dp, look.onAccent) }
        key(R.drawable.ic_rotate_cw, "Fast forward", Keys.FORWARD, 58.dp, look.raised, true)
        key(R.drawable.ic_skip_forward_filled, "Next", Keys.NEXT, 52.dp, Color.Transparent)
    }
    Spacer(Modifier.height(26.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Pill("Subtitles", Modifier.weight(1.15f), height = 50.dp, icon = R.drawable.ic_captions, tight = true) { remote.key(Keys.CAPTIONS) }
        Pill("Audio", Modifier.weight(1f), height = 50.dp, icon = R.drawable.ic_languages, tight = true) { remote.key(Keys.AUDIO) }
        Pill("Stop", Modifier.weight(.9f), height = 50.dp, icon = R.drawable.ic_square, tight = true) { remote.key(Keys.STOP) }
    }
}

@Composable
private fun NumbersSheet(remote: Remote) {
    SheetTitle("Numbers") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).pressable("Channel down", repeat = true) { remote.key(Keys.CHANNEL_DOWN) }.background(look.raised), Alignment.Center) { Icon(R.drawable.ic_chevron_down, 20.dp) }
            Words("CH", Modifier.padding(horizontal = 9.dp), 14.sp, FontWeight.SemiBold, look.muted)
            Box(Modifier.size(48.dp).pressable("Channel up", repeat = true) { remote.key(Keys.CHANNEL_UP) }.background(look.raised), Alignment.Center) { Icon(R.drawable.ic_chevron_up, 20.dp) }
        }
    }
    val keys = (1..9).map { "$it" to Keys.DIGIT_0 + it } + listOf("Guide" to Keys.GUIDE, "0" to Keys.DIGIT_0, "Info" to Keys.INFO)
    keys.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
            row.forEach { (name, code) ->
                Box(Modifier.weight(1f).height(58.dp).pressable { remote.key(code) }.background(look.raised), Alignment.Center) {
                    if (name.length == 1) Words(name, size = 22.sp, display = true) else Words(name, weight = FontWeight.SemiBold)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
        for ((name, code, color) in listOf(Triple("Red", Keys.RED, 0xFFC4453F), Triple("Green", Keys.GREEN, 0xFF3F9A5A), Triple("Yellow", Keys.YELLOW, 0xFFC9A227), Triple("Blue", Keys.BLUE, 0xFF3F74C4)))
            Box(Modifier.weight(1f).height(48.dp).pressable(name) { remote.key(code) }.background(look.raised), Alignment.Center) {
                Box(Modifier.size(26.dp, 8.dp).clip(RoundedCornerShape(50)).background(Color(color)))
            }
    }
}

@Composable
private fun AppSheet(remote: Remote, app: TvApp, close: () -> Unit) {
    SheetTitle(app.name)
    Pill(if (app.pinned) "Unpin" else "Pin to the top", Modifier.fillMaxWidth(), height = 54.dp, icon = if (app.pinned) R.drawable.ic_pin_off else R.drawable.ic_pin) { remote.pin(app); close() }
    if (!app.link.startsWith("com.sony.dtv")) {
        Spacer(Modifier.height(10.dp))
        Pill("Remove", Modifier.fillMaxWidth(), height = 54.dp, icon = R.drawable.ic_trash) { remote.removeApp(app); close() }
    }
}

/** One line of text with a button; the keyboard is up at once. */
@Composable
fun Entry(start: String, hint: String, button: String, type: KeyboardType = KeyboardType.Text, wrong: Boolean = false, focus: Boolean = true, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    val requester = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { delay(180); requester.requestFocus() }
    val edge = if (wrong) look.danger else look.strongLine
    BasicTextField(
        text, { text = it }, Modifier.fillMaxWidth().height(58.dp).focusRequester(requester).semantics { contentDescription = hint },
        singleLine = true, textStyle = TextStyle(color = look.text, fontSize = 17.sp, fontFamily = Sans, fontWeight = FontWeight.Medium), cursorBrush = SolidColor(look.text),
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onAny = { onDone(text) })
    ) { inside ->
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(look.ground).border(1.dp, edge, RoundedCornerShape(18.dp)).padding(horizontal = 18.dp), Alignment.CenterStart) {
            if (text.isEmpty()) Words(hint, size = 17.sp, color = look.faint, weight = FontWeight.Normal)
            inside()
        }
    }
    Spacer(Modifier.height(12.dp))
    Pill(button, Modifier.fillMaxWidth(), filled = true, height = 56.dp, enabled = text.isNotBlank()) { onDone(text) }
}

@Composable
private fun AddAppSheet(remote: Remote, close: () -> Unit) {
    var link by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf(false) }
    val got = link
    SheetTitle(if (got == null) "Add an app" else "Name")
    if (got == null) Entry("", "Package name or link", "Next", KeyboardType.Uri, wrong) { t -> link = Links.forApp(t); wrong = link == null }
    else key("name") {
        val name = got.substringAfter("launch?id=", "").let { if (it.isEmpty()) "" else KnownApps.name(it) ?: KnownApps.guess(it) }
        Entry(name, "Name", "Add") { if (it.isNotBlank()) { remote.addApp(it.trim(), got); close() } }
    }
}

@Composable
private fun LinkSheet(remote: Remote, close: () -> Unit) {
    val clip = LocalClipboardManager.current
    var wrong by remember { mutableStateOf(false) }
    val start = remember { clip.getText()?.text?.let(Links::find).orEmpty() }
    SheetTitle("Open a link")
    Entry(start, "Link", "Open on the TV", KeyboardType.Uri, wrong, focus = start.isEmpty()) { t ->
        val link = Links.find(t) ?: Links.forApp(t)
        if (link == null) wrong = true else { remote.open(link); close() }
    }
}

/** Sony's own four-digit code, for the apps, inputs and exact volume. */
@Composable
private fun SonySheet(remote: Remote, state: RemoteState, close: () -> Unit) {
    SheetTitle("Type the code on your TV")
    SonyCode(remote, state.tv ?: return, close)
    Spacer(Modifier.height(12.dp))
}

@Composable
fun SonyCode(remote: Remote, tv: Tv, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    val feel = feel
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    var trouble by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(tv.id) {
        val known = withContext(Dispatchers.IO) { runCatching { remote.braviaFor(tv).register() } }
        known.getOrNull()?.let { remote.registered(tv.id, it); done() }
        trouble = known.isFailure
    }
    if (trouble) Words("The TV shows no code. On it, allow remote devices in the network settings.", color = look.muted, lines = 3, height = 21.sp, weight = FontWeight.Normal)
    else {
        CodeBoxes(code, 4, wrong)
        Spacer(Modifier.height(22.dp))
        KeyPad("123456789".toList(), code.length < 4 && !busy, { code = code.dropLast(1) }) { c ->
            code += c
            if (code.length == 4) {
                busy = true
                scope.launch {
                    val got = withContext(Dispatchers.IO) { runCatching { remote.braviaFor(tv.copy(cookie = "")).register(code) }.getOrNull() }
                    busy = false
                    if (got != null) { feel.yes(); remote.registered(tv.id, got); done() } else { feel.no(); wrong++; delay(350); code = "" }
                }
            }
        }
    }
}
