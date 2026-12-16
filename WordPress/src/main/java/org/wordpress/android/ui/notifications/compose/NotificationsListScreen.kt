package org.wordpress.android.ui.notifications.compose

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.ui.compose.components.FilterChipTabRow
import org.wordpress.android.ui.compose.utils.htmlToAnnotatedString
import org.wordpress.android.ui.notifications.Filter
import org.wordpress.android.ui.notifications.NoteRowUiModel
import org.wordpress.android.ui.notifications.NotificationsListUiState
import org.wordpress.android.ui.rs.contentlist.ContentListSearchClearButton
import org.wordpress.android.ui.rs.contentlist.ContentListSearchField

/** The list's filters, in chip order */
enum class NotificationsTab(@StringRes val titleRes: Int, val filter: Filter) {
    All(R.string.notifications_tab_title_all, Filter.ALL),
    Unread(R.string.notifications_tab_title_unread_notifications, Filter.UNREAD),
    Comment(R.string.notifications_tab_title_comments, Filter.COMMENT),
    Subscribers(R.string.notifications_tab_title_subscribers, Filter.FOLLOW),
    Like(R.string.notifications_tab_title_likes, Filter.LIKE),
}

/** What the fragment knows that the ViewModel doesn't: the account, the selected site and the permission */
data class NotificationsHostState(
    val isLoggedIn: Boolean = true,
    val hasSelectedSite: Boolean = false,
    val showPermissionBanner: Boolean = false,
)

