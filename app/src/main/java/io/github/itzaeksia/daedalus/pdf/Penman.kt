package io.github.itzaeksia.daedalus.pdf

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** How new writing should look. Anything left out is worked out from what was there. */
data class Look(val family: String? = null, val bold: Boolean? = null, val slanted: Boolean? = null, val size: Double = 1.0)

/** What was written into a picture, in enough detail to tell the person honestly. */
class Written(val family: String, val label: String, val bold: Boolean, val slanted: Boolean, /** How alike the letters are, 0 to 1. Null if there was nothing to compare. */ val likeness: Double?, val tight: Boolean)

/**
 * Replaces printed words in a picture. It studies the old ink for its colour, size, tilt, softness and font,
 * then writes the new words the same way.
 */
class Penman(private val fonts: Lookalikes, private val old: String?, val new: String, private val look: Look) {
    var written: Written? = null
        private set

    private class Row(val top: Int, val bottom: Int, val left: Int, val right: Int)
    private class Hand(val font: Lookalikes.Pick, val bold: Boolean, val slanted: Boolean, val size: Double, val stretch: Double, val soft: Double, val base: Double, val left: Double, val origin: Double, val likeness: Double?)

    /**
     * [before] is the picture as it was, [after] the same with the words taken out, and [hole] is where they were.
     * Draws on [after] and returns the dots it touched, or null if there was no writing in the hole.
     */
    fun write(before: List<Channel>, after: List<Channel>, wide: Int, tall: Int, hole: BooleanArray, outside: BooleanArray): BooleanArray? {
        if (written != null) return null
        val colour = inkColour(before, after, wide, tall, hole) ?: return null
        val ink = amount(before, after, colour, wide, tall)
        val all = Ink(wide, tall)
        for (i in all.dots.indices) if (hole[i] && ink[i] > 0.1f) all.dots[i] = ink[i]
        clean(all)

        val box = hole.indices.filter { hole[it] }.let { on -> Row(on.minOf { it / wide }, on.maxOf { it / wide }, on.minOf { it % wide }, on.maxOf { it % wide }) }
        val tilt = tilt(before, after, colour, box, wide, tall, outside)
        val flat = turned(all, tilt, box)
        val rows = rows(flat, box)
        if (rows.isEmpty()) return null
        val newLines = new.split('\n')
        val oldLines = old?.trim()?.takeIf { it.isNotEmpty() }?.split('\n')?.map { it.trim() }
        // Matching needs the old words to line up with the rows of ink that were found.
        val known = oldLines?.takeIf { it.size == rows.size }
        val hand = if (known != null) match(flat, rows, known) else guess(flat, rows[0])
        val pitch = if (rows.size > 1) (rows.last().bottom - rows.first().bottom).toDouble() / (rows.size - 1) else hand.size * 1.2
        if (!hand.font.has(new.replace("\n", ""))) throw CannotEdit("${hand.font.label} doesn't have every letter you typed. Try another font.")

        // The pen's real colour. Thin blurred strokes never show it, but knowing exactly where the old ink went gives it away.
        val pen = if (known == null) colour else penColour(before, after, colour, wide, tall, hole, Ink(wide, tall).also { copy ->
            for ((n, text) in known.withIndex()) {
                val at = if (n == 0) hand.origin else rows[n].left + hand.left - extent(hand.font, text).first * hand.size * hand.stretch
                val (px, py) = back(at, if (n == 0) hand.base else baseOf(hand, text, rows[n]), tilt, box)
                val drawn = Ink.draw(hand.font, text, hand.size / look.size, hand.stretch, tilt, px, py, wide, tall).soften(hand.soft)
                for (i in copy.dots.indices) copy.dots[i] = min(1f, copy.dots[i] + drawn.dots[i])
            }
        })
        val touched = BooleanArray(wide * tall)
        val total = Ink(wide, tall)
        var tight = false
        for ((n, text) in newLines.withIndex()) {
            if (text.isBlank()) continue
            val row = rows.getOrNull(n) ?: rows.last()
            val base = if (n == 0) hand.base else baseOf(hand, known?.getOrNull(n), row).takeIf { n < rows.size } ?: (hand.base + n * pitch)
            val size = hand.size
            var stretch = hand.stretch
            fun span(s: Double) = extent(hand.font, text).let { (l, r) -> l * size * s to r * size * s }
            val (_, r0) = span(stretch)
            val (l0, _) = span(stretch)
            // Amounts that stand alone are usually in a column, so they keep their right edge.
            val alone = !inkBeside(before, after, colour, row, tilt, box, wide, tall, outside, -1, (size * 1.3).toInt())
            val rightward = AMOUNT.matches(text.trim()) && alone && (known == null || AMOUNT.matches(known[min(n, known.size - 1)]))
            val room = (if (rightward) freeSpace(before, after, colour, row, tilt, box, wide, tall, outside, -1) else freeSpace(before, after, colour, row, tilt, box, wide, tall, outside, 1)) - size * 0.2
            val most = (row.right - row.left) + max(0.0, room)
            if (r0 - l0 > most) {
                stretch = max(stretch * most / (r0 - l0), stretch * 0.86)
                if ((r0 - l0) * stretch / hand.stretch > most + 1) tight = true
            }
            val (l, r) = span(stretch)
            // Lined up with the old words themselves rather than the edge of their ink, which grain blurs.
            val start = when {
                known == null || n > 0 -> if (rightward) row.right + 1 - hand.left - r else row.left + hand.left - l
                rightward -> hand.origin + extent(hand.font, known[0]).second * hand.size * hand.stretch - r
                else -> hand.origin
            }
            val (px, py) = back(start, base, tilt, box)
            val drawn = Ink.draw(hand.font, text, size, stretch, tilt, px, py, wide, tall).soften(hand.soft)
            for (i in total.dots.indices) total.dots[i] = min(1f, total.dots[i] + drawn.dots[i] )
        }

        val rough = roughness(before, ink, colour, wide, tall, hole)
        val random = Random(new.hashCode().toLong())
        after.forEachIndexed { c, channel ->
            for (cy in 0 until channel.tall) for (cx in 0 until channel.wide) {
                var sum = 0f
                for (y in cy * channel.down until min(tall, (cy + 1) * channel.down)) for (x in cx * channel.across until min(wide, (cx + 1) * channel.across)) sum += total.dots[y * wide + x]
                val cover = sum / (channel.across * channel.down)
                if (cover < 0.004f) continue
                val i = cy * channel.wide + cx
                channel.dots[i] = (channel.dots[i] * (1 - cover) + (pen[c] + random.nextGaussian().toFloat() * rough[c]) * cover).coerceIn(0f, 255f)
            }
        }
        for (i in total.dots.indices) touched[i] = total.dots[i] > 0.004f && !outside[i]
        written = Written(hand.font.family, hand.font.label, hand.bold, hand.slanted, hand.likeness, tight)
        return touched
    }

