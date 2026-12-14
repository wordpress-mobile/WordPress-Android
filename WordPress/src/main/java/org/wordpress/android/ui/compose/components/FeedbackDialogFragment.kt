package org.wordpress.android.ui.compose.components

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.compose.theme.AppThemeM3

/**
 * Shows [FeedbackDialog] from View-based screens. A plain fragment rather than a DialogFragment, so the
 * Compose dialog is the only window, and the FragmentManager restores it after a configuration change.
 */
class FeedbackDialogFragment : Fragment() {
    private var isClosing = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val args = requireArguments()
        val message = getString(args.getInt(ARG_MESSAGE_RES))
        val feedbackPrefix = args.getString(ARG_FEEDBACK_PREFIX)
        return ComposeView(requireContext()).apply {
            // The dialog draws in its own window, so this host view needs no space in the layout.
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppThemeM3 {
                    FeedbackDialog(
                        message = message,
                        onDismiss = { close(feedbackPrefix, sendFeedback = false) },
                        onSendFeedback = { close(feedbackPrefix, sendFeedback = true) }
                    )
                }
            }
        }
    }

    private fun close(feedbackPrefix: String?, sendFeedback: Boolean) {
        // The removal runs on a later main-thread pass, so ignore taps that arrive before it does;
        // otherwise a quick double tap could open the feedback form twice.
        if (isClosing) return
        isClosing = true
        if (sendFeedback) {
            ActivityLauncher.viewFeedbackForm(requireContext(), feedbackPrefix)
        }
        parentFragmentManager.beginTransaction().remove(this).commitAllowingStateLoss()
    }

    companion object {
        private const val TAG = "feedback_dialog_fragment"
        private const val ARG_MESSAGE_RES = "message_res"
        private const val ARG_FEEDBACK_PREFIX = "feedback_prefix"

        @JvmStatic
        fun show(activity: FragmentActivity, @StringRes messageRes: Int, feedbackPrefix: String?) {
            val fragmentManager = activity.supportFragmentManager
            if (fragmentManager.isStateSaved || fragmentManager.findFragmentByTag(TAG) != null) return
            val fragment = FeedbackDialogFragment().apply {
                arguments = bundleOf(ARG_MESSAGE_RES to messageRes, ARG_FEEDBACK_PREFIX to feedbackPrefix)
            }
            fragmentManager.beginTransaction().add(android.R.id.content, fragment, TAG).commit()
        }
    }
}
