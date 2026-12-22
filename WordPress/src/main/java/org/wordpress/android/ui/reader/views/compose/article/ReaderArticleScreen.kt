package org.wordpress.android.ui.reader.views.compose.article

import android.icu.text.CompactDecimalFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.wordpress.android.R
import org.wordpress.android.ui.compose.utils.uiStringText
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ReaderPostDetailsUiState
import org.wordpress.android.ui.reader.views.compose.detail.ReaderPostDetailScreenActions
import org.wordpress.android.ui.reader.views.compose.postcard.CircleAvatar
import org.wordpress.android.ui.reader.views.compose.postcard.ReaderCardImageKeys
import org.wordpress.android.ui.reader.views.compose.postcard.ReaderPostMoreMenuItems
import org.wordpress.android.ui.reader.views.compose.postcard.countText
import org.wordpress.android.ui.reader.views.compose.readableWidth
import org.wordpress.android.ui.reader.views.uistates.ReaderPostDetailsHeaderUiState
import org.wordpress.android.ui.rs.contentlist.ContentListPullToRefreshBox

private val LIGHT_HERO_HEIGHT = 330.dp
private val DARK_HERO_HEIGHT = 300.dp
private val NO_IMAGE_HERO_HEIGHT = 96.dp
private val SHEET_OVERLAP = 26.dp
private val BOTTOM_PADDING = 120.dp
private const val HERO_TOP_SCRIM_ALPHA = 0.4f
private const val DARK_HERO_TOP_SCRIM_ALPHA = 0.35f
private const val OVERLAY_BUTTON_ALPHA = 0.35f
private const val PROGRESS_TRACK_ALPHA = 0.08f

/** The post the native detail shows, its body already parsed into blocks off the main thread */
data class ReaderArticlePost(
    val blogId: Long,
    val postId: Long,
    val title: String,
    val url: String,
    // null while the body is still being parsed: the hero and header show at once, and the body follows
    val blocks: List<ReaderArticleBlock>?,
    // the featured image's own URL, which its sampled accent is saved under and the photo viewer opens
    val heroSourceUrl: String?,
    // the featured image sized for the hero
    val heroUrl: String?,
)

/**
 * The native detail's callbacks: the usual detail screen's, plus what only it needs
 */
class ReaderArticleScreenActions(
    val screen: ReaderPostDetailScreenActions,
    val onUseWebRenderer: () -> Unit,
    val onRefresh: () -> Unit,
    val onLinkClick: (String) -> Unit,
)

/**
 * The post detail as WPFolio draws it, natively: the featured image as a hero under a rounded sheet, the site and
 * byline, the title, then the body as blocks, the detail's usual [footer], and a floating pill of actions that
 * hides as the post scrolls.
 */
