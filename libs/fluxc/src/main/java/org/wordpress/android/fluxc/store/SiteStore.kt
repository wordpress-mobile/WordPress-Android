package org.wordpress.android.fluxc.store

import android.text.TextUtils
import androidx.annotation.VisibleForTesting
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode.ASYNC
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.Payload
import org.wordpress.android.fluxc.action.SiteAction
import org.wordpress.android.fluxc.action.SiteAction.CHECKED_AUTOMATED_TRANSFER_ELIGIBILITY
import org.wordpress.android.fluxc.action.SiteAction.CHECKED_AUTOMATED_TRANSFER_STATUS
import org.wordpress.android.fluxc.action.SiteAction.CHECKED_IS_WPCOM_URL
import org.wordpress.android.fluxc.action.SiteAction.CHECK_AUTOMATED_TRANSFER_ELIGIBILITY
import org.wordpress.android.fluxc.action.SiteAction.CHECK_AUTOMATED_TRANSFER_STATUS
import org.wordpress.android.fluxc.action.SiteAction.COMPLETED_QUICK_START
import org.wordpress.android.fluxc.action.SiteAction.COMPLETE_QUICK_START
import org.wordpress.android.fluxc.action.SiteAction.CREATE_NEW_SITE
import org.wordpress.android.fluxc.action.SiteAction.DELETED_SITE
import org.wordpress.android.fluxc.action.SiteAction.DELETE_SITE
import org.wordpress.android.fluxc.action.SiteAction.DESIGNATED_MOBILE_EDITOR_FOR_ALL_SITES
import org.wordpress.android.fluxc.action.SiteAction.DESIGNATE_MOBILE_EDITOR
import org.wordpress.android.fluxc.action.SiteAction.DESIGNATE_MOBILE_EDITOR_FOR_ALL_SITES
import org.wordpress.android.fluxc.action.SiteAction.EXPORTED_SITE
import org.wordpress.android.fluxc.action.SiteAction.EXPORT_SITE
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_BLOCK_LAYOUTS
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_CONNECT_SITE_INFO
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_JETPACK_CAPABILITIES
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_PLANS
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_PRIVATE_ATOMIC_COOKIE
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_SITE_EDITORS
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_USER_ROLES
import org.wordpress.android.fluxc.action.SiteAction.FETCHED_WPCOM_SITE_BY_URL
import org.wordpress.android.fluxc.action.SiteAction.FETCH_BLOCK_LAYOUTS
import org.wordpress.android.fluxc.action.SiteAction.FETCH_CONNECT_SITE_INFO
import org.wordpress.android.fluxc.action.SiteAction.FETCH_JETPACK_CAPABILITIES
import org.wordpress.android.fluxc.action.SiteAction.FETCH_PLANS
import org.wordpress.android.fluxc.action.SiteAction.FETCH_POST_FORMATS
import org.wordpress.android.fluxc.action.SiteAction.FETCH_PRIVATE_ATOMIC_COOKIE
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITE
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITES
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITES_XML_RPC_FROM_APPLICATION_PASSWORD
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITE_EDITORS
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITE_WP_API
import org.wordpress.android.fluxc.action.SiteAction.FETCH_SITE_WP_API_FROM_APPLICATION_PASSWORD
import org.wordpress.android.fluxc.action.SiteAction.FETCH_USER_ROLES
import org.wordpress.android.fluxc.action.SiteAction.FETCH_WPCOM_SITE_BY_URL
import org.wordpress.android.fluxc.action.SiteAction.HIDE_SITES
import org.wordpress.android.fluxc.action.SiteAction.INITIATED_AUTOMATED_TRANSFER
import org.wordpress.android.fluxc.action.SiteAction.INITIATE_AUTOMATED_TRANSFER
import org.wordpress.android.fluxc.action.SiteAction.IS_WPCOM_URL
import org.wordpress.android.fluxc.action.SiteAction.REMOVE_ALL_SITES
import org.wordpress.android.fluxc.action.SiteAction.REMOVE_SITE
import org.wordpress.android.fluxc.action.SiteAction.REMOVE_WPCOM_AND_JETPACK_SITES
import org.wordpress.android.fluxc.action.SiteAction.SHOW_SITES
import org.wordpress.android.fluxc.action.SiteAction.UPDATE_SITE
import org.wordpress.android.fluxc.action.SiteAction.UPDATE_SITES
import org.wordpress.android.fluxc.action.SiteAction.UPDATE_APPLICATION_PASSWORD
import org.wordpress.android.fluxc.action.SiteAction.REMOVE_APPLICATION_PASSWORD
import org.wordpress.android.fluxc.annotations.action.Action
import org.wordpress.android.fluxc.model.JetpackCapability
import org.wordpress.android.fluxc.model.PlanModel
import org.wordpress.android.fluxc.model.PostFormatModel
import org.wordpress.android.fluxc.model.RoleModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.SitesModel
import org.wordpress.android.fluxc.model.jetpacksocial.JetpackSocial
import org.wordpress.android.fluxc.model.jetpacksocial.JetpackSocialMapper
import org.wordpress.android.fluxc.network.BaseRequest.BaseNetworkError
import org.wordpress.android.fluxc.network.BaseRequest.GenericErrorType
import org.wordpress.android.fluxc.network.rest.wpapi.WPAPINetworkError
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordCreationResult
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordCredentials
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordDeletionResult
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordsConfiguration
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordsManager
import org.wordpress.android.fluxc.network.rest.wpapi.site.SiteRsApiRestClient
import org.wordpress.android.fluxc.network.rest.wpapi.site.SiteWPAPIRestClient
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequest.WPComGsonNetworkError
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequestBuilder.Response.Error
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequestBuilder.Response.Success
import org.wordpress.android.fluxc.network.rest.wpcom.site.GutenbergLayout
import org.wordpress.android.fluxc.network.rest.wpcom.site.GutenbergLayoutCategory
import org.wordpress.android.fluxc.network.rest.wpcom.site.PrivateAtomicCookie
import org.wordpress.android.fluxc.network.rest.wpcom.site.PrivateAtomicCookieResponse
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient.DeleteSiteResponsePayload
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient.ExportSiteResponsePayload
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient.FetchWPComSiteResponsePayload
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient.IsWPComResponsePayload
import org.wordpress.android.fluxc.network.rest.wpcom.site.SiteRestClient.NewSiteResponsePayload
import org.wordpress.android.fluxc.network.xmlrpc.site.SiteXMLRPCClient
import org.wordpress.android.fluxc.persistence.JetpackCPConnectedSiteModel
import org.wordpress.android.fluxc.persistence.JetpackCPConnectedSitesDao
import org.wordpress.android.fluxc.persistence.JetpackCPConnectedSitesDao.JetpackCPConnectedSiteEntity
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.persistence.SiteSqlUtils
import org.wordpress.android.fluxc.persistence.SiteSqlUtils.DuplicateSiteException
import org.wordpress.android.fluxc.persistence.jetpacksocial.JetpackSocialDao
import org.wordpress.android.fluxc.store.SiteStore.AccessCookieErrorType.INVALID_RESPONSE
import org.wordpress.android.fluxc.store.SiteStore.AccessCookieErrorType.NON_PRIVATE_AT_SITE
import org.wordpress.android.fluxc.store.SiteStore.AccessCookieErrorType.SITE_MISSING_FROM_STORE
import org.wordpress.android.fluxc.store.SiteStore.DeleteSiteErrorType.INVALID_SITE
import org.wordpress.android.fluxc.store.SiteStore.ExportSiteErrorType.GENERIC_ERROR
import org.wordpress.android.fluxc.store.SiteStore.LaunchSiteErrorType.ALREADY_LAUNCHED
import org.wordpress.android.fluxc.store.SiteStore.PlansErrorType.NOT_AVAILABLE
import org.wordpress.android.fluxc.store.SiteStore.SelfHostedErrorType.NOT_SET
import org.wordpress.android.fluxc.store.SiteStore.SiteErrorType.DUPLICATE_SITE
import org.wordpress.android.fluxc.store.SiteStore.SiteErrorType.UNAUTHORIZED
import org.wordpress.android.fluxc.tools.CoroutineEngine
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.fluxc.utils.SiteErrorUtils
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.VersionUtils
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * The highest WordPress version any `VersionUtils.checkMinimalVersion` gate in the app asks for: My Site ->
 * Plugins needs 5.5, the editor's `/wp-block-editor/v1/settings` fetch 5.8, gallery-block v2 5.9, and the
 * media library's Documents filter 6.9 (`MediaStore.getFetchMimeTypeFilter`). A row recorded at or above this
 * can learn nothing more from reading its version again, which is what bounds the XML-RPC probe in
 * `SiteStore.fetchSelfHostedRestSite`. Raise it if a higher gate is ever added.
 */
private const val HIGHEST_WP_VERSION_GATE = "6.9"

/** Prefix for the version-read logs in [SiteStore.fetchSelfHostedRestSite], so a refresh can be grepped. */
private const val VERSION_LOG_TAG = "[CMM-2940]"

/**
 * SQLite based only. There is no in memory copy of mapped data, everything is queried from the DB.
 *
 * NOTE: This class needs to be open because it's mocked in android tests in the WPAndroid project.
 *       TODO: consider adding https://kotlinlang.org/docs/all-open-plugin.html
 */
