package org.wordpress.android.ui.reader.utils

import org.json.JSONArray
import org.json.JSONObject
import org.wordpress.android.WordPress
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.ui.reader.repository.awaitRestRequest
import javax.inject.Inject

private const val ANDROID_READER_SOURCE_PARAMETER_VALUE = "reader-android"

class PostSeenStatusApiCallsProvider @Inject constructor() {
    /** Returns whether the server marked the post as seen */
    suspend fun markPostAsSeen(post: ReaderPost): Boolean {
        val requestJson = JSONObject()
        val endpoint = if (post.isExternal) {
            requestJson.put("feed_id", post.feedId.toString())
            requestJson.put("feed_item_ids", JSONArray(arrayListOf(post.feedItemId)))
            "/seen-posts/seen/new"
        } else {
            requestJson.put("blog_id", post.blogId.toString())
            requestJson.put("post_ids", JSONArray(arrayListOf(post.postId)))
            "/seen-posts/seen/blog/new"
        }
        requestJson.put("source", ANDROID_READER_SOURCE_PARAMETER_VALUE)

        return awaitRestRequest { listener, errorListener ->
            WordPress.getRestClientUtilsV2().post(endpoint, requestJson, null, listener, errorListener)
        }.response?.optBoolean("status", false) == true
    }
}
