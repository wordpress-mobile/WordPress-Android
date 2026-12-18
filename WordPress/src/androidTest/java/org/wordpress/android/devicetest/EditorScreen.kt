package org.wordpress.android.devicetest

import android.graphics.Point
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

/** Drives the legacy editor through UI Automator, which doesn't need the app to be idle as Espresso does. */
class EditorScreen(private val testName: String) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val output = instrumentation.targetContext.getExternalFilesDir("device-test")

    /**
     * On a Xiaomi phone, the system drops a request to open the editor while the app has nothing on the screen. So
     * the app's first screen is opened from the shell, as a tap on its icon would, before the editor is.
     */
    fun bringAppToFront() {
        val context = instrumentation.targetContext
        val app = context.packageName
        val firstScreen = checkNotNull(context.packageManager.getLaunchIntentForPackage(app)?.component) {
            "The app has no first screen to open"
        }
        // Xiaomi's own permission to open new windows while in the background. Other phones don't have it.
        device.executeShellCommand("appops set $app $XIAOMI_BACKGROUND_START allow")
        device.executeShellCommand("am start -n ${firstScreen.flattenToShortString()}")
        val shown = device.wait(Until.hasObject(By.pkg(app).depth(0)), FRONT_TIMEOUT_MS)
        step("front")
        Log.i(TAG, "FRONT $testName, shown: $shown, in front: ${device.currentPackageName}")
    }

    /**
     * Runs [launch]. If it takes too long, saves what the screen shows while it is still stuck, because a launch
     * that never returns is ended by the test's time limit, which leaves no screenshot.
     */
    fun <T> reportIfStalled(launch: () -> T): T {
        val watchdog = Thread {
            try {
                Thread.sleep(STALL_MS)
            } catch (_: InterruptedException) {
                return@Thread
            }
            step("stalled")
            device.dumpWindowHierarchy(File(output, "$testName-stalled.xml"))
            Log.w(TAG, "STALLED $testName, in front: ${device.currentPackageName}")
        }
        watchdog.start()
        try {
            return launch()
        } finally {
            watchdog.interrupt()
        }
    }

    fun waitUntilOpen() {
        find(By.desc("block-list"), OPEN_TIMEOUT_MS)
        step("open")
    }

    fun find(selector: BySelector, timeout: Long = TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(selector), timeout) ?: run {
            step("missing")
            device.dumpWindowHierarchy(File(output, "$testName-missing.xml"))
            throw AssertionError("Not found on screen: $selector")
        }

    fun tap(selector: BySelector) = find(selector).click()

    fun type(text: String) {
        instrumentation.sendStringSync(text)
        find(By.textContains(text))
    }

    fun insertBlock(name: String) {
        tap(By.desc("Add block"))
        tap(By.desc("$name block"))
        check(device.wait(Until.gone(By.desc("Blocks menu")), TIMEOUT_MS)) { "The block inserter stayed open" }
    }

    fun block(type: String, row: Int): UiObject2 = find(By.descStartsWith("$type Block. Row $row"))

    /** Waits for the block at [row] to contain [text]. */
    fun expectParagraph(row: Int, text: String) {
        find(By.desc("Paragraph Block. Row $row. $text"))
    }

    /**
     * Drags the paragraph at [row] below the next one. A device that is still busy opening the editor can miss the
     * long press, so a missed drag is logged and tried once more.
     */
    fun dragParagraphDown(row: Int, text: String) {
        repeat(DRAG_ATTEMPTS) { attempt ->
            dragBelow(block("Paragraph", row), block("Paragraph", row + 1))
            val moved = By.desc("Paragraph Block. Row ${row + 1}. $text")
            if (device.wait(Until.hasObject(moved), DRAG_TIMEOUT_MS)) return
            step("drag-missed-${attempt + 1}")
            // A missed long press leaves the paragraph in editing mode, where it can't be dragged.
            hideKeyboard()
        }
    }

    private fun dragBelow(dragged: UiObject2, target: UiObject2) {
        val bounds = target.visibleBounds
        // Just past the target's edge. Further down, large text would put the drop below the next block.
        val justBelow = (DROP_OFFSET_DP * instrumentation.targetContext.resources.displayMetrics.density).toInt()
        dragged.drag(Point(bounds.centerX(), bounds.bottom + justBelow), DRAG_SPEED)
    }

    fun openMenuItem(label: String) {
        tap(By.desc("More options"))
        tap(By.text(label))
    }

    /** Taps above the sheet. On Android 17, Back hides the sheet but the editor still treats it as open. */
    fun closeSettings() {
        device.click(device.displayWidth / 2, device.displayHeight / 5)
        find(By.desc("Open Settings"))
    }

    fun rotate() {
        hideKeyboard()
        device.setOrientationLeft()
        find(By.desc("block-list"))
        step("landscape")
        device.setOrientationNatural()
        find(By.desc("block-list"))
    }

    /** In landscape, many keyboards cover the whole editor. The keyboard can open a moment after a drop. */
    private fun hideKeyboard() {
        device.wait(Until.findObject(By.desc("Hide keyboard")), KEYBOARD_TIMEOUT_MS)?.click() ?: return
        check(device.wait(Until.gone(By.desc("Hide keyboard")), TIMEOUT_MS)) { "The keyboard stayed open" }
    }

    fun close() {
        tap(By.desc("Close editor"))
        check(device.wait(Until.gone(By.desc("block-list")), TIMEOUT_MS)) { "The editor stayed open" }
    }

    /** The colour at the centre of [element], as it is drawn on the screen. */
    fun colorAtCenterOf(element: UiObject2): Int {
        val center = element.visibleBounds
        val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "No screenshot" }
        return screenshot.getPixel(center.centerX(), center.centerY()).also { screenshot.recycle() }
    }

    /** Saves a screenshot for the test report, and logs which native libraries are in memory. */
    fun step(name: String) {
        device.takeScreenshot(File(output, "$testName-$name.png"))
        Log.i(TAG, "STEP $testName $name, libraries: ${LoadedLibraries.names().sorted().joinToString(" ")}")
    }

    companion object {
        const val TAG = "LegacyEditorTest"
        private const val XIAOMI_BACKGROUND_START = 10021
        private const val FRONT_TIMEOUT_MS = 15_000L
        private const val STALL_MS = 30_000L
        private const val OPEN_TIMEOUT_MS = 90_000L
        private const val TIMEOUT_MS = 20_000L
        private const val KEYBOARD_TIMEOUT_MS = 5_000L
        private const val DRAG_TIMEOUT_MS = 10_000L
        private const val DRAG_ATTEMPTS = 2
        private const val DRAG_SPEED = 600
        private const val DROP_OFFSET_DP = 8
    }
}
