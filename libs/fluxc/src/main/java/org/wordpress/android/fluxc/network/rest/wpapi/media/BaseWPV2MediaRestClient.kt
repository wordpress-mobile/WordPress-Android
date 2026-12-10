package org.wordpress.android.fluxc.network.rest.wpapi.media

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.annotations.endpoint.WPAPIEndpoint
import org.wordpress.android.fluxc.generated.MediaActionBuilder
import org.wordpress.android.fluxc.generated.UploadActionBuilder
import org.wordpress.android.fluxc.generated.endpoint.WPAPI
import org.wordpress.android.fluxc.model.MediaModel
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState.FAILED
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.WPAPIResponse
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequest
import org.wordpress.android.fluxc.store.MediaStore.FetchMediaListResponsePayload
import org.wordpress.android.fluxc.store.MediaStore.MediaError
import org.wordpress.android.fluxc.store.MediaStore.MediaErrorType
import org.wordpress.android.fluxc.store.MediaStore.MediaPayload
import org.wordpress.android.fluxc.store.MediaStore.ProgressPayload
import org.wordpress.android.fluxc.tools.CoroutineEngine
import org.wordpress.android.fluxc.utils.MimeType
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T.MEDIA
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import org.wordpress.android.fluxc.module.OkHttpClientQualifiers
import javax.inject.Named

