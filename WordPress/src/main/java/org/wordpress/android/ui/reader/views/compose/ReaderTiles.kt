package org.wordpress.android.ui.reader.views.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.wordpress.android.ui.reader.accent.ReaderImageAccentSampler
import org.wordpress.android.ui.reader.views.compose.postcard.ReaderCardImageKeys

/** The corner of the Reader's post tiles, in the gallery and the Tags feed */
internal val ReaderTileCorner = 14.dp

/** Darkens the lower part of a tile's image, so the white text over it stays readable */
internal val ReaderTileScrim = Brush.verticalGradient(
    0.35f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.85f)
)

/** A post's tile color: its image's sampled accent, or one picked from the post while there isn't one */
internal fun readerTileAccent(blogId: Long, postId: Long, sampled: Int?) =
    Color(sampled ?: ReaderImageAccentSampler.fallbackAccent(blogId, postId))

/**
 * A tile's image. [sourceUrl] is the featured image it's a copy of, which the post's hero then shows while its own
 * copy loads.
 */
@Composable
internal fun ReaderTileImage(url: String?, modifier: Modifier, sourceUrl: String? = null) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        onSuccess = { state ->
            ReaderCardImageKeys.put(sourceUrl, state.result.memoryCacheKey)
        },
    )
}
