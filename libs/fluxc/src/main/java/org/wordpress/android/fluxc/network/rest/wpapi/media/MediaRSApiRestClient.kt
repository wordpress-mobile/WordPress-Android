package org.wordpress.android.fluxc.network.rest.wpapi.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.MediaActionBuilder
import org.wordpress.android.fluxc.generated.UploadActionBuilder
import org.wordpress.android.fluxc.model.MediaModel
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.module.FLUXC_SCOPE
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.store.MediaStore.FetchMediaListResponsePayload
import org.wordpress.android.fluxc.store.MediaStore.MediaError
import org.wordpress.android.fluxc.store.MediaStore.MediaErrorType
import org.wordpress.android.fluxc.store.MediaStore.MediaPayload
import org.wordpress.android.fluxc.store.MediaStore.ProgressPayload
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.fluxc.utils.MediaUtils
import org.wordpress.android.fluxc.utils.MimeType
import org.wordpress.android.util.AppLog
import rs.wordpress.api.kotlin.WpRequestExecutor
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.MediaCreateParams
import uniffi.wp_api.MediaDetailsPayload
import uniffi.wp_api.MediaListParams
import uniffi.wp_api.MediaTypeParam
import uniffi.wp_api.MediaUpdateParams
import uniffi.wp_api.MediaWithEditContext
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.WpDateString
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

private const val PATH_SEPARATOR = "/"
private const val SUFFIX_SEPARATOR = "?"

/**
 * MediaRSApiRestClient provides an interface for calling media endpoints using the WordPress Rust library
 */
