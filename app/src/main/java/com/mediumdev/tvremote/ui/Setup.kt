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
import androidx.compose.ui.geometry.Offset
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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import com.mediumdev.tvremote.atv.Pairing
import com.mediumdev.tvremote.net.Discovery
import com.mediumdev.tvremote.net.FoundTv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Step { Find, Address, Code, Sony, Pad }

/** From nothing to a working remote: which TV, its code, a BRAVIA's second code, swipe or buttons. */
@Composable
fun Setup(remote: Remote, state: RemoteState, first: Boolean, again: Tv? = null, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = feel
    var step by remember { mutableStateOf(if (again != null) Step.Code else Step.Find) }
    var tv by remember { mutableStateOf(again?.let { FoundTv(it.name, it.host) }) }
    var service by remember { mutableStateOf(again?.service.orEmpty()) }
    var added by remember { mutableStateOf<Tv?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val found by remember { Discovery.tvs(context) }.collectAsState(emptyList())

    fun next() { step = if (first) Step.Pad else return onDone() }
    fun back() { when (step) { Step.Address -> step = Step.Find; Step.Code -> if (again != null) onDone() else step = Step.Find; Step.Find -> if (!first) onDone(); else -> next() } }
    BackHandler(!(first && step == Step.Find)) { back() }

    Column(Modifier.fillMaxSize().background(look.ground).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
        val steps = if (first) listOf(Step.Find, Step.Code, Step.Sony, Step.Pad) else listOf(Step.Find, Step.Code, Step.Sony)
        val at = steps.indexOf(if (step == Step.Address) Step.Find else step)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 28.dp), Arrangement.spacedBy(8.dp)) {
            steps.indices.forEach { i ->
                val part by animateFloatAsState(if (i <= at) 1f else 0f, Motion.soft(), label = "step")
                Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(50)).background(look.high)) { Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).background(look.accent)) }
            }
        }
        AnimatedContent(
            step, Modifier.weight(1f),
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally(Motion.soft()) { it / 4 * way } + fadeIn(tween(220, 60))) togetherWith (slideOutHorizontally(Motion.soft()) { -it / 5 * way } + fadeOut(tween(110)))
            }, label = "setup"
        ) { now ->
            Column(Modifier.fillMaxSize()) {
                @Composable fun head(text: String) = Words(text, size = 30.sp, display = true, lines = 3, height = 36.sp)
                when (now) {
                    Step.Find -> {
                        head("Pick your TV.")
                        Spacer(Modifier.height(24.dp))
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                            found.forEach { f -> TvRow(f.name, state.tvs.any { it.service == f.name }) { tv = f; service = f.name; trouble = null; step = Step.Code } }
                            if (found.isEmpty()) Searching()
                        }
                        Spacer(Modifier.height(12.dp))
                        Pill("Type an address", Modifier.fillMaxWidth(), height = 58.dp) { step = Step.Address }
                        Spacer(Modifier.height(22.dp))
                    }
                    Step.Address -> {
                        head("Where is it?")
                        Spacer(Modifier.height(24.dp))
                        Entry("", "192.168.0.10", "Next", KeyboardType.Uri) { t -> if (t.isNotBlank()) { tv = FoundTv("TV", t.trim()); service = ""; trouble = null; step = Step.Code } }
                    }
                    Step.Code -> {
                        head("Type the code\non your TV.")
                        Spacer(Modifier.height(28.dp))
                        val to = tv
                        if (to != null) Code(remote, to, trouble, { trouble = it }) { pairing ->
                            val made = remote.add(to.name, to.host, service, pairing)
                            added = made
                            feel.yes()
                            if (made.sony && made.cookie.isEmpty()) step = Step.Sony else next()
                        }
                    }
                    Step.Sony -> {
                        head("One more code,\nfor apps and inputs.")
                        Spacer(Modifier.height(28.dp))
                        added?.let { t -> Column(Modifier.weight(1f)) { SonyCode(remote, t) { next() } } }
                        Pill("Skip", Modifier.fillMaxWidth(), height = 54.dp) { next() }
                        Spacer(Modifier.height(22.dp))
                    }
                    Step.Pad -> {
                        head("Swipe or buttons?")
                        Spacer(Modifier.height(26.dp))
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
                            PadChoice("Swipe", state.settings.pad == PadStyle.Swipe, Modifier.weight(1f)) { remote.set { it.copy(pad = PadStyle.Swipe) } }
                            PadChoice("Buttons", state.settings.pad == PadStyle.Buttons, Modifier.weight(1f)) { remote.set { it.copy(pad = PadStyle.Buttons) } }
                        }
                        Spacer(Modifier.weight(1f))
                        Pill("Start", Modifier.fillMaxWidth(), filled = true, height = 58.dp, onClick = onDone)
                        Spacer(Modifier.height(22.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TvRow(name: String, paired: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(78.dp).pressable(shape = RoundedCornerShape(20.dp), give = .98f, onClick = onClick)
        .background(look.surface).border(1.dp, look.line, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Icon(R.drawable.ic_tv_minimal, 26.dp); Spacer(Modifier.width(15.dp))
    Words(name, Modifier.weight(1f), 17.sp, FontWeight.SemiBold)
    Icon(if (paired) R.drawable.ic_check else R.drawable.ic_chevron_right, 20.dp, look.muted)
}

/** Waves run over the dots while it looks around. */
@Composable
private fun Searching() {
    val field = remember { Field() }
    LaunchedEffect(Unit) { while (true) { field.ring(null); delay(1100) } }
    Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(30.dp)).background(look.surface).border(1.dp, look.line, RoundedCornerShape(30.dp))) { Dots(field) }
    Words("Looking for TVs on this Wi-Fi", Modifier.fillMaxWidth().padding(top = 4.dp), color = look.muted, align = TextAlign.Center, weight = FontWeight.Normal)
}

@Composable
private fun ColumnScope.Code(remote: Remote, tv: FoundTv, trouble: String?, onTrouble: (String?) -> Unit, onPaired: suspend (Pairing) -> Unit) {
    val scope = rememberCoroutineScope()
    val feel = feel
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableIntStateOf(0) }
    var round by remember { mutableIntStateOf(0) }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var busy by remember { mutableStateOf(false) }
    DisposableEffect(round) {
        val p = remote.pairing(tv.host)
        val job = scope.launch {
            val opened = withContext(Dispatchers.IO) { runCatching { p.start(remote.phoneName) } }
            if (opened.isSuccess) { pairing = p; onTrouble(null) } else onTrouble("Can't reach ${tv.name}")
        }
        // (Closing takes the code off the TV's screen again.)
        onDispose { job.cancel(); pairing = null; Thread { p.close() }.start() }
    }
    CodeBoxes(code, Pairing.CODE_LENGTH, wrong)
    if (trouble != null) {
        Spacer(Modifier.height(22.dp))
        Words(trouble, color = look.muted, lines = 2)
        Spacer(Modifier.height(14.dp))
        Pill("Try again", filled = true) { code = ""; onTrouble(null); round++ }
    }
    Spacer(Modifier.weight(1f))
    KeyPad("123AB456CD789EF".toList(), pairing != null && !busy && code.length < 6, { code = code.dropLast(1) }) { c ->
        code += c
        val p = pairing
        if (code.length == 6 && p != null) {
            busy = true
            scope.launch {
                val done = withContext(Dispatchers.IO) { runCatching { p.finish(code) } }
                when {
                    done.getOrNull() == true -> onPaired(p)
                    // A slip of the finger: the same code still counts.
                    done.isSuccess -> { feel.no(); wrong++; delay(350); code = ""; busy = false }
                    else -> { feel.no(); wrong++; delay(350); code = ""; busy = false; round++ }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** A slot for each character. They shake when the code was wrong. */
@Composable
fun CodeBoxes(code: String, length: Int, wrong: Int) {
    val shake = remember { Animatable(0f) }
    LaunchedEffect(wrong) { if (wrong > 0) shake.animateTo(0f, keyframes { durationMillis = 300; -9f at 50; 9f at 120; -6f at 190; 3f at 250 }) }
    Row(
        Modifier.fillMaxWidth().offset { IntOffset(shake.value.dp.roundToPx(), 0) }.semantics(mergeDescendants = true) { contentDescription = "Code, ${code.length} of $length" },
        Arrangement.spacedBy(8.dp, Alignment.Start), Alignment.CenterVertically
    ) {
        repeat(length) { i ->
            if (length == 6 && i == 3) Box(Modifier.size(8.dp, 2.dp).background(look.strongLine))
            val c = code.getOrNull(i)
            val here = i == code.length
            val pop by animateFloatAsState(if (c != null) 1f else .96f, Motion.press(), label = "pop")
            Box(
                Modifier.weight(1f).widthIn(max = 64.dp).height(60.dp).graphicsLayer { scaleX = pop; scaleY = pop }.clip(RoundedCornerShape(14.dp)).background(look.surface)
                    .border(if (here) 2.dp else 1.dp, if (here) look.text.copy(alpha = .8f) else if (c != null) look.text.copy(alpha = .35f) else look.strongLine, RoundedCornerShape(14.dp)),
                Alignment.Center
            ) { if (c != null) Words("$c", size = 24.sp, display = true) else if (here) Box(Modifier.size(2.dp, 24.dp).background(look.text)) }
        }
    }
}

/** Only the characters a code can have. The last row is 0 and delete. */
@Composable
fun KeyPad(keys: List<Char>, enabled: Boolean, onDelete: () -> Unit, onKey: (Char) -> Unit) {
    val across = if (keys.size > 9) 5 else 3
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        @Composable fun RowScope.cell(label: String, on: Boolean, act: () -> Unit, inside: @Composable () -> Unit) = Box(
            Modifier.weight(1f).height(60.dp).graphicsLayer { alpha = if (on) 1f else .5f }.pressable(label, RoundedCornerShape(16.dp), enabled = on, onClick = act).background(look.raised), Alignment.Center
        ) { inside() }
        keys.chunked(across).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) { row.forEach { c -> cell("$c", enabled, { onKey(c) }) { Words("$c", size = 22.sp, display = true) } } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp)) {
            Spacer(Modifier.weight(1f))
            cell("0", enabled, { onKey('0') }) { Words("0", size = 22.sp, display = true) }
            cell("Delete", true, onDelete) { Icon(R.drawable.ic_delete, 22.dp) }
            repeat(across - 3) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun PadChoice(name: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ring by animateFloatAsState(if (on) 1f else 0f, tween(180), label = "ring")
    Column(
        modifier.height(236.dp).pressable(shape = RoundedCornerShape(24.dp), give = .97f, onClick = onClick).semantics { selected = on }.background(look.surface)
            .border(1.dp, look.line, RoundedCornerShape(24.dp)).border(2.dp, look.accent.copy(alpha = ring), RoundedCornerShape(24.dp)),
        Arrangement.Center, Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(124.dp), Alignment.Center) {
            if (name == "Swipe") {
                val field = remember { Field() }
                LaunchedEffect(on) { while (on) { for (k in listOf(Keys.RIGHT, Keys.DOWN, Keys.LEFT, Keys.UP)) { field.wave(k); delay(1000) } } }
                Dots(field)
            } else Box(Modifier.size(108.dp).clip(RoundedCornerShape(50)).background(look.raised)) {
                Icon(R.drawable.ic_chevron_up, 20.dp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
                Icon(R.drawable.ic_chevron_down, 20.dp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
                Icon(R.drawable.ic_chevron_left, 20.dp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
                Icon(R.drawable.ic_chevron_right, 20.dp, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
                Box(Modifier.align(Alignment.Center).size(40.dp).clip(RoundedCornerShape(50)).background(look.accent))
            }
        }
        Spacer(Modifier.height(20.dp))
        Words(name, size = 16.sp, weight = FontWeight.SemiBold)
    }
}
