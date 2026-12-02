package com.polar.pulsecoach.ui.body

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.polar.pulsecoach.body.MeasurementSite
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseFonts
import com.polar.pulsecoach.ui.theme.PulseText

/** Body-map coordinate space from the design. */
private const val MAP_W = 350f
private const val MAP_H = 420f

/** Tape line across the body, and the leader polyline from it to the value chip. */
private class SiteGuide(val line: List<Offset>, val leader: List<Offset>, val dash: FloatArray)

private fun o(x: Int, y: Int) = Offset(x.toFloat(), y.toFloat())

private val GUIDES = mapOf(
    MeasurementSite.BUST to SiteGuide(listOf(o(137, 150), o(213, 150)), listOf(o(137, 150), o(100, 168), o(90, 168)), floatArrayOf(5f, 4f)),
    MeasurementSite.WAIST to SiteGuide(listOf(o(143, 212), o(207, 212)), listOf(o(207, 212), o(260, 212)), floatArrayOf(5f, 4f)),
    MeasurementSite.HIPS to SiteGuide(listOf(o(133, 262), o(217, 262)), listOf(o(133, 262), o(90, 262)), floatArrayOf(5f, 4f)),
    MeasurementSite.THIGH to SiteGuide(listOf(o(141, 322), o(168, 322)), listOf(o(141, 322), o(100, 340), o(90, 340)), floatArrayOf(5f, 4f)),
    MeasurementSite.BICEPS_R to SiteGuide(listOf(o(118, 160), o(133, 160)), listOf(o(118, 160), o(100, 110), o(90, 110)), floatArrayOf(4f, 3f)),
    MeasurementSite.BICEPS_L to SiteGuide(listOf(o(217, 160), o(232, 160)), listOf(o(232, 160), o(250, 110), o(260, 110)), floatArrayOf(4f, 3f))
)

/** Front silhouette, from the design's SVG path. */
private fun silhouette(s: Float) = Path().apply {
    fun m(x: Int, y: Int) = moveTo(x * s, y * s)
    fun l(x: Int, y: Int) = lineTo(x * s, y * s)
    fun q(cx: Int, cy: Int, x: Int, y: Int) = quadraticBezierTo(cx * s, cy * s, x * s, y * s)
    m(167, 76); l(142, 84); q(124, 90, 122, 108); l(112, 196); l(106, 262); l(118, 264); l(128, 200); l(136, 140)
    q(138, 180, 144, 215); q(132, 240, 132, 268); l(140, 402); l(162, 402); l(170, 306); l(175, 298); l(180, 306)
    l(188, 402); l(210, 402); l(218, 268); q(218, 240, 206, 215); q(212, 180, 214, 140); l(222, 200); l(232, 264)
    l(244, 262); l(238, 196); l(228, 108); q(226, 90, 208, 84); l(183, 76)
}

@Composable
internal fun MeasurementsCard(state: BodyUiState, vm: BodyViewModel) {
    Section(background = PulseColors.MapBackground, border = PulseColors.MapBorder, horizontalPadding = 0.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.Bottom) {
            Text("Measurements", style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text("cm · tap a point", style = PulseText.Eyebrow.copy(letterSpacing = 0.sp), color = PulseColors.CyanText)
        }

        BodyMap(state.siteValues, state.selectedSite, vm::onSelectSite)

        val site = state.selectedSite
        Column(
            Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .background(PulseColors.MapPanel, RoundedCornerShape(16.dp))
                .border(1.dp, PulseColors.MapBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(site.displayName, style = PulseText.SectionTitle, color = PulseColors.Text, modifier = Modifier.weight(1f))
                Text(state.selectedChange, style = PulseText.Eyebrow.copy(letterSpacing = 0.sp), color = PulseColors.CyanText)
            }
            Text(site.tip, style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 18.sp), color = PulseColors.MapText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                SmallField(
                    label = "New value, cm" + (state.selectedValue?.let { " · now $it" } ?: ""),
                    value = state.drafts.measurement,
                    onChange = vm::onMeasurement,
                    placeholder = state.selectedValue ?: "cm",
                    modifier = Modifier.weight(1f),
                    done = true,
                    labelColor = PulseColors.MapText,
                    fieldBackground = PulseColors.MapBackground,
                    borderColor = PulseColors.MapGuide
                )
                SaveButton(onClick = vm::saveMeasurement, color = PulseColors.Highlight, textColor = PulseColors.OnHighlight, width = 80.dp)
            }
            state.drafts.measurementError?.let { Text(it, style = PulseText.Small, color = PulseColors.Highlight) }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Waist-to-hip ratio ", style = PulseText.Body.copy(fontSize = 13.sp), color = PulseColors.MapText)
            Text(state.waistToHip ?: "—", style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = PulseColors.Text, modifier = Modifier.weight(1f))
            Text(state.lastFullCheck, style = PulseText.Body.copy(fontSize = 13.sp), color = PulseColors.MapText)
        }
    }
}

