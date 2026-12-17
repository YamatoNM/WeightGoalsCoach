package com.polar.pulsecoach.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.polar.polarsensordatacollector.R
import com.polar.pulsecoach.PulseCoachActivity
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.body.BodyStats
import com.polar.pulsecoach.heart.HrvRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Reminder settings of the signed-in account, the alarms that fire them, and the notifications.
 * Alarms are inexact (a 10-minute window) so no exact-alarm permission is needed. Signing out
 * cancels them; signing in schedules that account's.
 */
class ReminderRepository(
    private val context: Context,
    private val auth: AuthRepository,
    private val prefs: KeyValueStore,
    private val body: BodyRepository,
    private val hrv: HrvRepository,
    scope: CoroutineScope
) {
    private val version = MutableStateFlow(0)

    /** Null while signed out. */
    val settings: StateFlow<ReminderSettings?> =
        combine(auth.session.map { it?.profile?.email }.distinctUntilChanged(), version) { owner, _ ->
            owner?.let { Reminders.decode(prefs.getString(key(it))) }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        // Keep the alarms in step with whoever is signed in and what they chose.
        scope.launch { settings.collect { reschedule(it) } }
    }

    fun update(change: (ReminderSettings) -> ReminderSettings) {
        val owner = auth.session.value?.profile?.email ?: return
        synchronized(this) {
            prefs.putString(key(owner), Reminders.encode(change(Reminders.decode(prefs.getString(key(owner))))))
            version.value++
        }
    }

    /** Sets the next alarm of every reminder (after boot, a time change or an update). */
    fun rescheduleAll() = reschedule(current())

    /** Read straight from storage: right after a cold start [settings] may not have loaded yet. */
    private fun current(): ReminderSettings? =
        auth.session.value?.profile?.email?.let { Reminders.decode(prefs.getString(key(it))) }

    private fun reschedule(s: ReminderSettings?) {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        for (kind in ReminderKind.values()) schedule(kind, s?.let { Reminders.nextFire(kind, it, now) })
    }

    /** An alarm fired: notify if still useful, then set the next one. */
    suspend fun fire(kind: ReminderKind) {
        val s = current() ?: return schedule(kind, null)
        if (s.isOn(kind)) {
            Reminders.message(kind, state())?.let { notify(kind, it) }
        }
        // Strictly after now, so a late alarm never fires twice for the same slot.
        schedule(kind, Reminders.nextFire(kind, s, ZonedDateTime.now(ZoneId.systemDefault())))
    }

    /** Shows [kind]'s reminder right away, to try it. False when notifications are blocked. */
    fun sendTest(kind: ReminderKind): Boolean {
        // As if nothing was done yet and photos were due today.
        val m = Reminders.message(kind, ReminderState(LocalDate.now(), null, null, 0)) ?: return false
        return notify(kind, m)
    }

    fun notificationsAllowed(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private suspend fun state(): ReminderState {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val data = body.data.first()
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val weeks = data?.profile?.photoReminderWeeks?.takeIf { it > 0 } ?: BodyStats.DEFAULT_PHOTO_WEEKS
        return ReminderState(
            today = today,
            lastHrvDay = hrv.results.first().maxOfOrNull { it.timestamp }?.let(::day),
            lastWeighInDay = data?.weights?.maxOfOrNull { it.timestamp }?.let(::day),
            photoDaysUntil = data?.let { BodyStats.daysUntilNextPhotos(it.checkIns, weeks, today, zone) }
        )
    }

    private fun schedule(kind: ReminderKind, at: ZonedDateTime?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            kind.id,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE).putExtra(ReminderReceiver.EXTRA_KIND, kind.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (at == null) alarms.cancel(intent)
        else alarms.setWindow(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), WINDOW_MS, intent)
    }

    private fun notify(kind: ReminderKind, m: ReminderMessage): Boolean {
        if (!notificationsAllowed()) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "HRV check, weigh-in and progress photo reminders"
            }
        )
        val open = PendingIntent.getActivity(
            context,
            kind.id,
            Intent(context, PulseCoachActivity::class.java)
                .putExtra(PulseCoachActivity.EXTRA_OPEN_TAB, kind.tab)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(m.title)
            .setContentText(m.text)
            .setStyle(Notification.BigTextStyle().bigText(m.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_BASE + kind.id, notification)
        return true
    }

    private fun key(owner: String) = "reminders:$owner"

    private companion object {
        const val CHANNEL_ID = "pulse_reminders"
        const val NOTIFICATION_BASE = 7400
        const val WINDOW_MS = 10 * 60_000L
    }
}
