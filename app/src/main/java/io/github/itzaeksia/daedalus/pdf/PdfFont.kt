package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.fontbox.afm.AFMParser
import com.tom_roush.fontbox.ttf.TTFParser
import com.tom_roush.fontbox.ttf.TrueTypeFont
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.font.encoding.GlyphList
import com.tom_roush.pdfbox.pdmodel.font.encoding.StandardEncoding

internal fun COSDictionary.at(name: String): COSBase? = getDictionaryObject(COSName.getPDFName(name))
internal fun COSDictionary.dict(name: String): COSDictionary? = at(name) as? COSDictionary
internal fun COSDictionary.stream(name: String): COSStream? = at(name) as? COSStream
internal fun COSDictionary.array(name: String): COSArray? = at(name) as? COSArray
internal fun COSDictionary.name(name: String): String = (at(name) as? COSName)?.name ?: ""
internal fun COSBase?.number(): Double = (this as? COSNumber)?.floatValue()?.toDouble() ?: 0.0
internal fun COSStream.decoded(): ByteArray = createInputStream().use { it.readBytes() }

/** A font inside the PDF: which code draws which letter, how wide each is, and which are really there. */
class PdfFont(private val source: COSDictionary) {
    val type = source.name("Subtype")
    val name = source.name("BaseFont").ifEmpty { "?" }
    private val whole = type == "Type0"
    private val child = if (whole) source.array("DescendantFonts")?.getObject(0) as? COSDictionary else null
    val descriptor: COSDictionary? = (if (whole) child else source)?.dict("FontDescriptor")
    val embedded = type == "Type3" || descriptor?.let { d -> listOf("FontFile", "FontFile2", "FontFile3").any { d.at(it) != null } } == true

    /** False when the font uses a letter table this app can't read, so its text is left alone. */
    val readable: Boolean

    /** Codes seen on the pages read so far. The PDF must be able to draw these. */
    val used = HashSet<Int>()

    private val letters = HashMap<Int, String>()
    private val widths = HashMap<Int, Double>()
    private var otherWidth = 0.0
    private var scale = 0.001
    private val bytesPerCode = if (whole) 2 else 1
    private var table: CodeTable? = null

    init {
        var canRead = true
        val toUnicode = source.stream("ToUnicode")?.let { runCatching { CodeTable.read(it.decoded()) }.getOrNull() }
        if (whole) {
            val encoding = source.at("Encoding")
            if (encoding is COSStream) table = CodeTable.read(encoding.decoded()).takeIf { it.ranges.isNotEmpty() }
            else canRead = (encoding as? COSName)?.name == "Identity-H"
            val shape = table
            toUnicode?.letters?.forEach { (code, letter) ->
                if (shape == null) letters[code] = letter
                else for (range in shape.ranges) if (code in range.low..range.high) letters[code or (range.bytes shl 24)] = letter
            }
            child?.let(::readWideWidths)
        } else {
            toUnicode?.letters?.let(letters::putAll)
            readSimple()
        }
        readable = canRead
    }

    private val codes: Map<String, Int> by lazy {
        HashMap<String, Int>().apply { letters.toSortedMap().forEach { (code, letter) -> putIfAbsent(letter, code) } }
    }

    private fun readWideWidths(font: COSDictionary) {
        otherWidth = font.at("DW")?.number() ?: 1000.0
        val list = font.array("W") ?: return
        var i = 0
        while (i + 1 < list.size()) {
            val first = list.getObject(i).number().toInt()
            val second = list.getObject(i + 1)
            if (second is COSArray) {
                for (k in 0 until second.size()) widths[first + k] = second.getObject(k).number()
                i += 2
            } else {
                if (i + 2 >= list.size()) return
                val width = list.getObject(i + 2).number()
                for (code in first..minOf(second.number().toInt(), 65535)) widths[code] = width
                i += 3
            }
        }
    }

    private fun readSimple() {
        val first = source.at("FirstChar").number().toInt()
        source.array("Widths")?.let { list -> for (k in 0 until list.size()) widths[first + k] = list.getObject(k).number() }
        if (type == "Type3") scale = source.array("FontMatrix")?.getObject(0)?.number() ?: scale

        val encoding = source.at("Encoding")
        val base = (encoding as? COSName)?.name ?: (encoding as? COSDictionary)?.name("BaseEncoding") ?: ""
        val drawn = HashMap<Int, String>()
        when {
            base == "MacRomanEncoding" -> for (c in 32..255) drawn[c] = MAC[c]
            base == "WinAnsiEncoding" || (type == "TrueType" && base.isEmpty()) -> for (c in 32..255) drawn[c] = WINDOWS[c]
            else -> for (c in 0..255) StandardEncoding.INSTANCE.getName(c).takeIf { it != ".notdef" }?.let { drawn[c] = letterFor(it) }
        }
        (encoding as? COSDictionary)?.array("Differences")?.let { list ->
            var code = 0
            for (k in 0 until list.size()) {
                when (val item = list.getObject(k)) {
                    is COSName -> {
                        // Old LaTeX files name their bitmap letters a65, a66 and so on.
                        drawn[code] = letterFor(item.name).ifEmpty { if (item.name == "a$code" && code in 33..126) code.toChar().toString() else "" }
                        code++
                    }
                    is COSNumber -> code = item.intValue()
                }
            }
        }
        drawn.forEach { (code, letter) -> letters.putIfAbsent(code, letter) }
        if (widths.isEmpty()) {
            val stock = StockWidths.of(name)
            for ((code, letter) in letters) if (letter.length == 1) stock[GlyphList.getAdobeGlyphList().codePointToName(letter[0].code)]?.let { widths[code] = it }
        }
        // Damaged fonts can leave a letter without a width; it's drawn on top of the next one.
        otherWidth = if (type == "Type3") 0.0 else descriptor?.at("MissingWidth").number()
    }

