package org.wordpress.android.ui.reader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.BundleCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.commitNow
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.parcelize.Parcelize
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.reader.tracker.ReaderPostOpenedTracker
import org.wordpress.android.ui.reader.tracker.ReaderTab
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.main.WPMainActivity.OnScrollToTopListener
import org.wordpress.android.ui.main.WPMainNavigationView.PageType.READER
import org.wordpress.android.ui.mysite.jetpackbadge.JetpackPoweredBottomSheetFragment
import org.wordpress.android.ui.reader.SubfilterBottomSheetFragment.Companion.newInstance
import org.wordpress.android.ui.reader.discover.ReaderDiscoverTabsFragment
import org.wordpress.android.ui.reader.discover.interests.ReaderInterestsFragment
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsFragment
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsRepository
import org.wordpress.android.ui.reader.subfilter.ActionType
import org.wordpress.android.ui.reader.subfilter.ActionType.OpenLoginPage
import org.wordpress.android.ui.reader.subfilter.ActionType.OpenSearchPage
import org.wordpress.android.ui.reader.subfilter.ActionType.OpenSubsAtPage
import org.wordpress.android.ui.reader.subfilter.ActionType.OpenSuggestedTagsPage
import org.wordpress.android.ui.reader.subfilter.BottomSheetUiState
import org.wordpress.android.ui.reader.subfilter.BottomSheetUiState.BottomSheetVisible
import org.wordpress.android.ui.reader.subfilter.SubFilterViewModel
import org.wordpress.android.ui.reader.subfilter.SubFilterViewModelProvider
import org.wordpress.android.ui.reader.subfilter.SubfilterCategory
import org.wordpress.android.ui.reader.subfilter.SubfilterListItem
import org.wordpress.android.ui.reader.utils.ReaderLayoutPreference
import org.wordpress.android.ui.reader.viewmodels.ReaderViewModel
import org.wordpress.android.ui.reader.viewmodels.ReaderViewModel.ReaderUiState.ContentUiState
import org.wordpress.android.ui.reader.views.compose.ReaderScrollingFeed
import org.wordpress.android.ui.reader.views.compose.ReaderShellLayout
import org.wordpress.android.ui.reader.views.compose.ReaderTopAppBar
import org.wordpress.android.ui.reader.views.compose.ReaderTopBarScrollConnection
import org.wordpress.android.ui.reader.views.compose.RetainedComposeView
import org.wordpress.android.ui.reader.views.compose.enableNestedScrollInterop
import org.wordpress.android.ui.reader.views.compose.endsBelow
import org.wordpress.android.ui.reader.views.compose.filter.ReaderFilterType
import org.wordpress.android.ui.utils.UiHelpers
import org.wordpress.android.util.SnackbarSequencer
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.main.WPMainActivityViewModel
import org.wordpress.android.viewmodel.observeEvent
import javax.inject.Inject

@AndroidEntryPoint
class ReaderFragment : Fragment(), OnScrollToTopListener, SubFilterViewModelProvider, ReaderPostPaneHost {
    @Inject
    lateinit var layoutPreference: ReaderLayoutPreference

    @Inject
    lateinit var readerTracker: ReaderTracker

    @Inject
    lateinit var viewModelFactory: ViewModelProvider.Factory

    @Inject
    lateinit var uiHelpers: UiHelpers

    @Inject
    lateinit var snackbarSequencer: SnackbarSequencer

    @Inject
    lateinit var savedPostsRepository: ReaderSavedPostsRepository

    @Inject
    lateinit var postOpenedTracker: ReaderPostOpenedTracker

    private lateinit var viewModel: ReaderViewModel

    private val isInterestsVisible = mutableStateOf(false)

    // the fragment showing the selected feed, set as AndroidFragment adds it
    private var currentFeed by mutableStateOf<Fragment?>(null)

    // the post showing in the pane beside the feed, on a window wide enough for one
    private var panePost by mutableStateOf<PanePost?>(null)

