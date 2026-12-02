package org.wordpress.android.ui.engagement

import androidx.annotation.StringRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.modules.APPLICATION_SCOPE
import org.wordpress.android.ui.engagement.BottomSheetAction.HideBottomSheet
import org.wordpress.android.ui.engagement.BottomSheetAction.ShowBottomSheet
import org.wordpress.android.ui.engagement.BottomSheetUiState.UserProfileUiState
import org.wordpress.android.ui.engagement.EngagedListNavigationEvent.OpenUserProfileBottomSheet.UserProfile
import org.wordpress.android.ui.engagement.EngagementNavigationSource.LIKE_NOTIFICATION_LIST
import org.wordpress.android.ui.engagement.EngagementNavigationSource.LIKE_READER_LIST
import org.wordpress.android.ui.engagement.EngagementNavigationSource.LIKE_STATS_LIST
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.repository.ReaderBlogRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.AlreadyRunning
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.NoNetwork
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.RequestFailed
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.FollowStatusChanged
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Success
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.util.analytics.AnalyticsUtilsWrapper
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.ResourceProvider
import javax.inject.Inject
import javax.inject.Named

class UserProfileViewModel @Inject constructor(
    private val resourceProvider: ResourceProvider,
    private val analyticsUtilsWrapper: AnalyticsUtilsWrapper,
    private val accountStore: AccountStore,
    private val readerBlogTableWrapper: ReaderBlogTableWrapper,
    private val readerBlogRepository: ReaderBlogRepository,
    private val readerSiteFollowUseCase: ReaderSiteFollowUseCase,
    @Named(APPLICATION_SCOPE) private val applicationScope: CoroutineScope
) : ViewModel() {
    private val _onBottomSheetAction = MutableLiveData<Event<BottomSheetAction>>()
    val onBottomSheetAction: LiveData<Event<BottomSheetAction>> = _onBottomSheetAction

    private val _bottomSheetUiState = MutableLiveData<BottomSheetUiState>()
    val bottomSheetUiState: LiveData<BottomSheetUiState> = _bottomSheetUiState

    private val _snackbarEvents = MutableLiveData<Event<SnackbarMessageHolder>>()
    val snackbarEvents: LiveData<Event<SnackbarMessageHolder>> = _snackbarEvents

    /** Whether a profile is on screen, so a failure is only reported to the card that asked for it. */
    private var isProfileVisible = false

    fun onBottomSheetOpen(
        userProfile: UserProfile,
        onClick: ((siteId: Long, siteUrl: String, source: String) -> Unit)?,
        source: EngagementNavigationSource?
    ) {
        _bottomSheetUiState.value = with(userProfile) {
            UserProfileUiState(
                userAvatarUrl = userAvatarUrl,
                blavatarUrl = blavatarUrl,
                userName = userName,
                userLogin = userLogin,
                userBio = userBio,
                siteTitle = if (siteTitle.isBlank()) {
                    resourceProvider.getString(R.string.user_profile_untitled_site)
                } else {
                    siteTitle
                },
                siteUrl = siteUrl,
                siteId = siteId,
                onSiteClickListener = onClick,
                blogPreviewSource = source?.let {
                    when (it) {
                        LIKE_NOTIFICATION_LIST -> ReaderTracker.SOURCE_NOTIF_LIKE_LIST_USER_PROFILE
                        LIKE_READER_LIST -> ReaderTracker.SOURCE_READER_LIKE_LIST_USER_PROFILE
                        LIKE_STATS_LIST -> ReaderTracker.SOURCE_STATS_LIKE_LIST_USER_PROFILE
                    }
                } ?: ReaderTracker.SOURCE_USER_PROFILE_UNKNOWN,
                subscription = subscriptionUiState(userId, siteId, siteUrl)
            )
        }
        analyticsUtilsWrapper.trackUserProfileShown(EngagementNavigationSource.getSourceDescription(source))
        isProfileVisible = true
        _onBottomSheetAction.value = Event(ShowBottomSheet)
    }

    fun onBottomSheetCancelled() {
        isProfileVisible = false
        _onBottomSheetAction.value = Event(HideBottomSheet)
    }

    /**
     * Subscribing means subscribing to the liker's blog, so a liker who has none -- someone who is not a
     * WordPress.com user, or whose account carries no preferred blog -- has nothing to subscribe to and gets no
     * button rather than a dead one. A liker whose preferred blog has a url but no WordPress.com id cannot be
     * subscribed to by id, so they get none either, and neither does your own profile: see [isCurrentUser].
     *
     * The subscription state is the Reader's own: it is read from the followed-sites table the Reader keeps, which
     * is the same source its Subscribe buttons use.
     */
    private fun subscriptionUiState(userId: Long, blogId: Long, siteUrl: String): SubscriptionUiState? =
        if (blogId == NO_BLOG_ID || siteUrl.isBlank() || isCurrentUser(userId)) {
            null
        } else {
            SubscriptionUiState(isSubscribed = readerBlogTableWrapper.isSiteFollowed(blogId, NO_FEED_ID))
        }

    /**
     * WordPress.com refuses a subscription to a blog of your own, so your own profile -- which the likes list
     * shows like any other liker's once you have liked the post yourself -- gets no button rather than one that
     * can only fail.
     *
     * An account with no WordPress.com user id reports 0, and so does a liker who is not a WordPress.com user, so
     * neither is read as a match for the other.
     */
    private fun isCurrentUser(userId: Long): Boolean {
        val currentUserId = accountStore.account?.userId ?: NO_USER_ID
        return currentUserId != NO_USER_ID && currentUserId == userId
    }

    /**
     * Toggles the subscription to the open profile's blog. The use case reports the change before the request
     * goes out and again once it has settled, reverting itself if it failed, so the button follows the tap
     * immediately and goes back on its own if the server disagrees.
     *
     * The button is disabled for the whole toggle rather than only until the use case's last report, because the
     * Reader does not hold the subscription until the site has been cached, which happens after that report. A
     * tap in between would be read off the table and go the wrong way.
     */
    fun onSubscribeClick() {
        val state = _bottomSheetUiState.value as? UserProfileUiState ?: return
        if (state.subscription?.isEnabled != true) return
        val param = ReaderSiteFollowUseCase.Param(
            blogId = state.siteId,
            feedId = NO_FEED_ID,
            blogName = state.siteTitle
        )
        viewModelScope.launch {
            readerSiteFollowUseCase.toggleFollow(param, state.blogPreviewSource).collect { followState ->
                when (followState) {
                    is FollowStatusChanged -> updateSubscription(followState.blogId) {
                        it.copy(isSubscribed = followState.following, isEnabled = false)
                    }
                    is Success -> cacheBlogIfUnknown(state.siteId, state.siteUrl)
                    is NoNetwork -> showSnackbar(R.string.error_network_connection)
                    is RequestFailed -> showSnackbar(R.string.reader_error_request_failed_title)
                    // AlreadyRunning leaves the in-flight request to report for itself.
                    is AlreadyRunning -> Unit
                }
            }
            updateSubscription(param.blogId) { it.copy(isEnabled = true) }
        }
    }

    /**
     * The Reader records a subscription as a flag on a site it already holds, and it only holds the sites it has
     * fetched or that the user already subscribes to. A liker's blog is usually neither, so the flag has nowhere
     * to be written and the subscription is forgotten the moment the card closes -- until the Reader next syncs
     * its subscriptions. Fetching the site gives the Reader a row for it, carrying the subscription the server
     * has just recorded.
     *
     * Nothing is fetched for a site the Reader already holds, which is every site an unsubscribe can apply to:
     * the button only offers one for a subscription it read out of that same table.
     *
     * The fetch belongs to the application rather than to this view model, which dies with the likes list: a
     * subscribe followed by leaving the list would otherwise cancel the fetch, and the Reader would be left
     * without the row that carries the subscription until its next sync. Only the wait for it is scoped here,
     * so closing the card ends the wait and leaves the write running. Waiting at all is what keeps the button
     * disabled until the Reader holds the subscription, which is what the next tap reads its direction from.
     */
    private suspend fun cacheBlogIfUnknown(blogId: Long, blogUrl: String) {
        applicationScope.launch {
            if (readerBlogTableWrapper.getBlogInfo(blogId) == null) {
                readerBlogRepository.fetchSiteInfo(blogId, NO_FEED_ID, blogUrl)
            }
        }.join()
    }

    /**
     * The sheet is reused for every liker, so a report is only applied while the profile it belongs to is still
     * the one on screen -- otherwise closing the sheet mid-request and opening another liker would move the
     * first one's state onto the second.
     */
    private fun updateSubscription(blogId: Long, change: (SubscriptionUiState) -> SubscriptionUiState) {
        val state = _bottomSheetUiState.value as? UserProfileUiState ?: return
        val subscription = state.subscription.takeIf { state.siteId == blogId } ?: return
        _bottomSheetUiState.value = state.copy(subscription = change(subscription))
    }

    /**
     * A failure is only worth reporting while the profile it belongs to is open: the request outlives the sheet,
     * so an error raised after it closed would otherwise be held until the next liker is opened and shown on
     * their card instead.
     */
    private fun showSnackbar(@StringRes messageResId: Int) {
        if (!isProfileVisible) return
        _snackbarEvents.value = Event(SnackbarMessageHolder(UiStringRes(messageResId)))
    }

    companion object {
        const val USER_PROFILE_VM_KEY = "USER_PROFILE_VIEW_MODEL_KEY"

        /** A liker with no preferred blog: there is nothing to subscribe to. */
        private const val NO_BLOG_ID = 0L

        /** Likers are addressed by blog id; a like never comes from an external feed. */
        private const val NO_FEED_ID = 0L

        /** No WordPress.com account, or a liker who has none. */
        private const val NO_USER_ID = 0L
    }
}
