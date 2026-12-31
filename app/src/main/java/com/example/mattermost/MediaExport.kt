package com.example.mattermost

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import okhttp3.Request

/** A picture or video the viewer shows, copied to where other apps can be handed it: its [uri], [type] and [name]. */
internal class Exported(val uri: Uri, val type: String, val name: String) {
    val isVideo: Boolean get() = type.startsWith("video/")
}

/** What the media viewer does with a picture or video besides showing it: share it, save it, open it elsewhere. */
internal object MediaExport {
    private const val DIR = "opened"
    private const val LIMIT = 256L * 1024 * 1024

    /** Saving into the gallery needs no permission from Android 10 on; before that, the user picks the place. */
    val savesToGallery: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** A copy of [item] in this app's cache, downloaded unless it is there already. Blocks. */
    fun prepare(
        chat: ChatController, context: Context, item: Viewable, handle: DownloadHandle,
        progress: (received: Long, total: Long) -> Unit = { _, _ -> },
    ): Exported = when (item) {
        is FileInfo -> Exported(
            Downloads.fetch(chat, context, item, handle) { progress(it, item.size) },
            Downloads.type(item), Downloads.safeName(item.name),
        )
        is WebImage -> web(chat, context, item, handle, progress)
        is LocalImage -> local(context, item)
    }

    private fun web(
        chat: ChatController, context: Context, image: WebImage, handle: DownloadHandle,
        progress: (received: Long, total: Long) -> Unit,
    ): Exported {
        val dir = File(File(context.cacheDir, DIR), "web-" + Integer.toHexString(image.url.hashCode())).apply { mkdirs() }
        val request = Request.Builder().url(image.url).build()
        val call = chat.api.imageCalls(chat.session).newCall(request)
        handle.attach(call)
        call.execute().use { response ->
            if (!response.isSuccessful) throw HttpError(response.code)
            val body = response.body ?: throw IOException()
            val type = body.contentType()?.let { "${it.type}/${it.subtype}" }?.takeIf { it.startsWith("image/") }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extensionOf(image.url)) ?: "image/jpeg"
            val name = nameOf(image.url, type)
            val target = File(dir, name)
            val part = File(dir, ".part")
            try {
                val total = body.contentLength()
                body.byteStream().use { input -> part.outputStream().use { copyLimited(input, it) { progress(it, total) } } }
                if (!part.renameTo(target)) throw IOException("Couldn’t keep the download")
            } finally {
                part.delete()
            }
            dir.setLastModified(System.currentTimeMillis())
            return Exported(FileProvider.getUriForFile(context, Shares.authority(context), target), type, name)
        }
    }

    private fun local(context: Context, image: LocalImage): Exported {
        val type = context.contentResolver.getType(image.uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extensionOf(image.name)) ?: "image/jpeg"
        val name = Downloads.safeName(image.name)
        val dir = File(File(context.cacheDir, DIR), "local-" + Integer.toHexString(image.uri.toString().hashCode()))
            .apply { mkdirs() }
        val target = File(dir, name)
        val input = context.contentResolver.openInputStream(image.uri) ?: throw IOException()
        input.use { stream -> target.outputStream().use { copyLimited(stream, it) } }
        dir.setLastModified(System.currentTimeMillis())
        return Exported(FileProvider.getUriForFile(context, Shares.authority(context), target), type, name)
    }

    private fun copyLimited(input: java.io.InputStream, output: java.io.OutputStream, onProgress: (Long) -> Unit = {}) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > LIMIT) throw FileTooLarge()
            output.write(buffer, 0, read)
            onProgress(total)
        }
    }

    private fun extensionOf(name: String): String =
        name.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()

    /** A name for the picture at [url]: the last part of its path, with an extension that suits its [type]. */
    private fun nameOf(url: String, type: String): String {
        val last = Downloads.safeName(Uri.decode(url.substringBefore('?').substringBefore('#').substringAfterLast('/')))
            .takeIf { it != "file" } ?: "image"
        val wanted = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: return last
        val has = last.substringAfterLast('.', "").lowercase()
        val fits = MimeTypeMap.getSingleton().getMimeTypeFromExtension(has) == type
        return if (fits) last else "${last.substringBeforeLast('.', last)}.$wanted"
    }

    /** The system's share sheet for [file]. */
    fun shareIntent(file: Exported): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(file.type)
            .putExtra(Intent.EXTRA_STREAM, file.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, file.uri)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Shows [uri], a picture or video of [type], in an app that can. */
    fun viewIntent(uri: Uri, type: String): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Opens the share sheet for [file]. False if there is nothing that could show one. */
    fun share(context: Context, file: Exported): Boolean = runCatching { context.startActivity(shareIntent(file)) }.isSuccess

    /** Opens [file] in an app that shows it. False if no app does. */
    fun open(context: Context, file: Exported): Boolean =
        runCatching { context.startActivity(viewIntent(file.uri, file.type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /**
     * Adds [file] to the gallery, in a folder named after the app, with the bytes the server sent so that a GIF still
     * moves and a photo keeps its orientation. Returns where it went. Blocks. Needs [savesToGallery].
     */
    fun saveToGallery(context: Context, file: Exported): Uri {
        val folder = context.getString(R.string.app_name).replace(Regex("[/\\\\:*?\"<>|]"), "")
        val video = file.isVideo
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, file.type)
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                "${if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES}/$folder")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val row = resolver.insert(collection, values) ?: throw IOException("Couldn’t add the file to the gallery")
        try {
            val output = resolver.openOutputStream(row) ?: throw IOException()
            output.use { out -> (resolver.openInputStream(file.uri) ?: throw IOException()).use { it.copyTo(out) } }
            resolver.update(row, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (error: Throwable) {
            runCatching { resolver.delete(row, null, null) }
            throw error
        }
        return row
    }

    /** Copies [file] into [destination], a document the user picked, which is removed again if that fails. Blocks. */
    fun saveTo(context: Context, file: Exported, destination: Uri) {
        try {
            val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException()
            output.use { out -> (context.contentResolver.openInputStream(file.uri) ?: throw IOException()).use { it.copyTo(out) } }
        } catch (error: Throwable) {
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, destination) }
            throw error
        }
    }
}
