package com.example.mattermost

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import java.io.File
import kotlinx.coroutines.launch
import okhttp3.Request
import okio.Buffer

@Composable
internal fun AttachmentTile(chat: ChatController, file: FileInfo, onOpen: () -> Unit) {
    if (file.isImage || file.isVideo && file.hasPreview) {
        // A cropped preview like chat apps show; the viewer shows all of it.
        Box(
            Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClickLabel = if (file.isVideo) "Play video" else "View image", onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            AttachmentImage(chat, file, preview = true, modifier = Modifier.fillMaxSize())
            if (file.isVideo) Box(
                Modifier.size(52.dp).background(Color.Black.copy(alpha = .55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(32.dp), tint = Color.White) }
        }
        return
    }
    if (file.isVideo) {
        FileRow(file, rememberVectorPainter(Icons.Filled.PlayArrow), "Video", Modifier.clickable(onClickLabel = "Play video", onClick = onOpen))
        return
    }
    SaveAttachment(chat, file)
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
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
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

@Composable
private fun SaveAttachment(chat: ChatController, file: FileInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember(file.id) { mutableStateOf<String?>(null) }
    var saving by remember(file.id) { mutableStateOf(false) }
    val type = file.mime.ifBlank { "application/octet-stream" }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
        if (uri != null) {
            saving = true
            status = null
            scope.launch {
                io { saveAttachment(chat, context, file, uri) }
                    .onSuccess { status = "Saved" }
                    .onFailure {
                        chat.reportMediaError(it)
                        status = "Couldn’t save this file"
                    }
                saving = false
            }
        }
    }
    val size = Formatter.formatShortFileSize(context, file.size)
    FileRow(
        file,
        AppIcons.File,
        listOfNotNull(size, status).joinToString(" · "),
        Modifier.clickable(enabled = !saving, onClickLabel = "Save file") { launcher.launch(file.name) },
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(AppIcons.Download, "Save file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun saveAttachment(chat: ChatController, context: Context, file: FileInfo, destination: Uri) {
    val request = Request.Builder().url(chat.api.fileUrl(chat.session, file)).build()
    val staging = File.createTempFile("attachment-", ".part", context.cacheDir)
    try {
        chat.api.mediaCalls(chat.session).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpError(response.code)
            val body = response.body ?: throw IOException()
            staging.outputStream().use { output -> body.byteStream().copyTo(output) }
        }
        val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException()
        output.use { stream -> staging.inputStream().use { it.copyTo(stream) } }
    } finally {
        staging.delete()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaViewer(chat: ChatController, media: ChatMedia) {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val lightStatus = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = false
        onDispose {
            if (lightStatus != null) bars.isAppearanceLightStatusBars = lightStatus
        }
    }
    val pager = rememberPagerState(initialPage = media.index) { media.files.size }
    val file = media.files[pager.currentPage]
    var zoomed by remember(pager.currentPage) { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = chat::back) { Text("Back", color = Color.White) } },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (media.files.size > 1) Text(
                            "${pager.currentPage + 1} of ${media.files.size}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black, titleContentColor = Color.White),
            )
        },
    ) { padding ->
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize().padding(padding),
            key = { media.files[it].id },
        ) { index ->
            val item = media.files[index]
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                if (item.isVideo) {
                    if (pager.settledPage == index) VideoPlayer(chat, item)
                } else {
                    ZoomableImage(chat, item) { if (index == pager.currentPage) zoomed = it }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(chat: ChatController, file: FileInfo, onZoom: (Boolean) -> Unit) {
    var scale by remember(file.id) { mutableFloatStateOf(1f) }
    var translation by remember(file.id) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        translation = if (scale > 1f) translation + pan else Offset.Zero
        onZoom(scale > 1f)
    }
    Box(Modifier.fillMaxSize().transformable(transform, canPan = { scale > 1f })) {
        AttachmentImage(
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

@Composable
private fun AttachmentImage(chat: ChatController, file: FileInfo, preview: Boolean, modifier: Modifier) {
    val key = "${file.id}:$preview"
    var attempt by remember(key) { mutableIntStateOf(0) }
    var bitmap by remember(key) { mutableStateOf(chat.images.get(key)?.let { Result.success(it) }) }
    LaunchedEffect(key, attempt) {
        chat.images.get(key)?.let {
            bitmap = Result.success(it)
            return@LaunchedEffect
        }
        bitmap = null
        bitmap = io {
            val suffix = if (preview && file.hasPreview) "/preview" else ""
            val loaded = try {
                fetchImage(chat, file, suffix, preview)
            } catch (e: HttpError) {
                if (e.status != 404 || suffix.isEmpty()) throw e
                fetchImage(chat, file, "", preview)
            }
            chat.images.put(key, loaded)
            loaded
        }.onFailure { chat.reportMediaError(it) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap?.getOrNull()
        when {
            image != null -> Image(image.asImageBitmap(), file.name, Modifier.fillMaxSize(),
                contentScale = if (preview) ContentScale.Crop else ContentScale.Fit)
            bitmap == null -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
            preview -> Text("Preview unavailable", style = MaterialTheme.typography.bodySmall)
            else -> TextButton(onClick = { attempt++ }) { Text("Couldn’t load image. Retry", color = Color.White) }
        }
    }
}

private fun fetchImage(chat: ChatController, file: FileInfo, suffix: String, preview: Boolean): Bitmap {
    val request = Request.Builder().url(chat.api.fileUrl(chat.session, file, suffix)).build()
    val data = chat.api.mediaCalls(chat.session).newCall(request).execute().use { response ->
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
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    val max = if (preview) 640 else 2_560
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > max) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: throw IOException()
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