@Composable
private fun BodyMap(values: Map<MeasurementSite, String>, selected: MeasurementSite, onSelect: (MeasurementSite) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = maxWidth.value / MAP_W
        Box(Modifier.fillMaxWidth().height((MAP_H * scale).dp)) {
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                val s = size.width / MAP_W
                drawGrid(20.dp.toPx())
                drawLine(PulseColors.MapGuide, Offset(175 * s, 8 * s), Offset(175 * s, 412 * s), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * s, 6 * s)))
                val outline = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round)
                drawCircle(PulseColors.CyanText, radius = 22 * s, center = Offset(175 * s, 42 * s), style = outline)
                drawLine(PulseColors.CyanText, Offset(167 * s, 63 * s), Offset(167 * s, 76 * s), strokeWidth = 1.5.dp.toPx())
                drawLine(PulseColors.CyanText, Offset(183 * s, 63 * s), Offset(183 * s, 76 * s), strokeWidth = 1.5.dp.toPx())
                drawPath(silhouette(s), PulseColors.CyanText, style = outline)
                GUIDES.forEach { (site, g) ->
                    val color = if (site == selected) PulseColors.Highlight else PulseColors.Cyan
                    drawLine(color, g.line[0] * s, g.line[1] * s, strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(g.dash[0] * s, g.dash[1] * s)))
                    val leader = Path().apply {
                        g.leader.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * s, p.y * s) else lineTo(p.x * s, p.y * s) }
                    }
                    drawPath(leader, color, style = Stroke(width = 1.dp.toPx()))
                }
            }
            MeasurementSite.values().forEach { site ->
                val on = site == selected
                val value = values[site]
                Column(
                    Modifier
                        .offset((site.chipX * scale).dp, (site.chipY * scale).dp)
                        .width((88 * scale).dp)
                        .heightIn(min = 44.dp)
                        .background(if (on) PulseColors.Highlight else PulseColors.MapBackground, RoundedCornerShape(10.dp))
                        .border(1.dp, if (on) PulseColors.Highlight else PulseColors.MapChipBorder, RoundedCornerShape(10.dp))
                        .selectable(selected = on, role = Role.Button, onClick = { onSelect(site) })
                        .semantics { contentDescription = site.displayName + ", " + (value?.let { "$it centimetres" } ?: "not measured") }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val fg = if (on) PulseColors.OnHighlight else PulseColors.MapChipText
                    Text(site.label.uppercase(), style = PulseText.Eyebrow.copy(fontSize = 10.sp, letterSpacing = 0.06.em), color = fg)
                    Text(value ?: "—", style = PulseText.StatValue.copy(fontSize = 19.sp, lineHeight = 19.sp, fontFamily = PulseFonts.Display), color = fg)
                }
            }
        }
    }
}

private fun DrawScope.drawGrid(step: Float) {
    var x = 0f
    while (x <= size.width) { drawLine(PulseColors.MapGrid, Offset(x, 0f), Offset(x, size.height)); x += step }
    var y = 0f
    while (y <= size.height) { drawLine(PulseColors.MapGrid, Offset(0f, y), Offset(size.width, y)); y += step }
}
