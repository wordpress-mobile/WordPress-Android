package org.wordpress.android.ui.reader.views.compose.postcard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.ColorInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.createBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
import coil.transform.Transformation
import org.wordpress.android.R
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.reader.ReaderActivityLauncher
import org.wordpress.android.ui.reader.ReaderActivityLauncher.PhotoViewerOption
import org.wordpress.android.ui.reader.ReaderConstants.THUMBNAIL_STRIP_IMG_COUNT
import org.wordpress.android.ui.reader.accent.readerImageMeta
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState.GalleryThumbnailStripData
import org.wordpress.android.util.DisplayUtils
import org.wordpress.android.util.PhotonUtils
import java.util.EnumSet

private const val FEATURED_IMAGE_ASPECT_RATIO = 16f / 9f

// the tallest and widest a featured image's own shape may make the card's image, from 4:5 to 16:9
private const val MIN_FEATURED_IMAGE_RATIO = 4f / 5f
private const val MAX_FEATURED_IMAGE_RATIO = 16f / 9f

/**
 * The featured image or, for gallery posts, the thumbnail strip.
 */
@Composable
fun ReaderPostCardMedia(uiState: ReaderPostUiState) {
    if (uiState.featuredImageVisibility) {
        FeaturedImage(uiState)
    }
    uiState.thumbnailStripSection?.let { ThumbnailStrip(it) }
}

@Composable
private fun FeaturedImage(uiState: ReaderPostUiState) {
    val meta = readerImageMeta(uiState.featuredImageSourceUrl)
    // the image's own shape, but only if it was known when the card first showed, so the card never changes
    // height while it's on screen
    val ratio = remember(uiState.postId, uiState.blogId) {
        meta?.ratio?.coerceIn(MIN_FEATURED_IMAGE_RATIO, MAX_FEATURED_IMAGE_RATIO)
    }
    val accent = meta?.accent?.let { Color(it) }
    val backgroundColor = accent ?: colorResource(R.color.reader_featured_image_background)
    // transparent, so the box's background shows around a portrait image and an accent arriving late doesn't
    // change the request, which would decode the image again
    val transformation = remember { PortraitAwareCropTransformation(Color.Transparent.toArgb()) }

    Box(
        modifier = Modifier
            .padding(top = Margin.Medium.value)
            .fillMaxWidth()
            .aspectRatio(ratio ?: FEATURED_IMAGE_ASPECT_RATIO)
            .clip(RoundedCornerShape(dimensionResource(R.dimen.reader_featured_image_corner_radius_new)))
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .apply {
                    if (ratio != null) {
                        // uncropped, so the box's own shape decides the crop
                        data(uiState.featuredImageUncroppedUrl)
                    } else {
                        data(uiState.featuredImageUrl)
                        transformations(transformation)
                    }
                    // the accent stands in while the image loads, rather than a gray box
                    if (accent == null) {
                        placeholder(R.drawable.bg_rectangle_placeholder_radius_4dp)
                        error(R.drawable.bg_rectangle_placeholder_radius_4dp)
                    }
                }
                .fallback(R.color.placeholder)
                .crossfade(true)
                .build(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onSuccess = {
                // only the uncropped image, which the hero crops as it does its own; the cropped one, padded at
                // the sides when it's portrait, would show framed differently and then jump
                if (ratio != null) ReaderCardImageKeys.put(uiState.featuredImageSourceUrl, it.result.memoryCacheKey)
            },
        )
    }
}

/**
 * A row of gallery thumbnails; tapping one opens it in the photo viewer. Only shown when the post has
 * at least [THUMBNAIL_STRIP_IMG_COUNT] suitable images.
 */
@Composable
private fun ThumbnailStrip(data: GalleryThumbnailStripData) {
    if (data.images.size < THUMBNAIL_STRIP_IMG_COUNT) return
    val context = LocalContext.current
    val resources = LocalResources.current
    val height = dimensionResource(R.dimen.reader_thumbnail_strip_image_height)
    val (widthPx, heightPx) = remember(resources) {
        val margins = resources.getDimensionPixelSize(R.dimen.reader_card_content_padding) * 2
        val width = (DisplayUtils.getWindowPixelWidth(context) - margins) / THUMBNAIL_STRIP_IMG_COUNT
        width to resources.getDimensionPixelSize(R.dimen.reader_thumbnail_strip_image_height)
    }
    val photoViewerOptions = remember(data.isPrivate) {
        EnumSet.of(PhotoViewerOption.IS_GALLERY_IMAGE).apply {
            if (data.isPrivate) add(PhotoViewerOption.IS_PRIVATE_IMAGE)
        }
    }

    Row(
        modifier = Modifier
            .padding(top = Margin.Medium.value)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Margin.ExtraSmall.value),
    ) {
        data.images.take(THUMBNAIL_STRIP_IMG_COUNT).forEach { imageUrl ->
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(PhotonUtils.getPhotonImageUrl(imageUrl, widthPx, heightPx))
                    .placeholder(R.color.placeholder)
                    .error(R.color.placeholder)
                    .build(),
                contentDescription = stringResource(R.string.reader_gallery_images_desc),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .weight(1f)
                    .height(height)
                    .clickable {
                        ReaderActivityLauncher.showReaderPhotoViewer(
                            context, imageUrl, data.content, null, photoViewerOptions, 0, 0
                        )
                    },
            )
        }
    }
}

/**
 * Center-crops landscape and square images, and fits portrait ones to the height, centred on
 * [backgroundColor]. Drawing into a bitmap of the target size keeps portrait images as cheap to cache as
 * landscape ones.
 */
private class PortraitAwareCropTransformation(@ColorInt private val backgroundColor: Int) : Transformation {
    override val cacheKey = "${PortraitAwareCropTransformation::class.java.name}-$backgroundColor"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = (size.width as? Dimension.Pixels)?.px
        val height = (size.height as? Dimension.Pixels)?.px
        return if (width != null && height != null) draw(input, width, height) else input
    }

    private fun draw(input: Bitmap, width: Int, height: Int): Bitmap {
        val output = createBitmap(width, height, input.config ?: Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scale = if (input.height > input.width) {
            canvas.drawColor(backgroundColor)
            height.toFloat() / input.height
        } else {
            maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
        }
        val left = (width - input.width * scale) / 2f
        val top = (height - input.height * scale) / 2f
        val destination = RectF(left, top, left + input.width * scale, top + input.height * scale)
        canvas.drawBitmap(input, null, destination, Paint(Paint.FILTER_BITMAP_FLAG))
        return output
    }
}
