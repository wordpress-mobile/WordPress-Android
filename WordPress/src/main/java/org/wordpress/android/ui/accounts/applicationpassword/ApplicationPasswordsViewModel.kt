package org.wordpress.android.ui.accounts.applicationpassword

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.modules.UI_THREAD
import org.wordpress.android.ui.dataview.DataViewDropdownItem
import org.wordpress.android.ui.dataview.DataViewFieldType
import org.wordpress.android.ui.dataview.DataViewItem
import org.wordpress.android.ui.dataview.DataViewItemField
import org.wordpress.android.ui.dataview.DataViewViewModel
import org.wordpress.android.ui.mysite.SelectedSiteRepository
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.NetworkUtilsWrapper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpComApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.ApplicationPasswordWithViewContext
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.WpApiParamOrder
import javax.inject.Inject
import javax.inject.Named

@HiltViewModel
class ApplicationPasswordsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val wpApiClientProvider: WpApiClientProvider,
    private val appLogWrapper: AppLogWrapper,
    private val selectedSiteRepository: SelectedSiteRepository,
    private val siteStore: SiteStore,
    private val savedStateHandle: SavedStateHandle,
    @Named(UI_THREAD) mainDispatcher: CoroutineDispatcher,
    sharedPrefs: SharedPreferences,
    networkUtilsWrapper: NetworkUtilsWrapper,
    @Named(IO_THREAD) ioDispatcher: CoroutineDispatcher,
    wpComApiClient: WpComApiClient,
) : DataViewViewModel(
    mainDispatcher = mainDispatcher,
    appLogWrapper = appLogWrapper,
    sharedPrefs = sharedPrefs,
    networkUtilsWrapper = networkUtilsWrapper,
    selectedSiteRepository = selectedSiteRepository,
    ioDispatcher = ioDispatcher,
    wpComApiClient = wpComApiClient
) {
    init {
        initialize()
    }

    override fun getSupportedSorts(): List<DataViewDropdownItem> = listOf(
        DataViewDropdownItem(id = SORT_BY_NAME_ID, titleRes = R.string.application_password_name_sort),
        DataViewDropdownItem(id = SORT_BY_CREATED_ID, titleRes = R.string.application_password_created_sort),
        DataViewDropdownItem(id = SORT_BY_LAST_USED_ID, titleRes = R.string.application_password_last_used_sort)
    )

    override suspend fun performNetworkRequest(
        page: Int,
        searchQuery: String,
        filter: DataViewDropdownItem?,
        sortOrder: WpApiParamOrder,
        sortBy: DataViewDropdownItem?,
    ): List<DataViewItem> = withContext(ioDispatcher) {
        val site = targetSite()

        if (site == null) {
            val error = "No selected site to get Application Passwords"
            appLogWrapper.e(AppLog.T.API, error)
            onError(error)
            return@withContext emptyList()
        }

        val allApplicationPasswords = getApplicationPasswordsList(site)

        // Filter by search query
        val filteredPasswords = if (searchQuery.isBlank()) {
            allApplicationPasswords
        } else {
            allApplicationPasswords.filter { applicationPassword ->
                applicationPassword.name.contains(searchQuery, ignoreCase = true)
            }
        }

        // Sort the results
        val sortedPasswords = when (sortBy?.id) {
            SORT_BY_NAME_ID -> { // Sort by name
                if (sortOrder == WpApiParamOrder.ASC) {
                    filteredPasswords.sortedBy { it.name }
                } else {
                    filteredPasswords.sortedByDescending { it.name }
                }
            }
            SORT_BY_CREATED_ID -> { // Sort by created date
                if (sortOrder == WpApiParamOrder.ASC) {
                    filteredPasswords.sortedBy { it.created }
                } else {
                    filteredPasswords.sortedByDescending { it.created }
                }
            }
            SORT_BY_LAST_USED_ID -> { // Sort by last used
                if (sortOrder == WpApiParamOrder.ASC) {
                    filteredPasswords.sortedBy { it.lastUsed }
                } else {
                    filteredPasswords.sortedByDescending { it.lastUsed }
                }
            }
            else -> filteredPasswords
        }

        // Convert to DataViewItems and return
        sortedPasswords.map { password ->
            convertToDataViewItem(password)
        }
    }

    fun getApplicationPassword(uuid: String): ApplicationPasswordWithViewContext? {
        val item = uiState.value.items.firstOrNull {
            (it.data as? ApplicationPasswordWithViewContext)?.uuid?.uuid == uuid
        }
        return item?.data as? ApplicationPasswordWithViewContext
    }

    private fun convertToDataViewItem(applicationPassword: ApplicationPasswordWithViewContext): DataViewItem {
        return DataViewItem(
            id = applicationPassword.uuid.uuid.hashCode().toLong(),
            image = null, // No image for application passwords
            title = applicationPassword.name,
            fields = listOf(
                DataViewItemField(
                    value = context.resources.getString(R.string.application_password_last_used_label),
                    valueType = DataViewFieldType.TEXT,
                ),
                DataViewItemField(
                    value = formatLastUsed(applicationPassword.lastUsed),
                    valueType = DataViewFieldType.DATE,
                ),
                DataViewItemField(
                    value = context.resources.getString(R.string.application_password_created_label),
                    valueType = DataViewFieldType.TEXT,
                ),
                DataViewItemField(
                    value = formatDate(applicationPassword.created),
                    valueType = DataViewFieldType.DATE,
                ),
            ),
            skipEndPositioning = true,
            data = applicationPassword // Store the original object for click handling
        )
    }

    private fun formatLastUsed(lastUsed: Date?): String = if (lastUsed == null) {
        context.resources.getString(R.string.application_password_never_used)
    } else {
        formatDate(lastUsed)
    }

    /**
     * Formats a date to "yyyy/MM/dd" for display, rendered in UTC. The API reports these
     * timestamps without an offset, so formatting in UTC keeps the displayed day equal to the one
     * the server reported instead of shifting it by the device's timezone offset.
     */
    private fun formatDate(date: Date): String =
        SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(date)

    /**
     * The site whose passwords this screen lists. Callers pass the site's local id, which is what
     * keeps the list on the site the caller meant even if the selected site has moved on since.
     * Resolved once: the extra cannot change for this ViewModel's lifetime, and re-reading the site
     * decrypts its stored credentials again. A caller that passes no id falls back to the selected
     * site, as this screen always did.
     */
    private val siteFromExtra: SiteModel? by lazy {
        savedStateHandle.get<Int>(WordPress.LOCAL_SITE_ID)?.let { siteStore.getSiteByLocalId(it) }
    }

    private fun targetSite(): SiteModel? = siteFromExtra ?: selectedSiteRepository.getSelectedSite()

    private suspend fun getApplicationPasswordsList(site: SiteModel): List<ApplicationPasswordWithViewContext> {
        // Always use the direct-host Basic-auth client. `getWpApiClient` routes WPCom-flagged
        // sites (including Atomic) through the WP.com REST proxy, which doesn't expose the
        // `application-passwords` routes — every call 404s with `rest_no_route`. Talking to the
        // site directly with the stored application password sidesteps that limitation.
        // Requires the SiteModel to have credentials already (e.g. via the My Site auto-mint
        // flow); otherwise the call will 401.
        val wpApiClient = wpApiClientProvider.getApplicationPasswordClient(site)

        val currentUserId = getCurrentUserId(wpApiClient)
        return if (currentUserId == null) {
            emptyList()
        } else {
            getAllApplicationPasswords(currentUserId, wpApiClient)
        }
    }

    private suspend fun getCurrentUserId(wpApiClient: WpApiClient): Long? {
        val userIdResponse = wpApiClient.request { requestBuilder ->
            requestBuilder.users().retrieveMeWithViewContext()
        }
        return when (userIdResponse) {
            is WpRequestResult.Success -> {
                userIdResponse.response.data.id
            }

            is WpRequestResult.WpError -> {
                val error = "Error getting current user Id: WpError - ${userIdResponse.errorMessage}"
                appLogWrapper.e(AppLog.T.API, "$error (response: ${userIdResponse.response})")
                onError(error)
                null
            }

            is WpRequestResult.UnknownError -> {
                val error = "Error getting current user Id: UnknownError - " +
                    "statusCode=${userIdResponse.statusCode}, response=${userIdResponse.response}"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                null
            }

            is WpRequestResult.ResponseParsingError<*> -> {
                val error = "Error getting current user Id: ResponseParsingError - $userIdResponse"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                null
            }

            is WpRequestResult.RequestExecutionFailed -> {
                val isTimeout = userIdResponse.reason is RequestExecutionErrorReason.HttpTimeoutError
                val error = if (isTimeout) {
                    "Error getting current user Id: Request timed out"
                } else {
                    "Error getting current user Id: RequestExecutionFailed - " +
                        "reason=${userIdResponse.reason}, statusCode=${userIdResponse.statusCode}"
                }
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                null
            }

            else -> {
                val error = "Error getting current user Id: ${userIdResponse::class.simpleName} - $userIdResponse"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                null
            }
        }
    }

    private suspend fun getAllApplicationPasswords(
        userId: Long,
        wpApiClient: WpApiClient
    ): List<ApplicationPasswordWithViewContext> {
        val currentApplicationPasswordResponse = wpApiClient.request { requestBuilder ->
            requestBuilder.applicationPasswords().listWithViewContext(userId)
        }

        return when (currentApplicationPasswordResponse) {
            is WpRequestResult.Success -> {
                currentApplicationPasswordResponse.response.data
            }

            is WpRequestResult.WpError -> {
                val error = "Error getting Application Password list: WpError - " +
                    currentApplicationPasswordResponse.errorMessage
                appLogWrapper.e(
                    AppLog.T.API,
                    "$error (response: ${currentApplicationPasswordResponse.response})"
                )
                onError(error)
                emptyList()
            }

            is WpRequestResult.UnknownError -> {
                val error = "Error getting Application Password list: UnknownError - " +
                    "statusCode=${currentApplicationPasswordResponse.statusCode}, " +
                    "response=${currentApplicationPasswordResponse.response}"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                emptyList()
            }

            is WpRequestResult.ResponseParsingError<*> -> {
                val error = "Error getting Application Password list: ResponseParsingError - " +
                    "$currentApplicationPasswordResponse"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                emptyList()
            }

            is WpRequestResult.RequestExecutionFailed -> {
                val isTimeout =
                    currentApplicationPasswordResponse.reason is RequestExecutionErrorReason.HttpTimeoutError
                val error = if (isTimeout) {
                    "Error getting Application Password list: Request timed out"
                } else {
                    "Error getting Application Password list: RequestExecutionFailed - " +
                        "reason=${currentApplicationPasswordResponse.reason}, " +
                        "statusCode=${currentApplicationPasswordResponse.statusCode}"
                }
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                emptyList()
            }

            else -> {
                val error = "Error getting Application Password list: " +
                    "${currentApplicationPasswordResponse::class.simpleName} - " +
                    "$currentApplicationPasswordResponse"
                appLogWrapper.e(AppLog.T.API, error)
                onError(error)
                emptyList()
            }
        }
    }

    companion object {
        private const val SORT_BY_NAME_ID = 1L
        private const val SORT_BY_CREATED_ID = 2L
        private const val SORT_BY_LAST_USED_ID = 3L
    }
}
