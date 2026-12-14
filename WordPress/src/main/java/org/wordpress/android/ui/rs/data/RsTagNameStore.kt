package org.wordpress.android.ui.rs.data

import android.database.sqlite.SQLiteException
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao.RsTagNameEntity
import org.wordpress.android.util.AppLog
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tag names kept on the device so a post can be opened while offline. Only read offline: online, names
 * are looked up on the site, so a tag renamed on the web isn't saved back under its old name.
 */
@Singleton
class RsTagNameStore @Inject constructor(
    private val dao: RsTagNamesDao,
) {
    suspend fun save(site: SiteModel, namesById: Map<Long, String>) {
        if (namesById.isEmpty()) return
        val siteUrl = site.url.orEmpty()
        try {
            dao.insert(namesById.map { (id, name) -> RsTagNameEntity(site.id, id, siteUrl, name) })
        } catch (e: SQLiteException) {
            AppLog.e(AppLog.T.POSTS, "Failed to store tag names", e)
        }
    }

    /**
     * The stored names for every id in [tagIds], or null unless all of them are stored: a partial list
     * would drop the missing tags from the post on its next save.
     */
    suspend fun getAll(site: SiteModel, tagIds: List<Long>): Map<Long, String>? {
        if (tagIds.isEmpty()) return emptyMap()
        val stored = try {
            dao.getTagNames(site.id, site.url.orEmpty(), tagIds.distinct())
        } catch (e: SQLiteException) {
            AppLog.e(AppLog.T.POSTS, "Failed to read stored tag names", e)
            return null
        }
        val namesById = stored.associate { it.remoteTermId to it.name }
        return namesById.takeIf { it.keys.containsAll(tagIds) }
    }

    suspend fun clear() = dao.clear()
}
