package org.wordpress.android.ui.reader.utils

import com.wordpress.rest.RestRequest.ErrorListener
import com.wordpress.rest.RestRequest.Listener
import org.json.JSONArray
import org.json.JSONObject
import org.wordpress.android.WordPress
import org.wordpress.android.models.ReaderPost
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

const val ANDROID_READER_SOURCE_PARAMETER_VALUE = "reader-android"

class PostSeenStatusApiCallsProvider @Inject constructor() {
    /** Returns whether the server marked the post as seen */
    suspend fun markPostAsSeen(post: ReaderPost): Boolean = suspendCoroutine { cont ->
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

        val listener = Listener { responseJson ->
            cont.resume(responseJson?.optBoolean("status", false) == true)
        }
        val errorListener = ErrorListener { cont.resume(false) }
        WordPress.getRestClientUtilsV2().post(endpoint, requestJson, null, listener, errorListener)
    }
}
