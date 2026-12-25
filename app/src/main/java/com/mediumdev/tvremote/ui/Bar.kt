package com.mediumdev.tvremote.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.mediumdev.tvremote.*
import com.mediumdev.tvremote.R
import kotlinx.coroutines.delay
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import com.mediumdev.tvremote.atv.TvField

val BAR = 64.dp
private val GAP = 10.dp
private val PAD = 5.dp
private val TABS = listOf(R.drawable.ic_remote to "Remote", R.drawable.ic_layout_grid to "Apps", R.drawable.ic_sliders_horizontal to "Controls")

/**
 * The floating bar: a capsule of pages with a pill whose two edges ride their own springs, so it
 * stretches on its way, and an orb beside it that opens out into the text field for the TV while
 * the capsule closes to one icon. All of it is read while placing and drawing.
 */
@Composable
fun Bar(remote: Remote, field: TvField?, typed: String, tab: Int, typing: Boolean, onTab: (Int) -> Unit, onType: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var last by remember { mutableIntStateOf(tab) }
    val right = remember(tab) { (tab >= last).also { last = tab } }
    val left = animateFloatAsState(tab.toFloat(), if (right) Motion.soft() else Motion.quick(), label = "left")
    val end = animateFloatAsState(tab.toFloat(), if (right) Motion.quick() else Motion.soft(), label = "end")
    val open = animateFloatAsState(if (typing) 1f else 0f, spring(.86f, 260f), label = "open")
    val share = TABS.indices.map { animateFloatAsState(if (it == tab) 1f else 0f, Motion.soft(), label = "share") }
    val look = look

    Layout(
        {
            Spacer(Modifier.shell(look))
            Spacer(Modifier.drawBehind { drawRoundRect(look.accent, cornerRadius = CornerRadius(size.height / 2)) })
            TABS.forEachIndexed { i, (icon, name) ->
                val lit = animateFloatAsState(if (i == tab) 1f else 0f, tween(200), label = "lit")
                val ink = { lerp(look.muted, look.onAccent, lit.value) }
                Row(
                    Modifier.graphicsLayer { alpha = 1f - open.value.coerceIn(0f, 1f) * (1f - share[i].value.coerceIn(0f, 1f)) * 1.6f }
                        .pressable(name, give = .95f) { if (typing) onType(false) else onTab(i) }.semantics { selected = i == tab },
                    Arrangement.Center, Alignment.CenterVertically
                ) {
                    val word = { (share[i].value * (1f - open.value * 1.5f)).coerceIn(0f, 1f) }
                    Icon(icon, 22.dp, ink = ink)
                    Words(name, Modifier.part(word).padding(start = 7.dp).graphicsLayer { alpha = ((word() - .5f) * 2f).coerceIn(0f, 1f) }, 14.sp, FontWeight.SemiBold, ink = ink)
                }
            }
            Row(Modifier.clip(RoundedCornerShape(BAR / 2)).shell(look), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(BAR).pressable("Type on the TV", give = .9f, enabled = !typing) { onType(true) }, Alignment.Center) { Icon(R.drawable.ic_keyboard, 23.dp) }
                if (typing) TypeField(remote, field, typed, Modifier.weight(1f).graphicsLayer { alpha = ((open.value - .3f) / .5f).coerceIn(0f, 1f) }) { onType(false) }
            }
        },
        modifier.fillMaxWidth().height(BAR)
    ) { parts, space ->
        val w = space.maxWidth
        val h = BAR.roundToPx()
        val gap = GAP.roundToPx()
        val pad = PAD.toPx()
        val t = open.value.coerceIn(0f, 1f)
        val full = w - h - gap
        val capsule = lerp(full.toFloat(), h.toFloat(), t)
        // A page's icon, and the page that is open: nothing and all of the capsule once it has closed.
        val inner = full - 2 * pad
        val wide = inner / (TABS.size + 1.5f) * 2.5f
        val rest = (inner - wide) / (TABS.size - 1) * (1f - t)
        val active = lerp(wide, h - 2 * pad, t)
        val inside = (h - 2 * pad).toInt()
        val shell = parts[0].measure(Constraints.fixed(capsule.toInt(), h))
        val from = left.value * rest
        val pill = parts[1].measure(Constraints.fixed((end.value * rest + active - from).coerceAtLeast(0f).toInt(), inside))
        val widths = share.map { rest + (active - rest) * it.value }
        val tabs = widths.mapIndexed { i, each -> parts[2 + i].measure(Constraints.fixed(each.coerceAtLeast(0f).toInt(), inside)) }
        // The orb takes what the capsule leaves, so the gap between them never changes.
        val orb = parts.last().measure(Constraints.fixed(w - gap - capsule.toInt(), h))
        layout(w, h) {
            shell.place(0, 0)
            pill.place((pad + from).roundToInt(), pad.roundToInt())
            var x = pad
            tabs.forEachIndexed { i, p -> if (p.width > 4) p.place(x.roundToInt(), pad.roundToInt()); x += widths[i] }
            orb.place(w - orb.width, 0)
        }
    }
}

private fun Modifier.shell(look: Palette) = drawBehind {
    val line = 1.dp.toPx()
    val round = CornerRadius(size.height / 2)
    drawRoundRect(look.surface, cornerRadius = round)
    drawRoundRect(look.line, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), round, androidx.compose.ui.graphics.drawscope.Stroke(line))
}

/** Takes [share] of the width its content would like. */
private fun Modifier.part(share: () -> Float) = layout { measurable, constraints ->
    val inside = measurable.measure(Constraints(maxHeight = constraints.maxHeight))
    layout((inside.width * share()).toInt(), inside.height) { inside.place(0, 0) }
}

@Composable
private fun TypeField(remote: Remote, field: TvField?, typed: String, modifier: Modifier, done: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var value by remember { mutableStateOf(TextFieldValue(typed, TextRange(typed.length))) }
    // The TV moved to another field, or a recent text was picked.
    LaunchedEffect(typed) { if (typed != value.text) value = TextFieldValue(typed, TextRange(typed.length)) }
    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
    val secret = Remote.secret(field)
    fun send() { remote.enter(); done() }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value, { value = it; if (it.text != remote.state.value.typed) remote.type(it.text) },
            Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Text on the TV" },
            singleLine = true,
            textStyle = TextStyle(color = look.text, fontSize = 17.sp, fontFamily = Sans, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(look.text),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = !secret, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onAny = { send() })
        ) { inside ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.text.isEmpty()) Words(field?.label?.ifEmpty { null } ?: "Type on the TV", size = 17.sp, color = look.faint)
                inside()
            }
        }
        if (value.text.isNotEmpty()) Box(Modifier.size(40.dp).pressable("Clear") { value = TextFieldValue(""); remote.type("") }, Alignment.Center) { Icon(R.drawable.ic_x, 19.dp, look.muted) }
        Box(Modifier.padding(end = 6.dp).size(52.dp).pressable("Enter", onClick = ::send).background(look.accent), Alignment.Center) { Icon(R.drawable.ic_search, 22.dp, look.onAccent) }
    }
}
