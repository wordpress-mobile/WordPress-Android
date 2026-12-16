package org.wordpress.android.ui.notifications.detail

import android.media.MediaPlayer
import android.net.Uri
import android.text.Spannable
import android.view.View
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.airbnb.lottie.LottieAnimationView
import org.wordpress.android.R
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.tools.FormattableRangeType
import org.wordpress.android.ui.notifications.blocks.NoteBlockClickableSpan
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.WPAvatarUtils
import org.wordpress.android.widgets.TypefaceCache
import kotlin.math.roundToInt

/** Where the detail's taps go; each mirrors a handler the old note blocks called */
class NoteBlockActions(
    /** A link in a block's text, or a footer or button standing in for one */
    val onSpanClick: (NoteBlockClickableSpan) -> Unit,
    /** The header row, which opens what the note is about */
    val onHeaderClick: () -> Unit,
    /** A comment's text, which opens the post's comments */
    val onCommentClick: () -> Unit,
    val onSitePreview: (siteId: Long, siteUrl: String) -> Unit,
    val onGravatarClick: (GravatarTarget) -> Unit,
)

/**
 * A note's blocks in one column.
 *
 * @param isScrollable false when the legacy comment detail hosts this inside its own scroll view, where a
 * scrollable column would be measured with an unbounded height
 * @param footerView the legacy comment detail's moderation buttons, drawn after the blocks
 */
@Composable
fun NoteDetailBlocks(
    content: NoteDetailContent,
    isScrollable: Boolean,
    footerView: View?,
    actions: NoteBlockActions,
) {
    if (!isScrollable) {
        Column(modifier = Modifier.fillMaxWidth()) {
            NoteBlocksColumnContent(content, footerView, actions)
        }
        return
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (content.isViewMilestone) {
            Confetti()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight),
            // badges (achievements) sit in the middle of the screen
            verticalArrangement = if (content.isBadge) Arrangement.Center else Arrangement.Top
        ) {
            NoteBlocksColumnContent(content, footerView, actions)
        }
    }
}

