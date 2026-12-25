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
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.ui.platform.LocalUriHandler
import kotlin.coroutines.cancellation.CancellationException

const val HOME_PAGE = "https://github.com/medriid/tv-remote"

@Composable
fun SettingsPage(remote: Remote, state: RemoteState, fade: (() -> Unit) -> Unit, askNotifications: () -> Unit, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val here = remember { Animatable(0f) }
    LaunchedEffect(Unit) { here.animateTo(1f, spring(.9f, 380f)) }
    fun leave() { scope.launch { here.animateTo(0f, tween(200, easing = Motion.standard)); onGone() } }
    PredictiveBackHandler { events ->
        try { events.collect { here.snapTo(1f - it.progress * .25f) }; leave() }
        catch (e: CancellationException) { scope.launch { here.animateTo(1f, Motion.quick()) }; throw e }
    }
    val s = state.settings
    val web = LocalUriHandler.current
    Column(
        Modifier.fillMaxSize().graphicsLayer { translationX = (1f - here.value) * size.width; alpha = (here.value * 2f).coerceIn(0f, 1f) }
            .background(look.ground).pointerInput(Unit) { detectTapGestures {} }.statusBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp, 8.dp, 16.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).pressable("Back") { leave() }, Alignment.Center) { Icon(R.drawable.ic_arrow_left, 22.dp) }
            Words("Settings", Modifier.padding(start = 4.dp), 26.sp, display = true)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 10.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            Card(padding = 0.dp) {
                SettingRow(R.drawable.ic_hand, "Pad", if (s.pad == PadStyle.Swipe) "Swipe" else "Buttons") { remote.set { it.copy(pad = if (it.pad == PadStyle.Swipe) PadStyle.Buttons else PadStyle.Swipe) } }
                if (s.pad == PadStyle.Swipe) { Line(); SettingRow(R.drawable.ic_gauge, "Swipe speed", listOf("Slow", "Normal", "Fast")[s.speed.coerceIn(0, 2)]) { remote.set { it.copy(speed = (it.speed + 1) % 3) } } }
                Line(); SettingRow(R.drawable.ic_arrow_right_left, "Volume on the left", on = s.volumeLeft) { remote.set { it.copy(volumeLeft = !it.volumeLeft) } }
            }
            Card(padding = 0.dp) {
                SettingRow(R.drawable.ic_smartphone, "Phone volume buttons", on = s.volumeKeys) { remote.set { it.copy(volumeKeys = !it.volumeKeys) } }
                Line(); SettingRow(R.drawable.ic_lock, "Lock screen remote", on = s.lockScreen) { if (!s.lockScreen) askNotifications(); remote.set { it.copy(lockScreen = !it.lockScreen) } }
                Line(); SettingRow(R.drawable.ic_activity, "Vibration", on = s.haptics) { remote.set { it.copy(haptics = !it.haptics) } }
                Line(); SettingRow(R.drawable.ic_sun, "Keep screen on", on = s.keepOn) { remote.set { it.copy(keepOn = !it.keepOn) } }
            }
            Card(padding = 0.dp) {
                SettingRow(R.drawable.ic_palette, "Theme", s.theme.name) { fade { remote.set { it.copy(theme = ThemeMode.entries[(it.theme.ordinal + 1) % ThemeMode.entries.size]) } } }
                if (state.recent.isNotEmpty()) { Line(); SettingRow(R.drawable.ic_trash, "Clear typed texts") { remote.clearRecent() } }
                Line(); SettingRow(R.drawable.ic_info, "About", BuildConfig.VERSION_NAME) { runCatching { web.openUri(HOME_PAGE) } }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
