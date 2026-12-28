package org.wordpress.android.datasets

import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class PersistentEditTextDatabaseTest {
    private val database = PersistentEditTextDatabase(ApplicationProvider.getApplicationContext())

    @Test
    fun `get returns the saved value, or the default when there is none`() {
        database.put("key", "value")

        assertThat(database.get("key", "default")).isEqualTo("value")
        assertThat(database.get("missing", "default")).isEqualTo("default")
    }

    @Test
    fun `put replaces the value for an existing key`() {
        database.put("key", "first")
        database.put("key", "second")

        assertThat(database.get("key", "default")).isEqualTo("second")
    }

    @Test
    fun `put removes the entry when the value is blank`() {
        database.put("key", "value")

        database.put("key", " \n")

        assertThat(database.get("key", "default")).isEqualTo("default")
    }

    @Test
    fun `remove deletes the entry`() {
        database.put("key", "value")

        database.remove("key")

        assertThat(database.get("key", "default")).isEqualTo("default")
    }

    @Test
    fun `clear deletes every entry`() {
        database.put("key1", "value1")
        database.put("key2", "value2")

        database.clear()

        assertThat(database.get("key1", "default")).isEqualTo("default")
        assertThat(database.get("key2", "default")).isEqualTo("default")
    }

    @Test
    fun `remove keeps only the newest 100 entries`() {
        repeat(130) { database.put("key$it", "value$it") }

        database.remove("key129")

        assertThat(database.get("key28", "purged")).isEqualTo("purged")
        assertThat(database.get("key29", "purged")).isEqualTo("value29")
        assertThat(database.get("key128", "purged")).isEqualTo("value128")
    }
}