    /** The ink's colour, from its darkest middles. Null if nothing in the hole stands out from the paper. */
    private fun inkColour(before: List<Channel>, after: List<Channel>, wide: Int, tall: Int, hole: BooleanArray): FloatArray? {
        val gap = FloatArray(wide * tall)
        val seen = ArrayList<Float>()
        for (i in gap.indices) if (hole[i]) {
            for ((b, a) in before.zip(after)) gap[i] += abs(a.at(i, wide) - b.at(i, wide))
            seen += gap[i]
        }
        if (seen.size < 20) return null
        seen.sort()
        val strongest = seen[(seen.size * 0.995).toInt().coerceAtMost(seen.size - 1)]
        if (strongest < 28 * sqrt(before.size.toFloat())) return null
        val core = gap.indices.filter { hole[it] && gap[it] > 0.92f * strongest }
        return FloatArray(before.size) { c -> core.map { before[c].at(it, wide) }.sorted()[core.size / 2] }
    }

    /** Compares the old picture with a clean copy of its writing, colour by colour. */
    private fun penColour(before: List<Channel>, after: List<Channel>, seen: FloatArray, wide: Int, tall: Int, hole: BooleanArray, copy: Ink) = FloatArray(before.size) { c ->
        val b = before[c]
        val a = after[c]
        var both = 0.0
        var own = 1e-6
        var paper = 0.0
        var cover = 1e-6
        for (cy in 0 until b.tall) for (cx in 0 until b.wide) {
            var sum = 0f
            var count = 0
            for (y in cy * b.down until min(tall, (cy + 1) * b.down)) for (x in cx * b.across until min(wide, (cx + 1) * b.across)) if (hole[y * wide + x]) { sum += copy.dots[y * wide + x]; count++ }
            if (count == 0) continue
            val ink = sum / (b.across * b.down)
            val i = cy * b.wide + cx
            both += ink * (b.dots[i] - a.dots[i])
            own += ink * ink
            paper += ink * a.dots[i]
            cover += ink
        }
        val full = paper / cover + both / own
        // Never paler than what can be seen, nor wildly further from it than blur explains.
        val shown = seen[c] - paper / cover
        val fitted = full - paper / cover
        (paper / cover + if (abs(shown) < 3) fitted.coerceIn(-12.0, 12.0) else (fitted / shown).coerceIn(0.85, 2.2) * shown).coerceIn(0.0, 255.0).toFloat()
    }

