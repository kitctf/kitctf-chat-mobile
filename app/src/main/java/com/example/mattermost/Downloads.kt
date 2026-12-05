package com.example.mattermost

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import okhttp3.Request

/** Attachments downloaded to cache so another app can open them, and copies saved where the user picked. */
internal object Downloads {
    private const val DIR = "opened"
    private const val KEEP_MS = 24L * 60 * 60 * 1000

    /** The type to hand other apps: the server's, or one guessed from the name's extension. */
    fun type(file: FileInfo): String = file.mime.ifBlank {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
    }

    /**
     * A content URI for [file] in this app's cache, downloading it unless an earlier download is still there. Copies
     * older than a day are removed on the way.
     */
    fun fetch(chat: ChatController, context: Context, file: FileInfo): Uri {
        val root = File(context.cacheDir, DIR)
        val cutoff = System.currentTimeMillis() - KEEP_MS
        root.listFiles()?.forEach { if (it.name != file.id && it.lastModified() < cutoff) it.deleteRecursively() }
        val dir = File(root, file.id).apply { mkdirs() }
        val target = File(dir, safeName(file.name))
        if (!(target.isFile && target.length() == file.size)) {
            val part = File(dir, ".part")
            try {
                download(chat, file) { input -> part.outputStream().use { input.copyTo(it) } }
                if (!part.renameTo(target)) throw IOException("Couldn’t keep the download")
            } finally {
                part.delete()
            }
        }
        dir.setLastModified(System.currentTimeMillis())
        return FileProvider.getUriForFile(context, Shares.authority(context), target)
    }

    /** Downloads [file] into [destination], a document the user picked. */
    fun save(chat: ChatController, context: Context, file: FileInfo, destination: Uri) {
        val staging = File.createTempFile("attachment-", ".part", context.cacheDir)
        try {
            download(chat, file) { input -> staging.outputStream().use { input.copyTo(it) } }
            val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException()
            output.use { stream -> staging.inputStream().use { it.copyTo(stream) } }
        } finally {
            staging.delete()
        }
    }

    private fun download(chat: ChatController, file: FileInfo, write: (java.io.InputStream) -> Unit) {
        val request = Request.Builder().url(chat.api.fileUrl(chat.session, file)).build()
        chat.api.mediaCalls(chat.session).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpError(response.code)
            val body = response.body ?: throw IOException()
            body.byteStream().use(write)
        }
    }

    /** [name] as a single file name: no folders, no control characters, never empty. */
    internal fun safeName(name: String): String =
        name.substringAfterLast('/').replace(Regex("[\\u0000-\\u001f]"), "").trim()
            .takeIf { it.isNotEmpty() && it != "." && it != ".." && !it.startsWith(".part") } ?: "file"
}
