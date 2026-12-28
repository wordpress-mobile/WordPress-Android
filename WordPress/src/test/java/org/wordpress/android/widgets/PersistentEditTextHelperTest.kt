package org.wordpress.android.widgets

import android.content.Context
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PersistentEditTextHelperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val editText = EditText(context).apply { id = EDIT_TEXT_ID }
    private val helper = PersistentEditTextHelper(context).apply { uniqueId = "comment-1" }

    init {
        FrameLayout(context).addView(editText)
    }

    @Test
    fun `loadString restores the saved text and moves the cursor to its end`() {
        editText.setText("draft")
        helper.saveString(editText)
        editText.setText("")

        helper.loadString(editText)

        assertThat(editText.text.toString()).isEqualTo("draft")
        assertThat(editText.selectionStart).isEqualTo("draft".length)
    }

    @Test
    fun `drafts with different unique ids are kept apart`() {
        editText.setText("draft")
        helper.saveString(editText)
        editText.setText("")
        val otherHelper = PersistentEditTextHelper(context).apply { uniqueId = "comment-2" }

        otherHelper.loadString(editText)

        assertThat(editText.text.toString()).isEmpty()
    }

    @Test
    fun `clearSavedText deletes the saved text`() {
        editText.setText("draft")
        helper.saveString(editText)
        editText.setText("")

        helper.clearSavedText(editText)
        helper.loadString(editText)

        assertThat(editText.text.toString()).isEmpty()
    }

    companion object {
        private const val EDIT_TEXT_ID = 42
    }
}
