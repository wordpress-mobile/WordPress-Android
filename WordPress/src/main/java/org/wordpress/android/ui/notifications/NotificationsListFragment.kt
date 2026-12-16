package org.wordpress.android.ui.notifications

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.EventBus
import org.wordpress.android.analytics.AnalyticsTracker.NOTIFICATIONS_SELECTED_FILTER
import org.wordpress.android.analytics.AnalyticsTracker.Stat.APP_REVIEWS_EVENT_INCREMENTED_BY_CHECKING_NOTIFICATION
import org.wordpress.android.analytics.AnalyticsTracker.Stat.NOTIFICATIONS_INLINE_ACTION_TAPPED
import org.wordpress.android.analytics.AnalyticsTracker.Stat.NOTIFICATIONS_MARK_ALL_READ_TAPPED
import org.wordpress.android.analytics.AnalyticsTracker.Stat.NOTIFICATION_MENU_TAPPED
import org.wordpress.android.analytics.AnalyticsTracker.Stat.NOTIFICATION_TAPPED_SEGMENTED_CONTROL
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.push.GCMMessageHandler
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.JetpackConnectionSource.NOTIFICATIONS
import org.wordpress.android.ui.JetpackConnectionWebViewActivity
import org.wordpress.android.ui.PagePostCreationSourcesDetail.POST_FROM_NOTIFS_EMPTY_VIEW
import org.wordpress.android.ui.RequestCodes
import org.wordpress.android.ui.WPWebViewActivity
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.jetpackrestconnection.JetpackRestConnectionActivity
import org.wordpress.android.ui.jetpackrestconnection.JetpackRestConnectionViewModel
import org.wordpress.android.ui.main.WPMainActivity
import org.wordpress.android.ui.main.WPMainActivity.OnScrollToTopListener
import org.wordpress.android.ui.main.WPMainNavigationView.PageType
import org.wordpress.android.ui.mysite.jetpackbadge.JetpackPoweredBottomSheetFragment
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsUnseenStatus
import org.wordpress.android.ui.notifications.compose.NotificationsHostState
import org.wordpress.android.ui.notifications.compose.NotificationsListActions
import org.wordpress.android.ui.notifications.compose.NotificationsListScreen
import org.wordpress.android.ui.notifications.compose.NotificationsTab
import org.wordpress.android.ui.notifications.services.NotificationsUpdateServiceStarter
import org.wordpress.android.ui.notifications.services.NotificationsUpdateServiceStarter.IS_TAPPED_ON_NOTIFICATION
import org.wordpress.android.ui.notifications.utils.NotificationsActions
import org.wordpress.android.ui.reader.ReaderActivityLauncher
import org.wordpress.android.ui.reader.comments.ThreadedCommentsActionSource
import org.wordpress.android.ui.reader.views.compose.MeasureOnLayoutComposeView
import org.wordpress.android.ui.stats.StatsConnectJetpackActivity
import org.wordpress.android.util.NetworkUtils
import org.wordpress.android.util.PermissionUtils
import org.wordpress.android.util.WPPermissionUtils
import org.wordpress.android.util.WPPermissionUtils.NOTIFICATIONS_PERMISSION_REQUEST_CODE
import org.wordpress.android.util.WPUrlUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.observeEvent
import org.wordpress.android.widgets.AppReviewManager.incrementInteractions
import javax.inject.Inject

@AndroidEntryPoint
class NotificationsListFragment : Fragment(), OnScrollToTopListener {
    @Inject
    lateinit var accountStore: AccountStore

    @Inject
    lateinit var analyticsTrackerWrapper: AnalyticsTrackerWrapper

    @Inject
    lateinit var gcmMessageHandler: GCMMessageHandler

    private val viewModel: NotificationsListViewModel by viewModels()

