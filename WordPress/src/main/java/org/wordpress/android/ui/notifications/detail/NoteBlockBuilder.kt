package org.wordpress.android.ui.notifications.detail

import android.text.Spannable
import android.text.SpannableStringBuilder
import org.json.JSONException
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.tools.FormattableContent
import org.wordpress.android.fluxc.tools.FormattableRange
import org.wordpress.android.models.Note
import org.wordpress.android.ui.engagement.ListScenarioUtils
import org.wordpress.android.ui.notifications.blocks.BlockType
import org.wordpress.android.ui.notifications.utils.NotificationsUtilsWrapper
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.getMediaOrNull
import org.wordpress.android.util.getMediaUrlOrEmpty
import org.wordpress.android.util.getMetaIdsSiteIdOrZero
import org.wordpress.android.util.getMetaLinksHomeOrEmpty
import org.wordpress.android.util.getMetaTitlesHomeOrEmpty
import org.wordpress.android.util.getMetaTitlesTaglineOrEmpty
import org.wordpress.android.util.getMobileButtonRange
import org.wordpress.android.util.getRangeIdOrZero
import org.wordpress.android.util.getRangeSiteIdOrZero
import org.wordpress.android.util.getRangeUrlOrEmpty
import org.wordpress.android.util.getRangeValueOrEmpty
import org.wordpress.android.util.getTextOrEmpty
import org.wordpress.android.util.isMobileButton
import javax.inject.Inject

/** A note's detail, as the blocks it's drawn from */
data class NoteDetailContent(
    val blocks: List<NoteBlockUiModel>,
    /** Badge notes (achievements) are centred on the screen */
    val isBadge: Boolean,
    val isViewMilestone: Boolean,
)

/** Where a tapped avatar or site leads: the site in the Reader when it has an id, otherwise its URL */
data class SiteTarget(val siteId: Long, val siteUrl: String)

/**
 * One block of a note's detail. The text blocks carry Spannables holding the note's
 * [org.wordpress.android.ui.notifications.blocks.NoteBlockClickableSpan]s, which the screen turns into links.
 */
sealed interface NoteBlockUiModel {
    data class Header(
        val name: String,
        val snippet: String,
        val avatarUrl: String,
        /** Follow notes show the site's icon, which is square, rather than a person's avatar */
        val isSiteIcon: Boolean,
        val isComment: Boolean,
        /** Null when the avatar doesn't lead anywhere */
        val avatarTarget: SiteTarget?,
    ) : NoteBlockUiModel

    data class User(
        val name: String,
        val link: String?,
        val tagline: String?,
        val avatarUrl: String?,
        /** Null when the row doesn't lead anywhere */
        val avatarTarget: SiteTarget?,
    ) : NoteBlockUiModel

    data class CommentUser(
        val name: String,
        val timestamp: Long,
        val siteLabel: String?,
        /** Where the site label leads */
        val site: SiteTarget,
        val avatarUrl: String?,
        /** Null when the avatar doesn't lead anywhere */
        val avatarTarget: SiteTarget?,
        val comment: Spannable,
        /** Images in the comment, drawn after its text */
        val imageUrls: List<String>,
        val isReply: Boolean,
        val status: CommentStatus,
    ) : NoteBlockUiModel

    data class Basic(
        val text: Spannable,
        val imageUrl: String?,
        val videoUrl: String?,
        val isBadge: Boolean,
        /** A view milestone's badge text, drawn large */
        val isHeadline: Boolean,
        /** Set when a view milestone's text is a button rather than a headline */
        val buttonRange: FormattableRange?,
        /** Pingback blocks are drawn as a button leading to [siteUrl] */
        val isPingback: Boolean,
        val siteUrl: String,
    ) : NoteBlockUiModel

    data class Footer(
        val text: Spannable,
        val noticon: String?,
        /** The range the whole footer opens, typed as the note so it opens the right screen */
        val range: FormattableRange?,
        val noteType: String,
    ) : NoteBlockUiModel
}

