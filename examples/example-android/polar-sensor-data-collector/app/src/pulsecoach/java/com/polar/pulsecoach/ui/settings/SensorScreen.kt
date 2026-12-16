package com.polar.pulsecoach.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.device.BluetoothPermissions
import com.polar.pulsecoach.device.VerityConnectionState
import com.polar.pulsecoach.ui.components.BackButton
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Sensor details: connection, live HR and HRV, what was stored today, and recording.
 * Pairing (scan, connect, forget) stays on the Settings card.
 */
@Composable
fun SensorScreen(onBack: () -> Unit, viewModel: SensorViewModel = hiltViewModel()) {
    val status by viewModel.status.collectAsState()
    val live by viewModel.live.collectAsState()
    val hrv by viewModel.hrv.collectAsState()
    val today by viewModel.today.collectAsState()
    val zones by viewModel.zones.collectAsState()
    val recording by viewModel.activeRecording.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val message by viewModel.message.collectAsState()
    val context = LocalContext.current
    // A session runs in the background with a notification; ask once so it can be shown.
    val startWithNotification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.startRecording()
    }
    val startSession = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !BluetoothPermissions.notificationsGranted(context)) {
            startWithNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else viewModel.startRecording()
    }

    // Live streams run only while this screen is shown and the app is in front.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setVisible(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.setVisible(true)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setVisible(false)
        }
    }

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }

    val connected = status.state == VerityConnectionState.CONNECTED
    // A reading older than 10 s is stale (sensor removed, out of range).
    val fresh = live?.takeIf { connected && now - it.timestamp < 10_000 }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BackButton(onBack)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("SETTINGS · VERITY SENSE", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
            Text("Sensor", style = PulseText.ScreenTitle, color = PulseColors.Text)
        }

        // Connection
        PulseCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(10.dp).background(stateColor(status.state), CircleShape))
                Text("Connection", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
                Text(stateText(status.state), style = PulseText.Small, color = PulseColors.TextMuted)
            }
            Row2("Sensor", status.deviceName ?: if (status.deviceId != null) "Polar Verity Sense" else null)
            Row2("Device ID", status.deviceId)
            Row2("Battery", status.batteryPercent?.let { "$it %" })
            Row2("Bluetooth", if (status.bluetoothOn) "On" else "Off")
            Row2("Permission", if (status.permissionsGranted) "Granted" else "Not granted")
            (message ?: status.error?.message)?.let { Text(it, style = PulseText.Small, color = PulseColors.Amber) }
            if (status.deviceId == null) {
                Text("No sensor paired. Pair one on the Settings card.", style = PulseText.Small, color = PulseColors.TextMuted)
            } else if (status.state == VerityConnectionState.DISCONNECTED && status.bluetoothOn && status.permissionsGranted) {
                SecondaryButton("Reconnect now", onClick = viewModel::reconnect, modifier = Modifier.fillMaxWidth())
            }
        }

        // Live
        PulseCard {
            Text("Live", style = PulseText.SectionTitle, color = PulseColors.Text)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fresh?.bpm?.takeIf { it > 0 }?.toString() ?: "—", style = PulseText.BigNumber, color = PulseColors.Accent)
                Text("bpm", style = PulseText.Body, color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 12.dp))
            }
            val zone = fresh?.bpm?.let { bpm -> zones.firstOrNull { it.number == HeartRateZones.zoneOf(bpm, zones) } }
            Row2("Zone", when {
                fresh == null -> null
                zones.isEmpty() -> "Add your age or max HR in the profile"
                zone == null -> "Below Zone 1"
                else -> zone.label
            })
            Row2("Skin contact", fresh?.contact?.let { if (it) "Yes" else "No: check the armband" })
            fresh?.rrsMs?.takeIf { it.isNotEmpty() }?.let { rr -> Row2("RR intervals", rr.joinToString(", ") { "$it ms" }) }
            Row2("Last PPI", hrv.lastPpiMs?.let { "$it ms" })
            Row2("HRV (RMSSD, 1 min)", hrv.rmssdMs?.let { "${it.roundToInt()} ms" } ?: if (connected && hrv.error == null) "Measuring… keep still" else null)
            hrv.error?.let { Text(it, style = PulseText.Small, color = PulseColors.Amber) }
            if (connected && hrv.error == null) {
                Text(
                    "While HRV is measured, Verity Sense updates heart rate every 5 seconds. The first values take about 25 seconds.",
                    style = PulseText.Small, color = PulseColors.TextMuted
                )
            }
            if (!connected) Text("Connect your sensor to see live data.", style = PulseText.Small, color = PulseColors.TextMuted)
        }

        // Today
        PulseCard {
            Text("Today", style = PulseText.SectionTitle, color = PulseColors.Text)
            val t = today
            Row2("Resting HR", t?.restingHr?.let { "${it.roundToInt()} bpm" } ?: "Needs 5 calm minutes of wear")
            Row2("Readings stored", t?.readings?.toString())
            Row2("Last stored", t?.lastStoredAt?.let { relative(it, now) })
            if (t != null && t.zoneMinutes.isNotEmpty()) ZoneBars(t.zoneMinutes)
        }

        // Recording
        PulseCard {
            Text("Recording", style = PulseText.SectionTitle, color = PulseColors.Text)
            val rec = recording
            if (rec != null) {
                Row2("Recording since", time(rec.startedAt))
                Row2("Elapsed", duration(now - rec.startedAt))
                Text("Keeps recording with the screen locked. Stop it here or from the notification.", style = PulseText.Small, color = PulseColors.TextMuted)
                PrimaryButton("Stop session", onClick = viewModel::stopRecording, modifier = Modifier.fillMaxWidth())
            } else {
                Row2("Sessions stored", sessions.size.toString())
                sessions.firstOrNull()?.let { last ->
                    Row2("Last session", "${dateTime(last.startedAt)} · ${last.durationMs?.let(::duration) ?: "open"}" +
                        (last.avgBpm?.let { " · avg $it bpm" } ?: ""))
                }
                if (connected) SecondaryButton("Start session", onClick = startSession, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Row2(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.TextMuted, modifier = Modifier.weight(1f))
        Text(value ?: "—", style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.Text)
    }
}

/** Minutes per zone as bars, Z1–Z5. */
@Composable
private fun ZoneBars(minutes: Map<Int, Float>) {
    val max = minutes.values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..5).forEach { z ->
            val m = minutes[z] ?: 0f
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Z$z", style = PulseText.Small, color = PulseColors.TextMuted)
                Box(Modifier.weight(1f).height(8.dp).background(PulseColors.Background, RoundedCornerShape(4.dp))) {
                    Box(Modifier.fillMaxWidth(m / max).height(8.dp).background(zoneColor(z), RoundedCornerShape(4.dp)))
                }
                Text("${m.roundToInt()} min", style = PulseText.Small, color = PulseColors.Text)
            }
        }
    }
}