    private fun Channel.at(i: Int, whole: Int) = dots[i / whole / down * wide + i % whole / across]

    /** How inky each dot is, from 0 to about 1, judged on all the colours together. */
    private fun amount(before: List<Channel>, after: List<Channel>, colour: FloatArray, wide: Int, tall: Int) = FloatArray(wide * tall) { i ->
        var top = 0f
        var bottom = 1e-3f
        for (c in before.indices) {
            // Colour stored at half size smears past the edges of letters, so brightness counts for more.
            val weight = 1f / (before[c].across * before[c].down)
            val paper = after[c].at(i, wide)
            top += weight * (paper - before[c].at(i, wide)) * (paper - colour[c])
            bottom += weight * (paper - colour[c]) * (paper - colour[c])
        }
        (top / bottom).coerceIn(0f, 2f)
    }

    /** Drops specks of grain: patches that never get properly dark. */
    private fun clean(ink: Ink) {
        val seen = BooleanArray(ink.dots.size)
        val patch = IntArray(ink.dots.size)
        for (from in seen.indices) {
            if (seen[from] || ink.dots[from] == 0f) continue
            var end = 0
            patch[end++] = from
            seen[from] = true
            var k = 0
            var peak = 0f
            while (k < end) {
                val i = patch[k++]
                peak = max(peak, ink.dots[i])
                val x = i % ink.wide
                for (dy in -1..1) for (dx in -1..1) {
                    val j = i + dy * ink.wide + dx
                    if (x + dx in 0 until ink.wide && j in seen.indices && !seen[j] && ink.dots[j] > 0f) { seen[j] = true; patch[end++] = j }
                }
            }
            if (peak < 0.45f) for (n in 0 until end) ink.dots[patch[n]] = 0f
        }
    }

    /** The tilt that makes rows of writing sharpest, judged on everything near the box, since one short word doesn't say enough. */
    private fun tilt(before: List<Channel>, after: List<Channel>, colour: FloatArray, box: Row, wide: Int, tall: Int, outside: BooleanArray): Double {
        val middle = (box.top + box.bottom) / 2 * wide + (box.left + box.right) / 2
        val paper = FloatArray(before.size) { after[it].at(middle, wide) }
        val full = paper.indices.sumOf { abs(paper[it] - colour[it]).toDouble() }
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        for (i in outside.indices) if (!outside[i]) {
            var gap = 0.0
            for (c in before.indices) gap += abs(before[c].at(i, wide) - paper[c])
            if (gap > 0.6 * full) { xs += i % wide - wide / 2; ys += i / wide }
        }
        // Lots of ink usually means a dark edge or a picture nearby, which says nothing about writing.
        if (xs.size < 60 || xs.size > 0.4 * outside.size) return 0.0
        val sums = DoubleArray(tall * 2 + wide)
        fun sharp(turn: Double): Double {
            sums.fill(0.0)
            val t = tan(turn)
            for (k in xs.indices) sums[(ys[k] - xs[k] * t + sums.size / 2 - tall / 2).roundToInt().coerceIn(0, sums.size - 1)] += 1.0
            return sums.sumOf { it * it }
        }
        val level = sharp(0.0)
        var best = 0.0
        var most = level
        for (k in -24..24) { val a = k * 0.25 * PI / 180; val v = sharp(a); if (v > most) { most = v; best = a } }
        val near = best
        for (k in -5..5) { val a = near + k * 0.05 * PI / 180; val v = sharp(a); if (v > most) { most = v; best = a } }
        return if (most > level * 1.03) best else 0.0
    }

