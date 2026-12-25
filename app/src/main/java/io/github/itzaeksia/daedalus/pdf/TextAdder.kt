package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.hypot

/** New writing for a page. [size] is in points, and [colour] is red, green and blue in one number. */
data class NewText(val text: String, val family: String = "Liberation Sans", val bold: Boolean = false, val slanted: Boolean = false, val size: Double = 12.0, val colour: Int = 0)

/** [off] means some of it runs past the edge of the page. */
class Added(val area: Box, val font: String, val off: Boolean)

/** Writes new text anywhere on a page, the right way up as the page is seen. */
class TextAdder(private val document: PDDocument, private val text: PageText, private val lookalikes: Lookalikes) {
    /** ([u], [v]) is where the first line starts, halfway up its letters, in fractions of the page from the top left. */
    fun add(u: Double, v: Double, new: NewText): Added {
        val lines = new.text.trimEnd().split('\n').map { it.trimEnd() }
        if (lines.all(String::isEmpty)) throw CannotEdit("There's nothing typed to add.")
        val pick = lookalikes.choose(new.family, new.bold, new.slanted)
        val lacking = lines.flatMap { it.codePoints().toArray().toList() }.distinct().map { String(Character.toChars(it)) }.filterNot(pick::has)
        if (lacking.isNotEmpty()) throw CannotEdit("${pick.label} doesn't have these letters: ${lacking.joinToString(" ")}. Try another font.")

        val sheet = Sheet(text.page)
        val (x, y) = sheet.toPage(u, v)
        val (x2, y2) = sheet.toPage(u + 0.1, v)
        val long = hypot(x2 - x, y2 - y)
        val dirX = (x2 - x) / long
        val dirY = (y2 - y) / long
        val changes = PageChanges(document, text)
        val over = StringBuilder()
        val pieces = ArrayList<Box>()
        lines.forEachIndexed { n, line ->
            // Down the page is to the right of the way the line runs.
            val down = new.size * (0.35 + n * 1.2)
            val px = x + dirY * down
            val py = y - dirX * down
            if (line.isNotEmpty()) over.append(letters(document, text, changes, pick, line, new.size, px, py, dirX, dirY, new.colour))
            val wide = pick.width(line) * new.size
            for (up in listOf(-0.25, 0.85)) for (along in listOf(0.0, wide)) {
                val cx = px + dirX * along - dirY * new.size * up
                val cy = py + dirY * along + dirX * new.size * up
                pieces += Box(cx, cy, cx, cy)
            }
        }
        changes.save(over.toString())
        val area = Box(pieces.minOf { it.left }, pieces.minOf { it.bottom }, pieces.maxOf { it.right }, pieces.maxOf { it.top })
        val seen = sheet.toScreen(area)
        return Added(area, pick.label, seen.left < 0 || seen.top < 0 || seen.right > 1 || seen.bottom > 1)
    }

    companion object {
        /** The instructions for one line. No [colour] means it can be searched and copied but not seen, as behind a scan. */
        fun letters(document: PDDocument, text: PageText, changes: PageChanges, pick: Lookalikes.Pick, line: String, size: Double, x: Double, y: Double, dirX: Double, dirY: Double, colour: Int?, stretch: Double = 1.0): String {
            val (font, bytes) = pick.embed(document, line)
            val name = changes.own(text.pieces.first { it.parent == null }).addFont(font.cosObject)
            val paint = if (colour == null) "3 Tr" else listOf(16, 8, 0).joinToString(" ") { exact((colour shr it and 255) / 255.0) } + " rg 0 Tr"
            return "q BT /$name ${exact(size)} Tf 0 Tc 0 Tw 0 Ts ${exact(100 * stretch)} Tz $paint " +
                "${listOf(dirX, dirY, -dirY, dirX, x, y).joinToString(" ", transform = ::exact)} Tm <${bytes.joinToString("") { "%02X".format(it) }}> Tj ET Q\n"
        }

        /** Small, simple numbers, with enough places for a page that draws itself at a tiny scale. */
        fun exact(n: Double): String = BigDecimal(n).setScale(8, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}
