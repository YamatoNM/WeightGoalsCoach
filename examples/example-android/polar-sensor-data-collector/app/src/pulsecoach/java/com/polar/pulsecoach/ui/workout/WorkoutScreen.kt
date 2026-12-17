package com.polar.pulsecoach.ui.workout

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.device.BluetoothPermissions
import com.polar.pulsecoach.device.HrReading
import com.polar.pulsecoach.device.VerityConnectionState
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.sessions.ActivityPicker
import com.polar.pulsecoach.ui.sessions.EffortAndNotes
import com.polar.pulsecoach.ui.sessions.HrChart
import com.polar.pulsecoach.ui.sessions.StatCell
import com.polar.pulsecoach.ui.sessions.ZoneBar
import com.polar.pulsecoach.ui.sessions.ZoneTable
import com.polar.pulsecoach.ui.sessions.onZoneColor
import com.polar.pulsecoach.ui.sessions.zoneColor
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlinx.coroutines.delay

/** A reading older than this is stale (sensor off the arm or out of range). */
private const val STALE_MS = 10_000L

/**
 * Full-screen live workout from the design: pick an activity, start, watch HR and zones,
 * finish, then add effort and notes. Closing the screen leaves a running workout recording.
 */
@Composable
fun WorkoutScreen(
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: WorkoutViewModel = hiltViewModel()
) {
    val status by viewModel.status.collectAsState()
    val recording by viewModel.activeRecording.collectAsState()
    val running by viewModel.running.collectAsState()
    val activity by viewModel.activity.collectAsState()
    val live by viewModel.live.collectAsState()
    val totals by viewModel.totals.collectAsState()
    val finished by viewModel.finished.collectAsState()
    val zones by viewModel.zones.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val message by viewModel.message.collectAsState()
    val context = LocalContext.current

    // The running workout shows a notification with Stop; ask once so it can be shown.
    val startWithNotification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.start() }
    val start = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !BluetoothPermissions.notificationsGranted(context)) {
            startWithNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else viewModel.start()
    }

    // Live HR streams only while this screen is in front.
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
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    var confirmFinish by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf("") }
    var rpe by rememberSaveable { mutableStateOf<Int?>(null) }

    val f = finished
    val rec = recording
    WorkoutLayout(
        status = status,
        onClose = onClose,
        bottom = {
            when {
                f != null -> {
                    SecondaryButton("Skip", onClick = onClose, modifier = Modifier.weight(1f))
                    PrimaryButton("Save", onClick = { viewModel.save(notes, rpe, onClose) }, modifier = Modifier.weight(1f), loading = busy)
                }
                rec != null -> {
                    SecondaryButton("Hide", onClick = onClose, modifier = Modifier.weight(1f))
                    PrimaryButton("Finish", onClick = { confirmFinish = true }, modifier = Modifier.weight(1f), loading = busy)
                }
                else -> PrimaryButton(
                    "Start ${activity.label.lowercase()}",
                    onClick = start,
                    enabled = status.state == VerityConnectionState.CONNECTED,
                    loading = busy
                )
            }
        }
    ) {
        when {
            f != null -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("WORKOUT FINISHED", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
                    Text(f.summary, style = PulseText.Body, color = PulseColors.TextSecondary)
                }
                ActivityPicker(activity, viewModel::pick)
                PulseCard {
                    Row {
                        StatCell("Duration", f.workout.session.durationMs?.let { SessionStats.clock(it) } ?: "–", Modifier.weight(1f))
                        StatCell("Avg HR", f.avgBpm?.toString() ?: "–", Modifier.weight(1f), unit = "bpm")
                        StatCell("Max HR", f.maxBpm?.toString() ?: "–", Modifier.weight(1f), unit = "bpm")
                    }
                    HrChart(f.samples, zones)
                }
                if (zones.isNotEmpty()) {
                    PulseCard {
                        Text("Time in zones", style = PulseText.SectionTitle, color = PulseColors.Text)
                        ZoneTable(f.zoneMs, zones)
                    }
                }
                EffortAndNotes(rpe, { rpe = it }, notes, { notes = it })
            }
            rec != null -> LiveContent(rec, running?.activity ?: activity, viewModel::pick, status, live, totals, zones, now)
            else -> SetupContent(activity, viewModel::pick, status, live, now, onOpenSettings)
        }
        message?.let { Text(it, style = PulseText.Body, color = PulseColors.Amber) }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            backgroundColor = PulseColors.Surface,
            title = { Text("Finish this workout?", color = PulseColors.Text) },
            text = { Text("Recording stops and the session is saved.", color = PulseColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    notes = ""
                    rpe = null
                    viewModel.stop()
                }) { Text("Finish", color = PulseColors.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going", color = PulseColors.Text) } }
        )
    }
}

