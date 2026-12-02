package org.wordpress.android.fluxc.media

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.wordpress.android.fluxc.store.MediaStore.MediaErrorType
import org.wordpress.android.fluxc.store.media.MediaUploadRetrier

class MediaUploadRetrierTest {
    @Test
    fun `retries a transient failure twice before giving up`() {
        val type = MediaErrorType.CONNECTION_ERROR

        assertThat(MediaUploadRetrier.shouldRetry(type, attempt = 1, progress = 0.5f)).isTrue
        assertThat(MediaUploadRetrier.shouldRetry(type, attempt = 2, progress = 0.5f)).isTrue
        assertThat(MediaUploadRetrier.shouldRetry(type, attempt = 3, progress = 0.5f)).isFalse
    }

    @Test
    fun `does not retry once the whole file was sent`() {
        assertThat(MediaUploadRetrier.shouldRetry(MediaErrorType.TIMEOUT, attempt = 1, progress = 1f)).isFalse
    }

    @Test
    fun `does not retry a permanent failure`() {
        assertThat(MediaUploadRetrier.shouldRetry(MediaErrorType.REQUEST_TOO_LARGE, attempt = 1, progress = 0f))
            .isFalse
    }
}
