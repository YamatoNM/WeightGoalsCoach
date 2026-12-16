package com.polar.pulsecoach.ui.heart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.VerityStatus
import com.polar.pulsecoach.heart.HrvCheck
import com.polar.pulsecoach.heart.HrvComparison
import com.polar.pulsecoach.heart.HrvTrend
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Heart tab: HR charts from stored samples, zones, resting HR trend and the 2-minute HRV check. */
@Composable
fun HeartContent(viewModel: HeartViewModel = hiltViewModel()) {
    VisibleEffect(viewModel::setVisible)
    val range by viewModel.range.collectAsState()
    val chart by viewModel.chart.collectAsState()
    val zones by viewModel.zones.collectAsState()
    val maxHr by viewModel.maxHr.collectAsState()
    val resting by viewModel.restingTrend.collectAsState()
    val hrv by viewModel.hrvHistory.collectAsState()
    val check by viewModel.check.collectAsState()
    val status by viewModel.status.collectAsState()
    val loadError by viewModel.loadError.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        RangeTabs(range, viewModel::selectRange)
        loadError?.let { Text(it, style = PulseText.Small, color = PulseColors.Amber) }
        ChartCard(chart)
        ZonesCard(chart?.zoneMinutes, zones, maxHr, range)
        RestingCard(resting)
        HrvCard(hrv, check, status, viewModel::startHrvCheck, viewModel::cancelHrvCheck, viewModel::dismissResult)
    }
}

