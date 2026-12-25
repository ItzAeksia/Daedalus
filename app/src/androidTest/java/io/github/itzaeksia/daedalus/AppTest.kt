package io.github.itzaeksia.daedalus

import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.itzaeksia.daedalus.data.Settings
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.PdfFile
import io.github.itzaeksia.daedalus.pdf.Sheet
import io.github.itzaeksia.daedalus.theme.Palette
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** The app as a person uses it, from opening a PDF to saving the copy. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val model by lazy {
        lateinit var found: MainViewModel
        compose.runOnUiThread { found = ViewModelProvider(compose.activity)[MainViewModel::class.java] }
        found
    }

    @After
    fun putLooksBack() = compose.runOnUiThread { model.change { Settings() } }

    private fun wait(what: () -> Boolean) = try {
        compose.waitUntil(30_000) { what() }
    } catch (e: Throwable) {
        keepScreen("failed-${System.currentTimeMillis() % 100000}")
        throw e
    }
    private fun picture(name: String) { compose.waitForIdle(); Thread.sleep(700); compose.waitForIdle(); keepScreen(name) }

    private fun open(file: File) {
        compose.runOnUiThread { model.open(Uri.fromFile(file)) }
        wait { model.busy == null }
    }

    private fun tap(file: File, text: String) {
        val box = PdfFile.open(file, phoneFonts()).use { pdf -> pdf.text(0).let { t -> Sheet(t.page).toScreen(t.runs.first { text in it.text }.box) } }
        compose.onNodeWithTag("page0").performTouchInput { click(Offset(((box.left + box.right) / 2 * width).toFloat(), ((box.top + box.bottom) / 2 * height).toFloat())) }
        wait { model.busy == null }
    }

    @Test
    fun changeKeepUndoSave() {
        picture("1-home")
        val file = sample("invoice")
        open(file)
        compose.onNodeWithText("Tap any text to change it").assertIsDisplayed()
        picture("2-open")

        tap(file, "1,714.35")
        assertEquals("£1,714.35", model.tapped?.text)
        compose.onNodeWithText("Change the text").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("£1,904.35")
        picture("3-typing")
        compose.onNodeWithText("See the change").performClick()
        wait { model.preview != null }
        picture("4-compare")
        compose.onNodeWithText("Keep it").performClick()
        wait { model.busy == null && model.shown?.canUndo == true }
        picture("5-kept")

        compose.onNodeWithContentDescription("Undo").performClick()
        wait { model.busy == null && model.shown?.canRedo == true }
        assertFalse(model.shown!!.unsaved)
        compose.onNodeWithContentDescription("Redo").performClick()
        wait { model.busy == null && model.shown?.canUndo == true }

        // Leaving now would lose the change, so it asks.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Leave without saving?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()

        val saved = File(phone.cacheDir, "saved.pdf")
        compose.runOnUiThread { model.save(Uri.fromFile(saved)) }
        wait { model.message != null }
        assertEquals("Saved. Your original is unchanged.", model.message)
        compose.onNodeWithText("OK").performClick()
        val words = PdfFile.open(saved, phoneFonts()).use { pdf -> pdf.text(0).runs.map { it.text } }
        assertTrue(words.toString(), "£1,904.35" in words)
        assertFalse(words.toString(), "£1,714.35" in words)
    }

    @Test
    fun passwordThenScan() {
        open(sample("password"))
        compose.onNodeWithText("This PDF has a password").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("wrong")
        compose.onNodeWithText("Unlock").performClick()
        wait { model.askPassword == true && model.busy == null }
        picture("6-password")
        compose.onNode(hasSetTextAction()).performTextReplacement("daedalus")
        compose.onNodeWithText("Unlock").performClick()
        wait { model.shown != null && model.busy == null }
        assertNull(model.askPassword)

        val scan = sample("scan")
        open(scan)
        tap(scan, "Travel")
        wait { model.message != null }
        assertTrue(model.message!!, "scan" in model.message!!)
        picture("7-scan")
    }

    private fun drag(left: Double, top: Double, right: Double, bottom: Double) {
        compose.onNodeWithTag("page0").performTouchInput {
            swipe(Offset((left * width).toFloat(), (top * height).toFloat()), Offset((right * width).toFloat(), (bottom * height).toFloat()), 400)
        }
        wait { model.busy == null }
    }

    @Test
    fun hideOnAScan() {
        open(sample("scan-with-words"))
        compose.onNodeWithText("Hide").performClick()
        compose.onNodeWithText("Drag a box over what you want to hide").assertIsDisplayed()
        picture("11-hide-mode")
        drag(0.09, 0.098, 0.60, 0.165)
        // The box has to match the finger, or the edge someone aimed at is missed.
        model.boxed!!.place.let { assertTrue("${it.left} ${it.top} ${it.right} ${it.bottom}", abs(it.left - 0.09) < 0.01 && abs(it.top - 0.098) < 0.01 && abs(it.right - 0.6) < 0.01 && abs(it.bottom - 0.165) < 0.01) }
        assertTrue(model.message.orEmpty(), model.boxed?.result != null)
        assertTrue(model.boxed!!.result!!.hidden.words.isNotEmpty())
        picture("12-hide-blend")
        compose.onNodeWithText("Black bar").performClick()
        wait { model.busy == null && model.boxed?.result?.hidden?.finish == Finish.BAR }
        picture("13-hide-bar")
        compose.onNodeWithText("Blend in").performClick()
        wait { model.busy == null && model.boxed?.result?.hidden?.finish == Finish.BLEND }
        compose.onNodeWithText("Keep it").performScrollTo().performClick()
        wait { model.busy == null && model.shown?.canUndo == true }
        assertNull(model.boxed)
        // What's on screen, not only in the file: no ink left inside the box, and it comes back with undo.
        wait { inkOnScreen(0.10, 0.11, 0.58, 0.155) == 0 }
        picture("14-hidden")
        compose.onNodeWithContentDescription("Undo").performClick()
        wait { model.busy == null && model.shown?.canRedo == true }
        wait { inkOnScreen(0.10, 0.11, 0.58, 0.155) > 50 }
    }

    private fun inkOnScreen(left: Double, top: Double, right: Double, bottom: Double): Int {
        compose.waitForIdle()
        val page = compose.onNodeWithTag("page0").captureToImage().asAndroidBitmap()
        var dark = 0
        for (y in (top * page.height).toInt() until (bottom * page.height).toInt()) for (x in (left * page.width).toInt() until (right * page.width).toInt())
            if (android.graphics.Color.green(page.getPixel(x, y)) < 170) dark++
        return dark
    }

    @Test
    fun hideNothingThenEditAgain() {
        val file = sample("private")
        open(file)
        compose.onNodeWithText("Hide").performClick()
        drag(0.70, 0.80, 0.90, 0.88)
        assertEquals("There's nothing in that box to hide.", model.message)
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Edit text").performClick()
        tap(file, "Account holder")
        compose.onNodeWithText("Change the text").assertIsDisplayed()
    }

    @Test
    fun notAPdf() {
        val file = File(phone.cacheDir, "notes.pdf").apply { writeText("Just some words, not a PDF.") }
        open(file)
        wait { model.message != null }
        assertNull(model.shown)
    }

    @Test
    fun largeTextAndLightTheme() {
        compose.runOnUiThread { model.change { it.copy(followPhone = false, single = Palette.LIGHT, textScale = 1.6f) } }
        picture("8-home-large-text")
        compose.onNodeWithContentDescription("Look").performClick()
        compose.waitForIdle()
        picture("9-look")
        compose.onNodeWithContentDescription("Back").performClick()
        val file = sample("statement")
        open(file)
        tap(file, "Photography")
        compose.onNode(hasSetTextAction()).performTextReplacement("Photography session qz\u0142")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("See the change")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("See the change").performClick()
        wait { model.preview != null || model.message != null }
        picture("10-compare-large-text")
    }
}
