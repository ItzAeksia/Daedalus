package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

enum class Side { LEFT, RIGHT }

/** What happened to the text, in enough detail to tell the person honestly. */
class Change(
    val font: String,
    val match: Match,
    /** Letters the PDF's own font doesn't carry. */
    val missing: String,
    val side: Side,
    /** The letters after it were closed up to fit. */
    val squeezed: Boolean,
    /** How far it still runs past the space there was, in PDF units. */
    val overflow: Double,
    /** The changed part of the page, and just the new text. */
    val area: Box,
    val newText: Box,
)

/** Changes text by rewriting only the instructions that draw it. */
class TextEditor(private val document: PDDocument, private val text: PageText, private val lookalikes: Lookalikes) {

    /** Changes a run to [wanted], touching only the letters that differ. Null if nothing changed. */
    fun change(run: Run, wanted: String): Change? {
        val old = run.text
        if (old == wanted) return null
        var front = old.commonPrefixWith(wanted).length
        val back = old.drop(front).commonSuffixWith(wanted.drop(front)).length
        var end = old.length - back
        var last = wanted.length - back
        // Pure additions need a neighbour to sit beside.
        if (front == end) if (front > 0) front-- else { end++; last++ }
        return replace(run.line, run.from + front, run.from + end, wanted.substring(front, last))
    }

    /** Replaces the first place [old] appears. */
    fun replaceFirst(old: String, new: String): Change? {
        for (line in text.lines) {
            val at = line.text.indexOf(old)
            if (at >= 0) return replace(line, at, at + old.length, new)
        }
        return null
    }

    fun replace(line: Line, from: Int, to: Int, new: String): Change {
        var a = from
        var z = to
        var wanted = new
        val marks = line.marks
        // Letters drawn joined, such as "fi", can only be changed together.
        fun whole() {
            while (a > 0 && marks[a].letter != null && marks[a - 1].letter === marks[a].letter) wanted = marks[--a].char + wanted
            while (z < marks.size && marks[z - 1].letter != null && marks[z].letter === marks[z - 1].letter) wanted += marks[z++].char
        }
        whole()
        while (a > 0 && marks.subList(a, z).all { it.letter == null }) { wanted = marks[--a].char + wanted; whole() }
        val font = marks.subList(a, z).firstNotNullOf { it.letter }.font
        if (missing(font, wanted).isNotEmpty()) {
            // Two fonts inside one word stand out, so give the whole word the new one.
            while (a > 0 && !marks[a - 1].char.isWhitespace() && marks[a - 1].letter?.font === font) wanted = marks[--a].char + wanted
            while (z < marks.size && !marks[z].char.isWhitespace() && marks[z].letter?.font === font) wanted += marks[z++].char
            whole()
        }
        return write(line, marks.subList(a, z).mapNotNull { it.letter }.distinct(), marks.subList(a, z).joinToString("") { it.char.toString() }, wanted)
    }

    private fun points(text: String) = text.codePoints().toArray().map { String(Character.toChars(it)) }
    private fun missing(font: PdfFont, text: String) = points(text).filter { it != " " && font.codeFor(it) == null }.distinct().joinToString("")

