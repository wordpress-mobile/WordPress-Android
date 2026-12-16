package org.wordpress.android.ui.notifications.detail

import android.media.MediaPlayer
import android.net.Uri
import android.text.Spannable
import android.view.View
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import org.wordpress.android.R
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.tools.FormattableRangeType
import org.wordpress.android.ui.notifications.blocks.NoteBlockClickableSpan
import org.wordpress.android.ui.notifications.compose.NoteAvatar
import org.wordpress.android.ui.notifications.compose.NoticonGlyph
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.WPAvatarUtils

/** Where the detail's taps go */
class NoteBlockActions(
    /** A link in a block's text, or a footer or button standing in for one */
    val onSpanClick: (NoteBlockClickableSpan) -> Unit,
    /** The header row, which opens what the note is about */
    val onHeaderClick: () -> Unit,
    /** A comment's text, which opens the post's comments */
    val onCommentClick: () -> Unit,
    /** An avatar, a comment's site or a pingback's source */
    val onSiteClick: (SiteTarget) -> Unit,
)

/**
 * A note's blocks in one column.
 *
 * @param footerView the legacy comment detail's moderation buttons, drawn after the blocks. That screen hosts this
 * inside its own scroll view, where a scrollable column would be measured with an unbounded height, so the column
 * only scrolls when there's no footer.
 */
@Composable
fun NoteDetailBlocks(
    content: NoteDetailContent,
    footerView: View?,
    actions: NoteBlockActions,
) {
    if (footerView != null) {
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
            BlockAvatar(
                url = block.avatarUrl,
                size = SMALL_AVATAR_SIZE,
                shape = if (block.isSiteIcon) RoundedCornerShape(2.dp) else CircleShape,
                contentDescription = block.avatarTarget?.let { stringResource(R.string.profile_picture, block.name) },
                onClick = block.avatarTarget?.let { target -> { actions.onSiteClick(target) } }
            )
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = block.name,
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
    val target = block.avatarTarget
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (target != null) Modifier.clickable { actions.onSiteClick(target) } else Modifier)
            .padding(horizontal = 16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            BlockAvatar(url = block.avatarUrl.orEmpty(), size = USER_AVATAR_SIZE)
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
            .graphicsLayer { this.alpha = alpha.value }
            .then(if (barColor != null) Modifier.commentBar(barColor, isRtl) else Modifier)
            .padding(start = if (block.isReply) 32.dp else 16.dp, top = 6.dp, end = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlockAvatar(
                url = block.avatarUrl.orEmpty(),
                size = SMALL_AVATAR_SIZE,
                contentDescription = block.avatarTarget?.let { stringResource(R.string.profile_picture, block.name) },
                onClick = block.avatarTarget?.let { target -> { actions.onSiteClick(target) } }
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
                            modifier = Modifier.clickable { actions.onSiteClick(block.site) }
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
        block.imageUrls.forEach { url ->
            NoteImage(url, maxSize = COMMENT_IMAGE_MAX_SIZE, modifier = Modifier.padding(bottom = 8.dp))
        }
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
        block.imageUrl?.let {
            NoteImage(it, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp).size(IMAGE_SIZE))
        }
        block.videoUrl?.let { NoteVideo(it) }
        Column(
            horizontalAlignment = if (block.isBadge) Alignment.CenterHorizontally else Alignment.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            when {
                // an empty block shows only its media, as the old block hid its text, button and divider
                block.text.isEmpty() -> Unit
                block.isPingback -> TextButton(
                    onClick = { actions.onSiteClick(SiteTarget(0, block.siteUrl)) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(block.text.toString())
                }
                block.buttonRange != null -> Button(onClick = {
                    actions.onSpanClick(NoteBlockClickableSpan(block.buttonRange, true, false))
                }) {
                    Text(block.text.toString())
                }
                else -> {
                    val isHeadline = block.isHeadline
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
        if (block.isPingback && block.text.isNotEmpty()) {
            HorizontalDivider()
        }
    }
}

@Composable
private fun NoteImage(url: String, modifier: Modifier = Modifier, maxSize: Dp? = null) {
    var hasFailed by remember(url) { mutableStateOf(false) }
    if (hasFailed) return
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        onError = { hasFailed = true },
        modifier = if (maxSize != null) modifier.sizeIn(maxWidth = maxSize, maxHeight = maxSize) else modifier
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
            block.noticon?.let { NoticonGlyph(it, modifier = Modifier.padding(end = 4.dp)) }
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
private fun BlockAvatar(
    url: String,
    size: Dp,
    shape: Shape = CircleShape,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) = NoteAvatar(
    url = url,
    size = size,
    rewriteUrl = { avatarUrl, sizePx -> WPAvatarUtils.rewriteAvatarUrl(avatarUrl, sizePx) },
    shape = shape,
    contentDescription = contentDescription,
    onClick = onClick
)

@Composable
private fun Confetti() {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.confetti))
    LottieAnimation(composition = composition, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

/**
 * The note's text with its ranges styled: linkable ranges as primary-coloured links (no underline), and a footer's
 * ranges underlined in the footer's colour.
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

/** The ranges that are links: not quotes, matches or bold, and unknown ones only when they have a URL */
private fun NoteBlockClickableSpan.isLinkable(): Boolean = when (rangeType) {
    FormattableRangeType.BLOCKQUOTE, FormattableRangeType.MATCH, FormattableRangeType.B -> false
    FormattableRangeType.UNKNOWN -> !url.isNullOrEmpty()
    else -> true
}

private const val FADE_START_ALPHA = 0.4f
private val SMALL_AVATAR_SIZE = 32.dp
private val USER_AVATAR_SIZE = 48.dp
private val COMMENT_BAR_WIDTH = 6.dp
private val IMAGE_SIZE = 180.dp
private val COMMENT_IMAGE_MAX_SIZE = 240.dp
private val VIDEO_HEIGHT = 220.dp