    /** From straightened places to real ones. Tilting is around the box's top left corner. */
    private fun back(x: Double, y: Double, tilt: Double, box: Row): Pair<Double, Double> {
        val dx = x - box.left
        val dy = y - box.top
        return box.left + dx * cos(tilt) - dy * sin(tilt) to box.top + dx * sin(tilt) + dy * cos(tilt)
    }

    private fun turned(ink: Ink, tilt: Double, box: Row): Ink {
        if (tilt == 0.0) return ink
        val out = Ink(ink.wide, ink.tall)
        for (y in 0 until ink.tall) for (x in 0 until ink.wide) {
            val (u, v) = back(x + 0.5, y + 0.5, tilt, box)
            val a = floor(u - 0.5).toInt()
            val b = floor(v - 0.5).toInt()
            if (a < 0 || b < 0 || a + 1 >= ink.wide || b + 1 >= ink.tall) continue
            val f = (u - 0.5 - a).toFloat()
            val g = (v - 0.5 - b).toFloat()
            val i = b * ink.wide + a
            out.dots[y * ink.wide + x] = (ink.dots[i] * (1 - f) + ink.dots[i + 1] * f) * (1 - g) + (ink.dots[i + ink.wide] * (1 - f) + ink.dots[i + ink.wide + 1] * f) * g
        }
        return out
    }

    /** Finds the rows of writing, leaving out slivers of the lines above and below that the box caught. */
    private fun rows(ink: Ink, box: Row): List<Row> {
        val sums = DoubleArray(ink.tall) { y -> (box.left..box.right).sumOf { ink.dots[y * ink.wide + it].toDouble() } }
        val most = sums.max()
        if (most < 1.5) return emptyList()
        val bands = ArrayList<IntArray>()
        for (y in sums.indices) if (sums[y] > max(0.6, 0.035 * most)) { if (bands.isNotEmpty() && y - bands.last()[1] <= 2) bands.last()[1] = y else bands += intArrayOf(y, y) }
        // Dots over an i, and accents, belong to the letters just below them.
        val tallest = bands.maxOf { it[1] - it[0] + 1 }
        var i = 0
        while (i < bands.size - 1) {
            val a = bands[i]
            val b = bands[i + 1]
            if (b[0] - a[1] < 0.3 * tallest && a[1] - a[0] + 1 < 0.45 * tallest && a[0] > box.top + 1) { b[0] = a[0]; bands.removeAt(i) } else i++
        }
        val whole = bands.filter { b ->
            val height = b[1] - b[0] + 1
            val cut = b[0] <= box.top + 1 || b[1] >= box.bottom - 1
            height >= 4 && height >= (if (cut && bands.size > 1) 0.75 else 0.4) * tallest
        }
        return whole.map { b ->
            // Tails and commas hold so little ink that the first look can miss their ends.
            val more = ((b[1] - b[0] + 1) * 0.35).toInt()
            val last = b[1] + more
            while (b[1] < min(last, box.bottom) && sums[b[1] + 1] > 0.3 && bands.none { it !== b && b[1] + 1 in it[0]..it[1] }) b[1]++
            while (b[0] > box.top && sums[b[0] - 1] > 0.3 && b[0] > b[1] - 200 && bands.none { it !== b && b[0] - 1 in it[0]..it[1] }) b[0]--
            val across = DoubleArray(ink.wide + 1) { x -> if (x in box.left..box.right) (b[0]..b[1]).sumOf { ink.dots[it * ink.wide + x].toDouble() } else 0.0 }
            // A letter's edge gets darker over the next dots. A speck of grain doesn't.
            val columns = (box.left..box.right).filter { across[it] > 0.35 && across[it] + max(if (it > 0) across[it - 1] else 0.0, across[it + 1]) > 1.6 }
            Row(b[0], b[1], columns.firstOrNull() ?: box.left, columns.lastOrNull() ?: box.right)
        }
    }

    private val measured = HashMap<Pair<String, String>, DoubleArray>()

