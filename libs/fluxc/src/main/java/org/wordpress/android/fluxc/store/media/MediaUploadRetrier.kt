package org.wordpress.android.fluxc.store.media

import android.os.Handler
import android.os.Looper
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.MediaActionBuilder
import org.wordpress.android.fluxc.model.MediaModel.MediaUploadState
import org.wordpress.android.fluxc.store.MediaStore.MediaErrorType
import org.wordpress.android.fluxc.store.MediaStore.ProgressPayload
import org.wordpress.android.fluxc.store.MediaStore.UploadMediaPayload
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Retries media uploads that fail with a transient network or server error.
 *
 * [org.wordpress.android.fluxc.store.UploadStore] consults this before it records a failure, so a failure that
 * is about to be retried never reaches the stores or the app: the media stays UPLOADING, the parent post isn't
 * cancelled and no error is shown. Only the final outcome is reported, tagged with its attempt number.
 */
@Singleton
class MediaUploadRetrier @Inject constructor(private val dispatcher: Dispatcher) {
    private class Upload(val payload: UploadMediaPayload) {
        var attempt = 1
        var progress = 0f
        var pendingRetry: Runnable? = null
        var isRetryDispatched = false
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
        if (existing?.isRetryDispatched == true) {
            existing.isRetryDispatched = false
            return
        }
        existing?.pendingRetry?.let { handler.removeCallbacks(it) }
        uploads[media.id] = Upload(payload)
    }

    /**
     * Called for every UPLOADED_MEDIA action before it's processed. Returns true if the payload is a failure that
     * will be retried, in which case the caller must drop it. Otherwise, a final result has its attempt set.
     */
    @Synchronized
    fun onUploadedMedia(payload: ProgressPayload): Boolean {
        val media = payload.media ?: return false
        val upload = uploads[media.id] ?: return false
        val error = payload.error
        val isFinal = error != null || payload.completed || payload.canceled
        if (!isFinal) {
            upload.progress = maxOf(upload.progress, payload.progress)
            return false
        }
        if (error != null && shouldRetry(error.type, upload.attempt, upload.progress)) {
            scheduleRetry(media.id, upload, error.type)
            return true
        }
        payload.attempt = upload.attempt
        uploads.remove(media.id)
        return false
    }

    /**
     * Called for every CANCEL_MEDIA_UPLOAD action. Returns true if a retry was waiting to be dispatched. Nothing
     * is in flight in that case, so the network client won't report the cancellation and the caller must.
     */
    @Synchronized
    fun onCancelUpload(mediaId: Int): Boolean {
        val pendingRetry = uploads.remove(mediaId)?.pendingRetry ?: return false
        handler.removeCallbacks(pendingRetry)
        return true
    }

    private fun scheduleRetry(mediaId: Int, upload: Upload, errorType: MediaErrorType) {
        val delay = RETRY_DELAYS_MS[upload.attempt - 1]
        AppLog.i(T.MEDIA, "MediaUploadRetrier > Retrying media $mediaId in ${delay}ms after $errorType")
        upload.attempt++
        upload.progress = 0f
        // The network client marked the shared model FAILED before reporting the error
        upload.payload.media?.setUploadState(MediaUploadState.UPLOADING)
        val retry = Runnable { dispatchRetry(mediaId, upload) }
        upload.pendingRetry = retry
        handler.postDelayed(retry, delay)
    }

    private fun dispatchRetry(mediaId: Int, upload: Upload) {
        synchronized(this) {
            if (uploads[mediaId] !== upload || upload.pendingRetry == null) {
                return
            }
            upload.pendingRetry = null
            upload.isRetryDispatched = true
        }
        // Location was already stripped from the file on the first attempt
        val payload = UploadMediaPayload(upload.payload.site, upload.payload.media, false)
        dispatcher.dispatch(MediaActionBuilder.newUploadMediaAction(payload))
    }

    companion object {
        private val RETRY_DELAYS_MS = longArrayOf(5_000L, 20_000L)

        /**
         * A failure after the whole file was sent may mean the server already created the media item, so
         * retrying it could add a duplicate to the library.
         */
        private const val FULLY_SENT_PROGRESS = 0.99f

        fun shouldRetry(errorType: MediaErrorType, attempt: Int, progress: Float) =
            errorType.isRetryable && attempt <= RETRY_DELAYS_MS.size && progress < FULLY_SENT_PROGRESS
    }
}
