package org.wordpress.android.ui.posts.editor.media

import android.net.Uri
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.posts.editor.EditorTracker
import org.wordpress.android.util.MediaUtilsWrapper

@ExperimentalCoroutinesApi
@RunWith(MockitoJUnitRunner::class)
class OptimizeMediaUseCaseTest : BaseUnitTest() {
    @Test
    fun `Uri filtered out when getRealPathFromURI returns null`() = test {
        // Arrange
        val uris = listOf<Uri>(mock(), mock(), mock())
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetRealPath = uris[1] to null)
        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel(), FRESHLY_TAKEN, uris)
        // Assert
        assertThat(optimizeMediaResult.optimizedMediaUris.size).isEqualTo(uris.size - 1)
    }

    @Test
    fun `LoadingSomeMediaFailed set to true when getRealPathFromURI returns null`() = test {
        // Arrange
        val uris = listOf<Uri>(mock(), mock(), mock())
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetRealPath = uris[1] to null)
        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel(), FRESHLY_TAKEN, uris)
        // Assert
        assertThat(optimizeMediaResult.loadingSomeMediaFailed).isTrue()
    }

    @Test
    fun `LoadingSomeMediaFailed set to false on success`() = test {
        // Arrange
        val uris = listOf<Uri>(mock(), mock(), mock())
        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase()
            .optimizeMediaIfSupportedAsync(SiteModel(), FRESHLY_TAKEN, uris)
        // Assert
        assertThat(optimizeMediaResult.loadingSomeMediaFailed).isFalse()
    }

    @Test
    fun `Optimization enabled, result contains optimized uris`() = test {
        // Arrange
        val uris = listOf<Uri>(mock())
        val optimizedUri = mock<Uri>()
        // OptimizeMediaResult is not null => optimization supported
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetOptimizeMedia = optimizedUri)

        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel(), FRESHLY_TAKEN, uris)

        // Assert
        assertThat(optimizeMediaResult.optimizedMediaUris).isEqualTo(listOf(optimizedUri))
        assertThat(optimizeMediaResult.optimizedMediaUris).isNotEqualTo(uris)
    }

    @Test
    fun `Optimization disabled, is WPCom, result contains original uris`() = test {
        // Arrange
        val uris = listOf<Uri>(mock(), mock(), mock())
        val siteModel = SiteModel().apply { setIsWPCom(true) }
        // OptimizeMediaResult is null => optimization disabled
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetOptimizeMedia = null)

        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(siteModel, FRESHLY_TAKEN, uris)

        // Assert
        assertThat(optimizeMediaResult.optimizedMediaUris).isEqualTo(uris)
    }

    @Test
    fun `Optimization disabled, self-hosted, result contains uris with fixed orientation`() =
        test {
            // Arrange
            val uris = listOf<Uri>(mock())
            val fixedOrientationUri = mock<Uri>()
            // Is self-hosted
            val siteModel = SiteModel().apply { setIsWPCom(false) }
            // OptimizeMediaResult is null => optimization disabled
            val mediaUtilsWrapper = createMediaUtilsWrapper(
                resultForGetOptimizeMedia = null,
                resultForFixOrientation = fixedOrientationUri
            )

            // Act
            val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
                .optimizeMediaIfSupportedAsync(siteModel, FRESHLY_TAKEN, uris)

            // Assert
            assertThat(optimizeMediaResult.optimizedMediaUris).isEqualTo(
                listOf(
                    fixedOrientationUri
                )
            )
            assertThat(optimizeMediaResult.optimizedMediaUris).isNotEqualTo(uris)
        }

    @Test
    fun `Optimization disabled, self-hosted, fixOrientationIssue returns null, result contains original uris`() =
        test {
            // Arrange
            val uris = listOf<Uri>(mock())
            val fixedOrientationUri = null
            // Is self-hosted
            val siteModel = SiteModel().apply { setIsWPCom(false) }
            // OptimizeMediaResult is null => optimization disabled
            val mediaUtilsWrapper = createMediaUtilsWrapper(
                resultForGetOptimizeMedia = null,
                resultForFixOrientation = fixedOrientationUri
            )

            // Act
            val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
                .optimizeMediaIfSupportedAsync(siteModel, FRESHLY_TAKEN, uris)

            // Assert
            assertThat(optimizeMediaResult.optimizedMediaUris).isEqualTo(uris)
        }

    @Test
    fun `Optimization disabled, result contains the media with its location removed`() = test {
        // Arrange
        val uris = listOf<Uri>(mock())
        val strippedUri = mock<Uri>()
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetOptimizeMedia = null)
        whenever(mediaUtilsWrapper.stripMediaLocation(any(), any())).thenReturn(strippedUri)

        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel().apply { setIsWPCom(true) }, FRESHLY_TAKEN, uris)

        // Assert
        assertThat(optimizeMediaResult.optimizedMediaUris).isEqualTo(listOf(strippedUri))
    }

    @Test
    fun `Optimization disabled, media dropped when its location can't be removed`() = test {
        // Arrange
        val uris = listOf<Uri>(mock())
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetOptimizeMedia = null)
        // Uploading the media would publish the location the user asked to remove
        whenever(mediaUtilsWrapper.stripMediaLocation(any(), any())).thenReturn(null)

        // Act
        val optimizeMediaResult = createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel().apply { setIsWPCom(true) }, FRESHLY_TAKEN, uris)

        // Assert
        assertThat(optimizeMediaResult.optimizedMediaUris).isEmpty()
        assertThat(optimizeMediaResult.loadingSomeMediaFailed).isTrue()
    }

    @Test
    fun `Optimized media doesn't have its location removed again`() = test {
        // Arrange
        val uris = listOf<Uri>(mock())
        // The optimized copy never had the location written onto it
        val mediaUtilsWrapper = createMediaUtilsWrapper(resultForGetOptimizeMedia = mock())

        // Act
        createOptimizeMediaUseCase(mediaUtilsWrapper = mediaUtilsWrapper)
            .optimizeMediaIfSupportedAsync(SiteModel(), FRESHLY_TAKEN, uris)

        // Assert
        verify(mediaUtilsWrapper, never()).stripMediaLocation(any(), any())
    }

    private companion object Fixtures {
        private const val FRESHLY_TAKEN = false

        private fun createOptimizeMediaUseCase(
            editorTracker: EditorTracker = mock(),
            mediaUtilsWrapper: MediaUtilsWrapper = createMediaUtilsWrapper()
        ) = OptimizeMediaUseCase(
            editorTracker,
            mediaUtilsWrapper,
            UnconfinedTestDispatcher()
        )

        private fun createMediaUtilsWrapper(
            resultForGetRealPath: Pair<Uri, String?>? = null,
            resultForGetOptimizeMedia: Uri? = mock(),
            resultForFixOrientation: Uri? = mock()
        ) =
            mock<MediaUtilsWrapper> {
                on { getOptimizedMedia(any(), any()) }.thenReturn(resultForGetOptimizeMedia)
                on { fixOrientationIssue(any(), any()) }.thenReturn(resultForFixOrientation)
                on { getRealPathFromURI(any()) }.thenReturn("")
                // The guard itself is covered by MediaUtilsWrapper; here a processed Uri is simply accepted
                on { takeDistinctExistingFile(anyOrNull(), any()) }.thenAnswer { it.getArgument<Uri?>(0) }
                // Returns the media it was given, as it does for a file with no location to remove
                on { stripMediaLocation(any(), any()) }.thenAnswer { it.getArgument<Uri>(0) }
                resultForGetRealPath?.let {
                    on { getRealPathFromURI(resultForGetRealPath.first) }.thenReturn(
                        resultForGetRealPath.second
                    )
                }
            }
    }
}
