package org.wordpress.android.fluxc.utils

import androidx.exifinterface.media.ExifInterface
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExifUtilsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `readExifData reads the location by default`() {
        val path = seededFixture()

        val exifData = ExifUtils.readExifData(path)

        assertThat(exifData[ExifInterface.TAG_GPS_LATITUDE]).isEqualTo(LATITUDE)
        assertThat(exifData[ExifInterface.TAG_MAKE]).isEqualTo(MAKE)
    }

    @Test
    fun `readExifData leaves the location out when asked to`() {
        val path = seededFixture()

        val exifData = ExifUtils.readExifData(path, false)

        ExifUtils.GPS_TAGS.forEach { tag ->
            assertThat(exifData[tag]).describedAs(tag).isNull()
        }
        assertThat(exifData[ExifInterface.TAG_MAKE]).isEqualTo(MAKE)
    }

    @Test
    fun `writeExifData doesn't write a location that wasn't read`() {
        val source = seededFixture()
        val destination = copyFixture("destination.jpg")

        ExifUtils.writeExifData(ExifUtils.readExifData(source, false), destination)

        val written = ExifInterface(destination)
        assertThat(written.latLong).isNull()
        assertThat(written.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo(MAKE)
    }

    private fun seededFixture(): String {
        val path = copyFixture("source.jpg")
        ExifInterface(path).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, LATITUDE)
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "W")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, LONGITUDE)
            setAttribute(ExifInterface.TAG_MAKE, MAKE)
            saveAttributes()
        }
        return path
    }

    private fun copyFixture(name: String): String {
        val file = tempFolder.newFile(name)
        javaClass.classLoader!!.getResourceAsStream("media/strip-location.jpg")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return file.absolutePath
    }

    companion object {
        private const val MAKE = "Google"
        private const val LATITUDE = "51/1,30/1,25/1"
        private const val LONGITUDE = "0/1,7/1,39/1"
    }
}
