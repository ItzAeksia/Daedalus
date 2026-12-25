package io.github.itzaeksia.daedalus.pdf

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A small grey picture: how much of each dot is covered with ink, from 0 to 1. */
class Ink(val wide: Int, val tall: Int) {
    val dots = FloatArray(wide * tall)

    /** Spreads the ink, the way a camera or scanner softens an edge. */
    fun soften(by: Double): Ink {
        if (by < 0.15) return this
        val reach = ceil(by * 3).toInt()
        val weights = FloatArray(reach + 1) { exp(-it * it / (2 * by * by)).toFloat() }
        val sum = weights[0] + 2 * weights.drop(1).sum()
        val middle = FloatArray(dots.size)
        val out = Ink(wide, tall)
        for (y in 0 until tall) for (x in 0 until wide) {
            var s = dots[y * wide + x] * weights[0]
            for (k in 1..reach) s += weights[k] * ((if (x >= k) dots[y * wide + x - k] else 0f) + if (x + k < wide) dots[y * wide + x + k] else 0f)
            middle[y * wide + x] = s / sum
        }
        for (y in 0 until tall) for (x in 0 until wide) {
            var s = middle[y * wide + x] * weights[0]
            for (k in 1..reach) s += weights[k] * ((if (y >= k) middle[(y - k) * wide + x] else 0f) + if (y + k < tall) middle[(y + k) * wide + x] else 0f)
            out.dots[y * wide + x] = s / sum
        }
        return out
    }

    companion object {
        /**
         * Draws [text] with its baseline starting at ([x], [y]), measured in dots from the top left. [stretch] widens it and
         * [turn] tilts it, in radians, clockwise as seen.
         */
        fun draw(font: Lookalikes.Pick, text: String, size: Double, stretch: Double, turn: Double, x: Double, y: Double, wide: Int, tall: Int): Ink {
            val out = Ink(wide, tall)
            // Each edge adds the area to its right, so a running total along the row gives the ink.
            val edges = FloatArray(wide * tall + tall + 2)
            val c = cos(turn)
            val s = sin(turn)
            var pen = 0.0
            for (point in text.codePoints().toArray()) {
                for (loop in font.outline(point)) {
                    val path = flatten(loop)
                    for (i in path.indices) {
                        val a = path[i]
                        val b = path[(i + 1) % path.size]
                        val ax = (pen + a.x) * size * stretch
                        val ay = -a.y * size
                        val bx = (pen + b.x) * size * stretch
                        val by = -b.y * size
                        line(edges, wide, tall, x + ax * c - ay * s, y + ax * s + ay * c, x + bx * c - by * s, y + bx * s + by * c)
                    }
                }
                pen += font.width(point)
            }
            for (row in 0 until tall) {
                var sum = 0f
                for (column in 0 until wide) { sum += edges[row * (wide + 1) + column]; out.dots[row * wide + column] = min(abs(sum), 1f) }
            }
            return out
        }

        /** Turns curves into short straight lines. */
        private fun flatten(loop: List<Dot>): List<Dot> {
            if (loop.size < 2) return emptyList()
            // Two bending points in a row have a real one halfway between them.
            val full = ArrayList<Dot>()
            for (i in loop.indices) {
                val a = loop[i]
                val b = loop[(i + 1) % loop.size]
                full += a
                if (!a.on && !b.on) full += Dot((a.x + b.x) / 2, (a.y + b.y) / 2, true)
            }
            val start = full.indexOfFirst { it.on }
            if (start < 0) return emptyList()
            val out = ArrayList<Dot>()
            var i = 0
            while (i < full.size) {
                val a = full[(start + i) % full.size]
                val b = full[(start + i + 1) % full.size]
                out += a
                if (b.on) { i++; continue }
                val d = full[(start + i + 2) % full.size]
                for (k in 1..7) { val t = k / 8.0; out += Dot((1 - t) * (1 - t) * a.x + 2 * t * (1 - t) * b.x + t * t * d.x, (1 - t) * (1 - t) * a.y + 2 * t * (1 - t) * b.y + t * t * d.y, true) }
                i += 2
            }
            return out
        }

        private fun line(edges: FloatArray, wide: Int, tall: Int, x0: Double, y0: Double, x1: Double, y1: Double) {
            if (y0 == y1) return
            val down = y0 < y1
            val top = if (down) y0 else y1
            val bottom = if (down) y1 else y0
            val slope = (x1 - x0) / (y1 - y0)
            val sign = if (down) 1.0 else -1.0
            for (row in max(0, floor(top).toInt()) until min(tall, ceil(bottom).toInt())) {
                val from = max(top, row.toDouble())
                val to = min(bottom, row + 1.0)
                if (to <= from) continue
                val a = x0 + (from - y0) * slope
                val b = x0 + (to - y0) * slope
                val height = sign * (to - from)
                val left = min(a, b).coerceIn(0.0, wide.toDouble())
                val right = max(a, b).coerceIn(0.0, wide.toDouble())
                val base = row * (wide + 1)
                val first = floor(left).toInt()
                val last = ceil(right).toInt()
                if (last <= first + 1) {
                    val part = 1 - ((left + right) / 2 - first)
                    edges[base + min(first, wide)] += (height * part).toFloat()
                    if (first + 1 <= wide) edges[base + first + 1] += (height * (1 - part)).toFloat()
                } else {
                    // Shared out over the dots the edge crosses.
                    val each = 1 / (right - left)
                    var before = 0.0
                    var held = 0.0
                    for (column in first until last) {
                        val l = max(left, column.toDouble())
                        val r = min(right, column + 1.0)
                        val share = (r - l) * each
                        // The ink this column holds: everything crossed so far, plus part of this piece.
                        val here = before + share * (1 - ((l + r) / 2 - column))
                        edges[base + min(column, wide)] += (height * (here - held)).toFloat()
                        held = here
                        before += share
                    }
                    edges[base + min(last, wide)] += (height * (1 - held)).toFloat()
                }
            }
        }
    }
}
