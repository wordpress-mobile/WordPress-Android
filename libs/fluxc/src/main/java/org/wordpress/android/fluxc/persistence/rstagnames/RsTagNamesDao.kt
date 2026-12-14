package org.wordpress.android.fluxc.persistence.rstagnames

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Tag names the wordpress-rs post lists looked up, kept so a post can be opened offline. Names are stored
 * as wp/v2 returns them (HTML-encoded), separate from FluxC's `TermModel`, whose clients disagree on that.
 */
@Dao
interface RsTagNamesDao {
    /** [siteUrl] guards against a reused local site id handing one site's names to another. */
    @Query(
        "SELECT * FROM RsTagNames WHERE localSiteId = :localSiteId AND siteUrl = :siteUrl " +
            "AND remoteTermId IN (:remoteTermIds)"
    )
    suspend fun getTagNames(
        localSiteId: Int,
        siteUrl: String,
        remoteTermIds: List<Long>
    ): List<RsTagNameEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tagNames: List<RsTagNameEntity>)

    @Query("DELETE FROM RsTagNames")
    suspend fun clear()

    @Entity(
        tableName = "RsTagNames",
        primaryKeys = ["localSiteId", "remoteTermId"]
    )
    data class RsTagNameEntity(
        val localSiteId: Int,
        val remoteTermId: Long,
        val siteUrl: String,
        val name: String,
    )
}
