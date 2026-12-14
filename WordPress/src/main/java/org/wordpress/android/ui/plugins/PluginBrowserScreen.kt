package org.wordpress.android.ui.plugins

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.flow.Flow
import org.wordpress.android.R
import org.wordpress.android.ui.compose.components.LoadingState
import org.wordpress.android.ui.compose.theme.success
import org.wordpress.android.ui.compose.theme.warning
import org.wordpress.android.ui.plugins.PluginBrowserViewModel.PluginListType
import org.wordpress.android.ui.rs.RsSnackbarMessage
import org.wordpress.android.ui.rs.contentlist.ContentListEmptyState
import org.wordpress.android.ui.rs.contentlist.ContentListErrorState
import org.wordpress.android.ui.rs.contentlist.ContentListPullToRefreshBox
import org.wordpress.android.ui.rs.contentlist.ContentListSearchClearButton
import org.wordpress.android.ui.rs.contentlist.ContentListSearchField
import org.wordpress.android.ui.rs.contentlist.LoadMoreOnScrollToEnd
import org.wordpress.android.ui.rs.contentlist.ShowRsSnackbars
import org.wordpress.android.ui.rs.contentlist.contentListLoadingMoreItem

private val CARD_WIDTH = 116.dp
private val LIST_ICON_SIZE = 40.dp
private val STATUS_ICON_SIZE = 12.dp
private const val MAX_STARS = 5
private const val HOME_STATE_KEY = "home"

// Matches the legacy MaterialCardView: surface colour, small corners and a slight shadow
internal val PluginCardShape = RoundedCornerShape(4.dp)

@Composable
internal fun pluginCardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)

@Composable
internal fun pluginCardElevation() = CardDefaults.cardElevation(defaultElevation = 1.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginBrowserScreen(
    state: PluginBrowserUiState,
    snackbarMessages: Flow<RsSnackbarMessage>,
    onNavigateBack: () -> Unit,
    onListOpened: (PluginListType) -> Unit,
    onListClosed: () -> Unit,
    onSearchOpen: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onPluginClick: (String) -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ShowRsSnackbars(snackbarMessages, snackbarHostState)
    val list = state.list
    val openList = list?.type
    BackHandler(enabled = openList != null, onBack = onListClosed)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (openList == PluginListType.SEARCH) {
                SearchTopBar(state.searchQuery, onSearchQueryChanged, onListClosed)
            } else {
                TopAppBar(
                    title = { Text(stringResource(openList?.labelResId() ?: R.string.plugins)) },
                    navigationIcon = {
                        IconButton(onClick = if (openList == null) onNavigateBack else onListClosed) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    },
                    actions = {
                        // As before, search is only offered from the home screen
                        if (openList == null) {
                            IconButton(onClick = onSearchOpen) {
                                Icon(Icons.Default.Search, stringResource(R.string.plugin_caption_search))
                            }
                        }
                    }
                )
            }
        }
    ) { contentPadding ->
        // Keeps the home's scroll positions while a list is open on top of it
        val saveableStateHolder = rememberSaveableStateHolder()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .consumeWindowInsets(contentPadding)
                .imePadding()
        ) {
            if (list == null) {
                saveableStateHolder.SaveableStateProvider(HOME_STATE_KEY) {
                    PluginBrowserHome(state, onListOpened, onRefresh, onPluginClick)
                }
            } else {
                // A fresh scroll position per list
                key(openList) {
                    PluginList(
                        list = list,
                        isQuerySearchable = state.isQuerySearchable,
                        onRefresh = onRefresh,
                        onLoadMore = onLoadMore,
                        onPluginClick = onPluginClick
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginBrowserHome(
    state: PluginBrowserUiState,
    onListOpened: (PluginListType) -> Unit,
    onRetry: () -> Unit,
    onPluginClick: (String) -> Unit
) {
    if (state.isHomeLoading) {
        LoadingState()
        return
    }
    if (state.isHomeError) {
        ContentListErrorState(error = stringResource(R.string.plugin_fetch_error), onRetry = onRetry)
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        // No key: sections appear as their lists load, and a keyed list would stay anchored to the first section
        // shown, pushing one that loads later (e.g. Installed on a first visit) above it, out of view
        items(state.sections) { section ->
            // Keyed inside the item instead, so each section's carousel keeps its own scroll position
            key(section.type) { PluginSection(section, onListOpened, onPluginClick) }
        }
    }
}

@Composable
private fun PluginSection(
    section: PluginSectionUiState,
    onListOpened: (PluginListType) -> Unit,
    onPluginClick: (String) -> Unit
) {
    Column(modifier = Modifier.padding(top = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(section.type.labelResId()),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onListOpened(section.type) }) {
                Text(
                    stringResource(
                        if (section.type == PluginListType.SITE) R.string.plugin_manage else R.string.plugin_see_all
                    )
                )
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // No key: self-hosted (REST API) slugs come from the textdomain, which can be empty or shared
            items(section.rows) { row ->
                PluginCard(row = row, onClick = { onPluginClick(row.slug) })
            }
        }
    }
}

/** A plugin in a home screen section: a square icon over its name, author and status or rating. */
@Composable
private fun PluginCard(row: PluginRowUiModel, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(CARD_WIDTH),
        shape = PluginCardShape,
        colors = pluginCardColors(),
        elevation = pluginCardElevation()
    ) {
        PluginIcon(url = row.iconUrl, size = CARD_WIDTH, shape = RectangleShape)
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                // Two lines even for short names, so every card in a row lines up
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.author,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            PluginStatusOrRating(row)
        }
    }
}

@Composable
private fun PluginList(
    list: PluginListUiState,
    isQuerySearchable: Boolean,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onPluginClick: (String) -> Unit
) {
    val isSearch = list.type == PluginListType.SEARCH
    when {
        // Nothing to show until the query is long enough to search
        isSearch && !isQuerySearchable -> Unit
        list.isInitialLoading -> LoadingState()
        list.isError -> ContentListErrorState(
            error = stringResource(if (isSearch) R.string.plugin_search_error else R.string.plugin_fetch_error),
            onRetry = onRefresh
        )
        isSearch && list.rows.isEmpty() -> ContentListEmptyState(R.string.plugins_empty_search_list)
        else -> {
            val listState = rememberLazyListState()
            LoadMoreOnScrollToEnd(
                listState = listState,
                itemCount = list.rows.size,
                canLoadMore = list.canLoadMore,
                onLoadMore = onLoadMore
            )
            ContentListPullToRefreshBox(isRefreshing = list.isRefreshing, onRefresh = onRefresh, enabled = !isSearch) {
                // Inside the refresh box, so an emptied list (e.g. after removing its last plugin) can be refreshed
                if (list.rows.isEmpty()) {
                    ContentListEmptyState(R.string.plugins_empty_list)
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        // No key: self-hosted (REST API) slugs come from the textdomain, which can be empty or shared
                        itemsIndexed(list.rows) { index, row ->
                            if (index > 0) HorizontalDivider()
                            PluginListRow(row = row, onClick = { onPluginClick(row.slug) })
                        }
                        if (list.isLoadingMore) {
                            contentListLoadingMoreItem()
                        }
                    }
                }
            }
        }
    }
}

