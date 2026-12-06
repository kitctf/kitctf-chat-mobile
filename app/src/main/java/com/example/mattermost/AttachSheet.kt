package com.example.mattermost

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateUtils
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A photo or video on the device. */
internal data class DeviceMedia(val id: Long, val uri: Uri, val video: Boolean, val duration: Long)

/** How much of the device's photos and videos the app may see. */
private enum class MediaAccess { All, Some, None }

private val mediaPermissions = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun mediaAccess(context: Context): MediaAccess {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_IMAGES) -> MediaAccess.All
        Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.All
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.Some
        else -> MediaAccess.None
    }
}

/** The newest photos and videos the app may see, newest first. */
private fun recentMedia(context: Context, limit: Int = 300): List<DeviceMedia> {
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        "duration",
    )
    val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN " +
        "(${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"
    val result = mutableListOf<DeviceMedia>()
    context.contentResolver.query(
        MediaStore.Files.getContentUri("external"), projection, selection, null,
        "${MediaStore.Files.FileColumns.DATE_ADDED} DESC",
    )?.use { cursor ->
        while (result.size < limit && cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val video = cursor.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            result += DeviceMedia(id, ContentUris.withAppendedId(base, id), video, if (cursor.isNull(2)) 0 else cursor.getLong(2))
        }
    }
    return result
}

@Suppress("DEPRECATION")
private fun thumbnail(context: Context, media: DeviceMedia, px: Int): Bitmap? = runCatching {
    val resolver = context.contentResolver
    when {
        Build.VERSION.SDK_INT >= 29 -> resolver.loadThumbnail(media.uri, Size(px, px), null)
        media.video -> MediaStore.Video.Thumbnails.getThumbnail(resolver, media.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
        else -> MediaStore.Images.Thumbnails.getThumbnail(resolver, media.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
    }
}.getOrNull()

/**
 * Picks what to attach, like in messengers: the newest photos and videos to tap and attach right away, and buttons
 * for the system's photo picker, the camera and files. [limit] is how many more files the message can take.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachSheet(
    limit: Int,
    onDismiss: () -> Unit,
    onAttach: (List<Uri>) -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onFiles: () -> Unit,
) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(mediaAccess(context)) }
    var asked by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf<List<DeviceMedia>?>(null) }
    val selected = remember { mutableStateListOf<DeviceMedia>() }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        access = mediaAccess(context)
    }
    // Access can change in the system's settings while the sheet is open.
    LifecycleResumeEffect(Unit) {
        access = mediaAccess(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(access) {
        media = if (access == MediaAccess.None) emptyList()
        else withContext(Dispatchers.IO) { runCatching { recentMedia(context) }.getOrDefault(emptyList()) }
        selected.retainAll(media.orEmpty().toSet())
    }

    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.7f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().height(height).navigationBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    access == MediaAccess.None -> AccessPrompt(asked, request = { permissions.launch(mediaPermissions) })
                    media == null -> {}
                    else -> MediaGrid(
                        media.orEmpty(),
                        selected,
                        chooseMore = if (access == MediaAccess.Some) {
                            { permissions.launch(mediaPermissions) }
                        } else null,
                        toggle = { item ->
                            if (!selected.remove(item) && selected.size < limit) selected += item
                        },
                    )
                }
            }
            if (selected.isEmpty()) Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                AttachAction(AppIcons.Gallery, "Gallery", MaterialTheme.colorScheme.tertiaryContainer, onGallery)
                AttachAction(AppIcons.Camera, "Camera", MaterialTheme.colorScheme.secondaryContainer, onCamera)
                AttachAction(AppIcons.File, "File", MaterialTheme.colorScheme.primaryContainer, onFiles)
            } else Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected.size >= limit) Text(
                    "A message takes up to five files.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { selected.clear() }) { Text("Clear") }
                Button(onClick = { onAttach(selected.map { it.uri }) }) {
                    Text(if (selected.size == 1) "Attach 1 file" else "Attach ${selected.size} files")
                }
            }
        }
    }
}

@Composable
private fun AccessPrompt(asked: Boolean, request: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(AppIcons.Gallery, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Your recent photos and videos can show up here, so you can attach them with a tap.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        // Once Android stops asking, only its settings can grant access.
        if (!asked) FilledTonalButton(onClick = request) { Text("Show recent photos") }
        else FilledTonalButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }) { Text("Open settings") }
    }
}

@Composable
private fun MediaGrid(
    media: List<DeviceMedia>,
    selected: List<DeviceMedia>,
    chooseMore: (() -> Unit)?,
    toggle: (DeviceMedia) -> Unit,
) {
    val context = LocalContext.current
    val tilePx = LocalWindowInfo.current.containerSize.width / 3
    val cache = remember {
        object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
        }
    }
    if (media.isEmpty() && chooseMore == null) {
        Text("No photos or videos yet.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (chooseMore != null) item(key = "more") {
            Box(
                Modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(onClick = chooseMore),
                contentAlignment = Alignment.Center,
            ) {
                Text("Choose more photos", Modifier.padding(8.dp), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(media, key = { it.id }) { item ->
            var image by remember(item.id) { mutableStateOf(cache.get(item.id)) }
            LaunchedEffect(item.id) {
                if (image == null) image = withContext(Dispatchers.IO) { thumbnail(context, item, tilePx) }
                    ?.also { cache.put(item.id, it) }
            }
            val number = selected.indexOf(item) + 1
            val kind = if (item.video) "Video" else "Photo"
            Box(
                Modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable { toggle(item) }
                    .semantics {
                        contentDescription = if (item.video) "$kind, ${DateUtils.formatElapsedTime(item.duration / 1000)}" else kind
                        this.selected = number > 0
                        role = Role.Checkbox
                    },
            ) {
                image?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                if (item.video) Row(
                    Modifier.align(Alignment.BottomStart).padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(AppIcons.Play, null, Modifier.size(14.dp), tint = Color.White)
                    Text(DateUtils.formatElapsedTime(item.duration / 1000), color = Color.White, fontSize = 11.sp)
                }
                if (number > 0) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)))
                // Where selecting it would go, numbered in the order they'll be attached.
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                        .background(if (number > 0) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.2f), CircleShape)
                        .border(BorderStroke(1.5.dp, Color.White), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (number > 0) Text(number.toString(), color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AttachAction(icon: Painter, label: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(56.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.contentColorFor(color))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}
