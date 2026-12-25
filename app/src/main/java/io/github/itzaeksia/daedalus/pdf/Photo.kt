package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A photo in memory, one number per dot holding red, green and blue. */
class Snap(val wide: Int, val tall: Int, val dots: IntArray)

/** A corner, in fractions of the photo from its top left. */
data class Spot(val x: Double, val y: Double)

/** A page's four corners, clockwise from its top left. */
data class Corners(val spots: List<Spot>) {
    /** The corners bend the right way round and enclose a fair amount, so the page can be flattened. */
    val sound: Boolean get() {
        val turns = spots.indices.map { i -> cross(spots[i], spots[(i + 1) % 4], spots[(i + 2) % 4]) }
        return turns.all { it > 1e-4 } && space(spots) > 0.01
    }

    companion object {
        val whole = Corners(listOf(Spot(0.0, 0.0), Spot(1.0, 0.0), Spot(1.0, 1.0), Spot(0.0, 1.0)))
        internal fun cross(a: Spot, b: Spot, c: Spot) = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        internal fun space(p: List<Spot>) = abs(p.indices.sumOf { i -> val a = p[i]; val b = p[(i + 1) % p.size]; a.x * b.y - b.x * a.y }) / 2
    }
}

/** Finds a page in a photo, flattens it and evens out its light. */
object Photo {
    /** The page's corners, or null if nothing in the photo clearly looks like a page. */
    fun find(snap: Snap): Corners? {
        val small = shrink(snap, 360)
        val w = small.wide
        val h = small.tall
        val grey = FloatArray(w * h) { luma(small.dots[it]) }
        // Paper is usually less colourful than what it's lying on, as well as brighter.
        val plain = FloatArray(w * h) { i -> val d = small.dots[i]; val r = d shr 16 and 255; val g = d shr 8 and 255; val b = d and 255; luma(d) - 1.2f * (maxOf(r, g, b) - minOf(r, g, b)) + 60 }
        val warm = FloatArray(w * h) { i -> val d = small.dots[i]; ((d shr 16 and 255) - (d and 255)) + 128f }
        val layers = listOf(blur(grey, w, h, 1), blur(plain, w, h, 1), blur(warm, w, h, 1))
        val quads = ArrayList<List<Spot>>()
        for (layer in layers.take(2)) {
            val low = split(layer)
            for (bias in listOf(0f, -14f, 14f, 28f)) {
                val patch = biggest(layer, w, h, low + bias) ?: continue
                val quad = fourSides(hull(patch.edge)) ?: continue
                if (patch.size / max(Corners.space(quad), 1.0) in 0.8..1.25) quads += quad
            }
        }
        // Pale paper on a pale table has no light patch to find, but its edges still make four straight lines.
        for (layer in layers) quads += framed(straight(layer, w, h), w, h)
        var best: List<Spot>? = null
        var most = 0.0
        for (quad in quads) {
            val share = Corners.space(quad) / (w * h)
            if (share < 0.12) continue
            val score = support(layers, w, h, quad) * (0.75 + 0.25 * min(1.0, share * 1.6))
            if (score > most) { most = score; best = quad }
        }
        if (best == null || most < 0.62) return null
        val large = shrink(snap, 1400)
        val sharp = refine(large, best.map { Spot(it.x * large.wide / w, it.y * large.tall / h) }).map { Spot((it.x / large.wide).coerceIn(0.0, 1.0), (it.y / large.tall).coerceIn(0.0, 1.0)) }
        // Start from whichever corner is nearest the photo's own top left.
        val from = sharp.indices.minBy { sharp[it].x + sharp[it].y }
        return Corners(List(4) { sharp[(from + it) % 4] }).takeIf { it.sound }
    }

    private fun luma(d: Int) = 0.299f * (d shr 16 and 255) + 0.587f * (d shr 8 and 255) + 0.114f * (d and 255)

