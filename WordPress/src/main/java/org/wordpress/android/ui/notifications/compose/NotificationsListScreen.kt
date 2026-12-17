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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.ui.compose.components.FilterChipTabRow
import org.wordpress.android.ui.compose.components.LoadingState
import org.wordpress.android.ui.compose.utils.htmlToAnnotatedString
import org.wordpress.android.ui.notifications.NoteRowUiModel
import org.wordpress.android.ui.notifications.NotificationsListUiState
import org.wordpress.android.ui.notifications.adapters.Filter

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

    // also reports the page shown when the screen opens, as the old tab layout did
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page -> actions.onTabSelected(tabs[page]) }
    }

    LaunchedEffect(scrollToTopRequests) {
        scrollToTopRequests.collect {
            listStates[pagerState.settledPage].animateScrollToItem(0)
        }
    }

    // scrolling the list means the user has seen it, as the old bottom bar treated it. Only a scroll that moves
    // counts: one that can't (a pull to refresh, or scrolling to the top from the top) didn't count before either,
    // and nor does the shift when new rows arrive above
    LaunchedEffect(state.hasNewNotifications, currentListState) {
        if (state.hasNewNotifications) {
            snapshotFlow {
                currentListState.takeIf { it.isScrollInProgress }
                    ?.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset }
            }.filterNotNull().distinctUntilChanged().drop(1).first()
            actions.onNewNotificationsSeen()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            NotificationsTopBar(
                isLoggedIn = hostState.isLoggedIn,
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
    onMarkAllRead: () -> Unit,
    actions: NotificationsListActions,
) {
    var isMenuShown by remember { mutableStateOf(false) }
    TopAppBar(
        windowInsets = WindowInsets(0),
        title = { Text(stringResource(R.string.notifications_screen_title)) },
        actions = {
            if (isLoggedIn) {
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
                            leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
                            onClick = {
                                isMenuShown = false
                                onMarkAllRead()
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.notification_settings)) },
                            leadingIcon = {
                                Icon(painterResource(R.drawable.ic_cog_white_24dp), contentDescription = null)
                            },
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
    val rows = remember(state.rows, tab) { state.rowsFor(tab.filter) }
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
            !state.isLoaded || state.isRefreshing -> LoadingState()
            else -> EmptyNotifications(tab.emptyState(hostState.hasSelectedSite)) { actions.onEmptyAction(tab) }
        }
    }
}

private class FirstKeyHolder(var key: String?)

@Composable
private fun NotificationsList(
    rows: List<NoteRowUiModel>,
    listState: LazyListState,
    onNoteClick: (NoteRowUiModel) -> Unit,
    onActionClick: (NoteRowUiModel) -> Unit,
) {
    // keyed rows keep the old first row in place when new ones arrive above it; the old list stayed at the top,
    // showing them, so a list at the top stays there. Read without observing, so scrolling doesn't recompose this.
    val firstKey = rows.firstOrNull()?.noteId
    val previousFirstKey = remember { FirstKeyHolder(firstKey) }
    if (firstKey != previousFirstKey.key) {
        val isAtTop = Snapshot.withoutReadObservation {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
        if (isAtTop) listState.requestScrollToItem(0)
        previousFirstKey.key = firstKey
    }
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
private fun EmptyNotifications(empty: EmptyState, onAction: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(empty.titleRes),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        empty.subtitleRes?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        empty.buttonRes?.let {
            Button(onClick = onAction, modifier = Modifier.padding(top = 24.dp)) {
                Text(stringResource(it))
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