@Singleton
class MediaRSApiRestClient @Inject constructor(
    @Named(FLUXC_SCOPE) private val scope: CoroutineScope,
    private val dispatcher: Dispatcher,
    private val appLogWrapper: AppLogWrapper,
    private val wpApiClientProvider: WpApiClientProvider,
    private val fileCheckWrapper: FileCheckWrapper,
) {
    // Class to hold both the coroutine job and the OkHttp call
    private class UploadHandle(var job: Job, var call: WpRequestExecutor.CancellableUpload? = null)

    // Map to store upload handles keyed by media ID for cancellation
    private val uploadHandles = ConcurrentHashMap<Int, UploadHandle>()

    fun fetchMediaList(
        site: SiteModel,
        number: Int,
        offset: Int,
        mimeType: MimeType.Type?,
        mimeTypeFilter: List<String>,
        searchTerm: String? = null
    ) {
        scope.launch {
            val client = wpApiClientProvider.getWpApiClient(site)
            // A type group goes in media_type, since mime_type silently ignores anything but an exact type
            val (exactTypes, groups) = mimeTypeFilter.partition { it.contains('/') }

            val mediaResponse = client.request { requestBuilder ->
                requestBuilder.media().listWithEditContext(
                    MediaListParams(
                        perPage = number.toUInt(),
                        offset = offset.toUInt(),
                        mediaType = groups.takeIf { it.isNotEmpty() }
                            ?.let { MediaTypeParam.Custom(it.joinToString(",")) },
                        mimeType = exactTypes.takeIf { it.isNotEmpty() }?.joinToString(","),
                        search = searchTerm
                    )
                )
            }

            // An error must not look like an empty first page, which would prune the local library
            val payload = if (mediaResponse is WpRequestResult.Success) {
                appLogWrapper.d(AppLog.T.MEDIA, "Fetched media list: ${mediaResponse.response.data.size}")
                val mediaModelList = mediaResponse.response.data.toMediaModelList(site.id)
                FetchMediaListResponsePayload(
                    site, mediaModelList, offset > 0, mediaModelList.size == number, mimeType
                )
            } else {
                appLogWrapper.e(AppLog.T.MEDIA, "Fetch media list failed: $mediaResponse")
                FetchMediaListResponsePayload(site, parseMediaError(mediaResponse), mimeType)
            }
            dispatcher.dispatch(MediaActionBuilder.newFetchedMediaListAction(payload))
        }
    }

    fun fetchMedia(site: SiteModel, media: MediaModel?) {
        if (media == null) {
            val error = MediaError(MediaErrorType.NULL_MEDIA_ARG)
            error.logMessage = "Requested media is null"
            notifyMediaFetched(site, null, error)
            return
        }

        scope.launch {
            val client = wpApiClientProvider.getWpApiClient(site)

            val mediaResponse = client.request { requestBuilder ->
                requestBuilder.media().retrieveWithEditContext(media.mediaId)
            }


            when (mediaResponse) {
                is WpRequestResult.Success -> {
                    appLogWrapper.d(AppLog.T.MEDIA, "Fetched media with ID: " + media.mediaId)

                    val responseMedia: MediaModel = mediaResponse.response.data.toMediaModel(site.id).apply {
                        localSiteId = site.id
                    }
                    notifyMediaFetched(site, responseMedia, null)
                }

                else -> {
                    val mediaError = parseMediaError(mediaResponse)
                    appLogWrapper.e(AppLog.T.MEDIA, "Fetch media failed: ${mediaError.message}")
                    notifyMediaFetched(site, media, mediaError)
                }
            }
        }
    }

    @Suppress("UseCheckOrError") // Allow to throw IllegalStateException
    private fun parseMediaError(mediaResponse: WpRequestResult<*>): MediaError {
        return when (mediaResponse) {
            is WpRequestResult.Success -> {
                throw IllegalStateException("Success media response should not be parsed as an error")
            }
            is WpRequestResult.MediaFileNotFound<*> -> {
                appLogWrapper.e(AppLog.T.MEDIA, "Media file not found: $mediaResponse")
                MediaError(MediaErrorType.NOT_FOUND).apply {
                    message = "Media file not found"
                }
            }

            // The file was readable when the multipart body was built, but could not be opened or
            // read once the upload started — deleted mid-upload, or a storage read failure.
            is WpRequestResult.MediaFileUnreadable<*> -> {
                appLogWrapper.e(AppLog.T.MEDIA, "Media file unreadable: $mediaResponse")
                MediaError(MediaErrorType.GENERIC_ERROR).apply {
                    message = "Media file could not be read"
                }
            }

            is WpRequestResult.ResponseParsingError<*> -> {
                appLogWrapper.e(AppLog.T.MEDIA, "Response parsing error: $mediaResponse")
                MediaError(MediaErrorType.PARSE_ERROR).apply {
                    message = "Failed to parse response"
                }
            }

            is WpRequestResult.SiteUrlParsingError<*> -> {
                appLogWrapper.e(AppLog.T.MEDIA, "Site URL parsing error: $mediaResponse")
                MediaError(MediaErrorType.MALFORMED_MEDIA_ARG).apply {
                    message = "Invalid site URL"
                }
            }

            is WpRequestResult.InvalidHttpStatusCode<*> -> parseInvalidHttpStatusCode(mediaResponse)
            is WpRequestResult.WpError<*> -> parseWpError(mediaResponse)
            is WpRequestResult.RequestExecutionFailed<*> -> parseRequestExecutionFailed(mediaResponse)
            is WpRequestResult.UnknownError<*> -> parseUnknownError(mediaResponse)
        }
    }

    private fun parseInvalidHttpStatusCode(mediaResponse: WpRequestResult.InvalidHttpStatusCode<*>): MediaError {
        val status = mediaResponse.statusCode.toInt()
        appLogWrapper.e(
            AppLog.T.MEDIA,
            "Media request failed with HTTP $status " +
                    "(${mediaResponse.requestMethod} ${mediaResponse.requestUrl})"
        )
        return buildMediaError(
            type = MediaErrorType.fromHttpStatusCode(status),
            statusCode = status,
            message = "Media request failed with HTTP status $status",
            logMessage = "InvalidHttpStatusCode: status=$status, " +
                    "method=${mediaResponse.requestMethod}, url=${mediaResponse.requestUrl}"
        )
    }

    private fun parseWpError(mediaResponse: WpRequestResult.WpError<*>): MediaError {
        val status = mediaResponse.statusCode.toInt()
        appLogWrapper.e(
            AppLog.T.MEDIA,
            "Media request returned WpError ${mediaResponse.errorCode} " +
                    "(HTTP $status): ${mediaResponse.errorMessage}"
        )
        return buildMediaError(
            type = MediaErrorType.fromHttpStatusCode(status),
            statusCode = status,
            message = mediaResponse.errorMessage,
            logMessage = "WpError: code=${mediaResponse.errorCode}, status=$status, " +
                    "method=${mediaResponse.requestMethod}, url=${mediaResponse.requestUrl}, " +
                    "message=${mediaResponse.errorMessage}"
        )
    }

    private fun parseRequestExecutionFailed(mediaResponse: WpRequestResult.RequestExecutionFailed<*>): MediaError {
        val status = mediaResponse.statusCode?.toInt()
        appLogWrapper.e(
            AppLog.T.MEDIA,
            "Media request execution failed: ${mediaResponse.reason} (HTTP $status)"
        )
        return buildMediaError(
            type = mediaErrorTypeFromExecutionReason(mediaResponse.reason),
            statusCode = status,
            message = "Media request could not be completed",
            logMessage = "RequestExecutionFailed: reason=${mediaResponse.reason}, status=$status, " +
                    "method=${mediaResponse.requestMethod}, url=${mediaResponse.requestUrl}"
        )
    }

    private fun parseUnknownError(mediaResponse: WpRequestResult.UnknownError<*>): MediaError {
        val status = mediaResponse.statusCode.toInt()
        appLogWrapper.e(
            AppLog.T.MEDIA,
            "Media request returned unknown error (HTTP $status): ${mediaResponse.response}"
        )
        return buildMediaError(
            type = MediaErrorType.fromHttpStatusCode(status),
            statusCode = status,
            message = "Media request failed with HTTP status $status",
            logMessage = "UnknownError: status=$status, method=${mediaResponse.requestMethod}, " +
                    "url=${mediaResponse.requestUrl}, response=${mediaResponse.response}"
        )
    }

    private fun buildMediaError(
        type: MediaErrorType,
        statusCode: Int?,
        message: String?,
        logMessage: String
    ): MediaError = MediaError(type).apply {
        statusCode?.let { this.statusCode = it }
        this.message = message
        this.logMessage = logMessage
    }

    /**
     * Maps a transport-level failure reason (no HTTP response, or a connection/auth problem) to a
     * more specific [MediaErrorType]. Intentionally exhaustive (no `else`) so that any new
     * [RequestExecutionErrorReason] added upstream is surfaced as a compile error here rather than
     * silently degrading to [MediaErrorType.GENERIC_ERROR].
     */
    private fun mediaErrorTypeFromExecutionReason(reason: RequestExecutionErrorReason): MediaErrorType =
        when (reason) {
            is RequestExecutionErrorReason.HttpTimeoutError -> MediaErrorType.TIMEOUT
            // A DNS failure for a site the app already uses is almost always the network dropping, often while
            // Android still reports it as connected, so it's treated as a connection error that can be retried.
            // The OkHttp media clients map UnknownHostException the same way (MediaError.fromIOException).
            is RequestExecutionErrorReason.DeviceIsOfflineError,
            is RequestExecutionErrorReason.ConnectionError,
            is RequestExecutionErrorReason.NonExistentSiteError -> MediaErrorType.CONNECTION_ERROR
            // A Cloudflare edge failure still carries the HTTP status the request came back with
            // (413 for a too-large upload, 5xx for an origin problem, and so on), so map on that
            // rather than on the Cloudflare-specific kind.
            is RequestExecutionErrorReason.CloudflareError ->
                MediaErrorType.fromHttpStatusCode(reason.statusCode.toInt())
            // Keep this aligned with MediaErrorType.fromHttpStatusCode: a 403 (forbidden) maps to
            // NOT_AUTHENTICATED, while a 401 (auth required/rejected/misconfigured) maps to
            // AUTHORIZATION_REQUIRED.
            is RequestExecutionErrorReason.HttpForbiddenError -> MediaErrorType.NOT_AUTHENTICATED
            is RequestExecutionErrorReason.HttpAuthenticationRequiredError,
            is RequestExecutionErrorReason.HttpAuthenticationRejectedError,
            is RequestExecutionErrorReason.MisconfiguredHttpAuthenticationError ->
                MediaErrorType.AUTHORIZATION_REQUIRED
            // A certificate problem won't clear on its own, so it isn't a (retryable) connection error. The OkHttp
            // media clients treat handshake and peer-verification failures the same way.
            is RequestExecutionErrorReason.InvalidSslError,
            is RequestExecutionErrorReason.MisconfiguredRateLimitError,
            is RequestExecutionErrorReason.CancellationError,
            is RequestExecutionErrorReason.HttpError,
            is RequestExecutionErrorReason.GenericError -> MediaErrorType.GENERIC_ERROR
        }

    private fun notifyMediaFetched(
        site: SiteModel,
        media: MediaModel?,
        error: MediaError?
    ) {
        val payload = MediaPayload(site, media, error)
        dispatcher.dispatch(MediaActionBuilder.newFetchedMediaAction(payload))
    }

    fun deleteMedia(site: SiteModel, media: MediaModel?) {
        if (media == null) {
            val error = MediaError(MediaErrorType.NULL_MEDIA_ARG)
            error.logMessage =  "Media to delete is null"
            notifyMediaDeleted(site, null, error)
            return
        }

        scope.launch {
            val client = wpApiClientProvider.getWpApiClient(site)

            val mediaResponse = client.request { requestBuilder ->
                requestBuilder.media().delete(media.mediaId)
            }

            when (mediaResponse) {
                is WpRequestResult.Success -> {
                    appLogWrapper.d(AppLog.T.MEDIA, "Deleted media with ID: " + media.mediaId)

                    val responseMedia: MediaModel = mediaResponse.response.data.previous.toMediaModel(site.id).apply {
                        localSiteId = site.id
                    }
                    notifyMediaDeleted(site, responseMedia, null)
                }

                else -> {
                    val mediaError = parseMediaError(mediaResponse)
                    appLogWrapper.e(AppLog.T.MEDIA, "Delete media failed: ${mediaError.message}")
                    notifyMediaDeleted(site, media, mediaError)
                }
            }
        }
    }

    private fun notifyMediaDeleted(
        site: SiteModel,
        media: MediaModel?,
        error: MediaError?
    ) {
        val payload = MediaPayload(site, media, error)
        dispatcher.dispatch(MediaActionBuilder.newDeletedMediaAction(payload))
    }

    @Suppress("LongMethod")
    fun uploadMedia(site: SiteModel, media: MediaModel?) {
        if (media == null || media.id == 0) {
            // we can't have a MediaModel without an ID - otherwise we can't keep track of them.
            val error = MediaError(MediaErrorType.INVALID_ID)
            if (media == null) {
                error.logMessage = "Media object is null on upload"
            } else {
                error.logMessage = "Media ID is 0 on upload"
            }
            notifyMediaUploaded(media, error)
            return
        }

        val filePath = media.filePath
        if (filePath == null || !fileCheckWrapper.canReadFile(filePath)) {
            val error = MediaError(MediaErrorType.FS_READ_PERMISSION_DENIED)
            error.logMessage = "Can't read file on upload"
            notifyMediaUploaded(media, error)
            return
        }

        // Create the handle first, before the coroutine starts
        val handle = UploadHandle(Job())
        uploadHandles[media.id] = handle

        val job = scope.launch {
            val uploadListener = getUploadListener(media, handle)
            val client = wpApiClientProvider.getWpApiClient(
                site = site,
                uploadListener = uploadListener
            )

            val mediaResponse = client.request { requestBuilder ->
                requestBuilder.media().create(
                    params = MediaCreateParams(
                        title = media.title,
                        filePath = filePath,
                    ),
                )
            }

            when (mediaResponse) {
                is WpRequestResult.Success -> {
                    appLogWrapper.d(AppLog.T.MEDIA, "Uploaded media with ID: " + media.id)

                    val responseMedia: MediaModel = mediaResponse.response.data.toMediaModel(site.id).apply {
                        id = media.id // be sure we are using the same local id when getting the remote response
                        localSiteId = site.id
                        localPostId = media.localPostId
                        markedLocallyAsFeatured = media.markedLocallyAsFeatured
                    }
                    notifyMediaUploaded(
                        media = responseMedia,
                        error = null
                    )
                }

                else -> {
                    val mediaError = parseMediaError(mediaResponse)
                    appLogWrapper.e(AppLog.T.MEDIA, "Upload media failed: ${mediaError.message}")
                    notifyMediaUploaded(
                        media = media,
                        error = mediaError
                    )
                }
            }

            // Clean up the handle from the map after completion
            uploadHandles.remove(media.id)
        }

        // Update the handle with the actual job
        handle.job = job
    }

    private fun getUploadListener(
        media: MediaModel,
        handle: UploadHandle
    ) = object : WpRequestExecutor.UploadListener {
        override fun onProgressUpdate(uploadedBytes: Long, totalBytes: Long) {
            notifyMediaUploading(media, uploadedBytes / totalBytes.toFloat())
        }

        override fun onUploadStarted(cancellableUpload: WpRequestExecutor.CancellableUpload) {
            handle.call = cancellableUpload
        }
    }

    private fun notifyMediaUploaded(media: MediaModel?, error: MediaError?) {
        media?.setUploadState(if (error == null) MediaUploadState.UPLOADED else MediaUploadState.FAILED)
        val payload = ProgressPayload(media, 1f, error == null, error)
        dispatcher.dispatch(UploadActionBuilder.newUploadedMediaAction(payload))
    }

    private fun notifyMediaUploading(media: MediaModel, progress: Float) {
        media.setUploadState(if (progress < 1f) { MediaUploadState.UPLOADING } else { MediaUploadState.UPLOADED })
        val payload = ProgressPayload(media, progress, false, false)
        dispatcher.dispatch(UploadActionBuilder.newUploadedMediaAction(payload))
    }

    fun cancelUpload(media: MediaModel?) {
        if (media == null) {
            appLogWrapper.e(AppLog.T.MEDIA, "Error: no media passed to cancel upload")
            return
        }

        appLogWrapper.d(AppLog.T.MEDIA, "Attempting to cancel media upload with local ID: ${media.id}")


        val handle = uploadHandles[media.id]
        if (handle != null) {
            appLogWrapper.d(AppLog.T.MEDIA, "Cancelling upload for media with local ID: ${media.id}")

            handle.job.cancel()
            handle.call?.cancel()
            uploadHandles.remove(media.id)

            appLogWrapper.d(AppLog.T.MEDIA, "Successfully cancelled media upload with local ID: ${media.id}")
        } else {
            appLogWrapper.w(AppLog.T.MEDIA, "No active upload found for media with local ID: ${media.id}")
        }
        // Notify media cancelled in both cases since the caller could be expecting it
        notifyMediaUploadCanceled(media)
    }

    private fun notifyMediaUploadCanceled(media: MediaModel) {
        val payload = ProgressPayload(media, 0f, false, true)
        dispatcher.dispatch(MediaActionBuilder.newCanceledMediaUploadAction(payload))
    }

    fun pushMedia(site: SiteModel, media: MediaModel?) {
        if (media == null) {
            // caller may be expecting a notification
            val error = MediaError(MediaErrorType.NULL_MEDIA_ARG)
            error.logMessage = "Pushed media is null"
            notifyMediaPushed(site, null, error)
            return
        }

        scope.launch {
            val client = wpApiClientProvider.getWpApiClient(site)

            val mediaResponse = client.request { requestBuilder ->
                requestBuilder.media().update(media.mediaId, media.getMediaUpdateParams())
            }

            when (mediaResponse) {
                is WpRequestResult.Success -> {
                    appLogWrapper.d(AppLog.T.MEDIA, "Updated media with ID: " + media.mediaId)

                    val responseMedia: MediaModel = mediaResponse.response.data.toMediaModel(site.id).apply {
                        id = media.id // be sure we are using the same local id when getting the remote response
                        localSiteId = site.id
                    }
                    notifyMediaPushed(site, responseMedia, null)
                }

                else -> {
                    val mediaError = parseMediaError(mediaResponse)
                    appLogWrapper.e(AppLog.T.MEDIA, "Update media failed: ${mediaError.message}")
                    notifyMediaPushed(site, media, mediaError)
                }
            }
        }
    }

    private fun notifyMediaPushed(
        site: SiteModel,
        media: MediaModel?,
        error: MediaError?
    ) {
        val payload = MediaPayload(site, media, error)
        dispatcher.dispatch(MediaActionBuilder.newPushedMediaAction(payload))
    }

    private fun List<MediaWithEditContext>.toMediaModelList(
        siteId: Int
    ): List<MediaModel> = map { it.toMediaModel(siteId) }

    private fun MediaWithEditContext.toMediaModel(
        siteId: Int
    ): MediaModel = MediaModel(siteId, id).apply {
        url = this@toMediaModel.sourceUrl
        fileExtension = this@toMediaModel.mimeType
        guid = this@toMediaModel.link
        title = this@toMediaModel.title.raw
        caption = this@toMediaModel.caption.raw
        description = this@toMediaModel.description.raw
        alt = this@toMediaModel.altText
        postId = this@toMediaModel.postId ?: 0
        mimeType = this@toMediaModel.mimeType
        uploadDate = this@toMediaModel.date.value
        authorId = this@toMediaModel.author
        uploadState = MediaUploadState.UPLOADED.toString()

        // Parse the media details
        when (val parsedType = this@toMediaModel.mediaDetails.parseAsMimeType(this@toMediaModel.mimeType)) {
            is MediaDetailsPayload.Audio -> {
                length = parsedType.v1.length.toInt()
                fileSize = parsedType.v1.fileSize.toLong()
            }
            is MediaDetailsPayload.Image -> {
                fileName = parseFileNameFromPath(parsedType.v1.file)
                width = parsedType.v1.width.toInt()
                height = parsedType.v1.height.toInt()
                thumbnailUrl = parsedType.v1.sizes?.get("thumbnail")?.sourceUrl
                fileUrlMediumSize = parsedType.v1.sizes?.get("medium")?.sourceUrl
                fileUrlLargeSize = parsedType.v1.sizes?.get("large")?.sourceUrl
                // Images are the one media type whose `filesize` the REST response may omit;
                // 0 is the MediaModel default for an unknown size.
                fileSize = parsedType.v1.fileSize?.toLong() ?: 0
            }
            is MediaDetailsPayload.Video -> {
                width = parsedType.v1.width.toInt()
                height = parsedType.v1.height.toInt()
                length = parsedType.v1.length.toInt()
                fileSize = parsedType.v1.fileSize.toLong()
            }
            is MediaDetailsPayload.Document -> fileSize = parsedType.v1.fileSize.toLong()
            null -> {}
        }

        if (fileName.isNullOrEmpty()) {
            fileName = parseFileNameFromUrl(url)
        }
    }

    /**
     * We want to try getting the file name form the URL
     * Example: http://www.mysyte.com/path/my-file.png?param1=value1&param2=value -> my-file.png
     * The file name will always be between the last path separator "/" and the first suffix separator "?" if so
     * Otherwise, we can't really rely on the URL to get the file name
     */
    private fun parseFileNameFromUrl(url: String): String = if (url.contains(PATH_SEPARATOR)) {
        val lastUrlPart = url.substringAfterLast(PATH_SEPARATOR)
        if (lastUrlPart.contains(SUFFIX_SEPARATOR)) {
            lastUrlPart.substringBefore(SUFFIX_SEPARATOR)
        } else {
            lastUrlPart
        }
    } else {
        url
    }

    private fun parseFileNameFromPath(fileNameWithPath: String): String =
        if (fileNameWithPath.contains(PATH_SEPARATOR)) {
            fileNameWithPath.substringAfterLast(PATH_SEPARATOR)
        } else {
            fileNameWithPath
        }

    private fun MediaModel.getMediaUpdateParams() = MediaUpdateParams(
        postId = if (postId > 0) postId else null,
        title = title,
        caption = caption,
        description = description,
        altText = alt,
        author = if (authorId > 0) authorId else null,
        date = uploadDate?.let { WpDateString(it) }
        )

    class FileCheckWrapper @Inject constructor() {
        fun canReadFile(filePath: String) = MediaUtils.canReadFile(filePath)
    }
}