    fun shrink(snap: Snap, longest: Int): Snap {
        val by = longest.toDouble() / max(snap.wide, snap.tall)
        if (by >= 1) return snap
        val w = max(1, (snap.wide * by).roundToInt())
        val h = max(1, (snap.tall * by).roundToInt())
        return Snap(w, h, IntArray(w * h) { i ->
            val x0 = (i % w).toLong() * snap.wide / w
            val x1 = max(x0 + 1, (i % w + 1L) * snap.wide / w)
            val y0 = (i / w).toLong() * snap.tall / h
            val y1 = max(y0 + 1, (i / w + 1L) * snap.tall / h)
            var r = 0; var g = 0; var b = 0; var n = 0
            for (y in y0 until y1) for (x in x0 until x1) { val d = snap.dots[(y * snap.wide + x).toInt()]; r += d shr 16 and 255; g += d shr 8 and 255; b += d and 255; n++ }
            (r / n shl 16) or (g / n shl 8) or b / n
        })
    }

    private fun blur(from: FloatArray, w: Int, h: Int, reach: Int): FloatArray {
        var now = from
        repeat(2) {
            val across = FloatArray(now.size)
            for (y in 0 until h) for (x in 0 until w) { var s = 0f; for (k in -reach..reach) s += now[y * w + (x + k).coerceIn(0, w - 1)]; across[y * w + x] = s / (2 * reach + 1) }
            val both = FloatArray(now.size)
            for (y in 0 until h) for (x in 0 until w) { var s = 0f; for (k in -reach..reach) s += across[(y + k).coerceIn(0, h - 1) * w + x]; both[y * w + x] = s / (2 * reach + 1) }
            now = both
        }
        return now
    }

    /** The level that best parts light from dark. */
    private fun split(layer: FloatArray): Float {
        val counts = IntArray(256)
        for (v in layer) counts[v.toInt().coerceIn(0, 255)]++
        val total = counts.indices.sumOf { it.toLong() * counts[it] }.toDouble()
        var under = 0
        var sum = 0.0
        var best = 128
        var most = -1.0
        for (t in 0..254) {
            under += counts[t]; sum += t.toDouble() * counts[t]
            val over = layer.size - under
            if (under == 0 || over == 0) continue
            val gap = sum / under - (total - sum) / over
            val v = under.toDouble() * over * gap * gap
            if (v > most) { most = v; best = t }
        }
        return best + 0.5f
    }

    private class Patch(val size: Int, val edge: List<Spot>)

