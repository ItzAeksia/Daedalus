package io.github.itzaeksia.daedalus.pdf

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One colour channel of part of a picture. A channel can be stored smaller than the rest, by [across] and [down]. */
class Channel(val across: Int, val down: Int, val wide: Int, val tall: Int) {
    val dots = FloatArray(wide * tall)
    fun copy() = Channel(across, down, wide, tall).also { dots.copyInto(it.dots) }
}

/** Whether there was enough bare paper around to match well. */
class Mended(val clean: Boolean)

/**
 * Fills a hole in a picture with the paper around it: the same colour, the same shading from one side to the other,
 * and the same grain. Writing and lines near the hole are recognised and left out of the match.
 */
object Mender {
    private const val CELL = 8
    private const val GRAIN = 16

    /**
     * The picture is [wide] by [tall], a multiple of 16 each way, and [hole] says which dots to fill.
     * [outside] marks dots past the edge of the real picture.
     */
    fun mend(channels: List<Channel>, wide: Int, tall: Int, hole: BooleanArray, outside: BooleanArray): Mended {
        val usable = BooleanArray(hole.size) { !hole[it] && !outside[it] }
        val known = usable.count { it }
        if (known < 40) throw CannotEdit("The box covers a whole strip of this scan. Try a slightly smaller box.")
        val (flat, paper, clean) = find(channels, wide, tall, usable)

        val random = Random(wide * 31L + tall)
        val across = wide / CELL
        val down = tall / CELL
        val grain = pieces(paper, wide, tall)
        // One set of choices for all channels, so coloured speckles stay together.
        val choice = IntArray((wide / GRAIN) * (tall / GRAIN)) { if (grain.isEmpty()) -1 else grain[random.nextInt(grain.size)] }
        val loose = if (grain.isEmpty()) IntArray(400) { var i: Int; do i = random.nextInt(paper.size) while (!paper[i]); i } else IntArray(0)

        channels.forEachIndexed { n, c ->
            val base = shading(c, wide, tall, paper, flat[n], across, down)
            fun smooth(x: Int, y: Int): Float {
                val u = ((x + 0.5f) / CELL - 0.5f).coerceIn(0f, across - 1f)
                val v = ((y + 0.5f) / CELL - 0.5f).coerceIn(0f, down - 1f)
                val a = min(u.toInt(), max(across - 2, 0))
                val b = min(v.toInt(), max(down - 2, 0))
                val a1 = min(a + 1, across - 1)
                val b1 = min(b + 1, down - 1)
                val fu = u - a
                val fv = v - b
                return (base[b * across + a] * (1 - fu) + base[b * across + a1] * fu) * (1 - fv) + (base[b1 * across + a] * (1 - fu) + base[b1 * across + a1] * fu) * fv
            }
            fun middle(k: Int, by: Int) = k * by + by / 2
            val before = c.dots.copyOf()
            for (cy in 0 until c.tall) for (cx in 0 until c.wide) {
                val x = middle(cx, c.across)
                val y = middle(cy, c.down)
                if (!touches(hole, wide, tall, cx * c.across, cy * c.down, c.across, c.down)) continue
                val from = choice[y / GRAIN * (wide / GRAIN) + x / GRAIN]
                val source = if (from >= 0) from / wide + y % GRAIN to from % wide + x % GRAIN else loose[random.nextInt(loose.size)].let { it / wide to it % wide }
                val speck = before[source.first / c.down * c.wide + source.second / c.across] - smooth(source.second, source.first)
                c.dots[cy * c.wide + cx] = (smooth(x, y) + speck).coerceIn(0f, 255f)
            }
        }
        return Mended(clean)
    }

    /** Works out which dots are bare paper. The last answer is false if there wasn't enough to be sure. */
    private fun find(channels: List<Channel>, wide: Int, tall: Int, usable: BooleanArray): Triple<List<Slope>, BooleanArray, Boolean> {
        val flat = channels.map { slope(it, wide, tall, usable) }
        val paper = usable.copyOf()
        for ((c, s) in channels.zip(flat)) for (y in 0 until tall) for (x in 0 until wide) {
            val i = y * wide + x
            if (paper[i] && abs(c.dots[y / c.down * c.wide + x / c.across] - s.at(x, y)) > s.give) paper[i] = false
        }
        // Step back from the soft edges of letters.
        val sure = shrink(paper, usable, wide, tall)
        return if (sure.count { it } < 0.25 * usable.count { it }) Triple(flat, usable, false) else Triple(flat, sure, true)
    }

    /** Squares of bare paper, 16 dots each way, for pictures whose dots can only be copied. */
    fun clearSquares(channels: List<Channel>, wide: Int, tall: Int, hole: BooleanArray, outside: BooleanArray): List<Int> {
        val (_, paper, clean) = find(channels, wide, tall, BooleanArray(hole.size) { !hole[it] && !outside[it] })
        return if (clean) pieces(paper, wide, tall).toList() else emptyList()
    }

    private fun touches(hole: BooleanArray, wide: Int, tall: Int, x: Int, y: Int, w: Int, h: Int): Boolean {
        for (b in y until min(y + h, tall)) for (a in x until min(x + w, wide)) if (hole[b * wide + a]) return true
        return false
    }

    /** The paper's colour as a gentle slope, since scans are often darker at one side. [give] is how far its grain strays. */
    private class Slope(val base: Double, val x: Double, val y: Double, val give: Double) {
        fun at(px: Int, py: Int) = base + x * px + y * py
    }

