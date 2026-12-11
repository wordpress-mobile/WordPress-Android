package org.wordpress.android.ui.plugins

import android.os.Parcelable
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.PluginActionBuilder
import org.wordpress.android.fluxc.generated.SiteActionBuilder
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.plugin.ImmutablePluginModel
import org.wordpress.android.fluxc.model.plugin.PluginDirectoryType
import org.wordpress.android.fluxc.store.PluginStore
import org.wordpress.android.fluxc.store.PluginStore.ConfigureSitePluginErrorType
import org.wordpress.android.fluxc.store.PluginStore.ConfigureSitePluginPayload
import org.wordpress.android.fluxc.store.PluginStore.DeleteSitePluginPayload
import org.wordpress.android.fluxc.store.PluginStore.FetchPluginDirectoryPayload
import org.wordpress.android.fluxc.store.PluginStore.InstallSitePluginErrorType
import org.wordpress.android.fluxc.store.PluginStore.InstallSitePluginPayload
import org.wordpress.android.fluxc.store.PluginStore.OnPluginDirectoryFetched
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginConfigured
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginDeleted
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginInstalled
import org.wordpress.android.fluxc.store.PluginStore.OnSitePluginUpdated
import org.wordpress.android.fluxc.store.PluginStore.OnWPOrgPluginFetched
import org.wordpress.android.fluxc.store.PluginStore.UpdateSitePluginPayload
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.store.SiteStore.OnPlansFetched
import org.wordpress.android.fluxc.store.SiteStore.OnSiteChanged
import org.wordpress.android.ui.plugins.PluginAutomatedTransferFlow.Event as TransferEvent
import org.wordpress.android.ui.rs.RsSnackbarMessage
import org.wordpress.android.ui.rs.checkNetwork
import org.wordpress.android.ui.rs.sendWithRetry
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.util.isDomainCreditAvailable
import org.wordpress.android.viewmodel.ResourceProvider
import javax.inject.Inject

private const val KEY_IS_ACTIVE = "KEY_IS_ACTIVE"
private const val KEY_IS_AUTO_UPDATE_ENABLED = "KEY_IS_AUTO_UPDATE_ENABLED"
private const val KEY_IS_AUTOMATED_TRANSFER_RUNNING = "KEY_IS_AUTOMATED_TRANSFER_RUNNING"
private const val KEY_DIALOG = "KEY_DIALOG"