    private fun write(line: Line, gone: List<Letter>, old: String, new: String): Change {
        val first = gone.first()
        val font = first.font
        val state = first.state
        val zoom = first.zoom * if (state.size < 0) -1 else 1
        val lost = missing(font, new)
        val pick = if (lost.isEmpty()) null else lookalikes.pick(font)
        if (pick != null && !pick.has(new)) throw CannotEdit("No free font here has these letters: ${points(new).filterNot(pick::has).distinct().joinToString(" ")}")
        val codes = if (pick == null) points(new).map(font::codeFor) else emptyList()

        val size = first.size
        // Widths below are in the instruction's own units; multiply by zoom for the page.
        val between = spacing(line, first) / zoom
        val steps = points(new).mapIndexed { i, letter ->
            val code = codes.getOrNull(i)
            when {
                pick != null -> pick.width(letter.codePointAt(0)) * state.size + between
                code == null -> GAP * state.size
                else -> font.width(code) * state.size + between + if (font.isPlainSpace(code)) state.wordGap else 0.0
            }
        }
        val newWidth = if (new.isEmpty()) 0.0 else steps.sum() - between
        val from = line.letters.indexOf(first)
        val before = line.letters.take(from)
        val after = line.letters.drop(line.letters.indexOf(gone.last()) + 1).filter { it !in gone }

        // Some pairs, such as "11" and "AV", are set closer than usual. New neighbours need the usual gap instead.
        fun nudge(left: Letter?, right: Letter?): Double {
            if (left == null || right == null || new.isEmpty() || left.text.isBlank() || right.text.isBlank()) return 0.0
            return (between * zoom - (right.start - left.end)).takeIf { abs(it) < 0.15 * size } ?: 0.0
        }
        val opening = if (new.firstOrNull()?.isWhitespace() == true) 0.0 else nudge(before.lastOrNull(), first)
        val closing = if (new.lastOrNull()?.isWhitespace() == true) 0.0 else nudge(gone.last(), after.firstOrNull())
        val start = first.start
        val end = gone.last().end
        val growth = newWidth * zoom - (end - start) + opening + closing

        // The words after it move along with it, up to the first wide gap.
        val flow = ArrayList<Letter>()
        var reach = end
        for (l in after) {
            if (l.start - reach > 1.1 * size) break
            flow += l
            reach = l.end
        }
        val beyond = after.drop(flow.size)
        // So do footnote marks, which sit on a line of their own.
        val marks = ArrayList<Letter>()
        text.letters.filter {
            it.lineKey != line.key && it.lineKey.first == line.key.first && it.lineKey.second == line.key.second && it.size < 0.9 * size &&
                abs(first.across(it) - first.height) < 0.7 * size && it.start >= end - 0.1 * size
        }.sortedBy { it.start }.forEach { if (it.start - reach in -0.1 * size..0.4 * size) { marks += it; reach = it.end } }

        // The words before it, back to the last wide gap. With the ones after, that's one block of text.
        val lead = ArrayList<Letter>()
        var front = start
        for (l in before.asReversed()) {
            if (front - l.end > 1.1 * size) break
            lead += l
            front = l.start
        }
        while (lead.lastOrNull()?.text?.isBlank() == true) lead.removeAt(lead.lastIndex)
        front = lead.lastOrNull()?.start ?: start
        val back = (listOf(gone.last()) + flow).last { it.text.isNotBlank() || it === gone.last() }.end
        val block = (lead.asReversed().joinToString("") { it.text } + old + flow.joinToString("") { it.text }).trim()
        val side = if (marks.isNotEmpty()) Side.LEFT else sideFor(line, block, first, front, back)

        val shift = HashMap<Letter, Double>()
        var squeezed = false
        var overflow = 0.0
        if (side == Side.LEFT) {
            val moving = flow + marks
            val lastInk = (listOf(gone.last()) + moving).last { it.text.isNotBlank() || it === gone.last() }
            val room = limit(first, lastInk, beyond, size) - lastInk.end
            var extra = (growth - maxOf(room, 0.0)).coerceAtLeast(0.0)
            // Too long: close up the gaps between the words after it, then the letters, a little each.
            val inFlow = moving.filter { it.end <= lastInk.end + 0.01 }
            val gaps = inFlow.indices.map { i ->
                val l = inFlow[i]
                val prior = if (i == 0) gone.last() else inFlow[i - 1]
                l.text.isNotBlank() && (prior.text.isBlank() || l.start - prior.end > 0.18 * size)
            }
            val perGap = if (extra > 0 && gaps.any { it }) minOf(extra / gaps.count { it }, 0.09 * size) else 0.0
            extra -= perGap * gaps.count { it }
            val perLetter = if (extra > 0.01 && inFlow.isNotEmpty()) minOf(extra / inFlow.size, 0.02 * size) else 0.0
            extra -= perLetter * inFlow.size
            squeezed = perGap > 0 || perLetter > 0
            overflow = if (extra > 0.05) extra else 0.0
            var saved = 0.0
            inFlow.forEachIndexed { i, l -> saved += perLetter + if (gaps[i]) perGap else 0.0; shift[l] = growth - saved }
            moving.filter { it !in shift }.forEach { shift[it] = growth - saved }
        } else {
            lead.forEach { shift[it] = -growth }
            val room = front - (before.filter { it !in lead && it.text.isNotBlank() }.maxOfOrNull { it.end } ?: Double.NEGATIVE_INFINITY)
            if (growth > room - 0.2 * size) overflow = growth - room + 0.2 * size
        }
        val newStart = (if (side == Side.RIGHT) start - growth else start) + opening

        val added = pick?.embed(document, new)
        val touched = (gone + shift.keys).map { it.piece to it.instruction }.distinct()
        for ((piece, index) in touched) {
            val mine = text.letters.filter { it.piece === piece && it.instruction == index }
            val settings = mine.first().state
            val writer = Writer(settings.size)
            for (l in mine) {
                if (l === first) {
                    val at = l.offset + (newStart - start) / zoom
                    if (pick == null) {
                        var pen = at
                        codes.forEachIndexed { i, code ->
                            if (code != null) writer.letter(pen, font.bytes(code), state.step(font, code))
                            pen += steps[i]
                        }
                    } else {
                        val (standIn, bytes) = added!!
                        // How far the pen moves by itself after each letter.
                        val natural = points(new).map { pick.width(it.codePointAt(0)) * state.size + state.letterGap }
                        writer.other(at, own(piece).addFont(standIn.cosObject), state.fontName, bytes, steps, natural)
                    }
                }
                if (l in gone) continue
                writer.letter(l.offset + (shift[l] ?: 0.0) / zoom, l.font.bytes(l.code), settings.step(l.font, l.code))
            }
            // Leave the pen exactly where it was, so whatever follows doesn't move.
            writer.moveTo(penAfter(piece.instructions[index], mine.first()))
            piece.swaps[index] = lead(piece.instructions[index]) + writer.finish()
        }
        touched.map { it.first }.distinct().forEach(::save)

        val stop = maxOf(gone.last().end, flow.lastOrNull()?.end ?: end, marks.lastOrNull()?.end ?: end) + maxOf(0.0, growth)
        return Change(
            pick?.label ?: font.name.substringAfter('+'), pick?.match ?: Match.EXACT, lost, side, squeezed, overflow,
            area(first, minOf(front, front + newStart - start) - 1.5, stop + 1.5), area(first, newStart, newStart + newWidth * zoom),
        )
    }

