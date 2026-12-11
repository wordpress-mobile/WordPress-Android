package org.wordpress.android.ui.plugins

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.PluginActionBuilder
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.plugin.ImmutablePluginModel
import org.wordpress.android.fluxc.model.plugin.PluginDirectoryType
import org.wordpress.android.fluxc.store.PluginStore
import org.wordpress.android.fluxc.store.PluginStore.FetchPluginDirectoryPayload
import org.wordpress.android.fluxc.store.PluginStore.OnPluginDirectoryFetched
import org.wordpress.android.fluxc.store.PluginStore.OnPluginDirectorySearched
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginConfigured
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginDeleted
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginInstalled
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginUpdated
import org.wordpress.android.fluxc.store.PluginStore.OnWPOrgPluginFetched
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.store.SiteStore.OnSiteChanged
import org.wordpress.android.models.networkresource.ListState
import org.wordpress.android.ui.rs.RsSnackbarMessage
import org.wordpress.android.ui.rs.contentlist.ContentListDefaults
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.ResourceProvider
import javax.inject.Inject

typealias PluginListState = ListState<ImmutablePluginModel>

private const val KEY_OPEN_LIST = "KEY_OPEN_LIST"
private const val KEY_SEARCH_QUERY = "KEY_SEARCH_QUERY"
private const val MIN_SEARCH_QUERY_LENGTH = 2