    // bumped to rebuild the pane's post in place, with the reading position it's handed
    private var paneGeneration by mutableIntStateOf(0)
    private var paneReadingPosition: Bundle? = null
    private var isPaneFallbackTracked = false

    private val topBarScrollConnection = ReaderTopBarScrollConnection(canScroll = ::canFeedScroll)

    private val contentView = RetainedComposeView(this) {
        AppThemeM3 {
            ReaderContent()
        }
    }

    private var readerSearchResultLauncher: ActivityResultLauncher<Intent>? = null

    private var readerSubsActivityResultLauncher: ActivityResultLauncher<Intent>? = null

    private val wpMainActivityViewModel by lazy {
        ViewModelProvider(
            requireActivity(),
            viewModelFactory
        )[WPMainActivityViewModel::class.java]
    }

    // region SubgroupFilterViewModel Observers
    // we need a reference to the observers so they are properly handled by the lifecycle and ViewModel owners, avoiding
    // duplication, and ensuring they are properly removed when the Fragment is destroyed
    private val currentSubfilterObserver = Observer<SubfilterListItem> { subfilterListItem ->
        viewModel.onSubFilterItemSelected(subfilterListItem)
    }

    private val subFiltersObserver = Observer<List<SubfilterListItem>> { subFilters ->
        val selectedTag = (viewModel.uiState.value as? ContentUiState)?.selectedReaderTag ?: return@Observer
        viewModel.showTopBarFilterGroup(
            selectedTag,
            subFilters
        )
    }

    private val bottomSheetUiStateObserver = Observer<Event<BottomSheetUiState>> { event ->
        event.applyIfNotHandled {
            val selectedTag = (viewModel.uiState.value as? ContentUiState)?.selectedReaderTag
                ?: return@applyIfNotHandled
            val viewModelKey = SubFilterViewModel.getViewModelKeyForTag(selectedTag)

            val fm = childFragmentManager
            var bottomSheet = fm.findFragmentByTag(SUBFILTER_BOTTOM_SHEET_TAG) as SubfilterBottomSheetFragment?
            if (isVisible && bottomSheet == null) {
                val (title, category) = this as BottomSheetVisible
                bottomSheet = newInstance(
                    viewModelKey,
                    category,
                    uiHelpers.getTextOfUiString(requireContext(), title)
                )
                bottomSheet.show(childFragmentManager, SUBFILTER_BOTTOM_SHEET_TAG)
            } else if (!isVisible && bottomSheet != null) {
                bottomSheet.dismiss()
            }
        }
    }

    private val bottomSheetActionObserver = Observer<Event<ActionType>> { event ->
        event.applyIfNotHandled {
            when (this) {
                is OpenSubsAtPage -> {
                    readerSubsActivityResultLauncher?.launch(
                        ReaderActivityLauncher.createIntentShowReaderSubs(
                            requireActivity(),
                            tabIndex
                        )
                    )
                }

                is OpenLoginPage -> {
                    wpMainActivityViewModel.onOpenLoginPage()
                }

                is OpenSearchPage -> {
                    ReaderActivityLauncher.showReaderSearch(requireActivity())
                }

                is OpenSuggestedTagsPage -> {
                    ReaderActivityLauncher.showReaderInterests(requireActivity())
                }
            }
        }
    }
    // endregion

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(this, viewModelFactory)[ReaderViewModel::class.java]
        isInterestsVisible.value = savedInstanceState?.getBoolean(KEY_IS_INTERESTS_VISIBLE) == true
        panePost = savedInstanceState?.let { BundleCompat.getParcelable(it, KEY_PANE_POST, PanePost::class.java) }
        // part of the pane's key, so the restored post fragment is matched to its container again
        paneGeneration = savedInstanceState?.getInt(KEY_PANE_GENERATION) ?: 0
        // a post rebuilt rather than restored, such as after the window was too narrow for the pane, starts here
        paneReadingPosition = savedInstanceState?.getBundle(KEY_PANE_READING_POSITION)
        isPaneFallbackTracked = savedInstanceState?.getBoolean(KEY_PANE_FALLBACK_TRACKED) == true
        // a post restored into a window too narrow for the pane would never be shown, nor removed when it closes
        if (!resources.configuration.isTwoPane()) {
            val stalePosts = childFragmentManager.fragments.filterIsInstance<ReaderPostDetailFragment>()
            if (stalePosts.isNotEmpty()) childFragmentManager.commitNow { stalePosts.forEach(::remove) }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        contentView.view()

    override fun onDestroyView() {
        contentView.onDestroyView()
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // the view is reused when returning to the Reader tab, so show the top bar again as a new one would be
        topBarScrollConnection.reset()
        startReaderViewModel(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenInForeground()
    }

    override fun onPause() {
        super.onPause()
        activity?.let { viewModel.onScreenInBackground(it.isChangingConfigurations) }
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        initReaderSearchActivityResultLauncher()
        initReaderSubsActivityResultLauncher()
    }

    private fun initReaderSearchActivityResultLauncher() {
        readerSearchResultLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result: ActivityResult ->
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                if (data != null) {
                    val shouldRefreshSubscriptions =
                        data.getBooleanExtra(ReaderSearchActivity.RESULT_SHOULD_REFRESH_SUBSCRIPTIONS, false)
                    if (shouldRefreshSubscriptions) {
                        getSubFilterViewModel()?.loadSubFilters()
                    }
                }
            }
        }
    }