@Suppress("LargeClass", "ForbiddenComment")
@Singleton
open class SiteStore @Inject constructor(
    dispatcher: Dispatcher?,
    private val postSqlUtils: PostSqlUtils,
    private val siteRestClient: SiteRestClient,
    private val siteXMLRPCClient: SiteXMLRPCClient,
    private val siteWPAPIRestClient: SiteWPAPIRestClient,
    private val siteRsApiRestClient: SiteRsApiRestClient,
    private val privateAtomicCookie: PrivateAtomicCookie,
    private val siteSqlUtils: SiteSqlUtils,
    private val jetpackCPConnectedSitesDao: JetpackCPConnectedSitesDao,
    private val jetpackSocialDao: JetpackSocialDao,
    private val jetpackSocialMapper: JetpackSocialMapper,
    private val coroutineEngine: CoroutineEngine,
    private val appLogWrapper: AppLogWrapper
) : Store(dispatcher) {
    @Inject internal lateinit var applicationPasswordsManagerProvider: Provider<ApplicationPasswordsManager>
    @Inject internal lateinit var applicationPasswordsConfigurationProvider: Provider<ApplicationPasswordsConfiguration>

    /**
     * Local ids whose WordPress version this process has already tried to read over XML-RPC. See
     * [fetchSelfHostedRestSite]. Concurrent because several sites can refresh at once on app open.
     */
    private val versionProbedSiteIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    // Payloads
    data class CompleteQuickStartPayload(
        @JvmField val site: SiteModel,
        @JvmField val variant: String
    ) : Payload<BaseNetworkError>()

    data class RefreshSitesXMLRPCApplicationPasswordCredentialsPayload(
        @JvmField val username: String = "",
        @JvmField val password: String = "",
        @JvmField val url: String = "",
        @JvmField val apiRootUrl: String = "",
    ) : Payload<BaseNetworkError>()

    data class FetchWPAPISitePayload(
        val url: String,
        val username: String? = null,
        val password: String? = null,
        val isApplicationPassword: Boolean = false,
    ) : Payload<BaseNetworkError>()

    data class FetchSitesPayload @JvmOverloads constructor(
        @JvmField val filters: List<SiteFilter> = ArrayList(),
        @JvmField val filterJetpackConnectedPackageSite: Boolean = false
    ) : Payload<BaseNetworkError>()

    /**
     * Holds the new site parameters for site creation
     *
     * @param siteName The domain of the site
     * @param siteTitle The title of the site
     * @param language The language of the site
     * @param timeZoneId The timezone of the site
     * @param visibility The visibility of the site (public or private)
     * @param segmentId The segment that the site belongs to
     * @param siteDesign The design template of the site
     * @param dryRun If set to true the call only validates the parameters passed
     */
    data class NewSitePayload(
        @JvmField val siteName: String?,
        @JvmField val siteTitle: String?,
        @JvmField val language: String,
        @JvmField val timeZoneId: String?,
        @JvmField val visibility: SiteVisibility,
        @JvmField val segmentId: Long? = null,
        @JvmField val siteDesign: String? = null,
        @JvmField val dryRun: Boolean,
        @JvmField val findAvailableUrl: Boolean? = null,
        @JvmField val siteCreationFlow: String? = null
    ) : Payload<BaseNetworkError>() {
        constructor(
            siteName: String?,
            language: String,
            visibility: SiteVisibility,
            dryRun: Boolean
        ) : this(siteName, null, language, null, visibility, null, null, dryRun)

        constructor(
            siteName: String?,
            language: String,
            visibility: SiteVisibility,
            segmentId: Long?,
            dryRun: Boolean
        ) : this(siteName, null, language, null, visibility, segmentId, null, dryRun)

        constructor(
            siteName: String?,
            language: String,
            timeZoneId: String,
            visibility: SiteVisibility,
            dryRun: Boolean
        ) : this(siteName, null, language, timeZoneId, visibility, null, null, dryRun)

        constructor(
            siteName: String?,
            siteTitle: String?,
            language: String,
            timeZoneId: String,
            visibility: SiteVisibility,
            findAvailableUrl: Boolean?,
            dryRun: Boolean
        ) : this(siteName, siteTitle, language, timeZoneId, visibility, null, null, dryRun, findAvailableUrl)
    }

    data class FetchedPostFormatsPayload(
        @JvmField val site: SiteModel,
        @JvmField val postFormats: List<PostFormatModel>
    ) : Payload<PostFormatsError>()

    data class DesignateMobileEditorForAllSitesPayload
    @JvmOverloads constructor(
        @JvmField val editor: String,
        @JvmField val setOnlyIfEmpty: Boolean = true
    ) : Payload<SiteEditorsError>()

    data class DesignateMobileEditorPayload(
        @JvmField val site: SiteModel,
        @JvmField val editor: String
    ) : Payload<SiteEditorsError>()

    data class FetchedEditorsPayload(
        @JvmField val site: SiteModel,
        @JvmField val webEditor: String,
        @JvmField val mobileEditor: String
    ) : Payload<SiteEditorsError>()

    data class FetchBlockLayoutsPayload(
        @JvmField val site: SiteModel,
        @JvmField val supportedBlocks: List<String>?,
        @JvmField val previewWidth: Float?,
        @JvmField val previewHeight: Float?,
        @JvmField val scale: Float?,
        @JvmField val isBeta: Boolean?,
        @JvmField val preferCache: Boolean?
    ) : Payload<BaseNetworkError>()

    data class FetchedBlockLayoutsResponsePayload(
        @JvmField val site: SiteModel,
        @JvmField val layouts: List<GutenbergLayout>? = null,
        @JvmField val categories: List<GutenbergLayoutCategory>? = null
    ) : Payload<SiteError>() {
        constructor(site: SiteModel, error: SiteError?) : this(site) {
            this.error = error
        }
    }

    sealed class FetchedJetpackSocialResult {
        data class Success(
            @JvmField val jetpackSocial: JetpackSocial,
        ) : FetchedJetpackSocialResult()

        data class Error(val error: SiteError): FetchedJetpackSocialResult()
    }

    data class DesignateMobileEditorForAllSitesResponsePayload(
        @JvmField val editors: Map<String, String>? = null
    ) : Payload<SiteEditorsError>()

    data class FetchedUserRolesPayload(
        @JvmField val site: SiteModel,
        @JvmField val roles: List<RoleModel>
    ) : Payload<UserRolesError>()

    data class FetchedPlansPayload(
        @JvmField val site: SiteModel,
        @JvmField val plans: List<PlanModel>? = null
    ) : Payload<PlansError>() {
        constructor(site: SiteModel, error: PlansError) : this(site) {
            this.error = error
        }
    }

    data class FetchedPrivateAtomicCookiePayload(
        @JvmField val site: SiteModel,
        @JvmField val cookie: PrivateAtomicCookieResponse?
    ) : Payload<PrivateAtomicCookieError>()

    data class FetchPrivateAtomicCookiePayload(@JvmField val siteId: Long)
    data class FetchJetpackCapabilitiesPayload(@JvmField val remoteSiteId: Long)
    data class FetchedJetpackCapabilitiesPayload(
        @JvmField val remoteSiteId: Long,
        @JvmField val capabilities: List<JetpackCapability> = listOf()
    ) : Payload<JetpackCapabilitiesError>() {
        constructor(remoteSiteId: Long, error: JetpackCapabilitiesError) : this(remoteSiteId) {
            this.error = error
        }
    }

    data class OnJetpackCapabilitiesFetched(
        @JvmField val remoteSiteId: Long,
        @JvmField val capabilities: List<JetpackCapability> = listOf(),
        @JvmField val error: JetpackCapabilitiesError? = null
    ) : OnChanged<JetpackCapabilitiesError>()

    data class ConnectSiteInfoPayload
    @JvmOverloads constructor(
        @JvmField val url: String,
        @JvmField val exists: Boolean = false,
        @JvmField val isWordPress: Boolean = false,
        @JvmField val hasJetpack: Boolean = false,
        @JvmField val isJetpackActive: Boolean = false,
        @JvmField val isJetpackConnected: Boolean = false,
        @JvmField val isWPCom: Boolean = false,
        @JvmField val urlAfterRedirects: String? = null
    ) : Payload<SiteError>() {
        constructor(url: String, error: SiteError?) : this(url) {
            this.error = error
        }

        fun description(): String {
            return String.format(
                Locale.US,
                "url: %s, e: %b, wp: %b, jp: %b, wpcom: %b, urlAfterRedirects: %s",
                url, exists, isWordPress, hasJetpack, isWPCom, urlAfterRedirects
            )
        }
    }

    data class InitiateAutomatedTransferPayload(
        @JvmField val site: SiteModel,
        @JvmField val pluginSlugToInstall: String
    ) : Payload<AutomatedTransferError>()

    data class AutomatedTransferEligibilityResponsePayload
    @JvmOverloads constructor(
        @JvmField val site: SiteModel,
        @JvmField val isEligible: Boolean = false,
        @JvmField val errorCodes: List<String> = listOf()
    ) : Payload<AutomatedTransferError>() {
        constructor(site: SiteModel, error: AutomatedTransferError) : this(site) {
            this.error = error
        }
    }

    data class InitiateAutomatedTransferResponsePayload
    @JvmOverloads constructor(
        @JvmField val site: SiteModel,
        @JvmField val pluginSlugToInstall: String,
        @JvmField val success: Boolean = false
    ) : Payload<AutomatedTransferError>()

    data class AutomatedTransferStatusResponsePayload(
        @JvmField val site: SiteModel,
        @JvmField val status: String? = null,
        @JvmField val currentStep: Int = 0,
        @JvmField val totalSteps: Int = 0
    ) : Payload<AutomatedTransferError>() {
        constructor(site: SiteModel, error: AutomatedTransferError?) : this(site) {
            this.error = error
        }
    }

    data class SiteError @JvmOverloads constructor(
        @JvmField val type: SiteErrorType,
        @JvmField val message: String? = null,
        @JvmField val selfHostedErrorType: SelfHostedErrorType = NOT_SET
    ) : OnChangedError

    data class SiteEditorsError internal constructor(
        @JvmField val type: SiteEditorsErrorType?,
        @JvmField val message: String
    ) : OnChangedError {
        constructor(type: SiteEditorsErrorType?) : this(type, "")
    }

    data class PostFormatsError @JvmOverloads constructor(
        @JvmField val type: PostFormatsErrorType,
        @JvmField val message: String? = ""
    ) : OnChangedError

    data class UserRolesError internal constructor(
        @JvmField val type: UserRolesErrorType?,
        @JvmField val message: String
    ) : OnChangedError {
        constructor(type: UserRolesErrorType?) : this(type, "")
    }

    data class NewSiteError(@JvmField val type: NewSiteErrorType, @JvmField val message: String) : OnChangedError
    data class DeleteSiteError(
        @JvmField val type: DeleteSiteErrorType,
        @JvmField val message: String = ""
    ) : OnChangedError {
        constructor(errorType: String, message: String) : this(DeleteSiteErrorType.fromString(errorType), message)
    }

    data class ExportSiteError(@JvmField val type: ExportSiteErrorType) : OnChangedError
    data class AutomatedTransferError(@JvmField val type: AutomatedTransferErrorType?, @JvmField val message: String?) :
            OnChangedError {
        constructor(type: String, message: String) : this(AutomatedTransferErrorType.fromString(type), message)
    }

    data class QuickStartError(@JvmField val type: QuickStartErrorType, @JvmField val message: String?) : OnChangedError

    // OnChanged Events
    data class OnSiteChanged(
        @JvmField val rowsAffected: Int = 0,
        @JvmField val updatedSites: List<SiteModel> = emptyList()
    ) : OnChanged<SiteError>() {
        constructor(rowsAffected: Int = 0, siteError: SiteError?) : this(rowsAffected) {
            this.error = siteError
        }

        constructor(siteError: SiteError) : this(0, siteError)
    }

    data class OnSiteRemoved(@JvmField val mRowsAffected: Int) : OnChanged<SiteError>()
    data class OnAllSitesRemoved(@JvmField val mRowsAffected: Int) : OnChanged<SiteError>()
    data class OnBlockLayoutsFetched(
        @JvmField val layouts: List<GutenbergLayout>?,
        @JvmField val categories: List<GutenbergLayoutCategory>?
    ) : OnChanged<SiteError>() {
        constructor(
            layouts: List<GutenbergLayout>?,
            categories: List<GutenbergLayoutCategory>?,
            error: SiteError?
        ) : this(layouts, categories) {
            this.error = error
        }
    }

    data class OnNewSiteCreated(
        @JvmField val dryRun: Boolean = false,
        @JvmField val url: String? = null,
        @JvmField val newSiteRemoteId: Long = 0
    ) : OnChanged<NewSiteError>() {
        constructor(dryRun: Boolean, url: String?, newSiteRemoteId: Long, error: NewSiteError?) : this(
                dryRun,
                url,
                newSiteRemoteId
        ) {
            this.error = error
        }
    }

    data class OnSiteDeleted(@JvmField val deleteSiteError: DeleteSiteError?) : OnChanged<DeleteSiteError>() {
        init {
            this.error = deleteSiteError
        }
    }

    class OnSiteExported() : OnChanged<ExportSiteError>() {
        constructor(error: ExportSiteError?) : this() {
            this.error = error
        }
    }

    data class OnPostFormatsChanged(@JvmField val site: SiteModel) : OnChanged<PostFormatsError>()
    data class OnSiteEditorsChanged(
        @JvmField val site: SiteModel,
        @JvmField val rowsAffected: Int = 0
    ) : OnChanged<SiteEditorsError>() {
        constructor(site: SiteModel, error: SiteEditorsError?) : this(site) {
            this.error = error
        }
    }

    data class OnAllSitesMobileEditorChanged(
        @JvmField val rowsAffected: Int = 0,
            // True when all sites are self-hosted or wpcom backend response
        @JvmField val isNetworkResponse: Boolean = false,
        @JvmField val siteEditorsError: SiteEditorsError? = null
    ) : OnChanged<SiteEditorsError>() {
        init {
            this.error = siteEditorsError
        }
    }

    data class OnUserRolesChanged(@JvmField val site: SiteModel) : OnChanged<UserRolesError>()
    data class OnPlansFetched(
        @JvmField val site: SiteModel,
        @JvmField val plans: List<PlanModel>?
    ) : OnChanged<PlansError>() {
        constructor(
            site: SiteModel,
            plans: List<PlanModel>?,
            error: PlansError?
        ) : this(site, plans) {
            this.error = error
        }
    }

    data class OnPrivateAtomicCookieFetched(
        @JvmField val site: SiteModel?,
        @JvmField val success: Boolean,
        @JvmField val privateAtomicCookieError: PrivateAtomicCookieError? = null
    ) : OnChanged<PrivateAtomicCookieError>() {
        init {
            this.error = privateAtomicCookieError
        }
    }

    data class OnURLChecked(
        @JvmField val url: String,
        @JvmField val isWPCom: Boolean = false,
        val siteError: SiteError? = null
    ) : OnChanged<SiteError>() {
        init {
            this.error = siteError
        }
    }

    data class OnConnectSiteInfoChecked(@JvmField val info: ConnectSiteInfoPayload) : OnChanged<SiteError>()
    data class OnWPComSiteFetched(
        @JvmField val checkedUrl: String? = null,
        @JvmField val site: SiteModel? = null
    ) : OnChanged<SiteError>()

    data class OnApplicationPasswordDeleted(val site: SiteModel) : OnChanged<OnApplicationPasswordDeleteError>() {
        constructor(site: SiteModel, error: BaseNetworkError): this(site) {
            this.error = OnApplicationPasswordDeleteError(error)
        }
    }

    /**
     * @param isNewlyIssued whether the site issued [credentials] in this call, as opposed to the
     * call returning credentials that were already stored.
     */
    data class OnApplicationPasswordCreated(
        val site: SiteModel,
        val credentials: ApplicationPasswordCredentials? = null,
        val isNewlyIssued: Boolean = false,
    ) : OnChanged<OnApplicationPasswordCreateError>() {
        constructor(site: SiteModel, error: BaseNetworkError, notSupported: Boolean): this(site) {
            this.error = OnApplicationPasswordCreateError(error, notSupported)
        }
    }

    class OnSiteLaunched() : OnChanged<LaunchSiteError>() {
        constructor(error: LaunchSiteError) : this() {
            this.error = error
        }
    }

    data class LaunchSiteError internal constructor(
        @JvmField val type: LaunchSiteErrorType?,
        @JvmField val message: String
    ) : OnChangedError

    enum class LaunchSiteErrorType {
        GENERIC_ERROR,
        ALREADY_LAUNCHED,
        UNAUTHORIZED
    }

    class OnApplicationPasswordDeleteError(error: BaseNetworkError) : OnChangedError {
        var errorCode: String? = null
        var message: String

        init {
            if (error is WPAPINetworkError) {
                errorCode = error.errorCode
            } else if (error is WPComGsonNetworkError) {
                errorCode = error.apiError
            }
            message = error.message
        }
    }

    class OnApplicationPasswordCreateError(
        error: BaseNetworkError,
        val notSupported: Boolean,
    ) : OnChangedError {
        var errorCode: String? = null
        var message: String

        init {
            if (error is WPAPINetworkError) {
                errorCode = error.errorCode
            } else if (error is WPComGsonNetworkError) {
                errorCode = error.apiError
            }
            message = error.message
        }
    }

    class PlansError
    @JvmOverloads constructor(
        @JvmField val type: PlansErrorType,
        @JvmField val message: String? = null
    ) : OnChangedError {
        constructor(type: String?, message: String?) : this(PlansErrorType.fromString(type), message)
    }

    class PrivateAtomicCookieError(@JvmField val type: AccessCookieErrorType, @JvmField val message: String) :
            OnChangedError

    class JetpackCapabilitiesError(@JvmField val type: JetpackCapabilitiesErrorType, @JvmField val message: String?) :
            OnChangedError

    class OnAutomatedTransferEligibilityChecked(
        @JvmField val site: SiteModel,
        @JvmField val isEligible: Boolean,
        @JvmField val eligibilityErrorCodes: List<String>
    ) : OnChanged<AutomatedTransferError>() {
        constructor(
            site: SiteModel,
            isEligible: Boolean,
            eligibilityErrorCodes: List<String>,
            error: AutomatedTransferError?
        ) : this(site, isEligible, eligibilityErrorCodes) {
            this.error = error
        }
    }

    class OnAutomatedTransferInitiated(
        @JvmField val site: SiteModel,
        @JvmField val pluginSlugToInstall: String
    ) : OnChanged<AutomatedTransferError>() {
        constructor(
            site: SiteModel,
            pluginSlugToInstall: String,
            error: AutomatedTransferError?
        ) : this(site, pluginSlugToInstall) {
            this.error = error
        }
    }

    class OnAutomatedTransferStatusChecked(
        @JvmField val site: SiteModel,
        @JvmField val isCompleted: Boolean = false,
        @JvmField val currentStep: Int = 0,
        @JvmField val totalSteps: Int = 0
    ) : OnChanged<AutomatedTransferError>() {
        constructor(site: SiteModel, error: AutomatedTransferError?) : this(site) {
            this.error = error
        }
    }

    class QuickStartCompletedResponsePayload(
        @JvmField val site: SiteModel,
        @JvmField val success: Boolean
    ) : OnChanged<QuickStartError>()

    class OnQuickStartCompleted internal constructor(
        @JvmField val site: SiteModel,
        @JvmField val success: Boolean
    ) : OnChanged<QuickStartError>()

    data class UpdateSitesResult(
        @JvmField val rowsAffected: Int = 0,
        @JvmField val updatedSites: List<SiteModel> = emptyList(),
        @JvmField val duplicateSiteFound: Boolean = false
    )

    enum class SiteErrorType {
        INVALID_SITE, UNKNOWN_SITE, DUPLICATE_SITE, INVALID_RESPONSE, UNAUTHORIZED, NOT_AUTHENTICATED, GENERIC_ERROR
    }

    enum class PostFormatsErrorType {
        INVALID_SITE, INVALID_RESPONSE, GENERIC_ERROR
    }

    enum class PlansErrorType {
        NOT_AVAILABLE, AUTHORIZATION_REQUIRED, UNAUTHORIZED, UNKNOWN_BLOG, GENERIC_ERROR;

        companion object {
            fun fromString(type: String?): PlansErrorType {
                if (!TextUtils.isEmpty(type)) {
                    for (v in values()) {
                        if (type.equals(v.name, ignoreCase = true)) {
                            return v
                        }
                    }
                }
                return GENERIC_ERROR
            }
        }
    }

    enum class AccessCookieErrorType {
        GENERIC_ERROR, INVALID_RESPONSE, SITE_MISSING_FROM_STORE, NON_PRIVATE_AT_SITE
    }

    enum class UserRolesErrorType {
        GENERIC_ERROR
    }

    enum class SiteEditorsErrorType {
        GENERIC_ERROR
    }

    enum class JetpackCapabilitiesErrorType {
        GENERIC_ERROR
    }

    enum class SelfHostedErrorType {
        NOT_SET,
        XML_RPC_SERVICES_DISABLED,
        UNABLE_TO_READ_SITE
    }

    enum class DeleteSiteErrorType {
        INVALID_SITE, UNAUTHORIZED, // user don't have permission to delete
        AUTHORIZATION_REQUIRED, // missing access token
        GENERIC_ERROR;

        companion object {
            @Suppress("ReturnCount")
            fun fromString(string: String): DeleteSiteErrorType {
                if (!TextUtils.isEmpty(string)) {
                    if (string == "unauthorized") {
                        return UNAUTHORIZED
                    } else if (string == "authorization_required") {
                        return AUTHORIZATION_REQUIRED
                    }
                }
                return GENERIC_ERROR
            }
        }
    }

    enum class ExportSiteErrorType {
        INVALID_SITE, GENERIC_ERROR
    }

    // Enums
    enum class NewSiteErrorType {
        SITE_NAME_REQUIRED,
        SITE_NAME_NOT_ALLOWED,
        SITE_NAME_MUST_BE_AT_LEAST_FOUR_CHARACTERS,
        SITE_NAME_MUST_BE_LESS_THAN_SIXTY_FOUR_CHARACTERS,
        SITE_NAME_CONTAINS_INVALID_CHARACTERS,
        SITE_NAME_CANT_BE_USED,
        SITE_NAME_ONLY_LOWERCASE_LETTERS_AND_NUMBERS,
        SITE_NAME_MUST_INCLUDE_LETTERS,
        SITE_NAME_EXISTS,
        SITE_NAME_RESERVED,
        SITE_NAME_RESERVED_BUT_MAY_BE_AVAILABLE,
        SITE_NAME_INVALID,
        SITE_TITLE_INVALID,
        GENERIC_ERROR;

        companion object {
            // SiteStore semantics prefers SITE over BLOG but errors reported from the API use BLOG
            // these are used to convert API errors to the appropriate enum value in fromString
            private const val BLOG = "BLOG"
            private const val SITE = "SITE"
            @JvmStatic fun fromString(string: String): NewSiteErrorType {
                if (!TextUtils.isEmpty(string)) {
                    val siteString = string.uppercase(Locale.US).replace(BLOG, SITE)
                    for (v in values()) {
                        if (siteString.equals(v.name, ignoreCase = true)) {
                            return v
                        }
                    }
                }
                return GENERIC_ERROR
            }
        }
    }

    enum class AutomatedTransferErrorType {
        AT_NOT_ELIGIBLE, // occurs if AT is initiated when the site is not eligible
        NOT_FOUND, // occurs if transfer status of a site with no active transfer is checked
        GENERIC_ERROR;

        companion object {
            fun fromString(type: String?): AutomatedTransferErrorType {
                if (!TextUtils.isEmpty(type)) {
                    for (v in values()) {
                        if (type.equals(v.name, ignoreCase = true)) {
                            return v
                        }
                    }
                }
                return GENERIC_ERROR
            }
        }
    }

    enum class QuickStartErrorType {
        GENERIC_ERROR
    }

    enum class SiteVisibility(private val mValue: Int) {
        PRIVATE(-1),
        BLOCK_SEARCH_ENGINE(0),
        PUBLIC(1),
        COMING_SOON(999);

        fun value(): Int {
            return mValue
        }
    }

    enum class CompleteQuickStartVariant(private val mString: String) {
        NEXT_STEPS("next-steps");

        override fun toString(): String {
            return mString
        }
    }

    enum class SiteFilter(private val mString: String) {
        ATOMIC("atomic"), JETPACK("jetpack"), WPCOM("wpcom");

        override fun toString(): String {
            return mString
        }
    }

    override fun onRegister() {
        AppLog.d(T.API, "SiteStore onRegister")
    }

    /**
     * Returns all sites in the store as a [SiteModel] list.
     */
    val sites: List<SiteModel>
        get() = siteSqlUtils.getSites()

    /**
     * Returns the number of sites of any kind in the store.
     */
    val sitesCount: Int
        get() = siteSqlUtils.getSites().count()

    /**
     * Checks whether the store contains any sites of any kind.
     */
    fun hasSite(): Boolean {
        return sitesCount != 0
    }

    /**
     * Obtains the site with the given (local) id and returns it as a [SiteModel].
     *
     * NOTE: This method needs to be open because it's mocked in android tests in the WPAndroid project.
     *       TODO: consider adding https://kotlinlang.org/docs/all-open-plugin.html
     */
    @Suppress("ForbiddenComment")
    open fun getSiteByLocalId(id: Int): SiteModel? {
        val result = siteSqlUtils.getSitesWithLocalId(id)
        return if (result.isNotEmpty()) {
            result[0]
        } else null
    }

    /**
     * Checks whether the store contains a site matching the given (local) id.
     */
    fun hasSiteWithLocalId(id: Int): Boolean {
        return siteSqlUtils.getSitesWithLocalId(id).isNotEmpty()
    }

    /**
     * Returns all .COM sites in the store.
     */
    val wPComSites: List<SiteModel>
        get() = siteSqlUtils.getWpComSites()

    /**
     * Returns sites accessed via WPCom REST API (WPCom sites or Jetpack sites connected via WPCom REST API).
     */
    val sitesAccessedViaWPComRest: List<SiteModel>
        get() = siteSqlUtils.sitesAccessedViaWPComRest.asModel

    /**
     * Returns the number of sites accessed via WPCom REST API (WPCom sites or Jetpack sites connected
     * via WPCom REST API).
     */
    val sitesAccessedViaWPComRestCount: Int
        get() = siteSqlUtils.sitesAccessedViaWPComRest.count().toInt()

    /**
     * Checks whether the store contains at least one site accessed via WPCom REST API (WPCom sites or Jetpack
     * sites connected via WPCom REST API).
     */
    fun hasSitesAccessedViaWPComRest(): Boolean {
        return sitesAccessedViaWPComRestCount != 0
    }

    /**
     * Returns the number of .COM sites in the store.
     */
    val wPComSitesCount: Int
        get() = siteSqlUtils.getWpComSites().size

    /**
     * Returns the number of .COM Atomic sites in the store.
     */
    val wPComAtomicSitesCount: Int
        get() = siteSqlUtils.getWpComAtomicSites().size

    /**
     * Returns sites with a name or url matching the search string.
     */
    fun getSitesByNameOrUrlMatching(searchString: String): List<SiteModel> {
        return siteSqlUtils.getSitesByNameOrUrlMatching(searchString)
    }

    /**
     * Returns sites accessed via WPCom REST API (WPCom sites or Jetpack sites connected via WPCom REST API) with a
     * name or url matching the search string.
     */
    fun getSitesAccessedViaWPComRestByNameOrUrlMatching(searchString: String): List<SiteModel> {
        return siteSqlUtils.getSitesAccessedViaWPComRestByNameOrUrlMatching(searchString)
    }

    /**
     * Checks whether the store contains at least one .COM site.
     */
    fun hasWPComSite(): Boolean {
        return wPComSitesCount != 0
    }

    /**
     * Checks whether the store contains at least one .COM Atomic site.
     */
    fun hasWPComAtomicSite(): Boolean {
        return wPComAtomicSitesCount != 0
    }

    /**
     * Returns sites accessed via XMLRPC (self-hosted sites or Jetpack sites accessed via XMLRPC).
     */
    val sitesAccessedViaXMLRPC: List<SiteModel>
        get() = siteSqlUtils.sitesAccessedViaXMLRPC

    /**
     * Returns the number of sites accessed via XMLRPC (self-hosted sites or Jetpack sites accessed via XMLRPC).
     */
    val sitesAccessedViaXMLRPCCount: Int
        get() = siteSqlUtils.sitesAccessedViaXMLRPC.count()

    /**
     * Checks whether the store contains at least one site accessed via XMLRPC (self-hosted sites or
     * Jetpack sites accessed via XMLRPC).
     */
    fun hasSiteAccessedViaXMLRPC(): Boolean {
        return sitesAccessedViaXMLRPCCount != 0
    }

    /**
     * Returns the number of sites accessed via WP REST API (self-hosted sites using Application Passwords).
     */
    val sitesAccessedViaWPAPICount: Int
        get() = siteSqlUtils.sitesAccessedViaWPAPI.count()

    /**
     * Checks whether the store contains at least one site accessed via WP REST API
     * (self-hosted sites using Application Passwords).
     */
    fun hasSiteAccessedViaWPAPI(): Boolean {
        return sitesAccessedViaWPAPICount != 0
    }

    /**
     * Given a (remote) site id, returns the corresponding (local) id.
     */
    fun getLocalIdForRemoteSiteId(siteId: Long): Int {
        return siteSqlUtils.getLocalIdForRemoteSiteId(siteId)
    }

    /**
     * Given a (remote) self-hosted site id and XML-RPC url, returns the corresponding (local) id.
     */
    fun getLocalIdForSelfHostedSiteIdAndXmlRpcUrl(selfHostedSiteId: Long, xmlRpcUrl: String?): Int {
        return siteSqlUtils.getLocalIdForSelfHostedSiteIdAndXmlRpcUrl(selfHostedSiteId, xmlRpcUrl)
    }

    /**
     * Given a (local) id, returns the (remote) site id. Searches first for .COM and Jetpack, then looks for self-hosted
     * sites.
     */
    fun getSiteIdForLocalId(id: Int): Long {
        return siteSqlUtils.getSiteIdForLocalId(id)
    }

    /**
     * Given a .COM site ID (either a .COM site id, or the .COM id of a Jetpack site), returns the site as a
     * [SiteModel].
     */
    fun getSiteBySiteId(siteId: Long): SiteModel? {
        if (siteId == 0L) {
            return null
        }
        val sites = siteSqlUtils.getSitesWithRemoteId(siteId)
        return if (sites.isEmpty()) {
            null
        } else {
            sites[0]
        }
    }

    /**
     * Gets the cached content of a page layout
     *
     * @param site the current site
     * @param slug the slug of the layout
     * @return the content or null if the content is not cached
     */
    fun getBlockLayoutContent(site: SiteModel, slug: String): String? {
        return siteSqlUtils.getBlockLayoutContent(site, slug)
    }

    /**
     * Gets the cached page layout
     *
     * @param site the current site
     * @param slug the slug of the layout
     * @return the layout or null if the layout is not cached
     */
    fun getBlockLayout(site: SiteModel, slug: String): GutenbergLayout? {
        return siteSqlUtils.getBlockLayout(site, slug)
    }

    fun getPostFormats(site: SiteModel?): List<PostFormatModel> {
        return siteSqlUtils.getPostFormats(site!!)
    }

    fun getUserRoles(site: SiteModel?): List<RoleModel> {
        return siteSqlUtils.getUserRoles(site!!)
    }

    suspend fun getJetpackCPConnectedSites(): List<JetpackCPConnectedSiteModel> {
        return jetpackCPConnectedSitesDao.getAll().map { it.toJetpackCPConnectedSite() }
    }

    suspend fun hasJetpackCPConnectedSites(): Boolean {
        return jetpackCPConnectedSitesDao.getCount() > 0
    }

    @Subscribe(threadMode = ASYNC)
    @Suppress("LongMethod", "ComplexMethod")
    override fun onAction(action: Action<*>) {
        val actionType = action.type as? SiteAction ?: return
        when (actionType) {
            FETCH_SITE -> coroutineEngine.launch(T.MAIN, this, "Fetch site") {
                emitChange(fetchSite(action.payload as SiteModel))
            }
            FETCH_SITES -> coroutineEngine.launch(T.MAIN, this, "Fetch sites") {
                emitChange(fetchSites(action.payload as FetchSitesPayload))
            }
            FETCH_SITES_XML_RPC_FROM_APPLICATION_PASSWORD ->
                coroutineEngine.launch(T.MAIN, this, "Fetch XMLRPC sites from Application Password") {
                    emitChange(fetchSitesXmlRpcFromApplicationPassword(
                        action.payload as RefreshSitesXMLRPCApplicationPasswordCredentialsPayload)
                    )
            }
            FETCH_SITE_WP_API -> coroutineEngine.launch(T.MAIN, this, "Fetch WPAPI Site") {
                emitChange(fetchWPAPISite(action.payload as FetchWPAPISitePayload))
            }
            FETCH_SITE_WP_API_FROM_APPLICATION_PASSWORD ->
                coroutineEngine.launch(
                    T.MAIN,
                    this,
                    "Fetch WPAPI Site from Application Password"
                ) {
                    emitChange(
                        fetchSiteWPAPIFromApplicationPassword(
                            action.payload
                                as RefreshSitesXMLRPCApplicationPasswordCredentialsPayload
                        )
                    )
                }
            UPDATE_SITE -> {
                emitChange(updateSite(action.payload as SiteModel))
            }
            UPDATE_APPLICATION_PASSWORD -> {
                emitChange(updateApplicationPassword(action.payload as SiteModel))
            }
            REMOVE_APPLICATION_PASSWORD -> {
                emitChange(removeApplicationPassword(action.payload as SiteModel))
            }
            UPDATE_SITES -> updateSites(action.payload as SitesModel)
            DELETE_SITE -> deleteSite(action.payload as SiteModel)
            DELETED_SITE -> handleDeletedSite(action.payload as DeleteSiteResponsePayload)
            EXPORT_SITE -> exportSite(action.payload as SiteModel)
            EXPORTED_SITE -> handleExportedSite(action.payload as ExportSiteResponsePayload)
            REMOVE_SITE -> removeSite(action.payload as SiteModel)
            REMOVE_ALL_SITES -> coroutineEngine.launch(T.MAIN, this, "Remove all sites") {
                removeAllSites()
            }
            REMOVE_WPCOM_AND_JETPACK_SITES -> coroutineEngine.launch(T.MAIN, this, "Remove WPCom and Jetpack sites") {
                removeWPComAndJetpackSites()
            }
            SHOW_SITES -> toggleSitesVisibility(action.payload as SitesModel, true)
            HIDE_SITES -> toggleSitesVisibility(action.payload as SitesModel, false)
            CREATE_NEW_SITE -> coroutineEngine.launch(T.MAIN, this, "Create a new site") {
                emitChange(createNewSite(action.payload as NewSitePayload))
            }
            FETCH_POST_FORMATS -> coroutineEngine.launch(T.MAIN, this, "Fetch post formats") {
                emitChange(fetchPostFormats(action.payload as SiteModel))
            }
            FETCH_SITE_EDITORS -> fetchSiteEditors(action.payload as SiteModel)
            FETCH_BLOCK_LAYOUTS -> fetchBlockLayouts(action.payload as FetchBlockLayoutsPayload)
            FETCHED_BLOCK_LAYOUTS -> handleFetchedBlockLayouts(action.payload as FetchedBlockLayoutsResponsePayload)
            DESIGNATE_MOBILE_EDITOR -> designateMobileEditor(action.payload as DesignateMobileEditorPayload)
            DESIGNATE_MOBILE_EDITOR_FOR_ALL_SITES -> designateMobileEditorForAllSites(
                    action.payload as DesignateMobileEditorForAllSitesPayload
            )
            FETCHED_SITE_EDITORS -> updateSiteEditors(action.payload as FetchedEditorsPayload)
            DESIGNATED_MOBILE_EDITOR_FOR_ALL_SITES -> handleDesignatedMobileEditorForAllSites(
                    action.payload as DesignateMobileEditorForAllSitesResponsePayload
            )
            FETCH_USER_ROLES -> fetchUserRoles(action.payload as SiteModel)
            FETCHED_USER_ROLES -> updateUserRoles(action.payload as FetchedUserRolesPayload)
            FETCH_CONNECT_SITE_INFO -> fetchConnectSiteInfo(action.payload as String)
            FETCHED_CONNECT_SITE_INFO -> handleFetchedConnectSiteInfo(action.payload as ConnectSiteInfoPayload)
            FETCH_WPCOM_SITE_BY_URL -> fetchWPComSiteByUrl(action.payload as String)
            FETCHED_WPCOM_SITE_BY_URL -> handleFetchedWPComSiteByUrl(action.payload as FetchWPComSiteResponsePayload)
            IS_WPCOM_URL -> checkUrlIsWPCom(action.payload as String)
            CHECKED_IS_WPCOM_URL -> handleCheckedIsWPComUrl(action.payload as IsWPComResponsePayload)
            FETCH_PLANS -> fetchPlans(action.payload as SiteModel)
            FETCHED_PLANS -> handleFetchedPlans(action.payload as FetchedPlansPayload)
            CHECK_AUTOMATED_TRANSFER_ELIGIBILITY -> checkAutomatedTransferEligibility(action.payload as SiteModel)
            INITIATE_AUTOMATED_TRANSFER -> initiateAutomatedTransfer(action.payload as InitiateAutomatedTransferPayload)
            CHECK_AUTOMATED_TRANSFER_STATUS -> checkAutomatedTransferStatus(action.payload as SiteModel)
            CHECKED_AUTOMATED_TRANSFER_ELIGIBILITY -> handleCheckedAutomatedTransferEligibility(
                    action.payload as AutomatedTransferEligibilityResponsePayload
            )
            INITIATED_AUTOMATED_TRANSFER -> handleInitiatedAutomatedTransfer(
                    action.payload as InitiateAutomatedTransferResponsePayload
            )
            CHECKED_AUTOMATED_TRANSFER_STATUS -> handleCheckedAutomatedTransferStatus(
                    action.payload as AutomatedTransferStatusResponsePayload
            )
            COMPLETE_QUICK_START -> completeQuickStart(action.payload as CompleteQuickStartPayload)
            COMPLETED_QUICK_START -> handleQuickStartCompleted(action.payload as QuickStartCompletedResponsePayload)
            FETCH_PRIVATE_ATOMIC_COOKIE -> fetchPrivateAtomicCookie(action.payload as FetchPrivateAtomicCookiePayload)
            FETCHED_PRIVATE_ATOMIC_COOKIE -> handleFetchedPrivateAtomicCookie(
                    action.payload as FetchedPrivateAtomicCookiePayload
            )
            FETCH_JETPACK_CAPABILITIES -> fetchJetpackCapabilities(action.payload as FetchJetpackCapabilitiesPayload)
            FETCHED_JETPACK_CAPABILITIES -> handleFetchedJetpackCapabilities(
                    action.payload as FetchedJetpackCapabilitiesPayload
            )
        }
    }

    suspend fun fetchSite(site: SiteModel): OnSiteChanged {
        return coroutineEngine.withDefaultContext(T.API, this, "Fetch site") {
            // Refresh from the stored row rather than the caller's copy. An in-memory SiteModel can
            // predate later writes -- carrying stale identity or connection state back would undo
            // them -- and its origin can predate an upgrade of the row (e.g. WPAPI -> WPCOM_REST by
            // /me/sites), which would re-fetch through the wrong client and downgrade the row again.
            val storedSite = getSiteByLocalId(site.id) ?: site
            // Below ORIGIN_WPCOM_REST, the transport is chosen by the credentials on the row rather than
            // by its origin, matching PostStore, MediaStore and TaxonomyStore. An application-password
            // self-hosted site is stored as ORIGIN_XMLRPC whenever the sign-in's wp.getUsersBlogs
            // succeeded -- the common case -- so routing on origin sent a site with working REST
            // credentials down wp.getOptions. The ORIGIN_WPAPI arm stays for rows added by the
            // non-application-password FETCH_SITE_WP_API path. See CMM-2935.
            val updatedSite = when {
                storedSite.origin == SiteModel.ORIGIN_WPCOM_REST -> siteRestClient.fetchSite(storedSite)
                storedSite.origin == SiteModel.ORIGIN_WPAPI ||
                        storedSite.isUsingSelfHostedRestApi -> fetchSelfHostedRestSite(storedSite)
                else -> siteXMLRPCClient.fetchSite(storedSite)
            }

            updateSite(updatedSite)
        }
    }

    /**
     * Refreshes a self-hosted site over its REST API, falling back to a `wp.getOptions` probe only for
     * the one thing REST can still fail to supply: the site's WordPress version.
     *
     * A version the app can't read fails every `VersionUtils.checkMinimalVersion` gate -- Plugins
     * (WP >= 5.5), the editor's `/wp-block-editor/v1/settings` fetch, gallery-block support detection,
     * and the media list's mime-type filters (WP >= 6.9) -- and nothing under `/wp/v2` carries it. From
     * WordPress 6.9 the REST fetch reads it by itself, through the Abilities API's `core/get-site-info`
     * (see [org.wordpress.android.fluxc.network.rest.wpapi.site.SiteOptionsRsFetcher]), so REST goes
     * first and the probe is left for the cores that still can't answer: anything older than 6.9, and a
     * 6.9 site whose signed-in user lacks the `manage_options` that ability requires. A site whose host
     * blocks `xmlrpc.php` has no probe to fall back on at all, and before 6.9 that left it with no
     * version for good: the case CMM-2940 is about.
     *
     * REST first costs a pre-6.9 site one extra round trip on the refresh that probes, which is the
     * trade for every 6.9 site never needing XML-RPC at all -- including the ones where it is blocked,
     * and the first refresh of a row that has recorded no version yet, which can't know which it is
     * facing until it has asked.
     *
     * The probe is bounded two ways, because it is keyed on what the row records rather than on having
     * been tried:
     *  - at most once per site per app session, so a host that answers `xmlrpc.php` with an error (a 429
     *    edge throttle, say) can't re-probe on every launch, site switch and settings save and put back
     *    the requests this routing removes. The next session tries again, in case the host recovered;
     *  - never once the row is at [HIGHEST_WP_VERSION_GATE], which has nothing left to tell us -- and
     *    which, being 6.9, is also exactly the point from which REST keeps the version current on its
     *    own. Below it the probe does repeat across sessions, deliberately: those cores can't be asked
     *    over REST, so a site that has since upgraded would otherwise keep failing the gates until it's
     *    signed in to again.
     *
     * Skipped for a row with no verified XML-RPC endpoint, so neither transport can pin a site to one
     * that doesn't work for it. Either fetch failing leaves the row untouched -- [SiteXMLRPCClient.fetchSite]
     * and [SiteWPAPIRestClient.fetchWPAPISite] both mutate it only on success -- and a failed REST fetch
     * is what's returned when both fail, REST being the transport this row is refreshed over.
     */
    private suspend fun fetchSelfHostedRestSite(site: SiteModel): SiteModel {
        // fetchWPAPISite refreshes `site` in place and hands back that same instance on success, so a
        // probe afterwards sees what REST just read, and adds to it rather than replacing it.
        val restSite = siteWPAPIRestClient.fetchWPAPISite(site)
        appLogWrapper.d(
            T.API,
            "$VERSION_LOG_TAG REST fetch of ${site.url}: " + when {
                restSite.isError -> "failed, stored version '${site.softwareVersion.orEmpty()}' kept"
                restSite.softwareVersion.isNullOrEmpty() -> "no version (pre-6.9, or not an administrator)"
                else -> "version '${restSite.softwareVersion}'"
            }
        )
        if (!restSite.isError && !restSite.needsVersionProbe()) return restSite
        if (site.xmlRpcUrl.isNullOrEmpty()) {
            appLogWrapper.d(T.API, "$VERSION_LOG_TAG no XML-RPC probe for ${site.url}: no verified endpoint")
            return restSite
        }
        if (!versionProbedSiteIds.add(site.id)) {
            appLogWrapper.d(T.API, "$VERSION_LOG_TAG no XML-RPC probe for ${site.url}: already tried this session")
            return restSite
        }
        val xmlRpcSite = siteXMLRPCClient.fetchSite(site)
        appLogWrapper.d(
            T.API,
            "$VERSION_LOG_TAG XML-RPC probe of ${site.url}: " +
                    if (xmlRpcSite.isError) "failed" else "version '${xmlRpcSite.softwareVersion.orEmpty()}'"
        )
        return if (xmlRpcSite.isError) restSite else xmlRpcSite
    }

    private fun SiteModel.needsVersionProbe() = softwareVersion.isNullOrEmpty() ||
            !VersionUtils.checkMinimalVersion(softwareVersion, HIGHEST_WP_VERSION_GATE)

    suspend fun fetchSites(payload: FetchSitesPayload): OnSiteChanged {
        return coroutineEngine.withDefaultContext(T.API, this, "Fetch sites") {
            val result = siteRestClient.fetchSites(payload.filters, payload.filterJetpackConnectedPackageSite)
            handleFetchedSitesWPComRest(result)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchSitesXmlRpcFromApplicationPassword(
        payload: RefreshSitesXMLRPCApplicationPasswordCredentialsPayload
    ): OnSiteChanged {
        return coroutineEngine.withDefaultContext(T.API, this, "Fetch sites") {
            try {
                val sites =
                    siteXMLRPCClient.fetchSitesFromApplicationPassword(
                        payload.url,
                        payload.apiRootUrl,
                        payload.username,
                        payload.password
                    )
                if (sites.isError) {
                    // payload.url is now an unverified guess at the conventional xmlrpc.php endpoint (no
                    // client-side discovery runs before this fetch), so don't persist it here. Fall back to
                    // WPAPI and leave xmlRpcUrl empty: the My Site card's rediscovery only runs while it's
                    // empty, and it verifies and persists a real endpoint (staying hidden on a transient 429,
                    // warning only on a definitive "XML-RPC disabled"). Persisting the guess would gate that
                    // self-heal off and could pin a wrong endpoint permanently.
                    AppLog.w(
                        T.API,
                        "XML-RPC fetch failed (${sites.error?.message}), falling back to WPAPI"
                    )
                    // Use apiRootUrl as the base URL for WPAPI discovery since payload.url is the xmlrpc.php
                    // endpoint.
                    fetchSiteWPAPIFromApplicationPassword(
                        payload.copy(
                            url = payload.apiRootUrl
                        )
                    )
                } else {
                    updateSites(sites)
                }
            } catch (e: Exception) {
                val errorMsg =
                    e.message ?: e.javaClass.simpleName
                AppLog.e(
                    T.API,
                    "Failed to fetch/store sites: $errorMsg",
                    e
                )
                OnSiteChanged(
                    SiteError(
                        SiteErrorType.GENERIC_ERROR,
                        errorMsg
                    )
                )
            }
        }
    }

    /**
     * The stored row a WPAPI fetch is refreshing, when there is one. Passed to the fetch as its
     * `previousSite` so the fields the fetch can't determine -- and the local id, which keeps
     * [SiteSqlUtils.insertOrUpdateSiteReturningId] matching the row once it stores a real blog id --
     * carry forward instead of resetting. The lookup tries both schemes because the stored URL
     * carries the scheme discovery resolved, not necessarily the one the caller supplied.
     */
    private fun storedWPAPISite(url: String?): SiteModel? {
        if (url.isNullOrEmpty()) return null
        val bareUrl = url.substringAfter("://")
        return siteSqlUtils.getWPAPISiteByUrl("https://$bareUrl")
            ?: siteSqlUtils.getWPAPISiteByUrl("http://$bareUrl")
    }

    suspend fun fetchWPAPISite(payload: FetchWPAPISitePayload): OnSiteChanged {
        return coroutineEngine.withDefaultContext(T.MAIN, this, "Fetch WPAPI Site") {
            updateSite(siteWPAPIRestClient.fetchWPAPISite(payload, storedWPAPISite(payload.url)))
        }
    }

    @Suppress("TooGenericExceptionCaught")
    internal suspend fun fetchSiteWPAPIFromApplicationPassword(
        payload: RefreshSitesXMLRPCApplicationPasswordCredentialsPayload,
    ): OnSiteChanged {
        return coroutineEngine.withDefaultContext(
            T.API,
            this,
            "Fetch WPAPI Site from Application Password"
        ) {
            try {
                val siteModel = siteWPAPIRestClient.fetchWPAPISite(
                    FetchWPAPISitePayload(
                        url = payload.url,
                        username = payload.username,
                        password = payload.password,
                        isApplicationPassword = true,
                    ),
                    previousSite = storedWPAPISite(payload.url)
                )
                if (!siteModel.isError) {
                    siteModel.wpApiRestUrl = payload.apiRootUrl
                }
                val result = updateSite(siteModel)
                // updateSite's full-row write skips WP_API_REST_URL and the credential columns, and this fresh
                // site has no local id (it's matched by URL), so persist them via the URL-keyed writers.
                if (!siteModel.isError) {
                    persistAppPasswordColumns(
                        siteModel,
                        { username, password ->
                            siteSqlUtils.updateApplicationPasswordCredentialsForWPAPISite(
                                siteModel.url, username, password
                            )
                        },
                        { siteSqlUtils.updateWpApiRestUrlForWPAPISite(siteModel.url, it) }
                    )
                }
                result
            } catch (e: Exception) {
                val errorMsg = e.message ?: e.javaClass.simpleName
                AppLog.e(
                    T.API,
                    "Failed to fetch/store site via WPAPI: $errorMsg",
                    e
                )
                OnSiteChanged(
                    SiteError(SiteErrorType.GENERIC_ERROR, errorMsg)
                )
            }
        }
    }

    @Suppress("ForbiddenComment", "SwallowedException", "NestedBlockDepth")
    private fun updateSite(siteModel: SiteModel): OnSiteChanged {
        return if (siteModel.isError) {
            // TODO: what kind of error could we get here?
            OnSiteChanged(SiteErrorUtils.genericToSiteError(siteModel.error))
        } else {
            try {
                // The REST API doesn't return editor prefs, so copy the current values from the DB to avoid
                // emitting an updated site without them. (Credentials and wpApiRestUrl are protected by the
                // mapper exclusion in SiteSqlUtils, so they don't need copying here.)
                val freshSiteFromDB = getSiteByLocalId(siteModel.id)
                if (freshSiteFromDB != null) {
                    siteModel.mobileEditor = freshSiteFromDB.mobileEditor
                    siteModel.webEditor = freshSiteFromDB.webEditor
                }
                yieldBlogIdIfOwnedElsewhere(siteModel)
                OnSiteChanged(siteSqlUtils.insertOrUpdateSite(siteModel))
            } catch (e: DuplicateSiteException) {
                OnSiteChanged(SiteError(DUPLICATE_SITE))
            }
        }
    }

    /**
     * An application-password site can discover the WordPress.com blog id of a site that another row --
     * typically a /me/sites copy of the same site -- already owns. Persisting it would either trip the
     * UNIQUE (SITE_ID, URL) constraint (discarding the whole update) or, when the URLs differ, make
     * [SiteSqlUtils.insertOrUpdateSiteReturningId]'s bare-SITE_ID match target the other row and
     * overwrite it. Leave the blog id with the row that already owns it.
     *
     * Keyed on the credentials rather than on the origin alone, for the same reason [fetchSite] is: an
     * application-password site is stored as `ORIGIN_XMLRPC` whenever its sign-in's `wp.getUsersBlogs`
     * succeeded, and it reaches the Jetpack connection lookup that discovers the blog id just the same.
     */
    private fun yieldBlogIdIfOwnedElsewhere(siteModel: SiteModel) {
        if (siteModel.siteId == 0L) return
        // A WP.com-owned row addresses every one of its calls with this blog id, so it must never yield
        // it -- and a Jetpack-connected row is not isWPCom(), so the credential check doesn't exclude
        // it. Same ordering PostStore and MediaStore apply, for the same reason (CMM-2114).
        if (siteModel.isUsingWpComRestApi ||
            (siteModel.origin != SiteModel.ORIGIN_WPAPI && !siteModel.isUsingSelfHostedRestApi)) {
            return
        }
        if (siteSqlUtils.getSitesWithRemoteId(siteModel.siteId).any { it.id != siteModel.id }) {
            siteModel.siteId = 0
        }
    }

    /**
     * Targeted persist for [SiteModel.xmlRpcUrl] — for callers (e.g. XML-RPC rediscovery) that heal/discover
     * only that one column and don't want to full-row write an in-memory model. The generic update path also
     * persists xmlRpcUrl (and preserves it on absence), so this is a convenience for the single-column heal,
     * not the sole writer.
     */
    suspend fun persistXmlRpcUrl(localId: Int, xmlRpcUrl: String): OnSiteChanged =
        coroutineEngine.withDefaultContext(T.API, this, "persistXmlRpcUrl") {
            OnSiteChanged(siteSqlUtils.updateXmlRpcUrl(localId, xmlRpcUrl))
        }

    /**
     * Persists the application-password columns that the generic full-row write excludes — the encrypted
     * credentials and, when present, [SiteModel.wpApiRestUrl] — via the supplied targeted writers, returning the
     * number of rows written. The three post-write handlers (UPDATE_APPLICATION_PASSWORD, the WPAPI app-password
     * fetch, and app-password XML-RPC login in createOrUpdateSites) differ only in targeting the row by local id
     * or by URL, so each passes its matching writer pair.
     *
     * The credential check gates the whole write — a model carrying no credentials has nothing to persist here,
     * and a /me/sites sync is exactly that. The column is separately protected by the isNotEmpty() check below:
     * that, not the credential gate, is what stops a model with credentials but no discovered root from blanking
     * a value discovery already found.
     */
    private fun persistAppPasswordColumns(
        site: SiteModel,
        persistCredentials: (username: String, password: String) -> Int,
        persistWpApiRestUrl: (wpApiRestUrl: String) -> Int
    ): Int {
        val username = site.apiRestUsernamePlain
        val password = site.apiRestPasswordPlain
        if (username.isNullOrEmpty() || password.isNullOrEmpty()) return 0
        var rowsAffected = persistCredentials(username, password)
        site.wpApiRestUrl?.takeIf { it.isNotEmpty() }?.let {
            rowsAffected += persistWpApiRestUrl(it)
        }
        return rowsAffected
    }

    @Suppress("SwallowedException", "TooGenericExceptionCaught")
    private fun updateApplicationPassword(siteModel: SiteModel): OnSiteChanged {
        return try {
            val siteFromDB = getSiteByLocalId(siteModel.id)
            if (siteFromDB == null) {
                // New site: the full insert persists everything, incl. credentials via encrypt-on-insert.
                OnSiteChanged(siteSqlUtils.insertOrUpdateSite(siteModel))
            } else {
                // Existing site: credentials + WP_API_REST_URL are excluded from the full-row write, so
                // persist them on the existing row via their targeted writers (nothing else changed).
                OnSiteChanged(
                    persistAppPasswordColumns(
                        siteModel,
                        { username, password ->
                            siteSqlUtils.updateApplicationPasswordCredentials(siteFromDB.id, username, password)
                        },
                        { siteSqlUtils.updateWpApiRestUrl(siteFromDB.id, it) }
                    )
                )
            }
        } catch (e: DuplicateSiteException) {
            OnSiteChanged(SiteError(DUPLICATE_SITE))
        } catch (e: Exception) {
            val errorMsg = e.message ?: e.javaClass.simpleName
            AppLog.e(
                T.DB,
                "Failed to update application password: $errorMsg",
                e
            )
            OnSiteChanged(SiteError(SiteErrorType.GENERIC_ERROR, errorMsg))
        }
    }

    @Suppress("SwallowedException")
    private fun removeApplicationPassword(siteModel: SiteModel): OnSiteChanged {
        return try {
            val siteFromDB = getSiteByLocalId(siteModel.id)
            // If the site doesn't exist notify anyways
            if (siteFromDB == null) {
                OnSiteChanged(SiteError(SiteErrorType.INVALID_SITE))
            } else {
                // Credentials + WP_API_REST_URL are excluded from the full-row write, so clear them on the
                // existing row via their targeted writers now that the application password is gone.
                val rowsAffected = siteSqlUtils.clearApplicationPasswordCredentials(siteFromDB.id) +
                        siteSqlUtils.clearWpApiRestUrl(siteFromDB.id)
                OnSiteChanged(rowsAffected)
            }
        } catch (e: DuplicateSiteException) {
            OnSiteChanged(SiteError(DUPLICATE_SITE))
        }
    }

    @Suppress("ForbiddenComment")
    private fun updateSites(sitesModel: SitesModel): OnSiteChanged {
        val event = if (sitesModel.isError) {
            // TODO: what kind of error could we get here?
            OnSiteChanged(SiteErrorUtils.genericToSiteError(sitesModel.error))
        } else {
            val res = createOrUpdateSites(sitesModel)
            if (res.duplicateSiteFound) {
                OnSiteChanged(res.rowsAffected, SiteError(DUPLICATE_SITE))
            } else {
                OnSiteChanged(res.rowsAffected)
            }
        }
        return event
    }

    @Suppress("ForbiddenComment")
    private suspend fun handleFetchedSitesWPComRest(fetchedSites: SitesModel): OnSiteChanged {
        return if (fetchedSites.isError) {
            // TODO: what kind of error could we get here?
            OnSiteChanged(SiteErrorUtils.genericToSiteError(fetchedSites.error))
        } else {
            val res = createOrUpdateSites(fetchedSites)
            val result = if (res.duplicateSiteFound) {
                OnSiteChanged(res.rowsAffected, SiteError(DUPLICATE_SITE))
            } else {
                OnSiteChanged(res.rowsAffected, res.updatedSites)
            }
            siteSqlUtils.removeWPComRestSitesAbsentFromList(postSqlUtils, fetchedSites.sites)

            createOrUpdateJetpackCPConnectedSites(fetchedSites, res.updatedSites)

            result
        }
    }

    @Suppress("SwallowedException", "NestedBlockDepth")
    private fun createOrUpdateSites(sites: SitesModel): UpdateSitesResult {
        var rowsAffected = 0
        var duplicateSiteFound = false
        val updatedSites = mutableListOf<SiteModel>()
        for (site in sites.sites) {
            try {
                // The REST API doesn't return editor prefs, so copy the current values from the DB to avoid
                // emitting an updated site without them. (Credentials and wpApiRestUrl are protected by the
                // mapper exclusion in SiteSqlUtils, so they don't need copying here.)
                val siteFromDB = getSiteBySiteId(site.siteId)
                if (siteFromDB != null) {
                    site.mobileEditor = siteFromDB.mobileEditor
                    site.webEditor = siteFromDB.webEditor
                }
                val localId = siteSqlUtils.insertOrUpdateSiteReturningId(site)
                if (localId != 0) {
                    rowsAffected++
                    updatedSites.add(site)
                }
                // Credentials + wpApiRestUrl are excluded from the full-row write, so when this site carries
                // app-password creds (XML-RPC app-password login), persist them on the row that was just
                // written (localId) via the targeted writers.
                if (localId != 0) {
                    persistAppPasswordColumns(
                        site,
                        { username, password ->
                            siteSqlUtils.updateApplicationPasswordCredentials(localId, username, password)
                        },
                        { siteSqlUtils.updateWpApiRestUrl(localId, it) }
                    )
                }
            } catch (caughtException: DuplicateSiteException) {
                duplicateSiteFound = true
            }
        }
        return UpdateSitesResult(rowsAffected, updatedSites, duplicateSiteFound)
    }

    // Insert Jetpack CP connected sites, with updated local id info if they are also in the fetched sites list
    private suspend fun createOrUpdateJetpackCPConnectedSites(fetchedSites: SitesModel, updatedSites: List<SiteModel>) {
        if (fetchedSites.jetpackCPSites.isNotEmpty()) {
            for (i in fetchedSites.jetpackCPSites.indices) {
                val site = fetchedSites.jetpackCPSites[i]
                val siteInList = updatedSites.find { it.siteId == site.siteId }
                siteInList?.let { fetchedSites.jetpackCPSites[i] = it }
            }

            // clear all Jetpack CP connected sites and insert the new ones (to remove old stale sites)
            jetpackCPConnectedSitesDao.deleteAll()
            jetpackCPConnectedSitesDao.insert(
                fetchedSites.jetpackCPSites.mapNotNull(JetpackCPConnectedSiteEntity::from)
            )
        }
    }

    private fun deleteSite(site: SiteModel) {
        // Not available for Jetpack sites
        if (!site.isWPCom) {
            val event = OnSiteDeleted(DeleteSiteError(INVALID_SITE))
            emitChange(event)
            return
        }
        siteRestClient.deleteSite(site)
    }

    private fun handleDeletedSite(payload: DeleteSiteResponsePayload) {
        val event = OnSiteDeleted(payload.error)
        if (!payload.isError) {
            siteSqlUtils.deleteSite(payload.site)
        }
        emitChange(event)
    }

    private fun exportSite(site: SiteModel) {
        // Not available for Jetpack sites
        if (!site.isWPCom) {
            emitChange(OnSiteExported(ExportSiteError(ExportSiteErrorType.INVALID_SITE)))
            return
        }
        siteRestClient.exportSite(site)
    }

    @Suppress("ForbiddenComment")
    private fun handleExportedSite(payload: ExportSiteResponsePayload) {
        val event = if (payload.isError) {
            // TODO: what kind of error could we get here?
            OnSiteExported(ExportSiteError(GENERIC_ERROR))
        } else {
            OnSiteExported()
        }
        emitChange(event)
    }

    private fun removeSite(site: SiteModel) {
        val rowsAffected = siteSqlUtils.deleteSite(site)
        emitChange(OnSiteRemoved(rowsAffected))
    }

    private suspend fun removeAllSites() {
        val rowsAffected = siteSqlUtils.deleteAllSites()
        val event = OnAllSitesRemoved(rowsAffected)

        // also drop everything from the Jetpack CP connected sites table, no change needs to be emitted for this
        jetpackCPConnectedSitesDao.deleteAll()

        emitChange(event)
    }

    private suspend fun removeWPComAndJetpackSites() {
        // Logging out of WP.com. Drop all WP.com sites, and all Jetpack sites that were fetched over the WP.com
        // REST API only (they don't have a .org site id)
        val wpcomAndJetpackSites = siteSqlUtils.sitesAccessedViaWPComRest.asModel
        val rowsAffected = removeSites(wpcomAndJetpackSites)

        // also drop everything from the Jetpack CP connected sites table, no change needs to be emitted for this
        jetpackCPConnectedSitesDao.deleteAll()

        emitChange(OnSiteRemoved(rowsAffected))
    }

    private fun toggleSitesVisibility(sites: SitesModel, visible: Boolean): Int {
        var rowsAffected = 0
        for (site in sites.sites) {
            rowsAffected += siteSqlUtils.setSiteVisibility(site, visible)
        }
        return rowsAffected
    }

    @VisibleForTesting
    suspend fun createNewSite(payload: NewSitePayload): OnNewSiteCreated {
        val result = siteRestClient.newSite(
                payload.siteName,
                payload.siteTitle,
                payload.language,
                payload.timeZoneId,
                payload.visibility,
                payload.segmentId,
                payload.siteDesign,
                payload.findAvailableUrl,
                payload.dryRun,
                payload.siteCreationFlow
        )
        return handleCreateNewSiteCompleted(
                payload = result
        )
    }

    private fun handleCreateNewSiteCompleted(payload: NewSiteResponsePayload): OnNewSiteCreated {
        return OnNewSiteCreated(payload.dryRun, payload.siteUrl, payload.newSiteRemoteId, payload.error)
    }

    suspend fun fetchPostFormats(site: SiteModel): OnPostFormatsChanged {
        val payload = when {
            site.isUsingWpComRestApi -> siteRestClient.fetchPostFormats(site)
            site.origin == SiteModel.ORIGIN_WPAPI -> siteRsApiRestClient.fetchPostFormats(site)
            else -> siteXMLRPCClient.fetchPostFormats(site)
        }
        val event = OnPostFormatsChanged(payload.site)
        if (payload.isError) {
            event.error = payload.error
        } else {
            siteSqlUtils.insertOrReplacePostFormats(payload.site, payload.postFormats)
        }
        return event
    }

    private fun fetchSiteEditors(site: SiteModel) {
        if (site.isUsingWpComRestApi) {
            siteRestClient.fetchSiteEditors(site)
        }
    }

    private fun fetchBlockLayouts(payload: FetchBlockLayoutsPayload) {
        if (payload.preferCache == true && cachedLayoutsRetrieved(payload.site)) return
        if (payload.site.isUsingWpComRestApi) {
            siteRestClient
                    .fetchWpComBlockLayouts(
                            payload.site, payload.supportedBlocks,
                            payload.previewWidth, payload.previewHeight, payload.scale, payload.isBeta
                    )
        } else {
            siteRestClient.fetchSelfHostedBlockLayouts(
                    payload.site, payload.supportedBlocks,
                    payload.previewWidth, payload.previewHeight, payload.scale, payload.isBeta
            )
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun designateMobileEditor(payload: DesignateMobileEditorPayload) {
        // wpcom sites sync the new value with the backend
        if (payload.site.isUsingWpComRestApi) {
            siteRestClient.designateMobileEditor(payload.site, payload.editor)
        }

        // Update the editor pref on the DB, and emit the change immediately
        val site = payload.site
        site.mobileEditor = payload.editor
        val event = try {
            OnSiteEditorsChanged(site, siteSqlUtils.insertOrUpdateSite(site))
        } catch (e: Exception) {
            OnSiteEditorsChanged(site, SiteEditorsError(SiteEditorsErrorType.GENERIC_ERROR))
        }
        emitChange(event)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun designateMobileEditorForAllSites(payload: DesignateMobileEditorForAllSitesPayload) {
        var rowsAffected = 0
        var wpcomPostRequestRequired = false
        var error: SiteEditorsError? = null
        for (site in sites) {
            site.mobileEditor = payload.editor
            if (!wpcomPostRequestRequired && site.isUsingWpComRestApi) {
                wpcomPostRequestRequired = true
            }
            try {
                rowsAffected += siteSqlUtils.insertOrUpdateSite(site)
            } catch (e: Exception) {
                error = SiteEditorsError(SiteEditorsErrorType.GENERIC_ERROR)
            }
        }
        val isNetworkResponse = if (wpcomPostRequestRequired) {
            siteRestClient.designateMobileEditorForAllSites(payload.editor, payload.setOnlyIfEmpty)
            false
        } else {
            true
        }

        emitChange(OnAllSitesMobileEditorChanged(rowsAffected, isNetworkResponse, error))
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun updateSiteEditors(payload: FetchedEditorsPayload) {
        val site = payload.site
        val event = if (payload.isError) {
            OnSiteEditorsChanged(site, payload.error ?: SiteEditorsError(SiteEditorsErrorType.GENERIC_ERROR))
        } else {
            site.mobileEditor = payload.mobileEditor
            site.webEditor = payload.webEditor
            try {
                OnSiteEditorsChanged(site, siteSqlUtils.insertOrUpdateSite(site))
            } catch (e: Exception) {
                OnSiteEditorsChanged(site, SiteEditorsError(SiteEditorsErrorType.GENERIC_ERROR))
            }
        }
        emitChange(event)
    }

    private fun handleDesignatedMobileEditorForAllSites(payload: DesignateMobileEditorForAllSitesResponsePayload) {
        val event = if (payload.isError) {
            OnAllSitesMobileEditorChanged(siteEditorsError = payload.error)
        } else {
            onAllSitesMobileEditorChanged(payload)
        }
        emitChange(event)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun onAllSitesMobileEditorChanged(
        payload: DesignateMobileEditorForAllSitesResponsePayload
    ): OnAllSitesMobileEditorChanged {
        var rowsAffected = 0
        var error: SiteEditorsError? = null
        // Loop over the returned sites and make sure we've the fresh values for editor prop stored locally
        for ((key, value) in payload.editors ?: mapOf()) {
            val currentModel = getSiteBySiteId(key.toLong())
            if (currentModel == null) {
                // this could happen when a site was added to the current account with another app, or on the web
                AppLog.e(
                    T.API,
                    "handleDesignatedMobileEditorForAllSites - The backend returned info for the " +
                        "following siteID $key but there is no site with that remote ID in SiteStore."
                )
                continue
            }
            if (currentModel.mobileEditor == null || currentModel.mobileEditor != value) {
                // the current editor is either null or != from the value on the server. Update it
                currentModel.mobileEditor = value
                try {
                    rowsAffected += siteSqlUtils.insertOrUpdateSite(currentModel)
                } catch (e: Exception) {
                    error = SiteEditorsError(SiteEditorsErrorType.GENERIC_ERROR)
                }
            }
        }
        return OnAllSitesMobileEditorChanged(rowsAffected, true, error)
    }

    private fun fetchUserRoles(site: SiteModel) {
        if (site.isUsingWpComRestApi) {
            siteRestClient.fetchUserRoles(site)
        }
    }

    private fun updateUserRoles(payload: FetchedUserRolesPayload) {
        val event = OnUserRolesChanged(payload.site)
        if (payload.isError) {
            event.error = payload.error
        } else {
            siteSqlUtils.insertOrReplaceUserRoles(payload.site, payload.roles)
        }
        emitChange(event)
    }

    private fun removeSites(sites: List<SiteModel>): Int {
        var rowsAffected = 0
        for (site in sites) {
            rowsAffected += siteSqlUtils.deleteSite(site)
        }
        return rowsAffected
    }

    private fun fetchConnectSiteInfo(payload: String) {
        siteRestClient.fetchConnectSiteInfo(payload)
    }

    private fun handleFetchedConnectSiteInfo(payload: ConnectSiteInfoPayload) {
        val event = OnConnectSiteInfoChecked(payload)
        event.error = payload.error
        emitChange(event)
    }

    private fun fetchWPComSiteByUrl(payload: String) {
        siteRestClient.fetchWPComSiteByUrl(payload)
    }

    private fun handleFetchedWPComSiteByUrl(payload: FetchWPComSiteResponsePayload) {
        val event = OnWPComSiteFetched(payload.checkedUrl, payload.site)
        event.error = payload.error
        emitChange(event)
    }

    private fun checkUrlIsWPCom(payload: String) {
        siteRestClient.checkUrlIsWPCom(payload)
    }

    private fun handleCheckedIsWPComUrl(payload: IsWPComResponsePayload) {
        val error = if (payload.isError) {
            // Return invalid site for all errors (this endpoint seems a bit drunk).
            // Client likely needs to know if there was an error or not.
            SiteError(SiteErrorType.INVALID_SITE)
        } else {
            null
        }
        emitChange(OnURLChecked(payload.url ?: "", payload.isWPCom, error))
    }

    private fun fetchPrivateAtomicCookie(payload: FetchPrivateAtomicCookiePayload) {
        val site = getSiteBySiteId(payload.siteId)
        if (site == null) {
            val cookieError = PrivateAtomicCookieError(
                    SITE_MISSING_FROM_STORE,
                    "Requested site is missing from the store."
            )
            emitChange(OnPrivateAtomicCookieFetched(null, false, cookieError))
            return
        }
        if (!site.isPrivateWPComAtomic) {
            val cookieError = PrivateAtomicCookieError(
                    NON_PRIVATE_AT_SITE,
                    "Cookie can only be requested for private atomic site."
            )
            emitChange(OnPrivateAtomicCookieFetched(site, false, cookieError))
            return
        }
        siteRestClient.fetchAccessCookie(site)
    }

    private fun handleFetchedPrivateAtomicCookie(payload: FetchedPrivateAtomicCookiePayload) {
        if (payload.cookie == null || payload.cookie.cookies.isEmpty()) {
            emitChange(
                    OnPrivateAtomicCookieFetched(
                            payload.site, false,
                            PrivateAtomicCookieError(
                                    INVALID_RESPONSE,
                                    "Cookie is missing from response."
                            )
                    )
            )
            privateAtomicCookie.set(null)
            return
        }
        privateAtomicCookie.set(payload.cookie.cookies[0])
        emitChange(OnPrivateAtomicCookieFetched(payload.site, true, payload.error))
    }

    private fun fetchJetpackCapabilities(payload: FetchJetpackCapabilitiesPayload) {
        siteRestClient.fetchJetpackCapabilities(payload.remoteSiteId)
    }

    private fun handleFetchedJetpackCapabilities(payload: FetchedJetpackCapabilitiesPayload) {
        emitChange(OnJetpackCapabilitiesFetched(payload.remoteSiteId, payload.capabilities, payload.error))
    }

    private fun fetchPlans(siteModel: SiteModel) {
        if (siteModel.isUsingWpComRestApi) {
            siteRestClient.fetchPlans(siteModel)
        } else {
            val plansError = PlansError(NOT_AVAILABLE)
            handleFetchedPlans(FetchedPlansPayload(siteModel, plansError))
        }
    }

    private fun handleFetchedPlans(payload: FetchedPlansPayload) {
        emitChange(OnPlansFetched(payload.site, payload.plans, payload.error))
    }

    private fun handleFetchedBlockLayouts(payload: FetchedBlockLayoutsResponsePayload) {
        if (payload.isError) {
            // Return cached layouts on error
            if (!cachedLayoutsRetrieved(payload.site)) {
                emitChange(OnBlockLayoutsFetched(payload.layouts, payload.categories, payload.error))
            }
        } else {
            siteSqlUtils.insertOrReplaceBlockLayouts(payload.site, payload.categories!!, payload.layouts!!)
            emitChange(OnBlockLayoutsFetched(payload.layouts, payload.categories, payload.error))
        }
    }

    /**
     * Emits a new [OnBlockLayoutsFetched] event with cached layouts for a given site
     *
     * @param site the site for which the cached layouts should be retrieved
     * @return true if cached layouts were retrieved successfully
     */
    private fun cachedLayoutsRetrieved(site: SiteModel): Boolean {
        val layouts = siteSqlUtils.getBlockLayouts(site)
        val categories = siteSqlUtils.getBlockLayoutCategories(site)
        if (layouts.isNotEmpty() && categories.isNotEmpty()) {
            emitChange(OnBlockLayoutsFetched(layouts, categories, null))
            return true
        }
        return false
    }

    // Automated Transfers
    private fun checkAutomatedTransferEligibility(site: SiteModel) {
        siteRestClient.checkAutomatedTransferEligibility(site)
    }

    private fun handleCheckedAutomatedTransferEligibility(payload: AutomatedTransferEligibilityResponsePayload) {
        emitChange(
                OnAutomatedTransferEligibilityChecked(
                        payload.site, payload.isEligible, payload.errorCodes,
                        payload.error
                )
        )
    }

    private fun initiateAutomatedTransfer(payload: InitiateAutomatedTransferPayload) {
        siteRestClient.initiateAutomatedTransfer(payload.site, payload.pluginSlugToInstall)
    }

    private fun handleInitiatedAutomatedTransfer(payload: InitiateAutomatedTransferResponsePayload) {
        emitChange(OnAutomatedTransferInitiated(payload.site, payload.pluginSlugToInstall, payload.error))
    }

    private fun checkAutomatedTransferStatus(site: SiteModel) {
        siteRestClient.checkAutomatedTransferStatus(site)
    }

    private fun handleCheckedAutomatedTransferStatus(payload: AutomatedTransferStatusResponsePayload) {
        val event: OnAutomatedTransferStatusChecked = if (!payload.isError) {
            // We can't rely on the currentStep and totalSteps as it may not be equal when the transfer is complete
            val isTransferCompleted = payload.status.equals("complete", ignoreCase = true)
            OnAutomatedTransferStatusChecked(
                    payload.site, isTransferCompleted, payload.currentStep,
                    payload.totalSteps
            )
        } else {
            OnAutomatedTransferStatusChecked(payload.site, payload.error)
        }
        emitChange(event)
    }

    private fun completeQuickStart(payload: CompleteQuickStartPayload) {
        siteRestClient.completeQuickStart(payload.site, payload.variant)
    }

    private fun handleQuickStartCompleted(payload: QuickStartCompletedResponsePayload) {
        val event = OnQuickStartCompleted(payload.site, payload.success)
        event.error = payload.error
        emitChange(event)
    }

    suspend fun fetchJetpackSocial(siteModel: SiteModel): FetchedJetpackSocialResult =
        coroutineEngine.withDefaultContext(T.API, this, "Fetch Jetpack Social") {
            when (val response = siteRestClient.fetchJetpackSocial(siteModel.siteId)) {
                is Success -> {
                    val entity = jetpackSocialMapper.mapEntity(response.data, siteModel.id)
                    jetpackSocialDao.insert(entity)
                    val domain = jetpackSocialMapper.mapDomain(entity)
                    FetchedJetpackSocialResult.Success(domain)
                }
                is Error -> {
                    val error = SiteError(SiteErrorType.GENERIC_ERROR, response.error.message)
                    FetchedJetpackSocialResult.Error(error)
                }
            }
        }

    suspend fun deleteApplicationPassword(site: SiteModel): OnApplicationPasswordDeleted =
        coroutineEngine.withDefaultContext(T.API, this, "Delete Application Password") {
            when (val result = applicationPasswordsManagerProvider.get().deleteApplicationCredentials(site)) {
                is ApplicationPasswordDeletionResult.Success -> OnApplicationPasswordDeleted(site)
                is ApplicationPasswordDeletionResult.Failure -> OnApplicationPasswordDeleted(site, result.error)
            }
        }

    /**
     * Deletes the password [uuid] from the site without authenticating with that password. Use it
     * for a password the site's server does not accept; [deleteApplicationPassword] authenticates
     * with the stored password when there is one. Also clears the stored credentials.
     */
    suspend fun revokeApplicationPassword(site: SiteModel, uuid: String): OnApplicationPasswordDeleted =
        coroutineEngine.withDefaultContext(T.API, this, "Revoke Application Password") {
            val result = applicationPasswordsManagerProvider.get().revokeApplicationPassword(site, uuid)
            deleteStoredApplicationPasswordCredentials(site)
            when (result) {
                is ApplicationPasswordDeletionResult.Success -> OnApplicationPasswordDeleted(site)
                is ApplicationPasswordDeletionResult.Failure -> OnApplicationPasswordDeleted(site, result.error)
            }
        }

    suspend fun createApplicationPassword(site: SiteModel): OnApplicationPasswordCreated =
        coroutineEngine.withDefaultContext(T.API, this, "Create Application Password") {
            if (!applicationPasswordsConfigurationProvider.get().isEnabled) {
                return@withDefaultContext OnApplicationPasswordCreated(
                    site,
                    BaseNetworkError(
                        GenericErrorType.UNKNOWN,
                        "Application Passwords feature is not configured for this app"
                    ),
                    notSupported = true,
                )
            }
            when (val result = applicationPasswordsManagerProvider.get().getApplicationCredentials(site)) {
                is ApplicationPasswordCreationResult.Created -> {
                    persistApplicationPasswordCredentials(site, result.credentials)
                    OnApplicationPasswordCreated(site, result.credentials, isNewlyIssued = true)
                }
                is ApplicationPasswordCreationResult.Existing -> {
                    if (site.apiRestUsernamePlain.isNullOrEmpty() || site.apiRestPasswordPlain.isNullOrEmpty()) {
                        persistApplicationPasswordCredentials(site, result.credentials)
                    }
                    OnApplicationPasswordCreated(site, result.credentials)
                }
                is ApplicationPasswordCreationResult.NotSupported ->
                    OnApplicationPasswordCreated(site, result.originalError, notSupported = true)
                is ApplicationPasswordCreationResult.Failure ->
                    OnApplicationPasswordCreated(site, result.error, notSupported = false)
            }
        }

    /**
     * Clears stored application-password credentials so the next call to
     * [createApplicationPassword] mints a fresh one. Use this when a validation call against the
     * stored credentials has failed (e.g. 401, password revoked server-side).
     *
     * Both storage locations are cleared:
     * - The encrypted SharedPreferences cache (`ApplicationPasswordsStore`), so
     *   [ApplicationPasswordsManager] doesn't short-circuit the next mint by returning
     *   `Existing` with the revoked password.
     * - The SiteModel's credential columns (`apiRest*`), so subsequent reads — validation
     *   loops, XML-RPC rediscovery, etc. — don't see the stale credentials.
     *
     * `wpApiRestUrl` is intentionally preserved. Unlike [removeApplicationPassword] (full sign-out),
     * the discovered REST URL is reusable across credential rotations; clearing it would force a
     * re-discovery on every refresh after a revoke.
     */
    fun deleteStoredApplicationPasswordCredentials(site: SiteModel) {
        applicationPasswordsManagerProvider.get().deleteLocalApplicationPassword(site)
        emitChange(clearApplicationPasswordColumns(site))
    }

    @Suppress("SwallowedException")
    private fun clearApplicationPasswordColumns(siteModel: SiteModel): OnSiteChanged {
        return try {
            val siteFromDB = getSiteByLocalId(siteModel.id)
                ?: return OnSiteChanged(SiteError(SiteErrorType.INVALID_SITE))
            // Credentials are excluded from the full-row write, so clear them on the existing row via the
            // targeted writer. wpApiRestUrl is intentionally preserved here — credential rotation reuses it.
            OnSiteChanged(siteSqlUtils.clearApplicationPasswordCredentials(siteFromDB.id))
        } catch (e: DuplicateSiteException) {
            OnSiteChanged(SiteError(DUPLICATE_SITE))
        }
    }

    private fun persistApplicationPasswordCredentials(
        site: SiteModel,
        credentials: ApplicationPasswordCredentials,
    ) {
        // Despite the "Plain" suffix, these fields are transient in-memory only — they have no
        // `@Column` annotation. `SiteSqlUtils.insertOrUpdateSite` runs them through
        // `encryptAPIRestCredentials` (AES/GCM/NoPadding, key in AndroidKeyStore) and persists
        // ciphertext + IV into the *Encrypted columns. We clear the encrypted columns here so
        // re-mints re-encrypt from the fresh plain values — `encryptAPIRestCredentials`
        // short-circuits if the encrypted columns are already populated and would otherwise leave
        // the stale ciphertext in place.
        site.apply {
            apiRestUsernamePlain = credentials.userName
            apiRestPasswordPlain = credentials.password
            apiRestUsernameEncrypted = ""
            apiRestPasswordEncrypted = ""
            apiRestUsernameIV = ""
            apiRestPasswordIV = ""
        }
        emitChange(updateApplicationPassword(site))
    }

    suspend fun launchSite(site: SiteModel): OnSiteLaunched {
        return coroutineEngine.withDefaultContext(T.API, this, "Launch site") {
            when (val response =
                siteRestClient.launchSite(site)) {
                is Success -> OnSiteLaunched()
                is Error -> {
                    val errorType = when (response.error.apiError) {
                        "unauthorized" -> LaunchSiteErrorType.UNAUTHORIZED
                        "already-launched" -> ALREADY_LAUNCHED
                        else -> LaunchSiteErrorType.GENERIC_ERROR
                    }
                    val error = LaunchSiteError(errorType, response.error.message)
                    OnSiteLaunched(error)
                }
            }
        }
    }
}