/** Close button + sensor chip on top, scrolling body, fixed bottom bar with the main actions. */
@Composable
private fun WorkoutLayout(
    status: VerityStatus,
    onClose: () -> Unit,
    bottom: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().background(PulseColors.Background)) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(44.dp)
                        .background(PulseColors.Surface, CircleShape)
                        .border(1.dp, PulseColors.BorderStrong, CircleShape)
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = PulseColors.Text)
                }
                Spacer(Modifier.weight(1f))
                SensorChip(status)
            }
            content()
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(PulseColors.NavBackground)
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = bottom
        )
    }
}

@Composable
private fun SensorChip(status: VerityStatus) {
    val (dot, label) = when (status.state) {
        VerityConnectionState.CONNECTED -> PulseColors.Cyan to (status.deviceName ?: "Verity Sense") + (status.batteryPercent?.let { " · $it%" } ?: "")
        VerityConnectionState.CONNECTING -> PulseColors.Amber to "Connecting…"
        VerityConnectionState.NO_DEVICE -> PulseColors.TextMuted to "No sensor"
        else -> PulseColors.Zone5 to "Sensor disconnected"
    }
    Row(
        Modifier
            .height(32.dp)
            .background(PulseColors.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Text("  $label", style = PulseText.Small, color = PulseColors.Text)
    }
}

@Composable
private fun SetupContent(
    activity: Activity,
    onPick: (Activity) -> Unit,
    status: VerityStatus,
    live: HrReading?,
    now: Long,
    onOpenSettings: () -> Unit
) {
    // Same live HR as during a workout, so you can see the sensor works before starting.
    val fresh = live?.takeIf { status.state == VerityConnectionState.CONNECTED && it.bpm > 0 && now - it.timestamp < STALE_MS }
    ActivityPicker(activity, onPick)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("HEART RATE · VERITY SENSE", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = fresh?.let { "${it.bpm} beats per minute" } ?: "No heart rate"
            }
        ) {
            Text(
                fresh?.bpm?.toString() ?: "––",
                style = PulseText.BigNumber.copy(fontSize = 104.sp, lineHeight = 90.sp),
                color = if (fresh != null) PulseColors.TextBright else PulseColors.BorderStrong
            )
            Text(" bpm", style = PulseText.Body.copy(fontSize = 22.sp), color = PulseColors.TextMuted)
        }
    }
    val note = when (status.state) {
        VerityConnectionState.CONNECTED ->
            "Your Verity Sense is ready. Heart rate is recorded about once a second and keeps recording with the screen off."
        VerityConnectionState.CONNECTING -> "Connecting to your Verity Sense… Turn it on and keep it close to the phone."
        VerityConnectionState.NO_DEVICE -> "Pair your Verity Sense in Settings to record workouts."
        else -> status.error?.message ?: "Your Verity Sense isn't connected. Turn it on; Pulse Coach reconnects on its own."
    }
    InfoNote(note)
    if (status.state == VerityConnectionState.NO_DEVICE || !status.permissionsGranted || !status.bluetoothOn) {
        SecondaryButton("Open settings", onClick = onOpenSettings, modifier = Modifier.fillMaxWidth())
    }
    if (activity == Activity.SWIM) {
        InfoNote("Swim: optical HR under water can drop out. Gaps aren't counted in zone time.")
    }
}

