package org.wordpress.android.ui.reader.sources

import org.wordpress.android.models.ReaderTag
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks the tags whose saved posts are being shown somewhere other than the top of their list - a list scrolled
 * down, or the post pager - so newer posts that can't be joined to them don't replace them under the user
 */
@Singleton
class ReaderPostReplaceGate @Inject constructor() {
    // the tag each holder is showing, keyed by the holder
    private val heldTags = ConcurrentHashMap<Any, String>()

    fun hold(holder: Any, tag: ReaderTag) {
        heldTags[holder] = tag.keyString
    }

    fun release(holder: Any) {
        heldTags.remove(holder)
    }

    fun isHeld(tag: ReaderTag) = heldTags.containsValue(tag.keyString)
}
