package org.wordpress.android.ui.reader

import android.os.Bundle
import androidx.fragment.app.Fragment

/** Shows posts in a pane beside the feed when the window is wide enough, rather than in their own screen */
interface ReaderPostPaneHost {
    /** Shows the post in the pane and returns true, or returns false when there's no pane to show it in */
    fun openPostInPane(blogId: Long, postId: Long, isFeed: Boolean): Boolean

    fun closePostPane()

    /** Rebuilds the pane's post at [readingPosition], as the post pager rebuilds its pages, e.g. for a new theme */
    fun recreatePostPane(readingPosition: Bundle?)

    /** Tells the feed that the pane's post changed something it shows, such as blocking the post's site */
    fun onPanePostChanged()
}

/** The pane host this fragment is nested in, if any */
fun Fragment.findPostPaneHost(): ReaderPostPaneHost? =
    generateSequence(parentFragment) { it.parentFragment }.filterIsInstance<ReaderPostPaneHost>().firstOrNull()

/** Opens the post in the pane beside the feed when there's one, else calls [launchScreen] to open it on its own */
fun Fragment.openPostInPaneOr(blogId: Long, postId: Long, isFeed: Boolean = false, launchScreen: () -> Unit) {
    if (findPostPaneHost()?.openPostInPane(blogId, postId, isFeed) != true) launchScreen()
}
