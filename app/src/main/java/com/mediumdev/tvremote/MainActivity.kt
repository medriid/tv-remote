package com.mediumdev.tvremote

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediumdev.tvremote.system.LockScreen
import com.mediumdev.tvremote.ui.AppsPage
import com.mediumdev.tvremote.ui.Bar
import com.mediumdev.tvremote.ui.ControlsPage
import com.mediumdev.tvremote.ui.Field
import com.mediumdev.tvremote.ui.Look
import com.mediumdev.tvremote.ui.Motion
import com.mediumdev.tvremote.ui.RemotePage
import com.mediumdev.tvremote.ui.SettingsPage
import com.mediumdev.tvremote.ui.Setup
import com.mediumdev.tvremote.ui.Sheet
import com.mediumdev.tvremote.ui.Sheets
import com.mediumdev.tvremote.ui.isDark
import com.mediumdev.tvremote.ui.look
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private var tab by mutableIntStateOf(0)
    private var typing by mutableStateOf(false)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent)
        setContent {
            val state by remote.state.collectAsStateWithLifecycle()
            val dark = isDark(state.settings.theme)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(style, style)
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            }
            LaunchedEffect(state.settings.keepOn) {
                if (state.settings.keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            Look(state.settings.theme, state.settings.haptics) { Fading { change -> Everything(state, change) } }
        }
    }

    @Composable
    private fun Everything(state: RemoteState, fade: (() -> Unit) -> Unit) {
        var first by remember { mutableStateOf(state.tvs.isEmpty()) }
        var sheet by remember { mutableStateOf<Sheet?>(null) }
        if (state.tvs.isEmpty()) first = true
        Box(Modifier.fillMaxSize().background(look.ground)) {
            if (first) { Setup(remote, state, true) { first = false }; return@Box }
            Pages(state) { sheet = it }
            when (val open = sheet) {
                null -> {}
                Sheet.Settings -> SettingsPage(remote, state, fade, ::askNotifications) { sheet = null }
                Sheet.NewTv -> Setup(remote, state, false) { sheet = null }
                Sheet.PairAgain -> Setup(remote, state, false, state.tv) { sheet = null; remote.nudge() }
                else -> Sheets(remote, state, open) { sheet = it }
            }
        }
    }

    @Composable
    private fun Pages(state: RemoteState, open: (Sheet) -> Unit) {
        val field = remember { Field() }
        val at = animateFloatAsState(tab.toFloat(), Motion.soft(), label = "page")
        BackHandler(typing || tab != 0) { if (typing) typing = false else tab = 0 }
        // A text field opened on the TV: the keyboard comes by itself, once for each field, and goes with it.
        var last by remember { mutableIntStateOf(0) }
        LaunchedEffect(state.field?.counter) {
            val now = state.field?.counter ?: 0
            if (now != 0) { tab = 0; typing = true } else if (last != 0) typing = false
            last = now
        }
        // All three are ready before they are asked for (after the first is on screen), and drawn only when in sight.
        var ready by remember { mutableIntStateOf(1) }
        LaunchedEffect(Unit) { delay(400); ready = 2; delay(150); ready = 3 }
        Box(Modifier.fillMaxSize()) {
            for (i in 0..2) if (i < ready || i == tab) Box(
                Modifier.layout { page, space ->
                    val p = page.measure(space)
                    layout(p.width, p.height) {
                        if (abs(i - at.value) < 1f) p.placeWithLayer(0, 0) { translationX = (i - at.value) * p.width }
                    }
                }.fillMaxSize()
            ) {
                when (i) {
                    0 -> RemotePage(remote, state, typing, field, open)
                    1 -> state.tv?.let { AppsPage(remote, it, state.app, open) }
                    else -> ControlsPage(remote, state.tv?.cookie?.isNotEmpty() == true, state.output, state.pictureOff, state.sleepAt, open)
                }
            }
            Bar(
                remote, state.field, state.typed, tab, typing, { tab = it }, { on -> if (on) { tab = 0; remote.startTyping() }; typing = on },
                Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
            )
        }
    }

    /** Lets a change of the whole look (the theme) fade over the last picture of the old one. */
    @Composable
    private fun Fading(content: @Composable ((() -> Unit) -> Unit) -> Unit) {
        val scope = rememberCoroutineScope()
        val layer = rememberGraphicsLayer()
        var taking by remember { mutableStateOf(false) }
        var old by remember { mutableStateOf<ImageBitmap?>(null) }
        val left = remember { Animatable(0f) }
        Box(Modifier.fillMaxSize().drawWithContent {
            if (taking) { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) } else drawContent()
            old?.let { drawImage(it, alpha = left.value) }
        }) {
            content { change ->
                scope.launch {
                    taking = true
                    repeat(2) { withFrameNanos {} }
                    val picture = runCatching { layer.toImageBitmap() }.getOrNull()
                    left.snapTo(1f)
                    old = picture
                    taking = false
                    withFrameNanos {}
                    change()
                    withFrameNanos {}
                    left.animateTo(0f, tween(320))
                    old = null
                }
            }
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun follow(intent: Intent?) {
        when (intent?.action) {
            "$PREFIX.TYPE" -> { tab = 0; typing = true }
            "$PREFIX.APPS" -> { tab = 1; typing = false }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); follow(intent) }

    override fun onStart() {
        super.onStart()
        remote.hold("screen")
        remote.nudge()
        LockScreen.stop(this)
    }

    override fun onPause() {
        super.onPause()
        // (While still in front: Android starts no service from the background.)
        val state = remote.state.value
        if (!isChangingConfigurations && state.settings.lockScreen && state.link == Link.On && state.on) LockScreen.start(this)
    }

    override fun onStop() {
        super.onStop()
        remote.release("screen")
    }

    /** The phone's own volume buttons are the TV's while the remote is open. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        val state = remote.state.value
        if (!state.settings.volumeKeys || state.link != Link.On) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) remote.volumeStep(up)
        return true
    }

    private companion object { const val PREFIX = "com.mediumdev.tvremote" }
}
