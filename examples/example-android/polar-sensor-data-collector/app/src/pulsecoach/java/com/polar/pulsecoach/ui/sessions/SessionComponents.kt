package com.polar.pulsecoach.ui.sessions

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.device.HrPoint
import com.polar.pulsecoach.sessions.SessionStats
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText

/** Colour of HR zone 1–5 from the design. */
fun zoneColor(zone: Int): Color = when (zone) {
    1 -> PulseColors.Zone1
    2 -> PulseColors.Zone2
    3 -> PulseColors.Zone3
    4 -> PulseColors.Zone4
    5 -> PulseColors.Zone5
    else -> PulseColors.BorderStrong
}

/** Dark text that reads on a zone colour. */
fun onZoneColor(zone: Int): Color = if (zone == 1 || zone == 5) PulseColors.TextBright else Color(0xFF1F0E04)

/** Thin stacked bar of time per zone, as on the design's session cards. Nothing when no zone time. */
@Composable
fun ZoneBar(zoneMs: Map<Int, Long>, modifier: Modifier = Modifier, height: Int = 6) {
    val shares = SessionStats.zoneBreakdown(zoneMs).filter { it.ms > 0 }
    if (shares.isEmpty()) return
    val description = shares.joinToString { "Zone ${it.zone} ${SessionStats.minutes(it.ms)}" }
    Row(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape((height / 2).dp))
            .semantics { contentDescription = "Time in zones: $description" },
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        shares.forEach { Box(Modifier.weight(it.share.coerceAtLeast(0.001f)).height(height.dp).background(zoneColor(it.zone))) }
    }
}

/** Zones 1–5 with bpm range, minutes and a bar each. */
@Composable
fun ZoneTable(zoneMs: Map<Int, Long>, zones: List<HeartRateZone>) {
    val shares = SessionStats.zoneBreakdown(zoneMs)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shares.reversed().forEach { s ->
            val zone = zones.firstOrNull { it.number == s.zone }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(zoneColor(s.zone), RoundedCornerShape(3.dp)))
                Text(
                    zone?.label ?: "Z${s.zone}",
                    style = PulseText.Small.copy(fontSize = 13.sp),
                    color = PulseColors.TextSecondary,
                    modifier = Modifier.padding(start = 10.dp).width(110.dp)
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .background(PulseColors.Border, RoundedCornerShape(4.dp))
                ) {
                    if (s.share > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(s.share)
                                .height(8.dp)
                                .background(zoneColor(s.zone), RoundedCornerShape(4.dp))
                        )
                    }
                }
                Text(
                    SessionStats.minutes(s.ms),
                    style = PulseText.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = PulseColors.Text,
                    modifier = Modifier.padding(start = 10.dp).width(52.dp)
                )
            }
        }
    }
}

/**
 * HR over a session: a line per stretch of readings (gaps, when the sensor was off, stay
 * empty), with dashed zone boundaries behind it.
 */
@Composable
fun HrChart(samples: List<HrPoint>, zones: List<HeartRateZone>, modifier: Modifier = Modifier) {
    val segments = SessionStats.chartSegments(samples)
    val all = segments.flatten()
    if (all.isEmpty()) {
        Text("No heart rate was stored for this session.", style = PulseText.Body, color = PulseColors.TextMuted, modifier = modifier)
        return
    }
    val lo = (all.minOf { it.bpm } - 10).coerceAtLeast(30)
    val hi = all.maxOf { it.bpm } + 10
    val t0 = all.first().timestamp
    val t1 = all.last().timestamp.coerceAtLeast(t0 + 1)
    val (avg, max) = com.polar.pulsecoach.device.HeartStats.summary(samples)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text("$hi", style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.weight(1f))
            Text("bpm", style = PulseText.Small, color = PulseColors.TextMuted)
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = "Heart rate chart, average $avg, max $max bpm" }
        ) {
            fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
            fun y(bpm: Int) = size.height - (bpm - lo).toFloat() / (hi - lo) * size.height
            zones.forEach { z ->
                if (z.lowBpm in (lo + 1) until hi) {
                    drawLine(
                        zoneColor(z.number).copy(alpha = 0.45f), Offset(0f, y(z.lowBpm)), Offset(size.width, y(z.lowBpm)),
                        strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                }
            }
            segments.forEach { seg ->
                if (seg.size == 1) {
                    drawCircle(PulseColors.Accent, 2.dp.toPx(), Offset(x(seg[0].timestamp), y(seg[0].bpm)))
                } else {
                    val path = Path()
                    seg.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.timestamp), y(p.bpm)) else path.lineTo(x(p.timestamp), y(p.bpm)) }
                    drawPath(path, PulseColors.Accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        Row {
            Text("$lo", style = PulseText.Small, color = PulseColors.TextMuted, modifier = Modifier.weight(1f))
            Text(SessionStats.clock(t1 - t0), style = PulseText.Small, color = PulseColors.TextMuted)
        }
    }
}

/** Pill chip for filters and pickers, filled when selected. */
@Composable
fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (selected) Modifier.background(PulseColors.Text)
                else Modifier.border(1.dp, PulseColors.BorderStrong, RoundedCornerShape(20.dp))
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            color = if (selected) PulseColors.Background else PulseColors.TextSecondary,
            maxLines = 1
        )
    }
}

/** Small label + big value, as in the design's summary row and metric tiles. */
@Composable
fun StatCell(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = PulseText.Small, color = PulseColors.TextMuted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = PulseText.StatValue.copy(fontSize = 30.sp, lineHeight = 30.sp), color = PulseColors.Text, maxLines = 1)
            if (unit != null) {
                Text(" $unit", style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}