@Suppress("LongMethod", "LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderArticleScreen(
    post: ReaderArticlePost?,
    detailsState: ReaderPostDetailsUiState?,
    accent: Color,
    topInsetPx: Int,
    isActive: Boolean,
    isRefreshing: Boolean,
    images: ReaderArticleImages,
    actions: ReaderArticleScreenActions,
    // hidden for a blocked post, as the web view's top bar hides it
    showMore: Boolean = true,
    // a related post replacing this one in place starts at its top
    listState: LazyListState = remember(post?.blogId, post?.postId) { LazyListState() },
    footer: @Composable () -> Unit,
) {
    val colors = articleColors
    val density = LocalDensity.current
    val topInset = with(density) { topInsetPx.toDp() }
    val heroHeight = when {
        post?.heroUrl == null -> topInset + NO_IMAGE_HERO_HEIGHT
        colors.isDark -> DARK_HERO_HEIGHT
        else -> LIGHT_HERO_HEIGHT
    }
    val blocks = remember(post) { post?.let { it.blocks?.withoutHero(it.heroSourceUrl) } }
    var footnote by rememberSaveable { mutableStateOf<String?>(null) }
    // links open as the WebView's do; footnote markers open their note instead
    val uriHandler = remember(actions) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val note = ReaderArticleBlocks.footnote(uri)
                when {
                    note == null -> actions.onLinkClick(uri)
                    note.isNotEmpty() -> footnote = note
                }
            }
        }
    }
    val pill = remember { HideOnScrollState() }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .nestedScroll(pill.connection)
    ) {
        val htmlCache = remember(post?.blocks, colors.text) { HashMap<String, AnnotatedString>() }
        CompositionLocalProvider(
            LocalUriHandler provides uriHandler,
            LocalReaderArticleImages provides images,
            LocalReaderArticleHtmlCache provides htmlCache,
        ) {
            ContentListPullToRefreshBox(isRefreshing = isRefreshing, onRefresh = actions.onRefresh) {
                // text can be selected to copy a passage; links (including footnotes) still open on tap
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = BOTTOM_PADDING),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item(key = "hero") { Hero(post, heroHeight, accent) }
                        item(key = "header") {
                            Box(Modifier.readableWidth()) { Header(post, detailsState, accent) }
                        }
                        val loaded = blocks
                        if (loaded == null) {
                            item(key = "loading") {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = colors.textSecondary)
                                }
                            }
                        } else {
                            items(loaded) { block ->
                                Box(Modifier.readableWidth()) { ReaderArticleBlockView(block, accent, isActive) }
                            }
                            item(key = "open_original") {
                                Box(Modifier.readableWidth()) { OpenOriginal(post, actions.onLinkClick) }
                            }
                            item(key = "footer") { Box(Modifier.readableWidth()) { footer() } }
                        }
                    }
                }
            }
        }
        ProgressBar(listState, heroHeight, topInset, accent)
        TopButtons(topInset, detailsState, showMore, actions)
        AnimatedVisibility(
            visible = pill.isVisible && detailsState != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            detailsState?.let { ActionPill(it, actions.screen.onShareClick) }
        }
        footnote?.let { ReaderArticleFootnoteSheet(it, onDismiss = { footnote = null }) }
    }
}

/** Drops the featured image from the body when the post repeats it near the top, as many do */
private fun List<ReaderArticleBlock>.withoutHero(hero: String?): List<ReaderArticleBlock> {
    val heroPath = hero?.substringBefore('?') ?: return this
    val index = take(HERO_DUPLICATE_SEARCH).indexOfFirst {
        it is ReaderArticleBlock.Image && it.url.substringBefore('?') == heroPath
    }
    return if (index >= 0) filterIndexed { i, _ -> i != index } else this
}

private const val HERO_DUPLICATE_SEARCH = 3

@Composable
private fun Hero(post: ReaderArticlePost?, height: Dp, accent: Color) {
    val colors = articleColors
    val images = LocalReaderArticleImages.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(accent)
    ) {
        post?.heroUrl?.let { url ->
            val context = LocalContext.current
            val request = remember(url, post.heroSourceUrl) {
                ImageRequest.Builder(context)
                    .data(url)
                    // the card's smaller copy of the same image shows at once, until this one loads over it
                    .placeholderMemoryCacheKey(post.heroSourceUrl?.let(ReaderCardImageKeys::get))
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { images.onClick(post.heroSourceUrl ?: url) },
            )
        }
        if (colors.isDark) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = DARK_HERO_TOP_SCRIM_ALPHA),
                            0.3f to Color.Transparent,
                            0.7f to Color.Transparent,
                            1f to colors.background,
                        )
                    )
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = HERO_TOP_SCRIM_ALPHA),
                            0.3f to Color.Transparent
                        )
                    )
            )
            // the text sheet's rounded top, overlapping the image
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(SHEET_OVERLAP)
                    .clip(RoundedCornerShape(topStart = SHEET_OVERLAP, topEnd = SHEET_OVERLAP))
                    .background(colors.background)
            )
        }
    }
}