    /** Where the ink of [text] starts and ends, from the baseline's start, at size 1: left, right, top, bottom. */
    private fun bounds(font: Lookalikes.Pick, text: String): DoubleArray = measured.getOrPut(font.label to text) {
        var left = 1e9; var right = -1e9; var top = -1e9; var bottom = 1e9
        var pen = 0.0
        for (point in text.codePoints().toArray()) {
            // Bending points stick out a little past the curve, but only by a hair on well-made letters.
            for (d in font.outline(point).flatten()) { left = min(left, pen + d.x); right = max(right, pen + d.x); top = max(top, d.y); bottom = min(bottom, d.y) }
            pen += font.width(point)
        }
        if (right < left) doubleArrayOf(0.0, max(pen, 0.01), 0.7, 0.0) else doubleArrayOf(left, right, top, bottom)
    }

    private fun extent(font: Lookalikes.Pick, text: String) = bounds(font, text).let { it[0] to it[1] }

    private fun baseOf(hand: Hand, old: String?, row: Row): Double = if (old == null) row.bottom + 1.0 else row.bottom + 1 + bounds(hand.font, old)[3] * hand.size

    /** Writes the old words in every font and keeps the one that lands closest to the ink. */
    private fun match(ink: Ink, rows: List<Row>, known: List<String>): Hand {
        val longest = known.indices.maxBy { known[it].length }
        val row = rows[longest]
        val text = known[longest]
        val pad = 6
        val wide = row.right - row.left + 1 + 2 * pad
        val tall = row.bottom - row.top + 1 + 2 * pad
        val real = Ink(wide, tall)
        for (y in 0 until tall) for (x in 0 until wide) {
            val sy = row.top - pad + y
            val sx = row.left - pad + x
            if (sy in row.top..row.bottom && sx in row.left..row.right) real.dots[y * wide + x] = ink.dots[sy * ink.wide + sx]
        }
        val soft = softness(real)
        val first = soft
        val thick = stroke(real)

        class Try(val font: Lookalikes.Pick, val bold: Boolean, val slanted: Boolean, val size: Double, val stretch: Double, val soft: Double, val dx: Double, val dy: Double, val score: Double)
        /** Draws the old words with their ink starting at the found left edge, and their baseline [dy] below the row's bottom. */
        fun drawn(font: Lookalikes.Pick, size: Double, stretch: Double, soft: Double, dx: Double, dy: Double): Ink {
            val b = bounds(font, text)
            return Ink.draw(font, text, size, stretch, 0.0, pad + 0.45 * soft + dx - b[0] * size * stretch, tall - pad + dy, wide, tall).soften(soft)
        }
        fun judge(t: Triple<Lookalikes.Pick, Boolean, Boolean>, size: Double, stretch: Double, soft: Double, dx: Double, dy: Double): Try {
            // A font that has to be squashed or stretched to fit probably isn't the one.
            // Nor one that's too heavy or too thin. Blur can make a wrong font agree better, so there's a limit on it.
            val copy = drawn(t.first, size, stretch, min(soft, 1.25 * first), dx, dy)
            val score = alike(real, copy) - 0.6 * abs(ln(stretch)) - 0.12 * abs(ln(stroke(copy) / thick)) - if (t.third) 0.015 else 0.0
            return Try(t.first, t.second, t.third, size, stretch, min(soft, 1.25 * first), dx, dy, score)
        }
        val profile = DoubleArray(tall) { y -> (0 until wide).sumOf { real.dots[y * wide + it].toDouble() } }
        val uprights = DoubleArray(wide) { x -> (0 until tall).sumOf { real.dots[it * wide + x].toDouble() } }
        /** The best start for a font: sized by width, and by height, each slid up or down until the rows of ink line up. */
        fun start(t: Triple<Lookalikes.Pick, Boolean, Boolean>): Try {
            val b = bounds(t.first, text)
            // Softness spreads the ink a little past the true edge on each side.
            val byHeight = max(2.0, tall - 2 * pad - 0.9 * soft) / max(b[2] - b[3], 0.05)
            val byWidth = max(2.0, wide - 2 * pad - 0.9 * soft) / max(b[1] - b[0], 0.05)
            val tries = arrayListOf(byHeight to (byWidth / byHeight).coerceIn(0.65, 1.5))
            if (text.length >= 3 && byWidth / byHeight in 0.7..1.4) tries += byWidth to 1.0
            if (text.length >= 3 && byWidth / byHeight in 0.7..1.4) tries += byWidth * 0.95 to 1.0
            return tries.map { (size, stretch) ->
                val first = -0.45 * soft + b[3] * size
                val copy = drawn(t.first, size, stretch, soft, 0.0, first)
                val rows = DoubleArray(tall) { y -> (0 until wide).sumOf { copy.dots[y * wide + it].toDouble() } }
                val columns = DoubleArray(wide) { x -> (0 until tall).sumOf { copy.dots[it * wide + x].toDouble() } }
                fun slide(a: DoubleArray, b: DoubleArray, reach: Int) = (-reach..reach).maxBy { s -> a.indices.sumOf { y -> if (y - s in a.indices) a[y] * b[y - s] else 0.0 } - 1e-6 * abs(s) }
                judge(t, size, stretch, soft, slide(uprights, columns, max(2, (size * 0.2).toInt())).toDouble(), first + slide(profile, rows, max(2, (size * 0.3).toInt())))
            }.maxBy { it.score }
        }

        var pool = fonts.candidates().filter { it.first.has(text) && it.first.has(new.replace("\n", "")) }
        if (pool.isEmpty()) throw CannotEdit("None of the fonts here has every letter you typed.")
        look.family?.let { family -> pool = listOf(fonts.choose(family, true, false), fonts.choose(family, false, false), fonts.choose(family, true, true), fonts.choose(family, false, true)).mapIndexed { i, p -> Triple(p, i % 2 == 0, i > 1) } }
        if (look.bold != null) pool = pool.filter { it.second == look.bold }.ifEmpty { pool }
        if (look.slanted != null) pool = pool.filter { it.third == look.slanted }.ifEmpty { pool }
        val ranked = pool.map { it to start(it) }.sortedByDescending { it.second.score }.take(8)
        var best = ranked[0].second
        for ((t, start) in ranked) {
            var mine = start
            fun better(size: Double, stretch: Double, soft: Double, dx: Double, dy: Double) = judge(t, size, stretch, soft, dx, dy).let { if (it.score > mine.score) mine = it }
            for (step in listOf(1.0, 0.5, 0.25)) {
                mine.let { m -> for (dy in listOf(-step, 0.0, step)) for (dx in listOf(-step, 0.0, step)) better(m.size, m.stretch, m.soft, m.dx + dx, m.dy + dy) }
                mine.let { m -> for (grow in listOf(1 - 0.03 * step, 1 + 0.03 * step)) { better(m.size * grow, m.stretch, m.soft, m.dx, m.dy); better(m.size * grow, m.stretch / grow, m.soft, m.dx, m.dy) } }
                mine.let { m -> for (s in listOf(1 - 0.25 * step, 1 + 0.3 * step)) better(m.size, m.stretch, m.soft * s, m.dx, m.dy) }
            }
            if (mine.score > best.score) best = mine
        }
        val copy = drawn(best.font, best.size, best.stretch, best.soft, best.dx, best.dy)
        val b = bounds(best.font, text)
        // Measured from the matched row, then moved to the first one.
        val base = row.bottom + 1 + best.dy
        val shift = if (longest == 0) 0.0 else rows[0].bottom + bounds(best.font, known[0])[3] * best.size - (row.bottom + b[3] * best.size)
        return Hand(best.font, best.bold, best.slanted, best.size * look.size, best.stretch, best.soft, base + shift, 0.45 * best.soft + best.dx,
            rows[0].left + 0.45 * best.soft + best.dx - bounds(best.font, known[0])[0] * best.size * best.stretch, alike(real, copy).coerceIn(0.0, 1.0))
    }

