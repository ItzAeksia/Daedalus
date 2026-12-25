package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.IdentityHashMap
import kotlin.math.abs

/** Collects changes to a page's instructions, then writes them back with every other byte as it was. */
class PageChanges(private val document: PDDocument, private val text: PageText) {
    private val replaced = ArrayList<COSStream>()

    /** A block such as a letterhead can be shared by many pages, so this page gets its own copy to change. */
    inner class Own(val holder: COSDictionary, val resources: COSDictionary) {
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

    fun own(piece: Piece): Own = owned.getOrPut(piece) {
        val holder = if (piece.parent == null) piece.holder else {
            val parent = own(piece.parent)
            val copy = document.document.createCOSStream()
            for ((key, value) in piece.holder.entrySet()) if (key != COSName.LENGTH && key != COSName.FILTER && key != COSName.DECODE_PARMS) copy.setItem(key, value)
            copy.createOutputStream(COSName.FLATE_DECODE).use { it.write(piece.data) }
            replaced += piece.holder as COSStream
            val blocks = parent.resources.dict("XObject")!!
            var n = 1
            while (blocks.containsKey("DaeB$n")) n++
            blocks.setItem(COSName.getPDFName("DaeB$n"), copy)
            piece.parent.swaps[piece.use] = "/DaeB$n Do".toByteArray()
            copy
        }
        val resources = COSDictionary(piece.resources)
        for (kind in listOf("Font", "XObject")) resources.dict(kind)?.let { resources.setItem(COSName.getPDFName(kind), COSDictionary(it)) }
        holder.setItem(COSName.RESOURCES, resources)
        Own(holder, resources)
    }

    /** [over] is drawn on top of everything else on the page, in the page's own plain units. */
    fun save(over: String = "") {
        // Copying a block changes the one it sits in, so sort out the copies before writing anything.
        text.pieces.filter { it.swaps.isNotEmpty() }.forEach(::own)
        for (piece in owned.keys) {
            val parent = piece.parent ?: continue
            val still = text.pieces.any { it.parent === parent && it.name == piece.name && it !in owned }
            if (!still) own(parent).resources.dict("XObject")!!.removeItem(COSName.getPDFName(piece.name!!))
        }
        val changed = text.pieces.filter { it.swaps.isNotEmpty() || (it.parent == null && over.isNotEmpty()) }
        for (piece in changed) write(piece, if (piece.parent == null) over else "")
        if (replaced.isNotEmpty()) forget()
    }

    private fun write(piece: Piece, over: String) {
        val out = ByteArrayOutputStream(piece.data.size + 512)
        var at = 0
        for ((index, bytes) in piece.swaps.toSortedMap()) {
            val op = piece.instructions[index]
            out.write(piece.data, at, op.start - at)
            out.write(bytes)
            at = op.end
        }
        out.write(piece.data, at, piece.data.size - at)
        val whole = if (over.isEmpty()) out.toByteArray() else wrap(piece, out.toByteArray(), over)
        val holder = own(piece).holder
        val stream = if (piece.parent == null) document.document.createCOSStream().also { holder.setItem(COSName.CONTENTS, it) } else holder as COSStream
        stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(whole) }
    }


    /**
     * Some pages forget to close what they opened, so close it for them before drawing on top. This also puts back the page's
     * own size and position, which some apps change for everything they draw.
     */
    private fun wrap(piece: Piece, data: ByteArray, over: String): ByteArray {
        var depth = 0
        var least = 0
        for (op in piece.instructions) { if (op.name == "q") depth++ else if (op.name == "Q") { depth--; least = minOf(least, depth) } }
        val open = 1 - least
        return ("q ".repeat(open) + "\n").toByteArray() + data + ("\n" + "Q ".repeat(open + depth) + "\n" + over).toByteArray()
    }

    /** Takes these letters out and leaves every other one exactly where it is. */
    fun erase(gone: Set<Letter>) {
        for ((place, mine) in text.letters.groupBy { it.piece to it.instruction }) {
            if (mine.none { it in gone }) continue
            val (piece, index) = place
            val op = piece.instructions[index]
            val settings = mine.first().state
            val writer = Writer(settings.size)
            for (l in mine) if (l !in gone) writer.letter(l.offset, l.font.bytes(l.code), settings.step(l.font, l.code))
            writer.moveTo(penAfter(op, mine.first()))
            piece.swaps[index] = newLine(op) + writer.finish()
        }
    }

