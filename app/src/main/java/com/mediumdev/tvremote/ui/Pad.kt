package com.mediumdev.tvremote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.atv.Press
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt

/** What moves through the field of dots: the finger, and waves that run with each key. */
class Field {
    internal class Wave(val dx: Float, val dy: Float, val at: Offset?, var age: Float = 0f)

    internal val waves = ArrayList<Wave>()
    internal var finger = Offset.Zero
    internal var goal = Offset.Zero
    internal var touching = false
    internal var glow = 0f
    /** Changes with every frame drawn. */
    internal var frame by mutableLongStateOf(0L)
    internal var awake by mutableIntStateOf(0)

    fun wave(key: Int) {
        val (dx, dy) = when (key) {
            Keys.UP -> 0f to -1f
            Keys.DOWN -> 0f to 1f
            Keys.LEFT, Keys.BACK -> -1f to 0f
            Keys.RIGHT -> 1f to 0f
            else -> return ring(null)
        }
        add(Wave(dx, dy, null))
    }
    /** From where the finger is, or from the middle. */
    fun ring(at: Offset?) = add(Wave(0f, 0f, at ?: Offset.Unspecified))

    private fun add(wave: Wave) { if (waves.size > 5) waves.removeAt(0); waves += wave; awake++ }
    internal fun touch(at: Offset, first: Boolean) { if (first && glow < .05f) finger = at; goal = at; touching = true; if (first) awake++ }
    internal fun lift() { touching = false }

    /** False once everything has come to rest. */
    internal fun step(seconds: Float): Boolean {
        val follow = 1f - exp(-seconds * 28f)
        finger += (goal - finger) * follow
        glow += ((if (touching) 1f else 0f) - glow) * (1f - exp(-seconds * if (touching) 20f else 9f))
        if (!touching && glow < .01f) glow = 0f
        waves.forEach { it.age += seconds / if (it.at == null) .54f else .62f }
        waves.removeAll { it.age >= 1f }
        return touching || glow > 0f || waves.isNotEmpty()
    }
}

/**
 * The field itself. A dot near the finger grows, brightens and steps aside; a swipe sends a wave
 * the way it went and a tap a ring. It draws nothing while nothing moves.
 */
@Composable
fun Dots(field: Field, modifier: Modifier = Modifier) {
    val ink = look.text
    val quiet = if (look.dark) .17f else .2f
    LaunchedEffect(field.awake) {
        var last = 0L
        while (true) {
            val more = withFrameNanos { t ->
                val seconds = if (last == 0L) .008f else ((t - last) / 1e9f).coerceIn(0f, .05f)
                last = t
                val more = field.step(seconds)
                field.frame = t
                more
            }
            if (!more) break
        }
    }
    // Dots at rest go to the screen in one go, as points; only the ones that move are drawn alone.
    val rest = remember { Rest() }
    Canvas(modifier.fillMaxSize()) {
        field.frame
        val step = 23.dp.toPx()
        val edge = 13.dp.toPx()
        val gone = 9.dp.toPx()
        val cx0 = size.width / 2
        val cy0 = size.height / 2
        // Counted from the middle, so a pad that grows or shrinks never makes them jump: the outer ones fade.
        val nx = ((cx0 - gone) / step).toInt()
        val ny = ((cy0 - gone) / step).toInt()
        val spread = 58.dp.toPx().let { it * it }
        val band = 26.dp.toPx().let { it * it }
        val push = 7.dp.toPx()
        val small = 1.5.dp.toPx()
        val more = 3.1.dp.toPx()
        val reach = hypot(size.width, size.height)
        rest.start((2 * nx + 1) * (2 * ny + 1))
        for (j in -ny..ny) {
            val by = cy0 + j * step
            val rowSeen = ((cy0 - abs(j) * step - gone) / (edge - gone)).coerceIn(0f, 1f)
            for (i in -nx..nx) {
                val bx = cx0 + i * step
                val seen = rowSeen * ((cx0 - abs(i) * step - gone) / (edge - gone)).coerceIn(0f, 1f)
                var x = bx
                var y = by
                var k = 0f
                if (field.glow > 0f) {
                    val dx = bx - field.finger.x
                    val dy = by - field.finger.y
                    val d2 = dx * dx + dy * dy
                    if (d2 < spread * 5f) {
                        k = exp(-d2 / spread) * field.glow
                        if (d2 > 1f) { val d = sqrt(d2); x += dx / d * k * push; y += dy / d * k * push }
                    }
                }
                for (n in field.waves.indices) {
                    val w = field.waves[n]
                    val fade = 1f - w.age
                    if (w.at != null) {
                        val cx = if (w.at == Offset.Unspecified) cx0 else w.at.x
                        val cy = if (w.at == Offset.Unspecified) cy0 else w.at.y
                        val d = hypot(bx - cx, by - cy) - w.age * reach * .62f
                        if (abs(d) < band) k = maxOf(k, exp(-d * d / band) * fade)
                    } else {
                        val along = if (w.dx != 0f) bx / size.width else by / size.height
                        val h = (if (w.dx + w.dy > 0f) along else 1f - along) - (w.age * 1.35f - .15f)
                        if (abs(h) > .3f) continue
                        val q = exp(-h * h * 70f) * minOf(1f, fade * 1.6f)
                        k = maxOf(k, q * .9f)
                        x += w.dx * q * push
                        y += w.dy * q * push
                    }
                }
                if (k < .012f && seen == 1f) rest.add(bx, by)
                else drawCircle(ink, small + k * more, Offset(x, y), alpha = ((quiet + k * (1f - quiet)) * seen).coerceIn(0f, 1f))
            }
        }
        rest.draw(this, ink.copy(alpha = quiet), small * 2)
    }
}

