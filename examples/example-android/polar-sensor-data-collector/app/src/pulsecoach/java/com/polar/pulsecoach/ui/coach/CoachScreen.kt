package com.polar.pulsecoach.ui.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseFonts
import com.polar.pulsecoach.ui.theme.PulseText

private val CoachText = Color(0xFFCFE6EE)

@Composable
fun CoachScreen(onOpenSettings: () -> Unit, viewModel: CoachViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .background(PulseColors.Background)
            .padding(top = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Header(showNewChat = state.mode == CoachMode.READY, onNewChat = viewModel::newChat)
        when (state.mode) {
            CoachMode.LOADING -> Unit
            CoachMode.NO_CONSENT -> ConsentCard(onOpenSettings)
            CoachMode.READY -> Chat(state, viewModel)
        }
    }
}

@Composable
private fun Header(showNewChat: Boolean, onNewChat: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(PulseColors.Cyan, CircleShape))
                Text("ON THIS PHONE", style = PulseText.Eyebrow, color = PulseColors.CyanText)
            }
            Text("Coach", style = PulseText.ScreenTitle, color = PulseColors.Text)
        }
        if (showNewChat) {
            IconButton(
                onClick = onNewChat,
                modifier = Modifier
                    .size(44.dp)
                    .background(PulseColors.Surface, CircleShape)
                    .border(1.dp, PulseColors.BorderStrong, CircleShape)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Start a new chat", tint = PulseColors.Text, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ConsentCard(onOpenSettings: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .background(PulseColors.CoachBackground, RoundedCornerShape(24.dp))
            .border(1.dp, PulseColors.CoachBorder, RoundedCornerShape(24.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = PulseColors.CyanText, modifier = Modifier.size(14.dp))
            Text("PERMISSION NEEDED", style = PulseText.Eyebrow, color = PulseColors.CyanText)
        }
        Text("Coach needs to read your data", style = PulseText.SectionTitle.copy(fontSize = 16.sp), color = PulseColors.Text)
        Text(
            "Coach looks at your profile, Body log and goals, and later your heart-rate data, to spot trends and answer questions. " +
                "It all stays on this phone. Until you allow it in Settings, Coach reads nothing.",
            style = PulseText.Body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = CoachText
        )
        PrimaryButton("Open Settings", onClick = onOpenSettings)
    }
}

@Composable
private fun Chat(state: CoachUiState, viewModel: CoachViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Coach can see", style = PulseText.Small, color = PulseColors.TextMuted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.canSee.forEach {
                    Text(
                        it,
                        style = PulseText.Small,
                        color = PulseColors.CyanText,
                        modifier = Modifier
                            .background(PulseColors.CoachBackground, RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        val listState = rememberLazyListState()
        LaunchedEffect(state.messages.size) {
            if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.messages, key = { it.id }) { Bubble(it) }
        }

        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.prompts.forEach { p ->
                Box(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseColors.Surface)
                        .border(1.dp, PulseColors.BorderStrong, RoundedCornerShape(20.dp))
                        .clickable(role = Role.Button) { viewModel.ask(p) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(p.label, style = PulseText.Body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = PulseColors.Text, maxLines = 1)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = viewModel::onDraft,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Message Coach" },
                singleLine = true,
                textStyle = PulseText.Body,
                placeholder = { Text("Ask about weight, goals, today…", color = PulseColors.NavInactive, style = PulseText.Body) },
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { viewModel.send() }),
                colors = TextFieldDefaults.outlinedTextFieldColors(
                    textColor = PulseColors.Text,
                    backgroundColor = PulseColors.Surface,
                    cursorColor = PulseColors.Accent,
                    focusedBorderColor = PulseColors.Accent,
                    unfocusedBorderColor = PulseColors.BorderStrong
                )
            )
            IconButton(
                onClick = viewModel::send,
                modifier = Modifier.size(48.dp).background(PulseColors.Accent, CircleShape)
            ) {
                Icon(Icons.Outlined.ArrowForward, contentDescription = "Send", tint = PulseColors.OnAccent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        val shape = if (m.fromUser) RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
        Column(
            Modifier
                // About 82 % of a phone's width, as in the design.
                .widthIn(max = 300.dp)
                .background(if (m.fromUser) PulseColors.Text else PulseColors.Surface, shape)
                .then(if (m.fromUser) Modifier else Modifier.border(1.dp, PulseColors.Border, shape))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                m.text,
                style = PulseText.Body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = if (m.fromUser) PulseColors.Background else PulseColors.Text
            )
            m.evidence?.let {
                Text(it, style = PulseText.Small.copy(fontFamily = PulseFonts.Mono, fontSize = 11.sp, lineHeight = 15.sp), color = PulseColors.TextMuted)
            }
        }
    }
}
