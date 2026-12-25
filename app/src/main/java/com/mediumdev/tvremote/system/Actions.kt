package com.mediumdev.tvremote.system

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.net.toUri
import com.mediumdev.tvremote.MainActivity
import com.mediumdev.tvremote.R
import com.mediumdev.tvremote.Remote
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.net.Links
import com.mediumdev.tvremote.remote
import kotlinx.coroutines.launch

/** What can be done without opening the app. */
object Actions {
    const val DO = "com.mediumdev.tvremote.DO"

    val all: Map<String, (Remote) -> Unit> = mapOf(
        "power" to { r -> r.power() },
        "mute" to { r -> r.mute() },
        "up" to { r -> r.volumeStep(true) },
        "down" to { r -> r.volumeStep(false) },
        "play" to { r -> r.key(Keys.PLAY_PAUSE) }
    )

    /** Off, never on: nothing happens to a TV that is off already. */
    suspend fun turnOff(remote: Remote) = remote.once { if (it.state.value.on) it.key(Keys.POWER) }

    fun intent(context: Context, name: String): PendingIntent = PendingIntent.getBroadcast(
        context, name.hashCode(), Intent(context, RemoteWidget::class.java).setAction(DO).setData("do:$name".toUri()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}

/** The home screen widget; it also carries out what the widget and the lock screen ask for. */
class RemoteWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Actions.DO) return super.onReceive(context, intent)
        val act = Actions.all[intent.data?.schemeSpecificPart] ?: return
        val pending = goAsync()
        val remote = context.remote
        remote.scope.launch {
            try {
                if (!remote.once(act) && intent.data?.schemeSpecificPart == "power") remote.power()
            } finally { pending.finish() }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget)
        for ((id, name) in listOf(R.id.power to "power", R.id.down to "down", R.id.mute to "mute", R.id.up to "up", R.id.play to "play"))
            views.setOnClickPendingIntent(id, Actions.intent(context, name))
        views.setOnClickPendingIntent(R.id.open, open(context))
        manager.updateAppWidget(ids, views)
    }

    companion object {
        fun open(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 2, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** Quick Settings: one tap to the remote. */
class RemoteTile : TileService() {
    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(RemoteWidget.open(this))
        else startActivityAndCollapse(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** "Share" from any app: the link opens on the TV. Shows nothing but a word at the bottom. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val remote = app.remote
        val link = Links.find(intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.dataString.orEmpty())
        val tv = remote.state.value.tv
        fun say(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        when {
            tv == null -> startActivity(Intent(this, MainActivity::class.java))
            link == null -> say(getString(R.string.no_link))
            else -> remote.scope.launch {
                val sent = remote.once { it.open(link) }
                say(app.getString(if (sent) R.string.opened_on else R.string.not_reachable, tv.name))
            }
        }
        finish()
    }
}
