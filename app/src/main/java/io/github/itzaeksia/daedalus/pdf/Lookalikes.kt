package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.fontbox.ttf.CmapLookup
import com.tom_roush.fontbox.ttf.TTFParser
import com.tom_roush.fontbox.ttf.TrueTypeFont
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.File
import java.io.InputStream
import kotlin.math.abs

enum class Match { EXACT, SAME, TWIN, CLOSE, CHOSEN }

/** A font someone downloaded or added themselves. */
class OwnFont(val file: File, val family: String, val style: String, val bold: Boolean, val slanted: Boolean, val weight: Int, /** Its maker doesn't allow it inside documents. */ val locked: Boolean = false)

/** Every font Daedalus can write with: the free ones it comes with, and any that have been added in [folder]. */
class Lookalikes(private val folder: File? = null, private val open: (String) -> InputStream) {
    private class Family(val file: String, val label: String, val serif: Boolean, val fixed: Boolean, vararg val twins: String)

    private val builtIn = listOf(
        Family("LiberationSans", "Liberation Sans", serif = false, fixed = false, "arial", "helvetica", "arimo", "liberationsans", "nimbussan"),
        Family("LiberationSerif", "Liberation Serif", serif = true, fixed = false, "timesnewroman", "times", "tinos", "liberationserif", "nimbusrom"),
        Family("Carlito", "Carlito", serif = false, fixed = false, "calibri", "carlito"),
        Family("Caladea", "Caladea", serif = true, fixed = false, "cambria", "caladea"),
        Family("LiberationMono", "Liberation Mono", serif = false, fixed = true, "couriernew", "courier", "cousine", "liberationmono", "nimbusmon"),
    )
    private val loaded = HashMap<String, TrueTypeFont>()

    @Volatile
    var added: List<OwnFont> = emptyList()
        private set

    init { refresh() }

    /** Looks again at the fonts that have been added. */
    @Synchronized
    fun refresh() {
        added = folder?.listFiles { f -> f.extension.equals("ttf", ignoreCase = true) }.orEmpty().mapNotNull { runCatching { describe(it) }.getOrNull() }
            .sortedWith(compareBy({ it.family.lowercase() }, { it.weight }, { it.slanted }))
        loaded.keys.removeAll { key -> key.startsWith("/") && added.none { it.file.path == key } }
    }

    /** Names to choose from. Built-in ones say what they stand in for. */
    val families: List<String> get() = added.map { it.family }.distinct() + builtIn.map { it.label }

    /** Takes away every style of a font that was added. */
    fun remove(family: String) {
        added.filter { it.family == family }.forEach { it.file.delete() }
        refresh()
    }

    inner class Pick internal constructor(val family: String, val label: String, val match: Match, private val source: () -> InputStream, private val font: TrueTypeFont) {
        private val cmap: CmapLookup = font.getUnicodeCmapLookup()

        fun has(text: String) = text.codePoints().allMatch { it == 32 || cmap.getGlyphId(it) > 0 }
        fun width(point: Int): Double = font.getAdvanceWidth(cmap.getGlyphId(point)).toDouble() / font.unitsPerEm
        fun width(text: String): Double = text.codePoints().toArray().sumOf(::width)

        /** The letter's outline as closed loops of points, 1 unit to the size of the font. */
        fun outline(point: Int): List<List<Dot>> {
            val shape = font.glyph?.getGlyph(cmap.getGlyphId(point))?.description ?: return emptyList()
            val scale = 1.0 / font.unitsPerEm
            var from = 0
            return (0 until shape.contourCount).map { c ->
                val to = shape.getEndPtOfContours(c)
                (from..to).map { i -> Dot(shape.getXCoordinate(i) * scale, shape.getYCoordinate(i) * scale, shape.getFlags(i).toInt() and 1 == 1) }.also { from = to + 1 }
            }
        }

        /** Puts just the letters needed into the PDF. Returns the font, and the text ready to draw. */
        fun embed(document: PDDocument, text: String): Pair<PDType0Font, ByteArray> {
            val made = source().use { PDType0Font.load(document, it, true) }
            val bytes = text.codePoints().toArray().fold(ByteArray(0)) { all, point ->
                made.addToSubset(point)
                all + made.encode(String(Character.toChars(point)))
            }
            made.subset()
            return made to bytes
        }
    }