private class Rest {
    private var points = FloatArray(0)
    private var count = 0
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND }

    fun start(most: Int) { if (points.size < most * 2) points = FloatArray(most * 2); count = 0 }
    fun add(x: Float, y: Float) { points[count++] = x; points[count++] = y }
    fun draw(scope: DrawScope, color: Color, width: Float) {
        paint.color = color.toArgb()
        paint.strokeWidth = width
        scope.drawContext.canvas.nativeCanvas.drawPoints(points, 0, count, paint)
    }
}

/**
 * The touchpad. Swiping moves the focus a step at a time, more steps the further it goes; resting
 * the finger at the end of a swipe keeps going. A tap is OK, a long one is OK held down.
 */
@Composable
fun TouchPad(field: Field, speed: Int, send: (Int, Press) -> Unit) {
    val feel = feel
    val scope = rememberCoroutineScope()
    val key by rememberUpdatedState(send)
    val per by rememberUpdatedState(when (speed) { 0 -> 62.dp; 2 -> 34.dp; else -> 46.dp })
    fun go(code: Int) { feel.tick(); field.wave(code); key(code, Press.Short) }
    Dots(
        field,
        Modifier
            .semantics {
                contentDescription = "Touchpad"
                onClick("OK") { key(Keys.OK, Press.Short); true }
                customActions = listOf("Up" to Keys.UP, "Down" to Keys.DOWN, "Left" to Keys.LEFT, "Right" to Keys.RIGHT)
                    .map { (name, code) -> CustomAccessibilityAction(name) { key(code, Press.Short); true } }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    var from = first.position
                    var moved = false
                    var held = false
                    var resting: Job? = null
                    field.touch(from, true)
                    val hold = scope.launch {
                        delay(450)
                        if (!moved) { held = true; feel.hold(); field.ring(first.position); key(Keys.OK, Press.Down) }
                    }
                    try { while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Main).changes.firstOrNull { it.id == first.id } ?: break
                        if (!change.pressed) { change.consume(); break }
                        if (change.positionChange() == Offset.Zero) continue
                        change.consume()
                        field.touch(change.position, false)
                        if (held) continue
                        // A fast finger covers several steps between two looks at it.
                        var code = 0
                        for (n in 0 until 4) {
                            val d = change.position - from
                            // (The first step comes a little sooner, so a flick is enough.)
                            val need = per.toPx() * if (moved) 1f else .62f
                            if (maxOf(abs(d.x), abs(d.y)) < need) break
                            moved = true
                            hold.cancel()
                            val side = abs(d.x) > abs(d.y)
                            code = if (side) { if (d.x > 0) Keys.RIGHT else Keys.LEFT } else if (d.y > 0) Keys.DOWN else Keys.UP
                            from = if (side) Offset(from.x + need * sign(d.x), change.position.y) else Offset(change.position.x, from.y + need * sign(d.y))
                            go(code)
                        }
                        if (code == 0) continue
                        val again = code
                        resting?.cancel()
                        resting = scope.launch {
                            delay(520)
                            var gap = 150L
                            while (true) { go(again); delay(gap); gap = (gap * 9 / 10).coerceAtLeast(70) }
                        }
                    }
                    } finally {
                        hold.cancel()
                        resting?.cancel()
                        field.lift()
                        if (held) key(Keys.OK, Press.Up)
                    }
                    if (!held && !moved) { feel.press(); field.ring(first.position); key(Keys.OK, Press.Short) }
                }
            }
    )
}
