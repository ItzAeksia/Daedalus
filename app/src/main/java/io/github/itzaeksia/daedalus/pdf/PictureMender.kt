package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSBoolean
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A picture, where it is on the page, and the file's copy of it. */
class Placed(val picture: Picture, val original: COSStream)

/** Removes part of a picture from the picture itself, and fills it with the paper around it. */
class PictureMender(private val document: PDDocument, private val penman: Penman? = null) {
    /** False once any picture had no clear paper colour near the box, so it may show. */
    var clean = true
        private set
    private var commonest: Pair<String, Long>? = null

    /**
     * New versions of the pictures [under] the box, without what's inside it. Scans are often stored in strips, so
     * [around] lists the page's other pictures: strips that line up are treated as one.
     */
    fun mend(under: List<Placed>, around: List<Placed>, area: Box): Map<Picture, COSStream> {
        val made = LinkedHashMap<Picture, COSStream>()
        val open = LinkedHashMap<Placed, Tile>()
        val few = ArrayList<Placed>()
        for (p in under) {
            if (p.picture.matrix.flat) continue
            val tile = tile(p.original)
            if (tile == null) few += p else open[p] = tile
        }
        // Layered scans keep the writing in a black and white picture on top, so look for the old words there first.
        for (p in few) made[p.picture] = finish(p, area) { copy -> mendFew(p, copy, area) }
        while (open.isNotEmpty()) {
            val (first, tile) = open.entries.first()
            val hole = Hole(first.picture.matrix, area, tile.wide, tile.tall)
            val group = arrayListOf(Laid(first, tile, 0, 0))
            for ((p, t) in open) if (p !== first) place(first, tile, p, t)?.let(group::add)
            // Neighbours the box doesn't touch still show what the paper looks like.
            val near = hole.reach()
            for (p in around) {
                if (p in open || !p.picture.box.grow(near).touches(area)) continue
                val t = runCatching { tile(p.original) }.getOrNull() ?: continue
                place(first, tile, p, t)?.let { group += Laid(p, t, it.x, it.y, onlyLook = true) }
            }
            group.forEach { open.remove(it.placed) }
            val window = Window(hole, group, penman != null)
            if (window.wide == 0) continue
            val channels = tile.sizes.map { (across, down) -> Channel(across, down, window.wide / across, window.tall / down) }
            for (g in group) g.tile.load(channels, window, g.x, g.y)
            val before = if (penman == null) emptyList() else channels.map(Channel::copy)
            if (!Mender.mend(channels, window.wide, window.tall, window.inside, window.outside).clean) clean = false
            penman?.write(before, channels, window.wide, window.tall, window.inside, window.outside)?.forEachIndexed { i, on -> if (on) window.changed[i] = true }
            for (g in group) if (!g.onlyLook) {
                g.tile.store(channels, window, g.x, g.y)
                made[g.placed.picture] = finish(g.placed, area) { copy -> g.tile.save(copy) }
            }
        }
        return made
    }

    private class Laid(val placed: Placed, val tile: Tile, val x: Int, val y: Int, val onlyLook: Boolean = false)

    /** Where [p] sits on [first]'s grid of dots, if the two line up exactly enough to be parts of one scan. */
    private fun place(first: Placed, a: Tile, p: Placed, b: Tile): Laid? {
        if (a.kind != b.kind) return null
        val m = first.picture.matrix
        val n = p.picture.matrix
        val size = hypot(m.a, m.b) / a.wide
        if (abs(m.a / a.wide - n.a / b.wide) + abs(m.b / a.wide - n.b / b.wide) + abs(m.c / a.tall - n.c / b.tall) + abs(m.d / a.tall - n.d / b.tall) > 0.003 * size) return null
        // The top left corner of a picture is at (0, 1) on its square.
        val back = m.back()
        val px = n.x(0.0, 1.0)
        val py = n.y(0.0, 1.0)
        val x = back.x(px, py) * a.wide
        val y = (1 - back.y(px, py)) * a.tall
        if (abs(x) > 1e6 || abs(y) > 1e6) return null
        val left = x.roundToInt()
        val top = y.roundToInt()
        if (abs(x - left) > 0.3 || abs(y - top) > 0.3 || a.sizes.any { (w, h) -> left % w != 0 || top % h != 0 }) return null
        return Laid(p, b, left, top)
    }

