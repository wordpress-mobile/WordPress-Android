package org.wordpress.android.fluxc.network.rest.wpcom.notifications

import android.content.Context
import com.android.volley.RequestQueue
import java.util.Date
import org.wordpress.android.fluxc.module.OkHttpClientQualifiers
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.NotificationActionBuilder
import org.wordpress.android.fluxc.generated.endpoint.WPCOMREST
import org.wordpress.android.fluxc.model.notification.NotificationModel
import org.wordpress.android.fluxc.network.UserAgent
import org.wordpress.android.fluxc.network.rest.wpcom.BaseWPComRestClient
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequest
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequestBuilder
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequestBuilder.Response.Error
import org.wordpress.android.fluxc.network.rest.wpcom.WPComGsonRequestBuilder.Response.Success
import org.wordpress.android.fluxc.network.rest.wpcom.auth.AccessToken
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationHashesResponsePayload
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationResponsePayload
import org.wordpress.android.fluxc.store.NotificationStore.FetchNotificationsResponsePayload
import org.wordpress.android.fluxc.store.NotificationStore.MarkNotificationSeenResponsePayload
import org.wordpress.android.fluxc.store.NotificationStore.MarkNotificationsReadResponsePayload
import org.wordpress.android.fluxc.store.NotificationStore.NotificationError
import org.wordpress.android.fluxc.store.NotificationStore.NotificationErrorType
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T

