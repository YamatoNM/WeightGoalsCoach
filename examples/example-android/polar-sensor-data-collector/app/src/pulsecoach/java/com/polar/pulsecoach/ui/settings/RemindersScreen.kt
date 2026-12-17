package com.polar.pulsecoach.ui.settings

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.polar.pulsecoach.reminders.ReminderKind
import com.polar.pulsecoach.reminders.ReminderRepository
import com.polar.pulsecoach.reminders.ReminderSettings
import com.polar.pulsecoach.reminders.Reminders
import com.polar.pulsecoach.ui.components.BackButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class RemindersViewModel @Inject constructor(private val repo: ReminderRepository) : ViewModel() {
    val settings: StateFlow<ReminderSettings?> = repo.settings

    fun setOn(kind: ReminderKind, on: Boolean) = repo.update { it.withOn(kind, on) }
    fun setTime(kind: ReminderKind, time: LocalTime) = repo.update { it.withTime(kind, time) }
    fun toggleDay(day: DayOfWeek) = repo.update { s ->
        s.copy(weighInDays = if (day in s.weighInDays) s.weighInDays - day else s.weighInDays + day)
    }
    fun notificationsAllowed() = repo.notificationsAllowed()
    fun sendTest(kind: ReminderKind) = repo.sendTest(kind)
}

/** HRV, weigh-in and progress-photo reminders, each skipped on days it's already done. */
@Composable
fun RemindersScreen(onBack: () -> Unit, viewModel: RemindersViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsState()
    val s = settings ?: return
    val context = LocalContext.current
    // Re-checked after the permission dialog and on every change.
    var allowed by remember { mutableStateOf(viewModel.notificationsAllowed()) }
    var note by remember { mutableStateOf<String?>(null) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = viewModel.notificationsAllowed()
    }

    fun turn(kind: ReminderKind, on: Boolean) {
        viewModel.setOn(kind, on)
        note = null
        if (on && !viewModel.notificationsAllowed() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun pickTime(kind: ReminderKind) {
        val t = s.time(kind)
        TimePickerDialog(context, { _, h, m -> viewModel.setTime(kind, LocalTime.of(h, m)) }, t.hour, t.minute, true).show()
    }

    fun test(kind: ReminderKind) {
        note = if (viewModel.sendTest(kind)) "Sent. Check your notifications." else "Notifications are off for Pulse Coach. Allow them in Android settings."
        allowed = viewModel.notificationsAllowed()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BackButton(onBack)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("SETTINGS", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
            Text("Reminders", style = PulseText.ScreenTitle, color = PulseColors.Text)
        }
        Note("A reminder is skipped when you've already done it that day.")
        if (s.anyOn && !allowed) Note("Notifications are off for Pulse Coach, so reminders can't show. Allow them in Android settings.", warning = true)
        note?.let { Note(it, warning = it.startsWith("Notifications")) }

        ReminderCard(
            kind = ReminderKind.HRV,
            subtitle = "Every day. Best before coffee and training, sitting still.",
            settings = s,
            onToggle = { turn(ReminderKind.HRV, it) },
            onTime = { pickTime(ReminderKind.HRV) },
            onTest = { test(ReminderKind.HRV) }
        )
        ReminderCard(
            kind = ReminderKind.WEIGH_IN,
            subtitle = "On the days you pick. Two or three a week is enough for a trend.",
            settings = s,
            onToggle = { turn(ReminderKind.WEIGH_IN, it) },
            onTime = { pickTime(ReminderKind.WEIGH_IN) },
            onTest = { test(ReminderKind.WEIGH_IN) }
        ) {
            DayPicker(s.weighInDays, viewModel::toggleDay)
            if (s.weighInOn && s.weighInDays.isEmpty()) Note("Pick at least one day.", warning = true)
        }
        ReminderCard(
            kind = ReminderKind.PHOTOS,
            subtitle = "On the day they're due, then weekly while overdue. Change how often on the Body tab.",
            settings = s,
            onToggle = { turn(ReminderKind.PHOTOS, it) },
            onTime = { pickTime(ReminderKind.PHOTOS) },
            onTest = { test(ReminderKind.PHOTOS) }
        )
    }
}

@Composable
private fun ReminderCard(
    kind: ReminderKind,
    subtitle: String,
    settings: ReminderSettings,
    onToggle: (Boolean) -> Unit,
    onTime: () -> Unit,
    onTest: () -> Unit,
    extra: @Composable () -> Unit = {}
) {
    val on = when (kind) {
        ReminderKind.HRV -> settings.hrvOn
        ReminderKind.WEIGH_IN -> settings.weighInOn
        ReminderKind.PHOTOS -> settings.photosOn
    }
    PulseCard {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = on, role = Role.Switch, onValueChange = onToggle),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(kind.label, style = PulseText.SectionTitle, color = PulseColors.Text)
                Text(subtitle, style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 19.sp), color = PulseColors.TextSecondary)
            }
            Switch(
                checked = on,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedThumbColor = PulseColors.Cyan, checkedTrackColor = PulseColors.Cyan)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("At", style = PulseText.Body, color = PulseColors.TextSecondary)
            TextButton(
                onClick = onTime,
                modifier = Modifier.semantics { contentDescription = "${kind.label} time ${Reminders.timeLabel(settings.time(kind))}, change" }
            ) {
                Text(Reminders.timeLabel(settings.time(kind)), style = PulseText.Body.copy(fontSize = 20.sp), color = PulseColors.CyanText)
            }
            Box(Modifier.weight(1f))
            TextButton(onClick = onTest) { Text("Try it", color = PulseColors.Text) }
        }
        extra()
    }
}

@Composable
private fun DayPicker(selected: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        DayOfWeek.values().forEach { day ->
            val on = day in selected
            val name = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            Box(
                Modifier
                    .size(40.dp)
                    .background(if (on) PulseColors.Cyan else PulseColors.Surface, CircleShape)
                    .border(1.dp, if (on) PulseColors.Cyan else PulseColors.Border, CircleShape)
                    .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle(day) })
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    name.take(1),
                    style = PulseText.Body.copy(fontSize = 14.sp),
                    color = if (on) PulseColors.Background else PulseColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun Note(text: String, warning: Boolean = false) {
    Text(
        text,
        style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 19.sp),
        color = if (warning) PulseColors.Amber else PulseColors.TextSecondary
    )
}
