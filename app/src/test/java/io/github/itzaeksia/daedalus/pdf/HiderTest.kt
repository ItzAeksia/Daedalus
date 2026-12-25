package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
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

class HiderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun sample(name: String) = File("src/samples/$name.pdf")

    private fun hide(name: String, area: Box, finish: Finish = Finish.BLEND): Pair<Hidden, File> {
        val to = folder.newFile()
        val hidden = PdfFile.open(sample(name), testFonts).use { pdf -> pdf.hider(pdf.text(0)).hide(area, finish).also { pdf.save(to) } }
        return hidden to to
    }

    private fun words(file: File, page: Int = 0) = PdfFile.open(file, testFonts).use { pdf -> pdf.text(page).runs.map { it.text } }

    /** Every word anywhere in the file, unpacked: pages, blocks, form boxes, links and descriptions. */
    private fun everything(file: File): String = PDDocument.load(file).use { d ->
        d.document.objects.joinToString("\n") { o ->
            when (val item = o.`object`) {
                is COSStream -> "$item " + String(item.decoded(), Charsets.ISO_8859_1) + texts(item)
                else -> texts(item)
            }
        } + d.documentInformation.title
    }

    private fun texts(item: Any?, deep: Int = 0): String = when {
        deep > 6 -> ""
        item is COSString -> item.string + "\n"
        item is com.tom_roush.pdfbox.cos.COSDictionary -> item.entrySet().joinToString("") { texts(it.value, deep + 1) }
        item is com.tom_roush.pdfbox.cos.COSArray -> item.toList().joinToString("") { texts(it, deep + 1) }
        else -> ""
    }

    @Test
    fun `hidden words are gone from every part of the file`() {
        assertTrue("Priya Example" in everything(sample("private")))
        val (hidden, file) = hide("private", Box(127.5, 695.0, 220.0, 712.0))
        assertEquals("Priya Example", hidden.words)
        assertTrue(hidden.named, "it's in the title too, so the person should be told")
        val rest = everything(file).replace("Statement for Priya Example", "")
        assertFalse("Priya" in rest)
        assertContains(words(file).joinToString(), "Account holder:")
        assertContains(rest, "Kept description")
    }

    @Test
    fun `links and form boxes go too`() {
        val (_, linked) = hide("private", Box(30.0, 660.0, 300.0, 685.0))
        assertFalse("secret.example" in everything(linked))
        val (_, form) = hide("private", Box(30.0, 435.0, 210.0, 462.0))
        assertFalse("Field value" in everything(form))
        assertContains(everything(form), "secret.example")
    }

    @Test
    fun `a hidden picture isn't left behind in a shared list`() {
        fun pictures(file: File) = PDDocument.load(file).use { d -> d.document.objects.count { (it.`object` as? COSStream)?.name("Subtype") == "Image" } }
        assertEquals(1, pictures(sample("private")))
        assertEquals(0, pictures(hide("private", Box(30.0, 550.0, 110.0, 630.0)).second))
    }

    @Test
    fun `one of two matching logos can be hidden`() {
        val (_, file) = hide("private", Box(195.0, 595.0, 265.0, 625.0))
        assertEquals(1, words(file).count { it == "Logo" })
        assertEquals(1, words(file, 1).count { it == "Logo" }, "page two keeps its own")
    }

    @Test
    fun `a tinted row keeps its tint, and a signature goes`() {
        PdfFile.open(hide("private", Box(20.0, 490.0, 350.0, 525.0)).second, testFonts).use { pdf ->
            val text = pdf.text(0)
            assertFalse(text.runs.any { "Tinted" in it.text })
            assertTrue(text.drawings.any { it.filled && it.shapes.any { s -> abs(s.box.width - 300) < 1 } })
        }
        val (_, signed) = hide("private", Box(395.0, 470.0, 465.0, 545.0))
        assertFalse(" 440 480 460 520 c" in everything(signed))
    }

    @Test
    fun `a black bar covers a space that's really empty`() {
        val area = Box(120.0, 695.0, 220.0, 712.0)
        val (_, file) = hide("private", area, Finish.BAR)
        PdfFile.open(file, testFonts).use { pdf ->
            val text = pdf.text(0)
            assertTrue(text.letters.none { it.ink.meet(area).let { b -> b.width > 1 && b.height > 1 } })
            val bar = text.drawings.last().shapes.single().box
            assertTrue(abs(bar.left - 120) < 0.01 && abs(bar.top - 712) < 0.01)
        }
    }

    @Test
    fun `a scan loses the words behind it as well`() {
        val area = PdfFile.open(sample("scan-with-words"), testFonts).use { pdf -> pdf.text(0).runs.first { "31 January 2027" in it.text }.box }
        val (hidden, file) = hide("scan-with-words", area)
        assertContains(hidden.words, "31 January 2027")
        assertEquals(1, hidden.pictures)
        assertFalse(hidden.smudge)
        assertFalse(words(file).any { hidden.words in it })
    }

    /** The dots of the first picture on the page, brightness only, unpacked. */
    private fun dots(file: File): Pair<Jpeg, Matrix> = PdfFile.open(file, testFonts).use { pdf ->
        val text = pdf.text(0)
        val p = text.pictures.first()
        val stream = p.piece.resources.dict("XObject")!!.stream(p.name!!)!!
        Jpeg.open(stream.createRawInputStream().use { it.readBytes() }) to p.matrix
    }

    @Test
    fun `paper is matched, and the rest of the scan isn't touched`() {
        val area = Box(150.0, 600.0, 400.0, 700.0)
        val (before, matrix) = dots(sample("scan-with-words"))
        val (after, _) = dots(hide("scan-with-words", area).second)
        val part = before.parts[0]
        val a = FloatArray(64)
        val b = FloatArray(64)
        var changed = 0
        val filled = ArrayList<Float>()
        for (row in 0 until part.tall) for (column in 0 until part.wide) {
            before.read(part, column, row, a)
            after.read(after.parts[0], column, row, b)
            val x = matrix.x((column * 8 + 4.0) / before.width, 1 - (row * 8 + 4.0) / before.height)
            val y = matrix.y((column * 8 + 4.0) / before.width, 1 - (row * 8 + 4.0) / before.height)
            val inside = x in area.left - 3..area.right + 3 && y in area.bottom - 3..area.top + 3
            if (!a.contentEquals(b)) { assertTrue(inside, "a square outside the box changed"); changed++ }
            if (x in area.left + 3..area.right - 3 && y in area.bottom + 3..area.top - 3) filled += b.toList()
        }
        assertTrue(changed > 1000)
        // Cream paper with its grain, and no trace of ink.
        val average = filled.average()
        assertTrue(average in 235.0..242.0, "$average")
        assertTrue(filled.min() > average - 25, "darkest ${filled.min()}")
        assertTrue(kotlin.math.sqrt(filled.sumOf { (it - average) * (it - average) } / filled.size) > 0.7, "too smooth")
    }

    @Test
    fun `a scan in strips is one picture`() {
        val (hidden, _) = hide("scan-in-strips", Box(150.0, 650.0, 450.0, 760.0))
        assertTrue(hidden.pictures >= 5)
        assertFalse(hidden.smudge)
    }

    @Test
    fun `an empty box says so`() {
        assertFailsWith<CannotEdit> { hide("private", Box(500.0, 50.0, 550.0, 80.0)) }
    }

    @Test
    fun `an opened JPEG goes back together exactly`() {
        val (jpeg, _) = dots(sample("scan-with-words"))
        val again = Jpeg.open(jpeg.save())
        val a = FloatArray(64)
        val b = FloatArray(64)
        for ((p, q) in jpeg.parts.zip(again.parts)) for (row in 0 until p.tall) for (column in 0 until p.wide) {
            jpeg.read(p, column, row, a)
            again.read(q, column, row, b)
            assertTrue(a.contentEquals(b))
        }
    }

    @Test
    fun `a black bar lands on the words even when the page is drawn at another scale`() {
        val area = PdfFile.open(sample("invoice"), testFonts).use { pdf -> pdf.text(0).runs.first { "1,714.35" in it.text }.box }
        val (_, file) = hide("invoice", area, Finish.BAR)
        PdfFile.open(file, testFonts).use { pdf ->
            assertTrue(pdf.text(0).drawings.any { d -> d.filled && d.shapes.any { abs(it.box.left - area.left) < 0.1 && abs(it.box.top - area.top) < 0.1 && abs(it.box.right - area.right) < 0.1 } })
        }
    }
}
