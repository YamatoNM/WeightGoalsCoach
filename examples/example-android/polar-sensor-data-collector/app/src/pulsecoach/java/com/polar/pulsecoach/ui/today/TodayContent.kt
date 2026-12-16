package com.polar.pulsecoach.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.account.HeartRateZones
import com.polar.pulsecoach.coach.CoachInsight
import com.polar.pulsecoach.coach.InsightKind
import com.polar.pulsecoach.device.VerityConnectionState
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.heart.HeartSummary
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.heart.HrLineChart
import com.polar.pulsecoach.ui.heart.VisibleEffect
import com.polar.pulsecoach.ui.heart.ZoneStrip
import com.polar.pulsecoach.ui.heart.formatMinutes
import com.polar.pulsecoach.ui.heart.zoneColor
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlin.math.roundToInt

/** Today tab body: live HR, Coach insight, steps, stat tiles and time in zones today. */
@Composable
fun TodayContent(
    onOpenCoach: () -> Unit,
    onOpenSensor: () -> Unit,
    onOpenSessions: () -> Unit,
    viewModel: TodayViewModel = hiltViewModel()
) {
    VisibleEffect(viewModel::setVisible)
    val status by viewModel.status.collectAsState()
    val live by viewModel.live.collectAsState()
    val zones by viewModel.zones.collectAsState()
    val consent by viewModel.coachConsent.collectAsState()
    val insight by viewModel.insight.collectAsState()
    val summary by viewModel.summary.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiveHeroCard(status, live, zones, onOpenSensor, onOpenSessions)
        CoachInsightCard(consent, insight, onOpenCoach)
        StepsCard()
        StatTiles(summary)
        ZonesTodayCard(summary, zones)
    }
}

@Composable
private fun LiveHeroCard(status: VerityStatus, live: LiveHr?, zones: List<HeartRateZone>, onOpenSensor: () -> Unit, onOpenSessions: () -> Unit) {
    PulseCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LIVE HEART RATE", style = PulseText.Eyebrow, color = PulseColors.TextMuted, modifier = Modifier.weight(1f))
            if (status.isConnected) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.foundation.layout.Box(Modifier.size(8.dp).background(PulseColors.Cyan, CircleShape))
                    Text(
                        (status.deviceName ?: "Verity Sense") + (status.batteryPercent?.let { " · $it%" } ?: ""),
                        style = PulseText.Small, color = PulseColors.TextSecondary
                    )
                }
            }
        }
        val reading = live?.reading
        when {
            status.state == VerityConnectionState.NO_DEVICE -> {
                Text("Connect your Verity Sense", style = PulseText.StatValue, color = PulseColors.Text)
                Text("Pair your sensor to see live heart rate, zones, resting HR and HRV here.", style = PulseText.Small, color = PulseColors.TextMuted)
                PrimaryButton("Connect sensor", onClick = onOpenSensor)
            }
            !status.isConnected -> {
                val problem = when {
                    !status.bluetoothOn -> "Bluetooth is off. Turn it on to use your Verity Sense."
                    !status.permissionsGranted -> "Pulse Coach needs the Nearby devices permission to connect to your Verity Sense."
                    status.state == VerityConnectionState.CONNECTING -> "Connecting to ${status.deviceName ?: "your Verity Sense"}…"
                    else -> status.error?.message ?: "Looking for ${status.deviceName ?: "your Verity Sense"}. Make sure it's on and close to the phone."
                }
                Text("––", style = PulseText.BigNumber, color = PulseColors.BorderStrong)
                Text(problem, style = PulseText.Small, color = if (status.state == VerityConnectionState.CONNECTING) PulseColors.TextMuted else PulseColors.Amber)
                SecondaryButton("Sensor settings", onClick = onOpenSensor, modifier = Modifier.fillMaxWidth())
            }
            reading == null || reading.bpm <= 0 -> {
                Text("––", style = PulseText.BigNumber, color = PulseColors.BorderStrong)
                Text(
                    if (reading?.contact == false) "No skin contact. Wear the sensor snugly on your forearm or upper arm."
                    else "Waiting for the first heart rate…",
                    style = PulseText.Small, color = PulseColors.TextMuted
                )
            }
            else -> {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${reading.bpm}", style = PulseText.BigNumber, color = PulseColors.TextBright)
                        Text("bpm", style = PulseText.StatValue.copy(fontSize = 22.sp), color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    val recent = live.recent
                    if (recent.size > 2) {
                        HrLineChart(
                            recent.map { it.toFloat() }, recent.min() - 4f, recent.max() + 4f,
                            Modifier.width(150.dp).height(56.dp), grid = false, description = "Heart rate, last readings"
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val z = HeartRateZones.zoneOf(reading.bpm, zones)
                    Text(
                        if (reading.contact == false) "No skin contact" else zoneLabel(z, zones.isNotEmpty()),
                        style = PulseText.Body.copy(fontSize = 13.sp),
                        color = if (z > 0) zoneColor(z).let { if (z == 1) PulseColors.TextSecondary else it } else PulseColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton("Start session", onClick = onOpenSessions, modifier = Modifier.width(150.dp))
                }
            }
        }
    }
}

private fun zoneLabel(zone: Int, hasZones: Boolean): String = when {
    !hasZones -> "Add your age or max HR in Settings for zones"
    zone == 0 -> "Below Zone 1 · Resting range"
    zone == 1 -> "Zone 1 · Very light"
    zone == 2 -> "Zone 2 · Light, easy aerobic"
    zone == 3 -> "Zone 3 · Moderate"
    zone == 4 -> "Zone 4 · Hard"
    else -> "Zone 5 · Maximum"
}

@Composable
private fun CoachInsightCard(consent: Boolean, insight: CoachInsight?, onOpenCoach: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.CoachBackground, RoundedCornerShape(24.dp))
            .border(1.dp, PulseColors.CoachBorder, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClickLabel = "Open Coach", onClick = onOpenCoach)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = PulseColors.CyanText, modifier = Modifier.size(14.dp))
            Text("COACH INSIGHT", style = PulseText.Eyebrow, color = PulseColors.CyanText)
        }
        when {
            !consent -> {
                // Nothing personal without consent: the Coach read no data.
                Text("Coach is off. Let Coach use your data in Settings to get a daily insight here.", style = PulseText.Body, color = PulseColors.Text)
                Text("Learn more →", style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = PulseColors.CyanText)
            }
            insight == null -> {
                Text("Nothing to flag right now. Log a weigh-in or wear your sensor to give Coach more to work with.", style = PulseText.Body, color = PulseColors.Text)
                Text("Ask Coach →", style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = PulseColors.CyanText)
            }
            else -> {
                Text(
                    insight.title,
                    style = PulseText.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = if (insight.kind == InsightKind.WARNING) PulseColors.Amber else PulseColors.Text
                )
                Text(insight.message, style = PulseText.Body, color = PulseColors.Text)
                Text("Ask a follow-up →", style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = PulseColors.CyanText)
            }
        }
    }
}

