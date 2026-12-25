package com.mediumdev.tvremote.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.mediumdev.tvremote.Link
import com.mediumdev.tvremote.R
import com.mediumdev.tvremote.RemoteState
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.remote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The remote on the lock screen and in the shade, as a media player whose volume is the TV's:
 * the phone's volume buttons then move the TV's sound with the screen locked. It goes when the TV
 * goes off, and with the setting.
 */
class LockScreen : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private var volume: VolumeProvider? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "TV").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = remote.key(Keys.PLAY_PAUSE)
                override fun onPause() = remote.key(Keys.PLAY_PAUSE)
                override fun onSkipToNext() = remote.key(Keys.FORWARD)
                override fun onSkipToPrevious() = remote.key(Keys.REWIND)
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == "mute") remote.mute() else if (action == "power") remote.power()
                }
            })
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .addCustomAction("mute", getString(R.string.mute), R.drawable.ic_volume_x)
                    .addCustomAction("power", getString(R.string.power), R.drawable.ic_power)
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                    .build()
            )
        }
        show(remote.state.value)
        remote.hold(WHO)
        session.isActive = true
        scope.launch {
            remote.state.map { Triple(it.tv?.name, it.appName, it.link to it.on) }.distinctUntilChanged().collectLatest {
                val s = remote.state.value
                show(s)
                // Off, or out of reach for a while: nothing left to control.
                if (s.link == Link.On && !s.on) { delay(4000); stopSelf() } else if (s.link != Link.On) { delay(45_000); stopSelf() }
            }
        }
        scope.launch {
            remote.state.map { it.volume to it.maxVolume }.distinctUntilChanged().collectLatest { (level, max) ->
                if (level < 0) return@collectLatest
                val now = volume
                if (now != null && now.maxVolume == max) now.currentVolume = level
                else volume = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, max, level) {
                    override fun onAdjustVolume(direction: Int) { if (direction != 0) remote.volumeStep(direction > 0) }
                    override fun onSetVolumeTo(volume: Int) = remote.volume(volume)
                }.also { session.setPlaybackToRemote(it) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        scope.cancel()
        remote.release(WHO)
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun show(state: RemoteState) {
        val title = state.appName.ifEmpty { state.tv?.name.orEmpty() }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, state.tv?.name.orEmpty())
                .build()
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.lock_screen), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        fun action(icon: Int, label: Int, name: String) =
            Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), getString(label), Actions.intent(this, name)).build()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_remote)
            .setContentTitle(title)
            .setContentText(state.tv?.name)
            .setContentIntent(RemoteWidget.open(this))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(action(R.drawable.ic_volume_x, R.string.mute, "mute"))
            .addAction(action(R.drawable.ic_pause_filled, R.string.play_pause, "play"))
            .addAction(action(R.drawable.ic_power, R.string.power, "power"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(1, notification)
    }

    companion object {
        private const val WHO = "lock"
        private const val CHANNEL = "remote"

        /** Called while the app is still in front: Android starts no service from the background. */
        fun start(context: Context) { runCatching { context.startForegroundService(Intent(context, LockScreen::class.java)) } }
        fun stop(context: Context) { context.stopService(Intent(context, LockScreen::class.java)) }
    }
}