    private fun initReaderSubsActivityResultLauncher() {
        readerSubsActivityResultLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result: ActivityResult ->
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                if (data != null) {
                    val shouldRefreshSubscriptions = data.getBooleanExtra(
                        ReaderSubsActivity.RESULT_SHOULD_REFRESH_SUBSCRIPTIONS,
                        false
                    )
                    if (shouldRefreshSubscriptions) {
                        getSubFilterViewModel()?.loadSubFilters()
                    }
                }
            }
        }
    }

    // the toggle only shows on a feed, so there's always a tag to attribute the switch to
    private fun onLayoutToggleClicked(selectedTag: ReaderTag) {
        val isGallery = layoutPreference.toggle()
        readerTracker.trackLayoutChanged(isGallery, ReaderTab.transformTagToTab(selectedTag).source)
    }

    @Composable
    private fun ReaderContent() {
        val topBarState by viewModel.topBarUiState.observeAsState()
        val uiState by viewModel.uiState.observeAsState()
        val selectedTag = (uiState as? ContentUiState)?.selectedReaderTag
        val isGalleryLayout by layoutPreference.isGallery.collectAsState()
        val isTwoPane = LocalConfiguration.current.isTwoPane()
        // the scroll connection only holds the bar while it's shown, so show it again if the feed stops being
        // scrollable while it's moved, as when the feed empties or switches to a layout that fits
        LaunchedEffect(Unit) {
            snapshotFlow { canFeedScroll(topBarScrollConnection.topBarHeight) }
                .collect { if (!it) topBarScrollConnection.reset() }
        }
        // a Row either way, so the feed keeps its place in the composition, and its fragment, as the window resizes
        Box {
            Row(Modifier.fillMaxSize()) {
                ReaderShellLayout(
                    modifier = if (isTwoPane) Modifier.width(FEED_PANE_WIDTH) else Modifier.weight(1f),
                    scrollConnection = topBarScrollConnection,
                    topBar = { topBarState?.let { TopBar(it, selectedTag, isGalleryLayout) } },
                    content = {
                        selectedTag?.let { tag ->
                            key(tag.tagSlug) {
                                ReaderFeed(tag)
                            }
                        }
                    }
                )
                if (isTwoPane) {
                    VerticalDivider()
                    PostPane(Modifier.weight(1f).fillMaxHeight())
                }
            }
            if (isInterestsVisible.value) {
                AndroidFragment<ReaderInterestsFragment>(modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Composable
    private fun TopBar(state: ReaderViewModel.TopBarUiState, selectedTag: ReaderTag?, isGalleryLayout: Boolean) {
        // lifted while the feed's list is scrolled, as AppBarLayout's liftOnScroll did
        val isLifted = feedListState()?.canScrollBackward == true
        val elevation by animateDpAsState(
            if (isLifted) TOP_BAR_LIFTED_ELEVATION else 0.dp,
            label = "topBarElevation"
        )
        Surface(shadowElevation = elevation) {
            ReaderTopAppBar(
                topBarUiState = state,
                onMenuItemClick = viewModel::onTopBarMenuItemClick,
                onFilterClick = ::tryOpenFilterList,
                onClearFilterClick = ::clearFilter,
                isSearchVisible = state.isSearchActionVisible,
                onSearchClick = viewModel::onSearchActionClicked,
                isGalleryLayout = isGalleryLayout.takeIf { selectedTag?.hasGalleryLayout() == true },
                onLayoutToggleClick = { selectedTag?.let(::onLayoutToggleClicked) },
            )
        }
    }

    // the feeds that offer the gallery layout, with its toggle; this decides it for every feed the Reader hosts
    private fun ReaderTag.hasGalleryLayout() = isFollowedSites || isDiscover || isTags || isPostsILike || isBookmarked

    /**
     * The selected feed's fragment. The key on the tag's slug means changing feeds replaces it, as the old
     * fragment transaction did
     */
    @Composable
    private fun ReaderFeed(tag: ReaderTag) {
        // only report a feed the first time it's shown, not when it's restored
        var hasReportedTag by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            topBarScrollConnection.reset()
            if (!hasReportedTag) {
                hasReportedTag = true
                viewModel.onTagChanged(tag)
                // a post from the previous feed doesn't belong beside this one
                panePost = null
            }
        }
        val modifier = Modifier.fillMaxSize()
        // until this device's saves are imported to the account, the device's own list shows them
        val isSyncedListReady by savedPostsRepository.syncedListReady.collectAsStateWithLifecycle()
        val isSyncedSavedList = tag.isBookmarked && isSyncedListReady
        when {
            tag.isDiscover -> AndroidFragment<ReaderDiscoverTabsFragment>(modifier, onUpdate = ::onFeedAdded)
            tag.isTags -> AndroidFragment<ReaderTagsFeedFragment>(
                modifier,
                arguments = remember { ReaderTagsFeedFragment.argumentsFor(tag) },
                onUpdate = ::onFeedAdded
            )
            isSyncedSavedList -> AndroidFragment<ReaderSavedPostsFragment>(modifier, onUpdate = ::onFeedAdded)
            else -> AndroidFragment<ReaderPostListFragment>(
                modifier,
                arguments = remember {
                    ReaderPostListFragment.argumentsForTag(
                        tag,
                        ReaderTypes.ReaderPostListType.TAG_FOLLOWED,
                        true,
                        tag.isFilterable,
                        hasGalleryLayout = tag.hasGalleryLayout()
                    )
                },
                onUpdate = ::onFeedAdded
            )
        }
    }

    @Composable
    private fun PostPane(modifier: Modifier) {
        Box(modifier) {
            val post = panePost
            if (post == null) {
                PostPaneEmptyState()
            } else {
                key(post, paneGeneration) {
                    AndroidFragment<ReaderPostDetailFragment>(
                        modifier = Modifier.fillMaxSize(),
                        arguments = remember {
                            ReaderPostDetailFragment.argumentsFor(post.blogId, post.postId, post.isFeed).apply {
                                putBundle(ReaderPostDetailFragment.ARG_READING_POSITION, paneReadingPosition)
                                paneReadingPosition = null
                            }
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun PostPaneEmptyState() {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Margin.ExtraLarge.value, Alignment.CenterVertically)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_reader_glasses_white_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.reader_post_pane_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    override fun openPostInPane(blogId: Long, postId: Long, isFeed: Boolean): Boolean {
        if (!resources.configuration.isTwoPane()) return false
        val post = PanePost(blogId, postId, isFeed)
        if (post != panePost) {
            replacePanePost(post)
            isPaneFallbackTracked = false
            viewLifecycleOwner.lifecycleScope.launch { postOpenedTracker.trackPostOpened(blogId, postId) }
        }
        return true
    }

    override fun closePostPane() {
        replacePanePost(null)
    }

    override fun isOpenInPane(blogId: Long, postId: Long) =
        panePost?.let { it.blogId == blogId && it.postId == postId } == true && resources.configuration.isTwoPane()

    override fun recreatePostPane(readingPosition: Bundle?) {
        paneReadingPosition = readingPosition
        paneGeneration++
    }

    override fun markFallbackTracked(): Boolean {
        if (isPaneFallbackTracked) return false
        isPaneFallbackTracked = true
        return true
    }

    override fun onPanePostChanged() {
        val feed = currentFeed ?: return
        // Discover and Tags host their lists as child fragments
        (listOf(feed) + feed.childFragmentManager.fragments).forEach {
            when (it) {
                is ReaderPostListFragment -> it.onPostPaneChanged()
                is ReaderSavedPostsFragment -> it.onPostPaneChanged()
            }
        }
    }

    // the feed catches up with what the post it's leaving changed, as it does when the post screen closes
    private fun replacePanePost(post: PanePost?) {
        val hadPost = panePost != null
        panePost = post
        if (hadPost) onPanePostChanged()
    }


    @Parcelize
    private data class PanePost(val blogId: Long, val postId: Long, val isFeed: Boolean) : Parcelable

    private fun onFeedAdded(feed: Fragment) {
        currentFeed = feed
        feed.enableNestedScrollInterop()
    }

    private fun feedListState() = (currentFeed as? ReaderScrollingFeed)?.feedListState

    private fun canFeedScroll(hiddenHeight: Float) =
        feedListState()?.let { it.canScrollForward || it.canScrollBackward || it.endsBelow(hiddenHeight) } ?: true

    private fun startReaderViewModel(savedInstanceState: Bundle?) {
        viewModel.showSearch.observeEvent(viewLifecycleOwner) {
            context?.let {
                val intent = ReaderActivityLauncher.createReaderSearchIntent(it)
                readerSearchResultLauncher?.launch(intent)
            }
        }

        viewModel.showReaderInterests.observeEvent(viewLifecycleOwner) {
            showReaderInterests()
        }

        viewModel.closeReaderInterests.observeEvent(viewLifecycleOwner) {
            closeReaderInterests()
        }

        viewModel.showJetpackPoweredBottomSheet.observeEvent(viewLifecycleOwner) {
            JetpackPoweredBottomSheetFragment
                .newInstance(it, READER)
                .show(childFragmentManager, JetpackPoweredBottomSheetFragment.TAG)
        }

        viewModel.start(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_IS_INTERESTS_VISIBLE, isInterestsVisible.value)
        outState.putParcelable(KEY_PANE_POST, panePost)
        outState.putInt(KEY_PANE_GENERATION, paneGeneration)
        // as the pager does: where the reader is in the post, or still the position it was handed if it isn't shown
        val panePostFragment = childFragmentManager.fragments
            .filterIsInstance<ReaderPostDetailFragment>()
            .firstOrNull { it.view != null }
        outState.putBundle(KEY_PANE_READING_POSITION, panePostFragment?.readingPosition() ?: paneReadingPosition)
        outState.putBoolean(KEY_PANE_FALLBACK_TRACKED, isPaneFallbackTracked)
        viewModel.onSaveInstanceState(outState)
    }

    fun requestBookmarkTab() {
        viewModel.bookmarkTabRequested()
    }

    fun requestDiscoverTab() {
        viewModel.discoverTabRequested()
    }

    private fun showReaderInterests() {
        isInterestsVisible.value = true
    }

    private fun closeReaderInterests() {
        isInterestsVisible.value = false
    }

    /**
     * The fragment showing the selected feed. AndroidFragment adds it, along with the interests overlay, to this
     * fragment's child fragment manager, which also holds sheets and the post lists' web view caching fragments
     */
    private fun getCurrentFeedFragment(): Fragment? {
        return childFragmentManager.fragments.lastOrNull {
            it is OnScrollToTopListener
        }
    }

    private fun tryOpenFilterList(type: ReaderFilterType) {
        val viewModel = getSubFilterViewModel() ?: return

        val category = when (type) {
            ReaderFilterType.BLOG -> SubfilterCategory.SITES
            ReaderFilterType.TAG -> SubfilterCategory.TAGS
        }

        viewModel.onSubFiltersListButtonClicked(category)
    }

    private fun clearFilter() {
        val viewModel = getSubFilterViewModel() ?: return
        viewModel.setDefaultSubfilter(isClearingFilter = true)
    }

    override fun onScrollToTop() {
        topBarScrollConnection.reset()
        // Instance of ReaderPostListFragment or ReaderDiscoverTabsFragment
        val currentFragment = getCurrentFeedFragment()
        if (currentFragment is OnScrollToTopListener) {
            currentFragment.onScrollToTop()
        }
    }

    /**
     * The owner of the SubFilterViewModel should be the current feed Fragment, so it can be properly cleared when the
     * feed is changed, since it will be properly tied to the expected feed Fragment lifecycle instead of the
     * [ReaderFragment] lifecycle.
     *
     * This method exists mainly for readability purposes and to avoid passing the Fragment as a parameter.
     *
     * Note: it can cause a crash if the current feed Fragment is not available for any reason, which should never
     * happen since the calling methods are always called by the feed Fragment or their children.
     */
    private fun getSubFilterViewModelOwner(): ViewModelStoreOwner {
        return getCurrentFeedFragment() as ViewModelStoreOwner
    }

    private fun getSubFilterViewModel(): SubFilterViewModel? {
        val selectedTag = (viewModel.uiState.value as? ContentUiState)?.selectedReaderTag ?: return null
        return getSubFilterViewModelForTag(selectedTag)
    }

    /**
     * Get the SubFilterViewModel for the given key. It doesn't initialize the ViewModel if it's not already started, so
     * should only be used for getting a ViewModel that's already been started.
     */
    override fun getSubFilterViewModelForKey(key: String): SubFilterViewModel {
        return ViewModelProvider(getSubFilterViewModelOwner(), viewModelFactory)[key, SubFilterViewModel::class.java]
    }

    override fun getSubFilterViewModelForTag(tag: ReaderTag, savedInstanceState: Bundle?): SubFilterViewModel {
        return ViewModelProvider(getSubFilterViewModelOwner(), viewModelFactory)[
            SubFilterViewModel.getViewModelKeyForTag(tag),
            SubFilterViewModel::class.java
        ].also {
            it.initSubFilterViewModel(tag, savedInstanceState)
        }
    }

    private fun SubFilterViewModel.initSubFilterViewModel(startedTag: ReaderTag, savedInstanceState: Bundle?) {
        bottomSheetUiState.observe(
            viewLifecycleOwner,
            bottomSheetUiStateObserver
        )

        bottomSheetAction.observe(
            viewLifecycleOwner,
            bottomSheetActionObserver
        )

        currentSubFilter.observe(
            viewLifecycleOwner,
            currentSubfilterObserver
        )

        // started before the update so it's listening for the update's result
        start(startedTag, startedTag, savedInstanceState)

        if (startedTag.isFilterable) {
            subFilters.observe(
                viewLifecycleOwner,
                subFiltersObserver
            )

            updateTagsAndSites()
        } else {
            viewModel.hideTopBarFilterGroup(startedTag)
        }
    }

    companion object {
        private const val SUBFILTER_BOTTOM_SHEET_TAG = "SUBFILTER_BOTTOM_SHEET_TAG"
        private const val KEY_IS_INTERESTS_VISIBLE = "is_interests_visible"
        private const val KEY_PANE_POST = "pane_post"
        private const val KEY_PANE_GENERATION = "pane_generation"
        private const val KEY_PANE_READING_POSITION = "pane_reading_position"
        private const val KEY_PANE_FALLBACK_TRACKED = "pane_fallback_tracked"
        private val TOP_BAR_LIFTED_ELEVATION = 4.dp
    }
}
