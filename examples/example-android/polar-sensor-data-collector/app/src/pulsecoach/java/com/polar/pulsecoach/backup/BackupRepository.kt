package com.polar.pulsecoach.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.PhotoStore
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.heart.HrvRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup, restore and CSV export for the signed-in account. Files go wherever the user picks
 * in the system file picker (Drive, Downloads, …); nothing is uploaded by the app itself.
 *
 * A backup is a zip with [BackupFile.JSON_ENTRY] and, optionally, the progress photos.
 * Restore replaces the account's data: it unpacks and checks the file first, then swaps the
 * data in one database transaction, so a broken file leaves everything as it was.
 */
class BackupRepository(
    private val context: Context,
    private val db: PulseDatabase,
    private val auth: AuthRepository,
    private val photos: PhotoStore,
    private val hrv: HrvRepository,
    private val verity: VerityRepository,
    private val ioDispatcher: CoroutineDispatcher
) {
    private val dao = db.backupDao()

    fun backupFileName(today: LocalDate = LocalDate.now()) = "pulse-coach-backup-$today.zip"

    fun csvFileName(kind: CsvExport.Kind, today: LocalDate = LocalDate.now()) = "pulse-coach-${kind.fileName}-$today.csv"

    suspend fun exportBackup(target: Uri, includePhotos: Boolean): BackupFile.Counts = withContext(ioDispatcher) {
        val profile = signedIn()
        requireNoRecording()
        val owner = profile.email
        val results = hrv.results.first()
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw BackupException("Can't write to that file.")
        out.use { stream ->
            val zip = ZipOutputStream(stream)
            val photoFiles = LinkedHashMap<String, File>()
            zip.putNextEntry(ZipEntry(BackupFile.JSON_ENTRY))
            val writer = OutputStreamWriter(zip, Charsets.UTF_8)
            val counts = BackupFile.write(writer, dao, owner, profile, results, System.currentTimeMillis()) { photo ->
                val file = File(photo.path)
                if (!includePhotos || !file.isFile) return@write null
                "${BackupFile.PHOTO_DIR}${photo.id}-${photo.angle.lowercase()}.jpg".also { photoFiles[it] = file }
            }
            writer.flush()
            zip.closeEntry()
            for ((name, file) in photoFiles) {
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            zip.finish()
            counts
        }
    }

    /** Reads a backup's header without changing anything, for the confirmation dialog. */
    suspend fun inspect(source: Uri): BackupFile.Header = withContext(ioDispatcher) {
        val input = context.contentResolver.openInputStream(source) ?: throw BackupException("Can't open that file.")
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.name != BackupFile.JSON_ENTRY) entry = zip.nextEntry
            if (entry == null) throw BackupException("This isn't a Pulse Coach backup.")
            BackupFile.readHeader(InputStreamReader(zip, Charsets.UTF_8))
        }
    }

    /** Replaces the signed-in account's data with the backup in [source]. */
    suspend fun restore(source: Uri): BackupFile.Counts = withContext(ioDispatcher) {
        val profile = signedIn()
        requireNoRecording()
        val owner = profile.email
        val temp = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        val newPhotos = ArrayList<File>()
        try {
            // 1. Unpack to private storage and check it is a backup we can read.
            val json = unpack(source, temp)
            json.reader(Charsets.UTF_8).use { BackupFile.readHeader(it) }

            // 2. Copy photos in under new names; they only count once the transaction commits.
            val photoPaths = HashMap<String, String>()
            File(temp, BackupFile.PHOTO_DIR).listFiles()?.forEach { f ->
                val target = photos.newFile(owner)
                f.copyTo(target, overwrite = true)
                newPhotos += target
                photoPaths[BackupFile.PHOTO_DIR + f.name] = target.path
            }

            // 3. Swap the data in one transaction.
            val oldPhotos = dao.photos(owner).map { it.path }
            val restored = db.withTransaction {
                deleteAll(owner)
                json.reader(Charsets.UTF_8).use { BackupFile.restore(it, dao, owner) { name -> photoPaths[name] } }
            }
            newPhotos.clear() // committed: keep them

            // 4. Clean up and restore what lives outside the database.
            oldPhotos.forEach { photos.delete(it) }
            restored.profile?.let { auth.updateProfile(it.applyTo(signedIn())) }
            hrv.replaceAll(restored.hrv)
            restored.counts
        } finally {
            newPhotos.forEach { it.delete() }
            temp.deleteRecursively()
        }
    }

    suspend fun exportCsv(kind: CsvExport.Kind, target: Uri): Int = withContext(ioDispatcher) {
        val owner = signedIn().email
        val zone = ZoneId.systemDefault()
        val (text, rows) = when (kind) {
            CsvExport.Kind.WEIGHT -> dao.weights(owner).let { CsvExport.weight(it, zone) to it.size }
            CsvExport.Kind.MEASUREMENTS -> dao.measurements(owner).let { CsvExport.measurements(it, zone) to it.size }
            CsvExport.Kind.SESSIONS -> dao.sessions(owner).let { CsvExport.sessions(it, dao.details(owner), zone) to it.size }
            CsvExport.Kind.HRV -> hrv.results.first().let { CsvExport.hrv(it, zone) to it.size }
        }
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw BackupException("Can't write to that file.")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        rows
    }

    private suspend fun deleteAll(owner: String) {
        dao.deleteDetails(owner); dao.deleteHrSamples(owner); dao.deleteSessions(owner)
        dao.deletePhotos(owner); dao.deleteCheckIns(owner)
        dao.deleteWeights(owner); dao.deleteMeasurements(owner)
        dao.deleteGoals(owner); dao.deleteDismissals(owner); dao.deleteSteps(owner)
    }

    /** Unzips only the entries a backup has, never outside [dir]. Returns the JSON file. */
    private fun unpack(source: Uri, dir: File): File {
        val input = context.contentResolver.openInputStream(source) ?: throw BackupException("Can't open that file.")
        var json: File? = null
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                val target = when {
                    entry.isDirectory -> null
                    name == BackupFile.JSON_ENTRY -> File(dir, name)
                    name.startsWith(BackupFile.PHOTO_DIR) && SAFE_NAME.matches(name.removePrefix(BackupFile.PHOTO_DIR)) ->
                        File(dir, name).also { it.parentFile?.mkdirs() }
                    else -> null
                } ?: continue
                target.outputStream().use { zip.copyTo(it) }
                if (name == BackupFile.JSON_ENTRY) json = target
            }
        }
        return json ?: throw BackupException("This isn't a Pulse Coach backup.")
    }

    private fun signedIn() = auth.session.value?.profile ?: throw BackupException("Sign in first.")

    private fun requireNoRecording() {
        if (verity.activeRecording.value != null) throw BackupException("Finish the workout that's recording first.")
    }

    private companion object {
        /** A plain file name: no folders, and not "." or "..". */
        val SAFE_NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,99}")
    }
}
