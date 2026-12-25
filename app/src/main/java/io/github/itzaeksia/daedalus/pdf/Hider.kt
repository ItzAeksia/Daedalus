package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.util.IdentityHashMap

enum class Finish { BLEND, BAR }

/** What was hidden, in enough detail to tell the person honestly. */
class Hidden(
    /** The words that were taken out. */
    val words: String,
    /** Parts of pictures that were changed. */
    val pictures: Int,
    /** The paper couldn't be matched well, so a mark may show. */
    val smudge: Boolean,
    /** Part of a drawing or a form box pokes out of the box, and was left. */
    val leftover: Boolean,
    /** The same words are in the file's title or other details. */
    val named: Boolean,
    val finish: Finish,
)

/** Hides part of a page by removing what's there, instead of laying something on top of it. */
class Hider(private val document: PDDocument, private val text: PageText, private val lookalikes: Lookalikes) {
    private val changes = PageChanges(document, text)

    /** Takes the words in [area] out of a scan or picture and writes [new] in their place. [old] is what they said, if it's known. */
    fun rewrite(area: Box, old: String?, new: String, look: Look): Written {
        if (text.letters.any { !it.state.hidden && it.text.isNotBlank() && covered(it.ink, area) }) throw CannotEdit("Those words aren't part of a picture. Tap them instead and you can change them directly.")
        val penman = Penman(lookalikes, old, new, look)
        hide(area, Finish.BLEND, penman)
        return penman.written ?: throw CannotEdit("No printed words were found in that box. Try drawing it closely around them.")
    }

    fun hide(area: Box, finish: Finish, penman: Penman? = null): Hidden {
        val gone = text.letters.filter { covered(it.ink, area) }.toSet()
        if (text.letters.any { !it.font.readable && it.piece to it.instruction in gone.map { g -> g.piece to g.instruction }.toSet() } ||
            text.letters.any { !it.font.readable && it.ink.bottom < area.top && it.ink.top > area.bottom }
        ) throw CannotEdit("Some text here uses a font table Daedalus can't read yet, so it can't be sure of hiding it.")

        val touched = HashSet<Pair<Piece, Int>>()
        gone.forEach { touched += it.piece to it.instruction }
        changes.erase(gone)

        val mender = PictureMender(document, penman)
        var pictures = 0
        val under = ArrayList<Placed>()
        for (picture in text.pictures) {
            if ((seen(picture.box, picture.visible)?.meet(area) ?: continue).let { it.width <= 0.01 || it.height <= 0.01 }) continue
            val whole = area.grow(0.5).holds(picture.box)
            val strip = whole && text.pictures.any { it !== picture && it.box.grow(1.0).touches(picture.box) }
            val original = original(picture)
            if (whole && !strip) {
                if (original == null) changes.drop(picture.piece, picture.instruction) else changes.dropPicture(picture)
            } else under += Placed(picture, original ?: throw CannotEdit("There's a kind of picture under the box that Daedalus can't change yet, so nothing was hidden."))
            touched += picture.piece to picture.instruction
            pictures++
        }
        val around = text.pictures.filter { p -> under.none { it.picture === p } }.mapNotNull { p -> original(p)?.let { Placed(p, it) } }
        for ((picture, made) in mender.mend(under, around, area)) changes.swapPicture(picture, original(picture)!!, made)

        var leftover = false
        var drawings = 0
        for (drawing in text.drawings) {
            if (!drawing.shown) continue
            val edge = drawing.thickness / 2
            fun behind(s: Shape) = drawing.filled && s.straight && gone.any { s.box.holds(it.ink) }
            val inside = drawing.shapes.filter { area.grow(1.0).holds(it.box.grow(edge)) && !behind(it) }
            if (inside.isNotEmpty()) {
                drawings++
                inside.flatMap { it.steps }.forEach { changes.drop(drawing.piece, it) }
                if (inside.size == drawing.shapes.size && !drawing.clips) changes.drop(drawing.piece, drawing.finish)
                touched += drawing.piece to drawing.finish
            }
            leftover = leftover || drawing.shapes.any { s ->
                val box = s.box.grow(edge)
                s !in inside && !s.straight && box.touches(area) && !box.holds(area) && box.meet(area).space > 0.1 * box.space
            }
        }

        val notes = removeNotes(area)
        if (notes.second) leftover = true
        if (gone.isEmpty() && pictures == 0 && drawings == 0 && notes.first == 0) throw CannotEdit("There's nothing in that box to hide.")

        forgetSpokenText(touched)
        // Small copies of the page some apps leave behind.
        for (key in listOf("Thumb", "PieceInfo")) text.page.cosObject.removeItem(COSName.getPDFName(key))

        val bar = if (finish == Finish.BLEND) "" else {
            "q 0 g ${tidy(area.left)} ${tidy(area.bottom)} ${tidy(area.width)} ${tidy(area.height)} re f Q\n"
        }
        changes.save(bar + searchable(gone, penman))

        val words = text.lines.mapNotNull { line -> line.marks.filter { it.letter in gone }.joinToString("") { it.char.toString() }.trim().ifEmpty { null } }.distinct().joinToString(" ")
        return Hidden(words, pictures, !mender.clean, leftover, named(words), finish)
    }

