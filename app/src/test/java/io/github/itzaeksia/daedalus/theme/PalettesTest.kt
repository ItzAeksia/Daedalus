package io.github.itzaeksia.daedalus.theme

import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PalettesTest {
    private fun light(colour: Long): Double {
        fun part(shift: Int): Double {
            val c = ((colour shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }

    private fun shaded(colour: Long): Long =
        listOf(16, 8, 0).fold(0xFFL) { all, shift -> (all shl 8) or (((colour shr shift) and 0xFF) * (1 - Palette.GRADIENT_SHADE)).toLong() }

    private fun contrast(a: Long, b: Long): Double {
        val (x, y) = light(a) to light(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    @Test
    fun `eight dark and eight light`() {
        assertEquals(8, Palette.darkOnes.size)
        assertEquals(8, Palette.lightOnes.size)
        assertEquals(16, Palette.entries.map { it.label }.toSet().size)
    }

    @Test
    fun `everything written is readable in every theme`() {
        val problems = mutableListOf<String>()
        for (p in Palette.entries) {
            fun check(what: String, fore: Long, back: Long, least: Double) {
                val got = contrast(fore, back)
                if (got < least) problems += "${p.label}: $what is ${"%.2f".format(got)}, needs $least"
            }
            for ((name, back) in listOf("bg" to p.bg, "surface" to p.surface, "raised" to p.raised)) {
                check("text on $name", p.text, back, 4.5)
                check("muted on $name", p.muted, back, 4.5)
            }
            for ((name, back) in listOf("bg" to p.bg, "surface" to p.surface)) {
                check("main on $name", p.main, back, 4.5)
                check("link on $name", p.link, back, 4.5)
                check("pop on $name", p.pop, back, 4.5)
                check("warn on $name", p.warn, back, 4.5)
                check("bad on $name", p.bad, back, 4.5)
            }
            check("button text", p.onAccent, p.main, 4.5)
            p.gradient.forEachIndexed { i, c -> check("white on gradient $i", 0xFFFFFFFF, shaded(c), 4.5) }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }
}
