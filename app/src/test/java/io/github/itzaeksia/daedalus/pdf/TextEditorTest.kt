package io.github.itzaeksia.daedalus.pdf

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextEditorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun sample(name: String) = File("src/samples/$name.pdf")

    /** Changes the first run holding [old], as tapping it in the app does, and returns the saved result. */
    private fun edit(name: String, old: String, new: String, page: Int = 0): Pair<Change, File> {
        val to = folder.newFile()
        val change = PdfFile.open(sample(name), testFonts).use { pdf ->
            val text = pdf.text(page)
            val run = text.runs.first { old in it.text }
            assertNull(run.refusal)
            assertNotNull(pdf.editor(text).change(run, run.text.replaceFirst(old, new))).also { pdf.save(to) }
        }
        return change to to
    }

    private fun <T> read(file: File, page: Int = 0, use: (PageText) -> T): T = PdfFile.open(file, testFonts).use { use(it.text(page)) }
    private fun words(file: File, page: Int = 0) = read(file, page) { t -> t.runs.map { it.text } }

    /** Every letter not on a changed line must be exactly where it was. */
    private fun assertRestUntouched(name: String, changed: File, page: Int = 0, vararg changedLines: String) {
        fun spots(file: File, skip: (String) -> Boolean) = read(file, page) { t ->
            t.lines.filterNot { skip(it.text) }.flatMap { l -> l.letters.map { Triple(it.text, (it.x * 100).toInt(), (it.y * 100).toInt()) } }.sortedBy { it.toString() }
        }
        val skip = { line: String -> changedLines.any { it in line } }
        val before = spots(sample(name), skip)
        assertTrue(before.isNotEmpty())
        assertEquals(before, spots(changed, skip))
    }

    @Test
    fun `a date keeps the PDF's own font`() {
        val (change, file) = edit("letter", "31 January 2027", "07 January 2031")
        assertEquals(Match.EXACT, change.match)
        assertContains(words(file).joinToString("\n"), "on or before 07 January 2031")
        assertRestUntouched("letter", file, 0, "January 20")
    }

    @Test
    fun `amounts in a column keep their right edge`() {
        for (name in listOf("statement", "statement-subset")) {
            val (change, file) = edit(name, "27.85", "1,127.85")
            assertEquals(Side.RIGHT, change.side, name)
            val ends = read(file) { t -> t.runs.filter { it.text.startsWith("£") }.map { it.letters.last().endX } }
            assertEquals(4, ends.size)
            assertTrue(ends.all { abs(it - ends[0]) < 0.05 }, "$name: $ends")
            assertContains(words(file), "£1,127.85")
        }
    }

    @Test
    fun `missing letters use a twin for the whole word`() {
        val (change, file) = edit("invoice", "late payment", "late journey")
        assertEquals(Match.TWIN, change.match)
        assertEquals("j", change.missing)
        assertEquals("Carlito", change.font)
        val fonts = read(file) { t -> t.runs.first { "journey" in it.text }.let { r -> val at = r.line.text.indexOf("journey"); r.line.marks.subList(at, at + 7).map { it.letter!!.font.name }.toSet() } }
        assertEquals(1, fonts.size, "one word, one font")
        assertRestUntouched("invoice", file, 0, "late ")
    }

    @Test
    fun `an old LaTeX font gets a serif stand-in`() {
        val (change, _) = edit("latex", "Signed", "Quartz")
        assertEquals("Liberation Serif", change.font)
        assertEquals(Match.CLOSE, change.match)
    }

    @Test
    fun `new letters keep the line's own spacing`() {
        for ((name, old, new) in listOf(Triple("statement", "Hosting", "Hoisting"), Triple("invoice", "Website", "Webbsite"), Triple("letter", "deposit", "deeposit"))) {
            val (_, file) = edit(name, old, new)
            read(file) { t ->
                val run = t.runs.first { new in it.text }
                val at = run.line.text.indexOf(new)
                val gaps = run.line.marks.subList(at, at + new.length).mapNotNull { it.letter }.zipWithNext { a, b -> (b.start - a.end) / a.size }
                assertTrue(gaps.all { abs(it) < 0.1 }, "$name: $gaps")
            }
        }
    }

    @Test
    fun `an underline follows its text, and a table line doesn't`() {
        fun lines(file: File) = read(file) { t -> t.drawings.flatMap { it.shapes }.map { it.box }.filter { it.height < 1.5 } }
        val before = lines(sample("underlined"))
        val (_, file) = edit("underlined", "Terms", "Terms and conditions")
        val after = lines(file)
        val run = read(file) { t -> t.runs.first { "Terms" in it.text }.box }
        assertTrue(after.any { abs(it.left - run.left) < 0.5 && abs(it.right - run.right) < 1.5 }, "$after should reach ${run.right}")
        assertEquals(before.filter { it.width > 200 }, after.filter { it.width > 200 })
    }

    @Test
    fun `text can be deleted, and letters added at either end`() {
        assertContains(words(edit("statement", "Photography session", "Photography").second), "Photography")
        assertContains(words(edit("statement", "Travel", "Air Travel").second), "Air Travel")
        assertContains(words(edit("statement", "Travel", "Travel costs").second), "Travel costs")
    }

    @Test
    fun `a whole line can be wiped`() {
        for ((name, gone) in listOf("statement" to "Photography session", "invoice" to "£1,714.35", "letter" to "Tenancy notice")) {
            val (_, file) = edit(name, gone, "")
            assertTrue(words(file).none { gone in it }, name)
            // Whatever shared its line has to stay put too.
            fun others(from: File) = read(from) { t -> t.runs.filter { gone !in it.text }.map { Triple(it.text, (it.box.left * 100).toInt(), (it.box.bottom * 100).toInt()) }.sortedBy { it.toString() } }
            assertEquals(others(sample(name)), others(file), name)
        }
    }

    @Test
    fun `letters nobody has are refused, not guessed`() {
        assertFailsWith<CannotEdit> { edit("statement", "Travel", "Travel \u6771") }
    }

    @Test
    fun `turned pages, long files and older LaTeX all work`() {
        assertContains(words(edit("rotated", "31 January 2027", "07 January 2031").second).joinToString("\n"), "07 January 2031")
        val (_, long) = edit("500-pages", "14 November 2026", "07 August 2031", 436)
        assertContains(words(long, 436).joinToString("\n"), "07 August 2031")
        assertContains(words(long, 437).joinToString("\n"), "14 November 2026")
        assertContains(words(edit("latex", "1,250.00", "4,583.33").second), "4,583.33")
    }

    @Test
    fun `the original is never written to`() {
        val before = sample("invoice").readBytes()
        edit("invoice", "2026", "2031")
        assertTrue(before.contentEquals(sample("invoice").readBytes()))
    }

    @Test
    fun `undoing leaves nothing behind in the page`() {
        val (_, file) = edit("statement", "27.85", "12.34")
        assertTrue("27.85" !in words(file).joinToString())
        assertTrue("27.85" !in String(file.readBytes(), Charsets.ISO_8859_1), "the old amount must not stay hidden in the file")
    }

    @Test
    fun `passwords and owners' limits are respected`() {
        assertFailsWith<NeedsPassword> { PdfFile.open(sample("password"), testFonts) }
        assertFailsWith<NeedsPassword> { PdfFile.open(sample("password"), testFonts, "wrong") }
        val to = folder.newFile()
        PdfFile.open(sample("password"), testFonts, "daedalus").use { pdf ->
            val text = pdf.text(0)
            pdf.editor(text).change(text.runs.first { it.text == "Travel" }, "Trains")
            pdf.save(to)
        }
        assertFailsWith<NeedsPassword> { PdfFile.open(to, testFonts) }
        PdfFile.open(to, testFonts, "daedalus").use { pdf -> assertContains(pdf.text(0).runs.map { it.text }, "Trains") }

        PdfFile.open(sample("no-changes"), testFonts).use { pdf -> assertFailsWith<CannotEdit> { pdf.editor(pdf.text(0)) } }

        // Locked by its owner, but open to changes: it must stay locked by them afterwards.
        val (_, kept) = edit("locked-by-owner", "late payment", "late settlement")
        PdfFile.open(kept, testFonts).use { assertTrue(it.encrypted) }
    }

    @Test
    fun `scans are refused`() {
        read(sample("scan")) { t -> assertTrue(t.runs.isNotEmpty() && t.runs.all { it.refusal!!.contains("scan") }) }
    }

    @Test
    fun `font names that aren't Unicode survive`() {
        val (_, file) = edit("old-font-name", "1042", "1043")
        assertContains(String(file.readBytes(), Charsets.ISO_8859_1), "#CB#CE#CC#E5")
    }

    @Test
    fun `taps find the text on straight and turned pages`() {
        for (name in listOf("letter", "rotated")) read(sample(name)) { t ->
            val sheet = Sheet(t.page)
            for (run in t.runs) {
                val b = sheet.toScreen(run.box)
                assertTrue(b.left >= 0 && b.right <= 1 && b.top >= 0 && b.bottom <= 1, "$name: ${run.text} is off the page")
                val (x, y) = sheet.toPage((b.left + b.right) / 2, (b.top + b.bottom) / 2)
                assertEquals(run.text, t.runAt(x, y, 10.0)?.text)
            }
            assertNull(t.runAt(-500.0, -500.0, 10.0))
        }
    }
}
