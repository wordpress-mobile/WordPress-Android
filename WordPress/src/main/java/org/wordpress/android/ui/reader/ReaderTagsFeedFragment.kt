package org.wordpress.android.ui.reader

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.wordpress.android.R
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.compose.components.FilterChipTabRow
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.main.WPMainActivity
import org.wordpress.android.ui.reader.discover.ReaderDiscoverTabsFragment
import org.wordpress.android.ui.reader.subfilter.SubFilterViewModel
import org.wordpress.android.ui.reader.subfilter.SubFilterViewModelProvider
import org.wordpress.android.ui.reader.subfilter.SubfilterListItem
import org.wordpress.android.ui.reader.viewmodels.ReaderViewModel
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel
import org.wordpress.android.ui.reader.views.compose.ReaderScrollingFeed
import org.wordpress.android.ui.reader.views.compose.RetainedComposeView
import org.wordpress.android.ui.reader.views.compose.enableNestedScrollInterop
import org.wordpress.android.ui.reader.views.compose.tagsfeed.ReaderTagsFeedEmpty
import org.wordpress.android.util.extensions.getSerializableCompat

/**
 * The Tags feed: a row of chips over one post list per chip. "All" is the newest posts from every followed tag,
 * the same stream as Discover's Latest, then each followed tag has its own, and "+" opens the followed tags.
 */
@AndroidEntryPoint
class ReaderTagsFeedFragment : Fragment(), WPMainActivity.OnScrollToTopListener, ReaderScrollingFeed {
    private val tagsFeedTag by lazy {
        requireArguments().getSerializableCompat<ReaderTag>(ARG_TAGS_FEED_TAG)!!
    }

    private lateinit var subFilterViewModel: SubFilterViewModel

    private val viewModel: ReaderTagsFeedViewModel by viewModels()

    private val allTag by lazy { ReaderDiscoverTabsFragment.createLatestTag() }

    // the shown pages' lists, by the page's tag, so the Reader's top bar follows the current one's
    private val pageFragments = mutableStateMapOf<String, ReaderPostListFragment>()
    private var currentPageKey by mutableStateOf<String?>(null)

    private lateinit var readerSubsLauncher: ActivityResultLauncher<Intent>

    // retained, since the pages' lists are fragments hosted with AndroidFragment
    private val contentView = RetainedComposeView(this) {
        AppThemeM3 {
            TagsFeedContent()
        }
    }

