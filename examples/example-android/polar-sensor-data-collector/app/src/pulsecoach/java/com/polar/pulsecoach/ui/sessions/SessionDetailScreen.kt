package com.polar.pulsecoach.ui.sessions

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.Rpe
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.ui.components.BackButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText

/** One recorded session: HR chart, zones, numbers, notes and effort, and delete. */
@Composable
fun SessionDetailScreen(onBack: () -> Unit, viewModel: SessionDetailViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsState()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(ui.gone) { if (ui.gone) onBack() }

    val w = ui.workout
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BackButton(onBack)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                (w?.session?.startedAt?.let { whenLabel(it) } ?: "Session").uppercase(),
                style = PulseText.Eyebrow, color = PulseColors.TextMuted
            )
            Text(w?.title ?: "", style = PulseText.ScreenTitle, color = PulseColors.Text)
        }
        if (ui.loading || w == null) {
            Text("Loading…", style = PulseText.Body, color = PulseColors.TextMuted)
            return@Column
        }
        Text(ui.summary, style = PulseText.Body, color = PulseColors.TextSecondary)

        PulseCard {
            Row {
                StatCell("Duration", w.session.durationMs?.let { SessionStats.clock(it) } ?: "Running", Modifier.weight(1f))
                StatCell("Avg HR", ui.avgBpm?.toString() ?: "–", Modifier.weight(1f), unit = "bpm")
                StatCell("Max HR", ui.maxBpm?.toString() ?: "–", Modifier.weight(1f), unit = "bpm")
            }
        }

        PulseCard {
            Text("Heart rate", style = PulseText.SectionTitle, color = PulseColors.Text)
            HrChart(ui.samples, ui.zones)
        }

        PulseCard {
            Text("Time in zones", style = PulseText.SectionTitle, color = PulseColors.Text)
            if (ui.zones.isEmpty()) {
                Text("Add your age or max HR in your profile to see time in zones.", style = PulseText.Body, color = PulseColors.TextMuted)
            } else {
                ZoneBar(ui.zoneMs, height = 8)
                ZoneTable(ui.zoneMs, ui.zones)
            }
        }

        PulseCard {
            Row {
                Text("Effort and notes", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = true }) { Text("Edit", color = PulseColors.Accent) }
            }
            val d = w.detail
            Text(
                d?.rpe?.let { "RPE $it of 10 · ${Rpe.label(it)}" } ?: "No effort rating",
                style = PulseText.Body.copy(fontWeight = FontWeight.Medium),
                color = if (d?.rpe != null) PulseColors.Text else PulseColors.TextMuted
            )
            Text(d?.notes ?: "No notes", style = PulseText.Body, color = if (d?.notes != null) PulseColors.TextSecondary else PulseColors.TextMuted)
        }

        ui.message?.let { Text(it, style = PulseText.Body, color = PulseColors.Amber) }

        SecondaryButton("Delete session", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(), contentColor = PulseColors.Accent)
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            backgroundColor = PulseColors.Surface,
            title = { Text("Delete this session?", color = PulseColors.Text) },
            text = { Text("Its heart rate, notes and effort are deleted from this phone. This can't be undone.", color = PulseColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete() // the screen closes when the session is gone
                }) { Text("Delete", color = PulseColors.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = PulseColors.Text) } }
        )
    }

    if (editing && w != null) {
        EditDetailDialog(
            activity = w.activity,
            rpe = w.detail?.rpe,
            notes = w.detail?.notes ?: "",
            onDismiss = { editing = false },
            onSave = { a, n, r ->
                editing = false
                viewModel.save(a, n, r)
            }
        )
    }
}

@Composable
private fun EditDetailDialog(
    activity: Activity?,
    rpe: Int?,
    notes: String,
    onDismiss: () -> Unit,
    onSave: (Activity, String, Int?) -> Unit
) {
    var a by rememberSaveable { mutableStateOf(activity ?: Activity.OTHER) }
    var r by rememberSaveable { mutableStateOf(rpe) }
    var n by rememberSaveable { mutableStateOf(notes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = PulseColors.Background,
        title = { Text("Edit session", color = PulseColors.Text, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Activity.values().forEach { x -> ChoiceChip(x.label, x == a, { a = x }) }
                }
                EffortAndNotes(r, { r = it }, n, { n = it })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(a, n, r) }) { Text("Save", color = PulseColors.Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = PulseColors.Text) } }
    )
}
