package io.github.itzaeksia.daedalus.pdf

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextAdderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun add(name: String, u: Double, v: Double, new: NewText): Pair<Added, File> {
        val to = folder.newFile()
        return PdfFile.open(File("src/samples/$name.pdf"), testFonts).use { pdf -> pdf.adder(pdf.text(0)).add(u, v, new).also { pdf.save(to) } } to to
    }

    @Test
    fun `new text lands where it was tapped and the rest stays`() {
        val before = PdfFile.open(File("src/samples/invoice.pdf"), testFonts).use { it.text(0).runs.map(Run::text) }
        val (added, file) = add("invoice", 0.3, 0.8, NewText("Paid in full £5\nThank you", size = 14.0))
        assertFalse(added.off)
        PdfFile.open(file, testFonts).use { pdf ->
            val text = pdf.text(0)
            val words = text.runs.map(Run::text)
            assertEquals(before, words.filter { it in before })
            assertContains(words, "Paid in full £5")
            assertContains(words, "Thank you")
            val place = Sheet(text.page).toScreen(text.runs.first { it.text.startsWith("Paid") }.box)
            assertTrue(abs(place.left - 0.3) < 0.01 && place.top < 0.8 && place.bottom > 0.8, "${place.left} ${place.top} ${place.bottom}")
        }
    }

    @Test
    fun `text is the right way up on a turned page`() {
        val (_, file) = add("rotated", 0.3, 0.5, NewText("Upright"))
        PdfFile.open(file, testFonts).use { pdf ->
            val text = pdf.text(0)
            val place = Sheet(text.page).toScreen(text.runs.first { it.text == "Upright" }.box)
            assertTrue(abs(place.left - 0.3) < 0.02 && place.right > 0.33, "starts at the tap and reads across: ${place.left} to ${place.right}")
        }
    }

    @Test
    fun `missing letters and text off the page are owned up to`() {
        assertContains(assertFailsWith<CannotEdit> { add("invoice", 0.3, 0.5, NewText("漢字")) }.message!!, "漢")
        assertTrue(add("invoice", 0.9, 0.5, NewText("Much too long to fit here")).first.off)
        assertFailsWith<CannotEdit> { add("invoice", 0.3, 0.5, NewText("  ")) }
    }
}
