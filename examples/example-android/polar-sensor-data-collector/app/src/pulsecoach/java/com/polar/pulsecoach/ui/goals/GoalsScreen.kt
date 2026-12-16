package com.polar.pulsecoach.ui.goals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.OutlinedButton
import androidx.compose.material.SnackbarHost
import androidx.compose.material.SnackbarHostState
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseFonts
import com.polar.pulsecoach.ui.theme.PulseText

private val CoachText = Color(0xFFCFE6EE)
private val CoachButtonBorder = Color(0xFF2B4B56)
private val OnCyan = Color(0xFF06222B)

@Composable
fun GoalsScreen(onOpenCoach: () -> Unit, viewModel: GoalsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf<GoalCardUi?>(null) }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); viewModel.consumeMessage() }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(state.month.uppercase(), style = PulseText.Eyebrow, color = PulseColors.TextMuted)
                    Text("Goals", style = PulseText.ScreenTitle, color = PulseColors.Text)
                }
                Button(
                    onClick = viewModel::openNewGoal,
                    modifier = Modifier.height(44.dp),
                    shape = RoundedCornerShape(22.dp),
                    elevation = null,
                    colors = ButtonDefaults.buttonColors(backgroundColor = PulseColors.Accent, contentColor = PulseColors.OnAccent)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" New goal", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                }
            }

            if (state.loaded && state.top == null) EmptyCard()
            state.top?.let { RingCard(it, onDelete = { confirmDelete = it }) }
            state.others.forEach { g -> BarCard(g, onDelete = { confirmDelete = g }) }
            state.suggestion?.let { s ->
                SuggestionCard(s, onAccept = { viewModel.acceptSuggestion(s.suggestion) }, onDismiss = { viewModel.dismissSuggestion(s.suggestion.id) })
            }

            TextButton(onClick = onOpenCoach, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Text("Plan goals with Coach →", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = PulseColors.CyanText)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    state.draft?.let { NewGoalDialog(it, state.nowValues, viewModel) }

    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            backgroundColor = PulseColors.Surface,
            title = { Text("Delete goal?", color = PulseColors.Text) },
            text = { Text("\"${g.title}\" will be removed. Your logged data stays.", color = PulseColors.TextSecondary) },
            confirmButton = { TextButton(onClick = { viewModel.deleteGoal(g.id); confirmDelete = null }) { Text("Delete", color = PulseColors.Accent) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = PulseColors.Text) } }
        )
    }
}

@Composable
private fun Card(
    background: Color = PulseColors.Surface,
    border: Color = PulseColors.Border,
    content: @Composable () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(24.dp))
            .border(1.dp, border, RoundedCornerShape(24.dp))
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

@Composable
private fun EmptyCard() = Card {
    Text("No goals yet", style = PulseText.SectionTitle.copy(fontSize = 16.sp), color = PulseColors.Text)
    Text(
        "Add one with New goal, or take the Coach suggestion below. Weight, body fat and waist goals track from your Body log.",
        style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 19.sp),
        color = PulseColors.TextSecondary
    )
}

@Composable
private fun RingCard(g: GoalCardUi, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(PulseColors.Surface, RoundedCornerShape(24.dp))
            .border(1.dp, PulseColors.Border, RoundedCornerShape(24.dp))
            .padding(start = 20.dp, top = 20.dp, bottom = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(96.dp)
                .semantics { contentDescription = "${g.title}: ${g.ringText}" },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 10.dp.toPx()
                val inset = stroke / 2 + 3.dp.toPx()
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                val topLeft = Offset(inset, inset)
                drawArc(PulseColors.BorderStrong, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                if (g.progress > 0f) {
                    drawArc(
                        if (g.reached) PulseColors.Cyan else PulseColors.Accent,
                        -90f, 360f * g.progress, false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
            }
            Text(g.ringText, style = PulseText.StatValue.copy(fontSize = if (g.ringText.length > 4) 22.sp else 28.sp), color = PulseColors.TextBright)
        }
        Column(Modifier.weight(1f).padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.title, style = PulseText.SectionTitle.copy(fontSize = 16.sp), color = PulseColors.Text, modifier = Modifier.weight(1f))
            }
            Text(g.label, style = PulseText.Eyebrow.copy(letterSpacing = 0.sp), color = PulseColors.TextMuted)
            Text(g.hint, style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 18.sp), color = PulseColors.TextSecondary)
        }
        DeleteButton(g.title, onDelete, Modifier.align(Alignment.Top))
    }
}