    private fun finish(p: Placed, area: Box, save: (COSStream) -> Unit): COSStream {
        val copy = document.document.createCOSStream()
        for ((key, value) in p.original.entrySet()) if (key.name !in SKIPPED) copy.setItem(key, value)
        save(copy)
        // A picture can have a second one that says where it's see-through. Scans often keep the writing's shape in there.
        for (name in listOf("SMask", "Mask")) p.original.stream(name)?.let { mask ->
            val done = PictureMender(document).mend(listOf(Placed(Picture(p.picture.piece, p.picture.instruction, null, p.picture.matrix, null), mask)), emptyList(), area)
            done.values.firstOrNull()?.let { copy.setItem(COSName.getPDFName(name), it) }
        }
        return copy
    }

    /** Which dots are inside the box, even if the picture is turned or tilted. */
    private class Hole(matrix: Matrix, private val area: Box, wide: Int, tall: Int) {
        private val toPage = Matrix(1.0 / wide, 0.0, 0.0, -1.0 / tall, 0.0, 1.0) * matrix
        private val range = toPage.back().box(area.left, area.bottom, area.right, area.top)
        val left = floor(range.left).coerceIn(-1e8, 1e8).toInt()
        val right = ceil(range.right).coerceIn(-1e8, 1e8).toInt()
        val top = floor(range.bottom).coerceIn(-1e8, 1e8).toInt()
        val bottom = ceil(range.top).coerceIn(-1e8, 1e8).toInt()

        fun room() = ((right - left + bottom - top) / 6).coerceIn(48, 160)
        /** The same in page units. */
        fun reach() = room() * hypot(toPage.a, toPage.b)

        /** Any dot the box touches at all counts. */
        fun has(x: Int, y: Int): Boolean {
            if (x < left || x >= right || y < top || y >= bottom) return false
            val px = toPage.x(x + 0.5, y + 0.5)
            val py = toPage.y(x + 0.5, y + 0.5)
            val rx = (abs(toPage.a) + abs(toPage.c)) / 2
            val ry = (abs(toPage.b) + abs(toPage.d)) / 2
            return px + rx > area.left && px - rx < area.right && py + ry > area.bottom && py - ry < area.top
        }
    }

    /** The hole and enough paper around it to match, in steps of 16 dots. */
    private class Window(hole: Hole, group: List<Laid>, writing: Boolean) {
        val left: Int
        val top: Int
        val wide: Int
        val tall: Int
        val inside: BooleanArray
        val outside: BooleanArray
        /** What needs writing back: the hole, and any new ink. */
        val changed: BooleanArray

        init {
            // New words can be longer than the old ones, so look further along the line.
            val room = if (writing) maxOf(hole.room(), minOf(hole.right - hole.left, 900), 200) else hole.room()
            val l = maxOf(hole.left - room, group.minOf { it.x })
            val t = maxOf(hole.top - room, group.minOf { it.y })
            val r = minOf(hole.right + room, group.maxOf { it.x + it.tile.wide })
            val b = minOf(hole.bottom + room, group.maxOf { it.y + it.tile.tall })
            left = Math.floorDiv(l, 16) * 16
            top = Math.floorDiv(t, 16) * 16
            wide = if (r <= l || b <= t) 0 else -Math.floorDiv(-r, 16) * 16 - left
            tall = if (wide == 0) 0 else -Math.floorDiv(-b, 16) * 16 - top
            if (wide.toLong() * tall > 60_000_000L) throw CannotEdit("That's too much of a very large picture to do at once. Try a smaller box.")
            outside = BooleanArray(wide * tall) { true }
            for (g in group) for (y in maxOf(top, g.y) until minOf(top + tall, g.y + g.tile.tall))
                for (x in maxOf(left, g.x) until minOf(left + wide, g.x + g.tile.wide)) outside[(y - top) * wide + x - left] = false
            inside = BooleanArray(wide * tall) { !outside[it] && hole.has(left + it % wide, top + it / wide) }
            changed = inside.copyOf()
        }
    }

    /** One stored picture, opened so its dots can be changed. */
    private abstract class Tile(val wide: Int, val tall: Int, val kind: String, val sizes: List<Pair<Int, Int>>) {
        abstract fun load(channels: List<Channel>, window: Window, x: Int, y: Int)
        abstract fun store(channels: List<Channel>, window: Window, x: Int, y: Int)
        abstract fun save(copy: COSStream)
    }

