package org.wordpress.android.fluxc.persistence

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao.RsTagNameEntity

@RunWith(RobolectricTestRunner::class)
class RsTagNamesDaoTest {
    private lateinit var db: WPAndroidDatabase
    private lateinit var dao: RsTagNamesDao

    @Before
    fun createDb() {
        val context = InstrumentationRegistry.getInstrumentation().context
        db = Room.inMemoryDatabaseBuilder(context, WPAndroidDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.rsTagNamesDao()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun `returns only the requested names for the site`(): Unit = runBlocking {
        dao.insert(listOf(tag(1, "One"), tag(2, "Two"), tag(3, "Three")))

        val names = dao.getTagNames(SITE_ID, SITE_URL, listOf(1, 3, 99))

        assertThat(names.map { it.remoteTermId to it.name }).containsExactlyInAnyOrder(1L to "One", 3L to "Three")
    }

    @Test
    fun `a newer name replaces the stored one`(): Unit = runBlocking {
        dao.insert(listOf(tag(1, "Old")))
        dao.insert(listOf(tag(1, "New")))

        assertThat(dao.getTagNames(SITE_ID, SITE_URL, listOf(1)).single().name).isEqualTo("New")
    }

    /** Term ids are per site, so another site's row must never answer for this one. */
    @Test
    fun `names stored for another site are not returned`(): Unit = runBlocking {
        dao.insert(listOf(tag(1, "Mine"), tag(2, "Other", localSiteId = SITE_ID + 1)))
        dao.insert(listOf(tag(3, "Reused id", siteUrl = "https://other.example")))

        assertThat(dao.getTagNames(SITE_ID, SITE_URL, listOf(1, 2, 3)).map { it.name }).containsExactly("Mine")
    }

    @Test
    fun `clear removes every name`(): Unit = runBlocking {
        dao.insert(listOf(tag(1, "One")))

        dao.clear()

        assertThat(dao.getTagNames(SITE_ID, SITE_URL, listOf(1))).isEmpty()
    }

    private fun tag(
        id: Long,
        name: String,
        localSiteId: Int = SITE_ID,
        siteUrl: String = SITE_URL
    ) = RsTagNameEntity(localSiteId = localSiteId, remoteTermId = id, siteUrl = siteUrl, name = name)

    private companion object {
        const val SITE_ID = 4
        const val SITE_URL = "https://example.com"
    }
}
