package org.wordpress.android.ui.reader.saved

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.RequestCodes
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.main.ChooseSiteActivity
import org.wordpress.android.ui.main.WPMainActivity
import org.wordpress.android.ui.mysite.SelectedSiteRepository
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.ReaderActivityLauncher
import org.wordpress.android.ui.reader.LocalReaderPostPaneHost
import org.wordpress.android.ui.reader.feedImageWidth
import org.wordpress.android.ui.reader.findPostPaneHost
import org.wordpress.android.ui.reader.openPostInPaneOr
import org.wordpress.android.ui.reader.handleCommonReaderNavigationEvent
import org.wordpress.android.ui.reader.comments.ThreadedCommentsActionSource
import org.wordpress.android.ui.reader.repository.ReaderPostListRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.utils.ReaderLayoutPreference
import org.wordpress.android.ui.reader.viewmodels.ReaderPostListEmptyButton
import org.wordpress.android.ui.reader.viewmodels.ReaderPostListItem
import org.wordpress.android.ui.reader.viewmodels.ReaderPostListUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderViewModel
import org.wordpress.android.ui.reader.views.compose.MeasureOnLayoutComposeView
import org.wordpress.android.ui.reader.views.compose.ReaderScrollingFeed
import org.wordpress.android.ui.reader.views.compose.postlist.ReaderGalleryPostListScreen
import org.wordpress.android.ui.reader.views.compose.postlist.ReaderPostListActions
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.util.SnackbarItem
import org.wordpress.android.util.SnackbarSequencer
import uniffi.wp_api.ReaderSavedKey
import uniffi.wp_mobile.ReaderSavedListItem
import javax.inject.Inject

/**
 * The Saved tab once saves are synced with the account. See [ReaderSavedPostsViewModel].
 */
@AndroidEntryPoint
class ReaderSavedPostsFragment : Fragment(), WPMainActivity.OnScrollToTopListener, ReaderScrollingFeed {
    @Inject
    lateinit var readerPostListRepository: ReaderPostListRepository

    @Inject
    lateinit var readerTracker: ReaderTracker

    @Inject
    lateinit var snackbarSequencer: SnackbarSequencer

    private val viewModel: ReaderSavedPostsViewModel by viewModels()
    @Inject
    lateinit var layoutPreference: ReaderLayoutPreference

    private val listState = LazyListState()
    private val gridState = LazyStaggeredGridState()
    private var isGalleryShown by mutableStateOf(false)

