package org.wordpress.android.ui.notifications.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.wordpress.android.util.image.ImagePlaceholderManager
import org.wordpress.android.util.image.ImageType
import kotlin.math.roundToInt

private val avatarPlaceholders = ImagePlaceholderManager()

/**
 * An avatar in a notification row or block, showing the avatar placeholder while it loads or if it fails.
 *
 * @param rewriteUrl sizes the URL for the avatar's pixel size
 */
@Composable
internal fun NoteAvatar(
    url: String,
    size: Dp,
    rewriteUrl: (url: String, sizePx: Int) -> String,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    hasBorder: Boolean = false,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { size.toPx() }.roundToInt()
    val request = remember(url, sizePx) {
        ImageRequest.Builder(context)
            .data(rewriteUrl(url, sizePx))
            .apply {
                avatarPlaceholders.getPlaceholderResource(ImageType.AVATAR_WITH_BACKGROUND)?.let { placeholder(it) }
                avatarPlaceholders.getErrorResource(ImageType.AVATAR_WITH_BACKGROUND)?.let {
                    error(it)
                    fallback(it)
                }
            }
            .build()
    }
    val borderModifier = if (hasBorder) {
        Modifier
            .background(MaterialTheme.colorScheme.surface, shape)
            .padding(1.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    } else {
        Modifier
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .then(borderModifier)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    )
}

/**
 * A note-type glyph from the Noticons font.
 *
 * @param isMirrored true for a right-to-left UI, since the glyphs point right
 */
@Composable
internal fun NoticonGlyph(
    noticon: String,
    modifier: Modifier = Modifier,
    isMirrored: Boolean = LocalLayoutDirection.current == LayoutDirection.Rtl,
) {
    val context = LocalContext.current
    val fontFamily = remember { FontFamily(Font("fonts/Noticons.ttf", context.assets)) }
    Text(
        text = noticon,
        fontFamily = fontFamily,
        fontSize = 18.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clearAndSetSemantics { }
            .graphicsLayer { scaleX = if (isMirrored) -1f else 1f }
    )
}
