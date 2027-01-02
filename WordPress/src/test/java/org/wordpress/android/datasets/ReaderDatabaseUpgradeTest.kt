package org.wordpress.android.datasets

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ReaderDatabaseUpgradeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var readerDatabase: ReaderDatabase? = null

    @After
    fun tearDown() {
        readerDatabase?.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `upgrade from 157 removes only the posts of feeds with a gap marker`() {
        createVersion157Database { db ->
            db.insertPost("cats-1", tagName = "cats", tagType = 1)
            db.insertPost("cats-2", tagName = "Cats", tagType = 1, hasGapMarker = true)
            db.insertPost("cats-other-type", tagName = "cats", tagType = 2)
            db.insertPost("dogs-1", tagName = "dogs", tagType = 1)
            db.insertPost("untagged", tagName = "", tagType = 0)
        }

        val db = upgrade()

        assertThat(db.version).isGreaterThanOrEqualTo(158)
        assertThat(db.postIds()).containsExactlyInAnyOrder("cats-other-type", "dogs-1", "untagged")
    }

    @Test
    fun `upgrade from 157 keeps the posts when the table has no gap marker column`() {
        createVersion157Database(withGapMarkerColumn = false) { db ->
            db.execSQL("INSERT INTO tbl_posts (pseudo_id, tag_name, tag_type) VALUES ('cats-1', 'cats', 1)")
        }

        val db = upgrade()

        assertThat(db.version).isGreaterThanOrEqualTo(158)
        assertThat(db.postIds()).containsExactly("cats-1")
    }

    /**
     * CMM-3108: the 157 to 158 step compared every post with every other post of the same tag name. Untagged posts
     * all share an empty one, so the app froze when thousands of them were stored.
     */
    @Test
    fun `upgrade from 157 is fast with thousands of posts under one tag name`() {
        createVersion157Database { db ->
            db.execSQL(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $MANY_POSTS)"
                        + " INSERT INTO tbl_posts (pseudo_id, tag_name, tag_type) SELECT 'post' || i, '', 0 FROM n"
            )
        }

        val duration = measureTime { upgrade() }

        assertThat(duration).isLessThan(MAX_UPGRADE_DURATION)
        val postCount = DatabaseUtils.queryNumEntries(readerDatabase!!.readableDatabase, "tbl_posts")
        assertThat(postCount).isEqualTo(MANY_POSTS.toLong())
    }

    private fun upgrade(): SQLiteDatabase = ReaderDatabase(context).also { readerDatabase = it }.writableDatabase

    /**
     * Creates a version 157 database with only what the step to 158 reads: `tbl_posts`, with some of its columns.
     * Opening it runs every later step too, so a step that changes another table needs that table created here.
     */
    private fun createVersion157Database(withGapMarkerColumn: Boolean = true, insertPosts: (SQLiteDatabase) -> Unit) {
        context.openOrCreateDatabase(DB_NAME, Context.MODE_PRIVATE, null).use { db ->
            val gapMarkerColumn = if (withGapMarkerColumn) "has_gap_marker INTEGER DEFAULT 0," else ""
            db.execSQL(
                "CREATE TABLE tbl_posts (pseudo_id TEXT NOT NULL, tag_name TEXT NOT NULL COLLATE NOCASE,"
                        + " tag_type INTEGER DEFAULT 0, $gapMarkerColumn PRIMARY KEY (pseudo_id, tag_name, tag_type))"
            )
            db.execSQL("CREATE INDEX idx_posts_tag_name ON tbl_posts(tag_name)")
            insertPosts(db)
            db.version = 157
        }
    }

    private fun SQLiteDatabase.insertPost(
        pseudoId: String,
        tagName: String,
        tagType: Int,
        hasGapMarker: Boolean = false
    ) = execSQL(
        "INSERT INTO tbl_posts (pseudo_id, tag_name, tag_type, has_gap_marker) VALUES (?, ?, ?, ?)",
        arrayOf<Any>(pseudoId, tagName, tagType, if (hasGapMarker) 1 else 0)
    )

    private fun SQLiteDatabase.postIds(): List<String> =
        rawQuery("SELECT pseudo_id FROM tbl_posts", null).use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toList()
        }

    companion object {
        private const val DB_NAME = "wpreader.db"
        private const val MANY_POSTS = 20_000
        private val MAX_UPGRADE_DURATION = 3.seconds
    }
}
