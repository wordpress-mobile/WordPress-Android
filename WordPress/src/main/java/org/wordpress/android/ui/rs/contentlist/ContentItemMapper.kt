package org.wordpress.android.ui.rs.contentlist

import org.wordpress.android.R
import org.wordpress.android.ui.rs.RsDateFormatter
import org.wordpress.android.ui.rs.toLabel
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.HtmlUtils
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_api.PostCommentStatus
import uniffi.wp_api.PostStatus
import uniffi.wp_mobile.FullEntityAnyPostWithEditContext
import uniffi.wp_mobile.PostItemState
import java.util.Date

/** The post a row holds, or null for a row that has no data yet. */
fun PostItemState.cachedPostOrNull(): AnyPostWithEditContext? = when (this) {
    is PostItemState.Fresh -> data.data
    is PostItemState.Stale -> data.data
    is PostItemState.FetchingWithData -> data.data
    is PostItemState.FailedWithData -> data.data
    is PostItemState.Missing,
    is PostItemState.Fetching,
    is PostItemState.Failed -> null
}

/**
 * Maps one row of an rs collection onto [ContentItemUiModel]. Rows without data yet map to a
 * placeholder or error row carrying only [remoteId]. [showStatus] is set while searching, where
 * results mix statuses. [modifiedDateFormat] is set for lists sorted by modified date: rows then
 * show and group by that date, wrapped in the format (e.g. "Modified: %s").
 */
fun <A : RsMenuAction> PostItemState.toContentItemUiModel(
    remoteId: Long,
    nowLabel: String,
    showStatus: Boolean = false,
    modifiedDateFormat: String? = null
): ContentItemUiModel<A> = when (this) {
    is PostItemState.Fresh -> data.toContentItemUiModel(showStatus, nowLabel, modifiedDateFormat)
    is PostItemState.Stale -> data.toContentItemUiModel(showStatus, nowLabel, modifiedDateFormat)
    is PostItemState.FetchingWithData ->
        data.toContentItemUiModel(showStatus, nowLabel, modifiedDateFormat, ContentDisplayState.FETCHING_WITH_DATA)
    is PostItemState.FailedWithData ->
        data.toContentItemUiModel(showStatus, nowLabel, modifiedDateFormat, ContentDisplayState.FAILED_WITH_DATA)
    is PostItemState.Missing,
    is PostItemState.Fetching -> blankItem(remoteId, ContentDisplayState.PLACEHOLDER)
    is PostItemState.Failed -> blankItem(remoteId, ContentDisplayState.ERROR)
}

private fun <A : RsMenuAction> blankItem(remoteId: Long, displayState: ContentDisplayState) =
    ContentItemUiModel<A>(
        remoteId = remoteId,
        title = "",
        excerpt = "",
        date = "",
        displayState = displayState
    )

private fun <A : RsMenuAction> FullEntityAnyPostWithEditContext.toContentItemUiModel(
    showStatus: Boolean,
    nowLabel: String,
    modifiedDateFormat: String?,
    displayState: ContentDisplayState = ContentDisplayState.NORMAL
): ContentItemUiModel<A> {
    val item: AnyPostWithEditContext = data
    val displayDate = if (modifiedDateFormat != null) item.modifiedGmt else item.dateGmt
    return ContentItemUiModel(
        remoteId = item.id,
        title = item.title?.raw?.takeIf { it.isNotBlank() }
            ?: item.title?.rendered
            ?: "",
        excerpt = (
            item.excerpt?.raw?.takeIf { it.isNotBlank() }
                ?: item.excerpt?.rendered
                ?: ""
            ).let { HtmlUtils.fastStripHtml(it).trim() },
        date = formatRowDate(displayDate, nowLabel, item.status is PostStatus.Future, modifiedDateFormat),
        dateGmtMillis = displayDate.time,
        parentId = item.parent ?: 0L,
        lastModified = DateTimeUtils.iso8601UTCFromDate(item.modifiedGmt),
        link = item.link,
        hasPassword = !item.password.isNullOrEmpty(),
        commentsOpen = item.commentStatus is PostCommentStatus.Open,
        status = item.status,
        statusLabelResId = if (showStatus) item.status.toLabel() else 0,
        authorId = item.author ?: 0L,
        featuredImageId = item.featuredMedia ?: 0L,
        badges = buildList {
            if (item.status is PostStatus.Private) {
                add(R.string.post_status_post_private)
            }
            if (item.status is PostStatus.Pending) {
                add(R.string.post_status_pending_review)
            }
            // Pages have no sticky flag, so this is inert for them.
            if (item.sticky == true) {
                add(R.string.post_status_sticky)
            }
        },
        displayState = displayState
    )
}

private fun formatRowDate(date: Date, nowLabel: String, isScheduled: Boolean, modifiedDateFormat: String?): String {
    val formatted = RsDateFormatter.format(date, nowLabel, isScheduled)
    return modifiedDateFormat?.format(formatted) ?: formatted
}
