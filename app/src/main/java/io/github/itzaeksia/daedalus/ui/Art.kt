package io.github.itzaeksia.daedalus.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** The walls of the labyrinth, on a 100 by 100 grid: two deltas, each with a way through, and the middle. */
private val WALLS = listOf(
    listOf(61f to 90f, 95f to 90f, 50f to 8f, 5f to 90f, 45f to 90f),
    listOf(57f to 48f, 73.5f to 77.5f, 26.5f to 77.5f, 50f to 34.5f),
    listOf(50f to 63f, 50f to 63.1f),
)

/** The letter delta as Daedalus's labyrinth, which draws itself when it appears. */
@Composable
fun Labyrinth(colours: List<Color>, modifier: Modifier = Modifier) {
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val unit = size.width / 100f
        val brush = Brush.linearGradient(colours, Offset(0f, size.height), Offset(size.width, 0f))
        for (wall in WALLS) {
            val whole = Path().apply { wall.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * unit, y * unit) else lineTo(x * unit, y * unit) } }
            val measure = PathMeasure().apply { setPath(whole, false) }
            val part = Path()
            measure.getSegment(0f, measure.length * drawn.value, part, true)
            drawPath(part, brush, style = Stroke(6.4f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
