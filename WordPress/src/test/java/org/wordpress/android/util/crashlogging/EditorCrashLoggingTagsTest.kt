package org.wordpress.android.util.crashlogging

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.util.config.AppConfig
import org.wordpress.android.util.config.GutenbergKitFeature
import org.wordpress.android.util.crashlogging.EditorCrashLoggingTags.Companion.ACTIVE_EDITOR_TAG
import org.wordpress.android.util.crashlogging.EditorCrashLoggingTags.Companion.GUTENBERG_KIT_FLAG_TAG
import org.wordpress.android.util.crashlogging.EditorCrashLoggingTags.Editor

@ExperimentalCoroutinesApi
@RunWith(MockitoJUnitRunner.Silent::class)
class EditorCrashLoggingTagsTest : BaseUnitTest() {
    @Mock private lateinit var appConfig: AppConfig
    @Mock private lateinit var gutenbergKitFeature: GutenbergKitFeature

    private val featureFlagUpdates = MutableStateFlow(0)

    private lateinit var tags: EditorCrashLoggingTags

    @Before
    fun setUp() {
        whenever(appConfig.featureFlagUpdates).thenReturn(featureFlagUpdates)
        whenever(appConfig.hasLoadedStoredFeatureFlags()).thenReturn(true)
        whenever(gutenbergKitFeature.isEnabled()).thenReturn(false)
        tags = EditorCrashLoggingTags(appConfig, gutenbergKitFeature)
    }

    @Test
    fun `flag tag is unknown until the stored flags load`() = runTest {
        whenever(appConfig.hasLoadedStoredFeatureFlags()).thenReturn(false)
        assertThat(tags.tags.first()[GUTENBERG_KIT_FLAG_TAG]).isEqualTo("unknown")

        whenever(appConfig.hasLoadedStoredFeatureFlags()).thenReturn(true)
        whenever(gutenbergKitFeature.isEnabled()).thenReturn(true)
        featureFlagUpdates.value = 1
        assertThat(tags.tags.first()[GUTENBERG_KIT_FLAG_TAG]).isEqualTo("true")
    }

    @Test
    fun `tags report the flag and no editor by default`() = runTest {
        assertThat(tags.tags.first()).isEqualTo(
            mapOf(GUTENBERG_KIT_FLAG_TAG to "false", ACTIVE_EDITOR_TAG to "none")
        )
    }

    @Test
    fun `flag tag follows the flag when flags reload`() = runTest {
        whenever(gutenbergKitFeature.isEnabled()).thenReturn(true)
        featureFlagUpdates.value = 1

        assertThat(tags.tags.first()[GUTENBERG_KIT_FLAG_TAG]).isEqualTo("true")
    }

    @Test
    fun `editor tag is set while an editor is open and cleared when it closes`() = runTest {
        val editor = Any()

        tags.onEditorOpened(editor, Editor.GUTENBERG_KIT)
        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("gutenberg_kit")

        tags.onEditorClosed(editor)
        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("none")
    }

    @Test
    fun `closing an older editor keeps the newer editor's tag`() = runTest {
        val oldEditor = Any()
        val newEditor = Any()

        tags.onEditorOpened(oldEditor, Editor.CLASSIC)
        tags.onEditorOpened(newEditor, Editor.GUTENBERG)
        tags.onEditorClosed(oldEditor)

        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("gutenberg")
    }

    @Test
    fun `closing a stacked editor restores the editor beneath it`() = runTest {
        val bottomEditor = Any()
        val topEditor = Any()

        tags.onEditorOpened(bottomEditor, Editor.GUTENBERG_KIT)
        tags.onEditorOpened(topEditor, Editor.GUTENBERG)
        tags.onEditorClosed(topEditor)

        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("gutenberg_kit")
    }

    @Test
    fun `opening again for the same owner replaces its editor`() = runTest {
        val editor = Any()

        tags.onEditorOpened(editor, Editor.GUTENBERG_OR_CLASSIC)
        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("gutenberg_or_classic")

        tags.onEditorOpened(editor, Editor.CLASSIC)
        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("classic")

        tags.onEditorClosed(editor)
        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("none")
    }

    @Test
    fun `a config change closes the old screen and tags the recreated one`() = runTest {
        val oldScreen = Any()
        val newScreen = Any()

        tags.onEditorOpened(oldScreen, Editor.GUTENBERG_KIT)
        tags.onEditorClosed(oldScreen)
        tags.onEditorOpened(newScreen, Editor.GUTENBERG_KIT)
        tags.onEditorClosed(newScreen)

        assertThat(tags.tags.first()[ACTIVE_EDITOR_TAG]).isEqualTo("none")
    }
}
