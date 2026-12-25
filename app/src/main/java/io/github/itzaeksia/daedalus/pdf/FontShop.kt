package io.github.itzaeksia.daedalus.pdf

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

/** What came back from looking for a font. */
sealed class Hunt {
    class Got(val family: String, val site: String, val styles: Int) : Hunt()
    /** Nothing anywhere, with why in plain words. */
    class Nothing(val why: String) : Hunt()
}

/**
 * Finds free fonts online and keeps them in [folder]. Only the font's name is ever sent, and only when someone asks.
 * [get] fetches an address, or gives null if there's nothing there.
 */
class FontShop(private val folder: File, private val get: (String) -> ByteArray? = ::fetch) {
    fun find(name: String): Hunt {
        val key = Lookalikes.keyOf(name.replace(" ", ""))
        if (key.length < 2) return Hunt.Nothing("Type the font's name first.")
        PAID[key]?.let { twin ->
            val instead = if (twin.isNullOrEmpty()) "If you have the font file, you can add it yourself." else "$twin is built in and has the same letter widths. If you have the real font file, you can add it yourself."
            return Hunt.Nothing("${tidyName(name)} has to be paid for, so it isn't on the free font sites. $instead")
        }
        val slugs = slugs(name)
        val unreachable = ArrayList<String>()
        for (site in Site.entries) for (slug in slugs) {
            val files = try { look(site, slug, name) } catch (e: IOException) { unreachable += site.label; continue }
            val kept = files.mapNotNull { runCatching { keep(it) }.getOrNull() }
            if (kept.isNotEmpty()) return Hunt.Got(kept.first().family, site.label, kept.size)
        }
        return Hunt.Nothing(if (unreachable.isNotEmpty()) "${unreachable.distinct().joinToString(" and ")} couldn't be reached. Check your connection and try again." else "None of the three font sites has “${tidyName(name)}”. Check the spelling, or add the font file yourself.")
    }

    enum class Site(val label: String) { FONTSOURCE("Fontsource"), GOOGLE("Google Fonts"), SQUIRREL("Font Squirrel") }

    private fun look(site: Site, slug: String, name: String) = when (site) {
        Site.FONTSOURCE -> fontsource(slug)
        Site.GOOGLE -> googleFonts(slug, name)
        Site.SQUIRREL -> fontSquirrel(slug)
    }

    /** How many files one site has for a font. For checking each site still works. */
    internal fun only(site: Site, name: String): Int = slugs(name).firstNotNullOfOrNull { slug -> look(site, slug, name).size.takeIf { it > 0 } } ?: 0

    /** Checks it really is a font Daedalus can use, then puts it with the others. */
    fun keep(data: ByteArray): OwnFont {
        folder.mkdirs()
        if (data.size < 12 || String(data, 0, 4, Charsets.ISO_8859_1).let { it != "\u0000\u0001\u0000\u0000" && it != "true" }) throw CannotEdit("That isn't a font Daedalus can use. It needs a .ttf file.")
        val trying = File.createTempFile("new", ".part", folder)
        try {
            trying.writeBytes(data)
            val font = try { Lookalikes.describe(trying) } catch (e: Exception) { throw CannotEdit("That font file is damaged, or a kind Daedalus can't use.") }
            if (font.locked) throw CannotEdit("Whoever made ${font.family} doesn't allow it to be put inside PDFs.")
            val name = "${font.family} ${font.style}".filter { it.isLetterOrDigit() || it == ' ' || it == '-' }.trim().take(80).ifEmpty { "Font" }
            val to = File(folder, "$name.ttf")
            to.delete()
            if (!trying.renameTo(to)) throw IOException("The font couldn't be saved.")
            return Lookalikes.describe(to)
        } finally {
            trying.delete()
        }
    }