    /** The biggest light patch, with any writing inside it counted as part of it. */
    private fun biggest(layer: FloatArray, w: Int, h: Int, level: Float): Patch? {
        val seen = BooleanArray(layer.size)
        val queue = IntArray(layer.size)
        fun flood(from: Int, out: BooleanArray?, wanted: (Int) -> Boolean): Int {
            var end = 0
            queue[end++] = from; seen[from] = true
            var k = 0
            while (k < end) {
                val i = queue[k++]
                out?.set(i, true)
                val x = i % w
                for (j in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, i - w, i + w)) if (j in layer.indices && !seen[j] && wanted(j)) { seen[j] = true; queue[end++] = j }
            }
            return end
        }
        var from = -1
        var most = 0
        for (i in layer.indices) if (!seen[i] && layer[i] > level) flood(i, null) { layer[it] > level }.let { if (it > most) { most = it; from = i } }
        if (from < 0 || most < layer.size / 12) return null
        seen.fill(false)
        val patch = BooleanArray(layer.size)
        flood(from, patch) { layer[it] > level }
        // What can be reached from the photo's edge without crossing the patch is outside. The rest is the page.
        patch.copyInto(seen)
        val outside = BooleanArray(layer.size)
        for (i in layer.indices) if (!seen[i] && (i % w == 0 || i % w == w - 1 || i < w || i >= layer.size - w)) flood(i, outside) { true }
        val edge = ArrayList<Spot>()
        for (y in 0 until h) {
            val first = (0 until w).firstOrNull { !outside[y * w + it] } ?: continue
            val last = (w - 1 downTo 0).first { !outside[y * w + it] }
            edge += Spot(first.toDouble(), y.toDouble()); edge += Spot(last + 1.0, y.toDouble())
            edge += Spot(first.toDouble(), y + 1.0); edge += Spot(last + 1.0, y + 1.0)
        }
        return Patch(outside.count { !it }, edge)
    }

    /** The outline a rubber band would make, clockwise as seen. */
    private fun hull(spots: List<Spot>): List<Spot> {
        val sorted = spots.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        fun half(list: List<Spot>): List<Spot> {
            val out = ArrayList<Spot>()
            for (p in list) { while (out.size >= 2 && Corners.cross(out[out.size - 2], out.last(), p) <= 0) out.removeAt(out.lastIndex); out += p }
            return out.dropLast(1)
        }
        return half(sorted) + half(sorted.asReversed())
    }

    /** Drops the outline's shortest-reaching sides until four are left, carrying on the ones either side until they meet. */
    private fun fourSides(outline: List<Spot>): List<Spot>? {
        val p = outline.toMutableList()
        while (p.size > 4) {
            var best = -1
            var least = Double.MAX_VALUE
            var where: Spot? = null
            for (i in p.indices) {
                val a = p[(i + p.size - 1) % p.size]; val b = p[i]; val c = p[(i + 1) % p.size]; val d = p[(i + 2) % p.size]
                val meet = meet(a, b, d, c) ?: continue
                // They have to meet beyond this side, not behind it.
                if ((meet.x - b.x) * (b.x - a.x) + (meet.y - b.y) * (b.y - a.y) < 0 || (meet.x - c.x) * (c.x - d.x) + (meet.y - c.y) * (c.y - d.y) < 0) continue
                val extra = Corners.space(listOf(b, meet, c))
                if (extra < least) { least = extra; best = i; where = meet }
            }
            if (best < 0) return null
            val next = (best + 1) % p.size
            p[best] = where!!
            p.removeAt(next)
        }
        return p.takeIf { it.size == 4 }
    }

    /** Where the line through [a] and [b] crosses the one through [c] and [d]. */
    private fun meet(a: Spot, b: Spot, c: Spot, d: Spot): Spot? {
        val bottom = (a.x - b.x) * (c.y - d.y) - (a.y - b.y) * (c.x - d.x)
        if (abs(bottom) < 1e-9) return null
        val m = a.x * b.y - a.y * b.x
        val n = c.x * d.y - c.y * d.x
        return Spot((m * (c.x - d.x) - (a.x - b.x) * n) / bottom, (m * (c.y - d.y) - (a.y - b.y) * n) / bottom)
    }

    private class Straight(val angle: Double, val far: Double, val votes: Float)

    /** The clearest straight lines in a layer. */
    private fun straight(layer: FloatArray, w: Int, h: Int): List<Straight> {
        val turns = 180
        val long = hypot(w.toDouble(), h.toDouble()).toInt() + 2
        val votes = FloatArray(turns * 2 * long)
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            val gx = layer[i + 1] - layer[i - 1] + layer[i + 2] - layer[i - 2]
            val gy = layer[i + w] - layer[i - w] + layer[i + 2 * w] - layer[i - 2 * w]
            val strong = hypot(gx, gy)
            if (strong < 5f) continue
            // Capped, so a page's faint edge can hold its own against bold print and furniture.
            val vote = min(strong, 14f)
            val angle = (Math.toDegrees(kotlin.math.atan2(gy.toDouble(), gx.toDouble())) + 360) % 180
            for (d in -4..4) {
                val t = ((angle.roundToInt() + d) % 180 + 180) % 180
                val r = Math.toRadians(t.toDouble())
                val far = (x * kotlin.math.cos(r) + y * kotlin.math.sin(r)).roundToInt() + long
                if (far in 0 until 2 * long) votes[t * 2 * long + far] += vote
            }
        }
        val out = ArrayList<Straight>()
        repeat(22) {
            var top = 0
            for (i in votes.indices) if (votes[i] > votes[top]) top = i
            if (votes[top] < 0.12f * min(w, h) * 6) return out
            val t = top / (2 * long)
            val far = top % (2 * long)
            out += Straight(Math.toRadians(t.toDouble()), (far - long).toDouble(), votes[top])
            for (dt in -5..5) for (df in -7..7) {
                val u = t + dt
                val f = if (u in 0 until turns) far + df else 2 * long - far + df
                if (f in 0 until 2 * long) votes[Math.floorMod(u, turns) * 2 * long + f] = 0f
            }
        }
        return out
    }

    /** Every believable page shape that four of the lines make. */
    private fun framed(lines: List<Straight>, w: Int, h: Int): List<List<Spot>> {
        fun meet(a: Straight, b: Straight): Spot? {
            val d = kotlin.math.sin(b.angle - a.angle)
            if (abs(d) < 0.35) return null
            return Spot((a.far * kotlin.math.sin(b.angle) - b.far * kotlin.math.sin(a.angle)) / d, (b.far * kotlin.math.cos(a.angle) - a.far * kotlin.math.cos(b.angle)) / d)
                .takeIf { it.x > -0.03 * w && it.x < 1.03 * w && it.y > -0.03 * h && it.y < 1.03 * h }
        }
        fun apart(a: Straight, b: Straight): Boolean { val d = abs(a.angle - b.angle) % Math.PI; return min(d, Math.PI - d) < 0.7 }
        val pairs = lines.indices.flatMap { i -> (i + 1 until lines.size).filter { apart(lines[i], lines[it]) }.map { lines[i] to lines[it] } }
        val out = ArrayList<List<Spot>>()
        for (i in pairs.indices) for (j in i + 1 until pairs.size) {
            val (a, c) = pairs[i]
            val (b, d) = pairs[j]
            val quad = listOf(meet(a, b) ?: continue, meet(b, c) ?: continue, meet(c, d) ?: continue, meet(d, a) ?: continue)
            val right = if (Corners.cross(quad[0], quad[1], quad[2]) > 0) quad else quad.asReversed()
            if (right.indices.any { Corners.cross(right[it], right[(it + 1) % 4], right[(it + 2) % 4]) < 0.01 * w * h }) continue
            if (Corners.space(right) > 0.12 * w * h) out += right
        }
        return out
    }

    /**
     * How much of the outline really is an edge, from 0 to 1, with the same side brighter all the way round. The worst
     * side counts most, since one good-looking line proves nothing.
     */
    private fun support(layers: List<FloatArray>, w: Int, h: Int, quad: List<Spot>): Double = layers.maxOf { layer ->
        listOf(1f, -1f).maxOf { way ->
            val sides = quad.indices.map { i ->
                val a = quad[i]; val b = quad[(i + 1) % 4]
                val long = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1.0)
                val nx = -(b.y - a.y) / long
                val ny = (b.x - a.x) / long
                var good = 0
                for (k in 1..39) {
                    val x = a.x + (b.x - a.x) * k / 40
                    val y = a.y + (b.y - a.y) * k / 40
                    fun at(d: Double): Float { val u = floor(x + nx * d).toInt(); val v = floor(y + ny * d).toInt(); return if (u in 0 until w && v in 0 until h) layer[v * w + u] else Float.NaN }
                    val near = at(0.0)
                    if ((-1..1).any { s -> val inner = at(s + 2.0); val outer = at(s - 2.0); (inner - outer) * way > 3 + 0.025f * near }) good++
                }
                good / 39.0
            }
            0.6 * sides.min() + 0.4 * sides.average()
        }
    }

    /** Moves each side to where the light changes most, close to where it is already. */
    private fun refine(snap: Snap, quad: List<Spot>): List<Spot> {
        val reach = max(snap.wide, snap.tall) / 110
        val lines = quad.indices.map { i ->
            val a = quad[i]; val b = quad[(i + 1) % 4]
            val long = hypot(b.x - a.x, b.y - a.y)
            if (long < 40) return quad
            val nx = -(b.y - a.y) / long
            val ny = (b.x - a.x) / long
            val found = ArrayList<Pair<Double, Double>>()
            for (k in 3..57) {
                val t = k / 60.0
                val x = a.x + (b.x - a.x) * t
                val y = a.y + (b.y - a.y) * t
                fun at(d: Int): Float { val u = (x + nx * d).roundToInt(); val v = (y + ny * d).roundToInt(); return if (u in 0 until snap.wide && v in 0 until snap.tall) luma(snap.dots[v * snap.wide + u]) else -1f }
                var best = 0
                var most = 12f
                for (d in -reach..reach) {
                    val inner = (at(d + 1) + at(d + 2) + at(d + 3)) / 3
                    val outer = (at(d - 1) + at(d - 2) + at(d - 3)) / 3
                    if (outer >= 0 && at(d - 3) >= 0 && inner - outer > most) { most = inner - outer; best = d }
                }
                if (most > 12f) found += t to best.toDouble()
            }
            if (found.size < 12) return@map a to b
            // The middle of many guesses, so a finger or a fold on the edge doesn't drag it off.
            val slopes = ArrayList<Double>()
            for (m in found.indices) for (n in m + 8 until found.size) slopes += (found[n].second - found[m].second) / (found[n].first - found[m].first)
            if (slopes.isEmpty()) return@map a to b
            val slope = slopes.sorted()[slopes.size / 2]
            val base = found.map { it.second - slope * it.first }.sorted()[found.size / 2]
            Spot(a.x + nx * base, a.y + ny * base) to Spot(b.x + nx * (base + slope), b.y + ny * (base + slope))
        }
        return quad.indices.map { i -> val (a, b) = lines[(i + 3) % 4]; val (c, d) = lines[i]; meet(a, b, c, d) ?: quad[i] }
    }

    /** The flattened page's shape: how many times taller than wide. Allows for the camera having been at an angle. */
    fun shape(snap: Snap, corners: Corners): Double {
        val p = corners.spots.map { Spot(it.x * snap.wide, it.y * snap.tall) }
        fun gap(a: Spot, b: Spot) = hypot(a.x - b.x, a.y - b.y)
        val across = (gap(p[0], p[1]) + gap(p[3], p[2])) / 2
        val down = (gap(p[0], p[3]) + gap(p[1], p[2])) / 2
        var shape = down / max(across, 1.0)
        // From where the sides would meet, work out how far away the camera was, and so the true shape.
        val h = map(p, 1.0, 1.0)
        val cx = snap.wide / 2.0
        val cy = snap.tall / 2.0
        val a = doubleArrayOf(h[0] - cx * h[6], h[3] - cy * h[6], h[6])
        val b = doubleArrayOf(h[1] - cx * h[7], h[4] - cy * h[7], h[7])
        val far = max(snap.wide, snap.tall).toDouble()
        if (abs(a[2] * b[2]) > 1e-3) {
            val focus = -(a[0] * b[0] + a[1] * b[1]) / (a[2] * b[2])
            // Phone cameras sit in this range. Anything else means the corners are too square to tell.
            if (focus > 0 && sqrt(focus) in 0.5 * far..2.5 * far) shape = sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2] * focus) / (a[0] * a[0] + a[1] * a[1] + a[2] * a[2] * focus))
        } else {
            // One pair of sides is still square on: assume an ordinary phone camera.
            val focus = 0.8 * far * 0.8 * far
            shape = sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2] * focus) / (a[0] * a[0] + a[1] * a[1] + a[2] * a[2] * focus))
        }
        for (known in listOf(A4, 1 / A4, LETTER, 1 / LETTER)) if (abs(shape / known - 1) < 0.035) return known
        return shape.coerceIn(0.1, 10.0)
    }

    /** The eight numbers that take places on the flat page to places in the photo. */
    private fun map(p: List<Spot>, wide: Double, tall: Double): DoubleArray {
        val dx1 = p[1].x - p[2].x; val dy1 = p[1].y - p[2].y
        val dx2 = p[3].x - p[2].x; val dy2 = p[3].y - p[2].y
        val sx = p[0].x - p[1].x + p[2].x - p[3].x
        val sy = p[0].y - p[1].y + p[2].y - p[3].y
        val bottom = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / bottom
        val h = (dx1 * sy - sx * dy1) / bottom
        return doubleArrayOf(
            (p[1].x - p[0].x + g * p[1].x) / wide, (p[3].x - p[0].x + h * p[3].x) / tall, p[0].x,
            (p[1].y - p[0].y + g * p[1].y) / wide, (p[3].y - p[0].y + h * p[3].y) / tall, p[0].y,
            g / wide, h / tall,
        )
    }

    /** Pulls the page out flat. Keeps about as much detail as the photo has. */
    fun flatten(snap: Snap, corners: Corners, longest: Int = 3508): Snap {
        if (corners == Corners.whole) return snap
        if (!corners.sound) throw CannotEdit("Those corners don't make a page. Move them so the lines don't cross.")
        val p = corners.spots.map { Spot(it.x * snap.wide, it.y * snap.tall) }
        fun gap(a: Spot, b: Spot) = hypot(a.x - b.x, a.y - b.y)
        val shape = shape(snap, corners)
        val across = max(gap(p[0], p[1]), gap(p[3], p[2]))
        val down = max(gap(p[0], p[3]), gap(p[1], p[2]))
        var w = max(across, down / shape)
        var h = w * shape
        val by = min(1.0, longest / max(w, h))
        w *= by; h *= by
        val wide = max(8, w.roundToInt())
        val tall = max(8, h.roundToInt())
        val m = map(p, wide.toDouble(), tall.toDouble())
        val out = IntArray(wide * tall)
        for (y in 0 until tall) for (x in 0 until wide) {
            val u = x + 0.5
            val v = y + 0.5
            val z = m[6] * u + m[7] * v + 1
            val px = ((m[0] * u + m[1] * v + m[2]) / z - 0.5).coerceIn(0.0, snap.wide - 1.001)
            val py = ((m[3] * u + m[4] * v + m[5]) / z - 0.5).coerceIn(0.0, snap.tall - 1.001)
            val ix = floor(px).toInt()
            val iy = floor(py).toInt()
            val fx = ((px - ix) * 256).toInt()
            val fy = ((py - iy) * 256).toInt()
            val i = iy * snap.wide + ix
            val a = snap.dots[i]; val b = snap.dots[i + 1]; val c = snap.dots[i + snap.wide]; val d = snap.dots[i + snap.wide + 1]
            var made = 0
            for (s in intArrayOf(16, 8, 0)) {
                val top = (a shr s and 255) * (256 - fx) + (b shr s and 255) * fx
                val low = (c shr s and 255) * (256 - fx) + (d shr s and 255) * fx
                made = made or ((top * (256 - fy) + low * fy + 32768 shr 16) shl s)
            }
            out[y * wide + x] = made
        }
        return Snap(wide, tall, out)
    }

    /** Turns it a quarter turn clockwise. */
    fun turn(snap: Snap): Snap {
        val out = IntArray(snap.dots.size)
        for (y in 0 until snap.tall) for (x in 0 until snap.wide) out[x * snap.tall + snap.tall - 1 - y] = snap.dots[y * snap.wide + x]
        return Snap(snap.tall, snap.wide, out)
    }

    /** Makes the paper evenly bright, so shadows and yellow light go. Changes [snap] itself. */
    fun even(snap: Snap) {
        val cell = max(8, max(snap.wide, snap.tall) / 56)
        val w = (snap.wide + cell - 1) / cell
        val h = (snap.tall + cell - 1) / cell
        val light = Array(3) { FloatArray(w * h) }
        val counts = IntArray(256)
        for (c in 0..2) for (cy in 0 until h) for (cx in 0 until w) {
            counts.fill(0)
            var n = 0
            for (y in cy * cell until min(snap.tall, (cy + 1) * cell) step 2) for (x in cx * cell until min(snap.wide, (cx + 1) * cell) step 2) { counts[snap.dots[y * snap.wide + x] shr (16 - 8 * c) and 255]++; n++ }
            var left = n / 8
            var v = 255
            while (v > 0 && left - counts[v] >= 0) left -= counts[v--]
            light[c][cy * w + cx] = v.toFloat()
        }
        // Where a picture or a thick heading covers a whole square, borrow the light from beside it.
        val paper = light.map { l ->
            val big = FloatArray(l.size) { i -> var top = 0f; for (dy in -2..2) for (dx in -2..2) top = max(top, l[(i / w + dy).coerceIn(0, h - 1) * w + (i % w + dx).coerceIn(0, w - 1)]); top }
            val back = FloatArray(l.size) { i -> var low = 255f; for (dy in -2..2) for (dx in -2..2) low = min(low, big[(i / w + dy).coerceIn(0, h - 1) * w + (i % w + dx).coerceIn(0, w - 1)]); low }
            blur(back, w, h, 1)
        }
        for (y in 0 until snap.tall) {
            val gy = ((y + 0.5f) / cell - 0.5f).coerceIn(0f, h - 1f)
            val y0 = min(gy.toInt(), h - 1)
            val y1 = min(y0 + 1, h - 1)
            val fy = gy - y0
            for (x in 0 until snap.wide) {
                val gx = ((x + 0.5f) / cell - 0.5f).coerceIn(0f, w - 1f)
                val x0 = min(gx.toInt(), w - 1)
                val x1 = min(x0 + 1, w - 1)
                val fx = gx - x0
                val d = snap.dots[y * snap.wide + x]
                var made = 0
                for (c in 0..2) {
                    val l = paper[c]
                    val here = (l[y0 * w + x0] * (1 - fx) + l[y0 * w + x1] * fx) * (1 - fy) + (l[y1 * w + x0] * (1 - fx) + l[y1 * w + x1] * fx) * fy
                    val s = 16 - 8 * c
                    made = made or (((d shr s and 255) * PAPER / here.coerceAtLeast(PAPER / 4)).roundToInt().coerceAtMost(255) shl s)
                }
                snap.dots[y * snap.wide + x] = made
            }
        }
    }

    /** A one-page PDF holding [jpeg] as it is, so nothing is lost by putting it in one. */
    fun pdf(jpeg: ByteArray, wide: Int, tall: Int, to: File) {
        val shape = tall.toDouble() / wide
        val page = when {
            abs(shape / A4 - 1) < 0.01 -> PDRectangle.A4
            abs(shape * A4 - 1) < 0.01 -> PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
            abs(shape / LETTER - 1) < 0.01 -> PDRectangle.LETTER
            abs(shape * LETTER - 1) < 0.01 -> PDRectangle(PDRectangle.LETTER.height, PDRectangle.LETTER.width)
            else -> (842f / max(wide, tall)).let { PDRectangle(wide * it, tall * it) }
        }
        PDDocument().use { document ->
            val sheet = PDPage(page)
            document.addPage(sheet)
            val picture = document.document.createCOSStream()
            picture.createRawOutputStream().use { it.write(jpeg) }
            fun name(s: String) = COSName.getPDFName(s)
            picture.setItem(COSName.TYPE, name("XObject"))
            picture.setItem(COSName.SUBTYPE, name("Image"))
            picture.setItem(name("Width"), COSInteger.get(wide.toLong()))
            picture.setItem(name("Height"), COSInteger.get(tall.toLong()))
            picture.setItem(name("ColorSpace"), name("DeviceRGB"))
            picture.setItem(name("BitsPerComponent"), COSInteger.get(8))
            picture.setItem(COSName.FILTER, name("DCTDecode"))
            sheet.cosObject.setItem(COSName.RESOURCES, COSDictionary().apply { setItem(name("XObject"), COSDictionary().apply { setItem(name("Photo"), picture) }) })
            val draw = document.document.createCOSStream()
            draw.createOutputStream(COSName.FLATE_DECODE).use { it.write("q ${tidy(page.width.toDouble())} 0 0 ${tidy(page.height.toDouble())} 0 0 cm /Photo Do Q".toByteArray()) }
            sheet.cosObject.setItem(COSName.CONTENTS, draw)
            document.save(to)
        }
    }

    private const val A4 = 1.41421
    private const val LETTER = 1.29412
    private const val PAPER = 246f
}