    private class JpegTile(private val jpeg: Jpeg, private val settings: COSDictionary?, kind: String) : Tile(jpeg.width, jpeg.height, kind, jpeg.parts.map { it.across to it.down }) {
        private inline fun squares(channels: List<Channel>, window: Window, ox: Int, oy: Int, each: (Jpeg.Part, Channel, Int, Int, Int, Int) -> Unit) {
            for ((part, c) in jpeg.parts.zip(channels)) {
                // Where this channel's window starts, in the picture's own dots.
                val x0 = (window.left - ox) / part.across
                val y0 = (window.top - oy) / part.down
                for (row in maxOf(0, Math.floorDiv(y0, 8))..minOf(part.rows - 1, Math.floorDiv(y0 + c.tall - 1, 8)))
                    for (column in maxOf(0, Math.floorDiv(x0, 8))..minOf(part.rowLength - 1, Math.floorDiv(x0 + c.wide - 1, 8))) each(part, c, column, row, x0, y0)
            }
        }

        override fun load(channels: List<Channel>, window: Window, x: Int, y: Int) {
            val square = FloatArray(64)
            squares(channels, window, x, y) { part, c, column, row, x0, y0 ->
                jpeg.read(part, column, row, square)
                for (v in 0..7) for (u in 0..7) {
                    val cx = column * 8 + u - x0
                    val cy = row * 8 + v - y0
                    // Padding past the picture's edge would overwrite the next strip.
                    if (cx in 0 until c.wide && cy in 0 until c.tall && (column * 8 + u) * part.across < wide && (row * 8 + v) * part.down < tall) c.dots[cy * c.wide + cx] = square[v * 8 + u]
                }
            }
        }

        override fun store(channels: List<Channel>, window: Window, x: Int, y: Int) {
            val square = FloatArray(64)
            squares(channels, window, x, y) { part, c, column, row, x0, y0 ->
                val w = 8 * part.across
                val h = 8 * part.down
                val l = x + column * w - window.left
                val t = y + row * h - window.top
                if ((maxOf(0, t) until minOf(window.tall, t + h)).any { v -> (maxOf(0, l) until minOf(window.wide, l + w)).any { u -> window.changed[v * window.wide + u] } }) {
                    jpeg.read(part, column, row, square)
                    for (v in 0..7) for (u in 0..7) {
                        val cx = column * 8 + u - x0
                        val cy = row * 8 + v - y0
                        // Padding is filled from the last real dot, so nothing of the old picture lingers there.
                        val rx = minOf(cx, (wide - 1) / part.across - x0)
                        val ry = minOf(cy, (tall - 1) / part.down - y0)
                        if (rx in 0 until c.wide && ry in 0 until c.tall) square[v * 8 + u] = c.dots[ry * c.wide + rx]
                    }
                    jpeg.write(part, column, row, square)
                }
            }
        }

        override fun save(copy: COSStream) {
            copy.createRawOutputStream().use { it.write(jpeg.save()) }
            copy.setItem(COSName.FILTER, COSName.DCT_DECODE)
            settings?.let { copy.setItem(COSName.DECODE_PARMS, it) }
        }
    }

    private inner class PlainTile(private val data: ByteArray, wide: Int, tall: Int, private val parts: Int, kind: String) : Tile(wide, tall, kind, List(parts) { 1 to 1 }) {
        private inline fun dots(window: Window, ox: Int, oy: Int, each: (Int, Int, Int) -> Unit) {
            for (y in maxOf(0, window.top - oy) until minOf(tall, window.top + window.tall - oy)) for (x in maxOf(0, window.left - ox) until minOf(wide, window.left + window.wide - ox))
                each(x, y, (y + oy - window.top) * window.wide + x + ox - window.left)
        }

        override fun load(channels: List<Channel>, window: Window, x: Int, y: Int) =
            dots(window, x, y) { px, py, at -> for (n in 0 until parts) channels[n].dots[at] = (data[(py * wide + px) * parts + n].toInt() and 0xff).toFloat() }

        override fun store(channels: List<Channel>, window: Window, x: Int, y: Int) = dots(window, x, y) { px, py, at ->
            if (window.changed[at]) for (n in 0 until parts) data[(py * wide + px) * parts + n] = (channels[n].dots[at] + 0.5f).toInt().coerceIn(0, 255).toByte()
        }

        override fun save(copy: COSStream) = pack(copy, data, wide, tall, parts, 8)
    }