/** A plugin in a full list: its icon, name and author, with the status or rating at the end. */
@Composable
private fun PluginListRow(row: PluginRowUiModel, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PluginIcon(url = row.iconUrl, size = LIST_ICON_SIZE)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = row.name, style = MaterialTheme.typography.titleSmall)
            Text(
                text = row.author,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        PluginStatusOrRating(row)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(query: String, onQueryChanged: (String) -> Unit, onClose: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    // Raise the keyboard once per search open, not after every recreation
    var hasRequestedFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hasRequestedFocus) {
            focusRequester.requestFocus()
            hasRequestedFocus = true
        }
    }
    TopAppBar(
        title = {
            ContentListSearchField(
                query = query,
                onQueryChange = onQueryChanged,
                placeholderResId = R.string.plugin_caption_search,
                modifier = Modifier.focusRequester(focusRequester)
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        },
        actions = { ContentListSearchClearButton(query) { onQueryChanged("") } }
    )
}

@Composable
internal fun PluginIcon(url: String, size: Dp, shape: Shape = RoundedCornerShape(4.dp)) {
    AsyncImage(
        // Coil loads the layer-list placeholder through the context; painterResource can't
        model = ImageRequest.Builder(LocalContext.current)
            .data(url.ifBlank { null })
            .placeholder(R.drawable.plugin_placeholder)
            .error(R.drawable.plugin_placeholder)
            .fallback(R.drawable.plugin_placeholder)
            .build(),
        contentDescription = stringResource(R.string.plugin_icon_content_description),
        modifier = Modifier.size(size).clip(shape)
    )
}

@Composable
private fun PluginStatusOrRating(row: PluginRowUiModel) {
    val status = row.status
    if (status == null) {
        PluginStarRating(row.rating)
        return
    }
    val style = when (status) {
        PluginRowStatus.AUTO_MANAGED ->
            StatusStyle(R.string.plugin_auto_managed, null, MaterialTheme.colorScheme.success)
        PluginRowStatus.NEEDS_UPDATE ->
            StatusStyle(R.string.plugin_needs_update, Icons.Default.Sync, MaterialTheme.colorScheme.warning)
        PluginRowStatus.ACTIVE ->
            StatusStyle(R.string.plugin_active, Icons.Default.Check, MaterialTheme.colorScheme.success)
        PluginRowStatus.INACTIVE ->
            StatusStyle(R.string.plugin_inactive, Icons.Default.Close, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        style.icon?.let {
            Icon(it, contentDescription = null, tint = style.color, modifier = Modifier.size(STATUS_ICON_SIZE))
        }
        Text(text = stringResource(style.labelResId), style = MaterialTheme.typography.bodySmall, color = style.color)
    }
}

private data class StatusStyle(@StringRes val labelResId: Int, val icon: ImageVector?, val color: Color)

@Composable
internal fun PluginStarRating(rating: Int, starSize: Dp = 14.dp) {
    val filled = rating.coerceIn(0, MAX_STARS)
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(MAX_STARS) { index ->
            Icon(
                imageVector = if (index < filled) Icons.Default.Star else Icons.Default.StarOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.warning,
                modifier = Modifier.size(starSize)
            )
        }
    }
}

@StringRes
private fun PluginListType.labelResId(): Int = when (this) {
    PluginListType.SITE -> R.string.plugin_caption_installed
    PluginListType.FEATURED -> R.string.plugin_caption_featured
    PluginListType.POPULAR -> R.string.plugin_caption_popular
    PluginListType.NEW -> R.string.plugin_caption_new
    PluginListType.SEARCH -> R.string.plugin_caption_search
}
