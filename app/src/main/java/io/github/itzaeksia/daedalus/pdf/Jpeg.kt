package io.github.itzaeksia.daedalus.pdf

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A JPEG opened up into its 8 by 8 squares, so a few can be changed and the rest put back exactly as they were.
 * Saving a JPEG the usual way slightly changes the whole picture, and its colours can shift.
 */
class Jpeg private constructor(
    val width: Int, val height: Int,
    val parts: List<Part>,
    private val kept: List<ByteArray>,
    private val tables: Array<IntArray?>,
) {
    /** One colour channel. Colour is often stored smaller than brightness: [across] and [down] say by how much. */
    class Part internal constructor(internal val id: Int, internal val h: Int, internal val v: Int, internal val table: Int) {
        var across = 1; internal set
        var down = 1; internal set
        /** Size in squares, and in squares once padded out to whole groups. */
        var wide = 0; internal set
        var tall = 0; internal set
        internal var rowLength = 0
        internal var rows = 0
        internal lateinit var squares: ShortArray
        internal var before = 0
        internal var dc: Huffman? = null
        internal var ac: Huffman? = null
    }

    private fun steps(part: Part) = tables[part.table] ?: throw IllegalStateException("No step sizes")

    /** The dots of one square, 0 to 255 but not rounded or clipped, so nothing is lost by writing them back. */
    fun read(part: Part, column: Int, row: Int, into: FloatArray) {
        val step = steps(part)
        val at = (row * part.rowLength + column) * 64
        val middle = FloatArray(64)
        for (v in 0..7) for (x in 0..7) {
            var sum = 0f
            for (u in 0..7) { val c = part.squares[at + v * 8 + u]; if (c.toInt() != 0) sum += c * step[v * 8 + u] * WAVES[u * 8 + x] }
            middle[v * 8 + x] = sum
        }
        for (x in 0..7) for (y in 0..7) {
            var sum = 0f
            for (v in 0..7) sum += middle[v * 8 + x] * WAVES[v * 8 + y]
            into[y * 8 + x] = sum + 128
        }
    }

    fun write(part: Part, column: Int, row: Int, from: FloatArray) {
        val step = steps(part)
        val at = (row * part.rowLength + column) * 64
        val middle = FloatArray(64)
        for (y in 0..7) for (u in 0..7) {
            var sum = 0f
            for (x in 0..7) sum += (from[y * 8 + x] - 128) * WAVES[u * 8 + x]
            middle[y * 8 + u] = sum
        }
        for (u in 0..7) for (v in 0..7) {
            var sum = 0f
            for (y in 0..7) sum += middle[y * 8 + u] * WAVES[v * 8 + y]
            part.squares[at + v * 8 + u] = (sum / step[v * 8 + u]).roundToInt().coerceIn(-1023, 1023).toShort()
        }
    }

    fun save(): ByteArray {
        val out = ByteArrayOutputStream()
        fun two(n: Int) { out.write(n shr 8); out.write(n) }
        two(0xFFD8)
        kept.forEach(out::write)
        two(if (tables.any { t -> t != null && t.any { it > 255 } }) 0xFFC1 else 0xFFC0)
        two(8 + 3 * parts.size); out.write(8); two(height); two(width); out.write(parts.size)
        for (p in parts) { out.write(p.id); out.write(p.h shl 4 or p.v); out.write(p.table) }

        // Everything goes in one pass if the rules allow it, or one pass for each channel.
        val passes = if (parts.size > 1 && parts.sumOf { it.h * it.v } <= 10) listOf(parts) else parts.map(::listOf)
        for (pass in passes) {
            val counts = Array(4) { IntArray(257) }
            walk(pass) { part, at -> encode(part, at) { kind, symbol, _, _ -> counts[2 * kind + table(part)][symbol]++ } }
            val codes = Array(4) { i -> if (counts[i].any { it > 0 }) Huffman.best(counts[i]) else null }
            codes.forEachIndexed { i, code ->
                if (code == null) return@forEachIndexed
                two(0xFFC4); two(19 + code.symbols.size); out.write((i / 2 shl 4) or (i % 2))
                for (n in 1..16) out.write(code.lengths[n])
                out.write(code.symbols)
            }
            two(0xFFDA); two(6 + 2 * pass.size); out.write(pass.size)
            for (p in pass) { out.write(p.id); out.write(table(p) * 0x11) }
            out.write(0); out.write(63); out.write(0)
            var held = 0L
            var bits = 0
            fun put(value: Int, length: Int) {
                held = held shl length or (value.toLong() and ((1L shl length) - 1))
                bits += length
                while (bits >= 8) {
                    val byte = (held shr (bits - 8)).toInt() and 0xff
                    out.write(byte)
                    if (byte == 0xff) out.write(0)
                    bits -= 8
                }
            }
            walk(pass) { part, at ->
                encode(part, at) { kind, symbol, value, length ->
                    val code = codes[2 * kind + table(part)]!!
                    put(code.code[symbol], code.size[symbol])
                    if (length > 0) put(value, length)
                }
            }
            if (bits > 0) put((1 shl (8 - bits)) - 1, 8 - bits)
        }
        two(0xFFD9)
        return out.toByteArray()
    }

    private fun table(part: Part) = if (part === parts[0] || parts.size == 4 && part === parts[3]) 0 else 1

    /** Visits every square in the order JPEG stores them. */
    private inline fun walk(pass: List<Part>, each: (Part, Int) -> Unit) {
        pass.forEach { it.before = 0 }
        if (pass.size == 1) {
            val p = pass[0]
            for (y in 0 until p.tall) for (x in 0 until p.wide) each(p, (y * p.rowLength + x) * 64)
        } else {
            val across = pass[0].rowLength / pass[0].h
            val down = pass[0].rows / pass[0].v
            for (my in 0 until down) for (mx in 0 until across) for (p in pass) for (v in 0 until p.v) for (h in 0 until p.h)
                each(p, ((my * p.v + v) * p.rowLength + mx * p.h + h) * 64)
        }
    }

    private inline fun encode(part: Part, at: Int, emit: (Int, Int, Int, Int) -> Unit) {
        val s = part.squares
        val step = s[at] - part.before
        part.before = s[at].toInt()
        val first = bitsIn(step)
        emit(0, first, if (step < 0) step - 1 else step, first)
        var zeros = 0
        for (k in 1..63) {
            val c = s[at + ORDER[k]].toInt()
            if (c == 0) { zeros++; continue }
            while (zeros > 15) { emit(1, 0xF0, 0, 0); zeros -= 16 }
            val length = bitsIn(c)
            emit(1, zeros shl 4 or length, if (c < 0) c - 1 else c, length)
            zeros = 0
        }
        if (zeros > 0) emit(1, 0, 0, 0)
    }

    /** The variable-length codes a JPEG is packed with. */
    internal class Huffman(val lengths: IntArray, val symbols: ByteArray) {
        val code = IntArray(257)
        val size = IntArray(257)
        private val quick = IntArray(512) { -1 }
        private val top = IntArray(18) { -1 }
        private val offset = IntArray(17)

        init {
            var next = 0
            var i = 0
            for (n in 1..16) {
                offset[n] = i - next
                repeat(lengths[n]) {
                    if (i >= symbols.size) return@repeat
                    val s = symbols[i++].toInt() and 0xff
                    code[s] = next; size[s] = n
                    if (n <= 9) for (k in 0 until (1 shl (9 - n))) ((next shl (9 - n)) + k).let { if (it < 512) quick[it] = n shl 8 or s }
                    next++
                }
                top[n] = if (lengths[n] > 0) next - 1 else -1
                next = next shl 1
            }
        }

        fun read(from: Bits): Int {
            val fast = quick[from.peek(9)]
            if (fast >= 0) { from.skip(fast shr 8); return fast and 0xff }
            var c = 0
            for (n in 1..16) {
                c = c shl 1 or from.take(1)
                if (top[n] >= 0 && c <= top[n] && c + offset[n] in symbols.indices && c + offset[n] >= 0) return symbols[c + offset[n]].toInt() and 0xff
            }
            return 0
        }

        companion object {
            /** The shortest codes for these counts, by the recipe in the JPEG standard (K.2). */
            fun best(counts: IntArray): Huffman {
                val f = counts.map { it.toLong() }.toLongArray()
                f[256] = 1
                val length = IntArray(257)
                val other = IntArray(257) { -1 }
                while (true) {
                    var a = -1
                    var b = -1
                    for (i in 0..256) if (f[i] > 0 && (a < 0 || f[i] <= f[a])) a = i
                    for (i in 0..256) if (i != a && f[i] > 0 && (b < 0 || f[i] <= f[b])) b = i
                    if (b < 0) break
                    f[a] += f[b]; f[b] = 0
                    var x = a
                    length[x]++
                    while (other[x] >= 0) { x = other[x]; length[x]++ }
                    other[x] = b
                    x = b
                    length[x]++
                    while (other[x] >= 0) { x = other[x]; length[x]++ }
                }
                val n = IntArray(258)
                for (i in 0..256) if (length[i] > 0) n[length[i]]++
                for (i in 257 downTo 17) while (n[i] > 0) {
                    var j = i - 2
                    while (n[j] == 0) j--
                    n[i] -= 2; n[i - 1]++; n[j + 1] += 2; n[j]--
                }
                var last = 16
                while (n[last] == 0) last--
                n[last]--
                val symbols = (0..255).filter { length[it] > 0 }.sortedWith(compareBy({ length[it] }, { it })).map { it.toByte() }.toByteArray()
                return Huffman(n.copyOf(17), symbols)
            }
        }
    }

    internal class Bits(private val data: ByteArray, var at: Int) {
        private var held = 0L
        private var count = 0

        private fun fill(need: Int) {
            while (count < need) {
                var byte = 0
                if (at < data.size) {
                    byte = data[at].toInt() and 0xff
                    // A marker ends the pass. Past it, a damaged file reads as zeros.
                    if (byte == 0xff) { if (at + 1 < data.size && data[at + 1].toInt() == 0) at += 2 else byte = 0 } else at++
                }
                held = held shl 8 or byte.toLong()
                count += 8
            }
        }

        fun peek(n: Int): Int { fill(n); return (held shr (count - n)).toInt() and ((1 shl n) - 1) }
        fun skip(n: Int) { count -= n }
        fun take(n: Int): Int { if (n == 0) return 0; val v = peek(n); count -= n; return v }
        fun signed(n: Int): Int { if (n == 0) return 0; val v = take(n); return if (v < 1 shl (n - 1)) v - (1 shl n) + 1 else v }
        fun restart() { held = 0; count = 0 }
    }

    companion object {
        private val ORDER = intArrayOf(
            0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
            35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63,
        )
        private val WAVES = FloatArray(64) { i -> ((if (i / 8 == 0) sqrt(0.125) else 0.5) * cos((2 * (i % 8) + 1) * (i / 8) * PI / 16)).toFloat() }
        private fun bitsIn(n: Int) = 32 - Integer.numberOfLeadingZeros(abs(n))
        private fun no(): Nothing = throw CannotEdit("This picture is a kind of JPEG Daedalus can't change yet.")

        fun open(data: ByteArray): Jpeg {
            var at = 0
            fun byte() = if (at < data.size) data[at++].toInt() and 0xff else no()
            fun two() = byte() shl 8 or byte()
            if (two() != 0xFFD8) no()
            val kept = ArrayList<ByteArray>()
            val tables = arrayOfNulls<IntArray>(4)
            val dc = arrayOfNulls<Huffman>(4)
            val ac = arrayOfNulls<Huffman>(4)
            var parts = emptyList<Part>()
            var width = 0
            var height = 0
            var gradual = false
            var restart = 0
            var scans = 0
            while (at < data.size) {
                if (byte() != 0xff) continue
                var marker = byte()
                while (marker == 0xff) marker = byte()
                if (marker == 0xD9) break
                if (marker == 0 || marker in 0xD0..0xD7 || marker == 1) continue
                val start = at
                val length = two()
                val end = start + length
                if (length < 2 || end > data.size) break
                when (marker) {
                    0xDB -> {
                        while (at < end) {
                            val which = byte()
                            val t = IntArray(64)
                            for (k in 0..63) t[ORDER[k]] = (if (which shr 4 == 0) byte() else two()).coerceAtLeast(1)
                            tables[which and 3] = t
                        }
                        kept += data.copyOfRange(start - 2, end)
                    }
                    0xC4 -> while (at < end) {
                        val which = byte()
                        val lengths = IntArray(17)
                        for (n in 1..16) lengths[n] = byte()
                        val total = lengths.sum()
                        if (at + total > end) no()
                        val made = Huffman(lengths, data.copyOfRange(at, at + total))
                        at += total
                        if (which shr 4 == 0) dc[which and 3] = made else ac[which and 3] = made
                    }
                    0xC0, 0xC1, 0xC2 -> {
                        if (parts.isNotEmpty() || byte() != 8) no()
                        gradual = marker == 0xC2
                        height = two(); width = two()
                        if (height == 0 || width == 0) no()
                        parts = List(byte()) { val id = byte(); val hv = byte(); Part(id, hv shr 4, hv and 15, byte() and 3) }
                        if (parts.isEmpty() || parts.any { it.h !in 1..4 || it.v !in 1..4 }) no()
                        val mostH = parts.maxOf { it.h }
                        val mostV = parts.maxOf { it.v }
                        if (parts.any { mostH % it.h != 0 || mostV % it.v != 0 }) no()
                        for (p in parts) {
                            p.across = mostH / p.h; p.down = mostV / p.v
                            p.wide = up(up(width * p.h, mostH), 8); p.tall = up(up(height * p.v, mostV), 8)
                            p.rowLength = up(width, 8 * mostH) * p.h; p.rows = up(height, 8 * mostV) * p.v
                            p.squares = ShortArray(p.rowLength * p.rows * 64)
                        }
                    }
                    0xC3, in 0xC5..0xC7, in 0xC9..0xCF -> no()
                    0xDD -> restart = two()
                    0xDA -> {
                        val pass = List(byte()) {
                            val id = byte()
                            val which = byte()
                            (parts.firstOrNull { it.id == id } ?: no()).also { it.dc = dc[which shr 4 and 3]; it.ac = ac[which and 3] }
                        }
                        val from = byte()
                        val to = byte()
                        val near = byte()
                        val bits = Bits(data, end)
                        if (++scans > 200 || pass.isEmpty()) no()
                        scan(bits, pass, restart, if (gradual) from else 0, if (gradual) to else 63, if (gradual) near shr 4 else 0, if (gradual) near and 15 else 0, gradual, data)
                        at = bits.at
                        continue
                    }
                    // Colour details stay. Camera details go, because they can hold a small copy of the whole picture.
                    0xE0 -> if (length == 16) kept += data.copyOfRange(start - 2, end)
                    0xE2, 0xEE -> kept += data.copyOfRange(start - 2, end)
                }
                at = end
            }
            if (parts.isEmpty() || scans == 0 || parts.any { tables[it.table] == null }) no()
            return Jpeg(width, height, parts, kept, tables)
        }

        private fun up(a: Int, b: Int) = (a + b - 1) / b

        private fun scan(bits: Bits, pass: List<Part>, restart: Int, from: Int, to: Int, high: Int, low: Int, gradual: Boolean, data: ByteArray) {
            var blank = 0
            fun square(p: Part, at: Int) {
                val s = p.squares
                if (!gradual) {
                    p.before += bits.signed((p.dc ?: no()).read(bits))
                    s[at] = p.before.toShort()
                    var k = 1
                    val table = p.ac ?: no()
                    while (k < 64) {
                        val rs = table.read(bits)
                        val size = rs and 15
                        val run = rs shr 4
                        if (size == 0) { if (run < 15) break; k += 16; continue }
                        k += run
                        if (k > 63) break
                        s[at + ORDER[k++]] = bits.signed(size).toShort()
                    }
                } else if (from == 0) {
                    if (high == 0) { p.before += bits.signed((p.dc ?: no()).read(bits)); s[at] = (p.before shl low).toShort() }
                    else if (bits.take(1) == 1) s[at] = (s[at].toInt() or (1 shl low)).toShort()
                } else if (high == 0) {
                    if (blank > 0) { blank--; return }
                    var k = from
                    val table = p.ac ?: no()
                    while (k <= to) {
                        val rs = table.read(bits)
                        val size = rs and 15
                        val run = rs shr 4
                        if (size == 0) { if (run < 15) { blank = (1 shl run) - 1 + bits.take(run); break }; k += 16; continue }
                        k += run
                        if (k > 63) break
                        s[at + ORDER[k++]] = (bits.signed(size) shl low).toShort()
                    }
                } else {
                    // Later passes sharpen what earlier ones laid down.
                    val more = 1 shl low
                    fun sharpen(i: Int) {
                        val c = s[i].toInt()
                        if (bits.take(1) == 1 && abs(c) and more == 0) s[i] = (if (c > 0) c + more else c - more).toShort()
                    }
                    var k = from
                    if (blank == 0) {
                        val table = p.ac ?: no()
                        while (k <= to) {
                            val rs = table.read(bits)
                            var run = rs shr 4
                            var value = 0
                            if (rs and 15 == 0) { if (run < 15) { blank = (1 shl run) + bits.take(run); break } }
                            else value = if (bits.take(1) == 1) more else -more
                            while (k <= to) {
                                val i = at + ORDER[k++]
                                if (s[i].toInt() != 0) sharpen(i)
                                else { if (run == 0) { if (value != 0) s[i] = value.toShort(); break }; run-- }
                            }
                        }
                    }
                    if (blank > 0) {
                        while (k <= to) { val i = at + ORDER[k++]; if (s[i].toInt() != 0) sharpen(i) }
                        blank--
                    }
                }
            }
            pass.forEach { it.before = 0 }
            val single = pass.size == 1
            val lead = pass[0]
            val across = if (single) lead.wide else lead.rowLength / lead.h
            val down = if (single) lead.tall else lead.rows / lead.v
            var left = restart
            for (y in 0 until down) for (x in 0 until across) {
                if (restart > 0 && left == 0) {
                    bits.restart()
                    var i = bits.at
                    while (i + 1 < data.size && !(data[i].toInt() and 0xff == 0xff && (data[i + 1].toInt() and 0xff) in 0xD0..0xD9)) i++
                    if (i + 1 < data.size && (data[i + 1].toInt() and 0xff) in 0xD0..0xD7) bits.at = i + 2
                    pass.forEach { it.before = 0 }
                    blank = 0
                    left = restart
                }
                left--
                if (single) square(lead, (y * lead.rowLength + x) * 64)
                else for (p in pass) for (v in 0 until p.v) for (h in 0 until p.h) square(p, ((y * p.v + v) * p.rowLength + x * p.h + h) * 64)
            }
        }
    }
}
