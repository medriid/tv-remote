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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import kotlin.math.abs
import kotlin.math.roundToInt

/** The remote: pad and volume, the keys under them, and what is open on the TV. */
@Composable
fun RemotePage(remote: Remote, state: RemoteState, typing: Boolean, field: Field, open: (Sheet) -> Unit) {
    // 0 with the remote's keys, 1 with the phone's keyboard: the pad gives up the room.
    val t = animateFloatAsState(if (typing) 1f else 0f, spring(.9f, 260f), label = "typing")
    val live = state.link == Link.On && state.on
    val dim = animateFloatAsState(if (live || state.link == Link.Connecting) 1f else .45f, tween(300), label = "dim")
    val key: (Int, Press) -> Unit = remember(remote) { { code, press -> remote.key(code, press) } }
    // While someone talks, their voice runs over the dots.
    LaunchedEffect(state.talking) { while (state.talking) { if (remote.loudness.value > .1f) field.ring(null); delay(240) } }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        Header(remote, state.tv?.name.orEmpty(), live, open)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = dim.value }, Arrangement.spacedBy(12.dp)) {
            val s = state.settings
            if (s.volumeLeft) VolumeRail(remote, state.volume, state.maxVolume, state.muted)
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(30.dp)).background(look.surface).border(1.dp, look.line, RoundedCornerShape(30.dp))) {
                if (s.pad == PadStyle.Swipe) TouchPad(field, s.speed, key) else { Dots(field); Dial(field, key) }
            }
            if (!s.volumeLeft) VolumeRail(remote, state.volume, state.maxVolume, state.muted)
        }
        Folding({ 1f - t.value }) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                val shape = Modifier.weight(1f).height(60.dp)
                Key(R.drawable.ic_arrow_left, "Back", shape) { if (it != Press.Up) field.wave(Keys.BACK); remote.key(Keys.BACK, it) }
                Key(R.drawable.ic_house, "Home", shape) { if (it != Press.Up) field.ring(null); remote.key(Keys.HOME, it) }
                Talk(remote, state.talking, shape)
                Mute(state.muted, shape) { remote.mute() }
            }
        }
        Folding({ 1f - t.value }) { Playing(remote, state, field, open, Modifier.padding(top = 12.dp)) }
        if (state.recent.isNotEmpty()) Folding({ t.value }) {
            LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.recent, { it }) { text -> Pill(text, Modifier.widthIn(max = 220.dp)) { remote.type(text) } }
            }
        }
        Spacer(Modifier.height(BAR + 24.dp))
    }
}

@Composable
private fun Header(remote: Remote, name: String, live: Boolean, open: (Sheet) -> Unit) =
    Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f, false).pressable("$name, switch TV", RoundedCornerShape(14.dp), give = .98f) { open(Sheet.Tvs) }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Words(name, Modifier.weight(1f, false), 26.sp, display = true)
            Spacer(Modifier.width(6.dp))
            Icon(R.drawable.ic_chevron_down, 18.dp, look.faint)
        }
        Spacer(Modifier.width(12.dp))
        // Held, it is the TV's own long press: restart and the like.
        Box(Modifier.size(48.dp).tvKey(if (live) "Turn the TV off" else "Turn the TV on") { if (it == Press.Short) remote.power() else remote.key(Keys.POWER, it) }.background(look.surface).border(1.dp, look.line, RoundedCornerShape(50)), Alignment.Center) {
            Icon(R.drawable.ic_power, 21.dp)
        }
    }

/** Room for a row that comes and goes: its height follows [amount], and so does how much of it is seen. */
@Composable
private fun Folding(amount: () -> Float, content: @Composable () -> Unit) = Box(
    Modifier.fillMaxWidth().graphicsLayer { alpha = ((amount() - .4f) / .6f).coerceIn(0f, 1f) }.layout { measurable, constraints ->
        val inside = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val a = amount().coerceIn(0f, 1f)
        // (Out of sight it is not there at all: nothing to touch, nothing to read out.)
        layout(inside.width, (inside.height * a).roundToInt()) { if (a > .02f) inside.place(0, 0) }
    }
) { content() }

@Composable
private fun Key(icon: Int, label: String, modifier: Modifier, send: (Press) -> Unit) =
    Box(modifier.tvKey(label, send = send).background(look.raised), Alignment.Center) { Icon(icon, 23.dp) }

