package org.wordpress.android.devicetest

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.wordpress.android.InitializationRule
import org.wordpress.android.R
import org.wordpress.android.ui.posts.EditPostActivity
import java.io.File
import javax.inject.Inject

/**
 * An editing session in the legacy editor. Each test is meant to run the rebuilt native libraries: React Native,
 * Hermes and fbjni throughout, Reanimated in the drag and the sheets, and Fresco in the images.
 */
@HiltAndroidTest
class LegacyEditorTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val initializationRule = InitializationRule()

    @get:Rule(order = 2)
    val testName = TestName()

    @Inject
    lateinit var launcher: LegacyEditorLauncher

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val editor by lazy { EditorScreen(testName.methodName) }

    @Before
    fun setUp() {
        hiltRule.inject()
        device.wakeUp()
        // Stays locked between steps, because a phone lying in a rack may otherwise turn to landscape.
        device.setOrientationNatural()
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        assertFalse("The device is locked, so the editor can't be seen", keyguard.isKeyguardLocked)
    }

    private fun launch(title: String = "", content: String = ""): ActivityScenario<EditPostActivity> {
        if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) editor.bringAppToFront()
        return editor.reportIfStalled { launcher.launch(title, content) }
    }

    @After
    fun tearDown() {
        device.setOrientationNatural()
        device.unfreezeRotation()
        launcher.cleanUp()
        imageDirectory().deleteRecursively()
    }

    @Test
    fun writesAndSavesAPost() {
        launch().use {
            editor.waitUntilOpen()
            editor.tap(By.res("post-title"))
            editor.type("Typed title")
            editor.insertBlock("Paragraph")
            editor.type("Typed paragraph")
            editor.insertBlock("Heading")
            editor.type("Typed heading")
            editor.step("typed")

            editor.tap(By.desc("Undo last change"))
            editor.tap(By.desc("Redo last change"))
            editor.find(By.textContains("Typed heading"))

            editor.tap(By.desc("Open Settings"))
            editor.find(By.text("Advanced"))
            editor.step("settings")
            editor.closeSettings()

            editor.openMenuItem(context.getString(R.string.menu_html_mode))
            editor.find(By.textContains("<!-- wp:heading"))
            editor.step("code")
            editor.openMenuItem(context.getString(R.string.menu_visual_mode))
            editor.block("Heading", 2)

            editor.close()
        }
        val saved = launcher.savedPost()
        val expected = listOf("<p>Typed paragraph</p>", ">Typed heading</h2>")
        assertTrue("Title was saved as '${saved.title}'", saved.title == "Typed title")
        assertTrue("Content was saved as '${saved.content}'", expected.all { it in saved.content })
    }

    @Test
    fun dragsBlocksAndSurvivesInterruptions() {
        launch("Drag", listOf("One", "Two", "Three").joinToString("\n\n", transform = ::paragraph)).use {
            editor.waitUntilOpen()
            editor.dragParagraphDown(1, "One")
            editor.expectParagraph(1, "Two")
            editor.expectParagraph(2, "One")
            editor.step("dragged")

            editor.rotate()
            editor.expectParagraph(2, "One")

            it.moveToState(Lifecycle.State.CREATED)
            it.moveToState(Lifecycle.State.RESUMED)
            editor.expectParagraph(3, "Three")
            editor.step("returned")
        }
    }

    @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11.
    @Test
    fun drawsImages() {
        val jpeg = solidImage("photo.jpg", Color.GREEN, Bitmap.CompressFormat.JPEG)
        val webp = solidImage("photo.webp", Color.BLUE, Bitmap.CompressFormat.WEBP)
        val content = listOf(jpeg, webp, animatedGif()).joinToString("\n\n", transform = ::image)
        launch("Images", content).use {
            editor.waitUntilOpen()
            expectColor("JPEG", 1, Color.GREEN)
            expectColor("WebP", 2, Color.BLUE)
            // Its second frame is blue, but this editor shows only the first frame of a GIF on Android.
            expectColor("GIF", 3, Color.RED)
            editor.step("drawn")
        }
    }

    private fun expectColor(what: String, row: Int, expected: Int) {
        val deadline = SystemClock.uptimeMillis() + IMAGE_TIMEOUT_MS
        var seen: Int
        do {
            seen = editor.colorAtCenterOf(editor.block("Image", row))
            if (isClose(seen, expected)) return
        } while (SystemClock.uptimeMillis() < deadline)
        editor.step("wrong-color")
        throw AssertionError("$what was drawn as #${Integer.toHexString(seen)}, not #${Integer.toHexString(expected)}")
    }

    private fun isClose(a: Int, b: Int) =
        listOf(Color.red(a) - Color.red(b), Color.green(a) - Color.green(b), Color.blue(a) - Color.blue(b))
            .all { it in -COLOR_TOLERANCE..COLOR_TOLERANCE }

    private fun solidImage(name: String, color: Int, format: Bitmap.CompressFormat): File {
        val bitmap = Bitmap.createBitmap(IMAGE_WIDTH, IMAGE_HEIGHT, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return File(imageDirectory(), name).also { file ->
            file.outputStream().use { bitmap.compress(format, JPEG_QUALITY, it) }
            bitmap.recycle()
        }
    }

    private fun animatedGif() = File(imageDirectory(), "animation.gif").also { file ->
        InstrumentationRegistry.getInstrumentation().context.assets.open("device-test-animation.gif").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
    }

    private fun imageDirectory() = File(context.cacheDir, "device-test").apply { mkdirs() }

    private fun paragraph(text: String) = "<!-- wp:paragraph -->\n<p>$text</p>\n<!-- /wp:paragraph -->"

    private fun image(file: File) = "<!-- wp:image -->\n" +
        "<figure class=\"wp-block-image\"><img src=\"file://${file.path}\" alt=\"\"/></figure>\n<!-- /wp:image -->"

    companion object {
        private const val IMAGE_TIMEOUT_MS = 20_000L
        private const val COLOR_TOLERANCE = 60
        private const val IMAGE_WIDTH = 2400
        private const val IMAGE_HEIGHT = 1200
        private const val JPEG_QUALITY = 90
    }
}
