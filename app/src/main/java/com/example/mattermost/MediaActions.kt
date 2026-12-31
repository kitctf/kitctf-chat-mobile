package com.example.mattermost

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * What the viewer does with a picture or video: [share], [save] it to the gallery, [open] it in another app or
 * [saveAs] a document the user picks. Each first gets the original from the server, unless it is in the cache. They
 * run in the controller's scope, so they carry on when the viewer is left or the app is put away, and then say how
 * they went in a notification, which opens the result.
 */
@Stable
internal class MediaActions(private val chat: ChatController, private val context: Context) {
    private class Running(val handle: DownloadHandle, val name: String, val items: Set<String> = emptySet()) {
        var received by mutableLongStateOf(0L)
        var total by mutableLongStateOf(-1L)
        /** Whether a notification shows it, which then follows its progress. */
        @Volatile var notified = false
        @Volatile var shownPercent = -1
        @Volatile var shownAt = 0L
    }

    private val running = mutableStateMapOf<String, Running>()
    /** The copy waiting for the user to pick where it goes. */
    internal var picking: Exported? = null
    internal var chooseDocument: (Exported) -> Unit = {}
    /** How many viewers are on screen: one, or none for a moment while the screen turns. */
    private var viewers by mutableStateOf(0)

    /** Whether the user can be told on screen, rather than by a notification. */
    private val onScreen: Boolean get() = viewers > 0 && Foreground.visible

    /** Whether the viewer itself is open in front of the user, so that what it started can open something over it. */
    private val inViewer: Boolean get() = onScreen && chat.media != null

    /** What is being fetched for [item]: for itself, or as one of the pictures that are all being saved. */
    private fun runningFor(item: Viewable): Running? =
        running[item.id] ?: running.values.firstOrNull { item.id in it.items }

    fun busy(item: Viewable): Boolean = runningFor(item) != null

    /** How far [item]'s download has come, from 0 to 1, or null if it isn't known. */
    fun progress(item: Viewable): Float? =
        runningFor(item)?.takeIf { it.total > 0 }?.let { (it.received.toFloat() / it.total).coerceIn(0f, 1f) }

    fun cancel(item: Viewable) {
        runningFor(item)?.handle?.cancel()
    }

    /** A viewer came on screen. */
    fun attach() {
        viewers++
        // The progress is on screen again.
        running.forEach { (key, job) ->
            job.notified = false
            job.shownPercent = -1
            job.shownAt = 0
            MediaNotices.clear(context, key)
        }
    }

    /**
     * A viewer went off screen, or the app was put away. Whatever is still on its way then gets a notification, unless
     * the viewer is back by then, as when the screen turned.
     */
    fun detach() {
        viewers--
        chat.background {
            delay(LEAVING_MS)
            if (viewers <= 0) running.forEach { (key, job) ->
                job.notified = true
                notify(key, job)
            }
        }
    }

    private fun notify(key: String, job: Running) {
        val total = job.total
        val percent = if (total > 0) (job.received * 100 / total).toInt() else 0
        val now = System.currentTimeMillis()
        // Android drops updates that come too fast, and a percent is as fine as the bar goes.
        if (percent == job.shownPercent || now - job.shownAt < NOTIFY_EVERY_MS) return
        job.shownPercent = percent
        job.shownAt = now
        MediaNotices.working(context, key, job.name, job.received, total)
    }

    private fun perform(item: Viewable, then: suspend (Exported) -> Unit) {
        if (busy(item)) return
        val own = DownloadHandle()
        val job = Running(own, Downloads.safeName(item.name))
        running[item.id] = job
        MediaJobs.add(item.id, own)
        chat.background {
            try {
                val file = io {
                    MediaExport.prepare(chat, context, item, own) { received, total ->
                        job.received = received
                        job.total = total
                        if (job.notified) notify(item.id, job)
                    }
                }
                    .onFailure { chat.reportMediaError(it) }.getOrNull()
                if (own.cancelled) return@background
                if (file == null) tell(item.id, job.name, "Couldn’t download this ${item.kind}", null) else then(file)
            } finally {
                running.remove(item.id)
                MediaJobs.remove(item.id)
                MediaNotices.clear(context, item.id)
            }
        }
    }

    /** A message for the viewer to show at its bottom, with a button that opens [intent] if there is one. */
    class Snack(val text: String, val intent: Intent?)

