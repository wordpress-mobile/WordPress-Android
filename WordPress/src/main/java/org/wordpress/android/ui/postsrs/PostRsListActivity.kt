package org.wordpress.android.ui.postsrs

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.ActivityNavigator
import org.wordpress.android.ui.PagePostCreationSourcesDetail
import org.wordpress.android.ui.blaze.BlazeFlowSource
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.main.BaseAppCompatActivity
import org.wordpress.android.ui.postsrs.screens.PostRsListScreen
import org.wordpress.android.ui.reader.ReaderActivityLauncher
import org.wordpress.android.ui.reader.ReaderPostPagerActivity.DirectOperation
import org.wordpress.android.ui.rs.RsConfirmationDialogState
import org.wordpress.android.util.ToastUtils
import org.wordpress.android.util.extensions.getSerializableExtraCompat
import org.wordpress.android.util.extensions.setContent
import javax.inject.Inject

@AndroidEntryPoint
class PostRsListActivity : BaseAppCompatActivity() {
    @Inject
    lateinit var activityNavigator: ActivityNavigator

    private val viewModel: PostRsListViewModel by viewModels()

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.refreshAllTabs()
        }
    }

    @Suppress("LongMethod")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialTab = intent.getSerializableExtraCompat<PostRsListTab>(EXTRA_INITIAL_TAB)
            ?: PostRsListTab.PUBLISHED

        observeEvents()

        setContent {
            val tabStates by viewModel.tabStates.collectAsState()
            val isSearchActive by viewModel.isSearchActive.collectAsState()
            val isOpeningPost by viewModel.isOpeningPost.collectAsState()
            val searchQuery by viewModel.searchQuery.collectAsState()
            val authorFilter by viewModel.authorFilter.collectAsState()
            val confirmation by viewModel.pendingConfirmation.collectAsState()
            val density by viewModel.density.collectAsState()
            val localDrafts by viewModel.localDrafts.collectAsState()
            AppThemeM3 {
                PostRsListScreen(
                    tabStates = tabStates,
                    isSearchActive = isSearchActive,
                    isOpeningPost = isOpeningPost,
                    searchQuery = searchQuery,
                    authorFilter = authorFilter,
                    isAuthorFilterSupported = viewModel.isAuthorFilterSupported,
                    avatarUrl = viewModel.avatarUrl,
                    confirmationDialog = RsConfirmationDialogState(
                        pending = confirmation,
                        onConfirm = viewModel::onConfirmPendingAction,
                        onDismiss = viewModel::onDismissPendingAction
                    ),
                    snackbarMessages = viewModel.snackbarMessages,
                    revealRequests = viewModel.revealRequests,
                    onSearchOpen = viewModel::onSearchOpen,
                    onSearchQueryChanged = viewModel::onSearchQueryChanged,
                    onSearchClose = viewModel::onSearchClose,
                    onAuthorFilterChanged = viewModel::onAuthorFilterChanged,
                    onInitTab = viewModel::initTab,
                    onTabChanged = viewModel::onTabChanged,
                    onRefreshTab = { tab -> viewModel.refreshTab(tab, isUserRefresh = true) },
                    onLoadMore = viewModel::loadMorePosts,
                    onNavigateBack = { onBackPressedDispatcher.onBackPressed() },
                    onPostClick = viewModel::openPost,
                    onPostMenuAction = viewModel::onPostMenuAction,
                    onCreatePost = viewModel::createNewPost,
                    onRowsVisible = viewModel::onRowsVisible,
                    onDensityToggled = viewModel::onDensityToggled,
                    onCancelOpeningPost = viewModel::cancelOpeningPost,
                    density = density,
                    localDrafts = localDrafts,
                    onOpenLocalDraft = viewModel::openLocalDraft,
                    onRetryLocalDraft = viewModel::retryLocalDraft,
                    onDeleteLocalDraft = viewModel::deleteLocalDraft,
                    initialTab = initialTab,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onScreenVisible()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onScreenHidden()
    }

    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect { event -> handleEvent(event) }
            }
        }
    }

    @Suppress("LongMethod")
    private fun handleEvent(event: PostRsListEvent) {
        when (event) {
            is PostRsListEvent.EditPost ->
                ActivityLauncher.editPostOrPageForResult(this, event.site, event.post)
            is PostRsListEvent.CreatePost ->
                ActivityLauncher.addNewPostForResult(
                    this, event.site, false,
                    PagePostCreationSourcesDetail.POST_FROM_POSTS_LIST, -1, null
                )
            is PostRsListEvent.ViewPost -> activityNavigator.openInCustomTab(this, event.url)
            is PostRsListEvent.ReadPost ->
                ReaderActivityLauncher.showReaderPostDetail(this, event.blogId, event.postId)
            is PostRsListEvent.SharePost ->
                ActivityLauncher.openShareIntent(this, event.url, event.title)
            is PostRsListEvent.PromoteWithBlaze ->
                ActivityLauncher.openPromoteWithBlaze(this, event.post, BlazeFlowSource.POSTS_LIST)
            is PostRsListEvent.ViewStats ->
                activityNavigator.openPostStats(
                    this, event.site, event.postId, event.title, event.url
                )
            is PostRsListEvent.ViewComments ->
                ReaderActivityLauncher.showReaderPostDetail(
                    this, false, event.blogId, event.postId,
                    DirectOperation.COMMENT_JUMP, false
                )
            is PostRsListEvent.OpenPostSettings ->
                settingsLauncher.launch(
                    PostRsSettingsActivity.createIntent(this, event.postId)
                )
            is PostRsListEvent.ShowToast -> ToastUtils.showToast(this, event.messageResId)
            is PostRsListEvent.Finish -> finish()
        }
    }

    companion object {
        private const val EXTRA_INITIAL_TAB = "extra_initial_tab"

        // @JvmOverloads so Java callers can omit the tab and open on the default one.
        @JvmOverloads
        fun createIntent(
            context: Context,
            initialTab: PostRsListTab? = null
        ): Intent = Intent(context, PostRsListActivity::class.java).apply {
            initialTab?.let { putExtra(EXTRA_INITIAL_TAB, it) }
        }
    }
}