@Suppress("LongParameterList")
class NotificationsListActions(
    val onTabSelected: (NotificationsTab) -> Unit,
    val onRefresh: () -> Unit,
    val onNoteClick: (NoteRowUiModel, NotificationsTab) -> Unit,
    val onInlineActionClick: (NoteRowUiModel) -> Unit,
    val onSearchOpen: () -> Unit,
    val onSearchClose: () -> Unit,
    val onQueryChange: (String) -> Unit,
    val onMenuOpened: () -> Unit,
    val onMarkAllRead: (NotificationsTab) -> Unit,
    val onSettings: () -> Unit,
    val onEmptyAction: (NotificationsTab) -> Unit,
    val onNewNotificationsSeen: () -> Unit,
    val onPermissionBannerClick: () -> Unit,
    val onPermissionBannerDismiss: () -> Unit,
    val onJetpackSetup: () -> Unit,
    val onJetpackTerms: () -> Unit,
    val onJetpackFaq: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsListScreen(
    state: NotificationsListUiState,
    hostState: NotificationsHostState,
    scrollToTopRequests: Flow<Unit>,
    actions: NotificationsListActions,
) {
    val tabs = NotificationsTab.entries
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val listStates = tabs.map { rememberLazyListState() }
    val coroutineScope = rememberCoroutineScope()
    val currentTab = tabs[pagerState.settledPage]
    val currentListState = listStates[pagerState.settledPage]

    LaunchedEffect(pagerState) {
        var isFirst = true
        snapshotFlow { pagerState.settledPage }.collect { page ->
            // the restored page isn't a selection the user made
            if (!isFirst) actions.onTabSelected(tabs[page])
            isFirst = false
        }
    }

    LaunchedEffect(scrollToTopRequests) {
        scrollToTopRequests.collect {
            listStates[pagerState.settledPage].animateScrollToItem(0)
        }
    }

    // any scroll means the user has seen the list, as the old bottom bar treated it
    LaunchedEffect(state.hasNewNotifications, currentListState) {
        if (state.hasNewNotifications) {
            snapshotFlow { currentListState.isScrollInProgress }.first { it }
            actions.onNewNotificationsSeen()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            NotificationsTopBar(
                isLoggedIn = hostState.isLoggedIn,
                isSearchActive = state.isSearchActive,
                query = state.query,
                onMarkAllRead = { actions.onMarkAllRead(currentTab) },
                actions = actions
            )
        }
    ) { contentPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
            if (!hostState.isLoggedIn) {
                JetpackConnectContent(actions)
                return@Column
            }
            FilterChipTabRow(
                labels = tabs.map { stringResource(it.titleRes) },
                selectedIndex = pagerState.currentPage,
                onSelect = { index -> coroutineScope.launch { pagerState.animateScrollToPage(index) } }
            )
            if (hostState.showPermissionBanner) {
                PermissionBanner(actions)
            }
            Box(modifier = Modifier.weight(1f)) {
                HorizontalPager(state = pagerState, beyondViewportPageCount = 0) { page ->
                    NotificationsPage(
                        tab = tabs[page],
                        state = state,
                        hostState = hostState,
                        listState = listStates[page],
                        actions = actions
                    )
                }
                val showPill by remember(currentListState) {
                    derivedStateOf { currentListState.firstVisibleItemIndex > 0 }
                }
                if (state.hasNewNotifications && showPill) {
                    NewNotificationsPill(
                        onClick = {
                            actions.onNewNotificationsSeen()
                            coroutineScope.launch { currentListState.animateScrollToItem(0) }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationsTopBar(
    isLoggedIn: Boolean,
    isSearchActive: Boolean,
    query: String,
    onMarkAllRead: () -> Unit,
    actions: NotificationsListActions,
) {
    val focusRequester = remember { FocusRequester() }
    var isMenuShown by remember { mutableStateOf(false) }
    TopAppBar(
        windowInsets = WindowInsets(0),
        title = {
            if (isSearchActive) {
                ContentListSearchField(
                    query = query,
                    onQueryChange = actions.onQueryChange,
                    placeholderResId = R.string.notifications_search_prompt,
                    modifier = Modifier.focusRequester(focusRequester)
                )
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
            } else {
                Text(stringResource(R.string.notifications_screen_title))
            }
        },
        navigationIcon = {
            if (isSearchActive) {
                IconButton(onClick = actions.onSearchClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
        },
        actions = {
            if (isSearchActive) {
                ContentListSearchClearButton(query) { actions.onQueryChange("") }
            } else if (isLoggedIn) {
                IconButton(onClick = actions.onSearchOpen) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = stringResource(R.string.notifications_search_prompt)
                    )
                }
                Box {
                    IconButton(onClick = {
                        actions.onMenuOpened()
                        isMenuShown = true
                    }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                    }
                    DropdownMenu(expanded = isMenuShown, onDismissRequest = { isMenuShown = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.notifications_action_mark_all_as_read)) },
                            onClick = {
                                isMenuShown = false
                                onMarkAllRead()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.notification_settings)) },
                            onClick = {
                                isMenuShown = false
                                actions.onSettings()
                            }
                        )
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationsPage(
    tab: NotificationsTab,
    state: NotificationsListUiState,
    hostState: NotificationsHostState,
    listState: LazyListState,
    actions: NotificationsListActions,
) {
    val rows = remember(state.rows, state.query, tab) { state.rowsFor(tab.filter) }
    PullToRefreshBox(
        isRefreshing = state.isRefreshing && rows.isNotEmpty(),
        onRefresh = actions.onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        when {
            rows.isNotEmpty() -> NotificationsList(
                rows = rows,
                listState = listState,
                onNoteClick = { actions.onNoteClick(it, tab) },
                onActionClick = actions.onInlineActionClick
            )
            !state.isLoaded || state.isRefreshing -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
            state.query.isNotBlank() -> EmptyNotifications(
                titleRes = R.string.notifications_search_no_matches,
                onAction = null
            )
            else -> {
                val empty = tab.emptyState(hostState.hasSelectedSite)
                EmptyNotifications(
                    titleRes = empty.titleRes,
                    subtitleRes = empty.subtitleRes,
                    buttonRes = empty.buttonRes,
                    onAction = { actions.onEmptyAction(tab) }
                )
            }
        }
    }
}

@Composable
private fun NotificationsList(
    rows: List<NoteRowUiModel>,
    listState: LazyListState,
    onNoteClick: (NoteRowUiModel) -> Unit,
    onActionClick: (NoteRowUiModel) -> Unit,
) {
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(rows, key = { _, row -> row.noteId }) { index, row ->
            Column {
                if (index == 0 || rows[index - 1].timeGroup != row.timeGroup) {
                    NotificationGroupHeader(row.timeGroup, isFirst = index == 0)
                }
                NotificationRow(
                    row = row,
                    onClick = { onNoteClick(row) },
                    onActionClick = { onActionClick(row) }
                )
            }
        }
    }
}

private data class EmptyState(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int? = null,
    @StringRes val buttonRes: Int? = null,
)

private fun NotificationsTab.emptyState(hasSelectedSite: Boolean) = when (this) {
    NotificationsTab.All -> EmptyState(
        R.string.notifications_empty_all,
        R.string.notifications_empty_action_all,
        R.string.notifications_empty_view_reader
    )
    NotificationsTab.Comment -> EmptyState(
        R.string.notifications_empty_comments,
        R.string.notifications_empty_action_comments,
        R.string.notifications_empty_view_reader
    )
    NotificationsTab.Subscribers -> EmptyState(
        R.string.notifications_empty_subscribers,
        R.string.notifications_empty_action_followers_likes,
        R.string.notifications_empty_view_reader
    )
    NotificationsTab.Like -> EmptyState(
        R.string.notifications_empty_likes,
        R.string.notifications_empty_action_followers_likes,
        R.string.notifications_empty_view_reader
    )
    NotificationsTab.Unread -> if (hasSelectedSite) {
        EmptyState(
            R.string.notifications_empty_unread,
            R.string.notifications_empty_action_unread,
            R.string.posts_empty_list_button
        )
    } else {
        EmptyState(R.string.notifications_empty_unread)
    }
}

/** Scrollable so pull-to-refresh still works on an empty page */
@Composable
private fun EmptyNotifications(
    @StringRes titleRes: Int,
    @StringRes subtitleRes: Int? = null,
    @StringRes buttonRes: Int? = null,
    onAction: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        if (subtitleRes != null) {
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        if (buttonRes != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = 24.dp)) {
                Text(stringResource(buttonRes))
            }
        }
    }
}

@Composable
private fun NewNotificationsPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        color = colorResource(R.color.color_primary_dark),
        shadowElevation = 2.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
            Text(
                text = stringResource(R.string.notifications_label_new_notifications),
                color = colorResource(R.color.grey_lighten_30),
                fontSize = 16.sp
            )
            Text(
                text = stringResource(R.string.notifications_label_new_notifications_subtitle),
                color = colorResource(R.color.grey_lighten_30),
                fontSize = 12.sp
            )
        }
    }
}

/** Always light, like the warning banners elsewhere in the app, so its text stays black in dark mode */
@Composable
private fun PermissionBanner(actions: NotificationsListActions) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(colorResource(R.color.warning_0))
            .clickable(onClick = actions.onPermissionBannerClick)
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.notifications_permission_off_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.Black,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.notifications_permission_fix),
            style = MaterialTheme.typography.titleSmall,
            color = colorResource(R.color.warning_60),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 48.dp)
        )
        IconButton(onClick = actions.onPermissionBannerDismiss) {
            Icon(
                Icons.Default.Close,
                contentDescription = stringResource(R.string.notifications_permission_dismiss_content_description),
                tint = Color.Black
            )
        }
    }
}

@Composable
private fun JetpackConnectContent(actions: NotificationsListActions) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.img_illustration_notifications_152dp),
            contentDescription = stringResource(R.string.content_description_person_reading_device_notification)
        )
        Text(
            text = stringResource(R.string.notifications_jetpack_connection_setup_info),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp).padding(vertical = 16.dp)
        )
        Button(onClick = actions.onJetpackSetup, modifier = Modifier.padding(bottom = 16.dp)) {
            Text(stringResource(R.string.stats_jetpack_connection_setup))
        }
        Text(
            // only "terms and conditions" is underlined, as the string's placeholders mark it
            text = htmlToAnnotatedString(
                stringResource(R.string.jetpack_connection_terms_and_conditions, "<u>", "</u>")
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clickable(onClick = actions.onJetpackTerms)
                .padding(bottom = 16.dp)
        )
        TextButton(onClick = actions.onJetpackFaq) {
            Text(stringResource(R.string.stats_jetpack_connection_faq))
        }
    }
}
