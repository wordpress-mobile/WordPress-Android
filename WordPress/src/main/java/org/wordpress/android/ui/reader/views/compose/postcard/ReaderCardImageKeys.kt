package org.wordpress.android.ui.reader.views.compose.postcard

import coil.memory.MemoryCache

/**
 * The memory cache key of each post's card image, so the post's hero can show that image at once while its own,
 * larger one loads. The key is the one Coil saved the image under, so it carries the card's size and crop.
 */
object ReaderCardImageKeys {
    private const val MAX_KEYS = 200

    private val keys = object : LinkedHashMap<String, MemoryCache.Key>(MAX_KEYS, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MemoryCache.Key>?) = size > MAX_KEYS
    }

    fun put(blogId: Long, postId: Long, key: MemoryCache.Key?) {
        key ?: return
        synchronized(keys) { keys[id(blogId, postId)] = key }
    }

    fun get(blogId: Long, postId: Long): MemoryCache.Key? = synchronized(keys) { keys[id(blogId, postId)] }

    private fun id(blogId: Long, postId: Long) = "$blogId:$postId"
}

private const val LOAD_FACTOR = 0.75f