@Composable
private fun StatTiles(s: HeartSummary?) {
    val rhr = s?.restingHr
    val rhrBase = s?.restingHrBaseline
    val hrv = s?.rmssdMs
    val hrvBase = s?.rmssdBaselineMs
    val active = s?.zoneMinutesThisWeek?.filterKeys { it >= 2 }?.values?.sum()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                "Resting HR", rhr?.roundToInt()?.toString() ?: "–", "bpm",
                when {
                    rhr == null -> "Needs calm logged HR" to PulseColors.TextMuted
                    rhrBase == null -> "Baseline builds over 3 days" to PulseColors.TextMuted
                    else -> diffNote((rhr - rhrBase).roundToInt(), "28-day avg", higherIsBetter = false)
                },
                Modifier.weight(1f)
            )
            StatTile(
                "HRV (RMSSD)", hrv?.roundToInt()?.toString() ?: "–", "ms",
                when {
                    hrv == null -> "Run the HRV check on Heart" to PulseColors.TextMuted
                    hrvBase == null -> "Baseline after 3 checks" to PulseColors.TextMuted
                    else -> diffNote((hrv - hrvBase).roundToInt(), "14-day avg", higherIsBetter = true)
                },
                Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                "Sessions · this week", s?.sessionsThisWeek?.toString() ?: "–", null,
                (s?.lastSessionAt?.let { "Last ${ago(it)}" } ?: "No sessions yet") to PulseColors.TextMuted,
                Modifier.weight(1f)
            )
            StatTile(
                "Zone 2+ · this week", active?.let { formatMinutes(it) } ?: "–", null,
                (if (active == null) "Needs zones and logged HR" else "Light to max effort") to PulseColors.TextMuted,
                Modifier.weight(1f)
            )
        }
    }
}

private fun diffNote(diff: Int, what: String, higherIsBetter: Boolean): Pair<String, Color> {
    val text = when {
        diff > 0 -> "+$diff vs $what"
        diff < 0 -> "−${-diff} vs $what"
        else -> "Same as $what"
    }
    val good = if (higherIsBetter) diff >= 0 else diff <= 0
    return text to if (good) PulseColors.CyanText else PulseColors.Amber
}

private fun ago(t: Long): String {
    val days = ((System.currentTimeMillis() - t) / (24 * 3_600_000L)).toInt()
    return when {
        days <= 0 -> "today"
        days == 1 -> "yesterday"
        else -> "$days days ago"
    }
}

@Composable
private fun StatTile(label: String, value: String, unit: String?, note: Pair<String, Color>, modifier: Modifier) {
    Column(
        modifier
            .background(PulseColors.Surface, RoundedCornerShape(20.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, style = PulseText.Small, color = PulseColors.TextMuted)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = PulseText.StatValue, color = PulseColors.Text)
            if (unit != null) Text(unit, style = PulseText.Small.copy(fontSize = 14.sp), color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 2.dp))
        }
        Text(note.first, style = PulseText.Small, color = note.second)
    }
}

@Composable
private fun ZonesTodayCard(s: HeartSummary?, zones: List<HeartRateZone>) {
    val minutes = s?.zoneMinutesToday
    val total = minutes?.values?.sum() ?: 0f
    PulseCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Time in zones · today", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            if (total > 0f) Text(formatMinutes(total), style = PulseText.Eyebrow, color = PulseColors.TextMuted)
        }
        when {
            zones.isEmpty() -> Text("Add your age or max HR in Settings to see your zones.", style = PulseText.Small, color = PulseColors.TextMuted)
            minutes == null || total < 0.5f -> Text(
                "No time in zones yet today. It fills in as your Verity Sense logs heart rate above Zone 1 (${zones.first().lowBpm} bpm).",
                style = PulseText.Small, color = PulseColors.TextMuted
            )
            else -> ZoneStrip(minutes)
        }
    }
}