@Composable
private fun Mute(on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val lit = animateFloatAsState(if (on) 1f else 0f, tween(180), label = "mute")
    val look = look
    Box(modifier.pressable(if (on) "Unmute" else "Mute", onClick = onClick).drawBehind { drawRect(lerp(look.raised, look.accent, lit.value)) }, Alignment.Center) {
        Icon(R.drawable.ic_volume_x, 23.dp) { lerp(look.text, look.onAccent, lit.value) }
    }
}

/** Arrows around OK. Held, an arrow keeps going and OK is held down on the TV. */
@Composable
private fun Dial(field: Field, send: (Int, Press) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val size = minOf(maxWidth - 20.dp, maxHeight - 20.dp, 300.dp)
    val arm = size * .31f
    Box(Modifier.size(size).clip(RoundedCornerShape(50)).background(look.raised)) {
        @Composable fun arrow(icon: Int, label: String, code: Int, at: Alignment, w: Dp, h: Dp) = Box(
            Modifier.align(at).size(w, h).pressable(label, RoundedCornerShape(size / 6), repeat = true, give = .9f) { field.wave(code); send(code, Press.Short) }, Alignment.Center
        ) { Icon(icon, 28.dp) }
        arrow(R.drawable.ic_chevron_up, "Up", Keys.UP, Alignment.TopCenter, size * .42f, arm)
        arrow(R.drawable.ic_chevron_down, "Down", Keys.DOWN, Alignment.BottomCenter, size * .42f, arm)
        arrow(R.drawable.ic_chevron_left, "Left", Keys.LEFT, Alignment.CenterStart, arm, size * .42f)
        arrow(R.drawable.ic_chevron_right, "Right", Keys.RIGHT, Alignment.CenterEnd, arm, size * .42f)
        Box(
            Modifier.align(Alignment.Center).size(size * .37f).tvKey("OK") { if (it != Press.Up) field.ring(null); send(Keys.OK, it) }.background(look.accent),
            Alignment.Center
        ) { Words("OK", size = 20.sp, color = look.onAccent, display = true) }
    }
}

/** The volume, as tall as the pad: drag to a level, or tap and hold an end to step. */
@Composable
private fun VolumeRail(remote: Remote, volume: Int, max: Int, muted: Boolean) {
    val feel = feel
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(volume)
    val most by rememberUpdatedState(max)
    var dragging by remember { mutableStateOf(false) }
    val known = volume >= 0
    // (Under the finger it follows at once; a step or the TV's own remote glides there.)
    val level = animateFloatAsState(if (muted || !known) 0f else volume / max.toFloat(), if (dragging) spring(1f, 2600f) else Motion.soft(), label = "volume")
    val wide = animateFloatAsState(if (dragging) 1.05f else 1f, Motion.press(), label = "wide")
    val fill = look.high
    Box(
        Modifier.width(64.dp).fillMaxHeight().graphicsLayer { scaleX = wide.value }
            .clip(RoundedCornerShape(32.dp)).background(look.surface)
            .drawBehind { val h = size.height * level.value.coerceIn(0f, 1f); drawRect(fill, Offset(0f, size.height - h), Size(size.width, h)) }
            .border(1.dp, look.line, RoundedCornerShape(32.dp))
            .semantics {
                contentDescription = "Volume"
                if (known) progressBarRangeInfo = ProgressBarRangeInfo(volume.toFloat(), 0f..max.toFloat())
                setProgress { remote.volume(it.roundToInt()); true }
                customActions = listOf(CustomAccessibilityAction("Louder") { remote.volumeStep(true); true }, CustomAccessibilityAction("Quieter") { remote.volumeStep(false); true })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    val up = first.position.y < size.height / 2
                    val start = now
                    var last = start
                    var moved = false
                    var stepped = false
                    val hold = scope.launch {
                        delay(380)
                        var gap = 140L
                        while (true) { stepped = true; feel.tick(); remote.volumeStep(up); delay(gap); gap = (gap * 9 / 10).coerceAtLeast(60) }
                    }
                    try { while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        val d = first.position.y - change.position.y
                        if (!moved && !stepped && start >= 0 && abs(d) > viewConfiguration.touchSlop) { moved = true; dragging = true; hold.cancel() }
                        if (!moved) continue
                        val to = (start + d / size.height * most).roundToInt().coerceIn(0, most)
                        if (to != last) { last = to; feel.tick(); remote.volume(to) }
                    }
                    } finally { hold.cancel(); dragging = false }
                    if (!moved && !stepped) { feel.press(); remote.volumeStep(up) }
                }
            }
    ) {
        Icon(R.drawable.ic_plus, 22.dp, modifier = Modifier.align(Alignment.TopCenter).offset(y = 20.dp))
        if (muted) Icon(R.drawable.ic_volume_x, 24.dp, modifier = Modifier.align(Alignment.Center))
        else if (known) Words("$volume", Modifier.align(Alignment.Center), 24.sp, display = true)
        else Icon(R.drawable.ic_volume, 24.dp, look.muted, Modifier.align(Alignment.Center))
        Icon(R.drawable.ic_minus, 22.dp, modifier = Modifier.align(Alignment.BottomCenter).offset(y = (-20).dp))
    }
}

