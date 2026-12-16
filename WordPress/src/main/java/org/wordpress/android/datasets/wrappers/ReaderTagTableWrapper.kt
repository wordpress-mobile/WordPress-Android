package org.wordpress.android.datasets.wrappers

import dagger.Reusable
import org.wordpress.android.datasets.ReaderTagTable
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.models.ReaderTagList
import javax.inject.Inject

@Reusable
class ReaderTagTableWrapper @Inject constructor() {
    fun shouldAutoUpdateTag(readerTag: ReaderTag): Boolean =
        ReaderTagTable.shouldAutoUpdateTag(readerTag)

    fun setTagLastUpdated(tag: ReaderTag) = ReaderTagTable.setTagLastUpdated(tag)

    fun getFollowedTags(): ReaderTagList = ReaderTagTable.getFollowedTags()

    /** Whether the tags have been fetched, since a fetch saves the default tags along with the followed ones */
    fun hasFetchedTags(): Boolean = ReaderTagTable.getDefaultTags().isNotEmpty()

    fun clearTagLastUpdated(readerTag: ReaderTag) = ReaderTagTable.clearTagLastUpdated(readerTag)

    fun addOrUpdateTag(readerTag: ReaderTag) = ReaderTagTable.addOrUpdateTag(readerTag)

    fun getBookmarkTags(): ReaderTagList? = ReaderTagTable.getBookmarkTags()
}