    /** Null if it has so few colours that it needs [mendFew]. */
    private fun tile(original: COSStream): Tile? {
        val kinds = kinds(original)
        val space = "${original.at("ColorSpace")?.let { if (it is COSName) it.name else colourName(it) }}"
        return when (kinds.lastOrNull()) {
            "DCTDecode", "DCT" -> {
                val jpeg = Jpeg.open(PDStream(original).createInputStream(listOf("DCTDecode", "DCT")).use { it.readBytes() })
                if (jpeg.parts.any { it.across !in SHRUNK || it.down !in SHRUNK }) throw CannotEdit(UNKNOWN)
                val settings = (original.at("DecodeParms") ?: original.at("DP")).let { p -> if (p is COSArray) (if (p.size() > 0) p.getObject(p.size() - 1) else null) else p } as? COSDictionary
                JpegTile(jpeg, settings, "jpeg $space ${jpeg.parts.map { it.across to it.down }}")
            }
            "JPXDecode", "JBIG2Decode" -> throw CannotEdit(UNKNOWN)
            else -> {
                val d = details(original)
                if (d.bits != 8 || space == "Indexed" || space == "I") null else PlainTile(d.data, d.wide, d.tall, d.parts, "plain $space ${d.parts}")
            }
        }
    }

    private class Details(val data: ByteArray, val wide: Int, val tall: Int, val parts: Int, val bits: Int)

    private fun details(original: COSStream): Details {
        val wide = original.at("Width").number().toInt()
        val tall = original.at("Height").number().toInt()
        if (wide <= 0 || tall <= 0 || wide.toLong() * tall > 400_000_000L) throw CannotEdit(UNKNOWN)
        val data = try { original.decoded() } catch (e: Exception) { throw CannotEdit(UNKNOWN) }
        val stencil = (original.at("ImageMask") as? COSBoolean)?.value == true
        val fax = kinds(original).lastOrNull().orEmpty().startsWith("CC")
        val bits = if (stencil || fax) 1 else original.at("BitsPerComponent").number().toInt()
        val parts = if (stencil || fax) 1 else count(original.at("ColorSpace"))
        if (bits !in intArrayOf(1, 2, 4, 8) || parts == 0 || data.size < (wide * parts * bits + 7) / 8 * tall) throw CannotEdit(UNKNOWN)
        return Details(data, wide, tall, parts, bits)
    }

    private fun kinds(stream: COSDictionary): List<String> = when (val f = stream.at("Filter")) {
        is COSName -> listOf(f.name)
        is COSArray -> (0 until f.size()).mapNotNull { (f.getObject(it) as? COSName)?.name }
        else -> emptyList()
    }

