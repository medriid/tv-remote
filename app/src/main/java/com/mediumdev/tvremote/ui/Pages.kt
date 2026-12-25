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
import androidx.compose.ui.layout.layout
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import java.text.DateFormat
import java.util.Date

@Composable
private fun Title(text: String, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp).padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically
) { Words(text, Modifier.weight(1f), 26.sp, display = true); end() }

/** What the TV can show: its inputs in a row, then its apps by their own banners. */
@Composable
fun AppsPage(remote: Remote, tv: Tv, front: String, open: (Sheet) -> Unit) {
    var input by remember(tv.id) { mutableStateOf("") }
    LaunchedEffect(front) { input = "" }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Title("Apps") { RoundButton(R.drawable.ic_plus, "Add an app") { open(Sheet.AddApp) } }
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, BAR + 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (tv.inputs.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(Modifier.wideAs(16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tv.inputs, { it.uri }) { i -> Pill(i.name, filled = input == i.uri) { input = i.uri; remote.show(i) } }
                }
            }
            if (tv.sony && tv.cookie.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.fillMaxWidth().height(72.dp).pressable(shape = RoundedCornerShape(20.dp), give = .985f) { open(Sheet.Sony) }.background(look.surface)
                        .border(1.dp, look.line, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(R.drawable.ic_tv_minimal, 24.dp); Spacer(Modifier.width(15.dp))
                    Words("Get this TV's apps and inputs", Modifier.weight(1f), 16.sp, FontWeight.SemiBold)
                    Icon(R.drawable.ic_chevron_right, 20.dp, look.muted)
                }
            }
            items(tv.apps, { it.link }) { app ->
                val ring = animateFloatAsState(if (input.isEmpty() && front.isNotEmpty() && app.isPackage(front)) 1f else 0f, Motion.quick(), label = "ring")
                val accent = look.accent
                Box(
                    Modifier.animateItem().fillMaxWidth().aspectRatio(16 / 9f)
                        .drawBehind {
                            val line = 2.dp.toPx()
                            if (ring.value > 0f) drawRoundRect(accent, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(17.dp.toPx()), Stroke(line), ring.value.coerceIn(0f, 1f))
                        }
                        .graphicsLayer { scaleX = 1f - ring.value * .055f; scaleY = 1f - ring.value * .1f }
                        .pressable(app.name, RoundedCornerShape(14.dp), give = .95f, onHold = { open(Sheet.App(app)) }) { remote.open(app) }
                ) {
                    AppArt(app, app.name, Modifier.fillMaxSize())
                    if (app.pinned) Box(Modifier.padding(7.dp).size(24.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .55f)), Alignment.Center) { Icon(R.drawable.ic_pin, 13.dp, Color.White) }
                }
            }
        }
    }
}

/** Runs past the page's side padding, to the edges of the screen. */
private fun Modifier.wideAs(side: Dp) = layout { measurable, constraints ->
    val w = constraints.maxWidth + 2 * side.roundToPx()
    val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(constraints.maxWidth, p.height) { p.place(-side.roundToPx(), 0) }
}

@Composable
fun ControlsPage(remote: Remote, registered: Boolean, output: String, pictureOff: Boolean, sleepAt: Long, open: (Sheet) -> Unit) {
    val look = look
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Title("Controls") { RoundButton(R.drawable.ic_settings, "Settings") { open(Sheet.Settings) } }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 10.dp).navigationBarsPadding().padding(bottom = BAR + 30.dp),
            Arrangement.spacedBy(12.dp)
        ) {
            Card {
                var picked by remember { mutableIntStateOf(0) }
                val left by produceState(0L, sleepAt) { while (true) { value = (sleepAt - System.currentTimeMillis()).coerceAtLeast(0); delay(10_000) } }
                Row(verticalAlignment = Alignment.Bottom) {
                    Words("Sleep timer", Modifier.weight(1f), 18.sp, display = true)
                    if (sleepAt > 0) Words("Off at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sleepAt))}", color = look.muted, size = 14.sp, weight = FontWeight.Normal)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    for (m in listOf(0, 15, 30, 60, 90)) {
                        val on = if (m == 0) sleepAt == 0L else sleepAt > 0 && picked == m && left >= 0
                        Pill(if (m == 0) "Off" else "$m", Modifier.weight(1f).semantics { if (m > 0) contentDescription = "$m minutes" }, on, tight = true) { picked = m; remote.sleepIn(m) }
                    }
                }
            }
            if (registered && output.isNotEmpty()) Card {
                Words("Sound from", size = 18.sp, display = true)
                Spacer(Modifier.height(14.dp))
                val outputs = listOf("speaker" to "TV", "audioSystem" to "Sound system")
                Segments(outputs.map { it.second }, outputs.indexOfFirst { it.first == output }) { remote.output(outputs[it].first) }
            }
            val tiles = buildList<Triple<Int, String, () -> Unit>> {
                if (registered) add(Triple(R.drawable.ic_moon, "Screen off") { remote.picture(!pictureOff) })
                else add(Triple(R.drawable.ic_external_link, "Inputs") { remote.key(Keys.INPUT) })
                add(Triple(R.drawable.ic_captions, "Subtitles") { remote.key(Keys.CAPTIONS) })
                add(Triple(R.drawable.ic_numbers, "Numbers") { open(Sheet.Numbers) })
                add(Triple(R.drawable.ic_tv_minimal, "TV settings") { remote.key(Keys.SETTINGS) })
                add(Triple(R.drawable.ic_link_2, "Open a link") { open(Sheet.OpenLink) })
                add(Triple(R.drawable.ic_info, "Info") { remote.key(Keys.INFO) })
            }
            tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (icon, name, act) ->
                        val lit = name == "Screen off" && pictureOff
                        val on = animateFloatAsState(if (lit) 1f else 0f, tween(180), label = "tile")
                        val ink = { lerp(look.text, look.onAccent, on.value) }
                        Column(
                            Modifier.weight(1f).height(100.dp).pressable(shape = RoundedCornerShape(20.dp), give = .96f, onClick = act).semantics { selected = lit }
                                .drawBehind { drawRect(lerp(look.surface, look.accent, on.value)) }.border(1.dp, look.line, RoundedCornerShape(20.dp)).padding(17.dp),
                            Arrangement.SpaceBetween
                        ) { Icon(icon, 23.dp, ink = ink); Words(name, weight = FontWeight.SemiBold, ink = ink) }
                    }
                }
            }
        }
    }
}
