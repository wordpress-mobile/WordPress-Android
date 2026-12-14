package org.wordpress.android.fluxc.media

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.junit.MockitoJUnitRunner
import org.wordpress.android.fluxc.store.MediaStore
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

@RunWith(MockitoJUnitRunner::class)
class MediaErrorTest {
    private lateinit var mediaError: MediaStore.MediaError

    @Before
    fun setUp() {
        mediaError = MediaStore.MediaError(MediaStore.MediaErrorType.GENERIC_ERROR)
    }

    @Test
    fun `user message empty on API user message empty`() {
        val userMessage = mediaError.apiUserMessageIfAvailable

        assertThat(userMessage).isNullOrEmpty()
    }

    @Test
    fun `user message extracted on BAD_REQUEST and API user message available`() {
        mediaError.type = MediaStore.MediaErrorType.BAD_REQUEST
        mediaError.message = "rest_upload_user_quota_exceeded|You have used your space quota. " +
                "Please delete files before uploading. Back"

        val userMessage = mediaError.apiUserMessageIfAvailable

        assertThat(userMessage).isNotEmpty
        assertThat(userMessage).isEqualTo("You have used your space quota. " +
                "Please delete files before uploading. Back")
    }

    @Test
    fun `user message not extracted on BAD_REQUEST and API user message not available`() {
        mediaError.type = MediaStore.MediaErrorType.BAD_REQUEST
        mediaError.message = "You have used your space quota. " +
                "Please delete files before uploading. Back"

        val userMessage = mediaError.apiUserMessageIfAvailable

        assertThat(userMessage).isNotEmpty
        assertThat(userMessage).isEqualTo("You have used your space quota. " +
                "Please delete files before uploading. Back")
    }

    @Test
    fun `user message not extracted on media error type different from BAD_REQUEST`() {
        mediaError.message = "rest_upload_user_quota_exceeded|You have used your space quota. " +
                "Please delete files before uploading. Back"

        val userMessage = mediaError.apiUserMessageIfAvailable

        assertThat(userMessage).isNotEmpty
        assertThat(userMessage).isEqualTo("rest_upload_user_quota_exceeded|You have used your space quota. " +
                "Please delete files before uploading. Back")
    }

    @Test
    fun `dropped connections map to CONNECTION_ERROR`() {
        listOf(
            ConnectException("refused"),
            SocketException("Connection reset"),
            UnknownHostException("no host"),
            SSLException("Read error: ssl=0x7b: I/O error during system call, Connection reset by peer")
        ).forEach {
            assertThat(MediaStore.MediaError.fromIOException(it).type)
                .isEqualTo(MediaStore.MediaErrorType.CONNECTION_ERROR)
        }
    }

    @Test
    fun `certificate failures stay GENERIC_ERROR`() {
        listOf(SSLHandshakeException("bad cert"), SSLPeerUnverifiedException("unverified")).forEach {
            assertThat(MediaStore.MediaError.fromIOException(it).type)
                .isEqualTo(MediaStore.MediaErrorType.GENERIC_ERROR)
        }
    }

    @Test
    fun `socket timeout maps to TIMEOUT`() {
        assertThat(MediaStore.MediaError.fromIOException(SocketTimeoutException("timeout")).type)
            .isEqualTo(MediaStore.MediaErrorType.TIMEOUT)
    }
}