    /** Without the old words, size comes from the ink's height and weight from its thickness. The font is only a starting point. */
    private fun guess(ink: Ink, row: Row): Hand {
        val sums = (row.top..row.bottom).map { y -> (row.left..row.right).sumOf { ink.dots[y * ink.wide + it].toDouble() } }
        val middle = sums.sorted()[sums.size / 2]
        // Tails such as the one on a "y" hang below the line, and hold little ink.
        var base = sums.size
        while (base > sums.size / 2 && sums[base - 1] < 0.42 * middle) base--
        if (sums.size - base < 0.07 * sums.size) base = sums.size
        val family = look.family ?: "Liberation Sans"
        val part = Ink(row.right - row.left + 3, row.bottom - row.top + 3)
        for (y in row.top..row.bottom) for (x in row.left..row.right) part.dots[(y - row.top + 1) * part.wide + x - row.left + 1] = ink.dots[y * ink.wide + x]
        val soft = softness(part)
        // Bold if the strokes are nearer to a bold font's than to a regular one's.
        fun gap(bold: Boolean) = abs(stroke(part) - stroke(Ink.draw(fonts.choose(family, bold, false), "Handles 0258", base / 0.72, 1.0, 0.0, 4.0, base + 4.0, base * 14, base * 2).soften(soft)))
        val bold = look.bold ?: (gap(true) < gap(false))
        val slanted = look.slanted ?: false
        val font = fonts.choose(family, bold, slanted)
        return Hand(font, bold, slanted, base / 0.72 * look.size, 1.0, soft, (row.top + base).toDouble(), 0.45 * soft, 0.0, null)
    }

