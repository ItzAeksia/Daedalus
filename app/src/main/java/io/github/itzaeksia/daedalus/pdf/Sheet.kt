package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.pdmodel.PDPage

/** Turns places on the screen into places on the page and back. Screen places run from 0 to 1, from the top left. */
class Sheet(private val area: Box, turn: Int) {
    constructor(page: PDPage) : this(page.cropBox.let { Box(it.lowerLeftX.toDouble(), it.lowerLeftY.toDouble(), it.upperRightX.toDouble(), it.upperRightY.toDouble()) }, page.rotation)

    private val turn = Math.floorMod(turn, 360)
    private val wide = area.right - area.left
    private val tall = area.top - area.bottom

    fun toPage(u: Double, v: Double): Pair<Double, Double> = when (turn) {
        90 -> area.left + v * wide to area.bottom + u * tall
        180 -> area.right - u * wide to area.bottom + v * tall
        270 -> area.right - v * wide to area.top - u * tall
        else -> area.left + u * wide to area.top - v * tall
    }

    private fun toScreen(x: Double, y: Double): Pair<Double, Double> = when (turn) {
        90 -> (y - area.bottom) / tall to (x - area.left) / wide
        180 -> (area.right - x) / wide to (y - area.bottom) / tall
        270 -> (area.top - y) / tall to (area.right - x) / wide
        else -> (x - area.left) / wide to (area.top - y) / tall
    }

    /** Here "bottom" is the lower edge on the screen, so it's the larger number. */
    fun toScreen(box: Box): Box {
        val (a, b) = toScreen(box.left, box.bottom)
        val (c, d) = toScreen(box.right, box.top)
        return Box(minOf(a, c), maxOf(b, d), maxOf(a, c), minOf(b, d))
    }
}

/** The text under a tap, or the nearest within a finger's width. */
fun PageText.runAt(x: Double, y: Double, reach: Double): Run? {
    fun gap(r: Run): Double {
        val dx = maxOf(r.box.left - x, 0.0, x - r.box.right)
        val dy = maxOf(r.box.bottom - y, 0.0, y - r.box.top)
        return kotlin.math.hypot(dx, dy)
    }
    // Later text is drawn on top, so it wins a tie.
    return runs.asReversed().minByOrNull(::gap)?.takeIf { gap(it) <= reach }
}
