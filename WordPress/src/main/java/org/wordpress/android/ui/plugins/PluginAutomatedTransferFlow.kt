package org.wordpress.android.ui.plugins

import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.PluginActionBuilder
import org.wordpress.android.fluxc.generated.SiteActionBuilder
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.plugin.PluginDirectoryType
import org.wordpress.android.fluxc.store.PluginStore
import org.wordpress.android.fluxc.store.PluginStore.FetchPluginDirectoryPayload
import org.wordpress.android.fluxc.store.PluginStore.OnPluginDirectoryFetched
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.store.SiteStore.InitiateAutomatedTransferPayload
import org.wordpress.android.fluxc.store.SiteStore.OnAutomatedTransferEligibilityChecked
import org.wordpress.android.fluxc.store.SiteStore.OnAutomatedTransferInitiated
import org.wordpress.android.fluxc.store.SiteStore.OnAutomatedTransferStatusChecked
import org.wordpress.android.fluxc.store.SiteStore.OnSiteChanged
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.ResourceProvider
import javax.inject.Inject

private const val MAX_PLUGIN_CHECK_TRIES = 10
private const val DEFAULT_RETRY_DELAY_MS = 3000L
private const val PLUGIN_RETRY_DELAY_MS = 10000L
private const val ALMOST_DONE_PROGRESS = 99
private const val PERCENT = 100

/**
 * Installs the first plugin on a non-Atomic Business-plan WordPress.com site, which first has to be
 * transferred to Atomic. The steps run in order, each one triggered by the previous step's FluxC event:
 *
 * 1. Check the site's eligibility, then initiate the transfer.
 * 2. Poll the transfer status every few seconds until it completes.
 * 3. Re-fetch the site until it reports `isAutomatedTransfer` (it is a Jetpack site from then on).
 * 4. Fetch the site's plugins, retrying until the plugin shows as installed or the retries run out.
 *
 * The user can't change the site while this runs, since anything they change would be lost when the
 * transfer completes, so the caller blocks the UI with a progress dialog until [Event.Completed] or
 * [Event.Failed].
 */
