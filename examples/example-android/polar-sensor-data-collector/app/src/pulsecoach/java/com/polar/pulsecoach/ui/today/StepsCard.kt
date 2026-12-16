package com.polar.pulsecoach.ui.today

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.steps.DailySteps
import com.polar.pulsecoach.steps.StepPermissions
import com.polar.pulsecoach.steps.StepsRepository
import com.polar.pulsecoach.steps.StepsStatus
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class StepsViewModel @Inject constructor(private val steps: StepsRepository) : ViewModel() {
    val status: StateFlow<StepsStatus> = steps.status
    val today: StateFlow<Int?> = steps.today.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val week: StateFlow<List<DailySteps>> = steps.lastDays(7).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onPermissionsChanged() = steps.onPermissionsChanged()
}

/** Today's steps from the phone's step counter, with the last 7 days. */
@Composable
fun StepsCard(viewModel: StepsViewModel = hiltViewModel()) {
    val status by viewModel.status.collectAsState()
    val today by viewModel.today.collectAsState()
    val week by viewModel.week.collectAsState()
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.onPermissionsChanged() }
    // The permission may have been changed in system settings while away.
    LaunchedEffect(Unit) { viewModel.onPermissionsChanged() }

    PulseCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Steps", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text("FROM THIS PHONE", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
        }
        when {
            !status.sensorAvailable -> Text("This phone has no step counter.", style = PulseText.Small, color = PulseColors.TextMuted)
            !status.permissionGranted -> {
                Text(
                    "Allow Physical activity so Pulse Coach can count your steps with the phone. Your Verity Sense doesn't count steps.",
                    style = PulseText.Small, color = PulseColors.Amber
                )
                PrimaryButton("Count my steps", onClick = { StepPermissions.required?.let(launcher::launch) }, modifier = Modifier.fillMaxWidth())
                SecondaryButton(
                    "Open app settings",
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            else -> {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(fmt(today ?: 0), style = PulseText.StatValue.copy(fontSize = PulseText.StatValue.fontSize * 1.4f), color = PulseColors.Text)
                    Text("today", style = PulseText.Body, color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 4.dp))
                }
                val counted = week.filter { it.steps > 0 }
                if (counted.size > 1) {
                    WeekBars(week)
                    Text("7-day average ${fmt(counted.sumOf { it.steps } / counted.size)}", style = PulseText.Small, color = PulseColors.TextMuted)
                } else if ((today ?: 0) == 0) {
                    Text("Counting starts now. Steps show up as you walk.", style = PulseText.Small, color = PulseColors.TextMuted)
                }
            }
        }
    }
}

@Composable
private fun WeekBars(week: List<DailySteps>) {
    val max = week.maxOfOrNull { it.steps }?.takeIf { it > 0 } ?: 1
    val todayDay = LocalDate.now().toEpochDay()
    Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        week.forEach { d ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((d.steps.toFloat() / max).coerceAtLeast(0.03f))
                            .background(if (d.epochDay == todayDay) PulseColors.Accent else PulseColors.BorderStrong, RoundedCornerShape(4.dp))
                    )
                }
                Text(
                    LocalDate.ofEpochDay(d.epochDay).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

private fun fmt(n: Int) = NumberFormat.getIntegerInstance().format(n)
