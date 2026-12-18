package org.wordpress.android.ui.posts

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.wordpress.android.ui.media.MediaBrowserType
import org.wordpress.gutenberg.MediaType

/**
 * Tests for [EditorUnitFunctions.mapAllowedTypesToMediaBrowserType].
 */
class EditorUnitFunctionsMappingTest {
    @Test
    fun `audio with multiple selection maps to a multiselect audio picker`() {
        val type = EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(arrayOf(MediaType.AUDIO), true)

        assertThat(type.canMultiselect()).isTrue()
        assertThat(type.isAudioPicker).isTrue()
        assertThat(type.isGutenbergPicker).isTrue()
        assertThat(type.isImagePicker).isFalse()
        assertThat(type.isVideoPicker).isFalse()
        assertThat(type.isDocumentPicker).isFalse()
    }

    @Test
    fun `audio without multiple selection maps to the single audio picker`() {
        val type = EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(arrayOf(MediaType.AUDIO), false)

        assertThat(type).isEqualTo(MediaBrowserType.GUTENBERG_SINGLE_AUDIO_FILE_PICKER)
        assertThat(type.canMultiselect()).isFalse()
    }

    @Test
    fun `image and audio keep the image picker precedence`() {
        val types = arrayOf(MediaType.IMAGE, MediaType.AUDIO)

        assertThat(EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(types, true))
            .isEqualTo(MediaBrowserType.GUTENBERG_IMAGE_PICKER)
        assertThat(EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(types, false))
            .isEqualTo(MediaBrowserType.GUTENBERG_SINGLE_IMAGE_PICKER)
    }

    @Test
    fun `video and audio keep the video picker precedence`() {
        val types = arrayOf(MediaType.VIDEO, MediaType.AUDIO)

        assertThat(EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(types, true))
            .isEqualTo(MediaBrowserType.GUTENBERG_VIDEO_PICKER)
        assertThat(EditorUnitFunctions.mapAllowedTypesToMediaBrowserType(types, false))
            .isEqualTo(MediaBrowserType.GUTENBERG_SINGLE_VIDEO_PICKER)
    }
}
