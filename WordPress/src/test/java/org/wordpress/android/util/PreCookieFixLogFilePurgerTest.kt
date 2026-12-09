package org.wordpress.android.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import java.io.File

class PreCookieFixLogFilePurgerTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    private val logFileProvider: LogFileProviderWrapper = mock()
    private val appPrefsWrapper: AppPrefsWrapper = mock()
    private val appLogWrapper: AppLogWrapper = mock()

    private lateinit var purger: PreCookieFixLogFilePurger

    @Before
    fun setUp() {
        purger = PreCookieFixLogFilePurger(logFileProvider, appPrefsWrapper, appLogWrapper)
    }

    @Test
    fun `deletes every retained log file when the purge has not run yet`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        val logFiles = listOf(newLogFile("one.log"), newLogFile("two.log"))
        whenever(logFileProvider.getLogFiles()).thenReturn(logFiles)

        purger.purgeIfNeeded()

        assertThat(logFiles).noneMatch { it.exists() }
    }

    @Test
    fun `records the purge so it does not run again`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        whenever(logFileProvider.getLogFiles()).thenReturn(listOf(newLogFile("one.log")))

        purger.purgeIfNeeded()

        verify(appPrefsWrapper).preCookieFixLogFilesPurged = true
    }

    @Test
    fun `leaves the log files alone once the purge has already run`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(true)

        purger.purgeIfNeeded()

        verify(logFileProvider, never()).getLogFiles()
    }

    @Test
    fun `is a no-op when there are no log files, as on a first launch`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        whenever(logFileProvider.getLogFiles()).thenReturn(emptyList())

        purger.purgeIfNeeded()

        verify(appPrefsWrapper).preCookieFixLogFilesPurged = true
        verify(appLogWrapper, never()).e(any(), any())
    }

    @Test
    fun `does not record the purge when a log file cannot be deleted`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        val undeletable: File = mock {
            on { delete() } doReturn false
            on { exists() } doReturn true
        }
        whenever(logFileProvider.getLogFiles()).thenReturn(listOf(undeletable))

        purger.purgeIfNeeded()

        verify(appPrefsWrapper, never()).preCookieFixLogFilesPurged = true
        verify(appLogWrapper).w(any(), any())
    }

    @Test
    fun `attempts every log file even when an earlier one cannot be deleted`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        val undeletable: File = mock {
            on { delete() } doReturn false
            on { exists() } doReturn true
        }
        val deletable = newLogFile("two.log")
        whenever(logFileProvider.getLogFiles()).thenReturn(listOf(undeletable, deletable))

        purger.purgeIfNeeded()

        assertThat(deletable).doesNotExist()
        verify(appPrefsWrapper, never()).preCookieFixLogFilesPurged = true
    }

    @Test
    fun `records the purge when a log file is already gone`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        val alreadyGone: File = mock {
            on { delete() } doReturn false
            on { exists() } doReturn false
        }
        whenever(logFileProvider.getLogFiles()).thenReturn(listOf(alreadyGone))

        purger.purgeIfNeeded()

        verify(appPrefsWrapper).preCookieFixLogFilesPurged = true
    }

    @Test
    fun `does not record the purge when listing the log files fails`() {
        whenever(appPrefsWrapper.preCookieFixLogFilesPurged).thenReturn(false)
        whenever(logFileProvider.getLogFiles()).thenThrow(RuntimeException("boom"))

        purger.purgeIfNeeded()

        verify(appPrefsWrapper, never()).preCookieFixLogFilesPurged = true
        verify(appLogWrapper).e(any(), any())
    }

    private fun newLogFile(name: String): File = temporaryFolder.newFile(name)
}
