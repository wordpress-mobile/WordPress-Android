package org.wordpress.android.ui.notifications.adapters

/**
 * The list's filters. This stays in the `adapters` package, where it began, because the detail screen's intent
 * carries it as a Serializable: a detail restored from Recents after an update must still find the class.
 */
enum class Filter(val value: String) {
    ALL("all"),
    COMMENT("comment"),
    FOLLOW("follow"),
    LIKE("like"),
    UNREAD("unread");
}