@Composable
private fun LiveContent(
    recording: ActiveRecording,
    activity: Activity,
    onPick: (Activity) -> Unit,
    status: VerityStatus,
    live: HrReading?,
    totals: LiveTotals,
    zones: List<HeartRateZone>,
    now: Long
) {
    val connected = status.state == VerityConnectionState.CONNECTED
    val fresh = live?.takeIf { connected && it.bpm > 0 && now - it.timestamp < STALE_MS }
    val zone = fresh?.let { HeartRateZones.zoneOf(it.bpm, zones) } ?: 0

    ActivityPicker(activity, onPick)

    Row(verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("HEART RATE · VERITY SENSE", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = fresh?.let { "${it.bpm} beats per minute" } ?: "No heart rate"
                }
            ) {
                Text(
                    fresh?.bpm?.toString() ?: "––",
                    style = PulseText.BigNumber.copy(fontSize = 104.sp, lineHeight = 90.sp),
                    color = if (fresh != null) PulseColors.TextBright else PulseColors.BorderStrong
                )
                Text(" bpm", style = PulseText.Body.copy(fontSize = 22.sp), color = PulseColors.TextMuted)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (zone > 0) {
                Text(
                    "Zone $zone",
                    style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = onZoneColor(zone),
                    modifier = Modifier
                        .background(zoneColor(zone), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Text(
                SessionStats.clock(now - recording.startedAt),
                style = PulseText.StatValue.copy(fontSize = 30.sp),
                color = PulseColors.Text,
                modifier = Modifier.semantics { contentDescription = "Elapsed ${SessionStats.clock(now - recording.startedAt)}" }
            )
        }
    }

    if (zones.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            (1..5).forEach { z ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .background(if (z == zone) zoneColor(z) else zoneColor(z).copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                )
            }
        }
    }

    when {
        !connected -> InfoNote(
            when (status.state) {
                VerityConnectionState.CONNECTING -> "Reconnecting to your Verity Sense… Still recording: heart rate continues when it's back."
                else -> "Sensor disconnected. Still recording: heart rate continues when your Verity Sense reconnects. " +
                    "The gap isn't counted in zone time."
            },
            warning = true
        )
        fresh == null -> InfoNote("Waiting for heart rate. Check the sensor sits snugly on your skin.")
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricTile("Avg HR", totals.avgBpm?.toString() ?: "–", "bpm", Modifier.weight(1f))
        MetricTile("Max HR", totals.maxBpm?.toString() ?: "–", "bpm", Modifier.weight(1f))
    }
    if (zones.isNotEmpty()) {
        val zone3Plus = (3..5).sumOf { totals.zoneMs[it] ?: 0L }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile("Zone 3+", SessionStats.clock(zone3Plus), "min", Modifier.weight(1f))
            MetricTile("In zones", SessionStats.clock(totals.zoneMs.values.sum()), "min", Modifier.weight(1f))
        }
        PulseCard {
            Text("Time in zones so far", style = PulseText.SectionTitle, color = PulseColors.Text)
            ZoneBar(totals.zoneMs, height = 8)
            ZoneTable(totals.zoneMs, zones)
        }
    } else {
        InfoNote("Add your age or max HR in your profile to see zones.")
    }
}

@Composable
private fun MetricTile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(PulseColors.Surface, RoundedCornerShape(18.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        StatCell(label, value, unit = unit)
        Text("VERITY SENSE", style = PulseText.Eyebrow.copy(fontSize = 10.sp), color = PulseColors.NavInactive)
    }
}

@Composable
private fun InfoNote(text: String, warning: Boolean = false) {
    Text(
        text,
        style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 19.sp),
        color = if (warning) Color(0xFFF7D9B5) else PulseColors.MapChipText,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (warning) Color(0xFF2A1D10) else PulseColors.CoachBackground, RoundedCornerShape(16.dp))
            .border(1.dp, if (warning) Color(0xFF4A3418) else PulseColors.CoachBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
}