    /** What the viewer is to say next; a new one replaces the last. */
    var snack by mutableStateOf<Snack?>(null)
        private set

    /** [shown] has been on screen, so it isn't to come back when the viewer is opened again or turned. */
    fun snackShown(shown: Snack) {
        if (snack === shown) snack = null
    }

    /** The viewer is gone: what it had left to say is no longer news. */
    fun clearSnack() {
        snack = null
    }

    /**
     * Says [text] about what [key] was: in the viewer if it is open, else as a toast on screen, or in a notification that
     * opens [intent] if the user has left.
     */
    private fun tell(key: String, name: String, text: String, intent: Intent?) {
        when {
            inViewer -> snack = Snack(text, intent)
            onScreen || !MediaNotices.done(context, key, name, text, intent) -> chat.showNotice(text)
        }
    }

    private fun tell(item: Viewable, text: String, intent: Intent?) =
        tell(item.id, Downloads.safeName(item.name), text, intent)

    /** Sharing and opening need the user there: if they have left, they have given up on it, and nothing comes of it. */
    fun share(item: Viewable) = perform(item) {
        if (inViewer && !MediaExport.share(context, it)) chat.showNotice("No app can share this")
    }

    fun open(item: Viewable) = perform(item) {
        if (inViewer && !MediaExport.open(context, it)) chat.showNotice("No app can open this ${item.kind}")
    }

    fun save(item: Viewable) {
        if (!MediaExport.savesToGallery) return saveAs(item)
        perform(item) { toGallery(item, it) }
    }

    private fun folder(video: Boolean): String =
        "${if (video) "Movies" else "Pictures"}/${context.getString(R.string.app_name)}"

    private suspend fun toGallery(item: Viewable, file: Exported) {
        io { MediaExport.saveToGallery(context, file) }
            .onSuccess { row -> tell(item, "Saved to ${folder(file.isVideo)}", MediaExport.viewIntent(row, file.type)) }
            .onFailure { chat.reportMediaError(it); tell(item, "Couldn’t save this ${item.kind}", null) }
    }

    /** Saves all of [items] to the gallery, one after the other, and says so once. */
    fun saveAll(items: List<Viewable>) {
        if (!MediaExport.savesToGallery || items.size < 2 || items.any { busy(it) }) return
        val key = ALL + items.first().id
        val own = DownloadHandle()
        val job = Running(own, "${items.size} files", items.map { it.id }.toSet())
        running[key] = job
        MediaJobs.add(key, own)
        val sizes = items.map { (it as? FileInfo)?.size ?: 0L }
        val total = if (sizes.all { it > 0 }) sizes.sum() else -1L
        chat.background {
            var saved = 0
            var first: Exported? = null
            var firstRow: Uri? = null
            try {
                var before = 0L
                for ((index, item) in items.withIndex()) {
                    if (own.cancelled) break
                    val file = io {
                        MediaExport.prepare(chat, context, item, own) { received, _ ->
                            job.received = before + received
                            job.total = total
                            if (job.notified) notify(key, job)
                        }
                    }.onFailure { chat.reportMediaError(it) }.getOrNull()
                    before += sizes[index]
                    if (file == null || own.cancelled) continue
                    io { MediaExport.saveToGallery(context, file) }
                        .onSuccess { row ->
                            saved++
                            if (firstRow == null) { firstRow = row; first = file }
                        }
                        .onFailure { chat.reportMediaError(it) }
                }
            } finally {
                running.remove(key)
                MediaJobs.remove(key)
                MediaNotices.clear(context, key)
            }
            if (own.cancelled && saved == 0) return@background
            val kinds = items.map { it.kind }.toSet()
            val noun = if (kinds.size > 1) "files" else "${kinds.first()}s"
            val where = if (kinds.size > 1) "the gallery" else folder(kinds.first() == "video")
            val text = when {
                saved == items.size -> "Saved $saved $noun to $where"
                saved == 0 -> "Couldn’t save these $noun"
                else -> "Saved $saved of ${items.size} to $where"
            }
            tell(key, job.name, text, firstRow?.let { MediaExport.viewIntent(it, first?.type ?: "image/*") })
        }
    }

