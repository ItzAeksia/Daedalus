package io.github.itzaeksia.daedalus.pdf

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** A page with lines of "writing" lying on a table, photographed at an angle. */
    private fun photo(corners: List<Spot>, table: Int, paper: Int = 0xE8E4DA): Snap {
        val random = Random(4)
        val p = corners.map { Spot(it.x * WIDE, it.y * TALL) }
        return Snap(WIDE, TALL, IntArray(WIDE * TALL) { i ->
            val here = Spot(i % WIDE + 0.5, i / WIDE + 0.5)
            val inside = p.indices.all { Corners.cross(p[it], p[(it + 1) % 4], here) > 0 }
            val deep = p.indices.minOf { val a = p[it]; val b = p[(it + 1) % 4]; Corners.cross(a, b, here) / hypot(b.x - a.x, b.y - a.y) }
            val line = inside && deep > 60 && (i / WIDE) % 26 < 5 && (i % WIDE) % 23 < 17
            val base = if (line) 0x303030 else if (inside) paper else table
            // Light falling off to the right.
            val light = 1 - 0.3 * (i % WIDE) / WIDE
            val noise = random.nextGaussian() * 3
            listOf(16, 8, 0).fold(0) { all, s -> all or (((base shr s and 255) * light + noise).toInt().coerceIn(0, 255) shl s) }
        })
    }

    private val angled = listOf(Spot(0.2, 0.15), Spot(0.8, 0.12), Spot(0.92, 0.85), Spot(0.09, 0.88))

    @Test
    fun `finds a page on dark, coloured and pale tables`() {
        for (table in listOf(0x3A2A20, 0x8C3030, 0xBFC2C6)) {
            val found = assertNotNull(Photo.find(photo(angled, table)), "table %06x".format(table))
            for ((a, b) in found.spots.zip(angled)) assertTrue(hypot(a.x - b.x, a.y - b.y) < 0.006, "table %06x: $a should be $b".format(table))
        }
    }

    @Test
    fun `doesn't invent a page`() {
        val random = Random(1)
        assertNull(Photo.find(Snap(WIDE, TALL, IntArray(WIDE * TALL) { (190 + random.nextGaussian() * 6).toInt() * 0x10101 })))
    }

    @Test
    fun `flattening, turning and evening the light`() {
        val flat = Photo.flatten(photo(angled, 0x3A2A20), Corners(angled))
        // Nothing but paper and writing left, right up to the edges.
        fun grey(s: Snap, u: Double, v: Double) = s.dots[(v * (s.tall - 1)).toInt() * s.wide + (u * (s.wide - 1)).toInt()] shr 8 and 255
        for (u in listOf(0.01, 0.5, 0.99)) for (v in listOf(0.01, 0.99)) assertTrue(grey(flat, u, v) > 130, "$u $v ${grey(flat, u, v)}")
        assertTrue(grey(flat, 0.01, 0.5) - grey(flat, 0.99, 0.5) > 25)
        Photo.even(flat)
        assertTrue(abs(grey(flat, 0.01, 0.5) - grey(flat, 0.99, 0.5)) < 14)
        assertTrue(grey(flat, 0.01, 0.5) > 230)
        val round = Photo.turn(flat)
        assertEquals(flat.wide, round.tall)
        assertEquals(flat.dots[0], round.dots[round.wide - 1])
        assertFailsWith<CannotEdit> { Photo.flatten(flat, Corners(listOf(Spot(0.0, 0.0), Spot(1.0, 1.0), Spot(1.0, 0.0), Spot(0.0, 1.0)))) }
    }

    @Test
    fun `a photo becomes a one-page PDF`() {
        val to = folder.newFile()
        // Any bytes will do: the picture goes in untouched.
        Photo.pdf(byteArrayOf(1, 2, 3), 2100, 2970, to)
        PdfFile.open(to, testFonts).use { pdf ->
            assertEquals(1, pdf.pages)
            val text = pdf.text(0)
            assertEquals(595, text.page.cropBox.width.toInt())
            assertEquals(1, text.pictures.size)
        }
    }

    private companion object { const val WIDE = 900; const val TALL = 1200 }
}
