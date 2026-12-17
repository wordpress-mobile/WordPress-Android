package org.wordpress.android.ui.notifications.detail

import org.wordpress.android.ui.notifications.blocks.NoteBlockClickableSpan

/** Where the detail's taps go */
class NoteBlockActions(
    /** A link in a block's text, or a footer or button standing in for one */
    val onSpanClick: (NoteBlockClickableSpan) -> Unit,
    /** The header row, which opens what the note is about */
    val onHeaderClick: () -> Unit,
    /** A comment's text, which opens the post's comments */
    val onCommentClick: () -> Unit,
    /** An avatar, a comment's site or a pingback's source */
    val onSiteClick: (SiteTarget) -> Unit,
)