@Suppress("LargeClass", "TooManyFunctions")
@HiltViewModel
class PluginDetailViewModel @Inject constructor(
    private val dispatcher: Dispatcher,
    private val pluginStore: PluginStore,
    private val siteStore: SiteStore,
    private val networkUtils: NetworkUtilsWrapper,
    private val resourceProvider: ResourceProvider,
    private val analyticsTracker: AnalyticsTrackerWrapper,
    private val automatedTransferFlow: PluginAutomatedTransferFlow,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    sealed interface Event {
        data class OpenUrl(val url: String) : Event
        data class RegisterDomain(val site: SiteModel) : Event

        /** Leaves the screen, showing [messageResId] as a toast since the screen's snackbar host goes with it. */
        data class Finish(@StringRes val messageResId: Int? = null) : Event
    }

    // Written back so a site refreshed by onSiteChanged or Automated Transfer survives process death
    private var site: SiteModel
        get() = requireNotNull(savedStateHandle.get<SiteModel>(WordPress.SITE))
        set(value) {
            savedStateHandle[WordPress.SITE] = value
        }
    private val slug: String = requireNotNull(savedStateHandle.get<String>(PluginDetailActivity.KEY_PLUGIN_SLUG))
    private var plugin: ImmutablePluginModel? = pluginStore.getImmutablePluginBySlug(site, slug)

    private var isConfiguring = false
    private var isInstalling = false
    private var isUpdating = false
    private var isRemoving = false

    // The Active value sent with the latest configure call, so a remove can tell when the site refused to deactivate
    private var lastSentIsActive: Boolean? = null

    // Set once this screen pushes a state to the site, after which a directory fetch (possibly sent before that
    // push) can no longer be trusted to update the switches
    private var hasPushedState = false

    // The plugin state as shown in the UI, which a configure call then pushes to the site
    private var isActive: Boolean
        get() = savedStateHandle[KEY_IS_ACTIVE] ?: false
        set(value) {
            savedStateHandle[KEY_IS_ACTIVE] = value
        }
    private var isAutoUpdateEnabled: Boolean
        get() = savedStateHandle[KEY_IS_AUTO_UPDATE_ENABLED] ?: false
        set(value) {
            savedStateHandle[KEY_IS_AUTO_UPDATE_ENABLED] = value
        }

    private var isRegistered = false

    private val _uiState = MutableStateFlow<PluginDetailUiState?>(null)
    val uiState: StateFlow<PluginDetailUiState?> = _uiState.asStateFlow()

    private val _dialog = MutableStateFlow(savedStateHandle.get<PluginDetailDialog>(KEY_DIALOG))
    val dialog: StateFlow<PluginDetailDialog?> = _dialog.asStateFlow()

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events: Flow<Event> = _events.receiveAsFlow()

    private val _snackbarMessages = Channel<RsSnackbarMessage>(Channel.BUFFERED)
    val snackbarMessages: Flow<RsSnackbarMessage> = _snackbarMessages.receiveAsFlow()

    init {
        val currentPlugin = plugin
        if (currentPlugin == null) {
            _events.trySend(Event.Finish(R.string.plugin_not_found))
        } else {
            dispatcher.register(this)
            isRegistered = true
            if (!savedStateHandle.contains(KEY_IS_ACTIVE)) {
                resetSwitchesFromPlugin()
                // Refresh the wporg plugin, which also fetches fields such as descriptionAsHtml if they're missing
                dispatcher.dispatch(PluginActionBuilder.newFetchWporgPluginAction(slug))
            }
            // Keep the dialogs that wait on the user across process death, but not progress dialogs, whose
            // requests die with the process and would leave them up for good
            viewModelScope.launch {
                _dialog.collect { savedStateHandle[KEY_DIALOG] = it?.takeIf(PluginDetailDialog::isRestorable) }
            }
            if (savedStateHandle[KEY_IS_AUTOMATED_TRANSFER_RUNNING] ?: false) {
                automatedTransferFlow.resume(viewModelScope, site, slug, ::onAutomatedTransferEvent)
            }
            publish()
        }
    }

    override fun onCleared() {
        automatedTransferFlow.cancel()
        if (isRegistered) {
            dispatcher.unregister(this)
        }
        super.onCleared()
    }

    // User actions

    fun onActiveChanged(checked: Boolean) {
        if (!checkConnection()) return
        isActive = checked
        publish()
        dispatchConfigure(force = false)
    }

    fun onAutoUpdateChanged(checked: Boolean) {
        if (!checkConnection()) return
        isAutoUpdateEnabled = checked
        publish()
        dispatchConfigure(force = false)
    }

    fun onInstallClick() {
        // Sites on a wordpress.com subdomain need a custom domain first, which a domain credit might cover
        if (site.url.contains(".wordpress.com")) {
            if (!checkConnection()) return
            _dialog.value = PluginDetailDialog.DomainCreditCheck
            dispatcher.dispatch(SiteActionBuilder.newFetchPlansAction(site))
        } else {
            dispatchInstall()
        }
    }

    fun onRemoveClick() {
        if (!checkConnection()) return
        val plugin = plugin ?: return
        _dialog.value = PluginDetailDialog.ConfirmRemove(
            resourceProvider.getString(
                R.string.plugin_remove_dialog_message,
                plugin.displayName.orEmpty(),
                SiteUtils.getSiteNameOrHomeURL(site)
            )
        )
    }

    fun onRemoveConfirmed() {
        // A sanity check: the remove action is hidden in these cases, but removing must stay impossible.
        // Offline, the configure below would never be sent and nothing would close the progress dialog.
        if (!canBeDisabledOrRemoved() || !checkConnection()) {
            _dialog.value = null
            return
        }
        isRemoving = true
        // Removing deactivates first; since the user sees that, the dialog only says "removing" when it was inactive
        _dialog.value = PluginDetailDialog.Progress(
            if (isActive) {
                pluginString(R.string.plugin_disable_progress_dialog_message)
            } else {
                pluginString(R.string.plugin_remove_progress_dialog_message)
            }
        )
        isActive = false
        publish()
        dispatchConfigure(force = false)
    }

    fun onDomainRegistrationConfirmed() {
        _dialog.value = null
        _events.trySend(Event.RegisterDomain(site))
    }

    /** The user registered a domain, so the site can now go through Automated Transfer. */
    fun onDomainRegistered() {
        analyticsTracker.track(Stat.AUTOMATED_TRANSFER_CUSTOM_DOMAIN_PURCHASED)
        confirmAutomatedTransfer()
    }

    fun onAutomatedTransferConfirmed() {
        _dialog.value = null
        savedStateHandle[KEY_IS_AUTOMATED_TRANSFER_RUNNING] = true
        automatedTransferFlow.start(viewModelScope, site, slug, ::onAutomatedTransferEvent)
    }

    /** Dismisses a cancelable dialog. */
    fun onDialogDismissed() {
        if (_dialog.value is PluginDetailDialog.ConfirmAutomatedTransfer) {
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_CONFIRM_DIALOG_CANCELLED, site)
        }
        _dialog.value = null
    }

    fun onOpenUrl(url: String?) {
        if (!url.isNullOrBlank()) _events.trySend(Event.OpenUrl(url))
    }

    /** Pushes any toggle the user changed while an earlier configure call was in flight, since they're leaving. */
    fun onLeaving() {
        if (isStateChangedSinceLastConfigure()) {
            dispatchConfigure(force = true)
        }
    }

    // Network requests

    /** Returns false when the call isn't sent. */
    private fun dispatchConfigure(force: Boolean): Boolean {
        val plugin = plugin?.takeIf { it.isInstalled }
        val isBusy = !force && isConfiguring
        if (plugin == null || isBusy || !networkUtils.isNetworkAvailable()) return false
        isConfiguring = true
        hasPushedState = true
        lastSentIsActive = isActive
        val payload = ConfigureSitePluginPayload(site, plugin.name, plugin.slug, isActive, isAutoUpdateEnabled)
        dispatcher.dispatch(PluginActionBuilder.newConfigureSitePluginAction(payload))
        return true
    }

    fun onUpdateClick() {
        val plugin = plugin ?: return
        if (!checkConnection() || !PluginUtils.isUpdateAvailable(plugin) || isUpdating) return
        isUpdating = true
        publish()
        val payload = UpdateSitePluginPayload(site, plugin.name, plugin.slug)
        dispatcher.dispatch(PluginActionBuilder.newUpdateSitePluginAction(payload))
    }

    private fun dispatchInstall() {
        val plugin = plugin ?: return
        if (!checkConnection() || plugin.isInstalled || isInstalling) return
        if (SiteUtils.isNonAtomicBusinessPlanSite(site)) {
            confirmAutomatedTransfer()
        } else {
            isInstalling = true
            publish()
            dispatcher.dispatch(PluginActionBuilder.newInstallSitePluginAction(InstallSitePluginPayload(site, slug)))
        }
    }

    private fun dispatchRemove() {
        val plugin = plugin ?: return
        if (!checkConnection()) {
            isRemoving = false
            _dialog.value = null
            return
        }
        _dialog.value = PluginDetailDialog.Progress(pluginString(R.string.plugin_remove_progress_dialog_message))
        dispatcher.dispatch(
            PluginActionBuilder.newDeleteSitePluginAction(DeleteSitePluginPayload(site, plugin.name, slug))
        )
    }

    private fun fetchSitePlugins() {
        val payload = FetchPluginDirectoryPayload(PluginDirectoryType.SITE, site, false)
        dispatcher.dispatch(PluginActionBuilder.newFetchPluginDirectoryAction(payload))
    }

    /**
     * Installing the first plugin transfers the site to Atomic, which locks the site for about a minute, so
     * the user confirms it first.
     */
    private fun confirmAutomatedTransfer() {
        analyticsTracker.track(Stat.AUTOMATED_TRANSFER_CONFIRM_DIALOG_SHOWN, site)
        _dialog.value = PluginDetailDialog.ConfirmAutomatedTransfer
    }

    private fun onAutomatedTransferEvent(event: TransferEvent) {
        when (event) {
            is TransferEvent.Progress -> _dialog.value = PluginDetailDialog.AutomatedTransferProgress(
                event.percent,
                event.messageResId
            )
            is TransferEvent.Failed -> {
                savedStateHandle[KEY_IS_AUTOMATED_TRANSFER_RUNNING] = false
                _dialog.value = PluginDetailDialog.Error(event.message)
            }
            is TransferEvent.Completed -> {
                savedStateHandle[KEY_IS_AUTOMATED_TRANSFER_RUNNING] = false
                _dialog.value = null
                site = event.site
                refreshPlugin()
                // Assume FluxC activated the plugin and enabled auto-updates, as with a regular install
                isActive = true
                isAutoUpdateEnabled = true
                dispatchConfigure(force = true)
                publish()
                if (event.isPluginMissing) {
                    showSnackbar(resourceProvider.getString(R.string.plugin_fetching_error_after_at))
                } else {
                    showSnackbar(pluginString(R.string.plugin_installed_successfully))
                }
            }
        }
    }

    // FluxC callbacks

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onPlansFetched(event: OnPlansFetched) {
        if (_dialog.value != PluginDetailDialog.DomainCreditCheck) {
            AppLog.w(T.PLANS, "User cancelled domain credit checking. Ignoring the result.")
            return
        }
        _dialog.value = null
        val plans = event.plans
        if (event.isError || plans == null) {
            AppLog.e(T.PLANS, "PluginDetailViewModel.onPlansFetched: ${event.error?.type} - ${event.error?.message}")
            showSnackbar(resourceProvider.getString(R.string.plugin_check_domain_credit_error))
        } else if (isDomainCreditAvailable(plans)) {
            _dialog.value = PluginDetailDialog.DomainRegistrationPrompt
        } else {
            dispatchInstall()
        }
    }

    @Suppress("unused", "ReturnCount")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginConfigured(event: OnSitePluginConfigured) {
        val failureResId = R.string.plugin_configuration_failed
        if (!shouldHandleSitePluginEvent(event.site, event.pluginName, failureResId, event.error?.message)) return

        isConfiguring = false
        if (event.isError) {
            handleConfigureError(event)
            return
        }

        val previous = plugin
        val configured = pluginStore.getImmutablePluginBySlug(site, slug)
        if (previous == null || configured == null) {
            _events.trySend(Event.Finish(R.string.plugin_not_found))
            return
        }
        trackConfigurationChanges(previous, configured)
        plugin = configured
        reconcileAfterConfigure(configured)
        publish()
    }

    private fun reconcileAfterConfigure(configured: ImmutablePluginModel) {
        // Only one configure call runs at a time, so if the user (or a remove) changed the state while this
        // one was in flight, push the UI state again
        if (isRemoving && configured.isActive && lastSentIsActive == false) {
            // The site kept the plugin active (e.g. network-activated), so re-sending would loop forever
            cancelRemove()
        } else if (isStateChangedSinceLastConfigure()) {
            // Offline, nothing would ever answer a remove's deactivation and its dialog would never close
            if (!dispatchConfigure(force = false) && isRemoving) cancelRemove()
        } else if (isRemoving && !configured.isActive) {
            // Remove only once the deactivation has reached the site
            dispatchRemove()
            isActive = configured.isActive
        }
    }

    private fun handleConfigureError(event: OnSitePluginConfigured) {
        // The plugin is already gone from the site, so finish removing the local copy without an error
        if (isRemoving && event.error.type == ConfigureSitePluginErrorType.UNKNOWN_PLUGIN) {
            dispatchRemove()
            return
        }
        showSnackbar(resourceProvider.getString(R.string.plugin_configuration_failed, event.error.message.orEmpty()))
        // Go back to the plugin's last known state
        refreshPlugin()
        if (isRemoving) cancelRemove() else resetSwitchesFromPlugin()
        publish()
    }

    /** Ends a remove that can't go ahead, putting the switches back to the plugin's state on the site. */
    private fun cancelRemove() {
        isRemoving = false
        _dialog.value = null
        resetSwitchesFromPlugin()
        showSnackbar(pluginString(R.string.plugin_remove_failed))
    }

    private fun resetSwitchesFromPlugin() {
        plugin?.let {
            isActive = it.isActive
            isAutoUpdateEnabled = it.isAutoUpdateEnabled
        }
    }

    private fun trackConfigurationChanges(previous: ImmutablePluginModel, configured: ImmutablePluginModel) {
        if (previous.isActive != configured.isActive) {
            val stat = if (configured.isActive) Stat.PLUGIN_ACTIVATED else Stat.PLUGIN_DEACTIVATED
            analyticsTracker.track(stat, site)
        }
        if (previous.isAutoUpdateEnabled != configured.isAutoUpdateEnabled) {
            val stat = if (configured.isAutoUpdateEnabled) {
                Stat.PLUGIN_AUTOUPDATE_ENABLED
            } else {
                Stat.PLUGIN_AUTOUPDATE_DISABLED
            }
            analyticsTracker.track(stat, site)
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onWPOrgPluginFetched(event: OnWPOrgPluginFetched) {
        if (slug != event.pluginSlug) return
        if (event.isError) {
            AppLog.e(T.PLUGINS, "An error occurred while fetching wporg plugin $slug with type: ${event.error.type}")
        } else {
            refreshPlugin()
            publish()
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginUpdated(event: OnSitePluginUpdated) {
        val failureResId = R.string.plugin_updated_failed
        if (!shouldHandleSitePluginEvent(event.site, event.pluginName, failureResId, event.error?.message)) return

        isUpdating = false
        if (event.isError) {
            AppLog.e(T.PLUGINS, "Error updating the plugin with type: ${event.error.type}: ${event.error.message}")
            publish()
            _snackbarMessages.sendWithRetry(
                pluginString(R.string.plugin_updated_failed),
                resourceProvider = resourceProvider,
                onRetry = ::onUpdateClick
            )
            return
        }
        refreshPlugin()
        publish()
        showSnackbar(pluginString(R.string.plugin_updated_successfully))
        analyticsTracker.track(Stat.PLUGIN_UPDATED, site)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginInstalled(event: OnSitePluginInstalled) {
        if ((event.site != null && site.id != event.site.id) || slug != event.slug) return

        isInstalling = false
        if (event.isError) {
            AppLog.e(T.PLUGINS, "Error installing the plugin with type: ${event.error.type}: ${event.error.message}")
            if (event.error.type == InstallSitePluginErrorType.PLUGIN_ALREADY_INSTALLED) {
                // Fetch the site's plugins to show it as installed
                fetchSitePlugins()
            } else {
                _snackbarMessages.sendWithRetry(
                    pluginString(R.string.plugin_installed_failed),
                    resourceProvider = resourceProvider,
                    onRetry = ::dispatchInstall
                )
            }
            publish()
            return
        }
        refreshPlugin()
        // FluxC activates the plugin and enables auto-updates after installing it; assume that succeeds
        isActive = true
        isAutoUpdateEnabled = true
        if (plugin?.isInstalled == true) {
            // Treat FluxC's configure as ours, so a toggle or remove waits for it rather than taking its
            // response for their own
            isConfiguring = true
            hasPushedState = true
            lastSentIsActive = true
        }
        publish()
        showSnackbar(pluginString(R.string.plugin_installed_successfully))
        analyticsTracker.track(Stat.PLUGIN_INSTALLED, site)
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSitePluginDeleted(event: OnSitePluginDeleted) {
        val failureResId = R.string.plugin_remove_failed
        if (!shouldHandleSitePluginEvent(event.site, event.pluginName, failureResId, event.error?.message)) return

        val displayName = plugin?.displayName.orEmpty()
        isRemoving = false
        _dialog.value = null
        if (event.isError) {
            AppLog.e(T.PLUGINS, "Error removing the plugin with type: ${event.error.type}: ${event.error.message}")
            val message = errorMessage(event.error.message)
            showSnackbar(resourceProvider.getString(R.string.plugin_updated_failed_detailed, displayName, message))
            return
        }
        analyticsTracker.track(Stat.PLUGIN_REMOVED, site)
        refreshPlugin()
        if (plugin == null) {
            // A plugin that isn't in the wporg directory has nothing left to show
            _events.trySend(Event.Finish())
        } else {
            publish()
            showSnackbar(resourceProvider.getString(R.string.plugin_removed_successfully, displayName))
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSiteChanged(event: OnSiteChanged) {
        if (event.isError) return
        siteStore.reload(site)?.let { site = it }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onPluginDirectoryFetched(event: OnPluginDirectoryFetched) {
        // Automated Transfer handles its own directory fetches
        if (event.isError || automatedTransferFlow.isRunning) return
        val previous = plugin
        refreshPlugin()
        syncStateFromPlugin(previous)
        publish()
    }

    // Helpers

    /** Only for events about an installed plugin: configured, updated and deleted. */
    private fun shouldHandleSitePluginEvent(
        eventSite: SiteModel?,
        eventPluginName: String?,
        @StringRes failureResId: Int,
        error: String?
    ): Boolean {
        if (eventSite == null || eventPluginName == null) {
            showSnackbar(resourceProvider.getString(failureResId, errorMessage(error)))
            return false
        }
        val installedPluginName = plugin?.takeIf { it.isInstalled }?.name
        return site.id == eventSite.id && installedPluginName == eventPluginName
    }

    private fun refreshPlugin() {
        plugin = pluginStore.getImmutablePluginBySlug(site, slug)
    }

    /**
     * Takes the switches from freshly fetched data when it changed the plugin's state on the site, so leaving the
     * screen doesn't push cached values over changes made elsewhere (or deactivate an already-installed plugin).
     * Fetches that leave the state as it was are ignored: they can land while FluxC's own post-install configure
     * is still in flight, and copying the pre-configure state then would undo it. Nor does it touch state that a
     * configure or remove of ours is pushing or has pushed, since the fetch may have been sent before it.
     */
    private fun syncStateFromPlugin(previous: ImmutablePluginModel?) {
        val plugin = plugin ?: return
        if (isConfiguring || isRemoving || hasPushedState) return
        val isChanged = previous == null ||
            previous.isInstalled != plugin.isInstalled ||
            previous.isActive != plugin.isActive ||
            previous.isAutoUpdateEnabled != plugin.isAutoUpdateEnabled
        if (isChanged) resetSwitchesFromPlugin()
    }

    private fun isStateChangedSinceLastConfigure(): Boolean {
        val plugin = plugin ?: return false
        return plugin.isInstalled &&
            (plugin.isActive != isActive || plugin.isAutoUpdateEnabled != isAutoUpdateEnabled)
    }

    // Jetpack can't be removed since the app would stop working with the site, nor can auto-managed plugins
    private fun canBeDisabledOrRemoved(): Boolean {
        val plugin = plugin ?: return false
        return plugin.isInstalled && !PluginUtils.isJetpack(plugin) && !PluginUtils.isAutoManaged(site, plugin)
    }

    private fun checkConnection() = _snackbarMessages.checkNetwork(networkUtils, resourceProvider)

    private fun pluginString(@StringRes resId: Int) = resourceProvider.getString(resId, plugin?.displayName.orEmpty())

    private fun errorMessage(message: String?) = message ?: resourceProvider.getString(R.string.unknown)

    private fun showSnackbar(message: String) {
        _snackbarMessages.trySend(RsSnackbarMessage(message))
    }

    private fun publish() {
        val plugin = plugin ?: return
        _uiState.value = plugin.toUiState()
    }

    private fun ImmutablePluginModel.toUiState(): PluginDetailUiState {
        val isAutoManaged = PluginUtils.isAutoManaged(site, this)
        val isUpdateAvailable = PluginUtils.isUpdateAvailable(this)
        return PluginDetailUiState(
            slug = this@PluginDetailViewModel.slug,
            name = displayName.orEmpty(),
            iconUrl = icon.orEmpty(),
            bannerUrl = banner.orEmpty(),
            bylineHtml = bylineHtml(),
            version = versionUiState(isAutoManaged, isUpdateAvailable),
            primaryAction = when {
                isUpdating || isInstalling -> PluginPrimaryAction.IN_PROGRESS
                !isInstalled -> PluginPrimaryAction.INSTALL
                isAutoManaged -> PluginPrimaryAction.NONE
                isUpdateAvailable -> PluginPrimaryAction.UPDATE
                else -> PluginPrimaryAction.INSTALLED
            },
            siteSettings = if (isInstalled && !isAutoManaged) {
                PluginSiteSettingsUiState(
                    canDisableOrRemove = canBeDisabledOrRemoved(),
                    isActive = this@PluginDetailViewModel.isActive,
                    // Atomic sites manage plugin updates themselves
                    showAutoUpdateSwitch = !site.isAutomatedTransfer,
                    isAutoUpdateEnabled = this@PluginDetailViewModel.isAutoUpdateEnabled,
                    settingsUrl = settingsUrl?.takeIf { isActive && it.isNotBlank() }
                )
            } else {
                null
            },
            wpOrgUrl = "https://wordpress.org/plugins/${this@PluginDetailViewModel.slug}",
            homepageUrl = homepageUrl,
            details = if (doesHaveWPOrgPluginDetails()) wpOrgDetails(isUpdateAvailable) else null
        )
    }

    private fun ImmutablePluginModel.bylineHtml(): String {
        authorAsHtml?.takeIf { it.isNotBlank() }?.let { return it }
        val authorName = authorName.orEmpty()
        val authorUrl = authorUrl
        val author = if (authorUrl.isNullOrBlank()) authorName else "<a href='$authorUrl'>$authorName</a>"
        return resourceProvider.getString(R.string.plugin_byline, author)
    }

    private fun ImmutablePluginModel.versionUiState(
        isAutoManaged: Boolean,
        isUpdateAvailable: Boolean
    ): PluginVersionUiState {
        val installed = installedVersion?.takeIf { it.isNotBlank() } ?: "?"
        val available = wpOrgPluginVersion
        val (primary, secondary) = when {
            isInstalled && !isAutoManaged && isUpdateAvailable ->
                resourceProvider.getString(R.string.plugin_available_version, available.orEmpty()) to
                    resourceProvider.getString(R.string.plugin_installed_version, installed)
            isInstalled && !isAutoManaged -> resourceProvider.getString(R.string.plugin_version, installed) to null
            !available.isNullOrBlank() -> resourceProvider.getString(R.string.plugin_version, available) to null
            else -> null to null
        }
        return PluginVersionUiState(primary, secondary)
    }

    private fun ImmutablePluginModel.wpOrgDetails(isUpdateAvailable: Boolean) = PluginWpOrgDetailsUiState(
        info = PluginInfoUiState(
            version = wpOrgPluginVersion.orEmpty(),
            lastUpdated = lastUpdatedForWPOrgPlugin.orEmpty(),
            requiredWordPressVersion = requiredWordPressVersion.orEmpty(),
            siteWordPressVersion = site.softwareVersion?.takeIf { it.isNotBlank() } ?: "?"
        ),
        // What's new matters most when there's an update to install, otherwise the description does
        sections = listOf(
            PluginSection(R.string.plugin_description, descriptionAsHtml, initiallyExpanded = !isUpdateAvailable),
            PluginSection(R.string.plugin_installation, installationInstructionsAsHtml),
            PluginSection(R.string.plugin_whatsnew, whatsNewAsHtml, initiallyExpanded = isUpdateAvailable),
            PluginSection(R.string.plugin_faq, faqAsHtml)
        ),
        ratings = PluginRatingsUiState(
            numberOfRatings = numberOfRatings,
            downloadCount = downloadCount,
            // Five stars first, as on wordpress.org
            ratingsPerStar = listOf(
                R.string.plugin_five_stars to numberOfRatingsOfFive,
                R.string.plugin_four_stars to numberOfRatingsOfFour,
                R.string.plugin_three_stars to numberOfRatingsOfThree,
                R.string.plugin_two_stars to numberOfRatingsOfTwo,
                R.string.plugin_one_stars to numberOfRatingsOfOne
            ),
            averageRating = averageStarRating,
            reviewsUrl = "https://wordpress.org/plugins/${this@PluginDetailViewModel.slug}/#reviews"
        )
    )
}

data class PluginDetailUiState(
    val slug: String,
    val name: String,
    val iconUrl: String,
    val bannerUrl: String,
    val bylineHtml: String,
    val version: PluginVersionUiState,
    val primaryAction: PluginPrimaryAction,
    val siteSettings: PluginSiteSettingsUiState?,
    val wpOrgUrl: String,
    val homepageUrl: String?,
    val details: PluginWpOrgDetailsUiState?
)

enum class PluginPrimaryAction { INSTALL, UPDATE, INSTALLED, IN_PROGRESS, NONE }

data class PluginVersionUiState(val primary: String?, val secondary: String?)

data class PluginInfoUiState(
    val version: String,
    val lastUpdated: String,
    val requiredWordPressVersion: String,
    val siteWordPressVersion: String
)

data class PluginSiteSettingsUiState(
    /** Shows the Active switch and the remove action. */
    val canDisableOrRemove: Boolean,
    val isActive: Boolean,
    val showAutoUpdateSwitch: Boolean,
    val isAutoUpdateEnabled: Boolean,
    val settingsUrl: String?
)

data class PluginWpOrgDetailsUiState(
    val info: PluginInfoUiState,
    val sections: List<PluginSection>,
    val ratings: PluginRatingsUiState
)

data class PluginSection(@StringRes val titleResId: Int, val html: String?, val initiallyExpanded: Boolean = false)

data class PluginRatingsUiState(
    val numberOfRatings: Int,
    val downloadCount: Int,
    /** Each star rating's label and number of ratings. */
    val ratingsPerStar: List<Pair<Int, Int>>,
    val averageRating: Int,
    val reviewsUrl: String
)

sealed interface PluginDetailDialog : Parcelable {
    /** Whether the dialog can come back after process death; progress dialogs can't, their requests are gone. */
    val isRestorable: Boolean get() = true

    @Parcelize
    data class ConfirmRemove(val message: String) : PluginDetailDialog

    @Parcelize
    data class Progress(val message: String) : PluginDetailDialog {
        override val isRestorable get() = false
    }

    @Parcelize
    data object DomainCreditCheck : PluginDetailDialog {
        override val isRestorable get() = false
    }

    @Parcelize
    data object DomainRegistrationPrompt : PluginDetailDialog

    @Parcelize
    data object ConfirmAutomatedTransfer : PluginDetailDialog

    @Parcelize
    data class AutomatedTransferProgress(val percent: Int, @StringRes val messageResId: Int) : PluginDetailDialog {
        override val isRestorable get() = false
    }

    @Parcelize
    data class Error(val message: String) : PluginDetailDialog
}