    fun drop(piece: Piece, index: Int) { piece.swaps[index] = ByteArray(0) }

    /** Moves each end of a straight line or bar along the text's direction, by [first] and [last]. */
    fun stretch(drawing: Drawing, shape: Shape, like: Letter, from: Double, to: Double, first: Double, last: Double) {
        if (to + last - (from + first) < 0.2) { shape.steps.forEach { drop(drawing.piece, it) }; return }
        val back = drawing.matrix.back()
        fun move(x: Double, y: Double): Pair<Double, Double> {
            val px = drawing.matrix.x(x, y)
            val py = drawing.matrix.y(x, y)
            val at = like.along(px, py)
            val by = if (abs(at - from) <= abs(at - to)) first else last
            val nx = px + by * like.dirX
            val ny = py + by * like.dirY
            return back.x(nx, ny) to back.y(nx, ny)
        }
        for (index in shape.steps) {
            val op = drawing.piece.instructions[index]
            if (op.name == "h") continue
            val n = op.numbers
            val (x, y) = move(n[0], n[1])
            drawing.piece.swaps[index] = if (op.name != "re") "${tidy(x)} ${tidy(y)} ${op.name}".toByteArray() else {
                val (x2, y2) = move(n[0] + n[2], n[1] + n[3])
                "${tidy(x)} ${tidy(y)} ${tidy(x2 - x)} ${tidy(y2 - y)} re".toByteArray()
            }
        }
    }

    /** Points one use of a picture at a new version of it. */
    fun swapPicture(picture: Picture, original: COSStream, made: COSStream) {
        val pictures = own(picture.piece).resources.dict("XObject")!!
        var n = 1
        while (pictures.containsKey("DaeI$n")) n++
        pictures.setItem(COSName.getPDFName("DaeI$n"), made)
        picture.piece.swaps[picture.instruction] = "/DaeI$n Do".toByteArray()
        stopUsing(picture, original)
    }

    fun dropPicture(picture: Picture) {
        drop(picture.piece, picture.instruction)
        val original = picture.name?.let { own(picture.piece).resources.dict("XObject")?.stream(it) } ?: return
        stopUsing(picture, original)
    }

    private fun stopUsing(picture: Picture, original: COSStream) {
        val still = text.pictures.any { it.piece === picture.piece && it.name == picture.name && it.piece.swaps[it.instruction] == null }
        if (!still) own(picture.piece).resources.dict("XObject")!!.removeItem(COSName.getPDFName(picture.name!!))
        replaced += original
    }

    /**
     * Pages often share one list of pictures and blocks, so the old version could stay in the file even though nothing
     * draws it. Takes it off every list where that's so.
     */
    private fun forget() {
        val lists = IdentityHashMap<COSDictionary, ArrayList<COSDictionary>>()
        for (page in document.pages) {
            var node: COSDictionary? = page.cosObject
            var deep = 0
            var first = true
            while (node != null && deep++ < 40) {
                val list = node.dict("Resources")?.dict("XObject")
                if (list != null) { val users = lists.getOrPut(list) { ArrayList() }; if (first) users += page.cosObject; first = false }
                node = node.dict("Parent")
            }
        }
        for ((list, users) in lists) for (key in list.keySet().toList()) {
            val item: COSBase = list.getDictionaryObject(key) ?: continue
            if (replaced.none { it === item }) continue
            val drawn = users.any { page -> ContentStream(PageText.bytesOf(page)).read().any { it.name == "Do" && (it.args.lastOrNull() as? Name)?.text == key.name } }
            if (!drawn) list.removeItem(key)
        }
    }
}

/** Writes show-text instructions, nudging the pen so each letter lands where it's told. */
internal class Writer(private val size: Double) {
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

internal fun penAfter(op: Instruction, sample: Letter): Double = op.shown().sumOf { item ->
    when (item) {
        is Double -> -item / 1000 * sample.state.size
        is Text -> sample.font.split(item.bytes).sumOf { sample.state.step(sample.font, it) }
        else -> 0.0
    }
}

/** The ' and " instructions also start a new line, so keep that part. */
internal fun newLine(op: Instruction): ByteArray = when (op.name) {
    "'" -> "T* "
    "\"" -> "${tidy(op.number(0))} Tw ${tidy(op.number(1))} Tc T* "
    else -> ""
}.toByteArray(Charsets.ISO_8859_1)

internal fun tidy(n: Double): String = BigDecimal(n).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
