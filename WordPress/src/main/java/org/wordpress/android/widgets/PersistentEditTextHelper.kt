package org.wordpress.android.widgets

import android.content.Context
import android.view.View
import android.widget.EditText
import org.wordpress.android.datasets.PersistentEditTextDatabase

/**
 * Saves and restores an [EditText]'s text, keyed by its view path and [uniqueId].
 * Formerly the PersistentEditText library.
 */
class PersistentEditTextHelper(context: Context) {
    private val database = PersistentEditTextDatabase(context)

    /**
     * Tells apart EditTexts that share the same layout path and id, for instance the same fragment
     * showing different content.
     */
    var uniqueId: String? = null

    fun loadString(editText: EditText) {
        val text = database.get(getViewPathId(editText) + uniqueId, "")
        if (text.isNotEmpty()) {
            editText.setText(text)
            editText.setSelection(text.length)
        }
    }

    fun saveString(editText: EditText) {
        val text = editText.text ?: return
        database.put(getViewPathId(editText) + uniqueId, text.toString())
    }

    fun clearSavedText(view: View) {
        database.remove(getViewPathId(view) + uniqueId)
    }

    private fun getViewPathId(view: View): String {
        val path = StringBuilder()
        var currentView = view
        while (true) {
            val parent = currentView.parent as? View ?: break
            path.append(currentView.id)
            currentView = parent
        }
        return path.toString()
    }
}
