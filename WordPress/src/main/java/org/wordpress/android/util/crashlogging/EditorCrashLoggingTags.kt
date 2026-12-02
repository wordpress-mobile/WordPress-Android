package org.wordpress.android.util.crashlogging

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.wordpress.android.util.config.AppConfig
import org.wordpress.android.util.config.GutenbergKitFeature
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Crash logging tags that split crashes and ANRs by the GutenbergKit rollout cohort and by the editor
 * open at the time.
 */
@Singleton
class EditorCrashLoggingTags @Inject constructor(
    appConfig: AppConfig,
    gutenbergKitFeature: GutenbergKitFeature,
) {
    // Values match the `editor` property of the editor session and post upload Tracks events.
    enum class Editor(val tagValue: String) {
        GUTENBERG_KIT("gutenberg_kit"),
        GUTENBERG("gutenberg"),
        CLASSIC("classic"),
    }

    private data class OpenEditor(val ownerId: Int, val editor: Editor)

    private val openEditor = MutableStateFlow<OpenEditor?>(null)

    // Re-read the flag each time flags load or refresh, so the tag follows the stored value.
    private val gutenbergKitFlag = appConfig.featureFlagUpdates
        .map { gutenbergKitFeature.isEnabled() }
        .distinctUntilChanged()

    val tags: Flow<Map<String, String>> = combine(gutenbergKitFlag, openEditor) { isFlagEnabled, open ->
        mapOf(
            GUTENBERG_KIT_FLAG_TAG to isFlagEnabled.toString(),
            ACTIVE_EDITOR_TAG to (open?.editor?.tagValue ?: NO_EDITOR),
        )
    }.distinctUntilChanged()

    /** Call when an editor screen is created. [owner] identifies the screen so it can clear only its own tag. */
    fun onEditorOpened(owner: Any, editor: Editor) {
        openEditor.value = OpenEditor(System.identityHashCode(owner), editor)
    }

    /**
     * Call when an editor screen is destroyed. Editors that restart open the new screen before the old one is
     * destroyed, so this only clears the tag when [owner] is still the latest editor opened.
     */
    fun onEditorClosed(owner: Any) {
        val current = openEditor.value
        if (current?.ownerId == System.identityHashCode(owner)) {
            openEditor.compareAndSet(current, null)
        }
    }

    companion object {
        const val GUTENBERG_KIT_FLAG_TAG = "gutenberg_kit.flag"
        const val ACTIVE_EDITOR_TAG = "editor.active"
        const val NO_EDITOR = "none"
    }
}
