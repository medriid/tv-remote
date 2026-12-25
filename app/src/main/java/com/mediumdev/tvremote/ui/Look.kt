package com.mediumdev.tvremote.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediumdev.tvremote.R
import com.mediumdev.tvremote.data.ThemeMode

/** Neutral greys with one accent: white on dark, near-black on light. */
@Immutable
data class Palette(
    val dark: Boolean,
    val ground: Color, val surface: Color, val raised: Color, val high: Color,
    val line: Color, val strongLine: Color,
    val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val onAccent: Color, val danger: Color
)

private val Dark = Palette(
    true, Color(0xFF0C0C0D), Color(0xFF151517), Color(0xFF1C1C1F), Color(0xFF36363C),
    Color(0xFF25252A), Color(0xFF36363C), Color(0xFFF2F2F3), Color(0xFFA3A3AB), Color(0xFF85858E),
    Color(0xFFF2F2F3), Color(0xFF0C0C0D), Color(0xFFF87171)
)
private val Black = Dark.copy(ground = Color.Black, surface = Color(0xFF0B0B0B), raised = Color(0xFF161618), high = Color(0xFF2C2C31))
private val Light = Palette(
    false, Color(0xFFF7F7F8), Color.White, Color(0xFFEFEFF1), Color(0xFFD9D9DE),
    Color(0xFFE2E2E6), Color(0xFFCFCFD5), Color(0xFF141416), Color(0xFF5F5F68), Color(0xFF6F6F78),
    Color(0xFF141416), Color.White, Color(0xFFDC2626)
)

val LocalPalette = staticCompositionLocalOf { Dark }
val LocalFeel = staticCompositionLocalOf<Feel> { error("No feel") }
val look: Palette @Composable get() = LocalPalette.current
val feel: Feel @Composable get() = LocalFeel.current

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    else -> true
}

@Composable
fun Look(mode: ThemeMode, haptics: Boolean, content: @Composable () -> Unit) {
    val palette = if (mode == ThemeMode.Black) Black else if (isDark(mode)) Dark else Light
    val view = LocalView.current
    val feel = remember(view, haptics) { Feel(view, haptics) }
    CompositionLocalProvider(LocalPalette provides palette, LocalFeel provides feel, content = content)
}

/** What a finger feels. */
class Feel(private val view: View, private val on: Boolean) {
    private fun play(code: Int) { if (on) view.performHapticFeedback(code) }
    /** One step: a swipe that moved the focus, a volume level. */
    fun tick() = play(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    fun press() = play(HapticFeedbackConstants.VIRTUAL_KEY)
    fun hold() = play(HapticFeedbackConstants.LONG_PRESS)
    fun yes() = play(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    fun no() = play(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
}

/** Springs of mass 1: soft for up and down, bouncy sideways, quick for what leads. */
object Motion {
    fun <T> soft(): SpringSpec<T> = spring(dampingRatio = .84f, stiffness = 170f)
    fun <T> bouncy(): SpringSpec<T> = spring(dampingRatio = .62f, stiffness = 300f)
    fun <T> quick(): SpringSpec<T> = spring(dampingRatio = .74f, stiffness = 420f)
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = .55f, stiffness = 700f)
    val standard = CubicBezierEasing(.2f, 0f, 0f, 1f)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun sans(weight: FontWeight) = Font(R.font.dm_sans, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
val Sans = FontFamily(sans(FontWeight.Normal), sans(FontWeight.Medium), sans(FontWeight.SemiBold))
val Display = FontFamily(Font(R.font.space_grotesk, FontWeight.SemiBold))

@Composable
fun Words(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 15.sp, weight: FontWeight = FontWeight.Medium,
    color: Color = look.text, display: Boolean = false, align: TextAlign = TextAlign.Unspecified, lines: Int = 1, height: TextUnit = TextUnit.Unspecified,
    /** A colour that moves: read while drawing, so the text is not laid out again. */
    ink: ColorProducer? = null
) = BasicText(
    text, modifier,
    TextStyle(
        color = color, fontSize = size, textAlign = align, lineHeight = height,
        fontWeight = if (display) FontWeight.SemiBold else weight, fontFamily = if (display) Display else Sans,
        letterSpacing = if (display && size.value > 20) (-.3).sp else TextUnit.Unspecified
    ),
    maxLines = lines, overflow = TextOverflow.Ellipsis, color = ink
)

@Composable
fun Icon(@DrawableRes id: Int, size: Dp = 22.dp, color: Color = look.text, modifier: Modifier = Modifier) = Icon(id, size, modifier) { color }

/** The same with a colour that moves. */
@Composable
fun Icon(@DrawableRes id: Int, size: Dp, modifier: Modifier = Modifier, ink: () -> Color) {
    val painter = painterResource(id)
    Spacer(modifier.size(size).drawBehind { with(painter) { draw(this@drawBehind.size, colorFilter = ColorFilter.tint(ink())) } })
}