/** What is open on the TV, with its playback; or what is wrong, with what helps. */
@Composable
private fun Playing(remote: Remote, state: RemoteState, field: Field, open: (Sheet) -> Unit, modifier: Modifier) {
    val row = modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(29.dp)).background(look.surface).border(1.dp, look.line, RoundedCornerShape(29.dp))
    @Composable fun note(text: String, button: String?, act: () -> Unit = {}) = Row(row.padding(start = 20.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(text, Modifier.weight(1f), color = look.muted)
        if (button != null) Pill(button, filled = true, onClick = act)
    }
    when {
        state.link == Link.Forgotten -> note("The TV forgot this phone", "Pair") { open(Sheet.PairAgain) }
        state.link == Link.Away -> note("Can't reach the TV", "Turn on") { remote.power() }
        state.link != Link.On -> note("Connecting", null)
        !state.on -> note("The TV is off", "Turn on") { remote.power() }
        else -> Row(row.padding(start = 9.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(46.dp).pressable("Playback", RoundedCornerShape(23.dp), give = .985f) { open(Sheet.Playback) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppArt(state.openApp, state.appName, Modifier.size(64.dp, 36.dp), 13)
                Spacer(Modifier.width(11.dp))
                Words(state.appName.ifEmpty { "Playback" }, weight = FontWeight.SemiBold)
            }
            @Composable fun small(icon: Int, label: String, code: Int, wave: Int) =
                Box(Modifier.size(44.dp).pressable(label, repeat = code != Keys.PLAY_PAUSE) { field.wave(wave); remote.key(code) }, Alignment.Center) { Icon(icon, 21.dp) }
            small(R.drawable.ic_rotate_ccw, "Rewind", Keys.REWIND, Keys.LEFT)
            Box(Modifier.size(44.dp).pressable("Play or pause") { field.ring(null); remote.key(Keys.PLAY_PAUSE) }, Alignment.Center) { PlayPause(20.dp, look.text) }
            small(R.drawable.ic_rotate_cw, "Fast forward", Keys.FORWARD, Keys.RIGHT)
        }
    }
}

/** One mark for both: the TV does not say which of the two it is doing. */
@Composable
fun PlayPause(size: Dp, color: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(R.drawable.ic_play_filled, size * .8f, color)
    Icon(R.drawable.ic_pause_filled, size * .8f, color)
}

/** Held down, the TV's assistant hears the phone. The ring around it is the voice. */
@Composable
private fun Talk(remote: Remote, talking: Boolean, modifier: Modifier) {
    val feel = feel
    val ask = rememberMicrophone()
    val heard by remote.loudness.collectAsState()
    val loud = animateFloatAsState(if (talking) heard else 0f, spring(.7f, 500f), label = "loud")
    val on = animateFloatAsState(if (talking) 1f else 0f, Motion.quick(), label = "talk")
    val look = look
    Box(
        modifier
            .graphicsLayer { val s = 1f + on.value * .04f + loud.value * .12f; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(50))
            .drawBehind { drawRect(lerp(look.raised, look.accent, on.value.coerceIn(0f, 1f))) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Hold to talk to the TV"
                onClick { if (ask()) { if (remote.state.value.talking) remote.stopTalking() else remote.talk() }; true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    if (!ask()) return@awaitEachGesture
                    feel.hold()
                    remote.talk()
                    try { waitForUpOrCancellation(); feel.press() } finally { remote.stopTalking() }
                }
            },
        Alignment.Center
    ) { Icon(R.drawable.ic_mic, 23.dp) { lerp(look.text, look.onAccent, on.value.coerceIn(0f, 1f)) } }
}
