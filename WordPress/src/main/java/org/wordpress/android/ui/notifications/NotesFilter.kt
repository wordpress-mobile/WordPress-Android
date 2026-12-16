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

/** The note's subject followed by its comment snippet, which is what the list shows and search matches */
val Note.searchableText: String
    get() = listOfNotNull(subject?.optString("text"), commentSubject).joinToString(" ")

/** A blank query matches everything; otherwise a case-insensitive match on [searchableText] */
fun Note.matchesQuery(query: String): Boolean =
    query.isBlank() || searchableText.contains(query.trim(), ignoreCase = true)

/** The notes [filter] and [query] select, newest first, as the list shows them */
@JvmOverloads
fun buildFilteredNotesList(notes: List<Note>, filter: Filter, query: String = ""): ArrayList<Note> =
    ArrayList(notes.filter { it.matches(filter) && it.matchesQuery(query) }.sortedByDescending { it.timestamp })
