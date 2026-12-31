package com.example.mattermost

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import androidx.compose.ui.platform.LocalDensity
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalUriHandler
import java.nio.ByteBuffer
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import java.io.IOException
import kotlinx.coroutines.launch
import okhttp3.Request
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material3.IconButton
import okio.Buffer

/** A picture from the web in a message, cropped to the size of a chat photo. */
@Composable
internal fun WebImageTile(chat: ChatController, image: WebImage, onOpen: () -> Unit) {
    // As wide as the message allows, in the picture's shape within limits; a box of a photo's height if unknown.
    val ratio = if (image.width > 0 && image.height > 0) (image.width.toFloat() / image.height).coerceIn(.6f, 2.5f) else null
    Box(
        // Sized here rather than by aspectRatio, which lets a tall picture past the height limit and over what follows.
        Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val limit = 280.dp.roundToPx()
                val height = if (ratio != null) minOf((width / ratio).roundToInt(), limit) else 200.dp.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(0, 0) }
            }
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.inset)
            .clickable(onClickLabel = "View image", onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        MediaImage(chat, image, preview = true, modifier = Modifier.fillMaxSize())
        if (image.animated) Text(
            "GIF",
            Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(Color.Black.copy(alpha = .55f), MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** A small square of a picture from the web, beside a card's text. */
@Composable
internal fun WebThumbnail(chat: ChatController, image: WebImage, onOpen: () -> Unit) {
    Box(
        Modifier.size(64.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface)
            .clickable(onClickLabel = "View image", onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) { MediaImage(chat, image, preview = true, modifier = Modifier.fillMaxSize()) }
}

/** A picture in a quote of a message: a strip of it, cropped, in which a tap does what a tap on the quote does. */
@Composable
internal fun QuoteImage(chat: ChatController, image: Viewable) {
    val moving = image is WebImage && image.animated || image is FileInfo && image.mime == "image/gif"
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        MediaImage(chat, image, preview = true, modifier = Modifier.fillMaxSize())
        if (moving) Text(
            "GIF",
            Modifier.align(Alignment.BottomStart).padding(6.dp)
                .background(Color.Black.copy(alpha = .55f), MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** The server's preview of a link: the page's site, title, description and picture, or only a picture. */
@Composable
internal fun LinkPreviewCard(chat: ChatController, preview: LinkPreview, onOpenImage: (WebImage) -> Unit) {
    val image = preview.image
    if (preview.title.isBlank() && preview.description.isBlank()) {
        if (image != null) WebImageTile(chat, image) { onOpenImage(image) }
        return
    }
    val uriHandler = LocalUriHandler.current
    val inApp = LocalLinkHandler.current
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Open link") {
            if (!inApp(preview.url)) runCatching { uriHandler.openUri(preview.url) }
        },
        color = MaterialTheme.colorScheme.inset,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column {
            // Wide pictures lead the card like a page's banner; small ones would only be blurry there.
            val wide = image != null && (image.width == 0 || image.width >= 400)
            if (wide) WebImageTile(chat, image) { onOpenImage(image) }
            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val site = preview.site.ifBlank { Uri.parse(preview.url).host.orEmpty().removePrefix("www.") }
                    if (site.isNotBlank()) Text(site, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (preview.title.isNotBlank()) Text(preview.title, style = MaterialTheme.typography.titleSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (preview.description.isNotBlank()) Text(preview.description,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (image != null && !wide) Box(
                    Modifier.size(64.dp).clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "View image") { onOpenImage(image) },
                ) { MediaImage(chat, image, preview = true, modifier = Modifier.fillMaxSize()) }
            }
        }
    }
}

@Composable
internal fun AttachmentTile(chat: ChatController, file: FileInfo, post: Post, onOpen: () -> Unit) {
    if (file.isVideo) {
        FileRow(file, rememberVectorPainter(Icons.Filled.PlayArrow), "Video", Modifier.clickable(onClickLabel = "Play video", onClick = onOpen))
        return
    }
    AttachmentFile(chat, file, post)
}

/** How many tiles each row of a message's gallery of [count] pictures has; the last tile stands in for the rest. */
internal fun galleryRows(count: Int): List<Int> = when (count) {
    0 -> emptyList()
    1 -> listOf(1)
    2 -> listOf(2)
    3 -> listOf(1, 2)
    4 -> listOf(2, 2)
    5 -> listOf(2, 3)
    else -> listOf(3, 3)
}

/**
 * A message's pictures and videos, tiled like in chat apps: cropped previews in rows of up to three, the last one
 * saying how many more there are. Tapping one opens the viewer, which shows them whole and swipes through them all.
 */
@Composable
internal fun MediaGallery(chat: ChatController, files: List<FileInfo>, onOpen: (FileInfo) -> Unit) {
    val rows = galleryRows(files.size)
    val shown = rows.sum()
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        var start = 0
        for (size in rows) {
            val height = when (size) {
                1 -> 200.dp
                2 -> if (rows.size == 1) 160.dp else 130.dp
                else -> 100.dp
            }
            Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (index in start until start + size) {
                    val file = files[index]
                    key(file.id) {
                        GalleryTile(chat, file, more = if (index == shown - 1) files.size - shown else 0,
                            Modifier.weight(1f).fillMaxHeight()) { onOpen(file) }
                    }
                }
            }
            start += size
        }
    }
}

@Composable
private fun GalleryTile(chat: ChatController, file: FileInfo, more: Int, modifier: Modifier, onOpen: () -> Unit) {
    Box(
        modifier.background(MaterialTheme.colorScheme.inset)
            .clickable(onClickLabel = if (file.isVideo) "Play video" else "View image", onClick = onOpen)
            .semantics { contentDescription = if (more > 0) "${file.name}, and $more more" else file.name },
        contentAlignment = Alignment.Center,
    ) {
        MediaImage(chat, file, preview = true, modifier = Modifier.fillMaxSize())
        if (file.isVideo && more == 0) Box(
            Modifier.size(44.dp).background(Color.Black.copy(alpha = .55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(28.dp), tint = Color.White) }
        if (more > 0) Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)),
            contentAlignment = Alignment.Center,
        ) { Text("+$more", color = Color.White, style = MaterialTheme.typography.headlineSmall) }
    }
}

/** A file that isn't shown inline: its icon, name and [detail], and anything [trailing] adds. */
@Composable
private fun FileRow(
    file: FileInfo,
    icon: Painter,
    detail: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(modifier),
        color = MaterialTheme.colorScheme.inset,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.selectedTint, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
            Column(Modifier.weight(1f)) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

/**
 * A file that isn't shown inline. A tap downloads it and opens it in an app that can show it; the button next to it
 * saves a copy wherever the user picks, and once it has, shows that copy's folder in the Files app.
 */
@Composable
private fun AttachmentFile(chat: ChatController, file: FileInfo, post: Post) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember(file.id) { mutableStateOf<String?>(null) }
    // The download is the controller's, so that it carries on, and shows here again, after leaving the conversation.
    val transfer = chat.transfers[file.id]
    val busy = transfer != null
    val percent = transfer?.percent
    DisposableEffect(file.id) {
        chat.watch(file.id)
        onDispose { chat.unwatch(file.id) }
    }
    val type = Downloads.type(file)
    val saved = chat.savedFiles[file.id]
    // The user may have deleted the copy, such as in the Files app and back here: then the file is just a download
    // again. Checked whenever the app comes back to the screen.
    LifecycleResumeEffect(saved) {
        val copy = saved
        val check = copy?.let {
            scope.launch { if (io { Downloads.exists(context, it) }.getOrNull() == false) chat.forgetSaved(file) }
        }
        onPauseOrDispose { check?.cancel() }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
        if (uri != null) {
            status = null
            chat.startTransfer(context, file, uri, post)
        }
    }
    val open = {
        status = null
        chat.startTransfer(context, file, post = post)
    }
    // What became of a download that was started from here, or from here before the user left and came back.
    val end = chat.finished[file.id]
    LaunchedEffect(end) {
        when (val result = chat.finished.remove(file.id)) {
            is TransferEnd.Opened -> {
                val view = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(result.uri, type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    context.startActivity(view)
                } catch (_: ActivityNotFoundException) {
                    status = "No app can open this file"
                }
            }
            is TransferEnd.Failed -> status = if (result.saving) "Couldn’t save this file" else "Couldn’t download this file"
            null -> {}
        }
    }
    val size = Formatter.formatShortFileSize(context, file.size)
    FileRow(
        file,
        AppIcons.File,
        listOfNotNull(
            if (busy && percent != null) "$percent% of $size" else size,
            status ?: "Saved".takeIf { saved != null },
        ).joinToString(" · "),
        Modifier.clickable(enabled = !busy, onClickLabel = "Open file", onClick = open),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (busy) IconButton({ chat.cancelTransfer(file.id) }) {
                // The ring shows how far it is; the cross says that a tap stops it.
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    val shown = percent
                    if (shown == null) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                    else {
                        val fraction by animateFloatAsState(shown / 100f, label = "download")
                        CircularProgressIndicator({ fraction }, Modifier.size(28.dp), strokeWidth = 2.dp)
                    }
                    Icon(Icons.Filled.Close, "Cancel download", Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else if (saved != null) IconButton({
                if (!Downloads.showFolder(context, saved, type)) status = "Couldn’t open the folder"
            }) {
                Icon(AppIcons.Folder, "Show in Files", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else IconButton({ save.launch(Downloads.safeName(file.name)) }) {
                Icon(AppIcons.Download, "Save a copy", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Pictures and videos full screen, swiping from one to the next, with the message they came with below them. A tap
 * on a picture hides everything else, the system's bars too, and another brings it back. Dragging a picture up or
 * down, unless it is zoomed in, throws it away and closes the viewer, like the back button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaViewer(chat: ChatController, media: ChatMedia) {
    val window = LocalActivity.current?.window
    var chrome by remember { mutableStateOf(true) }
    // How far the picture has been dragged up or down, and how far that is out of the way, from 0 to 1.
    var drag by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(1) }
    val away = (abs(drag) / height).coerceIn(0f, 1f)
    // How much of the screen below shows through the black, as the picture is dragged away.
    val through = (away * 3f).coerceAtMost(1f)
    // The status bar's icons as the screen below has them.
    val belowLightStatus = remember {
        window?.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars }
    }
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            if (belowLightStatus != null) bars?.isAppearanceLightStatusBars = belowLightStatus
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    // The system's bars come back while a picture is dragged, so that the screen showing through is laid out as it
    // will be, and their icons turn to suit it once it is the more visible.
    val dragging = drag != 0f
    LaunchedEffect(window, chrome, dragging) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) } ?: return@LaunchedEffect
        if (chrome || dragging) bars.show(WindowInsetsCompat.Type.systemBars())
        else bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    val belowShows = through > 0.5f
    LaunchedEffect(window, belowShows) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) } ?: return@LaunchedEffect
        bars.isAppearanceLightStatusBars = belowShows && belowLightStatus == true
    }
    val pager = rememberPagerState(initialPage = media.index) { media.items.size }
    var zoomed by remember(pager.currentPage) { mutableStateOf(false) }
    val scrim = Color.Black.copy(alpha = 0.6f)
    val flung = with(LocalDensity.current) { DISMISS_VELOCITY.toPx() }
    val actions = chat.mediaActions ?: return
    val current = media.items.getOrNull(pager.currentPage)
    Box(Modifier.fillMaxSize()
        .background(Color.Black.copy(alpha = 1f - through))
        .onSizeChanged { height = it.height.coerceAtLeast(1) }) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize()
                .draggable(
                    rememberDraggableState { drag += it },
                    Orientation.Vertical,
                    enabled = !zoomed,
                    onDragStopped = { velocity ->
                        val thrown = abs(drag) > height * DISMISS_DISTANCE ||
                            (abs(velocity) > flung && sign(velocity) == sign(drag))
                        if (thrown) {
                            animate(drag, sign(drag) * height, velocity) { value, _ -> drag = value }
                            chat.back()
                        } else animate(drag, 0f, velocity) { value, _ -> drag = value }
                    },
                )
                .graphicsLayer {
                    translationY = drag
                    val shrink = 1f - away * 0.25f
                    scaleX = shrink
                    scaleY = shrink
                },
            key = { media.items[it].id },
        ) { index ->
            val item = media.items[index]
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (item is FileInfo && item.isVideo) {
                    // The player has controls of its own, which a tap brings up; keep out of its way.
                    if (pager.settledPage == index) Box(Modifier.systemBarsPadding()) { VideoPlayer(chat, item) }
                } else {
                    ZoomableImage(chat, item, onTap = { chrome = !chrome }) { if (index == pager.currentPage) zoomed = it }
                }
            }
        }
        // The bars make way while a picture is dragged off.
        val bars = Modifier.graphicsLayer { alpha = 1f - (away * 4f).coerceAtMost(1f) }
        AnimatedVisibility(chrome, bars.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                navigationIcon = { BackButton(chat::back, tint = Color.White) },
                // Where in the message's pictures this one is; the caption below says what it is.
                title = {
                    if (media.items.size > 1) Text(
                        "${pager.currentPage + 1} / ${media.items.size}",
                        Modifier.semantics { contentDescription = "${pager.currentPage + 1} of ${media.items.size}" },
                    )
                },
                actions = { if (current != null) MediaActionButtons(actions, current, media.items) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = scrim, titleContentColor = Color.White, actionIconContentColor = Color.White,
                ),
            )
        }
        val post = media.post
        var captionHeight by remember { mutableIntStateOf(0) }
        if (post != null) AnimatedVisibility(chrome, bars.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            MediaCaption(post, Modifier.onSizeChanged { captionHeight = it.height }.fillMaxWidth().background(scrim).navigationBarsPadding())
        }
        // Above the caption, which stays where it is, or at the bottom once the bars are away.
        val above = if (post != null && chrome) with(LocalDensity.current) { captionHeight.toDp() } + 8.dp else 16.dp
        MediaSnackbar(actions, Modifier.align(Alignment.BottomCenter).then(if (post != null && chrome) Modifier else Modifier.navigationBarsPadding())
            .padding(bottom = above))
    }
}