/** Turns a note's header and body JSON into [NoteBlockUiModel]s */
class NoteBlockBuilder @Inject constructor(
    private val notificationsUtilsWrapper: NotificationsUtilsWrapper,
    private val listScenarioUtils: ListScenarioUtils,
) {
    fun build(note: Note, readSourcePostText: String): NoteDetailContent {
        val blocks = mutableListOf<NoteBlockUiModel>()
        note.header?.let { blocks += header(note, listScenarioUtils.transformToFormattableContentList(it)) }

        val isPingback = isPingback(note)
        var pingbackUrl = ""
        // once a badge block turns up, it and every block after it are drawn as a badge
        var isBadge = false
        val body = note.body
        var index = 0
        while (index < body.length()) {
            try {
                val content = notificationsUtilsWrapper.mapJsonToFormattableContent(body.getJSONObject(index))
                if (content.containsBadge()) {
                    isBadge = true
                }
                val isUserBlock = BlockType.fromString(content.type) == BlockType.USER
                when {
                    isUserBlock && note.isCommentType -> {
                        // the block after a comment's author is the comment itself
                        val comment = if (index + 1 < body.length()) {
                            index++
                            notificationsUtilsWrapper.mapJsonToFormattableContent(body.getJSONObject(index))
                        } else {
                            null
                        }
                        blocks += commentUser(note, content, comment)
                        pingbackUrl = content.getMetaLinksHomeOrEmpty()
                    }
                    isUserBlock -> blocks += user(content)
                    isFooterBlock(note, content) -> blocks += footer(note, content)
                    else -> blocks += basic(content, isBadge, note.isViewMilestoneType, isPingback)
                }
            } catch (e: JSONException) {
                AppLog.e(AppLog.T.NOTIFS, "Invalid note data, could not parse.", e)
            }
            index++
        }

        if (isPingback) {
            // Remove this when we start receiving "Read the source post block" from the backend
            blocks += NoteBlockUiModel.Basic(
                text = SpannableStringBuilder(readSourcePostText),
                imageUrl = null,
                videoUrl = null,
                isBadge = false,
                isHeadline = false,
                buttonRange = null,
                isPingback = true,
                siteUrl = pingbackUrl
            )
        }
        return NoteDetailContent(blocks, isBadge, note.isViewMilestoneType)
    }

    private fun header(note: Note, headers: List<FormattableContent>): NoteBlockUiModel.Header {
        val first = headers.getOrNull(0)
        val siteId = first.getRangeSiteIdOrZero(0)
        val userId = first.getRangeIdOrZero(0)
        val userUrl = first.getRangeUrlOrEmpty(0)
        return NoteBlockUiModel.Header(
            name = notificationsUtilsWrapper.getSpannableContentForRanges(first).toString(),
            snippet = headers.getOrNull(1).getTextOrEmpty(),
            avatarUrl = first.getMediaUrlOrEmpty(0),
            isSiteIcon = note.isFollowType,
            isComment = note.isCommentType,
            avatarTarget = if (userUrl.isNotEmpty() && siteId > 0 && userId > 0) {
                SiteTarget(siteId, userUrl)
            } else {
                null
            }
        )
    }

    private fun user(content: FormattableContent): NoteBlockUiModel.User {
        val userUrl = content.getMetaLinksHomeOrEmpty()
        val blogTitle = content.getMetaTitlesHomeOrEmpty()
        val avatarUrl = content.imageUrl()
        return NoteBlockUiModel.User(
            name = notificationsUtilsWrapper.getSpannableContentForRanges(content).toString(),
            link = when {
                userUrl.isNotEmpty() && blogTitle.isNotEmpty() -> blogTitle
                userUrl.isNotEmpty() -> userUrl
                else -> null
            },
            tagline = content.getMetaTitlesTaglineOrEmpty().takeIf { it.isNotEmpty() },
            avatarUrl = avatarUrl,
            avatarTarget = content.siteTarget().takeIf { avatarUrl != null && userUrl.isNotEmpty() }
        )
    }

    private fun commentUser(
        note: Note,
        content: FormattableContent,
        comment: FormattableContent?
    ): NoteBlockUiModel.CommentUser {
        val siteTitle = content.getMetaTitlesHomeOrEmpty()
        val site = content.siteTarget()
        val siteUrl = site.siteUrl
        val avatarUrl = content.imageUrl()
        val commentText = notificationsUtilsWrapper.getSpannableContentForRanges(comment)
        val imageUrls = removeMediaText(comment, commentText)
        return NoteBlockUiModel.CommentUser(
            name = notificationsUtilsWrapper.getSpannableContentForRanges(content).toString(),
            timestamp = note.timestamp,
            siteLabel = when {
                siteTitle.isNotEmpty() -> siteTitle
                siteUrl.isNotEmpty() -> siteUrl.replace("http://", "").replace("https://", "")
                else -> null
            },
            site = site,
            avatarUrl = avatarUrl,
            avatarTarget = site.takeIf { avatarUrl != null && siteUrl.isNotEmpty() },
            comment = removeDoubleEmptyLines(commentText),
            imageUrls = imageUrls,
            isReply = (comment?.nestLevel ?: 0) > 0,
            status = note.commentStatus
        )
    }

    private fun basic(
        content: FormattableContent,
        isBadge: Boolean,
        isViewMilestone: Boolean,
        isPingback: Boolean
    ): NoteBlockUiModel.Basic {
        val media = content.getMediaOrNull(0)
        return NoteBlockUiModel.Basic(
            text = notificationsUtilsWrapper.getSpannableContentForRanges(content),
            imageUrl = content.imageUrl(),
            videoUrl = media?.url?.takeIf { it.isNotEmpty() && media.type.orEmpty().startsWith("video") },
            isBadge = isBadge,
            isHeadline = isBadge && isViewMilestone,
            buttonRange = if (isViewMilestone && isBadge && content.isMobileButton()) {
                content.getMobileButtonRange()
            } else {
                null
            },
            isPingback = isPingback,
            siteUrl = content.getMetaLinksHomeOrEmpty()
        )
    }

    private fun footer(note: Note, content: FormattableContent) = NoteBlockUiModel.Footer(
        text = notificationsUtilsWrapper.getSpannableContentForRanges(content, isFooter = true),
        noticon = content.getRangeValueOrEmpty(0).takeIf { it.isNotEmpty() },
        range = content.ranges?.lastOrNull(),
        noteType = note.rawType
    )

    private fun FormattableContent.imageUrl(): String? {
        val media = getMediaOrNull(0) ?: return null
        val type = media.type.orEmpty()
        val url = media.url.orEmpty()
        return url.takeIf { it.isNotEmpty() && (type.startsWith("image") || type == BADGE_MEDIA_TYPE) }
    }

    private fun FormattableContent.siteTarget() = SiteTarget(getMetaIdsSiteIdOrZero(), getMetaLinksHomeOrEmpty())

    private fun FormattableContent.containsBadge() = media?.any { it.type == BADGE_MEDIA_TYPE } == true

    /**
     * A comment block holds its reply as its second range when the note is a comment the user replied to,
     * and user-list notes (likes, follows) hold a "and N others" footer as their last, untyped block
     */
    private fun isFooterBlock(note: Note, content: FormattableContent): Boolean = when {
        note.isCommentType -> content.type == null && note.commentReplyId == content.getRangeIdOrZero(1)
        note.isFollowType || note.isLikeType -> content.type == null
        else -> false
    }

    /** A note is a pingback when its subject links both a site and a post */
    private fun isPingback(note: Note): Boolean {
        val ranges = note.subject?.optJSONArray("ranges") ?: return false
        val types = (0 until ranges.length()).mapNotNull { ranges.optJSONObject(it)?.optString("type") }
        return SITE_RANGE in types && POST_RANGE in types
    }

    /**
     * Removes the alt text each media item in [content] covers, which the old inline images replaced, and returns
     * the media URLs. Removing from the end first keeps the earlier indices valid; the link spans shift with it.
     */
    private fun removeMediaText(content: FormattableContent?, builder: SpannableStringBuilder): List<String> {
        val media = content?.media.orEmpty()
        media.mapNotNull { item -> item.indices?.takeIf { it.size == 2 } }
            .sortedByDescending { it[0] }
            .forEach { (start, end) ->
                if (start in 0 until end && end <= builder.length) builder.delete(start, end)
            }
        return media.mapNotNull { item -> item.url?.takeIf { it.isNotEmpty() } }
    }

    /** Lists in comments come with an empty line between items; one is enough */
    private fun removeDoubleEmptyLines(builder: SpannableStringBuilder): Spannable {
        var index = builder.indexOf(DOUBLE_EMPTY_LINE)
        while (index >= 0) {
            builder.replace(index, index + DOUBLE_EMPTY_LINE.length, EMPTY_LINE)
            index = builder.indexOf(DOUBLE_EMPTY_LINE)
        }
        return builder
    }

    private fun SpannableStringBuilder.indexOf(text: String) = toString().indexOf(text)

    companion object {
        private const val BADGE_MEDIA_TYPE = "badge"
        private const val SITE_RANGE = "site"
        private const val POST_RANGE = "post"
        private const val EMPTY_LINE = "\n\t"
        private const val DOUBLE_EMPTY_LINE = "\n\t\n\t"
    }
}
