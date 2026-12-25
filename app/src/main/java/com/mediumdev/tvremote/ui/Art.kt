package com.mediumdev.tvremote.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediumdev.tvremote.R
import com.mediumdev.tvremote.data.TvApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Banners a BRAVIA serves for its apps, kept on the phone so the page is there at once. */
private object Pictures {
    private val memory = LruCache<String, ImageBitmap>(60)
    // (The TV's address may change; the picture does not.)
    private fun name(url: String) = "banner-" + url.substringAfter("://").substringAfter('/').hashCode().toUInt().toString(16)
    fun ready(url: String): ImageBitmap? = memory[name(url)]

    suspend fun load(context: Context, url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val name = name(url)
        val file = File(context.cacheDir, name)
        runCatching {
            if (!file.exists()) {
                val request = URL(url).openConnection() as HttpURLConnection
                request.connectTimeout = 5000
                request.readTimeout = 8000
                val data = request.inputStream.use { it.readBytes() }
                val part = File(context.cacheDir, "$name.part")
                part.writeBytes(data)
                part.renameTo(file)
            }
            BitmapFactory.decodeFile(file.path)?.asImageBitmap()?.also { memory.put(name, it) } ?: run { file.delete(); null }
        }.getOrNull()
    }
}

/** An app as a small banner: its own picture where the TV gives one, else its name. */
@Composable
fun AppArt(app: TvApp?, name: String, modifier: Modifier = Modifier, text: Int = 17) {
    val context = LocalContext.current
    val url = app?.icon.orEmpty()
    val picture by produceState(if (url.isEmpty()) null else Pictures.ready(url), url) { if (url.isNotEmpty() && value == null) value = Pictures.load(context, url) }
    val seen = remember(url) { Animatable(if (picture == null) 0f else 1f) }
    LaunchedEffect(url, picture != null) { if (picture != null) seen.animateTo(1f, tween(200)) }
    Box(modifier.clip(RoundedCornerShape(if (text > 14) 14.dp else 9.dp)).background(look.raised), Alignment.Center) {
        val shown = picture
        when {
            shown != null -> Image(shown, null, Modifier.fillMaxSize().graphicsLayer { alpha = seen.value }, contentScale = if (shown.width > shown.height * 1.4f) ContentScale.Crop else ContentScale.Fit)
            text > 14 -> Words(name, Modifier.padding(10.dp), text.sp, display = true, align = TextAlign.Center, lines = 2, height = (text * 1.25).sp)
            else -> Icon(R.drawable.ic_tv_minimal, 18.dp, look.muted)
        }
    }
}

/** Says whether the microphone may be used, and asks for it when it may not yet. */
@Composable
fun rememberMicrophone(): () -> Boolean {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return remember(context) {
        {
            val may = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!may) ask.launch(Manifest.permission.RECORD_AUDIO)
            may
        }
    }
}
