package org.wordpress.android.ui.reader.views.compose.postcard

import androidx.collection.LruCache
import coil.memory.MemoryCache
import org.wordpress.android.ui.reader.models.ReaderBlogIdPostId

/**
 * The memory cache key of each post's card image, so the post's hero can show that image at once while its own,
 * larger one loads. The key is the one Coil saved the image under, so it carries the card's size and crop.
 */
object ReaderCardImageKeys {
    private const val MAX_KEYS = 200

    private val keys = LruCache<ReaderBlogIdPostId, MemoryCache.Key>(MAX_KEYS)

    fun put(blogId: Long, postId: Long, key: MemoryCache.Key?) {
        key?.let { keys.put(ReaderBlogIdPostId(blogId, postId), it) }
    }

    fun get(blogId: Long, postId: Long): MemoryCache.Key? = keys[ReaderBlogIdPostId(blogId, postId)]
}