/** What the viewer says about saving, such as where it went, with a button to look at it. */
@Composable
private fun MediaSnackbar(actions: MediaActions, modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    val context = LocalContext.current
    val snack = actions.snack
    LaunchedEffect(snack) {
        if (snack == null) return@LaunchedEffect
        // A newer message takes the place of the one on show.
        host.currentSnackbarData?.dismiss()
        val canView = snack.intent != null && snack.intent.resolveActivity(context.packageManager) != null
        val result = host.showSnackbar(
            snack.text,
            actionLabel = if (canView) "View" else null,
            duration = if (canView) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        actions.snackShown(snack)
        if (result == SnackbarResult.ActionPerformed) runCatching { context.startActivity(snack.intent) }
    }
    // Closing the viewer drops what it had still to say.
    DisposableEffect(Unit) { onDispose { actions.clearSnack() } }
    SnackbarHost(host, modifier.padding(horizontal = 8.dp))
}

/**
 * The message the pictures came with, like in the conversation: who sent it, with their picture, and when, what
 * they wrote, a few lines of it or all once tapped, and the reactions and replies it has.
 */
@Composable
private fun MediaCaption(post: Post, modifier: Modifier) {
    val emojis = LocalEmojis.current
    val text = remember(post.message, emojis) { emojis.replaceCodes(plainText(post.message)).trim() }
    var expanded by remember(post.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val sent = remember(post.created) {
        DateUtils.formatDateTime(context, post.created, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    }
    val dim = Color.White.copy(alpha = 0.7f)
    Row(
        modifier.then(if (text.isEmpty()) Modifier else Modifier.clickable(
            onClickLabel = if (expanded) "Show less" else "Show all",
        ) { expanded = !expanded }).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(post.author, post.authorId, 40.dp, picture = !post.webhook)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(post.author, Modifier.weight(1f, fill = false), color = Color.White,
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sent, color = dim, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            if (text.isNotEmpty()) Text(
                text,
                Modifier.then(if (expanded) Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()) else Modifier),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            val reactions = remember(post.reactions) { post.reactions.groupingBy { it.emoji }.eachCount().toList() }
            if (reactions.isNotEmpty() || post.replies > 0) Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                reactions.take(6).forEach { (emoji, count) ->
                    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = ":$emoji:, $count" },
                        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        EmojiGlyph(emoji, 16.dp)
                        Text(count.toString(), color = dim, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (reactions.size > 6) Text("+${reactions.size - 6}", color = dim, style = MaterialTheme.typography.labelMedium)
                if (post.replies > 0) Text(if (post.replies == 1) "1 reply" else "${post.replies} replies",
                    color = dim, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** How far a picture must be dragged, as a share of the screen's height, or how fast thrown, to close the viewer. */
private const val DISMISS_DISTANCE = 0.15f
private val DISMISS_VELOCITY = 1_000.dp

private const val DOUBLE_TAP_ZOOM = 2.5f

@Composable
private fun ZoomableImage(chat: ChatController, file: Viewable, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    var scale by remember(file.id) { mutableFloatStateOf(1f) }
    var translation by remember(file.id) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        translation = if (scale > 1f) translation + pan else Offset.Zero
        onZoom(scale > 1f)
    }
    val scope = rememberCoroutineScope()
    // A double tap zooms in on where it lands, keeping that spot under the finger, or back out.
    val doubleTap = { at: Offset, size: IntSize ->
        val fromScale = scale
        val fromTranslation = translation
        val toScale = if (scale > 1f) 1f else DOUBLE_TAP_ZOOM
        val center = Offset(size.width / 2f, size.height / 2f)
        val toTranslation = if (toScale > 1f) (at - center) * (1f - toScale) else Offset.Zero
        onZoom(toScale > 1f)
        scope.launch {
            animate(0f, 1f) { progress, _ ->
                scale = fromScale + (toScale - fromScale) * progress
                translation = fromTranslation + (toTranslation - fromTranslation) * progress
            }
        }
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(file.id) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { doubleTap(it, size) }) }
        .transformable(transform, canPan = { scale > 1f })) {
        MediaImage(
            chat, file, preview = false,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                val dx = size.width * (scale - 1f) / 2f
                val dy = size.height * (scale - 1f) / 2f
                translationX = translation.x.coerceIn(-dx, dx)
                translationY = translation.y.coerceIn(-dy, dy)
            },
        )
    }
}

/**
 * A picture cropped to fill the [modifier]'s box as a [preview], or all of it, animated if it is a GIF. While it
 * loads, a smaller version stands in for it: the server's thumbnail for a preview, the preview for the whole picture.
 */
@Composable
private fun MediaImage(chat: ChatController, item: Viewable, preview: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val key = "${item.id}:$preview"
    var attempt by remember(key) { mutableIntStateOf(0) }
    var bitmap by remember(key) { mutableStateOf(chat.images.get(key)?.let { Result.success(it) }) }
    // Only the viewer animates: moving pictures all over the conversation would be busy, and costly.
    var animation by remember(key) { mutableStateOf<Drawable?>(null) }
    var placeholder by remember(key) { mutableStateOf(chat.images.get("${item.id}:${if (preview) "thumbnail" else "true"}")) }
    LaunchedEffect(key, attempt) {
        chat.images.get(key)?.takeIf { preview || !item.mayAnimate }?.let {
            bitmap = Result.success(it)
            return@LaunchedEffect
        }
        bitmap = null
        // Alongside the preview, so that it doesn't hold it up.
        val thumbnail = if (preview && placeholder == null && item is FileInfo && item.hasPreview) launch {
            io { decodeBitmap(fetchBytes(chat, context, item, preview = true, thumbnail = true), 640) }.onSuccess {
                chat.images.put("${item.id}:thumbnail", it)
                placeholder = it
            }
        } else null
        val loaded = io {
            val data = try {
                fetchBytes(chat, context, item, preview)
            } catch (e: HttpError) {
                if (e.status != 404 || !(preview && item is FileInfo && item.hasPreview)) throw e
                fetchBytes(chat, context, item, preview = false) // the server has no preview of it (yet)
            }
            val moving = if (!preview && item.mayAnimate) decodeAnimation(data) else null
            moving to decodeBitmap(data, if (preview) 640 else 2_560).also { chat.images.put(key, it) }
        }
        thumbnail?.cancel()
        animation = loaded.getOrNull()?.first
        bitmap = loaded.map { it.second }.onFailure { chat.reportMediaError(it) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap?.getOrNull() ?: placeholder.takeIf { bitmap == null }
        val moving = animation
        when {
            moving != null -> AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                modifier = Modifier.fillMaxSize(),
                update = { it.setImageDrawable(moving) },
                onRelease = { it.setImageDrawable(null) },
            )
            image != null -> Image(image.asImageBitmap(), item.name, Modifier.fillMaxSize(),
                contentScale = if (preview) ContentScale.Crop else ContentScale.Fit)
            bitmap == null -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
            preview -> Text("Preview unavailable", style = MaterialTheme.typography.bodySmall)
            else -> TextButton(onClick = { attempt++ }) { Text("Couldn’t load image. Retry", color = Color.White) }
        }
        // The whole picture is still coming over the preview that stands in for it.
        if (!preview && bitmap == null && image != null) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
        }
    }
    DisposableEffect(animation) {
        val running = animation as? Animatable
        running?.start()
        onDispose { running?.stop() }
    }
}

private val Viewable.mayAnimate: Boolean
    get() = when (this) {
        is FileInfo -> mime == "image/gif" || mime == "image/webp"
        is WebImage -> animated
        is LocalImage -> animated
    }

private fun fetchBytes(
    chat: ChatController, context: Context, item: Viewable, preview: Boolean, thumbnail: Boolean = false,
): ByteArray {
    if (item is LocalImage) return readLocal(context, item.uri)
    val (url, calls) = when (item) {
        is FileInfo -> chat.api.fileUrl(chat.session, item, when {
            thumbnail -> "/thumbnail"
            preview && item.hasPreview -> "/preview"
            else -> ""
        }) to
            chat.api.mediaCalls(chat.session)
        is WebImage -> item.url to chat.api.imageCalls(chat.session)
        is LocalImage -> throw IllegalStateException()
    }
    val request = Request.Builder().url(url).build()
    return calls.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw HttpError(response.code)
        val source = response.body?.source() ?: throw IOException()
        val limit = 32L * 1024 * 1024
        val buffer = Buffer()
        while (buffer.size <= limit) {
            if (source.read(buffer, minOf(65_536L, limit + 1 - buffer.size)) == -1L) break
        }
        if (buffer.size > limit) throw FileTooLarge()
        buffer.readByteArray()
    }
}

private fun readLocal(context: Context, uri: Uri): ByteArray {
    val limit = 32L * 1024 * 1024
    val data = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(limit.toInt() + 1) } ?: throw IOException()
    if (data.size > limit) throw FileTooLarge()
    return data
}

/** The picture in [data], scaled down by powers of two until it is at most [max] pixels on its longer side. */
private fun decodeBitmap(data: ByteArray, max: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > max) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: throw IOException()
    return upright(bitmap, data)
}

