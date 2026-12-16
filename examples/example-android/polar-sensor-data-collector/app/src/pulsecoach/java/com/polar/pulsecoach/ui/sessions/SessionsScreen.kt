package com.polar.pulsecoach.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.device.ActiveRecording
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.sessions.WeekSummary
import com.polar.pulsecoach.ui.PulseScreenFrame
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Sessions tab: this week against the goal, a running workout, and the history. */
@Composable
fun SessionsScreen(
    onStartWorkout: () -> Unit,
    onOpenSession: (Long) -> Unit,
    viewModel: SessionsViewModel = hiltViewModel()
) {
    val ui by viewModel.ui.collectAsState()
    val recording by viewModel.activeRecording.collectAsState()
    PulseScreenFrame(
        eyebrow = viewModel.weekLabel,
        title = "Sessions",
        trailing = {
            IconButton(
                onClick = onStartWorkout,
                modifier = Modifier
                    .size(44.dp)
                    .background(PulseColors.Accent, CircleShape)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Start a workout", tint = PulseColors.OnAccent)
            }
        }
    ) {
        SessionsContent(ui, recording, onStartWorkout, onOpenSession, viewModel::setFilter)
    }
}

@Composable
fun SessionsContent(
    ui: SessionsUi,
    recording: ActiveRecording?,
    onStartWorkout: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onFilter: (com.polar.pulsecoach.sessions.Activity?) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { WeekCard(ui.week, ui.hasZones) }
        if (recording != null) {
            item { RecordingCard(recording, ui.rows.firstOrNull { it.workout.id == recording.sessionId }?.workout?.title, onStartWorkout) }
        }
        if (ui.activities.size > 1) {
            item {
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChoiceChip("All", ui.filter == null, { onFilter(null) })
                    ui.activities.forEach { a -> ChoiceChip(a.label, ui.filter == a, { onFilter(a) }) }
                }
            }
        }
        ui.error?.let { item { Text(it, style = PulseText.Body, color = PulseColors.Amber) } }
        if (ui.loaded && ui.rows.isEmpty() && ui.error == null) {
            item { EmptyCard(onStartWorkout, filtered = ui.filter != null) }
        }
        items(ui.rows.filter { it.workout.id != recording?.sessionId }, key = { it.workout.id }) { row ->
            SessionCard(row, onClick = { onOpenSession(row.workout.id) })
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun WeekCard(week: WeekSummary, hasZones: Boolean) {
    PulseCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCell(
                "Sessions",
                if (week.goal != null) "${week.sessions}/${week.goal}" else "${week.sessions}",
                Modifier.weight(1f)
            )
            StatCell("Time", SessionStats.total(week.totalMs), Modifier.weight(1f))
            StatCell("In zones", if (hasZones) SessionStats.total(week.zoneTotalMs) else "–", Modifier.weight(1f))
        }
        if (week.goal != null) {
            GoalProgress(week)
        }
        if (hasZones) {
            ZoneBar(week.zoneMs, height = 8)
            if (week.zoneTotalMs > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (1..5).forEach { z ->
                        val ms = week.zoneMs[z] ?: 0L
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(zoneColor(z), CircleShape))
                            Text(" Z$z ${(ms / 60_000)}m", style = PulseText.Small, color = PulseColors.TextMuted)
                        }
                    }
                }
            }
        } else {
            Text("Add your age or max HR in your profile to see time in zones.", style = PulseText.Small, color = PulseColors.TextMuted)
        }
    }
}

@Composable
private fun GoalProgress(week: WeekSummary) {
    val goal = week.goal ?: return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(goal.coerceAtMost(14)) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .background(if (i < week.sessions) PulseColors.Accent else PulseColors.BorderStrong, RoundedCornerShape(2.dp))
                )
            }
        }
        Text(SessionStats.weekText(week), style = PulseText.Small, color = if (week.goalReached) PulseColors.Accent else PulseColors.TextSecondary)
    }
}

@Composable
private fun RecordingCard(recording: ActiveRecording, title: String?, onOpen: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recording.sessionId) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.CoachBackground, RoundedCornerShape(20.dp))
            .border(1.dp, PulseColors.CoachBorder, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClickLabel = "Open the running workout", onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).background(PulseColors.Accent, CircleShape))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Recording · ${title ?: "Session"}", style = PulseText.SectionTitle, color = PulseColors.Text)
            Text("Tap to see live heart rate", style = PulseText.Small, color = PulseColors.CyanText)
        }
        Text(
            SessionStats.clock(now - recording.startedAt),
            style = PulseText.StatValue.copy(fontSize = 26.sp),
            color = PulseColors.Text
        )
    }
}

@Composable
private fun EmptyCard(onStartWorkout: () -> Unit, filtered: Boolean) {
    PulseCard {
        Text(
            if (filtered) "No sessions of this activity yet." else "No sessions yet. Record your first workout with your Verity Sense.",
            style = PulseText.Body,
            color = PulseColors.TextSecondary
        )
        if (!filtered) PrimaryButton("Start a workout", onStartWorkout)
    }
}

@Composable
private fun SessionCard(row: SessionRow, onClick: () -> Unit) {
    val w = row.workout
    val s = w.session
    Column(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.Surface, RoundedCornerShape(20.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClickLabel = "Open session", onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(w.title, style = PulseText.Body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text(whenLabel(s.startedAt), style = PulseText.Small.copy(fontFamily = com.polar.pulsecoach.ui.theme.PulseFonts.Mono), color = PulseColors.TextMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            s.durationMs?.let { Text(SessionStats.clock(it), style = PulseText.Small.copy(fontSize = 13.sp), color = PulseColors.TextSecondary) }
            if (s.avgBpm != null) {
                Text("avg ${s.avgBpm} bpm", style = PulseText.Small.copy(fontSize = 13.sp), color = PulseColors.TextSecondary)
                Text("max ${s.maxBpm}", style = PulseText.Small.copy(fontSize = 13.sp), color = PulseColors.TextSecondary)
            } else {
                Text("no heart rate", style = PulseText.Small.copy(fontSize = 13.sp), color = PulseColors.TextMuted)
            }
            w.detail?.rpe?.let { Text("RPE $it", style = PulseText.Small.copy(fontSize = 13.sp), color = PulseColors.TextSecondary) }
        }
        row.zoneMs?.let { ZoneBar(it) }
    }
}

/** "Today 07:10", "Yesterday 19:30", "Tue 19:30" this week, else "12 Nov 18:15". */
fun whenLabel(timestamp: Long, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
    val t = Instant.ofEpochMilli(timestamp).atZone(zone)
    val time = t.format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))
    val day = t.toLocalDate()
    return when {
        day == today -> "Today $time"
        day == today.minusDays(1) -> "Yesterday $time"
        day.isAfter(today.minusDays(7)) -> t.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + " $time"
        day.year == today.year -> t.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " $time"
        else -> t.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
    }
}
