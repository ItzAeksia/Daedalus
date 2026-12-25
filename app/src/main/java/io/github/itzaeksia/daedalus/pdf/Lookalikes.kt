package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.fontbox.ttf.CmapLookup
import com.tom_roush.fontbox.ttf.TTFParser
import com.tom_roush.fontbox.ttf.TrueTypeFont
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.InputStream
import kotlin.math.abs

enum class Match(val label: String) {
    EXACT("the PDF's own font"),
    TWIN("a free twin with the same widths"),
    CLOSE("the closest match"),
}

/** Finds a free font to stand in when the PDF doesn't carry the letters that were typed. */
class Lookalikes(private val open: (String) -> InputStream) {
    private class Family(val file: String, val label: String, val serif: Boolean, val fixed: Boolean, vararg val twins: String)

    private val families = listOf(
        Family("LiberationSans", "Liberation Sans", serif = false, fixed = false, "arial", "helvetica", "arimo", "liberationsans", "nimbussan"),
        Family("LiberationSerif", "Liberation Serif", serif = true, fixed = false, "timesnewroman", "times", "tinos", "liberationserif", "nimbusrom"),
        Family("LiberationMono", "Liberation Mono", serif = false, fixed = true, "couriernew", "courier", "cousine", "liberationmono", "nimbusmon"),
        Family("Carlito", "Carlito", serif = false, fixed = false, "calibri", "carlito"),
        Family("Caladea", "Caladea", serif = true, fixed = false, "cambria", "caladea"),
    )
    private val loaded = HashMap<String, TrueTypeFont>()

    inner class Pick internal constructor(val label: String, val match: Match, private val path: String, private val font: TrueTypeFont, private val cmap: CmapLookup) {
        fun has(text: String) = text.codePoints().allMatch { it == 32 || cmap.getGlyphId(it) > 0 }
        fun width(point: Int): Double = font.getAdvanceWidth(cmap.getGlyphId(point)).toDouble() / font.unitsPerEm

        /** Puts just the letters needed into the PDF. Returns the font, and the text ready to draw. */
        fun embed(document: PDDocument, text: String): Pair<PDType0Font, ByteArray> {
            val added = open(path).use { PDType0Font.load(document, it, true) }
            val bytes = text.codePoints().toArray().fold(ByteArray(0)) { all, point ->
                added.addToSubset(point)
                all + added.encode(String(Character.toChars(point)))
            }
            added.subset()
            return added to bytes
        }
    }

    fun pick(font: PdfFont): Pick {
        val name = font.name.substringAfter('+').lowercase().filter { it in 'a'..'z' }
        val flags = font.descriptor?.at("Flags").number().toInt()
        val bold = listOf("bold", "black", "blk", "semi", "demi", "heavy", "cmbx").any { it in name } || flags shr 18 and 1 == 1
        val slanted = listOf("ital", "obli", "slant").any { it in name } || flags shr 6 and 1 == 1
        val style = when { bold && slanted -> "BoldItalic"; bold -> "Bold"; slanted -> "Italic"; else -> "Regular" }
        val odd = listOf("narrow", "condensed", "neue").any { it in name }

        families.firstOrNull { family -> !odd && family.twins.any(name::startsWith) }?.let { return load(it, style, Match.TWIN) }

        // Bitmap fonts from old LaTeX files have no name or details, and are nearly always Computer Modern.
        val serif = flags and 2 != 0 || font.type == "Type3" || listOf("cmr", "cmb", "cmt", "lmroman", "sfrm", "serif", "roman", "garamond", "georgia").any { it in name && "sansserif" !in name }
        val sample = font.sample()
        val fixed = flags and 1 == 1 || (sample.size > 5 && sample.values.max() - sample.values.min() < 0.005)
        return families.map { load(it, style, Match.CLOSE) to it }.minBy { (pick, family) ->
            val gap = sample.filterKeys(pick::has).map { (letter, width) -> abs(pick.width(letter.codePointAt(0)) - width) }.average().takeIf { !it.isNaN() } ?: 0.0
            gap + (if (family.serif != serif) 0.5 else 0.0) + if (family.fixed != fixed) 0.5 else 0.0
        }.first
    }

    private fun load(family: Family, style: String, match: Match): Pick {
        val path = "${family.file}-$style.ttf"
        val font = loaded.getOrPut(path) { TTFParser().parse(open(path)) }
        return Pick(if (style == "Regular") family.label else "${family.label} ${style.replace("BoldI", "Bold I")}", match, path, font, font.getUnicodeCmapLookup())
    }
}
