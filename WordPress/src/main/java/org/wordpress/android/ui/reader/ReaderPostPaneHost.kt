package org.wordpress.android.ui.reader

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.fragment.app.Fragment
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState

/** Shows posts in a pane beside the feed when the window is wide enough, rather than in their own screen */
interface ReaderPostPaneHost {
    /** Shows the post in the pane and returns true, or returns false when there's no pane to show it in */
    fun openPostInPane(blogId: Long, postId: Long, isFeed: Boolean): Boolean

    fun closePostPane()

    /** Whether the post is the one showing in the pane; it reads snapshot state, so composition follows it */
    fun isOpenInPane(blogId: Long, postId: Long): Boolean

    /** Rebuilds the pane's post at [readingPosition], as the post pager rebuilds its pages, e.g. for a new theme */
    fun recreatePostPane(readingPosition: Bundle?)

    /** Tells the feed that the pane's post changed something it shows, such as blocking the post's site */
    fun onPanePostChanged()

    /**
     * Returns true the first time it's called for the post opened in the pane, so its web view fallback is counted
     * once per open, as the open is
     */
    fun markFallbackTracked(): Boolean
}

/** The pane host this fragment is nested in, if any */
fun Fragment.findPostPaneHost(): ReaderPostPaneHost? =
    generateSequence(parentFragment) { it.parentFragment }.filterIsInstance<ReaderPostPaneHost>().firstOrNull()

/** The pane host of the feed being drawn, so the feed's cards can show which post is open beside it */
val LocalReaderPostPaneHost = staticCompositionLocalOf<ReaderPostPaneHost?> { null }

/** Whether this card's post is open in the pane beside the feed */
@Composable
fun ReaderPostUiState.isOpenInPane() = LocalReaderPostPaneHost.current?.isOpenInPane(blogId, postId) == true

/** Opens the post in the pane beside the feed when there's one, else calls [launchScreen] to open it on its own */
fun Fragment.openPostInPaneOr(blogId: Long, postId: Long, isFeed: Boolean = false, launchScreen: () -> Unit) {
    if (findPostPaneHost()?.openPostInPane(blogId, postId, isFeed) != true) launchScreen()
}