    /** Black and white, or picked from a short list of colours, so shades can't be mixed. Reuses dots of paper from close by. */
    private fun mendFew(p: Placed, copy: COSStream, area: Box) {
        val d = details(p.original)
        val hole = Hole(p.picture.matrix, area, d.wide, d.tall)
        val row = (d.wide * d.parts * d.bits + 7) / 8
        val mask = (1 shl d.bits) - 1
        fun slide(x: Int, n: Int) = 8 - d.bits - (x * d.parts + n) * d.bits % 8
        fun at(x: Int, y: Int, n: Int) = y * row + (x * d.parts + n) * d.bits / 8
        fun get(x: Int, y: Int): Long {
            var colour = 0L
            for (n in 0 until d.parts) colour = colour shl d.bits or (d.data[at(x, y, n)].toInt() shr slide(x, n) and mask).toLong()
            return colour
        }
        fun set(x: Int, y: Int, colour: Long) {
            for (n in 0 until d.parts) {
                val i = at(x, y, n)
                val value = (colour shr (d.bits * (d.parts - 1 - n))).toInt() and mask
                d.data[i] = (d.data[i].toInt() and (mask shl slide(x, n)).inv() or (value shl slide(x, n))).toByte()
            }
        }
        val window = Window(hole, listOf(Laid(p, object : Tile(d.wide, d.tall, "", emptyList()) {
            override fun load(channels: List<Channel>, window: Window, x: Int, y: Int) = Unit
            override fun store(channels: List<Channel>, window: Window, x: Int, y: Int) = Unit
            override fun save(copy: COSStream) = Unit
        }, 0, 0)), penman != null)
        val was = if (penman == null) LongArray(0) else LongArray(window.wide * window.tall) { if (window.outside[it]) 0 else get(window.left + it % window.wide, window.top + it / window.wide) }
        val kind = "${colourName(p.original.at("ColorSpace"))} ${d.bits} ${d.parts}"
        val counts = HashMap<Long, Int>()
        val spots = window.inside.indices.filter { !window.inside[it] && !window.outside[it] }
        for (i in spots) counts.merge(get(window.left + i % window.wide, window.top + i / window.wide), 1, Int::plus)
        val known = counts.values.sum()
        val common = counts.maxByOrNull { it.value }?.takeIf { known >= 40 }?.key ?: commonest?.takeIf { it.first == kind }?.second
            ?: throw CannotEdit("The box covers a whole strip of this scan. Try a slightly smaller box.")
        commonest = kind to common

        // One flat colour of paper is simple. Speckled paper is copied in squares, or a flat patch would show.
        val speckled = known >= 40 && counts.getValue(common) < 0.97 * known
        val colours = if (speckled) looks(p.original, d) else null
        val squares = if (colours == null) emptyList() else {
            val channels = List(colours.first().size) { n ->
                Channel(1, 1, window.wide, window.tall).also { c ->
                    for (i in c.dots.indices) if (!window.outside[i]) c.dots[i] = colours[get(window.left + i % window.wide, window.top + i / window.wide).toInt()][n]
                    soften(c, window)
                }
            }
            Mender.clearSquares(channels, window.wide, window.tall, window.inside, window.outside)
        }
        if (squares.isEmpty()) {
            // Mostly ink nearby, so a flat colour could show.
            if (speckled && counts.getValue(common) < 0.7 * known) clean = false
            for (i in window.inside.indices) if (window.inside[i]) set(window.left + i % window.wide, window.top + i / window.wide, common)
        } else {
            val random = java.util.Random(known.toLong())
            for (sy in 0 until window.tall step 16) for (sx in 0 until window.wide step 16) {
                if ((0 until 256).none { window.inside[(sy + it / 16) * window.wide + sx + it % 16] }) continue
                val near = squares.sortedBy { abs(it % window.wide - sx) + 2 * abs(it / window.wide - sy) }.take(8)
                val from = near[random.nextInt(near.size)]
                for (y in 0 until 16) for (x in 0 until 16) {
                    if (window.inside[(sy + y) * window.wide + sx + x]) set(window.left + sx + x, window.top + sy + y, get(window.left + from % window.wide + x, window.top + from / window.wide + y))
                }
            }
        }
        if (penman != null) writeFew(p, d, window, was, ::get, ::set)
        pack(copy, d.data, d.wide, d.tall, d.parts, d.bits)
    }

    /** Only a few colours to write with, so each dot is either ink or paper. */
    private fun writeFew(p: Placed, d: Details, window: Window, was: LongArray, get: (Int, Int) -> Long, set: (Int, Int, Long) -> Unit) {
        val colours = looks(p.original, d) ?: return
        fun channels(of: (Int) -> Long) = List(colours.first().size) { n -> Channel(1, 1, window.wide, window.tall).also { c -> for (i in c.dots.indices) if (!window.outside[i]) c.dots[i] = colours[of(i).toInt()][n] } }
        fun now(i: Int) = get(window.left + i % window.wide, window.top + i / window.wide)
        val before = channels { was[it] }
        val after = channels(::now)
        val paper = after.map(Channel::copy)
        val touched = penman!!.write(before, after, window.wide, window.tall, window.inside, window.outside) ?: return
        for (i in touched.indices) if (touched[i]) {
            // Nearer the ink than the paper: use whichever colour on the list is closest to it.
            val moved = after.indices.sumOf { abs(after[it].dots[i] - paper[it].dots[i]).toDouble() }
            if (moved < 20) continue
            val best = colours.indices.minBy { k -> after.indices.sumOf { n -> (colours[k][n] - after[n].dots[i]).toDouble().let { v -> v * v } } }
            set(window.left + i % window.wide, window.top + i / window.wide, best.toLong())
        }
    }

    /** Speckles only make sense from a little further back, so average each dot with its neighbours outside the hole. */
    private fun soften(c: Channel, window: Window) {
        val was = c.dots.copyOf()
        for (y in 0 until c.tall) for (x in 0 until c.wide) {
            var sum = 0f
            var count = 0
            for (b in maxOf(0, y - 2)..minOf(c.tall - 1, y + 2)) for (a in maxOf(0, x - 2)..minOf(c.wide - 1, x + 2)) {
                val i = b * c.wide + a
                if (!window.inside[i] && !window.outside[i]) { sum += was[i]; count++ }
            }
            if (count > 0) c.dots[y * c.wide + x] = sum / count
        }
    }