class PluginAutomatedTransferFlow @Inject constructor(
    private val dispatcher: Dispatcher,
    private val siteStore: SiteStore,
    private val pluginStore: PluginStore,
    private val resourceProvider: ResourceProvider,
    private val analyticsTracker: AnalyticsTrackerWrapper
) {
    sealed interface Event {
        data class Progress(val percent: Int, @StringRes val messageResId: Int) : Event

        /** [isPluginMissing] is true when the plugin still isn't marked as installed after every retry. */
        data class Completed(val site: SiteModel, val isPluginMissing: Boolean) : Event
        data class Failed(val message: String) : Event
    }

    private enum class Phase { ELIGIBILITY, TRANSFER, SITE, PLUGINS }

    private lateinit var scope: CoroutineScope
    private lateinit var site: SiteModel
    private lateinit var slug: String
    private lateinit var onEvent: (Event) -> Unit
    private var phase: Phase? = null
    private var pluginCheckTries = 0

    // True until the first status check after resume() answers
    private var isResuming = false
    private var pendingJob: Job? = null

    val isRunning: Boolean
        get() = phase != null

    fun start(scope: CoroutineScope, site: SiteModel, slug: String, onEvent: (Event) -> Unit) {
        AppLog.v(T.PLUGINS, "Starting the Automated Transfer for '${site.displayName}' by checking its eligibility")
        begin(scope, site, slug, onEvent, Phase.ELIGIBILITY)
        analyticsTracker.track(Stat.AUTOMATED_TRANSFER_CHECK_ELIGIBILITY, site)
        dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferEligibilityAction(site))
    }

    /** Picks a transfer back up after process death by checking where it got to. */
    fun resume(scope: CoroutineScope, site: SiteModel, slug: String, onEvent: (Event) -> Unit) {
        AppLog.v(T.PLUGINS, "Resuming the Automated Transfer by checking its status")
        begin(scope, site, slug, onEvent, Phase.TRANSFER)
        isResuming = true
        dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferStatusAction(site))
    }

    fun cancel() {
        if (isRunning) {
            pendingJob?.cancel()
            phase = null
            dispatcher.unregister(this)
        }
    }

    private fun begin(
        scope: CoroutineScope,
        site: SiteModel,
        slug: String,
        onEvent: (Event) -> Unit,
        phase: Phase
    ) {
        cancel()
        this.scope = scope
        this.site = site
        this.slug = slug
        this.onEvent = onEvent
        this.phase = phase
        pluginCheckTries = 0
        isResuming = false
        dispatcher.register(this)
        onEvent(Event.Progress(0, R.string.plugin_install_first_plugin_progress_dialog_message))
    }

    private fun finish(event: Event) {
        cancel()
        onEvent(event)
    }

    private fun fail(message: String?) {
        // FluxC errors don't always carry a message, and the error dialog would otherwise be empty
        val shown = message?.takeIf { it.isNotBlank() }
            ?: resourceProvider.getString(R.string.plugin_install_site_ineligible_default_error)
        finish(Event.Failed(shown))
    }

    private fun dispatchDelayed(delayMs: Long, dispatch: () -> Unit) {
        pendingJob = scope.launch {
            delay(delayMs)
            dispatch()
        }
    }

    private fun fetchSitePlugins(delayMs: Long) {
        dispatchDelayed(delayMs) {
            val payload = FetchPluginDirectoryPayload(PluginDirectoryType.SITE, site, false)
            dispatcher.dispatch(PluginActionBuilder.newFetchPluginDirectoryAction(payload))
        }
    }

    /**
     * Step 1. The site is either eligible, in which case the transfer is initiated, or not, with a set of
     * error codes. Only the first error is handled; the likely ones are prevented by hiding Plugins.
     */
    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onAutomatedTransferEligibilityChecked(event: OnAutomatedTransferEligibilityChecked) {
        if (phase != Phase.ELIGIBILITY) return
        // Checking isEligible handles `event.isError` implicitly, without the specific error code
        if (event.isEligible) {
            AppLog.v(T.PLUGINS, "The site is eligible for Automated Transfer. Initiating the transfer...")
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_INITIATE, site)
            phase = Phase.TRANSFER
            dispatcher.dispatch(
                SiteActionBuilder.newInitiateAutomatedTransferAction(InitiateAutomatedTransferPayload(site, slug))
            )
            return
        }
        AppLog.e(T.PLUGINS, "Automated Transfer has failed because the site is not eligible!")
        AppLog.e(T.PLUGINS, "Eligibility error codes: ${event.eligibilityErrorCodes}")
        if (event.isError) {
            // Shouldn't happen: normally the call succeeds and returns error codes
            AppLog.e(
                T.PLUGINS,
                "Eligibility API error with type: ${event.error.type} and message: ${event.error.message}"
            )
        }
        val errorCode = event.eligibilityErrorCodes.firstOrNull().orEmpty()
        if (errorCode.equals("transfer_already_exists", ignoreCase = true)) {
            AppLog.v(T.PLUGINS, "Automated Transfer already exists, checking its status...")
            phase = Phase.TRANSFER
            dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferStatusAction(site))
        } else {
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_NOT_ELIGIBLE, site)
            fail(resourceProvider.getString(eligibilityErrorMessage(errorCode)))
        }
    }

    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onAutomatedTransferInitiated(event: OnAutomatedTransferInitiated) {
        if (phase != Phase.TRANSFER) return
        if (event.isError) {
            AppLog.e(
                T.PLUGINS,
                "Automated Transfer failed during initiation with error type ${event.error.type}" +
                    " and message: ${event.error.message}"
            )
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_INITIATION_FAILED, site)
            fail(event.error.message)
        } else {
            AppLog.v(T.PLUGINS, "Automated Transfer is successfully initiated. Checking the status of it...")
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_INITIATED, site)
            dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferStatusAction(site))
        }
    }

    /** Step 2. The transfer takes about a minute; poll until it completes, then re-fetch the site. */
    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onAutomatedTransferStatusChecked(event: OnAutomatedTransferStatusChecked) {
        if (phase != Phase.TRANSFER) return
        val wasResuming = isResuming
        isResuming = false
        if (event.isError && wasResuming) {
            // The process died before the transfer was initiated, so there's no transfer to check: start over
            AppLog.v(T.PLUGINS, "No Automated Transfer to resume, checking the site's eligibility instead")
            phase = Phase.ELIGIBILITY
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_CHECK_ELIGIBILITY, site)
            dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferEligibilityAction(site))
        } else if (event.isError) {
            AppLog.e(
                T.PLUGINS,
                "Automated Transfer failed after initiation with error type ${event.error.type}" +
                    " and message: ${event.error.message}"
            )
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_STATUS_FAILED, site)
            fail(event.error.message)
        } else if (event.isCompleted) {
            AppLog.v(T.PLUGINS, "Automated Transfer is successfully completed. Fetching the site...")
            // Show 99% to leave a second or so to fetch the site and its plugins
            val message = R.string.plugin_install_first_plugin_almost_finished_dialog_message
            onEvent(Event.Progress(ALMOST_DONE_PROGRESS, message))
            analyticsTracker.track(Stat.AUTOMATED_TRANSFER_STATUS_COMPLETE, site)
            phase = Phase.SITE
            dispatcher.dispatch(SiteActionBuilder.newFetchSiteAction(site))
        } else {
            AppLog.v(T.PLUGINS, "Automated Transfer is still in progress: ${event.currentStep}/${event.totalSteps}")
            val percent = if (event.totalSteps > 0) event.currentStep * PERCENT / event.totalSteps else 0
            onEvent(Event.Progress(percent, R.string.plugin_install_first_plugin_progress_dialog_message))
            dispatchDelayed(DEFAULT_RETRY_DELAY_MS) {
                dispatcher.dispatch(SiteActionBuilder.newCheckAutomatedTransferStatusAction(site))
            }
        }
    }

    /**
     * Step 3. Until the fetched site reports the transfer, any change the user makes would be applied to the
     * wrong `SiteModel`, so keep fetching it.
     */
    @Suppress("unused")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onSiteChanged(event: OnSiteChanged) {
        if (phase != Phase.SITE) return
        if (event.isError) {
            AppLog.e(
                T.PLUGINS,
                "Fetching the site after Automated Transfer has failed with error type ${event.error.type}" +
                    " and message: ${event.error.message}"
            )
        } else {
            siteStore.getSiteBySiteId(site.siteId)?.let { site = it }
        }
        if (site.isAutomatedTransfer) {
            AppLog.v(T.PLUGINS, "Site is fetched after Automated Transfer, fetching the site plugins...")
            phase = Phase.PLUGINS
            fetchSitePlugins(0)
        } else {
            dispatchDelayed(DEFAULT_RETRY_DELAY_MS) {
                AppLog.v(T.PLUGINS, "Fetching the site again since the Automated Transfer isn't reflected yet")
                dispatcher.dispatch(SiteActionBuilder.newFetchSiteAction(site))
            }
        }
    }

    /**
     * Step 4. It can take a while for the plugin to show as installed, especially right after a domain
     * registration, so retry before completing anyway.
     */
    @Suppress("unused", "ReturnCount")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onPluginDirectoryFetched(event: OnPluginDirectoryFetched) {
        if (phase != Phase.PLUGINS || event.type != PluginDirectoryType.SITE) return
        if (event.isError) {
            AppLog.e(
                T.PLUGINS,
                "Fetching the plugin directory after Automated Transfer has failed with error type " +
                    "${event.error.type} and message: ${event.error.message}"
            )
            fetchSitePlugins(PLUGIN_RETRY_DELAY_MS)
            return
        }
        val isInstalled = pluginStore.getImmutablePluginBySlug(site, slug)?.isInstalled == true
        if (!isInstalled && pluginCheckTries < MAX_PLUGIN_CHECK_TRIES) {
            AppLog.v(T.PLUGINS, "Plugin is not marked as installed after Automated Transfer yet, fetching again")
            pluginCheckTries++
            fetchSitePlugins(PLUGIN_RETRY_DELAY_MS)
            return
        }
        AppLog.v(T.PLUGINS, "Automated Transfer successfully completed!")
        analyticsTracker.track(Stat.AUTOMATED_TRANSFER_FLOW_COMPLETE, site)
        finish(Event.Completed(site, isPluginMissing = !isInstalled))
    }

    @StringRes
    private fun eligibilityErrorMessage(errorCode: String): Int = when (errorCode) {
        "email_unverified" -> R.string.plugin_install_site_ineligible_email_unverified
        "excessive_disk_space" -> R.string.plugin_install_site_ineligible_excessive_disk_space
        "no_business_plan" -> R.string.plugin_install_site_ineligible_no_business_plan
        "no_vip_sites" -> R.string.plugin_install_site_ineligible_no_vip_sites
        "non_admin_user" -> R.string.plugin_install_site_ineligible_non_admin_user
        "not_domain_owner" -> R.string.plugin_install_site_ineligible_not_domain_owner
        "not_using_custom_domain" -> R.string.plugin_install_site_ineligible_not_using_custom_domain
        "site_graylisted" -> R.string.plugin_install_site_ineligible_site_graylisted
        "site_private" -> R.string.plugin_install_site_ineligible_site_private
        // no_jetpack_sites, no_ssl_certificate, no_wpcom_nameservers, not_resolving_to_wpcom
        else -> R.string.plugin_install_site_ineligible_default_error
    }
}