    private fun slope(c: Channel, wide: Int, tall: Int, usable: BooleanArray): Slope {
        val step = max(1, (sqrt(wide.toDouble() * tall / 40000)).toInt())
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        val vs = ArrayList<Float>()
        for (y in 0 until tall step step) for (x in 0 until wide step step) if (usable[y * wide + x]) { xs += x; ys += y; vs += c.dots[y / c.down * c.wide + x / c.across] }
        // Most of a page is paper, so its colour is the commonest one.
        val counts = IntArray(256)
        vs.forEach { counts[it.toInt().coerceIn(0, 255)]++ }
        val common = (0..255).maxBy { m -> (max(0, m - 3)..min(255, m + 3)).sumOf { counts[it] } }.toDouble()
        var fit = Slope(common, 0.0, 0.0, 30.0)
        repeat(6) {
            val near = vs.indices.filter { abs(vs[it] - fit.at(xs[it], ys[it])) <= fit.give }
            if (near.size < 20) return fit
            // Least squares for v = a + bx + cy, around the middle so it stays steady.
            val n = near.size.toDouble()
            val mx = near.sumOf { xs[it].toDouble() } / n
            val my = near.sumOf { ys[it].toDouble() } / n
            val mv = near.sumOf { vs[it].toDouble() } / n
            var xx = 1e-6; var yy = 1e-6; var xy = 0.0; var xv = 0.0; var yv = 0.0
            for (i in near) { val dx = xs[i] - mx; val dy = ys[i] - my; val dv = vs[i] - mv; xx += dx * dx; yy += dy * dy; xy += dx * dy; xv += dx * dv; yv += dy * dv }
            val det = xx * yy - xy * xy
            val b = if (det > 1e-3) (xv * yy - yv * xy) / det else 0.0
            val d = if (det > 1e-3) (yv * xx - xv * xy) / det else 0.0
            val a = mv - b * mx - d * my
            val stray = near.map { abs(vs[it] - (a + b * xs[it] + d * ys[it])) }.sorted()[near.size / 2] * 1.48
            fit = Slope(a, b, d, (3.6 * stray).coerceIn(5.0, 45.0))
        }
        return fit
    }

    private fun shrink(paper: BooleanArray, usable: BooleanArray, wide: Int, tall: Int): BooleanArray {
        val out = paper.copyOf()
        // A lone odd dot is grain. A clump is ink, so keep clear of it.
        for (y in 0 until tall) for (x in 0 until wide) {
            val i = y * wide + x
            if (paper[i] || !usable[i]) continue
            var odd = 0
            for (b in max(0, y - 1)..min(tall - 1, y + 1)) for (a in max(0, x - 1)..min(wide - 1, x + 1)) { val j = b * wide + a; if (usable[j] && !paper[j]) odd++ }
            if (odd < 4) { out[i] = true; continue }
            for (b in max(0, y - 2)..min(tall - 1, y + 2)) for (a in max(0, x - 2)..min(wide - 1, x + 2)) { val j = b * wide + a; if (paper[j]) out[j] = false }
        }
        return out
    }

    /** Clean squares of paper to copy grain from. They line up with JPEG's own squares, which keeps the grain looking the same once saved. */
    private fun pieces(paper: BooleanArray, wide: Int, tall: Int): IntArray {
        val found = ArrayList<Int>()
        for (y in 0..tall - GRAIN step GRAIN) for (x in 0..wide - GRAIN step GRAIN) {
            var good = true
            var b = 0
            while (good && b < GRAIN) { for (a in 0 until GRAIN) if (!paper[(y + b) * wide + x + a]) { good = false; break }; b++ }
            if (good) found += y * wide + x
        }
        return if (found.size >= 3) found.toIntArray() else IntArray(0)
    }

    /** The paper's shade in every cell, carried smoothly across the hole from its edges. */
    private fun shading(c: Channel, wide: Int, tall: Int, paper: BooleanArray, flat: Slope, across: Int, down: Int): FloatArray {
        val sum = FloatArray(across * down)
        val count = IntArray(across * down)
        for (y in 0 until tall) for (x in 0 until wide) if (paper[y * wide + x]) {
            val cell = y / CELL * across + x / CELL
            sum[cell] += c.dots[y / c.down * c.wide + x / c.across]; count[cell]++
        }
        val fixed = BooleanArray(sum.size) { count[it] >= CELL * CELL / 4 }
        val raw = FloatArray(sum.size) { if (fixed[it]) sum[it] / count[it] else flat.at(it % across * CELL + CELL / 2, it / across * CELL + CELL / 2).toFloat() }
        val base = raw.copyOf()
        for (y in 0 until down) for (x in 0 until across) {
            val i = y * across + x
            if (!fixed[i]) continue
            var s = 0f
            var n = 0
            for (b in max(0, y - 1)..min(down - 1, y + 1)) for (a in max(0, x - 1)..min(across - 1, x + 1)) { val j = b * across + a; if (fixed[j]) { s += raw[j]; n++ } }
            base[i] = s / n
        }
        repeat(min(4 * max(across, down), 1200)) {
            var most = 0f
            for (y in 0 until down) for (x in 0 until across) {
                val i = y * across + x
                if (fixed[i]) continue
                var s = 0f
                var n = 0
                if (x > 0) { s += base[i - 1]; n++ }
                if (x < across - 1) { s += base[i + 1]; n++ }
                if (y > 0) { s += base[i - across]; n++ }
                if (y < down - 1) { s += base[i + across]; n++ }
                if (n == 0) continue
                val moved = (s / n - base[i]) * 1.7f
                base[i] += moved
                most = max(most, abs(moved))
            }
            if (most < 0.01f) return base
        }
        return base
    }
}
