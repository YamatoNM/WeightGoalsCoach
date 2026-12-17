package com.polar.pulsecoach.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.polar.pulsecoach.backup.CsvExport
import com.polar.pulsecoach.ui.components.BackButton
import com.polar.pulsecoach.ui.components.CheckboxRow
import com.polar.pulsecoach.ui.components.PrimaryButton
import com.polar.pulsecoach.ui.components.PulseCard
import com.polar.pulsecoach.ui.components.SecondaryButton
import com.polar.pulsecoach.ui.theme.PulseColors
import com.polar.pulsecoach.ui.theme.PulseText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Back up the account to one file, restore it, or export parts as CSV. Files are saved and
 * opened through the system file picker, so the user chooses Drive, Downloads or anywhere else.
 */
@Composable
fun BackupScreen(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val recording by viewModel.recording.collectAsState()
    val includePhotos by viewModel.includePhotos.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val message by viewModel.message.collectAsState()
    val pending by viewModel.pending.collectAsState()
    // Which CSV the file picker is open for; survives the trip to the picker.
    var csvKind by rememberSaveable { mutableStateOf<CsvExport.Kind?>(null) }
    val context = LocalContext.current
    // The result line sits at the top, often scrolled away from the button that was tapped.
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it.text, Toast.LENGTH_LONG).show() }
    }

    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(viewModel::saveBackup)
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::pickRestore)
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val kind = csvKind
        csvKind = null
        if (uri != null && kind != null) viewModel.exportCsv(kind, uri)
    }
    val enabled = !busy && !recording

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        BackButton(onBack)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("YOUR DATA", style = PulseText.Eyebrow, color = PulseColors.TextMuted)
            Text("Backup & export", style = PulseText.ScreenTitle, color = PulseColors.Text)
        }
        Note("Pulse Coach keeps everything on this phone only. Uninstalling the app or clearing its data deletes it, so save a backup somewhere safe from time to time.")

        if (recording) Note("A workout is recording. Finish it before you back up or restore.", warning = true)
        message?.let {
            Text(
                it.text,
                style = PulseText.Body,
                color = if (it.error) PulseColors.Amber else PulseColors.CyanText,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        PulseCard {
            Text("Back up everything", style = PulseText.SectionTitle, color = PulseColors.Text)
            Note("One file with your profile, body log, goals, sessions, heart-rate history, HRV checks and steps. Save it to Google Drive or another safe place.")
            CheckboxRow(
                checked = includePhotos,
                onCheckedChange = viewModel::setIncludePhotos,
                text = "Include progress photos (makes the file larger)"
            )
            Note("The file isn't encrypted. Keep it somewhere private.")
            PrimaryButton(
                "Save backup",
                onClick = { saveBackup.launch(viewModel.backupFileName()) },
                enabled = enabled,
                loading = busy,
                modifier = Modifier.fillMaxWidth()
            )
        }

        PulseCard {
            Text("Restore", style = PulseText.SectionTitle, color = PulseColors.Text)
            Note("Replaces everything in this account with the data in a backup file. You can check the file before anything changes.")
            SecondaryButton(
                "Restore from a backup…",
                onClick = { if (enabled) openBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        PulseCard {
            Text("Export to a spreadsheet", style = PulseText.SectionTitle, color = PulseColors.Text)
            Note("CSV files for Google Sheets or Excel. Dates are year-month-day, decimals use a dot.")
            CsvExport.Kind.values().forEach { kind ->
                SecondaryButton(
                    "${kind.label} (CSV)",
                    onClick = {
                        if (!busy) {
                            csvKind = kind
                            saveCsv.launch(viewModel.csvFileName(kind))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    pending?.let { p ->
        val from = listOfNotNull(
            p.header.account?.let { "Backup of $it" } ?: "Backup",
            p.header.exportedAt.takeIf { it > 0 }?.let { "from ${DATE.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))}" }
        ).joinToString(" ")
        AlertDialog(
            onDismissRequest = viewModel::cancelRestore,
            backgroundColor = PulseColors.Surface,
            title = { Text("Replace your data?", color = PulseColors.Text) },
            text = {
                Text(
                    "$from.\n\nEverything now in this account is replaced: body log, photos, goals, sessions, heart-rate history and HRV checks. This can't be undone.",
                    color = PulseColors.TextSecondary
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmRestore) { Text("Replace", color = PulseColors.Accent) } },
            dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text("Cancel", color = PulseColors.Text) } }
        )
    }
}

private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

@Composable
private fun Note(text: String, warning: Boolean = false) {
    Text(
        text,
        style = PulseText.Body.copy(fontSize = 13.sp, lineHeight = 19.sp),
        color = if (warning) PulseColors.Amber else PulseColors.TextSecondary
    )
}