    /** The usual gap between letters on this line, as seen on the page. Nearly always none, but some text is set tight or loose. */
    private fun spacing(line: Line, like: Letter): Double {
        val gaps = line.letters.zipWithNext().filter { (a, b) ->
            a.font === like.font && b.font === like.font && abs(a.size - like.size) < 0.01 && a.text.isNotBlank() && b.text.isNotBlank()
        }.map { (a, b) -> b.start - a.end }.filter { abs(it) < 0.18 * like.size }.sorted()
        return if (gaps.size < 6) like.state.letterGap * like.zoom else gaps[gaps.size / 2]
    }

    /** Amounts in a column, and short lines set against the right, keep their right edge. Everything else keeps its left. */
    private fun sideFor(line: Line, block: String, first: Letter, front: Double, end: Double): Side {
        var starts = 0
        var ends = 0
        for (other in text.lines) {
            if (other.key == line.key || other.key.first != line.key.first || other.key.second != line.key.second) continue
            val ink = other.letters.filter { it.text.isNotBlank() }
            ink.forEachIndexed { i, l ->
                if ((i == 0 || l.start - ink[i - 1].end > 1.1 * l.size) && abs(first.along(l.x, l.y) - front) < 0.6) starts++
                if ((i == ink.lastIndex || ink[i + 1].start - l.end > 1.1 * l.size) && abs(first.along(l.endX, l.endY) - end) < 0.6) ends++
            }
        }
        val short = end - front < 0.6 * maxOf(text.page.cropBox.width, text.page.cropBox.height)
        val right = when {
            AMOUNT.matches(block) -> ends > starts || starts == 0
            ' ' !in block -> ends > starts
            // An indented first line also ends level with the rest, so only trust short ones with no left edge in common.
            else -> starts == 0 && ends > 0 && short
        }
        return if (right) Side.RIGHT else Side.LEFT
    }

    /** How far along the line text can go before it hits something or stops being visible. */
    private fun limit(first: Letter, last: Letter, beyond: List<Letter>, size: Double): Double {
        fun far(b: Box) = maxOf(first.along(b.left, b.bottom), first.along(b.right, b.bottom), first.along(b.left, b.top), first.along(b.right, b.top))
        val sheet = text.page.cropBox.let { Box(it.lowerLeftX.toDouble(), it.lowerLeftY.toDouble(), it.upperRightX.toDouble(), it.upperRightY.toDouble()) }
        return listOfNotNull(
            far(sheet) - 10,
            last.visible?.let(::far)?.takeIf { it >= last.end - 0.5 * size },
            beyond.firstOrNull { it.text.isNotBlank() }?.let { it.start - 0.3 * size },
        ).min()
    }

    private fun area(l: Letter, from: Double, to: Double): Box {
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (along in doubleArrayOf(from, to)) for (across in doubleArrayOf(l.height - 0.4 * l.size, l.height + 1.15 * l.size)) {
            xs += along * l.dirX - across * l.dirY
            ys += along * l.dirY + across * l.dirX
        }
        return Box(xs.min(), ys.min(), xs.max(), ys.max())
    }

    private fun penAfter(op: Instruction, sample: Letter): Double = op.shown().sumOf { item ->
        when (item) {
            is Double -> -item / 1000 * sample.state.size
            is Text -> sample.font.split(item.bytes).sumOf { sample.state.step(sample.font, it) }
            else -> 0.0
        }
    }