    private fun original(picture: Picture) = picture.name?.let { picture.piece.resources.dict("XObject")?.stream(it) }

    /** If the old words could be searched for, the new ones can too: unseen text in the same place. */
    private fun searchable(gone: Set<Letter>, penman: Penman?): String {
        val made = penman?.written ?: return ""
        if (gone.none { it.text.isNotBlank() }) return ""
        val pick = lookalikes.choose(made.family, made.bold, made.slanted)
        val rows = gone.filter { it.text.isNotBlank() }.groupBy { (it.height / 3).toInt() }.values.sortedByDescending { it.first().height }
        return penman.new.split('\n').filter { it.isNotBlank() }.withIndex().joinToString("") { (n, line) ->
            val row = rows.getOrNull(n) ?: rows.last()
            val first = row.minBy { it.start }
            val down = if (n < rows.size) 0.0 else first.size * 1.2 * (n - rows.size + 1)
            TextAdder.letters(document, text, changes, pick, line.trim(), first.size, first.x + first.dirY * down, first.y - first.dirX * down, first.dirX, first.dirY, null)
        }
    }

    private fun seen(box: Box, visible: Box?) = (if (visible == null) box else box.meet(visible)).takeIf { it.width > 0 && it.height > 0 }

    /** Links, comments and form boxes under the box. Returns how many went, and whether part of one is still showing. */
    private fun removeNotes(area: Box): Pair<Int, Boolean> {
        val list = text.page.cosObject.array("Annots") ?: return 0 to false
        var count = 0
        var partly = false
        val kept = COSArray()
        for (i in 0 until list.size()) {
            val note = list.getObject(i) as? COSDictionary
            val r = note?.array("Rect")?.takeIf { it.size() == 4 }?.let { a -> List(4) { a.getObject(it).number() } }
            val box = r?.let { Box(minOf(it[0], it[2]), minOf(it[1], it[3]), maxOf(it[0], it[2]), maxOf(it[1], it[3])) }
            val share = if (box == null || !box.touches(area)) 0.0 else box.meet(area).space / box.space.coerceAtLeast(1e-6)
            if (note == null || share < 0.25) { kept.add(list.get(i)); if (share > 0.02 && note?.name("Subtype") != "Link") partly = true; continue }
            count++
            note.dict("Popup")?.clear()
            if (note.name("Subtype") == "Widget") removeField(note)
            // Other parts of the file can still point at it, so empty it as well.
            note.clear()
        }
        if (count > 0) {
            // Popups were emptied above.
            val rest = COSArray()
            for (i in 0 until kept.size()) if ((kept.getObject(i) as? COSDictionary)?.size() != 0) rest.add(kept.get(i))
            text.page.cosObject.setItem(COSName.ANNOTS, rest)
        }
        return count to partly
    }

    /** What was typed in a form box is kept in the form too, not only on the page. */
    private fun removeField(widget: COSDictionary) {
        val form = document.documentCatalog.cosObject.dict("AcroForm")
        var item = widget
        var deep = 0
        while (deep++ < 20) {
            val parent = item.dict("Parent")
            val list = (if (parent != null) parent.array("Kids") else form?.array("Fields")) ?: return
            for (i in list.size() - 1 downTo 0) if (list.getObject(i) === item) list.remove(i)
            if (parent == null || list.size() > 0) return
            if (item !== widget) item.clear()
            item = parent
        }
    }

