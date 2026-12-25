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

/** Changing words that are part of a picture. */
class PenmanTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** A made-up scan of one line, in a known font, size and colour. */
    private fun scan(says: String, font: Lookalikes.Pick, tilt: Double = 0.0): List<Channel> {
        val ink = Ink.draw(font, says, 40.0, 1.0, tilt, 60.0, 80.0, WIDE, TALL).soften(0.8)
        return listOf(235f to 30f, 228f to 40f, 210f to 90f).map { (paper, pen) -> Channel(1, 1, WIDE, TALL).also { c -> for (i in c.dots.indices) c.dots[i] = paper + (pen - paper) * ink.dots[i] } }
    }

    private fun write(before: List<Channel>, old: String?, new: String, right: Int, look: Look = Look()): Pair<Written, List<Channel>> {
        val hole = BooleanArray(WIDE * TALL) { it % WIDE in 50..right && it / WIDE in 40..95 }
        val after = listOf(235f, 228f, 210f).mapIndexed { n, paper -> before[n].copy().also { c -> for (i in hole.indices) if (hole[i]) c.dots[i] = paper } }
        val penman = Penman(testFonts, old, new, look)
        penman.write(before, after, WIDE, TALL, hole, BooleanArray(WIDE * TALL))
        return penman.written!! to after
    }

    private fun gap(a: List<Channel>, b: List<Channel>) = a.indices.maxOf { c -> a[c].dots.indices.map { abs(a[c].dots[it] - b[c].dots[it]) }.average() }

    @Test
    fun `the right font is recognised and copied`() {
        for (family in listOf("Liberation Sans", "Liberation Serif", "Carlito", "Caladea", "Liberation Mono")) for (bold in listOf(false, true)) {
            val font = testFonts.choose(family, bold, false)
            val (made, after) = write(scan("Tuesday", font), "Tuesday", "Friday", 260)
            assertEquals(font.label, made.label)
            assertTrue(made.likeness!! > 0.95, "$family ${made.likeness}")
            // As if it had been printed that way in the first place.
            assertTrue(gap(after, scan("Friday", font)) < 0.6, "$family ${gap(after, scan("Friday", font))}")
        }
    }

    @Test
    fun `tilted words stay tilted`() {
        val font = testFonts.choose("Liberation Serif", false, false)
        val (_, after) = write(scan("Reference 2291", font, 0.03), "Reference 2291", "Reference 7734", 400)
        assertTrue(gap(after, scan("Reference 7734", font, 0.03)) < 0.9, "${gap(after, scan("Reference 7734", font, 0.03))}")
    }

    @Test
    fun `a chosen font is used, and not knowing the old words is owned up to`() {
        val before = scan("Tuesday", testFonts.choose("Liberation Sans", false, false))
        assertEquals("Caladea Bold", write(before, "Tuesday", "Friday", 260, Look("Caladea", bold = true)).first.label)
        val (made, _) = write(before, null, "Friday", 260)
        assertEquals(null, made.likeness)
        assertFalse(made.bold)
    }

    @Test
    fun `a scan that can be searched finds the new words, not the old ones`() {
        val to = folder.newFile()
        PdfFile.open(File("src/samples/scan-with-words.pdf"), testFonts).use { pdf ->
            val text = pdf.text(0)
            val line = text.runs.first { it.text.trim().length > 3 }
            val word = line.letters.takeWhile { it.text.isNotBlank() }
            val area = Box(word.minOf { it.ink.left }, word.minOf { it.ink.bottom }, word.maxOf { it.ink.right }, word.maxOf { it.ink.top })
            val old = word.joinToString("") { it.text }
            pdf.hider(text).rewrite(area, old, "Zebra", Look())
            pdf.save(to)
            PdfFile.open(to, testFonts).use { saved ->
                val now = saved.text(0)
                assertTrue(now.letters.filter { it.text.isNotBlank() }.all { it.state.hidden }, "nothing is laid over the picture")
                val said = now.runs.joinToString(" ") { it.text }
                assertContains(said, "Zebra")
            }
        }
    }

    @Test
    fun `real text and empty paper are refused`() {
        PdfFile.open(File("src/samples/invoice.pdf"), testFonts).use { pdf ->
            val text = pdf.text(0)
            assertContains(assertFailsWith<CannotEdit> { pdf.hider(text).rewrite(text.runs.first().box, null, "x", Look()) }.message!!, "Tap them")
        }
        PdfFile.open(File("src/samples/scan.pdf"), testFonts).use { pdf ->
            val text = pdf.text(0)
            val box = Sheet(text.page).let { s -> val a = s.toPage(0.4, 0.93); val b = s.toPage(0.6, 0.96); Box(a.first, b.second, b.first, a.second) }
            assertContains(assertFailsWith<CannotEdit> { pdf.hider(text).rewrite(box, null, "x", Look()) }.message!!, "nothing in that box")
        }
    }

    private companion object { const val WIDE = 640; const val TALL = 140 }
}
