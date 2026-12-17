package com.polar.pulsecoach.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polar.pulsecoach.backup.BackupException
import com.polar.pulsecoach.backup.BackupFile
import com.polar.pulsecoach.backup.BackupRepository
import com.polar.pulsecoach.backup.CsvExport
import com.polar.pulsecoach.device.VerityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A picked backup waiting for the user to confirm the restore. */
data class PendingRestore(val uri: Uri, val header: BackupFile.Header)

/** Result line under the buttons; [error] shows it as a warning. */
data class BackupMessage(val text: String, val error: Boolean = false)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val repo: BackupRepository,
    verity: VerityRepository
) : ViewModel() {

    val recording: StateFlow<Boolean> =
        verity.activeRecording.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, verity.activeRecording.value != null)

    private val _includePhotos = MutableStateFlow(true)
    val includePhotos: StateFlow<Boolean> = _includePhotos.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<BackupMessage?>(null)
    val message: StateFlow<BackupMessage?> = _message.asStateFlow()

    private val _pending = MutableStateFlow<PendingRestore?>(null)
    val pending: StateFlow<PendingRestore?> = _pending.asStateFlow()

    fun backupFileName() = repo.backupFileName()
    fun csvFileName(kind: CsvExport.Kind) = repo.csvFileName(kind)

    fun setIncludePhotos(include: Boolean) {
        _includePhotos.value = include
    }

    fun saveBackup(target: Uri) = run("Couldn't save the backup.") {
        val c = repo.exportBackup(target, _includePhotos.value)
        "Backup saved: " + summary(c) + "."
    }

    /** The user picked a file to restore: check it, then ask before replacing anything. */
    fun pickRestore(source: Uri) = run("Couldn't read that file.") {
        _pending.value = PendingRestore(source, repo.inspect(source))
        null
    }

    fun cancelRestore() {
        _pending.value = null
    }

    fun confirmRestore() {
        val p = _pending.value ?: return
        _pending.value = null
        run("Couldn't restore the backup. Your data wasn't changed.") {
            val c = repo.restore(p.uri)
            "Restored " + summary(c) + "."
        }
    }

    fun exportCsv(kind: CsvExport.Kind, target: Uri) = run("Couldn't save the file.") {
        val rows = repo.exportCsv(kind, target)
        "${kind.label} saved: " + if (rows == 1) "1 row." else "$rows rows."
    }

    private fun run(failure: String, block: suspend () -> String?) {
        if (_busy.value) return
        _busy.value = true
        _message.value = null
        viewModelScope.launch {
            try {
                block()?.let { _message.value = BackupMessage(it) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Our own messages ("Finish the workout…") are clearer than the generic one.
                _message.value = BackupMessage((e as? BackupException)?.message ?: failure, error = true)
            } finally {
                _busy.value = false
            }
        }
    }

    companion object {
        fun summary(c: BackupFile.Counts): String = listOfNotNull(
            part(c.weighIns, "weigh-in"),
            part(c.measurements, "measurement"),
            part(c.photos, "photo"),
            part(c.goals, "goal"),
            part(c.sessions, "session"),
            part(c.hrvChecks, "HRV check"),
            c.hrSamples.takeIf { it > 0 }?.let { "heart-rate history" }
        ).ifEmpty { listOf("no data yet") }.joinToString(", ")

        private fun part(n: Int, one: String) = when (n) {
            0 -> null
            1 -> "1 $one"
            else -> "$n ${one}s"
        }
    }
}
