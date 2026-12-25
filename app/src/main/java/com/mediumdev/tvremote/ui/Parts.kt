package com.mediumdev.tvremote.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediumdev.tvremote.atv.Press
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The look of being pressed. Even the quickest tap is seen: it stays down for a moment. */
private class Pressed(private val scope: CoroutineScope) {
    val scale = Animatable(1f)
    val shade = Animatable(0f)
    private var since = 0L
    private var up: Job? = null

    fun down(give: Float) {
        up?.cancel()
        since = System.nanoTime()
        scope.launch { scale.animateTo(give, spring(.8f, 1400f)) }
        scope.launch { shade.animateTo(.09f, tween(40)) }
    }

    fun up() {
        up = scope.launch {
            delay(SEEN - (System.nanoTime() - since) / 1_000_000)
            launch { scale.animateTo(1f, Motion.press()) }
            launch { shade.animateTo(0f, tween(240)) }
        }
    }

    private companion object { const val SEEN = 70L }
}

private fun Modifier.shows(pressed: Pressed, shape: Shape, ink: Color) = this
    .graphicsLayer { scaleX = pressed.scale.value; scaleY = pressed.scale.value; this.shape = shape; clip = true }
    .drawWithContent { drawContent(); if (pressed.shade.value > 0f) drawRect(ink, alpha = pressed.shade.value) }

/**
 * A press that gives under the finger. [onHold] runs instead of the click after a moment;
 * [repeat] clicks again and again, faster, for as long as it is held.
 */
fun Modifier.pressable(
    label: String? = null, shape: Shape = RoundedCornerShape(50), repeat: Boolean = false, enabled: Boolean = true,
    give: Float = .93f, onHold: (() -> Unit)? = null, onClick: () -> Unit
): Modifier = composed {
    val feel = feel
    val scope = rememberCoroutineScope()
    val pressed = remember { Pressed(scope) }
    val click by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onHold)
    this
        .shows(pressed, shape, look.text)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (label != null) contentDescription = label
            if (enabled) onClick { click(); true } else disabled()
            hold?.let { h -> onLongClick { h(); true } }
        }
        .pointerInput(enabled, repeat) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown()
                pressed.down(give)
                var held = false
                val job: Job? = if (repeat) {
                    feel.press(); click()
                    scope.launch {
                        delay(380)
                        var gap = 130L
                        while (true) { feel.tick(); click(); delay(gap); gap = (gap * 9 / 10).coerceAtLeast(55) }
                    }
                } else if (hold != null) scope.launch { delay(420); held = true; feel.hold(); hold?.invoke() } else null
                try {
                    val up = waitForUpOrCancellation()
                    if (up != null && !repeat && !held) { up.consume(); feel.press(); click() }
                } finally {
                    job?.cancel()
                    pressed.up()
                }
            }
        }
}

/** A key of the remote itself: the TV hears it go down and come up, so holding it does what it does on a real one. */
fun Modifier.tvKey(label: String, shape: Shape = RoundedCornerShape(50), send: (Press) -> Unit): Modifier = composed {
    val feel = feel
    val scope = rememberCoroutineScope()
    val pressed = remember { Pressed(scope) }
    val now by rememberUpdatedState(send)
    this
        .shows(pressed, shape, look.text)
        .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = label; onClick { now(Press.Short); true } }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                pressed.down(.93f)
                feel.press()
                var held = false
                var up = false
                val job = scope.launch { delay(420); held = true; feel.hold(); now(Press.Down) }
                try { up = waitForUpOrCancellation() != null } finally {
                    job.cancel()
                    pressed.up()
                    // (Whatever ends the touch, a key that went down must come up.)
                    if (held) now(Press.Up) else if (up) now(Press.Short)
                }
            }
        }
}

@Composable
fun RoundButton(@DrawableRes icon: Int, label: String, size: Dp = 48.dp, onHold: (() -> Unit)? = null, onClick: () -> Unit) = Box(
    Modifier.size(size).pressable(label, onHold = onHold, onClick = onClick).background(look.surface).border(1.dp, look.line, RoundedCornerShape(50)),
    contentAlignment = Alignment.Center
) { Icon(icon, 21.dp) }

