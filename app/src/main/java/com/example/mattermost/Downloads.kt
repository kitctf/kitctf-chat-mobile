package com.example.mattermost

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import okhttp3.Call
import okhttp3.Request

/** Lets the user stop a download that is under way: [cancel] ends its request, so that the transfer stops at once. */
internal class DownloadHandle {
    @Volatile var cancelled = false
        private set
    @Volatile private var call: Call? = null

    fun cancel() {
        cancelled = true
        call?.cancel()
    }

    fun attach(call: Call) {
        this.call = call
        if (cancelled) call.cancel()
    }
}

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
    fun fetch(
        chat: ChatController,
        context: Context,
        file: FileInfo,
        handle: DownloadHandle = DownloadHandle(),
        onProgress: (Long) -> Unit = {},
    ): Uri {
        val root = File(context.cacheDir, DIR)
        val cutoff = System.currentTimeMillis() - KEEP_MS
        root.listFiles()?.forEach { if (it.name != file.id && it.lastModified() < cutoff) it.deleteRecursively() }
        val dir = File(root, file.id).apply { mkdirs() }
        val target = File(dir, safeName(file.name))
        if (!(target.isFile && target.length() == file.size)) {
            val part = File(dir, ".part")
            try {
                download(chat, file, handle) { input -> part.outputStream().use { input.copyCounting(it, handle, onProgress) } }
                if (!part.renameTo(target)) throw IOException("Couldn’t keep the download")
            } finally {
                part.delete()
            }
        }
        dir.setLastModified(System.currentTimeMillis())
        return FileProvider.getUriForFile(context, Shares.authority(context), target)
    }

    /**
     * Downloads [file] into [destination], a document the user picked. If that fails or is cancelled, the empty
     * document the picker made is removed again.
     */
    fun save(
        chat: ChatController,
        context: Context,
        file: FileInfo,
        destination: Uri,
        handle: DownloadHandle = DownloadHandle(),
        onProgress: (Long) -> Unit = {},
    ) {
        val staging = File.createTempFile("attachment-", ".part", context.cacheDir)
        try {
            download(chat, file, handle) { input -> staging.outputStream().use { input.copyCounting(it, handle, onProgress) } }
            if (handle.cancelled) throw IOException("Cancelled")
            val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException()
            output.use { stream -> staging.inputStream().use { it.copyTo(stream) } }
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
            throw error
        } finally {
            staging.delete()
        }
    }

    /**
     * Whether the document [saved] still exists. Anything short of the Files app confirming it counts as gone: it
     * answers with nothing or an error for a deleted document, and once the app has lost access to the copy, as
     * after a restart on a phone that doesn't keep it, there is no telling. Only a failure that says nothing about
     * the document, like the Files app being busy, gives null: unknown.
     */
    fun exists(context: Context, saved: Uri): Boolean? = try {
        context.contentResolver.query(saved, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.moveToFirst() } ?: false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: java.io.FileNotFoundException) {
        false
    } catch (_: RuntimeException) {
        null
    }

    /**
     * Opens the Files app at the folder holding [saved], a document the user saved, falling back to opening the
     * document itself when the folder can't be worked out. False if nothing could open.
     */
    fun showFolder(context: Context, saved: Uri, type: String): Boolean {
        val folder = folderOf(saved)
        val attempts = listOfNotNull(
            // The Downloads view lists the newest files first; a plain folder view sorts by name. Neither can be
            // switched to a list from here: the Files app keeps that choice itself.
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).takeIf {
                folder != null && isDownloadsFolder(DocumentsContract.getDocumentId(folder))
            },
            folder?.let { Intent(Intent.ACTION_VIEW).setDataAndType(it, DocumentsContract.Document.MIME_TYPE_DIR) },
            Intent(Intent.ACTION_VIEW).setDataAndType(saved, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
        return attempts.any { runCatching { context.startActivity(it) }.isSuccess }
    }

    /**
     * The folder holding [document]. Only the system's own providers answer that question for an ordinary app, so
     * this reads it off their document IDs: "primary:Download/a.pdf" on shared storage, "raw:/storage/…/a.pdf" or a
     * MediaStore ID, which lives in Downloads, from the Downloads provider.
     */
    internal fun folderOf(document: Uri): Uri? {
        val authority = document.authority ?: return null
        val id = runCatching { DocumentsContract.getDocumentId(document) }.getOrNull() ?: return null
        val folder = when (authority) {
            EXTERNAL_STORAGE -> folderOfPath(id, ':')
            DOWNLOADS -> if (id.startsWith("raw:")) "raw:" + (id.removePrefix("raw:").substringBeforeLast('/', "").ifEmpty { return null }) else "downloads"
            else -> return null
        }
        return DocumentsContract.buildDocumentUri(authority, folder)
    }

    /** Whether the folder with document ID [id], as [folderOf] builds it, is the device's Downloads folder itself. */
    internal fun isDownloadsFolder(id: String): Boolean =
        id == "downloads" || id == "primary:Download" || id.startsWith("raw:/") && id.endsWith("/Download")

    /** "volume:a/b/c" to "volume:a/b", and "volume:c" to "volume:", the volume's top. */
    internal fun folderOfPath(id: String, separator: Char): String? {
        val volume = id.substringBefore(separator, "").ifEmpty { return null }
        val path = id.substringAfter(separator)
        return "$volume$separator" + path.substringBeforeLast('/', "")
    }

    private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private const val DOWNLOADS = "com.android.providers.downloads.documents"

    /** Copies the stream, telling [onProgress] how many bytes have been copied so far; stops once [handle] is cancelled. */
    private fun java.io.InputStream.copyCounting(output: java.io.OutputStream, handle: DownloadHandle, onProgress: (Long) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            if (handle.cancelled) throw IOException("Cancelled")
            output.write(buffer, 0, read)
            total += read
            onProgress(total)
        }
    }

    private fun download(chat: ChatController, file: FileInfo, handle: DownloadHandle, write: (java.io.InputStream) -> Unit) {
        val request = Request.Builder().url(chat.api.fileUrl(chat.session, file)).build()
        val call = chat.api.mediaCalls(chat.session).newCall(request)
        handle.attach(call)
        call.execute().use { response ->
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
