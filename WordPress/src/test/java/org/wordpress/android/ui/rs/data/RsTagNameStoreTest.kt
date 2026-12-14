package org.wordpress.android.ui.rs.data

import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao
import org.wordpress.android.fluxc.persistence.rstagnames.RsTagNamesDao.RsTagNameEntity

class RsTagNameStoreTest {
    private val dao: RsTagNamesDao = mock()
    private val store = RsTagNameStore(dao)
    private val site = SiteModel().apply {
        id = SITE_ID
        url = SITE_URL
    }

    @Test
    fun `saves each name for the site`() = runTest {
        store.save(site, mapOf(5L to "news"))

        verify(dao).insert(listOf(RsTagNameEntity(SITE_ID, 5L, SITE_URL, "news")))
    }

    @Test
    fun `saving nothing writes nothing`() = runTest {
        store.save(site, emptyMap())

        verify(dao, never()).insert(any())
    }

    @Test
    fun `returns the names when every id is stored`() = runTest {
        whenever(dao.getTagNames(SITE_ID, SITE_URL, listOf(5L, 6L)))
            .thenReturn(listOf(entity(5L, "news"), entity(6L, "recipes")))

        assertThat(store.getAll(site, listOf(5L, 6L))).isEqualTo(mapOf(5L to "news", 6L to "recipes"))
    }

    /** A partial list would drop the missing tags from the post on its next save. */
    @Test
    fun `returns null when any id is missing`() = runTest {
        whenever(dao.getTagNames(SITE_ID, SITE_URL, listOf(5L, 6L))).thenReturn(listOf(entity(5L, "news")))

        assertThat(store.getAll(site, listOf(5L, 6L))).isNull()
    }

    @Test
    fun `no ids need no lookup`() = runTest {
        assertThat(store.getAll(site, emptyList())).isEmpty()
        verify(dao, never()).getTagNames(any(), any(), any())
    }

    private fun entity(id: Long, name: String) = RsTagNameEntity(SITE_ID, id, SITE_URL, name)

    private companion object {
        const val SITE_ID = 4
        const val SITE_URL = "https://example.com"
    }
}