    /** What each colour on the list looks like, as numbers from 0 to 255. Null if there's no list to look it up in. */
    private fun looks(original: COSStream, d: Details): List<FloatArray>? {
        val space = original.at("ColorSpace")
        if (d.parts != 1) return null
        if (space !is COSArray || colourName(space) !in setOf("Indexed", "I")) return List(1 shl d.bits) { floatArrayOf(it * 255f / ((1 shl d.bits) - 1)) }
        val each = count(space.getObject(1)).takeIf { it > 0 } ?: return null
        val table = when (val t = space.getObject(3)) { is COSString -> t.bytes; is COSStream -> t.decoded(); else -> return null }
        return List(1 shl d.bits) { i -> FloatArray(each) { n -> (table.getOrElse(i * each + n) { 0 }.toInt() and 0xff).toFloat() } }
    }

    private fun pack(copy: COSStream, data: ByteArray, wide: Int, tall: Int, parts: Int, bits: Int) {
        val packed = shape(data, (wide * parts * bits + 7) / 8, tall, maxOf(1, parts * bits / 8), bits == 8 && "Indexed" != colourName(copy.at("ColorSpace")))
        copy.createOutputStream(COSName.FLATE_DECODE).use { it.write(packed) }
        copy.setItem(COSName.DECODE_PARMS, COSDictionary().apply {
            setItem(COSName.PREDICTOR, COSInteger.get(15)); setItem(COSName.COLORS, COSInteger.get(parts.toLong()))
            setItem(COSName.BITS_PER_COMPONENT, COSInteger.get(bits.toLong())); setItem(COSName.COLUMNS, COSInteger.get(wide.toLong()))
        })
        copy.setItem(COSName.BITS_PER_COMPONENT, COSInteger.get(bits.toLong()))
    }

    private fun colourName(space: COSBase?): String = when (space) { is COSName -> space.name; is COSArray -> (space.getObject(0) as? COSName)?.name.orEmpty(); else -> "" }

    /** How many numbers make up one dot. Zero if it's a kind this doesn't know. */
    private fun count(space: COSBase?): Int = when (colourName(space)) {
        "DeviceGray", "CalGray", "Indexed", "Separation", "G", "I" -> 1
        "DeviceRGB", "CalRGB", "Lab", "RGB" -> 3
        "DeviceCMYK", "CMYK" -> 4
        "ICCBased" -> ((space as COSArray).getObject(1) as? COSDictionary)?.at("N").number().toInt()
        "DeviceN" -> ((space as COSArray).getObject(1) as? COSArray)?.size() ?: 0
        else -> 0
    }

    /** Stores each row as its difference from the last, which packs far smaller. */
    private fun shape(data: ByteArray, row: Int, tall: Int, step: Int, full: Boolean): ByteArray {
        val out = ByteArrayOutputStream((row + 1) * tall)
        val tries = Array(5) { ByteArray(row) }
        for (y in 0 until tall) {
            val at = y * row
            if (!full) { out.write(0); out.write(data, at, row); continue }
            var best = 0
            var least = Long.MAX_VALUE
            for (kind in intArrayOf(1, 2, 4)) {
                var sum = 0L
                for (x in 0 until row) {
                    val a = if (x >= step) data[at + x - step].toInt() and 0xff else 0
                    val b = if (y > 0) data[at + x - row].toInt() and 0xff else 0
                    val guess = when (kind) {
                        1 -> a
                        2 -> b
                        else -> {
                            val c = if (x >= step && y > 0) data[at + x - row - step].toInt() and 0xff else 0
                            val p = a + b - c
                            val pa = abs(p - a); val pb = abs(p - b); val pc = abs(p - c)
                            if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
                        }
                    }
                    val d = (data[at + x] - guess).toByte()
                    tries[kind][x] = d
                    sum += abs(d.toInt())
                }
                if (sum < least) { least = sum; best = kind }
            }
            out.write(best)
            out.write(tries[best])
        }
        return out.toByteArray()
    }

    private companion object {
        const val UNKNOWN = "There's a kind of picture under the box that Daedalus can't change yet, so nothing was hidden."
        val SHRUNK = intArrayOf(1, 2, 4)
        val SKIPPED = setOf("Length", "Filter", "DecodeParms", "F", "FFilter", "FDecodeParms", "DL", "Alternates", "OPI", "Metadata", "PieceInfo", "Thumb")
    }
}