abstract class BaseWPV2MediaRestClient constructor(
    private val dispatcher: Dispatcher,
    private val coroutineEngine: CoroutineEngine,
    @Named(OkHttpClientQualifiers.REGULAR) private val okHttpClient: OkHttpClient
) {
    private val gson: Gson by lazy { Gson() }

    private val currentUploads = ConcurrentHashMap<Int, CoroutineScope>()

    protected abstract fun WPAPIEndpoint.getFullUrl(site: SiteModel): String

    protected abstract suspend fun getAuthorizationHeader(site: SiteModel): String

    protected abstract suspend fun <T : Any> executeGetGsonRequest(
        site: SiteModel,
        endpoint: WPAPIEndpoint,
        params: Map<String, String>,
        clazz: Class<T>
    ): WPAPIResponse<T>

    fun uploadMedia(site: SiteModel, media: MediaModel) {
        coroutineEngine.launch(MEDIA, this, "Upload Media using WPCom's v2 API") {
            syncUploadMedia(site, media)
                .onStart {
                    currentUploads[media.id] = this@launch
                }
                .onCompletion {
                    currentUploads.remove(media.id)
                }
                .collect { payload ->
                    dispatcher.dispatch(UploadActionBuilder.newUploadedMediaAction(payload))
                }
        }
    }

    fun cancelUpload(media: MediaModel) {
        currentUploads[media.id]?.let { scope ->
            scope.cancel()
            val payload = ProgressPayload(media, 0f, false, true)
            dispatcher.dispatch(MediaActionBuilder.newCanceledMediaUploadAction(payload))
        }
    }

    fun fetchMediaList(
        site: SiteModel,
        number: Int,
        offset: Int,
        mimeType: MimeType.Type?,
        mimeTypeFilter: List<String>,
        searchTerm: String? = null
    ) {
        coroutineEngine.launch(MEDIA, this, "Fetching Media using WPCom's v2 API") {
            val payload = syncFetchMediaList(site, number, offset, mimeType, mimeTypeFilter, searchTerm)
            dispatcher.dispatch(MediaActionBuilder.newFetchedMediaListAction(payload))
        }
    }

    fun fetchMedia(
        site: SiteModel,
        media: MediaModel
    ) {
        coroutineEngine.launch(MEDIA, this, "Fetching Media using WPCom's v2 API") {
            val payload = syncFetchMedia(site, media.mediaId)
            dispatcher.dispatch(MediaActionBuilder.newFetchedMediaAction(payload))
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun syncUploadMedia(site: SiteModel, media: MediaModel): Flow<ProgressPayload> {
        fun ProducerScope<ProgressPayload>.handleFailure(media: MediaModel, error: MediaError) {
            media.setUploadState(FAILED)
            val payload = ProgressPayload(media, 1f, false, error)
            try {
                trySendBlocking(payload)
                close()
            } catch (e: CancellationException) {
                // Do nothing (the flow has been cancelled)
            }
        }

        return callbackFlow {
            val url = WPAPI.media.getFullUrl(site)
            val body = WPRestUploadRequestBody(media) { media, progress ->
                if (!isClosedForSend) {
                    val payload = ProgressPayload(media, progress, false, null)
                    try {
                        trySend(payload).isSuccess
                    } catch (e: CancellationException) {
                        // Do nothing (the flow has been cancelled)
                    }
                }
            }

            val request = Request.Builder()
                .url(url)
                .post(body = body)
                .header(WPComGsonRequest.REST_AUTHORIZATION_HEADER, getAuthorizationHeader(site))
                .build()

            val call = okHttpClient.newCall(request)

            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    // If the upload has been canceled, then ignore errors
                    if (!isClosedForSend) {
                        val message = "media upload failed: $e"
                        AppLog.w(MEDIA, message)
                        val error = MediaError.fromIOException(e)
                        error.logMessage = message
                        handleFailure(media, error)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (isClosedForSend) return
                    if (response.isSuccessful) {
                        try {
                            val res = gson.fromJson(response.body!!.string(), MediaWPRESTResponse::class.java)
                            val uploadedMedia = res.toMediaModel(site.id).apply {
                                id = media.id
                                localPostId = media.localPostId
                                markedLocallyAsFeatured = media.markedLocallyAsFeatured
                            }
                            val payload = ProgressPayload(uploadedMedia, 1f, true, false)
                            try {
                                trySendBlocking(payload)
                                close()
                            } catch (e: CancellationException) {
                                // Do nothing (the flow has been cancelled)
                            }
                        } catch (e: JsonSyntaxException) {
                            AppLog.e(MEDIA, e)
                            val error = MediaError(MediaErrorType.PARSE_ERROR)
                            handleFailure(media, error)
                        } catch (e: NullPointerException) {
                            AppLog.e(MEDIA, e)
                            val error = MediaError(MediaErrorType.PARSE_ERROR)
                            handleFailure(media, error)
                        }
                    } else {
                        val error = response.parseUploadError()
                        handleFailure(media, error)
                    }
                }
            })

            awaitClose {
                call.cancel()
            }
        }
    }

    private suspend fun syncFetchMedia(site: SiteModel, mediaId: Long): MediaPayload {
        val url = WPAPI.media.id(mediaId)
        val response = executeGetGsonRequest(
            site,
            url,
            emptyMap(),
            MediaWPRESTResponse::class.java
        )

        return when (response) {
            is WPAPIResponse.Error -> {
                val errorMessage = "Fail to fetch media. Response: $response"
                AppLog.w(MEDIA, errorMessage)
                val error = MediaError(MediaErrorType.fromBaseNetworkError(response.error))
                error.logMessage = errorMessage
                MediaPayload(site, null, error)
            }

            is WPAPIResponse.Success -> {
                val fetchedMedia = response.data?.toMediaModel(site.id)
                when {
                    fetchedMedia != null -> {
                        AppLog.v(MEDIA, "Fetched media successfully for mediaId: $mediaId")
                        MediaPayload(site, fetchedMedia)
                    }

                    else -> {
                        AppLog.w(
                            MEDIA,
                            "Request successful but fetched media is null for mediaId: $mediaId"
                        )
                        MediaPayload(site, null, MediaError(MediaErrorType.NULL_MEDIA_ARG))
                    }
                }
            }
        }
    }

    private suspend fun syncFetchMediaList(
        site: SiteModel,
        perPage: Int,
        offset: Int,
        mimeType: MimeType.Type?,
        mimeTypeFilter: List<String>,
        searchTerm: String? = null
    ): FetchMediaListResponsePayload {
        val params = mutableMapOf(
            "per_page" to perPage.toString()
        )
        if (offset > 0) {
            params["offset"] = offset.toString()
        }
        // A type group goes in media_type, since mime_type silently ignores anything but an exact type
        val (exactTypes, groups) = mimeTypeFilter.partition { it.contains('/') }
        if (groups.isNotEmpty()) {
            params["media_type"] = groups.joinToString(",")
        }
        if (exactTypes.isNotEmpty()) {
            params["mime_type"] = exactTypes.joinToString(",")
        }
        if (!searchTerm.isNullOrEmpty()) {
            params["search"] = searchTerm
        }
        val response = executeGetGsonRequest(
            site,
            WPAPI.media,
            params,
            Array<MediaWPRESTResponse>::class.java
        )

        return when (response) {
            is WPAPIResponse.Error -> {
                val errorMessage = "could not parse Fetch all media response: $response"
                AppLog.w(MEDIA, errorMessage)
                val error = MediaError(MediaErrorType.PARSE_ERROR)
                error.logMessage = errorMessage
                FetchMediaListResponsePayload(site, error, mimeType)
            }

            is WPAPIResponse.Success -> {
                val mediaList = response.data.orEmpty().map { it.toMediaModel(site.id) }
                AppLog.v(MEDIA, "Fetched media list for site with size: " + mediaList.size)
                val canLoadMore = mediaList.size == perPage
                FetchMediaListResponsePayload(site, mediaList, offset > 0, canLoadMore, mimeType)
            }
        }
    }

    @Suppress("ReturnCount")
    private fun Response.parseUploadError(): MediaError {
        val mediaError = MediaError(MediaErrorType.fromHttpStatusCode(code))
        mediaError.statusCode = code
        mediaError.logMessage = message
        if (mediaError.type == MediaErrorType.REQUEST_TOO_LARGE) {
            // 413 (Request too large) errors are coming from the web server and are not an API response like the rest
            mediaError.message = message
            return mediaError
        }
        try {
            val responseBody = body
            if (responseBody == null) {
                AppLog.e(MEDIA, "error uploading media, response body was empty $this")
                mediaError.type = MediaErrorType.PARSE_ERROR
                return mediaError
            }
            val jsonBody = JSONObject(responseBody.string())
            jsonBody.optString("message").takeIf { it.isNotEmpty() }?.let {
                mediaError.message = it
            }
            jsonBody.optString("code").takeIf { it.isNotEmpty() }?.let {
                mediaError.logMessage = it
            }
        } catch (e: JSONException) {
            // no op
            mediaError.logMessage = e.message
        } catch (e: IOException) {
            mediaError.logMessage = e.message
        }
        return mediaError
    }
}
