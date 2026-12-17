package org.wordpress.android.ui.reader

import androidx.fragment.app.Fragment
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.reader.ReaderActivityLauncher.OpenUrlType
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.utils.ReaderUtils

/**
 * Handles the navigation events that [org.wordpress.android.ui.reader.discover.ReaderPostCardActionsHandler] sends
 * for a post's actions, the same in every Reader screen that shows posts. Returns false for any other event, which
 * the screen handles itself.
 */
fun Fragment.handleCommonReaderNavigationEvent(
    event: ReaderNavigationEvents,
    source: String,
    readerTracker: ReaderTracker,
): Boolean {
    when (event) {
        is ReaderNavigationEvents.SharePost -> ReaderActivityLauncher.sharePost(requireContext(), event.post)

        is ReaderNavigationEvents.ShowBlogPreview -> ReaderActivityLauncher.showReaderBlogOrFeedPreview(
            requireContext(),
            event.siteId,
            event.feedId,
            event.isFollowed,
            source,
            readerTracker
        )

        is ReaderNavigationEvents.ShowReportPost -> ReaderActivityLauncher.openUrl(
            requireActivity(),
            ReaderUtils.getReportPostUrl(event.url),
            OpenUrlType.INTERNAL
        )

        is ReaderNavigationEvents.ShowReportUser -> ReaderActivityLauncher.openUrl(
            requireActivity(),
            ReaderUtils.getReportUserUrl(event.url, event.authorId),
            OpenUrlType.INTERNAL
        )

        is ReaderNavigationEvents.ShowSitePickerForResult ->
            ActivityLauncher.showSitePickerForResult(this, event.preselectedSite, event.mode)

        is ReaderNavigationEvents.OpenEditorForReblog ->
            ActivityLauncher.openEditorForReblog(requireActivity(), event.site, event.post, event.source)

        is ReaderNavigationEvents.ShowNoSitesToReblog -> ReaderActivityLauncher.showNoSiteToReblog(requireActivity())

        is ReaderNavigationEvents.ShowBookmarkedTab -> ActivityLauncher.viewSavedPostsListInReader(requireActivity())

        is ReaderNavigationEvents.ShowLoginRequiredBottomSheet -> ReaderLoginRequiredBottomSheetFragment.newInstance()
            .show(childFragmentManager, ReaderLoginRequiredBottomSheetFragment.TAG)

        else -> return false
    }
    return true
}