    /** How thick the strokes are, in dots. */
    private fun stroke(ink: Ink): Double {
        var edge = 0.0
        for (i in 1 until ink.dots.size) edge += abs(ink.dots[i] - ink.dots[i - 1])
        return 2 * ink.dots.sum() / max(edge, 1.0)
    }

    /** From how quickly the sharpest edges go from paper to ink. */
    private fun softness(ink: Ink): Double {
        val steps = ArrayList<Float>()
        for (y in 0 until ink.tall) for (x in 1 until ink.wide - 1) abs(ink.dots[y * ink.wide + x + 1] - ink.dots[y * ink.wide + x - 1]).let { if (it > 0.25f) steps += it / 2 }
        if (steps.size < 10) return 0.6
        steps.sort()
        return (1 / (steps[(steps.size * 0.9).toInt()] * 2.5066) - 0.15).coerceIn(0.3, 3.0)
    }

    /** How well two pieces of ink agree: 1 is the same, 0 is unrelated. */
    private fun alike(a: Ink, b: Ink): Double {
        val ma = a.dots.average()
        val mb = b.dots.average()
        var ab = 0.0; var aa = 1e-9; var bb = 1e-9
        for (i in a.dots.indices) { val x = a.dots[i] - ma; val y = b.dots[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return ab / sqrt(aa * bb)
    }

    private fun roughness(before: List<Channel>, ink: FloatArray, colour: FloatArray, wide: Int, tall: Int, hole: BooleanArray): FloatArray {
        val core = ink.indices.filter { hole[it] && ink[it] > 0.85f }
        return FloatArray(before.size) { c -> if (core.size < 20) 0f else sqrt(core.map { (before[c].at(it, wide) - colour[c]).let { d -> d * d } }.average()).toFloat().coerceAtMost(9f) * 0.6f }
    }

    /** Dots along a row, going left or right from the old words, until something else is in the way. */
    private fun freeSpace(before: List<Channel>, after: List<Channel>, colour: FloatArray, row: Row, tilt: Double, box: Row, wide: Int, tall: Int, outside: BooleanArray, way: Int): Double {
        var x = if (way > 0) box.right + 1 else box.left - 1
        // Free space inside the box counts too.
        val inside = if (way > 0) box.right - row.right else row.left - box.left
        var free = 0
        val paper = FloatArray(before.size)
        while (x in 0 until wide) {
            var hit = 0
            for (sy in row.top..row.bottom) {
                val y = (sy + (x - box.left) * tan(tilt)).roundToInt()
                if (y !in 0 until tall) continue
                val i = y * wide + x
                if (outside[i]) return (inside + free).toDouble()
                // The hole's edge says what the paper looks like here.
                val from = (y * wide + if (way > 0) box.right else box.left).coerceIn(0, wide * tall - 1)
                var gap = 0f
                var full = 1e-3f
                for (c in before.indices) { paper[c] = after[c].at(from, wide); gap += abs(before[c].at(i, wide) - paper[c]); full += abs(colour[c] - paper[c]) }
                if (gap > 0.42f * full) hit++
            }
            if (hit >= 2) break
            free++
            x += way
        }
        return (inside + free).toDouble()
    }

    private fun inkBeside(before: List<Channel>, after: List<Channel>, colour: FloatArray, row: Row, tilt: Double, box: Row, wide: Int, tall: Int, outside: BooleanArray, way: Int, within: Int) =
        freeSpace(before, after, colour, row, tilt, box, wide, tall, outside, way) < within

    private companion object { val AMOUNT = Regex("[-+(]?[£$€]?[-+]?[\\d,]+\\.\\d\\d\\)?") }
}
