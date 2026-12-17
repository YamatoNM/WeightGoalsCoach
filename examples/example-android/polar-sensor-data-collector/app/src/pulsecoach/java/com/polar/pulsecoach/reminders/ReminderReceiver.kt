package com.polar.pulsecoach.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fires a reminder when its alarm goes off, and sets every alarm again after a reboot, an app
 * update or a clock or time-zone change (alarms don't survive those on their own).
 */
class ReminderReceiver : BroadcastReceiver() {

    /** Receivers can't take constructor injection; this reaches the app's singletons. */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun reminders(): ReminderRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        val reminders = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).reminders()
        when (intent.action) {
            ACTION_FIRE -> {
                val kind = ReminderKind.of(intent.getIntExtra(EXTRA_KIND, 0)) ?: return
                val pending = goAsync()
                scope.launch {
                    try {
                        reminders.fire(kind)
                    } finally {
                        pending.finish()
                    }
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> reminders.rescheduleAll()
        }
    }

    companion object {
        const val ACTION_FIRE = "com.polar.pulsecoach.REMINDER"
        const val EXTRA_KIND = "kind"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
