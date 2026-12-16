package com.polar.pulsecoach.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polar.pulsecoach.sessions.Activity
import com.polar.pulsecoach.sessions.Rpe
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText

/** Segmented activity picker from the Workout design (one row of pills in a rounded track). */
@Composable
fun ActivityPicker(selected: Activity?, onSelect: (Activity) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(PulseColors.Surface, RoundedCornerShape(24.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(24.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Activity.values().forEach { a ->
            val on = a == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (on) PulseColors.Text else PulseColors.Surface)
                    .clickable(role = Role.RadioButton, onClick = { onSelect(a) })
                    .semantics { contentDescription = a.label + if (on) ", selected" else "" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    a.label,
                    style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = if (on) PulseColors.Background else PulseColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

/** Effort (RPE 1–10) as ten tappable cells, tap again to clear; then a notes field. */
@Composable
fun EffortAndNotes(rpe: Int?, onRpe: (Int?) -> Unit, notes: String, onNotes: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("How hard was it?", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text(
                rpe?.let { "RPE $it · ${Rpe.label(it)}" } ?: "Optional",
                style = PulseText.Small,
                color = if (rpe != null) PulseColors.Text else PulseColors.TextMuted
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Rpe.RANGE.forEach { n ->
                val on = rpe != null && n <= rpe
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (on) rpeColor(n) else PulseColors.Surface)
                        .border(1.dp, if (n == rpe) PulseColors.Text else PulseColors.BorderStrong, RoundedCornerShape(10.dp))
                        .clickable(role = Role.RadioButton, onClick = { onRpe(if (rpe == n) null else n) })
                        .semantics { contentDescription = "Effort $n of 10, ${Rpe.label(n)}" + if (n == rpe) ", selected" else "" },
                    contentAlignment = Alignment.Center
                ) {
                    Text("$n", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = if (on) onZoneColor(rpeZone(n)) else PulseColors.TextSecondary)
                }
            }
        }
        OutlinedTextField(
            value = notes,
            onValueChange = { if (it.length <= MAX_NOTES) onNotes(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
            textStyle = PulseText.Body,
            placeholder = { Text("Notes (optional): how it felt, the route, what to change", color = PulseColors.NavInactive) },
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = TextFieldDefaults.outlinedTextFieldColors(
                textColor = PulseColors.Text,
                backgroundColor = PulseColors.Surface,
                cursorColor = PulseColors.Accent,
                focusedBorderColor = PulseColors.Accent,
                unfocusedBorderColor = PulseColors.BorderStrong
            )
        )
    }
}

private fun rpeZone(n: Int) = (n + 1) / 2

private fun rpeColor(n: Int) = zoneColor(rpeZone(n))

const val MAX_NOTES = 1000
