package com.polar.pulsecoach.body

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * Keeps progress photos in the app's private files dir, one folder per account.
 * Photos never leave the phone unless the user shares them.
 */
class PhotoStore(private val context: Context) {

    /** A new empty file plus its content:// URI, for the camera app to write into. */
    fun newCaptureTarget(owner: String): Pair<File, Uri> {
        val file = File(dirFor(owner), "${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    /** Copies a picked image (e.g. from the gallery) into private storage. Blocking: call off the main thread. */
    fun importFromUri(owner: String, source: Uri): File {
        val target = File(dirFor(owner), "${UUID.randomUUID()}.jpg")
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Can't open $source")
        input.use { inp -> target.outputStream().use { inp.copyTo(it) } }
        return target
    }

    /** A new empty photo file for [owner], e.g. for a photo restored from a backup. */
    fun newFile(owner: String): File = File(dirFor(owner), "${UUID.randomUUID()}.jpg")

    fun delete(path: String) {
        val file = File(path)
        // Only ever delete inside our own photo folder.
        if (file.canonicalPath.startsWith(rootDir().canonicalPath)) file.delete()
    }

    private fun rootDir() = File(context.filesDir, "progress_photos")

    private fun dirFor(owner: String): File =
        File(rootDir(), sha256(owner).take(16)).apply { mkdirs() }

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