@Composable
private fun NoteBlocksColumnContent(content: NoteDetailContent, footerView: View?, actions: NoteBlockActions) {
    content.blocks.forEach { block ->
        when (block) {
            is NoteBlockUiModel.Header -> HeaderBlock(block, actions)
            is NoteBlockUiModel.User -> UserBlock(block, actions)
            is NoteBlockUiModel.CommentUser -> CommentUserBlock(block, actions)
            is NoteBlockUiModel.Basic -> BasicBlock(block, actions)
            is NoteBlockUiModel.Footer -> FooterBlock(block, actions)
        }
    }
    if (footerView != null) {
        AndroidView(
            factory = {
                // a recreated composition gets the same view back, still attached to the old one
                (footerView.parent as? ViewGroup)?.removeView(footerView)
                footerView
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun HeaderBlock(block: NoteBlockUiModel.Header, actions: NoteBlockActions) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = actions.onHeaderClick)
                .padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 8.dp)
        ) {
            val name = block.name.toString()
            Avatar(
                url = block.avatarUrl,
                size = SMALL_AVATAR_SIZE,
                shape = if (block.isSiteIcon) RoundedCornerShape(2.dp) else CircleShape,
                contentDescription = block.gravatarTarget?.let { stringResource(R.string.profile_picture, name) },
                onClick = block.gravatarTarget?.let { target -> { actions.onGravatarClick(target) } }
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = block.snippet,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (block.isComment) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        } else {
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun UserBlock(block: NoteBlockUiModel.User, actions: NoteBlockActions) {
    val target = block.gravatarTarget
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (target != null) Modifier.clickable { actions.onGravatarClick(target) } else Modifier)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Avatar(url = block.avatarUrl.orEmpty(), size = USER_AVATAR_SIZE, shape = CircleShape)
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = block.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                block.link?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                block.tagline?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        HorizontalDivider()
    }
}

@Composable
private fun CommentUserBlock(block: NoteBlockUiModel.CommentUser, actions: NoteBlockActions) {
    val context = LocalContext.current
    // a moderated comment fades back in with its new colours
    val alpha = remember { Animatable(1f) }
    var shownStatus by remember { mutableStateOf(block.status) }
    LaunchedEffect(block.status) {
        if (block.status != shownStatus) {
            shownStatus = block.status
            alpha.snapTo(FADE_START_ALPHA)
            alpha.animateTo(1f)
        }
    }
    val isPending = block.status == CommentStatus.UNAPPROVED
    val barColor = when {
        isPending -> colorResource(R.color.yellow_20)
        block.isReply -> MaterialTheme.colorScheme.outlineVariant
        else -> null
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha.value)
            .then(if (barColor != null) Modifier.commentBar(barColor, isRtl) else Modifier)
            .padding(start = if (block.isReply) 32.dp else 16.dp, top = 6.dp, end = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(
                url = block.avatarUrl.orEmpty(),
                size = SMALL_AVATAR_SIZE,
                shape = CircleShape,
                contentDescription = block.gravatarTarget?.let { stringResource(R.string.profile_picture, block.name) },
                onClick = block.gravatarTarget?.let { target -> { actions.onGravatarClick(target) } }
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = block.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row {
                    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                    val ago = remember(block.timestamp) {
                        DateTimeUtils.timeSpanFromTimestamp(block.timestamp, context)
                    }
                    Text(
                        text = ago,
                        style = MaterialTheme.typography.bodyLarge,
                        color = secondary,
                        maxLines = 1
                    )
                    block.siteLabel?.let { site ->
                        Text(
                            text = stringResource(R.string.bullet),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            color = secondary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Text(
                            text = site,
                            style = MaterialTheme.typography.bodyLarge,
                            color = secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { actions.onSitePreview(block.siteId, block.siteUrl) }
                        )
                    }
                }
            }
        }
        Text(
            text = rememberNoteText(block.comment, isFooter = false, onSpanClick = actions.onSpanClick),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clickable(onClick = actions.onCommentClick)
                .padding(bottom = 8.dp)
        )
        if (barColor == null) {
            HorizontalDivider()
        }
    }
}

/** The 6dp bar down the comment's leading edge, with a 1dp line under it, marking a reply or a pending comment */
private fun Modifier.commentBar(color: Color, isRtl: Boolean) = drawBehind {
    val barWidth = COMMENT_BAR_WIDTH.toPx()
    val x = if (isRtl) size.width - barWidth else 0f
    drawRect(color, topLeft = Offset(x, 0f), size = Size(barWidth, size.height))
    drawRect(color, topLeft = Offset(0f, size.height - 1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
}

@Composable
private fun BasicBlock(block: NoteBlockUiModel.Basic, actions: NoteBlockActions) {
    Column(modifier = Modifier.fillMaxWidth()) {
        block.imageUrl?.let { NoteImage(it, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        block.videoUrl?.let { NoteVideo(it) }
        Column(
            horizontalAlignment = if (block.isBadge) Alignment.CenterHorizontally else Alignment.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            when {
                block.isPingback -> TextButton(
                    onClick = { actions.onSitePreview(0, block.siteUrl) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(block.text.toString())
                }
                block.buttonRange != null -> Button(onClick = {
                    actions.onSpanClick(NoteBlockClickableSpan(block.buttonRange, true, false))
                }) {
                    Text(block.text.toString())
                }
                block.text.isNotEmpty() -> {
                    val isHeadline = block.isBadge && block.isViewMilestone
                    val badgeTopPadding = if (isHeadline) 40.dp else 8.dp
                    Text(
                        text = rememberNoteText(block.text, isFooter = false, onSpanClick = actions.onSpanClick),
                        style = if (isHeadline) {
                            MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 34.sp)
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                        textAlign = if (block.isBadge) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.padding(top = if (block.isBadge) badgeTopPadding else 0.dp)
                    )
                }
            }
        }
        if (block.isPingback) {
            HorizontalDivider()
        }
    }
}

@Composable
private fun NoteImage(url: String, modifier: Modifier = Modifier) {
    var hasFailed by remember(url) { mutableStateOf(false) }
    if (hasFailed) return
    AsyncImage(
        model = url,
        contentDescription = null,
        onError = { hasFailed = true },
        modifier = modifier
            .padding(top = 12.dp)
            .size(IMAGE_SIZE)
    )
}

@Composable
private fun NoteVideo(url: String) {
    AndroidView(
        factory = { context ->
            VideoView(context).apply {
                val controller = MediaController(context)
                controller.setMediaPlayer(this)
                setMediaController(controller)
                // show the controls once the video can play
                setOnPreparedListener { _: MediaPlayer -> controller.show(0) }
                setVideoURI(Uri.parse(url))
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(VIDEO_HEIGHT)
    )
}

@Composable
private fun FooterBlock(block: NoteBlockUiModel.Footer, actions: NoteBlockActions) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    block.range?.let { range ->
                        val span = NoteBlockClickableSpan(range, false, true).apply { setCustomType(block.noteType) }
                        actions.onSpanClick(span)
                    }
                }
                .padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 8.dp)
        ) {
            block.noticon?.let { noticon ->
                Text(
                    text = noticon,
                    fontFamily = rememberNoticonFont(),
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        // the glyphs point right, so they're mirrored for right-to-left text
                        .graphicsLayer { scaleX = if (isRtl) -1f else 1f }
                )
            }
            Text(
                text = rememberNoteText(block.text, isFooter = true, onSpanClick = null),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun Avatar(
    url: String,
    size: Dp,
    shape: Shape,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val sizePx = with(LocalDensity.current) { size.toPx() }.roundToInt()
    val placeholder = ColorPainter(colorResource(R.color.placeholder))
    AsyncImage(
        model = remember(url, sizePx) { WPAvatarUtils.rewriteAvatarUrl(url, sizePx) },
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        placeholder = placeholder,
        error = placeholder,
        fallback = placeholder,
        modifier = Modifier
            .size(size)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    )
}

@Composable
private fun Confetti() {
    AndroidView(
        factory = { context ->
            LottieAnimationView(context).apply {
                setAnimation(R.raw.confetti)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                playAnimation()
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun rememberNoticonFont(): FontFamily {
    val context = LocalContext.current
    return remember { FontFamily(TypefaceCache.getTypefaceForTypefaceName(context, NOTICON_FONT_NAME)) }
}

/**
 * The note's text with its ranges styled as the old spans drew them: linkable ranges as primary-coloured links
 * (no underline), and a footer's ranges underlined in the footer's colour.
 */
@Composable
private fun rememberNoteText(
    spannable: Spannable,
    isFooter: Boolean,
    onSpanClick: ((NoteBlockClickableSpan) -> Unit)?,
): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(spannable, isFooter, linkColor) {
        buildAnnotatedString {
            append(spannable.toString())
            spannable.getSpans(0, spannable.length, NoteBlockClickableSpan::class.java).forEach { span ->
                val start = spannable.getSpanStart(span)
                val end = spannable.getSpanEnd(span)
                when {
                    isFooter -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, end)
                    onSpanClick != null && span.isLinkable() -> addLink(
                        LinkAnnotation.Clickable(
                            tag = span.rangeType?.name.orEmpty(),
                            styles = TextLinkStyles(style = SpanStyle(color = linkColor))
                        ) { onSpanClick(span) },
                        start,
                        end
                    )
                }
            }
        }
    }
}

/** The ranges the old span linked: not quotes, matches or bold, and unknown ones only when they have a URL */
private fun NoteBlockClickableSpan.isLinkable(): Boolean = when (rangeType) {
    FormattableRangeType.BLOCKQUOTE, FormattableRangeType.MATCH, FormattableRangeType.B -> false
    FormattableRangeType.UNKNOWN -> !url.isNullOrEmpty()
    else -> true
}

private const val NOTICON_FONT_NAME = "Noticons.ttf"
private const val FADE_START_ALPHA = 0.4f
private val SMALL_AVATAR_SIZE = 32.dp
private val USER_AVATAR_SIZE = 48.dp
private val COMMENT_BAR_WIDTH = 6.dp
private val IMAGE_SIZE = 180.dp
private val VIDEO_HEIGHT = 220.dp