    private var hostState by mutableStateOf(NotificationsHostState())
    private val scrollToTopRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val selectedSite: SiteModel?
        get() = (activity as? WPMainActivity)?.selectedSite

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        MeasureOnLayoutComposeView(requireContext(), content = {
            AppThemeM3 {
                val state by viewModel.uiState.collectAsState()
                NotificationsListScreen(
                    state = state,
                    hostState = hostState,
                    scrollToTopRequests = scrollToTopRequests,
                    actions = screenActions
                )
            }
        })

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel.start()
        viewModel.showJetpackPoweredBottomSheet.observeEvent(viewLifecycleOwner) {
            JetpackPoweredBottomSheetFragment
                .newInstance(it, PageType.NOTIFS)
                .show(childFragmentManager, JetpackPoweredBottomSheetFragment.TAG)
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.shareEvents.collect { notification ->
                    ActivityLauncher.openShareIntent(requireContext(), notification.url, notification.title)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        EventBus.getDefault().post(NotificationsUnseenStatus(false))
        val isLoggedIn = accountStore.hasAccessToken()
        hostState = NotificationsHostState(
            isLoggedIn = isLoggedIn,
            hasSelectedSite = selectedSite != null,
            showPermissionBanner = shouldShowPermissionBanner()
        )
        if (isLoggedIn) {
            fetchRemoteNotes()
        }
    }

    private fun fetchRemoteNotes() {
        val isOnline = NetworkUtils.isNetworkAvailable(activity)
        viewModel.onRefreshStarted(isFetching = isOnline)
        if (isOnline) {
            NotificationsUpdateServiceStarter.startService(activity)
        }
    }

    private fun shouldShowPermissionBanner(): Boolean {
        val hasPermission = PermissionUtils.checkNotificationsPermission(activity)
        if (hasPermission) {
            // Reset the dismissal, so the warning can show again if the permission is turned off later
            viewModel.resetNotificationsPermissionWarningDismissState()
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission &&
                !viewModel.isNotificationsPermissionsWarningDismissed
    }

    private val screenActions = NotificationsListActions(
        onTabSelected = { tab ->
            analyticsTrackerWrapper.track(
                NOTIFICATION_TAPPED_SEGMENTED_CONTROL,
                mapOf(NOTIFICATIONS_SELECTED_FILTER to tab.filter.toString())
            )
        },
        onRefresh = { fetchRemoteNotes() },
        onNoteClick = { row, tab -> onNoteClick(row.noteId, tab) },
        onInlineActionClick = { row ->
            row.action?.let { action ->
                analyticsTrackerWrapper.track(
                    NOTIFICATIONS_INLINE_ACTION_TAPPED,
                    mapOf(KEY_INLINE_ACTION to action.analyticsName())
                )
            }
            viewModel.onInlineActionTapped(row)
        },
        // lambdas rather than references: this is built before the fragment can reach its ViewModel
        onSearchOpen = { viewModel.onSearchOpened() },
        onSearchClose = { viewModel.onSearchClosed() },
        onQueryChange = { viewModel.onQueryChanged(it) },
        onMenuOpened = { analyticsTrackerWrapper.track(NOTIFICATION_MENU_TAPPED) },
        onMarkAllRead = { tab ->
            analyticsTrackerWrapper.track(NOTIFICATIONS_MARK_ALL_READ_TAPPED)
            viewModel.markNoteAsRead(requireContext(), viewModel.notesFor(tab.filter))
        },
        onSettings = { ActivityLauncher.viewNotificationsSettings(activity) },
        onEmptyAction = { onEmptyAction(it) },
        onNewNotificationsSeen = { clearPendingNotifications() },
        onPermissionBannerClick = { requestNotificationsPermission() },
        onPermissionBannerDismiss = {
            viewModel.onNotificationsPermissionWarningDismissed()
            hostState = hostState.copy(showPermissionBanner = false)
        },
        onJetpackSetup = { startJetpackConnection() },
        onJetpackTerms = {
            WPWebViewActivity.openURL(requireContext(), WPUrlUtils.buildTermsOfServiceUrl(context))
        },
        onJetpackFaq = { WPWebViewActivity.openURL(requireContext(), StatsConnectJetpackActivity.FAQ_URL) },
    )

    private fun onNoteClick(noteId: String, tab: NotificationsTab) {
        if (!isAdded || noteId.isEmpty()) {
            return
        }
        incrementInteractions(APP_REVIEWS_EVENT_INCREMENTED_BY_CHECKING_NOTIFICATION)
        viewModel.openNote(
            noteId,
            { siteId, postId, commentId ->
                activity?.let {
                    ReaderActivityLauncher.showReaderComments(
                        it,
                        siteId,
                        postId,
                        commentId,
                        ThreadedCommentsActionSource.COMMENT_NOTIFICATION.sourceDescription
                    )
                }
            },
            {
                openNoteForReply(
                    activity,
                    noteId,
                    shouldShowKeyboard = false,
                    replyText = null,
                    filter = tab.filter,
                    isTappedFromPushNotification = false,
                    searchQuery = viewModel.uiState.value.query
                )
            }
        )
    }

    private fun onEmptyAction(tab: NotificationsTab) {
        if (!accountStore.hasAccessToken()) {
            ActivityLauncher.showSignInForResult(activity)
            return
        }
        if (tab == NotificationsTab.Unread) {
            selectedSite?.let {
                ActivityLauncher.addNewPostForResult(activity, it, false, POST_FROM_NOTIFS_EMPTY_VIEW, -1, null)
            }
        } else {
            (activity as? WPMainActivity)?.setReaderPageActive()
        }
    }

    /** The new notes have been seen: clears the pill, the tab badge and the notes in the system tray */
    private fun clearPendingNotifications() {
        viewModel.onNewNotificationsSeen()
        EventBus.getDefault().post(NotificationsUnseenStatus(false))
        val context = activity ?: return
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                NotificationsActions.updateNotesSeenTimestamp()
                gcmMessageHandler.removeAllNotifications(context)
            }
        }
    }