    /** The best stand-in for a font inside a PDF. */
    fun pick(font: PdfFont): Pick {
        val name = font.name.substringAfter('+')
        val key = keyOf(name)
        val flags = font.descriptor?.at("Flags").number().toInt()
        val lower = name.lowercase()
        val bold = BOLD.any { it in lower } || flags shr 18 and 1 == 1
        val slanted = SLANTED.any { it in lower } || flags shr 6 and 1 == 1
        val odd = listOf("narrow", "condensed", "neue").any { it in lower }

        // The real thing, if it's been added. It has to be the right weight, or it's no better than a twin.
        val weight = weightOf(lower, bold)
        added.filter { keyOf(it.family) == key && it.slanted == slanted && abs(it.weight - weight) <= 100 }.minByOrNull { abs(it.weight - weight) }?.let { return load(it, Match.SAME) }
        builtIn.firstOrNull { family -> !odd && family.twins.any(key::startsWith) }?.let { return load(it, bold, slanted, Match.TWIN) }

        // Bitmap fonts from old LaTeX files have no name or details, and are nearly always Computer Modern.
        val serif = flags and 2 != 0 || font.type == "Type3" || listOf("cmr", "cmb", "cmt", "lmroman", "sfrm", "serif", "roman", "garamond", "georgia").any { it in key && "sansserif" !in key }
        val sample = font.sample()
        val fixed = flags and 1 == 1 || (sample.size > 5 && sample.values.max() - sample.values.min() < 0.005)
        fun gap(pick: Pick) = sample.filterKeys(pick::has).map { (letter, width) -> abs(pick.width(letter.codePointAt(0)) - width) }.average().takeIf { !it.isNaN() } ?: 0.0
        return builtIn.map { load(it, bold, slanted, Match.CLOSE) to it }.minBy { (pick, family) ->
            gap(pick) + (if (family.serif != serif) 0.5 else 0.0) + if (family.fixed != fixed) 0.5 else 0.0
        }.first
    }

    /** A font by the name shown in [families]. */
    fun choose(family: String, bold: Boolean, slanted: Boolean): Pick {
        builtIn.firstOrNull { it.label == family }?.let { return load(it, bold, slanted, Match.CHOSEN) }
        val own = added.filter { it.family == family }.minByOrNull { (if (it.slanted != slanted) 1000 else 0) + abs(it.weight - if (bold) 700 else 400) }
        return own?.let { load(it, Match.CHOSEN) } ?: load(builtIn[0], bold, slanted, Match.CHOSEN)
    }

    /** Every font worth trying when working out what a picture is written in. */
    fun candidates(): List<Triple<Pick, Boolean, Boolean>> {
        val own = added.take(40).map { Triple(load(it, Match.CLOSE), it.bold, it.slanted) }
        return own + builtIn.flatMap { f -> STYLES.map { (bold, slanted) -> Triple(load(f, bold, slanted, Match.CLOSE), bold, slanted) } }
    }

    private fun load(family: Family, bold: Boolean, slanted: Boolean, match: Match): Pick {
        val style = when { bold && slanted -> "BoldItalic"; bold -> "Bold"; slanted -> "Italic"; else -> "Regular" }
        val path = "${family.file}-$style.ttf"
        val font = synchronized(loaded) { loaded.getOrPut(path) { TTFParser().parse(open(path)) } }
        return Pick(family.label, if (style == "Regular") family.label else "${family.label} ${style.replace("BoldI", "Bold I")}", match, { open(path) }, font)
    }

    private fun load(own: OwnFont, match: Match): Pick {
        val font = synchronized(loaded) { loaded.getOrPut(own.file.path) { TTFParser().parse(own.file) } }
        return Pick(own.family, "${own.family} ${own.style}".removeSuffix(" Regular"), match, { own.file.inputStream() }, font)
    }

    companion object {
        private val STYLES = listOf(false to false, true to false, false to true, true to true)
        private val BOLD = listOf("bold", "black", "blk", "semi", "demi", "heavy", "cmbx")
        private val SLANTED = listOf("ital", "obli", "slant")
        private val WEIGHTS = listOf("thin" to 100, "extralight" to 200, "ultralight" to 200, "semibold" to 600, "demibold" to 600, "extrabold" to 800, "ultrabold" to 800, "light" to 300, "medium" to 500, "black" to 900, "heavy" to 900, "bold" to 700)

        fun weightOf(name: String, bold: Boolean): Int {
            val plain = name.lowercase().filter(Char::isLetter)
            return WEIGHTS.firstOrNull { it.first in plain }?.second ?: if (bold) 700 else 400
        }

        fun isSlanted(name: String) = SLANTED.any { it in name.lowercase() }

        /** A font's name without its style, so "OpenSans-SemiBoldItalic" and "Open Sans" are the same. */
        fun keyOf(name: String): String {
            var key = name.substringAfter('+').substringBefore('-').substringBefore(',').lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
            for (end in listOf("psmt", "mt", "ps", "regular", "italic", "oblique", "extrabold", "semibold", "demibold", "bold", "medium", "extralight", "light")) if (key.length > end.length + 2) key = key.removeSuffix(end)
            return key
        }

        /** Reads a font file's own name and style. Fails if it isn't one that can be put in a PDF. */
        fun describe(file: File): OwnFont {
            val font = TTFParser().parse(file)
            font.use {
                requireNotNull(font.glyph)
                requireNotNull(font.getUnicodeCmapLookup())
                val names = font.naming
                fun name(id: Int) = names?.nameRecords?.firstOrNull { it.nameId == id && !it.string.isNullOrBlank() }?.string?.trim()
                val family = name(16) ?: names?.fontFamily ?: file.nameWithoutExtension
                val style = name(17) ?: names?.fontSubFamily ?: "Regular"
                val weight = font.oS2Windows?.weightClass?.takeIf { it in 100..900 } ?: weightOf(style, "bold" in style.lowercase())
                return OwnFont(file, family, style, weight >= 600, isSlanted(style), weight, (font.oS2Windows?.fsType?.toInt() ?: 0) and 15 == 2)
            }
        }
    }
}

/** A point on a letter's outline. The curve bends towards the ones it doesn't pass through. */
class Dot(val x: Double, val y: Double, val on: Boolean)
