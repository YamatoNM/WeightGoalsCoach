package com.polar.pulsecoach.ui.body

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.SnackbarHost
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseFonts
import com.polar.pulsecoach.ui.theme.PulseText

@Composable
fun BodyScreen(viewModel: BodyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.drafts.message) {
        state.drafts.message?.let { snackbar.showSnackbar(it); viewModel.consumeMessage() }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.eyebrow.uppercase(), style = PulseText.Eyebrow, color = PulseColors.TextMuted)
                Text("Body", style = PulseText.ScreenTitle, color = PulseColors.Text)
            }
            WeightCard(state, viewModel)
            CompositionTiles(state)
            MeasurementsCard(state, viewModel)
            ProgressPhotosCard(state, viewModel)
            RecentEntries(state.recent, onDelete = viewModel::deleteEntry)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun WeightCard(state: BodyUiState, vm: BodyViewModel) {
    Section {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("WEIGHT", style = PulseText.Eyebrow, color = PulseColors.TextMuted, modifier = Modifier.weight(1f))
            state.weightDate?.let { Text(it, style = PulseText.Small, color = PulseColors.TextMuted) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        state.weight ?: "—",
                        style = PulseText.BigNumber.copy(fontSize = 72.sp, lineHeight = 62.sp),
                        color = PulseColors.TextBright
                    )
                    Text("kg", style = PulseText.StatValue.copy(fontSize = 22.sp), color = PulseColors.TextMuted)
                }
                Text(state.weightChange ?: "Log your first weigh-in below", style = PulseText.Body.copy(fontSize = 13.sp), color = PulseColors.CyanText)
            }
            if (state.weightTrend.size >= 2) Sparkline(state.weightTrend, PulseColors.Cyan, 140.dp, 60.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            SmallField("Weight, kg", state.drafts.weight, vm::onWeight, state.weight ?: "78.4", Modifier.weight(1f))
            SmallField("Body fat, %", state.drafts.bodyFat, vm::onBodyFat, state.bodyFat ?: "Optional", Modifier.weight(1f), done = true)
            SaveButton(onClick = vm::saveWeight, color = PulseColors.Accent, textColor = PulseColors.OnAccent, width = 72.dp)
        }
        state.drafts.weightError?.let { Text(it, style = PulseText.Small, color = PulseColors.Amber) }
    }
}

@Composable
private fun CompositionTiles(state: BodyUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("BMI", state.bmi, null, state.bmiLabel ?: "Needs height and weight", Modifier.weight(1f))
            Tile("Body fat", state.bodyFat, "%", state.bodyFatChange ?: if (state.bodyFat == null) "Not logged yet" else "No value a month ago", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Fat mass", state.fatMass, "kg", null, Modifier.weight(1f))
            Tile("Lean mass", state.leanMass, "kg", null, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Tile(label: String, value: String?, unit: String?, note: String?, modifier: Modifier) {
    Column(
        modifier
            .background(PulseColors.Surface, RoundedCornerShape(20.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, style = PulseText.Small, color = PulseColors.TextMuted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value ?: "—", style = PulseText.StatValue, color = PulseColors.Text)
            if (value != null && unit != null) {
                Text(" $unit", style = PulseText.Body.copy(fontSize = 16.sp), color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        note?.let { Text(it, style = PulseText.Small, color = PulseColors.TextSecondary) }
    }
}

@Composable
private fun RecentEntries(entries: List<RecentEntry>, onDelete: (Long) -> Unit) {
    var confirm by remember { mutableStateOf<RecentEntry?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Recent entries", style = PulseText.SectionTitle, color = PulseColors.Text)
        if (entries.isEmpty()) {
            Text("Your weigh-ins will show here.", style = PulseText.Small, color = PulseColors.TextMuted)
        }
        entries.forEach { e ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(e.date, style = PulseText.Body.copy(fontSize = 14.sp), color = PulseColors.TextSecondary, modifier = Modifier.weight(1f))
                Text(
                    "${e.weight} kg" + (e.bodyFat?.let { " · $it %" } ?: ""),
                    style = PulseText.Body.copy(fontFamily = PulseFonts.Mono, fontSize = 13.sp),
                    color = PulseColors.Text
                )
                IconButton(onClick = { confirm = e }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete entry from ${e.date}", tint = PulseColors.NavInactive, modifier = Modifier.size(18.dp))
                }
            }
            Divider(color = PulseColors.Border)
        }
    }
    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            backgroundColor = PulseColors.Surface,
            title = { Text("Delete entry?", color = PulseColors.Text) },
            text = { Text("${e.date}: ${e.weight} kg. This can't be undone.", color = PulseColors.TextSecondary) },
            confirmButton = { TextButton(onClick = { onDelete(e.id); confirm = null }) { Text("Delete", color = PulseColors.Accent) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel", color = PulseColors.Text) } }
        )
    }
}

// ---------- shared bits for the Body screen ----------

@Composable
internal fun Section(
    background: Color = PulseColors.Surface,
    border: Color = PulseColors.Border,
    horizontalPadding: Dp = 20.dp,
    content: @Composable () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(24.dp))
            .border(1.dp, border, RoundedCornerShape(24.dp))
            .padding(horizontal = horizontalPadding, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) { content() }
}

/** Compact number field used in the Body cards (44dp tall, label above). */
@Composable
internal fun SmallField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    done: Boolean = false,
    labelColor: Color = PulseColors.TextSecondary,
    fieldBackground: Color = PulseColors.Background,
    borderColor: Color = PulseColors.BorderStrong
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = PulseText.Small, color = labelColor)
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            placeholder = { Text(placeholder, color = PulseColors.NavInactive, style = PulseText.Body.copy(fontSize = 15.sp)) },
            textStyle = PulseText.Body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (done) ImeAction.Done else ImeAction.Next),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = TextFieldDefaults.outlinedTextFieldColors(
                textColor = PulseColors.Text,
                backgroundColor = fieldBackground,
                cursorColor = PulseColors.Accent,
                focusedBorderColor = PulseColors.Accent,
                unfocusedBorderColor = borderColor
            )
        )
    }
}

@Composable
internal fun SaveButton(onClick: () -> Unit, color: Color, textColor: Color, width: Dp) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .width(width)
            .height(56.dp),
        shape = RoundedCornerShape(12.dp),
        elevation = null,
        colors = ButtonDefaults.buttonColors(backgroundColor = color, contentColor = textColor)
    ) { Text("Save", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)) }
}

/** Small line chart with a dot on the newest value. */
@Composable
internal fun Sparkline(values: List<Float>, color: Color, width: Dp, height: Dp) {
    val min = values.minOrNull() ?: 0f
    val max = values.maxOrNull() ?: 0f
    val first = values.first()
    val last = values.last()
    val direction = when {
        last < first -> "going down"
        last > first -> "going up"
        else -> "flat"
    }
    Canvas(
        Modifier
            .size(width, height)
            .semantics { contentDescription = "Weight trend, last 30 days, $direction" }
    ) {
        val pad = 4.dp.toPx()
        val range = (max - min).takeIf { it > 0f } ?: 1f
        val points = values.mapIndexed { i, v ->
            val x = pad + (size.width - 2 * pad) * (if (values.size == 1) 1f else i / (values.size - 1f))
            val y = pad + (size.height - 2 * pad) * (1f - (v - min) / range)
            Offset(x, y)
        }
        val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, radius = 3.5.dp.toPx(), center = points.last())
    }
}
