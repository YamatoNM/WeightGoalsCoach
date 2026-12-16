package com.polar.pulsecoach.ui.heart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.polar.pulsecoach.account.HeartRateZone
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import kotlin.math.roundToInt

/** Calls [onVisible] with true while the screen is resumed and false when it is paused or leaves. */
@Composable
fun VisibleEffect(onVisible: (Boolean) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val callback = rememberUpdatedState(onVisible)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> callback.value(true)
                Lifecycle.Event.ON_PAUSE -> callback.value(false)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) callback.value(true)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            callback.value(false)
        }
    }
}

/**
 * A line of [values] scaled into [min]..[max]; null values break the line (no data). Dashed
 * guide lines at the top, middle and bottom when [grid] is on.
 */
@Composable
fun HrLineChart(
    values: List<Float?>,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier,
    color: Color = PulseColors.Accent,
    grid: Boolean = true,
    description: String = ""
) {
    Canvas(modifier.semantics { contentDescription = description }) {
        val top = if (grid) 8.dp.toPx() else 2.dp.toPx()
        val bottom = size.height - top
        if (grid) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
            listOf(top, (top + bottom) / 2, bottom).forEach { y ->
                drawLine(PulseColors.BorderStrong, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
            }
        }
        if (values.isEmpty()) return@Canvas
        val span = (max - min).takeIf { it > 0f } ?: 1f
        val step = if (values.size > 1) size.width / (values.size - 1) else 0f
        fun y(v: Float) = bottom - ((v - min) / span).coerceIn(0f, 1f) * (bottom - top)
        val path = Path()
        var drawing = false
        values.forEachIndexed { i, v ->
            if (v == null) {
                drawing = false
                return@forEachIndexed
            }
            val x = i * step
            val prevNull = i == 0 || values[i - 1] == null
            val nextNull = i == values.lastIndex || values[i + 1] == null
            if (prevNull && nextNull) {
                // A lone point between gaps: draw it as a dot.
                drawCircle(color, 2.5.dp.toPx(), Offset(x, y(v)))
            }
            if (!drawing) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
            drawing = true
        }
        drawPath(path, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

val ZONE_COLORS = listOf(PulseColors.Zone1, PulseColors.Zone2, PulseColors.Zone3, PulseColors.Zone4, PulseColors.Zone5)

fun zoneColor(zone: Int): Color = ZONE_COLORS.getOrElse(zone - 1) { PulseColors.TextMuted }

/** "1h 07m" or "42m". */
fun formatMinutes(minutes: Float): String {
    val m = minutes.roundToInt()
    return if (m >= 60) "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m" else "${m}m"
}

/** One bar per zone, Z5 at the top, as on the design's Heart board. */
@Composable
fun ZoneRows(minutes: Map<Int, Float>, zones: List<HeartRateZone>) {
    val most = minutes.values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        zones.sortedByDescending { it.number }.forEach { z ->
            val m = minutes[z.number] ?: 0f
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(z.label, style = PulseText.Small, color = PulseColors.TextSecondary, modifier = Modifier.width(92.dp))
                Box(Modifier.weight(1f).height(10.dp).background(PulseColors.Border, RoundedCornerShape(5.dp))) {
                    if (m > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth((m / most).coerceIn(0.02f, 1f))
                                .height(10.dp)
                                .background(zoneColor(z.number), RoundedCornerShape(5.dp))
                        )
                    }
                }
                Text(formatMinutes(m), style = PulseText.Eyebrow, color = PulseColors.Text, modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}

/** A stacked bar of the zones' shares with "Z1 18%" labels below, as on the Today board. */
@Composable
fun ZoneStrip(minutes: Map<Int, Float>) {
    val total = minutes.values.sum()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            (1..5).forEach { z ->
                val m = minutes[z] ?: 0f
                if (m > 0f) Box(Modifier.weight(m).height(14.dp).background(zoneColor(z), RoundedCornerShape(3.dp)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            (1..5).forEach { z ->
                val share = if (total > 0f) ((minutes[z] ?: 0f) / total * 100).roundToInt() else 0
                Text("Z$z $share%", style = PulseText.Small.copy(fontSize = PulseText.Small.fontSize * 0.92f), color = PulseColors.TextSecondary, modifier = Modifier.weight(1f))
            }
        }
    }
}