@Singleton
class NotificationRestClient @Inject constructor(
    appContext: Context?,
    private val dispatcher: Dispatcher,
    @Named(OkHttpClientQualifiers.REGULAR) requestQueue: RequestQueue,
    accessToken: AccessToken,
    userAgent: UserAgent,
    private val wpComGsonRequestBuilder: WPComGsonRequestBuilder
) : BaseWPComRestClient(appContext, dispatcher, requestQueue, accessToken, userAgent) {
    companion object {
        const val NOTIFICATION_DEFAULT_FIELDS = "id,type,read,body,subject,timestamp,meta,note_hash"
        const val NOTIFICATION_SYNC_FIELDS = "id,note_hash"
        const val NOTIFICATION_DEFAULT_NUMBER = 200
        const val NOTIFICATION_DEFAULT_NUM_NOTE_ITEMS = 20
    }

    /**
     * Requests a fresh batch of notifications from the api containing only the fields "id" and "note_hash".
     *
     * API endpoint:
     * https://developer.wordpress.com/docs/api/1/get/notifications/
     */
    fun fetchNotificationHashes() {
        val url = WPCOMREST.notifications.urlV1_1
        val params = mapOf(
                "number" to NOTIFICATION_DEFAULT_NUMBER.toString(),
                "num_note_items" to NOTIFICATION_DEFAULT_NUM_NOTE_ITEMS.toString(),
                "fields" to NOTIFICATION_SYNC_FIELDS
        )
        val request = WPComGsonRequest.buildGetRequest(url, params, NotificationHashesApiResponse::class.java,
                { response: NotificationHashesApiResponse? ->
                    // Create a map of remote id to note_hash
                    val hashesMap: Map<Long, Long> =
                            response?.notes?.map { it.id to it.note_hash }?.toMap() ?: emptyMap()
                    val payload = FetchNotificationHashesResponsePayload(hashesMap)
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationHashesAction(payload))
                },
                { networkError ->
                    val payload = FetchNotificationHashesResponsePayload().apply {
                        error = NotificationError(
                                NotificationErrorType.fromString(networkError.apiError),
                                networkError.message
                        )
                    }
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationHashesAction(payload))
                })
        add(request)
    }

    /**
     * Fetch the latest list of notifications.
     *
     * https://developer.wordpress.com/docs/api/1/get/notifications/
     *
     * @param remoteNoteIds Optional. A list of remote notification ids to be fetched from the remote api
     */
    fun fetchNotifications(remoteNoteIds: List<Long>? = null) {
        val url = WPCOMREST.notifications.urlV1_1
        val params = mutableMapOf(
                "number" to NOTIFICATION_DEFAULT_NUMBER.toString(),
                "num_note_items" to NOTIFICATION_DEFAULT_NUM_NOTE_ITEMS.toString(),
                "fields" to NOTIFICATION_DEFAULT_FIELDS
        )

        remoteNoteIds?.let { if (it.isNotEmpty()) params["ids"] = it.joinToString() }

        val request = WPComGsonRequest.buildGetRequest(url, params, NotificationsApiResponse::class.java,
                { response: NotificationsApiResponse? ->
                    val lastSeenTime = response?.last_seen_time?.let {
                        Date(it)
                    }
                    val notifications = response?.notes?.map {
                        NotificationApiResponse.notificationResponseToNotificationModel(it)
                    } ?: listOf()
                    val payload = FetchNotificationsResponsePayload(notifications, lastSeenTime)
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationsAction(payload))
                },
                { networkError ->
                    val payload = FetchNotificationsResponsePayload().apply {
                        error = NotificationError(
                                NotificationErrorType.fromString(networkError.apiError),
                                networkError.message
                        )
                    }
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationsAction(payload))
                })
        add(request)
    }

    /**
     * Fetch a single notification by its remote note_id.
     *
     * https://developer.wordpress.com/docs/api/1/get/notifications/%s
     */
    fun fetchNotification(remoteNoteId: Long) {
        val url = WPCOMREST.notifications.note(remoteNoteId).urlV1_1
        val params = mapOf(
                "fields" to NOTIFICATION_DEFAULT_FIELDS
        )
        val request = WPComGsonRequest.buildGetRequest(url, params, NotificationsApiResponse::class.java,
                { response ->
                    val notification = response?.notes?.firstOrNull()?.let {
                        NotificationApiResponse.notificationResponseToNotificationModel(it)
                    }
                    val payload = FetchNotificationResponsePayload(notification)
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationAction(payload))
                },
                { networkError ->
                    val payload = FetchNotificationResponsePayload().apply {
                        error = NotificationError(
                                NotificationErrorType.fromString(networkError.apiError),
                                networkError.message
                        )
                    }
                    dispatcher.dispatch(NotificationActionBuilder.newFetchedNotificationAction(payload))
                })
        add(request)
    }

    /**
     * Send the timestamp of the last notification seen to update the last set of notifications seen
     * on the server.
     *
     * https://developer.wordpress.com/docs/api/1/post/notifications/seen
     */
    fun markNotificationsSeen(timestamp: Long) {
        val url = WPCOMREST.notifications.seen.urlV1_1
        val params = mapOf("time" to timestamp.toString())
        val request = WPComGsonRequest.buildPostRequest(url, params, NotificationSeenApiResponse::class.java,
                { response ->
                    val payload = MarkNotificationSeenResponsePayload(response.success, response.last_seen_time)
                    dispatcher.dispatch(NotificationActionBuilder.newMarkedNotificationsSeenAction(payload))
                },
                { networkError ->
                    val payload = MarkNotificationSeenResponsePayload().apply {
                        error = NotificationError(
                                NotificationErrorType.fromString(networkError.apiError),
                                networkError.message
                        )
                    }
                    dispatcher.dispatch(NotificationActionBuilder.newMarkedNotificationsSeenAction(payload))
                })
        add(request)
    }

    /**
     * Mark a notification as read
     * Decrement the unread count for a notification. Key=note_ID, Value=decrement amount.
     *
     * https://developer.wordpress.com/docs/api/1/post/notifications/read/
     */
    suspend fun markNotificationRead(notifications: List<NotificationModel>): MarkNotificationsReadResponsePayload {
        val url = WPCOMREST.notifications.read.urlV1_1
        // "9999" Ensures the "read" count of the notification is decremented enough so the notification
        // is marked read across all devices (just like WPAndroid)
        val params = mutableMapOf<String, String>()
        notifications.iterator().forEach { params["counts[${it.remoteNoteId}]"] = "9999" }

        val response = wpComGsonRequestBuilder.syncPostRequest(
                this,
                url,
                params,
                null,
                NotificationReadApiResponse::class.java
        )
        return when (response) {
            is Success -> {
                MarkNotificationsReadResponsePayload(notifications, response.data.success)
            }
            is Error -> {
                MarkNotificationsReadResponsePayload().apply {
                    error = NotificationError(
                            NotificationErrorType.fromString(response.error.apiError),
                            response.error.message
                    )
                }
            }
        }
    }
}
