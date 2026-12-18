package org.wordpress.android.devicetest

import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.ZipFile

/**
 * Loads every native library packaged in the installed app. Phone makers change the kernel and the library loader,
 * so a library that loads on an emulator can still be refused by a device.
 */
class NativeLibraryLoadTest {
    @Test
    fun everyPackagedLibraryLoads() {
        logDevice()
        val libraries = packagedLibraries()
        assertTrue("No native libraries were found in the installed app", libraries.isNotEmpty())

        val failures = libraries.mapNotNull { (name, path) ->
            // Logged first, so logcat names the library if loading it ends the process.
            Log.i(TAG, "Loading $name")
            load(path)?.let { name to it }
        }.toMap()

        failures.forEach { (name, error) -> Log.e(TAG, "FAILED $name: $error") }
        Log.i(TAG, "RESULT ${libraries.size - failures.size} of ${libraries.size} libraries loaded")

        val unexpected = failures.filterKeys { it !in EXPECTED_FAILURES }
        assertEquals("Libraries that failed to load: $unexpected", 0, unexpected.size)
    }

    private fun logDevice() {
        Log.i(
            TAG,
            "DEVICE ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE}, " +
                "page size ${Os.sysconf(OsConstants._SC_PAGESIZE)}, kernel ${Os.uname().release}, abi ${abi()}"
        )
    }

    /** Library names and paths. The paths point inside the APK, because the app doesn't extract its libraries. */
    private fun packagedLibraries(): List<Pair<String, String>> {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo
        val prefix = "lib/${abi()}/"
        return (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).flatMap { apk ->
            ZipFile(apk).use { zip ->
                zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith(prefix) && it.endsWith(".so") }
                    .map { it.removePrefix(prefix) to "$apk!/$it" }
                    .toList()
            }
        }.sortedBy { it.first }
    }

    @Suppress("UnsafeDynamicallyLoadedCode")
    private fun load(path: String): String? = try {
        System.load(path)
        null
    } catch (e: UnsatisfiedLinkError) {
        e.message.orEmpty()
    }

    private fun abi(): String =
        if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS.first() else Build.SUPPORTED_32_BIT_ABIS.first()

    companion object {
        private const val TAG = "NativeLibraryLoadTest"

        // React Native's JavaScriptCore libraries need libjsc.so, which the app doesn't ship because it uses Hermes.
        private val EXPECTED_FAILURES = setOf("libjscinstance.so", "libjscexecutor.so")
    }
}
