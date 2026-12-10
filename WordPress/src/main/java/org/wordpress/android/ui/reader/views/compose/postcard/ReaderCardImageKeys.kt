package org.wordpress.android.ui.reader.views.compose.postcard

import androidx.collection.LruCache
import coil.memory.MemoryCache

/**
 * The memory cache key of each featured image's card copy, by the image's source URL, so a post's hero can show that
 * copy at once while its own, larger one loads. The key is the one Coil saved the image under, so it carries the
 * card's size and crop. By image rather than by post, since a post's rows in different streams can disagree on it.
 */
object ReaderCardImageKeys {
    private const val MAX_KEYS = 200

    private val keys = LruCache<String, MemoryCache.Key>(MAX_KEYS)

    fun put(sourceUrl: String?, key: MemoryCache.Key?) {
        if (sourceUrl != null && key != null) keys.put(sourceUrl, key)
    }

    fun get(sourceUrl: String): MemoryCache.Key? = keys[sourceUrl]
}
