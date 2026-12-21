package org.wordpress.android.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExternalMediaCopierTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `safeFileName keeps only the last path segment`() {
        assertThat(ExternalMediaCopier.safeFileName("../shared_prefs/x.xml")).isEqualTo("x.xml")
        assertThat(ExternalMediaCopier.safeFileName("/data/data/app/databases/x.db")).isEqualTo("x.db")
        assertThat(ExternalMediaCopier.safeFileName("photo.jpg")).isEqualTo("photo.jpg")
    }

    @Test
    fun `safeFileName rejects names that are not a file`() {
        listOf(null, "", " ", ".", "..", "/", "../", "foo/..").forEach {
            assertThat(ExternalMediaCopier.safeFileName(it)).describedAs(it.toString()).isNull()
        }
    }

    @Test
    fun `uniqueFileIn numbers the copy when the name is taken`() {
        val dir = temporaryFolder.newFolder()

        val first = ExternalMediaCopier.uniqueFileIn(dir, "x.jpg")!!.apply { createNewFile() }
        val second = ExternalMediaCopier.uniqueFileIn(dir, "x.jpg")!!.apply { createNewFile() }
        val third = ExternalMediaCopier.uniqueFileIn(dir, "x.jpg")!!

        assertThat(listOf(first, second, third).map { it.name }).containsExactly("x.jpg", "x-1.jpg", "x-2.jpg")
    }

    @Test
    fun `uniqueFileIn numbers the copy before the last extension`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "Screenshot at 10.30.45.png").createNewFile()

        assertThat(ExternalMediaCopier.uniqueFileIn(dir, "Screenshot at 10.30.45.png")?.name)
            .isEqualTo("Screenshot at 10.30.45-1.png")
    }

    @Test
    fun `uniqueFileIn refuses a name that resolves outside the directory`() {
        val dir = temporaryFolder.newFolder()

        assertThat(ExternalMediaCopier.uniqueFileIn(dir, "../x.xml")).isNull()
        assertThat(ExternalMediaCopier.uniqueFileIn(dir, "x.xml")?.parentFile).isEqualTo(File(dir.path))
    }
}
