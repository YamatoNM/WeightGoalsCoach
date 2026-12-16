package com.polar.pulsecoach.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.polar.pulsecoach.goals.GoalKind
import com.polar.pulsecoach.goals.GoalSource
import com.polar.pulsecoach.goals.GoalType
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseTextField
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText

private val DEADLINES = listOf<Int?>(null, 4, 8, 12)

@Composable
internal fun NewGoalDialog(draft: NewGoalDraft, nowValues: Map<GoalType, String>, vm: GoalsViewModel) {
    Dialog(onDismissRequest = vm::closeNewGoal) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(PulseColors.Surface, RoundedCornerShape(24.dp))
                .border(1.dp, PulseColors.BorderStrong, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("New goal", style = PulseText.ScreenTitle.copy(fontSize = 28.sp, lineHeight = 30.sp), color = PulseColors.Text)

            Section("What do you want to track?") {
                GoalType.values().toList().chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { t -> Chip(t.label, draft.type == t, { vm.onType(t) }, Modifier.weight(1f)) }
                    }
                }
            }

            val type = draft.type
            val now = nowValues[type]
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PulseTextField(
                    label = if (type.kind == GoalKind.WEEKLY) "Target per week, ${type.unit}" else "Target, ${type.unit}",
                    value = draft.target,
                    onValueChange = vm::onTarget,
                    placeholder = placeholder(type),
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                    error = draft.error
                )
                Text(
                    when {
                        now != null && type.kind == GoalKind.WEEKLY -> "This week so far: $now"
                        now != null -> "Now: $now"
                        type.source == GoalSource.DEVICE -> "Tracked from your Verity Sense once it records data."
                        else -> "No value yet. Log it on the Body tab and progress starts from there."
                    },
                    style = PulseText.Small,
                    color = PulseColors.TextMuted
                )
            }

            if (type == GoalType.ZONE_MINUTES_PER_WEEK) {
                Section("Heart rate zone") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..5).forEach { z -> Chip("Z$z", draft.zone == z, { vm.onZone(z) }, Modifier.weight(1f)) }
                    }
                }
            }

            if (type.kind == GoalKind.TARGET) {
                Section("Deadline") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DEADLINES.forEach { w ->
                            Chip(w?.let { "$it wk" } ?: "None", draft.deadlineWeeks == w, { vm.onDeadline(w) }, Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(Modifier)
            PrimaryButton("Add goal", onClick = vm::saveNewGoal)
            TextButton(onClick = vm::closeNewGoal, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = PulseColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = PulseText.Body.copy(fontSize = 13.sp), color = PulseColors.TextSecondary)
        content()
    }
}

private fun placeholder(type: GoalType) = when (type) {
    GoalType.SESSIONS_PER_WEEK -> "4"
    GoalType.ZONE_MINUTES_PER_WEEK -> "90"
    GoalType.WEIGHT -> "75.0"
    GoalType.BODY_FAT -> "18.0"
    GoalType.WAIST -> "84.0"
    GoalType.RESTING_HR -> "50"
}
