package com.example.mattermost

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File
import java.util.UUID

/** Text and files another app shared, waiting for the user to pick a conversation. */
internal data class IncomingShare(val text: String, val files: List<Uri>)

/**
 * Keeps copies of shared files in app storage: the sending app's permission to read them ends with the share,
 * but a draft may wait for its message to be sent.
 */
internal object Shares {
    private const val DIR = "shared"
    private const val MAX_FILES = 5
    private const val MAX_SIZE = 1L shl 30

    fun authority(context: Context): String = "${context.packageName}.files"

    /** Reads a share from [intent], copying its files; null if [intent] isn't a share. */
    fun read(context: Context, intent: Intent): IncomingShare? {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return null
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val text = listOf(subject, body).filter { it.isNotBlank() }.distinct().joinToString("\n")
        val streams = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        val files = streams.take(MAX_FILES).mapNotNull { runCatching { copy(context, it) }.getOrNull() }
        if (text.isBlank() && files.isEmpty()) return null
        return IncomingShare(text, files)
    }

    /** Copies [sources], which are only readable for a moment, into this app's own storage, and leaves out what can't be. */
    fun copyAll(context: Context, sources: List<Uri>): List<Uri> =
        sources.take(MAX_FILES).mapNotNull { runCatching { copy(context, it) }.getOrNull() }

    private fun copy(context: Context, source: Uri): Uri? {
        if (source.scheme != "content") return null // A file:// path could point into this app's own storage.
        val (name, size) = context.contentResolver.query(
            source, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to if (cursor.isNull(1)) -1L else cursor.getLong(1) else null
        } ?: (null to -1L)
        if (size > MAX_SIZE) return null
        val dir = File(File(context.filesDir, DIR), UUID.randomUUID().toString()).apply { mkdirs() }
        val safeName = name?.substringAfterLast('/')?.replace(Regex("[\\u0000-\\u001f]"), "")
            ?.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "shared-file"
        val file = File(dir, safeName)
        val input = context.contentResolver.openInputStream(source) ?: return null
        input.use { stream -> file.outputStream().use { stream.copyTo(it) } }
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    /** A new file for the camera to save a photo to, kept like a shared file until its message is sent. */
    fun newPhoto(context: Context): Uri {
        val dir = File(File(context.filesDir, DIR), UUID.randomUUID().toString()).apply { mkdirs() }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())
        return FileProvider.getUriForFile(context, authority(context), File(dir, "IMG_$stamp.jpg"))
    }

    /** Removes copies that no draft can still need: empty folders and anything older than a week. */
    fun sweep(context: Context, all: Boolean = false) {
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        File(context.filesDir, DIR).listFiles()?.forEach { dir ->
            if (all || dir.listFiles().isNullOrEmpty() || dir.lastModified() < cutoff) dir.deleteRecursively()
        }
    }
}