/** A pill with words, filled when it is the choice. */
@Composable
fun Pill(
    text: String, modifier: Modifier = Modifier, filled: Boolean = false, height: Dp = 44.dp, ground: Color = look.raised,
    @DrawableRes icon: Int? = null, onHold: (() -> Unit)? = null, enabled: Boolean = true, tight: Boolean = false, onClick: () -> Unit
) {
    val back = animateColorAsState(if (filled) look.accent else ground, tween(180), label = "pill")
    val ink = animateColorAsState(if (filled) look.onAccent else look.text, tween(180), label = "ink")
    Row(
        modifier.height(height).graphicsLayer { alpha = if (enabled) 1f else .45f }
            .pressable(enabled = enabled, onHold = onHold, onClick = onClick).semantics { selected = filled }
            .drawBehind { drawRect(back.value) }.padding(horizontal = if (tight) 4.dp else 16.dp),
        Arrangement.Center, Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, 19.dp) { ink.value }; Spacer(Modifier.width(if (tight) 6.dp else 8.dp)) }
        Words(text, weight = FontWeight.SemiBold, size = if (height > 50.dp) 16.sp else 14.sp, ink = { ink.value })
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(look.surface).border(1.dp, look.line, RoundedCornerShape(20.dp)).padding(padding), content = content
)

@Composable
fun Switch(on: Boolean) {
    val x = animateFloatAsState(if (on) 1f else 0f, Motion.quick(), label = "switch")
    val lit = animateFloatAsState(if (on) 1f else 0f, tween(180), label = "lit")
    val look = look
    Spacer(Modifier.size(46.dp, 28.dp).drawBehind {
        drawRoundRect(lerp(look.high, look.accent, lit.value), cornerRadius = CornerRadius(size.height / 2))
        drawCircle(
            lerp(look.muted, look.onAccent, lit.value), size.height / 2 - 4.dp.toPx(),
            Offset(size.height / 2 + (size.width - size.height) * x.value, size.height / 2)
        )
    })
}

/** One of a few, with a thumb that slides between them. */
@Composable
fun Segments(options: List<String>, chosen: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    val at = animateFloatAsState(chosen.coerceAtLeast(0).toFloat(), Motion.bouncy(), label = "thumb")
    val thumb = look.accent
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50)).background(look.ground).padding(4.dp).drawBehind {
            if (chosen < 0) return@drawBehind
            val each = size.width / options.size
            drawRoundRect(thumb, Offset(each * at.value, 0f), size.copy(width = each), CornerRadius(size.height / 2))
        }
    ) {
        options.forEachIndexed { i, text ->
            val ink = animateColorAsState(if (i == chosen) look.onAccent else look.text, tween(200), label = "ink")
            Box(Modifier.weight(1f).fillMaxHeight().pressable(give = .97f) { onChoose(i) }.semantics { selected = i == chosen }, Alignment.Center) {
                Words(text, weight = FontWeight.SemiBold, size = 14.sp, ink = { ink.value })
            }
        }
    }
}

@Composable
fun SettingRow(@DrawableRes icon: Int, title: String, value: String? = null, on: Boolean? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).pressable(shape = RoundedCornerShape(16.dp), give = .985f, onClick = onClick)
        .semantics { if (on != null) { role = Role.Switch; toggleableState = if (on) ToggleableState.On else ToggleableState.Off } }.padding(horizontal = 18.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Icon(icon, 21.dp, look.muted)
    Spacer(Modifier.width(15.dp))
    Words(title, Modifier.weight(1f), 16.sp)
    if (value != null) Words(value, color = look.muted, size = 14.sp, weight = FontWeight.Normal)
    if (on != null) Switch(on)
}

@Composable
fun Line() = Box(Modifier.padding(start = 54.dp).fillMaxWidth().height(1.dp).background(look.line.copy(alpha = .6f)))
