package com.polar.pulsecoach.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.polar.polarsensordatacollector.R
import com.polar.pulsecoach.PulseCoachActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps Pulse Coach alive with the screen locked or the app in the background, so the
 * Verity Sense stays connected and [VerityRepository] keeps storing HR. Runs while
 * [VerityRepository.needsBackground] is true (a recording, or background logging with a
 * paired sensor) and stops itself when it turns false. Started by [VerityBackgroundRunner].
 */
@AndroidEntryPoint
class VerityService : Service() {
    @Inject lateinit var verity: VerityRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastBpm: Int? = null
    private var lastBpmAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_RECORDING) {
            scope.launch {
                try { verity.stopRecording() } catch (e: VerityException) { Log.w(TAG, "Stop from notification failed", e) }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        } catch (e: Exception) {
            // E.g. Bluetooth permission missing (Android 14 requires it for connectedDevice),
            // or a start from the background that Android refuses.
            Log.w(TAG, "Couldn't run in the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            scope.launch { verity.heartRate.collect { if (it.bpm > 0) { lastBpm = it.bpm; lastBpmAt = System.currentTimeMillis() } } }
            scope.launch {
                verity.needsBackground.collect { needed ->
                    if (!needed) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
            scope.launch {
                while (true) {
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification())
                    delay(5_000)
                }
            }
        }
        return START_STICKY
    }

    private var started = false

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Verity Sense", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while Pulse Coach records or logs heart rate in the background."
            }
        )
        val status = verity.status.value
        val recording = verity.activeRecording.value
        val now = System.currentTimeMillis()
        val bpm = lastBpm?.takeIf { now - lastBpmAt < 15_000 && status.isConnected }

        val title = if (recording != null) "Recording session · ${elapsed(now - recording.startedAt)}" else "Logging heart rate"
        val text = buildList {
            add(
                when (status.state) {
                    VerityConnectionState.CONNECTED -> bpm?.let { "$it bpm" } ?: "Connected"
                    VerityConnectionState.CONNECTING -> "Connecting to your Verity Sense…"
                    else -> "Verity Sense not connected, reconnects when in range"
                }
            )
            status.batteryPercent?.let { add("sensor $it %") }
        }.joinToString(" · ")

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, PulseCoachActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (recording != null) {
            val stop = PendingIntent.getService(
                this, 1,
                Intent(this, VerityService::class.java).setAction(ACTION_STOP_RECORDING),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(Notification.Action.Builder(null, "Stop session", stop).build())
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "VerityService"
        private const val NOTIFICATION_ID = 7301
        private const val CHANNEL_ID = "verity_background"
        private const val ACTION_STOP_RECORDING = "com.polar.pulsecoach.STOP_RECORDING"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, VerityService::class.java))
            } catch (e: Exception) {
                // Android 12+ refuses foreground starts from the background; the next start
                // from the app (opening it, starting a session) tries again.
                Log.w(TAG, "Couldn't start the background service", e)
            }
        }

        private fun elapsed(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0)
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }
    }
}

/** Starts [VerityService] whenever the device layer needs to run in the background. App-wide singleton. */
class VerityBackgroundRunner(context: Context, verity: VerityRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        val app = context.applicationContext
        scope.launch {
            // Wait until the account's state is loaded, then follow it.
            verity.status.first()
            verity.needsBackground.collect { if (it) VerityService.start(app) }
        }
    }
}
