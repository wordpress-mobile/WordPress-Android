package org.wordpress.android.ui.notifications

import org.wordpress.android.models.Note
import org.wordpress.android.ui.notifications.adapters.Filter

fun Note.matches(filter: Filter): Boolean = when (filter) {
    Filter.ALL -> true
    Filter.COMMENT -> isCommentType
    Filter.FOLLOW -> isFollowType
    Filter.UNREAD -> isUnread
    Filter.LIKE -> isLikeType
}

/** The notes [filter] selects, newest first, as the list shows them */
fun buildFilteredNotesList(notes: List<Note>, filter: Filter): ArrayList<Note> =
    ArrayList(notes.filter { it.matches(filter) }.sortedByDescending { it.timestamp })