    /** Some PDFs carry a second copy of their words, for screen readers. Removes it for what was hidden. */
    private fun forgetSpokenText(touched: Set<Pair<Piece, Int>>) {
        val numbers = HashSet<Int>()
        for ((piece, marks) in touched.groupBy({ it.first }, { it.second })) {
            val open = ArrayList<Int>()
            val around = HashSet<Int>()
            val wanted = marks.toSet()
            piece.instructions.forEachIndexed { i, op ->
                when (op.name) {
                    "BDC", "BMC" -> open += i
                    "EMC" -> open.removeLastOrNull()
                }
                if (i in wanted) around += open
            }
            for (i in around) {
                val op = piece.instructions[i]
                val own = String(piece.data, op.start, op.end - op.start, Charsets.ISO_8859_1)
                val named = (op.args.getOrNull(1) as? Name)?.let { piece.resources.dict("Properties")?.dict(it.text) }
                val number = named?.at("MCID")?.number()?.toInt() ?: Regex("/MCID\\s+(\\d+)").find(own)?.groupValues?.get(1)?.toIntOrNull()
                if (number != null) numbers += number
                if (SPOKEN.any { "/$it" in own || named?.at(it) != null }) {
                    val tag = Regex("/[^\\s<\\[(/]+").find(own)?.value ?: "/Span"
                    piece.swaps[i] = (if (number != null) "$tag <</MCID $number>> BDC" else "$tag BMC").toByteArray()
                }
            }
        }
        if (numbers.isEmpty()) return
        val seen = IdentityHashMap<COSBase, Boolean>()
        val page = text.page.cosObject

        /** True if anything under here was hidden. */
        fun walk(item: COSBase?, on: COSDictionary?, deep: Int): Boolean {
            val it = if (item is COSObject) item.`object` else item
            if (deep > 60) return false
            return when (it) {
                is COSInteger -> on === page && it.intValue() in numbers
                is COSArray -> (0 until it.size()).map { i -> walk(it.get(i), on, deep + 1) }.any { hit -> hit }
                is COSDictionary -> {
                    if (seen.put(it, true) != null) return false
                    val here = it.dict("Pg") ?: on
                    if (it.name("Type") == "MCR") return here === page && it.at("MCID").number().toInt() in numbers
                    val hit = walk(it.getItem(COSName.K), here, deep + 1)
                    if (hit) SPOKEN.forEach { key -> it.removeItem(COSName.getPDFName(key)) }
                    hit
                }
                else -> false
            }
        }
        walk(document.documentCatalog.cosObject.dict("StructTreeRoot")?.getItem(COSName.K), null, 0)
    }

    private fun named(words: String): Boolean {
        val wanted = words.trim()
        if (wanted.length < 4) return false
        val details = document.documentInformation?.cosObject?.let { d -> d.keySet().mapNotNull { d.getString(it) } }.orEmpty()
        val titles = ArrayList<String>()
        fun walk(item: COSDictionary?, deep: Int) {
            var next = item
            while (next != null && titles.size < 5000 && deep < 30) { next.getString(COSName.TITLE)?.let(titles::add); walk(next.dict("First"), deep + 1); next = next.dict("Next") }
        }
        walk(document.documentCatalog.cosObject.dict("Outlines")?.dict("First"), 0)
        return (details + titles).any { it.contains(wanted, ignoreCase = true) }
    }

    companion object {
        private val SPOKEN = listOf("ActualText", "Alt", "E")

        /** A letter goes if a fair part of it is in the box. Just brushing the line above doesn't count. */
        private fun covered(ink: Box, area: Box): Boolean {
            if (!ink.grow(0.01).touches(area)) return false
            val over = ink.meet(area)
            return over.width >= 0.2 * ink.width && over.height >= 0.25 * ink.height
        }

        /** Checked on the saved file before anyone is told the words are gone. */
        fun remains(text: PageText, area: Box) = text.letters.any { it.text.isNotBlank() && covered(it.ink, area) }
    }
}