@Composable
private fun RangeTabs(selected: HeartRange, onSelect: (HeartRange) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.Surface, RoundedCornerShape(24.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(24.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HeartRange.values().forEach { r ->
            val on = r == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(if (on) PulseColors.Text else Color.Transparent, RoundedCornerShape(20.dp))
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(r) }),
                contentAlignment = Alignment.Center
            ) {
                Text(r.label, style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = if (on) PulseColors.Background else PulseColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun ChartCard(chart: HeartChartUi?) {
    PulseCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(chart?.title ?: "Heart rate", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text("bpm", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
        }
        val scale = chart?.scale
        when {
            chart == null -> Text("Loading…", style = PulseText.Small, color = PulseColors.TextMuted)
            scale == null -> Text(
                "No heart rate stored for this range yet. Pulse Coach logs HR while your Verity Sense is connected; turn on background logging in Sensor settings to log all day.",
                style = PulseText.Small, color = PulseColors.TextMuted
            )
            else -> {
                Box(Modifier.fillMaxWidth().height(140.dp)) {
                    HrLineChart(
                        chart.points.map { it.value }, scale.min.toFloat(), scale.max.toFloat(),
                        Modifier.fillMaxSize(), description = chart.title
                    )
                    Text("${scale.max}", style = PulseText.Small.copy(fontSize = 10.sp), color = PulseColors.NavInactive, modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp))
                    Text("${scale.min}", style = PulseText.Small.copy(fontSize = 10.sp), color = PulseColors.NavInactive, modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp))
                }
                Row(Modifier.fillMaxWidth()) {
                    chart.stats.forEach { s ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.label, style = PulseText.Small, color = PulseColors.TextMuted)
                            Text(s.value, style = PulseText.StatValue.copy(fontSize = 30.sp), color = PulseColors.Text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZonesCard(minutes: Map<Int, Float>?, zones: List<HeartRateZone>, maxHr: Int?, range: HeartRange) {
    PulseCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Heart rate zones", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            minutes?.let { Text(formatMinutes(it.values.sum()), style = PulseText.Eyebrow, color = PulseColors.TextMuted) }
        }
        when {
            zones.isEmpty() -> Text("Add your age or max HR in Settings to see your zones.", style = PulseText.Small, color = PulseColors.TextMuted)
            minutes == null -> Text(
                when (range) {
                    HeartRange.DAY -> "No heart rate stored today yet."
                    HeartRange.WEEK -> "No heart rate stored in the last 7 days."
                    HeartRange.MONTH -> "No heart rate stored in the last 30 days."
                },
                style = PulseText.Small, color = PulseColors.TextMuted
            )
            else -> {
                ZoneRows(minutes, zones)
                Text("Zones from max HR ${maxHr ?: "–"} · edit in Settings", style = PulseText.Small, color = PulseColors.TextMuted)
            }
        }
    }
}

@Composable
private fun RestingCard(resting: RestingTrendUi?) {
    PulseCard {
        Text("Resting HR trend", style = PulseText.SectionTitle, color = PulseColors.Text)
        val now = resting?.now
        if (now == null) {
            Text(
                "Resting HR needs about 5 calm minutes of logged HR, for example while you sit or sleep with the sensor on.",
                style = PulseText.Small, color = PulseColors.TextMuted
            )
            return@PulseCard
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${now.roundToInt()}", style = PulseText.StatValue, color = PulseColors.Text)
                Text("bpm", style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 4.dp))
            }
            val base = resting.baseline
            if (base != null) {
                val diff = (now - base).roundToInt()
                Text(
                    "${signed(diff)} vs 28-day avg ${base.roundToInt()}",
                    style = PulseText.Small,
                    color = if (diff >= 5) PulseColors.Amber else PulseColors.CyanText,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            } else {
                Text("Baseline after 3 days with a resting HR", style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        val values = resting.days.map { it.value }
        val known = values.filterNotNull()
        if (known.size > 1) {
            HrLineChart(values, known.min() - 3f, known.max() + 3f, Modifier.fillMaxWidth().height(56.dp), color = PulseColors.Cyan, grid = false, description = "Resting HR, last 14 days")
            Text("Last 14 days", style = PulseText.Small, color = PulseColors.TextMuted)
        }
    }
}

@Composable
private fun HrvCard(
    hrv: HrvHistoryUi,
    check: HrvCheckUi,
    status: VerityStatus,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    // Keep the screen on while the user sits still: the check stops when the screen pauses.
    val running = check is HrvCheckUi.Starting || check is HrvCheckUi.Measuring
    val view = LocalView.current
    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }
    PulseCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Morning HRV check", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            hrv.latest?.let {
                Text("${it.rmssdMs.roundToInt()}", style = PulseText.StatValue.copy(fontSize = 26.sp), color = PulseColors.Text)
                Text(" ms", style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        if (hrv.latest != null) HrvWeek(hrv)
        when (check) {
            HrvCheckUi.Idle -> {
                hrv.comparison?.let { ComparisonText(it) }
                Text(
                    "Best first thing in the morning. Sit down, rest your arm on your lap, stay still and breathe normally. The sensor needs about 25 s to start, then measures for 2 minutes.",
                    style = PulseText.Small, color = PulseColors.TextMuted
                )
                if (status.isConnected) {
                    SecondaryButton("Start 2-min HRV check", onClick = onStart, modifier = Modifier.fillMaxWidth())
                } else {
                    Text("Connect your Verity Sense to run the check.", style = PulseText.Small, color = PulseColors.Amber)
                }
            }
            is HrvCheckUi.Starting -> {
                Text("Sit still… waiting for the sensor's first beats (${check.elapsedMs / 1000} s).", style = PulseText.Body, color = PulseColors.Text)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = PulseColors.Cyan, backgroundColor = PulseColors.Border)
                SecondaryButton("Cancel", onClick = onCancel, modifier = Modifier.fillMaxWidth())
            }
            is HrvCheckUi.Measuring -> {
                val left = ((HrvCheck.DURATION_MS - check.elapsedMs).coerceAtLeast(0) / 1000).toInt()
                Text("Measuring · ${left / 60}:${(left % 60).toString().padStart(2, '0')} left", style = PulseText.Body, color = PulseColors.Text)
                LinearProgressIndicator(
                    (check.elapsedMs.toFloat() / HrvCheck.DURATION_MS).coerceIn(0f, 1f),
                    Modifier.fillMaxWidth(), color = PulseColors.Cyan, backgroundColor = PulseColors.Border
                )
                Text("${check.beats} beats so far. Stay still and breathe normally.", style = PulseText.Small, color = PulseColors.TextMuted)
                SecondaryButton("Cancel", onClick = onCancel, modifier = Modifier.fillMaxWidth())
            }
            is HrvCheckUi.Done -> {
                Text(
                    "Today: ${check.result.rmssdMs.roundToInt()} ms" + (check.result.avgBpm?.let { " · HR $it bpm" } ?: ""),
                    style = PulseText.Body.copy(fontWeight = FontWeight.SemiBold), color = PulseColors.Text
                )
                ComparisonText(check.comparison)
                PrimaryButton("Done", onClick = onDismiss)
            }
            is HrvCheckUi.Failed -> {
                Text(check.message, style = PulseText.Small, color = PulseColors.Amber)
                SecondaryButton(if (status.isConnected) "Try again" else "OK", onClick = if (status.isConnected) onStart else onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ComparisonText(c: HrvComparison) {
    val base = c.baselineMs
    val head = if (base != null && c.diffMs != null) "${signed(c.diffMs.roundToInt())} ms vs 14-day avg ${base.roundToInt()} ms. " else ""
    Text(
        head + c.message,
        style = PulseText.Small,
        color = when (c.trend) {
            HrvTrend.BELOW -> PulseColors.Amber
            HrvTrend.NO_BASELINE -> PulseColors.TextMuted
            else -> PulseColors.CyanText
        }
    )
}

@Composable
private fun HrvWeek(hrv: HrvHistoryUi) {
    val max = hrv.week.mapNotNull { it.second }.maxOrNull()?.takeIf { it > 0f } ?: return
    Row(Modifier.fillMaxWidth().height(72.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        hrv.week.forEachIndexed { i, (_, v) ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (v == null) 0.03f else (v / max).coerceIn(0.05f, 1f))
                        .background(
                            if (v == null) PulseColors.Border else if (i == hrv.week.lastIndex) PulseColors.Cyan else Color(0xFF2F6E8E),
                            RoundedCornerShape(4.dp)
                        )
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        hrv.week.forEachIndexed { i, (d, _) ->
            Text(
                d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                style = PulseText.Eyebrow.copy(fontSize = 11.sp),
                color = if (i == hrv.week.lastIndex) PulseColors.Text else PulseColors.TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
    Spacer(Modifier.height(0.dp))
}

private fun signed(n: Int) = if (n > 0) "+$n" else if (n < 0) "−${-n}" else "±0"
