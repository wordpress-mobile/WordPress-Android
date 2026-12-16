package org.wordpress.android.ui.notifications.utils

import android.text.SpannableStringBuilder
import android.widget.TextView
import org.json.JSONObject
import org.wordpress.android.fluxc.tools.FormattableContent
import org.wordpress.android.fluxc.tools.FormattableContentMapper
import org.wordpress.android.fluxc.tools.FormattableRange
import org.wordpress.android.models.Note
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Injectable wrapper around NotificationsUtils.
 *
 * NotificationsUtils interface is consisted of static methods, which make the client code difficult to test/mock.
 * Main purpose of this wrapper is to make testing easier.
 *
 */
@Singleton
class NotificationsUtilsWrapper @Inject constructor(private val formattableContentMapper: FormattableContentMapper) {
    fun getSpannableContentForRanges(subject: FormattableContent?): SpannableStringBuilder =
        getSpannableContentForRanges(subject, isFooter = false)

    /** Without a click listener: the caller turns the spans into links, or leaves them as styling */
    fun getSpannableContentForRanges(
        formattableContent: FormattableContent?,
        isFooter: Boolean
    ): SpannableStringBuilder = NotificationsUtils.getSpannableContentForRanges(formattableContent, null, isFooter, null)

    fun getSpannableContentForRanges(subject: JSONObject): SpannableStringBuilder =
        NotificationsUtils.getSpannableContentForRanges(formattableContentMapper, subject, false)

    fun getSpannableContentForRanges(
        formattableContent: FormattableContent?,
        textView: TextView,
        clickHandler: (FormattableRange) -> Unit,
        isFooter: Boolean
    ): SpannableStringBuilder = NotificationsUtils.getSpannableContentForRanges(
        formattableContent,
        textView, clickHandler, isFooter
    )

    fun mapJsonToFormattableContent(blockObject: JSONObject): FormattableContent = NotificationsUtils
        .mapJsonToFormattableContent(formattableContentMapper, blockObject)

    fun getNoteById(noteId: String): Note? = NotificationsUtils.getNoteById(noteId)
}
