package org.wordpress.android.ui.reader.actions

/**
 * Listener and result types shared by the Reader's network requests
 */
object ReaderActions {
    /*
     * result when updating data (getting latest posts or comments for a post, etc.)
     */
    enum class UpdateResult {
        HAS_NEW, // new posts/comments/etc. have been retrieved
        REPLACED, // (posts only) new posts couldn't be joined to the saved ones, so they replaced them
        DEFERRED, // (posts only) new posts couldn't be joined to the saved ones, which are being read, so not saved
        CHANGED, // no new posts/comments, but existing ones have changed
        UNCHANGED, // no new or changed posts/comments
        FAILED; // request failed

        val isNewOrChanged: Boolean
            get() = this == HAS_NEW || this == REPLACED || this == CHANGED
    }

    fun interface UpdateResultListener {
        fun onUpdateResult(result: UpdateResult)
    }
}