    /** The regular, bold and italic versions, whichever exist. */
    private fun fontsource(slug: String): List<ByteArray> {
        val about = get("https://api.fontsource.org/v1/fonts/$slug")?.let { String(it) } ?: return emptyList()
        class Offer(val url: String, val set: String, val weight: Int, val slanted: Boolean)
        val offers = Regex("https://cdn\\.jsdelivr\\.net/[^\"\\\\\\s]+/([a-z0-9-]+)-(\\d{3})-(normal|italic)\\.ttf").findAll(about.replace("\\/", "/")).map { Offer(it.value, it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3] == "italic") }.toList()
        val sets = offers.map { it.set }.distinct()
        val set = listOf("latin", Regex("\"defSubset\"\\s*:\\s*\"([^\"]+)\"").find(about)?.groupValues?.get(1), sets.firstOrNull()).firstOrNull { it in sets } ?: return emptyList()
        val mine = offers.filter { it.set == set }
        val wanted = listOf(400 to false, 700 to false, 400 to true, 700 to true).mapNotNull { (weight, slanted) -> mine.filter { it.slanted == slanted }.minByOrNull { abs(it.weight - weight) } }.distinctBy { it.url }
        return wanted.mapNotNull { get(it.url) }
    }

    /** Google's own collection, straight from where they keep the files. */
    private fun googleFonts(slug: String, name: String): List<ByteArray> {
        val folder = slug.replace("-", "")
        val file = slug.split('-').joinToString("") { it.replaceFirstChar(Char::uppercase) }
        val names = listOf(name.substringBefore('-').filter { it.isLetterOrDigit() }, file).distinct()
        for (licence in listOf("ofl", "apache", "ufl")) for (n in names) {
            val from = "https://raw.githubusercontent.com/google/fonts/main/$licence/$folder"
            val regular = get("$from/$n-Regular.ttf")
            if (regular != null) return listOf(regular) + listOf("Bold", "Italic", "BoldItalic").mapNotNull { get("$from/$n-$it.ttf") }
            get("$from/$n%5Bwght%5D.ttf")?.let { return listOf(it) }
        }
        return emptyList()
    }

    private fun fontSquirrel(slug: String): List<ByteArray> {
        val zip = get("https://www.fontsquirrel.com/fonts/download/$slug") ?: return emptyList()
        val out = ArrayList<ByteArray>()
        var room = MOST * 4
        ZipInputStream(ByteArrayInputStream(zip)).use { from ->
            while (out.size < 12) {
                val entry = from.nextEntry ?: break
                if (!entry.name.endsWith(".ttf", ignoreCase = true)) continue
                val data = from.upTo(minOf(MOST, room)) ?: break
                room -= data.size
                out += data
            }
        }
        return out
    }

    companion object {
        private const val MOST = 12 * 1024 * 1024
        private val HOSTS = setOf("api.fontsource.org", "cdn.jsdelivr.net", "raw.githubusercontent.com", "www.fontsquirrel.com")

        /** Fonts people often want that aren't free, with the built-in one that matches if there is one. */
        private val PAID: Map<String, String?> = mapOf(
            "arial" to "Liberation Sans", "helvetica" to "Liberation Sans", "calibri" to "Carlito", "cambria" to "Caladea", "timesnewroman" to "Liberation Serif", "times" to "Liberation Serif",
            "couriernew" to "Liberation Mono", "courier" to "Liberation Mono",
        ) + listOf(
            "helveticaneue", "georgia", "verdana", "tahoma", "segoeui", "trebuchet", "trebuchetms", "aptos", "consolas", "candara", "constantia", "corbel", "garamond", "futura", "gillsans", "myriadpro", "minionpro",
            "frutiger", "univers", "avenir", "gotham", "proximanova", "palatino", "palatinolinotype", "bookantiqua", "centurygothic", "optima", "didot", "bodonimt", "franklingothic", "impact", "arialnarrow", "comicsans", "comicsansms",
        ).associateWith { null }

        /** "OpenSans-Bold" and "Open Sans" both become "open-sans". */
        internal fun slugs(name: String): List<String> {
            val plain = name.substringAfter('+').substringBefore(',').let { if (' ' in it) it else it.substringBefore('-') }
            val words = plain.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1 $2")
            fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            val full = slug(words)
            val short = full.replace(Regex("-(regular|italic|oblique|bold|semibold|semi-bold|light|medium|black|thin|mt|ps)$"), "")
            return listOf(full, short, slug(plain)).filter { it.length > 1 }.distinct()
        }

        /** False for fonts that aren't free, are built in already, or have no proper name. */
        fun worthAsking(name: String) = Lookalikes.keyOf(name).let { it.length > 2 && it !in PAID && it !in setOf("carlito", "caladea") && !it.startsWith("liberation") }

        fun tidyName(name: String) = name.substringAfter('+').take(60)

        private fun java.io.InputStream.upTo(most: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val part = ByteArray(16384)
            while (true) {
                val n = read(part)
                if (n < 0) return out.toByteArray()
                out.write(part, 0, n)
                if (out.size() > most) return null
            }
        }

        /** Secure addresses on the known font sites only, wherever a site tries to send us. */
        private fun fetch(address: String): ByteArray? {
            var url = URL(address)
            repeat(4) {
                if (url.protocol != "https" || url.host !in HOSTS) return null
                val line = url.openConnection() as HttpsURLConnection
                try {
                    line.instanceFollowRedirects = false
                    line.connectTimeout = 12_000
                    line.readTimeout = 20_000
                    line.setRequestProperty("User-Agent", "Daedalus")
                    when (val code = line.responseCode) {
                        200 -> return line.inputStream.use { it.upTo(MOST) }
                        301, 302, 303, 307, 308 -> url = URL(url, line.getHeaderField("Location") ?: return null)
                        in 400..499 -> return null
                        else -> throw IOException("The site answered $code")
                    }
                } finally {
                    line.disconnect()
                }
            }
            return null
        }
    }
}