@HiltViewModel
class PluginBrowserViewModel @Inject constructor(
    private val dispatcher: Dispatcher,
    private val pluginStore: PluginStore,
    private val siteStore: SiteStore,
    private val networkUtils: NetworkUtilsWrapper,
    private val resourceProvider: ResourceProvider,
    private val analyticsTracker: AnalyticsTrackerWrapper,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    /** The lists the browser can show. All but [SEARCH] are also a section of the browser's home screen. */
    enum class PluginListType(val directoryType: PluginDirectoryType?, val trackingType: String?) {
        SITE(PluginDirectoryType.SITE, "installed"),
        FEATURED(PluginDirectoryType.FEATURED, "featured"),
        POPULAR(PluginDirectoryType.POPULAR, "popular"),
        NEW(PluginDirectoryType.NEW, "newest"),
        SEARCH(null, null)
    }

    // Written back so a site refreshed by onSiteChanged survives process death
    var site: SiteModel
        get() = requireNotNull(savedStateHandle.get<SiteModel>(WordPress.SITE))
        private set(value) {
            savedStateHandle[WordPress.SITE] = value
        }

    private val lists = PluginListType.entries.associateWith<PluginListType, PluginListState> {
        ListState.Init()
    }.toMutableMap()

    // Each list's rows with the data they were built from, so a list is only mapped again when its data changes
    private val rowCache = mutableMapOf<PluginListType, Pair<List<ImmutablePluginModel>, List<PluginRowUiModel>>>()

    private val _uiState = MutableStateFlow(buildUiState())
    val uiState: StateFlow<PluginBrowserUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<RsSnackbarMessage>(extraBufferCapacity = 1)
    val snackbarMessages: SharedFlow<RsSnackbarMessage> = _snackbarMessages.asSharedFlow()

    private var searchJob: Job? = null

    init {
        dispatcher.register(this)
        homeLists().forEach { type ->
            val directoryType = requireNotNull(type.directoryType)
            lists[type] = ListState.Ready(pluginStore.getPluginDirectory(site, directoryType))
        }
        publish()
        homeLists().forEach { fetchPlugins(it, loadMore = false) }
        // Restores an open search after process death
        if (openList() == PluginListType.SEARCH) {
            submitSearch(_uiState.value.searchQuery, delayed = false)
        }
    }

    override fun onCleared() {
        dispatcher.unregister(this)
        super.onCleared()
    }

    // Actions

    /** Opens one of the home screen's sections ("Manage" or "See All") as a full list. */
    fun onListOpened(type: PluginListType) {
        savedStateHandle[KEY_OPEN_LIST] = type
        publish()
        val trackingType = type.trackingType ?: return
        analyticsTracker.track(Stat.OPENED_PLUGIN_LIST, site, mapOf("type" to trackingType))
    }

    fun onSearchOpen() {
        savedStateHandle[KEY_OPEN_LIST] = PluginListType.SEARCH
        publish()
        // Although it's named as "search performed" we are actually only tracking the first search
        analyticsTracker.track(Stat.PLUGIN_SEARCH_PERFORMED, site)
    }

    /** Goes back from a full list (or search) to the home screen. */
    fun onListClosed() {
        if (openList() == PluginListType.SEARCH) {
            searchJob?.cancel()
            savedStateHandle[KEY_SEARCH_QUERY] = ""
            lists[PluginListType.SEARCH] = ListState.Init()
        }
        savedStateHandle[KEY_OPEN_LIST] = null
        publish()
    }

    fun onSearchQueryChanged(query: String) {
        if (query == _uiState.value.searchQuery) return
        savedStateHandle[KEY_SEARCH_QUERY] = query
        publish()
        submitSearch(query, delayed = true)
    }

    /** Refreshes the open list, or every home section when the home screen is shown. */
    fun onRefresh() {
        if (!networkUtils.isNetworkAvailable()) {
            showSnackbar(R.string.no_network_message)
            return
        }
        val openList = openList()
        if (openList != null) {
            fetchPlugins(openList, loadMore = false)
        } else {
            homeLists().forEach { fetchPlugins(it, loadMore = false) }
        }
    }

    fun onLoadMore() {
        openList()?.let { fetchPlugins(it, loadMore = true) }
    }

    // Network Requests

    private fun fetchPlugins(type: PluginListType, loadMore: Boolean) {
        if (!shouldFetchPlugins(type, loadMore)) {
            return
        }
        val current = listState(type)
        updateList(type, ListState.Loading(current, loadMore))
        if (type == PluginListType.SEARCH) {
            val payload = PluginStore.SearchPluginDirectoryPayload(site, _uiState.value.searchQuery, 1)
            dispatcher.dispatch(PluginActionBuilder.newSearchPluginDirectoryAction(payload))
        } else {
            val payload = FetchPluginDirectoryPayload(requireNotNull(type.directoryType), site, loadMore)
            dispatcher.dispatch(PluginActionBuilder.newFetchPluginDirectoryAction(payload))
        }
    }

    private fun shouldFetchPlugins(type: PluginListType, loadMore: Boolean): Boolean = when (type) {
        PluginListType.SITE -> showInstalledList() && listState(type).shouldFetch(loadMore)
        // We should always do the initial search because the string might have changed and it is
        // already optimized in submitSearch with a delay. Even though FluxC allows it, we don't do multiple
        // pages of search, so if we are trying to load more, we can ignore it
        PluginListType.SEARCH -> !loadMore
        else -> listState(type).shouldFetch(loadMore)
    }

    private fun submitSearch(query: String, delayed: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (delayed) {
                delay(ContentListDefaults.SEARCH_DEBOUNCE_MS)
            }
            updateList(PluginListType.SEARCH, ListState.Ready(emptyList()))
            if (isSearchable(query)) {
                fetchPlugins(PluginListType.SEARCH, loadMore = false)
            }
        }
    }

    // Network Callbacks

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onWPOrgPluginFetched(event: OnWPOrgPluginFetched) {
        if (event.isError) {
            AppLog.e(T.PLUGINS, "An error occurred while fetching the wporg plugin with type: " + event.error.type)
            return
        }
        updateAllPluginListsForSlug(event.pluginSlug)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onPluginDirectoryFetched(event: OnPluginDirectoryFetched) {
        val type = PluginListType.entries.firstOrNull { it.directoryType == event.type } ?: return
        if (event.isError) {
            AppLog.e(
                T.PLUGINS,
                "An error occurred while fetching the plugin directory ${event.type}: ${event.error.type}"
            )
            val current = listState(type)
            updateList(type, ListState.Error(current, event.error.message))
            // An open list with no data shows its own error state. Otherwise the cached data is still shown,
            // so report errors for the open list and the Installed section, ignoring them when offline since
            // the user can keep using the cached data.
            val openList = openList()
            val showsErrorState = openList == type && current.data.isEmpty()
            val isReported = openList == type || type == PluginListType.SITE
            if (isReported && !showsErrorState && networkUtils.isNetworkAvailable()) {
                showSnackbar(R.string.plugin_fetch_error)
            }
        } else {
            updateList(type, ListState.Success(pluginStore.getPluginDirectory(site, event.type), event.canLoadMore))
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onPluginDirectorySearched(event: OnPluginDirectorySearched) {
        if (_uiState.value.searchQuery != event.searchTerm) {
            return
        }
        val current = listState(PluginListType.SEARCH)
        if (event.isError) {
            AppLog.e(T.PLUGINS, "An error occurred while searching the plugin directory")
            // Search results start out empty, so the list shows the error state rather than a snackbar
            updateList(PluginListType.SEARCH, ListState.Error(current, event.error.message))
            return
        }
        // Disable pagination for search
        updateList(PluginListType.SEARCH, ListState.Success(event.plugins, false))
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginConfigured(event: OnSitePluginConfigured) {
        // Errors are handled by the screen that triggered the action (PluginDetailActivity)
        if (!event.isError) updateAllPluginListsForSlug(event.slug)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginDeleted(event: OnSitePluginDeleted) {
        if (event.isError) return
        if (pluginStore.getImmutablePluginBySlug(site, event.slug) == null) {
            // A plugin that isn't on wordpress.org is gone from the store entirely once deleted
            updateList(PluginListType.SITE, listState(PluginListType.SITE).transform { list ->
                list.filter { it.slug != event.slug }
            })
        } else {
            updateAllPluginListsForSlug(event.slug)
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginInstalled(event: OnSitePluginInstalled) {
        if (!event.isError) updateAllPluginListsForSlug(event.slug)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginUpdated(event: OnSitePluginUpdated) {
        if (!event.isError) updateAllPluginListsForSlug(event.slug)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSiteChanged(event: OnSiteChanged) {
        if (event.isError) {
            // Safe to ignore since we are not triggering the action and there is nothing we need to do about it
            return
        }
        val updatedSite = if (site.isUsingWpComRestApi) {
            siteStore.getSiteBySiteId(site.siteId)
        } else {
            siteStore.getSiteByLocalId(site.id)
        }
        updatedSite?.let {
            site = it
            // Row statuses depend on the site (e.g. auto-managed plugins on Atomic sites)
            rowCache.clear()
        }
    }

    // Keeping the data up to date

    private fun updateAllPluginListsForSlug(slug: String?) {
        val updatedPlugin = pluginStore.getImmutablePluginBySlug(site, slug) ?: return
        PluginListType.entries.forEach { type ->
            lists[type] = listState(type).transform { list ->
                val isSiteList = type == PluginListType.SITE
                when {
                    isSiteList && !updatedPlugin.isInstalled -> list.filter { it.slug != slug }
                    isSiteList && list.none { it.slug == slug } ->
                        list.plus(updatedPlugin).sortedBy { it.displayName }
                    else -> list.map { if (it.slug == slug) updatedPlugin else it }
                }
            }
        }
        publish()
    }

    // Helpers

    private fun showInstalledList() = !SiteUtils.isNonAtomicBusinessPlanSite(site)

    private fun homeLists(): List<PluginListType> = listOfNotNull(
        PluginListType.SITE.takeIf { showInstalledList() },
        PluginListType.FEATURED,
        PluginListType.POPULAR,
        PluginListType.NEW
    )

    private fun isSearchable(query: String) = query.length >= MIN_SEARCH_QUERY_LENGTH

    private fun listState(type: PluginListType): PluginListState = lists.getValue(type)

    private fun updateList(type: PluginListType, state: PluginListState) {
        lists[type] = state
        publish()
    }

    private fun publish() {
        _uiState.value = buildUiState()
    }

    /** The full list (or search) shown over the home screen, or null for the home screen. */
    private fun openList(): PluginListType? = savedStateHandle.get<PluginListType>(KEY_OPEN_LIST)?.takeIf {
        it in homeLists() || it == PluginListType.SEARCH
    }

    private fun rows(type: PluginListType): List<PluginRowUiModel> {
        val data = lists.getValue(type).data
        rowCache[type]?.let { (cachedData, rows) -> if (cachedData === data) return rows }
        return data.map { it.toPluginRowUiModel(site) }.also { rowCache[type] = data to it }
    }

    private fun buildUiState(): PluginBrowserUiState {
        val homeLists = homeLists()
        val searchQuery = savedStateHandle[KEY_SEARCH_QUERY] ?: ""
        val sections = homeLists.mapNotNull { type ->
            rows(type).takeIf { it.isNotEmpty() }?.let { PluginSectionUiState(type, it) }
        }
        // Each section stays hidden until it has plugins, so show progress until the first one does
        val isHomeLoading = sections.isEmpty() && homeLists.any {
            val state = lists.getValue(it)
            state is ListState.Init || state.isFetchingFirstPage()
        }
        return PluginBrowserUiState(
            sections = sections,
            isHomeLoading = isHomeLoading,
            // Every section failed (or came back empty) with nothing cached to show
            isHomeError = sections.isEmpty() && !isHomeLoading,
            searchQuery = searchQuery,
            isQuerySearchable = isSearchable(searchQuery),
            list = openList()?.let { buildListUiState(it) }
        )
    }

    private fun buildListUiState(type: PluginListType): PluginListUiState {
        val state = lists.getValue(type)
        val rows = rows(type)
        return PluginListUiState(
            type = type,
            rows = rows,
            isRefreshing = state.isFetchingFirstPage() && rows.isNotEmpty(),
            isInitialLoading = (state.isFetchingFirstPage() || state is ListState.Init) && rows.isEmpty(),
            isLoadingMore = state.isLoadingMore(),
            canLoadMore = (state as? ListState.Success)?.canLoadMore == true,
            // The raw API message isn't user-friendly, so an empty list shows a generic error instead
            isError = state is ListState.Error && rows.isEmpty()
        )
    }

    private fun showSnackbar(messageResId: Int) {
        _snackbarMessages.tryEmit(RsSnackbarMessage(resourceProvider.getString(messageResId)))
    }
}

data class PluginBrowserUiState(
    val sections: List<PluginSectionUiState>,
    val isHomeLoading: Boolean,
    val isHomeError: Boolean,
    val searchQuery: String,
    val isQuerySearchable: Boolean,
    /** The full list (or search) shown over the home screen, or null for the home screen. */
    val list: PluginListUiState?
)

/** A home screen section: one of the plugin lists as a horizontal row of cards. */
data class PluginSectionUiState(val type: PluginBrowserViewModel.PluginListType, val rows: List<PluginRowUiModel>)

data class PluginListUiState(
    val type: PluginBrowserViewModel.PluginListType,
    val rows: List<PluginRowUiModel>,
    val isRefreshing: Boolean,
    val isInitialLoading: Boolean,
    val isLoadingMore: Boolean,
    val canLoadMore: Boolean,
    val isError: Boolean
)
