package org.wordpress.android.ui.notifications

import org.wordpress.android.models.Note

enum class Filter(val value: String) {
    ALL("all"),
    COMMENT("comment"),
    FOLLOW("follow"),
    LIKE("like"),
    UNREAD("unread");
}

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
