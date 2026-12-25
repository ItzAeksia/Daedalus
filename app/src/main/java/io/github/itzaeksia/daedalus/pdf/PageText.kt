package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A PDF matrix: x' = a·x + c·y + e, y' = b·x + d·y + f. */
class Matrix(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {
    operator fun times(o: Matrix) = Matrix(
        a * o.a + b * o.c, a * o.b + b * o.d, c * o.a + d * o.c, c * o.b + d * o.d,
        e * o.a + f * o.c + o.e, e * o.b + f * o.d + o.f,
    )
    fun x(px: Double, py: Double) = a * px + c * py + e
    fun y(px: Double, py: Double) = b * px + d * py + f

    companion object {
        val SAME = Matrix(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        fun move(x: Double, y: Double) = Matrix(1.0, 0.0, 0.0, 1.0, x, y)
        fun of(n: List<Double>) = Matrix(n[0], n[1], n[2], n[3], n[4], n[5])
    }
}

/** The text settings in force when a letter was drawn. */
data class TextState(val fontName: String, val size: Double, val letterGap: Double, val wordGap: Double, val stretch: Double, val hidden: Boolean)

/** A box on the page, in PDF units. */
data class Box(val left: Double, val bottom: Double, val right: Double, val top: Double) {
    fun meet(o: Box) = Box(maxOf(left, o.left), maxOf(bottom, o.bottom), minOf(right, o.right), minOf(top, o.top))
}

/** One drawn letter. */
class Letter(
    val text: String,
    val code: Int,
    val font: PdfFont,
    val state: TextState,
    /** Where it starts and ends on the page. */
    val x: Double, val y: Double, val endX: Double, val endY: Double,
    /** Size on the page, and how much bigger the page draws it than the instruction says. */
    val size: Double, val zoom: Double,
    /** Which way the line runs. */
    val dirX: Double, val dirY: Double,
    val piece: Piece, val instruction: Int,
    /** Distance from the start of its instruction. */
    val offset: Double,
    val visible: Box?,
) {
    val start get() = along(x, y)
    val end get() = along(endX, endY)
    fun along(px: Double, py: Double) = px * dirX + py * dirY
    fun across(o: Letter) = -dirY * o.x + dirX * o.y
    val height get() = across(this)
    val lineKey = Triple((dirX * 100).roundToInt(), (dirY * 100).roundToInt(), (height / 1.5).roundToInt())
}

/** The page itself, or a reusable block drawn on it, with the instructions inside. */
class Piece(val parent: Piece?, val name: String?, val holder: COSDictionary, val resources: COSDictionary, val data: ByteArray, val instructions: List<Instruction>) {
    val swaps = HashMap<Int, ByteArray>()
}

/** A character on a line. [letter] is null for a space that's only a gap. */
class Mark(val char: Char, val letter: Letter?)

/** Every letter sharing a baseline, in order. */
class Line(val key: Triple<Int, Int, Int>, val letters: List<Letter>, val marks: List<Mark>) {
    val text = String(CharArray(marks.size) { marks[it].char })
}

/** Text on a line with no wide gap in it: what gets picked when you tap. */
class Run(val line: Line, val from: Int, val to: Int) {
    val text get() = line.text.substring(from, to)
    val letters by lazy { line.marks.subList(from, to).mapNotNull { it.letter }.distinct() }
    val font get() = letters.first().font

    /** Left to right, bottom to top, along the page. */
    val box: Box by lazy {
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (l in letters) for (rise in doubleArrayOf(-0.25, 0.95)) {
            xs += l.x - l.dirY * l.size * rise; xs += l.endX - l.dirY * l.size * rise
            ys += l.y + l.dirX * l.size * rise; ys += l.endY + l.dirX * l.size * rise
        }
        Box(xs.min(), ys.min(), xs.max(), ys.max())
    }
    val rightToLeft get() = text.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
    
    /** Why this text can't be changed, or null if it can. */
    val refusal: String? get() = when {
        letters.any { it.state.hidden } -> "This page is a scan. The words you see are a picture, so they can't be edited yet."
        rightToLeft -> "Right-to-left text can't be changed yet."
        letters.any { !it.font.readable } -> "This text uses a font table Daedalus can't read yet."
        else -> null
    }
}

/** Works through a page's instructions the way a PDF reader does, noting where every letter lands. */
class PageText(val page: PDPage, private val fonts: MutableMap<COSBase, PdfFont> = IdentityHashMap()) {
    val letters = ArrayList<Letter>()
    val pieces = ArrayList<Piece>()

    init {
        val resources = page.resources?.cosObject ?: COSDictionary()
        val data = pageBytes()
        val top = Piece(null, null, page.cosObject, resources, data, ContentStream(data).read())
        run(top, Matrix.SAME, null, 0)
    }

    private fun pageBytes(): ByteArray = when (val contents = page.cosObject.getDictionaryObject(COSName.CONTENTS)) {
        is COSStream -> contents.decoded()
        is COSArray -> (0 until contents.size()).mapNotNull { contents.getObject(it) as? COSStream }
            .fold(ByteArray(0)) { all, part -> all + part.decoded() + '\n'.code.toByte() }
        else -> ByteArray(0)
    }

    private class State(
        var matrix: Matrix, var font: PdfFont? = null, var fontName: String = "", var size: Double = 1.0, var letterGap: Double = 0.0,
        var wordGap: Double = 0.0, var stretch: Double = 1.0, var leading: Double = 0.0, var rise: Double = 0.0, var hidden: Boolean = false, var visible: Box? = null,
    ) {
        fun copy() = State(matrix, font, fontName, size, letterGap, wordGap, stretch, leading, rise, hidden, visible)
    }

    private fun run(piece: Piece, start: Matrix, visible: Box?, depth: Int) {
        pieces += piece
        var state = State(start, visible = visible)
        val saved = ArrayList<State>()
        var text = Matrix.SAME
        var line = Matrix.SAME
        var path: Box? = null
        var clip = false
        val fontList = piece.resources.dict("Font")

        fun reach(x: Double, y: Double) {
            val px = state.matrix.x(x, y)
            val py = state.matrix.y(x, y)
            val p = path
            path = if (p == null) Box(px, py, px, py) else Box(minOf(p.left, px), minOf(p.bottom, py), maxOf(p.right, px), maxOf(p.top, py))
        }

        piece.instructions.forEachIndexed { index, op ->
            // A damaged instruction is skipped, as PDF readers do.
            runCatching {
                when (op.name) {
                    "q" -> saved += state.copy()
                    "Q" -> saved.removeLastOrNull()?.let { state = it }
                    "cm" -> state.matrix = Matrix.of(op.numbers) * state.matrix
                    "re" -> { val (x, y, w, h) = op.numbers; reach(x, y); reach(x + w, y); reach(x, y + h); reach(x + w, y + h) }
                    "m", "l", "c", "v", "y" -> op.numbers.chunked(2).forEach { (x, y) -> reach(x, y) }
                    "W", "W*" -> clip = true
                    "n", "f", "F", "f*", "S", "s", "B", "B*", "b", "b*" -> {
                        val shape = path
                        if (clip && shape != null) state.visible = state.visible?.meet(shape) ?: shape
                        clip = false
                        path = null
                    }
                    "BT" -> { text = Matrix.SAME; line = Matrix.SAME }
                    "Tf" -> {
                        state.fontName = (op.args[0] as Name).text
                        state.size = op.number(1)
                        state.font = (fontList?.getDictionaryObject(COSName.getPDFName(state.fontName)) as? COSDictionary)?.let { fonts.getOrPut(it) { PdfFont(it) } }
                    }
                    "Tc" -> state.letterGap = op.number(0)
                    "Tw" -> state.wordGap = op.number(0)
                    "TL" -> state.leading = op.number(0)
                    "Ts" -> state.rise = op.number(0)
                    // Scans often have the words hidden behind the picture, so they can be searched.
                    "Tr" -> state.hidden = op.number(0).let { it == 3.0 || it == 7.0 }
                    "Tz" -> state.stretch = op.number(0) / 100
                    "Td", "TD" -> {
                        if (op.name == "TD") state.leading = -op.number(1)
                        line = Matrix.move(op.number(0), op.number(1)) * line
                        text = line
                    }
                    "Tm" -> { line = Matrix.of(op.numbers); text = line }
                    "T*" -> { line = Matrix.move(0.0, -state.leading) * line; text = line }
                    "Tj", "TJ", "'", "\"" -> {
                        if (op.name == "\"") { state.wordGap = op.number(0); state.letterGap = op.number(1) }
                        if (op.name == "'" || op.name == "\"") { line = Matrix.move(0.0, -state.leading) * line; text = line }
                        state.font?.let { text = Matrix.move(draw(piece, index, op, state, it, text) * state.stretch, 0.0) * text }
                    }
                    "Do" -> {
                        val name = (op.args[0] as Name).text
                        val block = piece.resources.dict("XObject")?.stream(name)
                        if (block != null && block.name("Subtype") == "Form" && depth < 6) {
                            val own = block.array("Matrix")?.let { m -> Matrix.of(List(6) { m.getObject(it).number() }) } ?: Matrix.SAME
                            val data = block.decoded()
                            run(Piece(piece, name, block, block.dict("Resources") ?: piece.resources, data, ContentStream(data).read()), own * state.matrix, state.visible, depth + 1)
                        }
                    }
                }
            }
        }
    }

    /** Notes each letter of one instruction and returns how far the pen moved. */
    private fun draw(piece: Piece, index: Int, op: Instruction, state: State, font: PdfFont, text: Matrix): Double {
        val settings = TextState(state.fontName, state.size, state.letterGap, state.wordGap, state.stretch, state.hidden)
        var pen = 0.0
        val base = text * state.matrix
        for (item in op.shown()) {
            if (item is Double) pen -= item / 1000 * state.size
            if (item !is Text) continue
            for (code in font.split(item.bytes)) {
                val m = Matrix(state.stretch, 0.0, 0.0, 1.0, pen * state.stretch, state.rise) * base
                val width = font.width(code) * state.size
                val zoom = hypot(m.a, m.b)
                val safe = if (zoom == 0.0) 1.0 else zoom
                font.used += code
                letters += Letter(
                    font.letter(code), code, font, settings, m.e, m.f, m.e + m.a * width, m.f + m.b * width,
                    abs(state.size) * zoom, zoom, m.a / safe, m.b / safe, piece, index, pen, state.visible,
                )
                pen += settings.step(font, code)
            }
        }
        return pen
    }

    val lines: List<Line> by lazy {
        letters.groupBy { it.lineKey }.map { (key, found) ->
            val sorted = found.sortedBy { it.start }
            val marks = ArrayList<Mark>()
            var before: Letter? = null
            for (l in sorted) {
                val b = before
                if (b != null && l.start - b.end > 0.18 * maxOf(b.size, 0.1) && b.text != " " && l.text != " ") marks += Mark(' ', null)
                for (c in l.text) marks += Mark(c, l)
                before = l
            }
            Line(key, sorted, marks)
        }
    }

    /** What a tap can pick: each line, cut where there's a gap wide enough to be a new column. */
    val runs: List<Run> by lazy {
        lines.flatMap { line ->
            val cuts = ArrayList<Run>()
            var from = 0
            var last: Letter? = null
            line.marks.forEachIndexed { i, mark ->
                val l = mark.letter ?: return@forEachIndexed
                val b = last
                if (b != null && l !== b && !l.text.isBlank()) {
                    if (l.start - b.end > 1.1 * l.size) { cuts += Run(line, from, i); from = i }
                }
                if (!l.text.isBlank()) last = l
            }
            cuts += Run(line, from, line.marks.size)
            cuts.mapNotNull { run ->
                var a = run.from
                var z = run.to
                while (a < z && line.marks[a].char.isWhitespace()) a++
                while (z > a && line.marks[z - 1].char.isWhitespace()) z--
                if (a < z) Run(line, a, z) else null
            }
        }
    }
}

internal fun Instruction.shown(): List<Any?> = if (name == "TJ") args.lastOrNull() as? List<Any?> ?: emptyList() else listOf(args.lastOrNull())

internal fun TextState.step(font: PdfFont, code: Int) = font.width(code) * size + letterGap + if (font.isPlainSpace(code)) wordGap else 0.0