    fun saveAs(item: Viewable) = perform(item) {
        when {
            inViewer -> {
                picking = it
                chooseDocument(it)
            }
            // Nobody there to pick a place: it goes where it would have gone from the other button.
            MediaExport.savesToGallery -> toGallery(item, it)
        }
    }

    /** The user picked [destination], or nothing, for what [saveAs] asked about. */
    fun picked(destination: Uri?) {
        val file = picking
        picking = null
        if (destination == null) return
        chat.background {
            if (file == null) {
                // The app was recreated while the picker was open: nothing to put in the document it made.
                io { runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, destination) } }
                return@background
            }
            io { MediaExport.saveTo(context, file, destination) }
                .onSuccess { tell(file.name, file.name, "Saved ${file.name}", null) }
                .onFailure { chat.reportMediaError(it); tell(file.name, file.name, "Couldn’t save this ${file.type.substringBefore('/').ifBlank { "file" }}", null) }
        }
    }
}

private const val ALL = "all:"
private const val LEAVING_MS = 1_500L
private const val NOTIFY_EVERY_MS = 400L

private val Viewable.kind: String get() = if (this is FileInfo && isVideo) "video" else "picture"

/** Asks the user where to save [Exported], suggesting its name and offering its own type. */
private class CreateDocumentFor : ActivityResultContract<Exported, Uri?>() {
    override fun createIntent(context: Context, input: Exported): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.type)
            .putExtra(Intent.EXTRA_TITLE, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

@Composable
internal fun rememberMediaActions(chat: ChatController): MediaActions {
    val context = LocalContext.current
    // The controller keeps them, so that they outlast the screen turning or the viewer closing.
    val actions = chat.mediaActions ?: MediaActions(chat, context.applicationContext).also { chat.mediaActions = it }
    val launcher = rememberLauncherForActivityResult(CreateDocumentFor()) { actions.picked(it) }
    actions.chooseDocument = { launcher.launch(it) }
    // What is still on its way when the viewer is left or the app put away carries on, and says so in a notification.
    LifecycleStartEffect(actions) {
        actions.attach()
        onStopOrDispose { actions.detach() }
    }
    return actions
}

/** The viewer's buttons for [item] in its top bar: share, save and a menu with the rest. */
@Composable
internal fun RowScope.MediaActionButtons(actions: MediaActions, item: Viewable, all: List<Viewable>) {
    var menu by remember { mutableStateOf(false) }
    val kind = item.kind
    val menuColors = MenuDefaults.itemColors(textColor = Color.White, disabledTextColor = Color.White.copy(alpha = 0.38f))
    if (actions.busy(item)) IconButton({ actions.cancel(item) }) {
        // The ring says that it is on its way; the cross, that a tap stops it.
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            val fraction = actions.progress(item)
            if (fraction == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
            else CircularProgressIndicator({ fraction }, Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
            Icon(Icons.Filled.Close, "Cancel download", Modifier.size(12.dp))
        }
    } else {
        IconButton({ actions.share(item) }) { Icon(Icons.Filled.Share, "Share $kind") }
        IconButton({ actions.save(item) }) {
            Icon(AppIcons.Download, if (MediaExport.savesToGallery) "Save to gallery" else "Save $kind")
        }
    }
    Box {
        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More options") }
        // Dark, like the viewer behind it.
        DropdownMenu(menu, { menu = false }, containerColor = Color(0xFF2A2A2A)) {
            DropdownMenuItem(text = { Text("Open with…") }, onClick = { menu = false; actions.open(item) }, colors = menuColors, enabled = !actions.busy(item))
            DropdownMenuItem(text = { Text("Save as…") }, onClick = { menu = false; actions.saveAs(item) }, colors = menuColors, enabled = !actions.busy(item))
            if (all.size > 1 && MediaExport.savesToGallery) DropdownMenuItem(
                text = { Text("Save all (${all.size})") },
                onClick = { menu = false; actions.saveAll(all) },
                colors = menuColors,
                enabled = !actions.busy(item),
            )
        }
    }
}

/** The downloads that are under way, by what they are for, so that a notification's Cancel button can stop one. */
internal object MediaJobs {
    private val handles = java.util.concurrent.ConcurrentHashMap<String, DownloadHandle>()

    fun add(key: String, handle: DownloadHandle) {
        handles[key] = handle
    }

    fun remove(key: String) {
        handles.remove(key)
    }

    fun cancel(key: String) {
        handles[key]?.cancel()
    }
}