    /** The ' and " instructions also start a new line, so keep that part. */
    private fun lead(op: Instruction): ByteArray = when (op.name) {
        "'" -> "T* "
        "\"" -> "${tidy(op.number(0))} Tw ${tidy(op.number(1))} Tc T* "
        else -> ""
    }.toByteArray(Charsets.ISO_8859_1)

    /** A block such as a letterhead can be shared by many pages, so this page gets its own copy to change. */
    private inner class Own(val holder: COSDictionary, val resources: COSDictionary) {
        fun addFont(font: COSDictionary): String {
            val fonts = resources.dict("Font") ?: COSDictionary().also { resources.setItem(COSName.FONT, it) }
            fonts.entrySet().firstOrNull { it.value === font }?.let { return it.key.name }
            var n = 1
            while (fonts.containsKey("DaeF$n")) n++
            fonts.setItem(COSName.getPDFName("DaeF$n"), font)
            return "DaeF$n"
        }
    }

    private val owned = HashMap<Piece, Own>()

    private fun own(piece: Piece): Own = owned.getOrPut(piece) {
        val holder = if (piece.parent == null) piece.holder else {
            val parent = own(piece.parent)
            val copy = document.document.createCOSStream()
            for ((key, value) in piece.holder.entrySet()) if (key != COSName.LENGTH && key != COSName.FILTER && key != COSName.DECODE_PARMS) copy.setItem(key, value)
            copy.createOutputStream(COSName.FLATE_DECODE).use { it.write(piece.data) }
            parent.resources.dict("XObject")!!.setItem(COSName.getPDFName(piece.name!!), copy)
            copy
        }
        val resources = COSDictionary(piece.resources)
        for (kind in listOf("Font", "XObject")) resources.dict(kind)?.let { resources.setItem(COSName.getPDFName(kind), COSDictionary(it)) }
        holder.setItem(COSName.RESOURCES, resources)
        Own(holder, resources)
    }

    private fun save(piece: Piece) {
        val out = ByteArrayOutputStream(piece.data.size + 512)
        var at = 0
        for ((index, bytes) in piece.swaps.toSortedMap()) {
            val op = piece.instructions[index]
            out.write(piece.data, at, op.start - at)
            out.write(bytes)
            at = op.end
        }
        out.write(piece.data, at, piece.data.size - at)
        val holder = own(piece).holder
        val stream = if (piece.parent == null) document.document.createCOSStream().also { holder.setItem(COSName.CONTENTS, it) } else holder as COSStream
        stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(out.toByteArray()) }
    }

    /** Writes show-text instructions, nudging the pen so each letter lands where it's told. */
    private class Writer(private val size: Double) {
        private val out = StringBuilder()
        private val array = StringBuilder()
        private val run = ByteArrayOutputStream()
        private var pen = 0.0

        fun letter(at: Double, bytes: ByteArray, step: Double) {
            moveTo(at)
            run.write(bytes)
            pen += step
        }

        fun moveTo(at: Double) {
            if (abs(at - pen) <= 1e-4 || size == 0.0) return
            closeRun()
            array.append(tidy(-(at - pen) / size * 1000)).append(' ')
            pen = at
        }

        /** Letters from another font, two bytes each, then back to the font [back]. */
        fun other(at: Double, font: String, back: String, bytes: ByteArray, steps: List<Double>, natural: List<Double>) {
            moveTo(at)
            closeArray()
            out.append("/$font ${tidy(size)} Tf [")
            steps.indices.forEach { i ->
                out.append('<').append(hex(bytes.copyOfRange(2 * i, 2 * i + 2))).append('>')
                if (abs(steps[i] - natural[i]) > 1e-4) out.append(tidy(-(steps[i] - natural[i]) / size * 1000))
            }
            out.append("] TJ /${escape(back)} ${tidy(size)} Tf ")
            pen += steps.sum()
        }

        fun finish(): ByteArray { closeArray(); return out.toString().trimEnd().toByteArray(Charsets.ISO_8859_1) }

        private fun closeRun() {
            if (run.size() > 0) array.append('<').append(hex(run.toByteArray())).append('>')
            run.reset()
        }

        private fun closeArray() {
            closeRun()
            if (array.isNotEmpty()) out.append('[').append(array).append("] TJ ")
            array.clear()
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02X".format(it) }
        private fun escape(name: String) = name.map { if (it.code in 33..126 && it !in "#/()<>[]{}%") it.toString() else "#%02X".format(it.code) }.joinToString("")
    }

    private companion object {
        const val GAP = 0.25
        val AMOUNT = Regex("[-+(]?[£$€]?[-+]?[\\d,]+\\.\\d\\d\\)?")
        fun tidy(n: Double): String = BigDecimal(n).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}

/** A reason to show the person, in plain words. */
class CannotEdit(reason: String) : Exception(reason)
