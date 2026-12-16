package com.example.mattermost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PREVIEW_SIZE = 64

/**
 * What an attachment looks like in the composer: a small picture for an image, which a tap shows large, else its
 * name, which a tap removes along with the file.
 */
@Composable
internal fun DraftFile(file: Attachment, enabled: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val image = file.mime.startsWith("image/")
    // Whether the picture has been tried, and the picture. Until it has, an image keeps the space of its picture.
    val preview by produceState<Pair<Boolean, ImageBitmap?>>(!image to null, file.uri) {
        if (image) value = true to withContext(Dispatchers.IO) { previewOf(context, file.uri, PREVIEW_SIZE * 3)?.asImageBitmap() }
    }
    val (tried, picture) = preview
    if (tried && picture == null) {
        InputChip(
            selected = false,
            onClick = onRemove,
            enabled = enabled,
            label = { Text(file.name, Modifier.widthIn(max = 200.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(AppIcons.File, null, Modifier.size(18.dp)) },
            trailingIcon = { Icon(Icons.Filled.Close, "Remove ${file.name}", Modifier.size(18.dp)) },
        )
        return
    }
    Box(
        Modifier.size(PREVIEW_SIZE.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.inset)
            .clickable(enabled = picture != null, onClickLabel = "Show ${file.name}", onClick = onOpen),
    ) {
        if (picture != null) Image(picture, file.name, Modifier.size(PREVIEW_SIZE.dp), contentScale = ContentScale.Crop)
        // Compose widens a small target to 48dp, which would reach the middle of the tile, where a tap shows it.
        val configuration = LocalViewConfiguration.current
        val exact = remember(configuration) {
            object : ViewConfiguration by configuration {
                override val minimumTouchTargetSize get() = DpSize.Zero
            }
        }
        CompositionLocalProvider(LocalViewConfiguration provides exact) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(enabled = enabled, onClick = onRemove)
                    .semantics { contentDescription = "Remove ${file.name}" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, null, Modifier.size(16.dp), tint = Color.White) }
        }
    }
}

/** The picture at [uri], scaled down to cover about [px] pixels on its longer side, upright; null if it can't be read. */
private fun previewOf(context: Context, uri: Uri, px: Int): Bitmap? = runCatching {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val longer = maxOf(info.size.width, info.size.height)
            if (longer > px) decoder.setTargetSampleSize(longer / px)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}.getOrNull()