    override val feedListState get() = currentPageKey?.let { pageFragments[it] }?.feedListState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readerSubsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val shouldRefresh = result.resultCode == Activity.RESULT_OK &&
                    result.data?.getBooleanExtra(ReaderSubsActivity.RESULT_SHOULD_REFRESH_SUBSCRIPTIONS, false) == true
            if (shouldRefresh) subFilterViewModel.loadSubFilters()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        contentView.view()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        subFilterViewModel = SubFilterViewModelProvider.getSubFilterViewModelForTag(
            this,
            tagsFeedTag,
            savedInstanceState
        )
        // only filled once the tags are fetched or reloaded; the view model starts with the cached ones meanwhile
        subFilterViewModel.subFilters.observe(viewLifecycleOwner) { subFilters ->
            viewModel.onTagsChanged(subFilters.filterIsInstance<SubfilterListItem.Tag>().map { it.tag })
        }
        if (viewModel.start()) subFilterViewModel.updateTagsAndSites()
    }

    override fun onDestroyView() {
        contentView.onDestroyView()
        super.onDestroyView()
    }

    @Composable
    private fun TagsFeedContent() {
        val tags by viewModel.tags.collectAsState()
        if (tags?.isEmpty() == true) {
            ReaderTagsFeedEmpty(onOpenTagsListClick = ::showReaderInterests)
            return
        }
        val pages = remember(tags) { listOf(allTag) + tags.orEmpty() }
        // the selected page, by its tag, so it stays selected as tags are followed and unfollowed
        var selectedKey by rememberSaveable { mutableStateOf(allTag.keyString) }
        val pagerState = rememberPagerState(
            initialPage = pages.indexOfFirst { it.keyString == selectedKey }.coerceAtLeast(0)
        ) { pages.size }
        // a page's list is only created once the page is shown, and then kept
        var shownKeys by rememberSaveable { mutableStateOf(listOf(selectedKey)) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(pagerState, pages) {
            // back to "All" when the selected tag is unfollowed
            val index = pages.indexOfFirst { it.keyString == selectedKey }.coerceAtLeast(0)
            if (pagerState.currentPage != index) pagerState.scrollToPage(index)
            snapshotFlow { pagerState.settledPage }.collect { page ->
                pages.getOrNull(page)?.keyString?.let {
                    selectedKey = it
                    currentPageKey = it
                }
            }
        }
        LaunchedEffect(pagerState, pages) {
            snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.mapNotNull { pages.getOrNull(it.index)?.keyString } }
                .collect { visible ->
                    if (!shownKeys.containsAll(visible)) shownKeys = (shownKeys + visible).distinct()
                }
        }
        // passes the lists' scrolling on, so the Reader's top bar still hides as they scroll
        Column(modifier = Modifier.nestedScroll(rememberNestedScrollInteropConnection())) {
            FilterChipTabRow(
                labels = pages.map { if (it === allTag) stringResource(R.string.reader_tags_feed_all) else it.label },
                selectedIndex = pagerState.settledPage,
                onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                // lined up with the Reader's feed menu above and the gallery's tiles below
                contentPadding = PaddingValues(horizontal = Margin.ExtraLarge.value, vertical = Margin.Small.value),
                trailingContent = { ManageTagsChip() }
            )
            TagsPager(pages, pagerState, shownKeys)
        }
    }

    @Composable
    private fun TagsPager(pages: List<ReaderTag>, pagerState: PagerState, shownKeys: List<String>) {
        HorizontalPager(
            state = pagerState,
            // keeps every shown list alive, so switching chips doesn't reload them
            beyondViewportPageCount = (pages.size - 1).coerceAtLeast(0),
            key = { pages[it].keyString },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val tag = pages[page]
            if (tag.keyString in shownKeys) {
                TagPage(tag, isCurrent = page == pagerState.settledPage)
            }
        }
    }

    @Composable
    private fun TagPage(tag: ReaderTag, isCurrent: Boolean) {
        val arguments = remember(tag.keyString) {
            ReaderPostListFragment.argumentsForTag(
                tag,
                ReaderTypes.ReaderPostListType.TAG_FOLLOWED,
                isTopLevel = true,
                isFilterable = false,
                hasGalleryLayout = true
            )
        }
        AndroidFragment<ReaderPostListFragment>(
            modifier = Modifier.fillMaxSize(),
            arguments = arguments,
            // only the current page is resumed, since the lists refresh on resume
            maxLifecycle = if (isCurrent) Lifecycle.State.RESUMED else Lifecycle.State.STARTED
        ) { fragment ->
            pageFragments[tag.keyString] = fragment
            fragment.enableNestedScrollInterop()
        }
    }

    @Composable
    private fun ManageTagsChip() {
        val description = stringResource(R.string.reader_tags_feed_manage_tags)
        AssistChip(
            onClick = ::showManageTags,
            label = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.semantics { contentDescription = description },
            shape = MaterialTheme.shapes.large,
            border = AssistChipDefaults.assistChipBorder(
                enabled = true,
                borderColor = MaterialTheme.colorScheme.outlineVariant
            )
        )
    }

    private fun showManageTags() {
        val context = requireContext()
        readerSubsLauncher.launch(
            ReaderActivityLauncher.createIntentShowReaderSubs(context, ReaderSubsActivity.TAB_IDX_FOLLOWED_TAGS)
        )
    }

    private fun showReaderInterests() {
        ViewModelProvider(requireParentFragment())[ReaderViewModel::class.java].onShowReaderInterests()
    }

    override fun onScrollToTop() {
        currentPageKey?.let { pageFragments[it] }?.onScrollToTop()
    }

    companion object {
        // set by a tag's post list when it's shown in its own activity
        const val RESULT_SHOULD_REFRESH_TAGS_FEED = "RESULT_SHOULD_REFRESH_TAGS_FEED"

        private const val ARG_TAGS_FEED_TAG = "tags_feed_tag"

        /*
         * arguments for the tags feed, which the Reader tab hosts with AndroidFragment
         */
        fun argumentsFor(feedTag: ReaderTag) = Bundle().apply {
            putSerializable(ARG_TAGS_FEED_TAG, feedTag)
        }
    }
}
