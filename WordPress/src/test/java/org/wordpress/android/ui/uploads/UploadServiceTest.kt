package org.wordpress.android.ui.uploads

import android.content.Context
import android.content.Intent
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.wordpress.android.fluxc.model.MediaModel

class UploadServiceTest {
    @Test
    fun `media counts as pending as soon as its upload start is requested`() {
        val media = createMedia(id = 9001)

        UploadService.startMediaUpload(mock<Context>(), mock<Intent>(), listOf(media))

        assertThat(UploadService.isPendingOrInProgressMediaUpload(media)).isTrue()
    }

    @Test
    fun `media isn't pending when the upload service can't be started`() {
        val media = createMedia(id = 9002)
        val context = mock<Context> {
            on { startService(any()) } doThrow IllegalStateException("app is in the background")
        }

        assertThatThrownBy { UploadService.startMediaUpload(context, mock<Intent>(), listOf(media)) }
            .isInstanceOf(IllegalStateException::class.java)
        assertThat(UploadService.isPendingOrInProgressMediaUpload(media)).isFalse()
    }

    private fun createMedia(id: Int) = MediaModel(1, 1L).apply { this.id = id }
}