@Composable
private fun Header(post: ReaderArticlePost?, detailsState: ReaderPostDetailsUiState?, accent: Color) {
    val colors = articleColors
    val header = detailsState?.headerUiState
    val blogSection = header?.blogSectionUiState
    val blogName = blogSection?.let { uiStringText(it.blogName) }.orEmpty()
    val readingTime = header?.readingTime?.let { uiStringText(it) }
    val onSiteClick = blogSection?.blogSectionClickData?.onBlogSectionClicked
    val siteModifier = if (onSiteClick != null) Modifier.clickable(onClick = onSiteClick) else Modifier
    Column(
        Modifier.padding(
            start = ReaderArticleTextPadding,
            end = ReaderArticleTextPadding,
            top = if (colors.isDark) 14.dp else 4.dp,
            bottom = 14.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (colors.isDark) {
            Text(
                listOfNotNull(blogName.ifEmpty { null }, readingTime).joinToString(" · ")
                    .uppercase(LocalConfiguration.current.locales[0]),
                style = ui(12f, 600, tracking = 0.06f),
                color = colors.bodyMuted,
                modifier = siteModifier,
            )
        } else {
            SiteRow(header, blogName, readingTime, accent, siteModifier)
        }
        val title = post?.title?.ifEmpty { null } ?: header?.title?.let { uiStringText(it) }
        title?.let {
            Text(it, style = ui(27f, 600, lineHeight = 1.14f, tracking = -0.02f), color = colors.text)
        }
    }
}

/**
 * The site's avatar, name and byline above the title. Before the post's state arrives ([header] null) it's drawn
 * empty, as tall as it will be, so the title doesn't move down when it fills in.
 */
@Composable
private fun SiteRow(
    header: ReaderPostDetailsHeaderUiState?,
    blogName: String,
    readingTime: String?,
    accent: Color,
    modifier: Modifier,
) {
    val colors = articleColors
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val blogSection = header?.blogSectionUiState
        val avatar = blogSection?.avatarOrBlavatarUrl
        if (blogSection != null && avatar != null) {
            CircleAvatar(url = avatar, imageType = blogSection.blavatarType, size = 30.dp)
        } else {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
        Column {
            Text(blogName, style = ui(13.5f, 600), color = colors.text)
            val byline = listOfNotNull(header?.authorName?.ifEmpty { null }, readingTime).joinToString(" · ")
            // even when it's empty, so the row keeps the height it had before the state arrived
            Text(byline, style = ui(12f, 500), color = colors.textSecondary)
        }
    }
}

@Composable
private fun OpenOriginal(post: ReaderArticlePost?, onClick: (String) -> Unit) {
    val colors = articleColors
    val url = post?.url?.takeIf { it.isNotBlank() } ?: return
    Box(
        Modifier
            .fillMaxWidth()
            .padding(ReaderArticleTextPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringResource(R.string.reader_article_open_original),
            style = ui(14f, 600),
            color = colors.text,
            modifier = Modifier
                .clip(CircleShape)
                .border(1.5.dp, colors.text, CircleShape)
                .clickable { onClick(url) }
                .padding(horizontal = 22.dp, vertical = 12.dp)
        )
    }
}

/** The accent progress bar starts at the top of the text sheet and sticks under the status bar */
@Composable
private fun ProgressBar(listState: LazyListState, heroHeight: Dp, topInset: Dp, accent: Color) {
    val colors = articleColors
    val density = LocalDensity.current
    val heroPx = with(density) { heroHeight.roundToPx() }
    val topPx = with(density) { topInset.roundToPx() }
    val overlapPx = with(density) { if (colors.isDark) 0 else SHEET_OVERLAP.roundToPx() }
    val track = colors.text.copy(alpha = PROGRESS_TRACK_ALPHA)
    Box(
        Modifier
            // position and progress are read while placing and drawing, so scrolling doesn't recompose the bar
            .offset {
                val scrolled = if (listState.firstVisibleItemIndex == 0) {
                    listState.firstVisibleItemScrollOffset
                } else {
                    Int.MAX_VALUE / 2
                }
                IntOffset(0, (heroPx - overlapPx - scrolled).coerceAtLeast(topPx))
            }
            .padding(horizontal = 26.dp)
            .fillMaxWidth()
            .height(3.dp)
            .drawBehind {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = radius)
                drawRoundRect(
                    accent,
                    size = size.copy(width = size.width * readingProgress(listState)),
                    cornerRadius = radius
                )
            }
    )
}

/** How far through the post the list is, from 0 to 1 */
private fun readingProgress(listState: LazyListState): Float {
    val info = listState.layoutInfo
    val total = info.totalItemsCount
    return when {
        total == 0 -> 0f
        !listState.canScrollForward -> 1f
        else -> {
            val first = info.visibleItemsInfo.firstOrNull()
            val fraction = if (first != null && first.size > 0) -first.offset.toFloat() / first.size else 0f
            ((listState.firstVisibleItemIndex + fraction) / total).coerceIn(0f, 1f)
        }
    }
}