    // so the Reader's top bar hides with the list, as it does for the other feeds
    override val feedListState: ScrollableState get() = if (isGalleryShown) gridState else listState

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val actions = ReaderSavedPostsActions(
            onRefresh = viewModel::refresh,
            onLoadMore = viewModel::loadMore,
            onEmptyStateButtonClicked = ::onEmptyStateButtonClicked
        )
        // the gallery shows the saved posts' cards as the Reader's other post lists do
        val galleryActions = ReaderPostListActions(
            onRefresh = actions.onRefresh,
            onLoadMore = actions.onLoadMore,
            onEmptyStateButtonClicked = actions.onEmptyStateButtonClicked
        )
        val paneHost = findPostPaneHost()
        return MeasureOnLayoutComposeView(requireContext(), {
            AppThemeM3 {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val isGallery by layoutPreference.isGallery.collectAsStateWithLifecycle()
                SideEffect { isGalleryShown = isGallery }
                CompositionLocalProvider(LocalReaderPostPaneHost provides paneHost) {
                    if (isGallery) {
                        ReaderGalleryPostListScreen(
                            uiState = remember(uiState) { uiState.toPostListUiState() },
                            gridState = gridState,
                            actions = galleryActions,
                            canLoadMore = uiState.hasMore
                        )
                    } else {
                        ReaderSavedPostsScreen(uiState = uiState, listState = listState, actions = actions)
                    }
                }
            }
        })
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
        // the post's actions, shared with the Reader's other post lists
        viewModel.navigationEvents.observe(viewLifecycleOwner) { event ->
            event.applyIfNotHandled {
                handleCommonReaderNavigationEvent(this, ReaderTracker.SOURCE_SAVED, readerTracker)
            }
        }
        viewModel.snackbarEvents.observe(viewLifecycleOwner) { event ->
            event.applyIfNotHandled { showSnackbar(this) }
        }
        // the images are sized as in the Reader's other post lists
        val photonWidth = feedImageWidth()
        viewModel.start(photonWidth, (photonWidth / FEATURED_IMAGE_ASPECT_RATIO).toInt())
    }

    // the site picker a reblog opens, through the post actions shared with the Reader's other lists
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RequestCodes.SITE_PICKER && resultCode == Activity.RESULT_OK && data != null) {
            val siteLocalId = data.getIntExtra(ChooseSiteActivity.KEY_SITE_LOCAL_ID, SelectedSiteRepository.UNAVAILABLE)
            viewModel.onReblogSiteSelected(siteLocalId)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    /** Catches up with a post shown in the Reader's pane beside this list, which doesn't pause the list */
    fun onPostPaneChanged() {
        if (isResumed) viewModel.onResume()
    }

    override fun onScrollToTop() {
        if (isGalleryShown) gridState.requestScrollToItem(0) else listState.requestScrollToItem(0)
    }

    private fun ReaderSavedPostsViewModel.UiState.toPostListUiState() = ReaderPostListUiState(
        items = posts.map { ReaderPostListItem.Post(it.card, key = it.item.key.stableKey()) },
        isRefreshing = isRefreshing,
        isLoadingMore = isLoadingMore,
        canPullToRefresh = true,
        emptyState = emptyState(this)
    )

    private fun handleEvent(event: ReaderSavedPostsViewModel.Event) {
        when (event) {
            is ReaderSavedPostsViewModel.Event.OpenItem -> openItem(event.item)
            is ReaderSavedPostsViewModel.Event.OpenComments -> ReaderActivityLauncher.showReaderComments(
                requireContext(),
                event.blogId,
                event.postId,
                ThreadedCommentsActionSource.READER_POST_CARD.sourceDescription
            )
            // only an item with a post can be saved again
            is ReaderSavedPostsViewModel.Event.Unsaved -> showMessage(
                R.string.reader_saved_post_removed,
                R.string.undo.takeIf { event.item.post != null }
            ) { viewModel.onUndoUnsave(event.item) }
            ReaderSavedPostsViewModel.Event.RequestFailed -> showMessage(R.string.reader_error_request_failed_title)
            ReaderSavedPostsViewModel.Event.NoNetwork -> showMessage(R.string.error_network_connection)
            is ReaderSavedPostsViewModel.Event.ScrollTo -> if (isGalleryShown) {
                gridState.requestScrollToItem(event.index)
            } else {
                listState.requestScrollToItem(event.index)
            }
            ReaderSavedPostsViewModel.Event.TooManySaves -> showMessage(R.string.reader_saved_posts_limit_reached)
            is ReaderSavedPostsViewModel.Event.Reblog ->
                handleCommonReaderNavigationEvent(event.target, ReaderTracker.SOURCE_SAVED, readerTracker)
            ReaderSavedPostsViewModel.Event.ReblogFailed -> showMessage(R.string.reader_reblog_error)
            ReaderSavedPostsViewModel.Event.ReblogPrivatePost -> showMessage(R.string.reader_reblog_private_post)
            ReaderSavedPostsViewModel.Event.LoadMoreFailed ->
                showMessage(R.string.reader_error_request_failed_title, R.string.retry, viewModel::loadMore)
        }
    }

    private fun openItem(item: ReaderSavedListItem) {
        val context = requireContext()
        val ids = item.postIds()
        if (ids != null) {
            openPostInPaneOr(ids.blogId, ids.postId, ids.isFeed) {
                ReaderActivityLauncher.showReaderPostDetail(
                    context = context,
                    isFeed = ids.isFeed,
                    blogId = ids.blogId,
                    postId = ids.postId,
                    directOperation = null,
                    isRelatedPost = false
                )
            }
        } else {
            // a page saved by URL, or a feed's post without its feed
            ReaderActivityLauncher.openUrl(context, item.post?.identity?.url ?: (item.key as? ReaderSavedKey.Url)?.url)
        }
    }

    private fun onEmptyStateButtonClicked(button: ReaderPostListEmptyButton) {
        val path = when (button) {
            ReaderPostListEmptyButton.DISCOVER -> ReaderTag.DISCOVER_PATH
            ReaderPostListEmptyButton.FOLLOWED -> ReaderTag.FOLLOWING_PATH
        }
        val readerViewModel = ViewModelProvider(requireParentFragment())[ReaderViewModel::class.java]
        viewLifecycleOwner.lifecycleScope.launch {
            readerViewModel.updateSelectedContent(readerPostListRepository.getTagFromEndpointOrDefault(path))
        }
    }

    // not important, so the next message replaces it and several unsaves in a row don't hold back each other's Undo
    private fun showMessage(stringRes: Int, actionRes: Int? = null, onAction: () -> Unit = {}) = showSnackbar(
        SnackbarMessageHolder(
            UiStringRes(stringRes),
            actionRes?.let { UiStringRes(it) },
            onAction,
            isImportant = false
        )
    )

    private fun showSnackbar(holder: SnackbarMessageHolder) {
        snackbarSequencer.enqueue(
            SnackbarItem(
                SnackbarItem.Info(
                    view = snackbarParent(),
                    textRes = holder.message,
                    duration = holder.duration,
                    isImportant = holder.isImportant
                ),
                holder.buttonTitle?.let { SnackbarItem.Action(it) { holder.buttonAction() } }
            )
        )
    }

    // the main activity's coordinator, which sits above the bottom navigation
    private fun snackbarParent(): View = requireActivity().findViewById(R.id.coordinator) ?: requireView()

    companion object {
        private const val FEATURED_IMAGE_ASPECT_RATIO = 16 / 9f
    }
}