    fun letter(code: Int): String = letters[code] ?: ""

    fun width(code: Int): Double = (widths[table?.let { it.ids[code] ?: 0 } ?: code] ?: otherWidth) * scale

    /** Word spacing only applies to one-byte spaces. */
    fun isPlainSpace(code: Int) = code == 32 && !whole

    fun split(text: ByteArray): IntArray {
        val shape = table
        if (shape != null) return shape.split(text)
        if (bytesPerCode == 1) return IntArray(text.size) { text[it].toInt() and 0xff }
        return IntArray((text.size + 1) / 2) { (text[2 * it].toInt() and 0xff shl 8) or (text.getOrElse(2 * it + 1) { 0 }.toInt() and 0xff) }
    }

    fun bytes(code: Int): ByteArray {
        val length = if (table != null) code ushr 24 else bytesPerCode
        return ByteArray(length) { (code ushr (8 * (length - 1 - it))).toByte() }
    }

    /** The code for [letter], but only if this font can really draw it. */
    fun codeFor(letter: String): Int? {
        used.firstOrNull { letters[it] == letter }?.let { return it }
        if (!readable || table != null) return null
        val code = codes[letter] ?: return null
        if ((widths[code] ?: 0.0) <= 0.0) return null
        return code.takeIf { letter == " " || !embedded || isDrawn(it) }
    }

    /** Subset fonts often list letters they no longer carry, so look for an actual shape. */
    private fun isDrawn(code: Int): Boolean = runCatching {
        val font = trueType ?: return false
        val glyph = if (whole) {
            val map = child?.stream("CIDToGIDMap")?.decoded()
            if (map == null) code else ((map[2 * code].toInt() and 0xff) shl 8) or (map[2 * code + 1].toInt() and 0xff)
        } else {
            val tables = font.cmap?.cmaps ?: return false
            tables.firstNotNullOfOrNull { t ->
                val tries = if (t.platformId == 3 && t.platformEncodingId == 1) listOf(letters[code]!!.codePointAt(0)) else listOf(code, 0xF000 + code)
                tries.map(t::getGlyphId).firstOrNull { it > 0 }
            } ?: 0
        }
        // Glyph 0 is the empty box.
        glyph > 0 && (font.glyph.getGlyph(glyph)?.numberOfContours?.toInt() ?: 0) != 0
    }.getOrDefault(false)

    private val trueType: TrueTypeFont? by lazy {
        descriptor?.stream("FontFile2")?.let { runCatching { TTFParser(true).parse(it.decoded().inputStream()) }.getOrNull() }
    }

    /** Average width of the letters used so far, for finding a lookalike. */
    fun sample(): Map<String, Double> = used.mapNotNull { code -> letter(code).takeIf { it.length == 1 && it[0].isLetterOrDigit() }?.let { it to width(code) } }.toMap()

    private companion object {
        val WINDOWS = Array(256) { String(byteArrayOf(it.toByte()), charset("windows-1252")).takeIf { s -> s != "\uFFFD" } ?: "" }
        const val MAC_HIGH = "ÄÅÇÉÑÖÜáàâäãåçéèêëíìîïñóòôöõúùûü†°¢£§•¶ß®©™´¨≠ÆØ∞±≤≥¥µ∂∑∏π∫ªºΩæø¿¡¬√ƒ≈∆«»…\u00A0ÀÃÕŒœ–—“”‘’÷◊ÿŸ⁄€‹›ﬁﬂ‡·‚„‰ÂÊÁËÈÍÎÏÌÓÔ\uF8FFÒÚÛÙıˆ˜¯˘˙˚¸˝˛ˇ"
        val MAC = Array(256) { if (it < 128) it.toChar().toString() else MAC_HIGH[it - 128].toString() }

        fun letterFor(glyph: String): String = GlyphList.getAdobeGlyphList().toUnicode(glyph) ?: ""
    }
}

/**
 * PDFs may leave out the letter widths of the 14 standard fonts, since every reader is meant to know them.
 * PdfBox uses Helvetica's for all of them when no font file is around, so read the published tables here.
 */
private object StockWidths {
    private val tables = HashMap<String, Map<String, Double>>()