    private fun requestNotificationsPermission() {
        val isAlwaysDenied = WPPermissionUtils.isPermissionAlwaysDenied(
            requireActivity(),
            Manifest.permission.POST_NOTIFICATIONS
        )
        if (isAlwaysDenied) {
            NotificationsPermissionBottomSheetFragment().show(
                parentFragmentManager,
                NotificationsPermissionBottomSheetFragment.TAG
            )
        } else {
            @Suppress("DEPRECATION")
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATIONS_PERMISSION_REQUEST_CODE)
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        WPPermissionUtils.setPermissionListAsked(
            requireActivity(),
            requestCode,
            permissions,
            grantResults,
            false
        )
        viewModel.resetNotificationsPermissionWarningDismissState()
    }

    /** WPMainActivity forwards the detail's result here, since the detail is started for the activity's result */
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RequestCodes.NOTE_DETAIL && resultCode == Activity.RESULT_OK) {
            val noteId = data?.getStringExtra(NOTE_MODERATE_ID_EXTRA)
            val newStatus = data?.getStringExtra(NOTE_MODERATE_STATUS_EXTRA)
            if (!noteId.isNullOrBlank() && !newStatus.isNullOrBlank()) {
                viewModel.onModerationResult(noteId, CommentStatus.fromString(newStatus))
            }
        }
    }

    private fun startJetpackConnection() {
        val site = selectedSite ?: return
        if (JetpackRestConnectionViewModel.canInitiateJetpackRestConnection(site)) {
            JetpackRestConnectionActivity.startJetpackRestConnectionFlow(
                requireActivity(),
                JetpackRestConnectionViewModel.ConnectionSource.NOTIFS
            )
        } else {
            JetpackConnectionWebViewActivity.startJetpackConnectionFlow(activity, NOTIFICATIONS, site, false)
        }
    }

    override fun onScrollToTop() {
        if (isAdded) {
            clearPendingNotifications()
            scrollToTopRequests.tryEmit(Unit)
        }
    }

    companion object {
        const val NOTE_ID_EXTRA = "noteId"
        const val NOTE_INSTANT_REPLY_EXTRA = "instantReply"
        const val NOTE_PREFILLED_REPLY_EXTRA = "prefilledReplyText"
        const val NOTE_MODERATE_ID_EXTRA = "moderateNoteId"
        const val NOTE_MODERATE_STATUS_EXTRA = "moderateNoteStatus"
        const val NOTE_CURRENT_LIST_FILTER_EXTRA = "currentFilter"
        const val NOTE_SEARCH_QUERY_EXTRA = "searchQuery"
        private const val KEY_INLINE_ACTION = "inline_action"

        fun newInstance(): NotificationsListFragment = NotificationsListFragment()

        /** The values the inline-action event has always reported, from the classes that once modelled the taps */
        private fun NoteRowAction.analyticsName() = when (this) {
            is NoteRowAction.LikeComment -> "LikeCommentButtonTapped"
            is NoteRowAction.LikePost -> "LikePostButtonTapped"
            is NoteRowAction.Share -> "SharePostButtonTapped"
        }

        @JvmStatic
        @JvmOverloads
        @Suppress("LongParameterList")
        fun openNoteForReply(
            activity: Activity?,
            noteId: String?,
            shouldShowKeyboard: Boolean,
            replyText: String?,
            filter: Filter?,
            isTappedFromPushNotification: Boolean,
            searchQuery: String? = null
        ) {
            if (noteId == null || activity == null || activity.isFinishing) {
                return
            }
            val detailIntent = Intent(activity, NotificationsDetailActivity::class.java)
            detailIntent.putExtra(NOTE_ID_EXTRA, noteId)
            detailIntent.putExtra(NOTE_INSTANT_REPLY_EXTRA, shouldShowKeyboard)
            if (!replyText.isNullOrEmpty()) {
                detailIntent.putExtra(NOTE_PREFILLED_REPLY_EXTRA, replyText)
            }
            detailIntent.putExtra(NOTE_CURRENT_LIST_FILTER_EXTRA, filter)
            if (!searchQuery.isNullOrBlank()) {
                detailIntent.putExtra(NOTE_SEARCH_QUERY_EXTRA, searchQuery)
            }
            detailIntent.putExtra(IS_TAPPED_ON_NOTIFICATION, isTappedFromPushNotification)
            @Suppress("DEPRECATION")
            activity.startActivityForResult(detailIntent, RequestCodes.NOTE_DETAIL)
        }
    }
}