@Composable
private fun TopButtons(
    topInset: Dp,
    detailsState: ReaderPostDetailsUiState?,
    showMore: Boolean,
    actions: ReaderArticleScreenActions,
) {
    Row(
        Modifier
            .padding(start = 14.dp, end = 14.dp, top = topInset + 8.dp)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (actions.screen.onNavigationClick != null) {
            ReaderOverlayButton(
                Icons.AutoMirrored.Rounded.ArrowBack,
                stringResource(R.string.navigate_up_desc),
                onClick = actions.screen.onNavigationClick
            )
        } else {
            // keeps More at the end
            Spacer(Modifier)
        }
        // not until the post's state lands, which the menu is built from
        if (showMore && detailsState != null) Box {
            ReaderOverlayButton(
                Icons.Rounded.MoreVert,
                stringResource(R.string.show_more_desc),
                onClick = actions.screen.onMoreClick
            )
            // the view model fills in the items when More is tapped, and clears them to close the menu
            val items = detailsState.moreMenuItems
            DropdownMenu(expanded = items != null, onDismissRequest = actions.screen.onMoreDismiss) {
                ReaderPostMoreMenuItems(
                    items = items.orEmpty(),
                    onClick = { actions.screen.onMoreItemClick(it.type) },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reader_article_use_web_renderer)) },
                        onClick = {
                            actions.screen.onMoreDismiss()
                            actions.onUseWebRenderer()
                        },
                    )
                }
            }
        }
    }
}

/** A round translucent button drawn over an image: the native detail's hero, a blog preview's cover */
@Composable
internal fun ReaderOverlayButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = OVERLAY_BUTTON_ALPHA))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** Save, like, reblog, comments and share, floating over the post */
@Composable
private fun ActionPill(state: ReaderPostDetailsUiState, onShare: () -> Unit) {
    val colors = articleColors
    val postActions = state.actions
    val locale = LocalConfiguration.current.locales[0]
    // 1.2K rather than 1,234, as the post cards show counts
    val countFormat = remember(locale) {
        CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
    }
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .clip(CircleShape)
            .background(colors.pill)
            // scrolls only when it's wider than the screen: large font scale with big counts on a narrow phone
            .horizontalScroll(rememberScrollState())
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PillAction(state, postActions.bookmarkAction, countFormat, Icons.Rounded.BookmarkBorder, Icons.Rounded.Bookmark)
        PillAction(state, postActions.likeAction, countFormat, Icons.Rounded.FavoriteBorder, Icons.Rounded.Favorite)
        PillAction(
            state,
            postActions.reblogAction,
            countFormat,
            ImageVector.vectorResource(R.drawable.ic_reblog_new_24dp)
        )
        PillAction(state, postActions.commentsAction, countFormat, Icons.AutoMirrored.Rounded.Comment)
        PillButton(Icons.Rounded.Share, stringResource(R.string.share_desc), countText = null, onClick = onShare)
    }
}

@Composable
private fun PillAction(
    state: ReaderPostDetailsUiState,
    action: PrimaryAction,
    countFormat: CompactDecimalFormat,
    icon: ImageVector,
    selectedIcon: ImageVector = icon,
) {
    // as on the post cards: a count still shows for an action that can't be used, such as likes signed out
    val countText = countText(action, countFormat)
    if (!action.isEnabled && countText == null) return
    PillButton(
        icon = if (action.isSelected) selectedIcon else icon,
        label = action.contentDescription?.let { uiStringText(it) }.orEmpty(),
        // a zero beside an icon is noise in the pill
        countText = countText.takeIf { action.count > 0 },
        isEnabled = action.isEnabled,
        onClick = { action.onClicked?.invoke(state.postId, state.blogId, action.type) },
    )
}

@Composable
private fun PillButton(
    icon: ImageVector,
    label: String,
    countText: String?,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(44.dp)
            .widthIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(enabled = isEnabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (countText != null) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        if (countText != null) Text(countText, style = ui(13f, 600), color = Color.White)
    }
}


/**
 * Hides the pill as the post scrolls down and shows it as it scrolls up. It reacts to the scroll the list consumed,
 * so overscroll at either end doesn't toggle it.
 */
private class HideOnScrollState {
    var isVisible by mutableStateOf(true)
        private set

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y < -SCROLL_THRESHOLD) isVisible = false
            if (consumed.y > SCROLL_THRESHOLD) isVisible = true
            return Offset.Zero
        }
    }
}

private const val SCROLL_THRESHOLD = 1f