/**
 * [bitmap] turned the way the camera that took it says, as photos usually are. The server's previews already are,
 * but the original files leave it to the EXIF orientation tag in [data].
 */
private fun upright(bitmap: Bitmap, data: ByteArray): Bitmap {
    val orientation = runCatching {
        ExifInterface(data.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.apply { setRotate(180f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> matrix.apply { setRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> matrix.apply { setRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}

/** An animation of the GIF or WebP in [data], or null if it is a still picture or the system can't animate it. */
internal fun decodeAnimation(data: ByteArray): Drawable? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
            var sample = 1
            while (maxOf(info.size.width, info.size.height) / sample > 1_280) sample *= 2
            decoder.setTargetSampleSize(sample)
        }
    }.getOrNull()?.takeIf { it is AnimatedImageDrawable }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(chat: ChatController, file: FileInfo) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var failed by remember(file.id) { mutableStateOf(false) }
    val player = remember(file.id) {
        val factory = OkHttpDataSource.Factory(chat.api.mediaCalls(chat.session))
        val media = MediaItem.fromUri(chat.api.fileUrl(chat.session, file))
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(media))
            prepare()
        }
    }
    DisposableEffect(player, owner) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failed = true
                val response = error.cause as? HttpDataSource.InvalidResponseCodeException
                if (response?.responseCode == 401) chat.reportMediaError(HttpError(401))
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        player.addListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { PlayerView(it).apply { this.player = player; controllerShowTimeoutMs = 0 } },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.player = null },
        )
        if (failed) TextButton(onClick = {
            failed = false
            player.prepare()
            player.play()
        }) { Text("Couldn’t play video. Retry", color = Color.White) }
    }
}
