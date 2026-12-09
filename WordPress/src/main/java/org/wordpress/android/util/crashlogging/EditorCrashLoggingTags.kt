package org.wordpress.android.util.crashlogging

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.wordpress.android.util.config.AppConfig
import org.wordpress.android.util.config.GutenbergKitFeature
import java.lang.ref.WeakReference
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

        // A previous-editor screen that hasn't loaded its post yet, so the editor isn't known.
        GUTENBERG_OR_CLASSIC("gutenberg_or_classic"),
    }

    // Holds the owner weakly so a screen that is never closed can't leak through this singleton.
    private class OpenEditor(owner: Any, val editor: Editor) {
        private val ownerRef = WeakReference(owner)

        fun isOwnedBy(owner: Any) = ownerRef.get() === owner

        val isReleased: Boolean get() = ownerRef.get() == null
    }

    // Open editor screens, oldest first. Editors can stack, so closing one falls back to the one beneath it.
    private val openEditors = MutableStateFlow<List<OpenEditor>>(emptyList())

    // Re-read the flag each time flags load or refresh, so the tag follows the stored value. Before the stored
    // flags load, isEnabled() returns the default, which would count a cohort user's crash as the control's.
    private val gutenbergKitFlag = appConfig.featureFlagUpdates
        .map {
            if (appConfig.hasLoadedStoredFeatureFlags()) gutenbergKitFeature.isEnabled().toString() else UNKNOWN_FLAG
        }
        .distinctUntilChanged()

    val tags: Flow<Map<String, String>> = combine(gutenbergKitFlag, openEditors) { flagValue, open ->
        mapOf(
            GUTENBERG_KIT_FLAG_TAG to flagValue,
            ACTIVE_EDITOR_TAG to (open.lastOrNull()?.editor?.tagValue ?: NO_EDITOR),
        )
    }.distinctUntilChanged()

    /**
     * Call when an editor screen is created. [owner] identifies the screen so it removes only its own entry.
     * Calling again for the same [owner] replaces its editor.
     */
    fun onEditorOpened(owner: Any, editor: Editor) {
        openEditors.update { editors -> editors.withoutOwner(owner) + OpenEditor(owner, editor) }
    }

    /** Call when an editor screen is destroyed, including for a config change, since the new screen re-opens. */
    fun onEditorClosed(owner: Any) {
        openEditors.update { editors -> editors.withoutOwner(owner) }
    }

    private fun List<OpenEditor>.withoutOwner(owner: Any) = filterNot { it.isOwnedBy(owner) || it.isReleased }

    companion object {
        const val GUTENBERG_KIT_FLAG_TAG = "gutenberg_kit.flag"
        const val ACTIVE_EDITOR_TAG = "editor.active"
        const val NO_EDITOR = "none"
        const val UNKNOWN_FLAG = "unknown"
    }
}
