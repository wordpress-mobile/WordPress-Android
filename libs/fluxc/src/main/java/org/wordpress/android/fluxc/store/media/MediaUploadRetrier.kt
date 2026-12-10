package org.wordpress.android.fluxc.store.media

import android.os.Handler
import android.os.Looper
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.MediaActionBuilder
import org.wordpress.android.fluxc.model.MediaModel
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.MediaStore.MediaErrorType
import org.wordpress.android.fluxc.store.MediaStore.ProgressPayload
import org.wordpress.android.fluxc.store.MediaStore.UploadMediaPayload
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Retries media uploads that fail with a transient network error.
 *
 * [org.wordpress.android.fluxc.store.UploadStore] consults this before it records a failure, so a failure that
 * is about to be retried never reaches the stores or the app: the media stays UPLOADING, the parent post isn't
 * cancelled and no error is shown. Only the final outcome is reported, tagged with its attempt number.
 */
@Singleton
class MediaUploadRetrier @Inject constructor(private val dispatcher: Dispatcher) {
    private class Upload(val site: SiteModel, val media: MediaModel) {
        var attempt = 1
        /** Set while a retry is waiting to be dispatched */
        var pendingRetry: Runnable? = null
        /** The payload of the last retry dispatched, so its UPLOAD_MEDIA action isn't mistaken for a new upload */
        var retryPayload: UploadMediaPayload? = null
    }

    private val uploads = HashMap<Int, Upload>()
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Called for every UPLOAD_MEDIA action. A new upload (as opposed to one of our own retries) resets the count.
     */
    @Synchronized
    fun onUploadMedia(payload: UploadMediaPayload) {
        val media = payload.media ?: return
        val existing = uploads[media.id]
        if (existing != null && payload === existing.retryPayload) {
            return
        }
        existing?.pendingRetry?.let { handler.removeCallbacks(it) }
        uploads[media.id] = Upload(payload.site, media)
    }

    /**
     * Called for every UPLOADED_MEDIA action before it's processed, with the highest progress recorded for the
     * current attempt. Returns true if the payload is a failure that will be retried, in which case the caller must
     * drop it. Otherwise, a final result has its attempt set.
     */
    @Synchronized
    fun onUploadedMedia(payload: ProgressPayload, sentProgress: Float): Boolean {
        val upload = payload.media?.let { uploads[it.id] }
        val error = payload.error
        return when {
            upload == null || (error == null && !payload.completed && !payload.canceled) -> false
            error != null && shouldRetry(error.type, upload.attempt, sentProgress) -> {
                scheduleRetry(upload, error.type)
                true
            }
            else -> {
                payload.attempt = upload.attempt
                uploads.remove(upload.media.id)
                false
            }
        }
    }

    /**
     * Called for every CANCEL_MEDIA_UPLOAD action. If a retry was waiting, nothing is in flight for the network
     * client to cancel, so the cancellation is reported from here.
     */
    @Synchronized
    fun onCancelUpload(media: MediaModel) {
        val pendingRetry = uploads.remove(media.id)?.pendingRetry ?: return
        handler.removeCallbacks(pendingRetry)
        dispatcher.dispatch(MediaActionBuilder.newCanceledMediaUploadAction(ProgressPayload(media, 0f, false, true)))
    }

    private fun scheduleRetry(upload: Upload, errorType: MediaErrorType) {
        val delay = RETRY_DELAYS_MS[upload.attempt - 1]
        AppLog.i(T.MEDIA, "MediaUploadRetrier > Retrying media ${upload.media.id} in ${delay}ms after $errorType")
        upload.attempt++
        // The network client marked the shared model FAILED before reporting the error
        upload.media.setUploadState(MediaUploadState.UPLOADING)
        val retry = Runnable { dispatchRetry(upload) }
        upload.pendingRetry = retry
        handler.postDelayed(retry, delay)
    }

    private fun dispatchRetry(upload: Upload) {
        val payload = synchronized(this) {
            if (uploads[upload.media.id] !== upload) {
                return
            }
            upload.pendingRetry = null
            // Location was already stripped from the file on the first attempt
            UploadMediaPayload(upload.site, upload.media, false).also { upload.retryPayload = it }
        }
        dispatcher.dispatch(MediaActionBuilder.newUploadMediaAction(payload))
    }

    companion object {
        private val RETRY_DELAYS_MS = longArrayOf(5_000L, 20_000L)

        /**
         * A failure after the whole file was sent may mean the server already created the media item, so
         * retrying it could add a duplicate to the library.
         */
        /** An upload this far along may already be saved on the server, so sending it again could duplicate it */
        const val FULLY_SENT_PROGRESS = 0.99f

        fun shouldRetry(errorType: MediaErrorType, attempt: Int, progress: Float) =
            errorType.isRetryable && attempt <= RETRY_DELAYS_MS.size && progress < FULLY_SENT_PROGRESS
    }
}