    fun of(font: String): Map<String, Double> {
        val name = font.substringAfter('+').lowercase().replace(" ", "")
        val bold = "bold" in name || "blk" in name || "black" in name
        val slanted = "ital" in name || "obli" in name
        val table = when {
            "zapf" in name -> "ZapfDingbats"
            name.startsWith("symbol") -> "Symbol"
            "courier" in name -> "Courier" + sans(bold, slanted)
            "times" in name || ("serif" in name && "sans" !in name) -> "Times-" + when { bold && slanted -> "BoldItalic"; bold -> "Bold"; slanted -> "Italic"; else -> "Roman" }
            else -> "Helvetica" + sans(bold, slanted)
        }
        return synchronized(tables) { tables.getOrPut(table) { read(table) } }
    }

    private fun sans(bold: Boolean, slanted: Boolean) = when { bold && slanted -> "-BoldOblique"; bold -> "-Bold"; slanted -> "-Oblique"; else -> "" }

    private fun read(table: String): Map<String, Double> {
        val path = "com/tom_roush/pdfbox/resources/afm/$table.afm"
        val file = if (PDFBoxResourceLoader.isReady()) PDFBoxResourceLoader.getStream(path) else javaClass.classLoader!!.getResourceAsStream(path)!!
        return file.use { AFMParser(it).parse(true) }.charMetrics.associate { it.name to it.wx.toDouble() }
    }
}

/** A PDF "CMap": how bytes split into codes, and what each code means. */
internal class CodeTable(val ranges: List<Range>, val letters: Map<Int, String>, val ids: Map<Int, Int>) {
    class Range(val bytes: Int, val low: Int, val high: Int)

    /** Codes of different lengths can share a number, so the length is kept in the top byte. */
    fun split(text: ByteArray): IntArray {
        val found = ArrayList<Int>()
        var at = 0
        outer@ while (at < text.size) {
            for (range in ranges) {
                if (at + range.bytes > text.size) continue
                var code = 0
                for (k in 0 until range.bytes) code = (code shl 8) or (text[at + k].toInt() and 0xff)
                if (code in range.low..range.high) { found += code or (range.bytes shl 24); at += range.bytes; continue@outer }
            }
            at++
        }
        return found.toIntArray()
    }

    companion object {
        private const val HEX = "<([0-9A-Fa-f\\s]+)>"
        private val PAIR = Regex("$HEX\\s*$HEX")
        private val LETTER = Regex("$HEX\\s*<([0-9A-Fa-f\\s]*)>")
        private val SPAN = Regex("$HEX\\s*$HEX\\s*(?:\\[([^\\]]*)\\]|$HEX)")
        private val ID_SPAN = Regex("$HEX\\s*$HEX\\s*(\\d+)")
        private val ID = Regex("$HEX\\s*(\\d+)")

        fun read(data: ByteArray): CodeTable {
            val text = String(data, Charsets.ISO_8859_1)
            val ranges = ArrayList<Range>()
            val letters = HashMap<Int, String>()
            val ids = HashMap<Int, Int>()
            for (m in blocks(text, "codespacerange").flatMap(PAIR::findAll)) ranges += Range(clean(m, 1).length / 2, hex(m, 1), hex(m, 2))
            for (m in blocks(text, "bfchar").flatMap(LETTER::findAll)) letters[hex(m, 1)] = unicode(clean(m, 2))
            for (m in blocks(text, "bfrange").flatMap(SPAN::findAll)) {
                val low = hex(m, 1)
                val high = minOf(hex(m, 2), low + 65535)
                val each = m.groupValues[3]
                if (each.isNotEmpty()) {
                    Regex(HEX).findAll(each).forEachIndexed { i, item -> letters[low + i] = unicode(clean(item, 1)) }
                } else {
                    val start = unicode(clean(m, 4))
                    if (start.isNotEmpty()) for (code in low..high) letters[code] = start.dropLast(1) + (start.last() + (code - low))
                }
            }
            for (m in blocks(text, "cidrange").flatMap(ID_SPAN::findAll)) {
                val low = hex(m, 1)
                val length = clean(m, 1).length / 2 shl 24
                for (code in low..minOf(hex(m, 2), low + 65535)) ids[code or length] = m.groupValues[3].toInt() + code - low
            }
            for (m in blocks(text, "cidchar").flatMap(ID::findAll)) ids[hex(m, 1) or (clean(m, 1).length / 2 shl 24)] = m.groupValues[2].toInt()
            return CodeTable(ranges.sortedBy { it.bytes }, letters, ids)
        }

        private fun blocks(text: String, kind: String) = Regex("begin$kind(.*?)end$kind", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] }
        private fun clean(m: MatchResult, group: Int) = m.groupValues[group].filterNot(Char::isWhitespace)
        private fun hex(m: MatchResult, group: Int) = clean(m, group).toLong(16).toInt()
        private fun unicode(hex: String): String = String(ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }, Charsets.UTF_16BE)
    }
}
