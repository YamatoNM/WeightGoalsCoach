package com.polar.pulsecoach.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.polar.pulsecoach.ui.PulseScreenFrame
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import com.polar.pulsecoach.ui.heart.HeartContent
import com.polar.pulsecoach.ui.today.TodayContent
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Step 1 placeholders: each screen has its header from the design. Content arrives in later steps.

@Composable
fun TodayScreen(
    onOpenCoach: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSensor: () -> Unit = onOpenSettings,
    onOpenSessions: () -> Unit = {}
) = PulseScreenFrame(
    eyebrow = LocalDate.now().format(DateTimeFormatter.ofPattern("EEE · d MMM")),
    title = "Today",
    trailing = {
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(44.dp)
                .background(PulseColors.Surface, CircleShape)
                .border(1.dp, PulseColors.BorderStrong, CircleShape)
        ) {
            Icon(Icons.Outlined.Person, contentDescription = "Profile and settings", tint = PulseColors.Text)
        }
    }
) {
    TodayContent(onOpenCoach = onOpenCoach, onOpenSensor = onOpenSensor, onOpenSessions = onOpenSessions)
}

@Composable
fun HeartScreen() = PulseScreenFrame(eyebrow = "From Verity Sense", title = "Heart") {
    HeartContent()
}

@Composable
fun SessionsScreen() = PulseScreenFrame(eyebrow = "This week", title = "Sessions") {
    PlaceholderCard("Session recording and history come in step 6.")
}

@Composable
private fun PlaceholderCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = PulseColors.Surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, PulseColors.Border)
    ) {
        Text(text, style = PulseText.Body, color = PulseColors.TextSecondary, modifier = Modifier.padding(20.dp))
    }
}