private fun zoneColor(z: Int): Color = when (z) {
    1 -> PulseColors.TextMuted
    2 -> PulseColors.Cyan
    3 -> PulseColors.Yellow
    4 -> PulseColors.Amber
    else -> PulseColors.Accent
}

private fun stateText(state: VerityConnectionState) = when (state) {
    VerityConnectionState.CONNECTED -> "Connected"
    VerityConnectionState.CONNECTING -> "Connecting…"
    VerityConnectionState.DISCONNECTING -> "Disconnecting…"
    VerityConnectionState.DISCONNECTED -> "Not connected"
    VerityConnectionState.NO_DEVICE -> "Not paired"
}

private fun stateColor(state: VerityConnectionState): Color = when (state) {
    VerityConnectionState.CONNECTED -> PulseColors.Cyan
    VerityConnectionState.CONNECTING, VerityConnectionState.DISCONNECTING -> PulseColors.Amber
    else -> PulseColors.TextMuted
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_TIME = DateTimeFormatter.ofPattern("d MMM HH:mm")

private fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(TIME)

private fun dateTime(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return if (t.toLocalDate() == LocalDate.now()) "Today ${t.format(TIME)}" else t.format(DATE_TIME)
}

private fun duration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun relative(ms: Long, now: Long): String {
    val s = (now - ms) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        else -> dateTime(ms)
    }
}
