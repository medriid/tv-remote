package com.mediumdev.tvremote.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mediumdev.tvremote.remote
import kotlinx.coroutines.launch

/** Turns the TV off later. The phone keeps the time, so it works with any TV. */
class SleepTimer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val remote = context.remote
        val at = remote.store.sleepAt
        if (intent.action != ACTION) {
            // The phone was restarted: its alarms are gone.
            if (at > System.currentTimeMillis()) set(context, at) else if (at != 0L) remote.slept()
            return
        }
        if (at == 0L) return
        val pending = goAsync()
        remote.scope.launch {
            try { Actions.turnOff(remote) } finally { remote.slept(); pending.finish() }
        }
    }

    companion object {
        private const val ACTION = "com.mediumdev.tvremote.SLEEP"

        fun set(context: Context, at: Long) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = PendingIntent.getBroadcast(
                context, 1, Intent(context, SleepTimer::class.java).setAction(ACTION),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            alarms.cancel(intent)
            if (at == 0L) return
            runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }
                .onFailure { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }
        }
    }
}