@Composable
private fun BarCard(g: GoalCardUi, onDelete: () -> Unit) = Card {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(g.title, style = PulseText.SectionTitle.copy(fontSize = 16.sp), color = PulseColors.Text, modifier = Modifier.weight(1f))
        Text(g.label, style = PulseText.Eyebrow.copy(letterSpacing = 0.sp), color = PulseColors.TextMuted)
        DeleteButton(g.title, onDelete)
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(g.value ?: "—", style = PulseText.StatValue, color = PulseColors.Text)
        Text(" ${g.valueSuffix}", style = PulseText.Body.copy(fontSize = 16.sp), color = PulseColors.TextMuted, modifier = Modifier.padding(bottom = 3.dp))
        g.note?.let {
            Text(
                it,
                style = PulseText.Body.copy(fontSize = 13.sp),
                color = PulseColors.TextMuted,
                modifier = Modifier.weight(1f).padding(start = 10.dp, bottom = 4.dp),
                textAlign = TextAlign.End
            )
        }
    }
    ProgressBar(g.progress, if (g.reached) PulseColors.Accent else PulseColors.Cyan)
}

@Composable
private fun DeleteButton(title: String, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onDelete, modifier = modifier.size(40.dp)) {
        Icon(Icons.Outlined.Delete, contentDescription = "Delete goal $title", tint = PulseColors.NavInactive, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ProgressBar(progress: Float, color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .background(PulseColors.Border, RoundedCornerShape(5.dp))
    ) {
        if (progress > 0f) {
            Box(
                Modifier
                    // At least a sliver, so a fresh goal shows where the bar starts.
                    .fillMaxWidth(progress.coerceAtLeast(0.04f))
                    .fillMaxHeight()
                    .background(color, RoundedCornerShape(5.dp))
            )
        }
    }
}

@Composable
private fun SuggestionCard(s: SuggestionUi, onAccept: () -> Unit, onDismiss: () -> Unit) =
    Card(background = PulseColors.CoachBackground, border = PulseColors.CoachBorder) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = PulseColors.CyanText, modifier = Modifier.size(14.dp))
            Text("SUGGESTED BY COACH", style = PulseText.Eyebrow, color = PulseColors.CyanText)
        }
        Text(s.title, style = PulseText.SectionTitle.copy(fontSize = 16.sp), color = PulseColors.Text)
        Text(s.suggestion.reason, style = PulseText.Body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = CoachText)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
            Button(
                onClick = onAccept,
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(22.dp),
                elevation = null,
                colors = ButtonDefaults.buttonColors(backgroundColor = PulseColors.Cyan, contentColor = OnCyan)
            ) { Text("Add goal", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)) }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, CoachButtonBorder),
                colors = ButtonDefaults.outlinedButtonColors(backgroundColor = Color.Transparent, contentColor = CoachText)
            ) { Text("Not now", style = PulseText.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)) }
        }
    }

/** Pill chip used by the New goal form. */
@Composable
internal fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 40.dp)
            .background(if (selected) PulseColors.Accent else PulseColors.Background, RoundedCornerShape(20.dp))
            .border(1.dp, if (selected) PulseColors.Accent else PulseColors.BorderStrong, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontFamily = PulseFonts.Body),
            color = if (selected) PulseColors.OnAccent else PulseColors.TextSecondary
        )
    }
}
