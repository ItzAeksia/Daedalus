package io.github.itzaeksia.daedalus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.PhotoShown
import io.github.itzaeksia.daedalus.pdf.Spot
import io.github.itzaeksia.daedalus.theme.LocalShades
import kotlin.math.roundToInt

private val NAMES = listOf("Top left corner", "Top right corner", "Bottom right corner", "Bottom left corner")

/** A photo with the page's corners on it, ready to be dragged into place. */
@Composable
fun StraightenScreen(photo: PhotoShown, onBack: () -> Unit, onMove: (Int, Spot) -> Unit, onTurn: () -> Unit, onWhole: () -> Unit, onFind: () -> Unit, onEven: (Boolean) -> Unit, onUse: () -> Unit) {
    val shades = LocalShades.current
    val whole = photo.corners == io.github.itzaeksia.daedalus.pdf.Corners.whole
    Column(Modifier.fillMaxSize()) {
        TopBar("Straighten", onBack) { RoundButton(Glyph.TURN, "Turn the photo", onClick = onTurn) }
        Text(
            if (whole) "Drag the corners onto the page's corners, or use it as it is" else "Check the corners sit on the page's corners. Drag any that don't",
            Modifier.padding(horizontal = 20.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium,
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(26.dp), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val fit = minOf(constraints.maxWidth.toFloat() / photo.wide, constraints.maxHeight.toFloat() / photo.tall)
            val wide = photo.wide * fit
            val tall = photo.tall * fit
            var held by remember { mutableStateOf<Int?>(null) }
            val now by rememberUpdatedState(photo)
            val move by rememberUpdatedState(onMove)
            Box(with(density) { Modifier.size(wide.toDp(), tall.toDp()) }.testTag("photo")) {
                Image(photo.picture, "The photo", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.fillMaxSize()) {
                    val spots = photo.corners.spots.map { Offset((it.x * size.width).toFloat(), (it.y * size.height).toFloat()) }
                    val page = Path().apply { moveTo(spots[0].x, spots[0].y); spots.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                    val outside = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addPath(page) }
                    drawPath(outside, Color.Black.copy(alpha = 0.45f))
                    drawPath(page, if (photo.corners.sound) shades.main else shades.bad, style = Stroke(2.5.dp.toPx()))
                    for (s in spots) { drawCircle(Color.White, 11.dp.toPx(), s); drawCircle(shades.main, 7.dp.toPx(), s) }
                    // A close-up away from the finger, which covers the very spot being aimed at.
                    held?.let { which ->
                        val r = 62.dp.toPx()
                        val spot = photo.corners.spots[which]
                        val at = Offset(if (spots[which].x < size.width / 2) size.width - r else r, r)
                        val part = (photo.picture.width * 0.11f).roundToInt()
                        val round = Path().apply { addOval(Rect(at, r)) }
                        clipPath(round) {
                            drawRect(Color.Black)
                            val x = (spot.x * photo.picture.width).roundToInt() - part / 2
                            val y = (spot.y * photo.picture.height).roundToInt() - part / 2
                            // Shifted by hand near the photo's edges, where there's nothing to show.
                            val x0 = x.coerceIn(0, photo.picture.width - 1); val y0 = y.coerceIn(0, photo.picture.height - 1)
                            val x1 = (x + part).coerceIn(x0 + 1, photo.picture.width); val y1 = (y + part).coerceIn(y0 + 1, photo.picture.height)
                            val by = 2 * r / part
                            drawImage(
                                photo.picture, IntOffset(x0, y0), IntSize(x1 - x0, y1 - y0),
                                IntOffset((at.x - r + (x0 - x) * by).roundToInt(), (at.y - r + (y0 - y) * by).roundToInt()), IntSize(((x1 - x0) * by).roundToInt(), ((y1 - y0) * by).roundToInt()),
                            )
                            drawLine(shades.main, at - Offset(r, 0f), at + Offset(r, 0f), 1.5.dp.toPx())
                            drawLine(shades.main, at - Offset(0f, r), at + Offset(0f, r), 1.5.dp.toPx())
                        }
                        drawPath(round, Color.White, style = Stroke(3.dp.toPx()))
                    }
                }
                val touch = 52.dp
                photo.corners.spots.forEachIndexed { which, spot ->
                    Box(
                        Modifier.offset { val half = touch.toPx() / 2; IntOffset((spot.x * wide - half).roundToInt(), (spot.y * tall - half).roundToInt()) }
                            .size(touch).semantics { contentDescription = NAMES[which] }
                            .pointerInput(which, wide, tall) {
                                detectDragGestures(onDragStart = { held = which }, onDragEnd = { held = null }, onDragCancel = { held = null }) { change, by ->
                                    change.consume()
                                    val from = now.corners.spots[which]
                                    move(which, Spot((from.x + by.x / wide).coerceIn(0.0, 1.0), (from.y + by.y / tall).coerceIn(0.0, 1.0)))
                                }
                            },
                    )
                }
            }
        }
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SwitchRow("Even out the light", "Removes shadows and makes the paper white", photo.even, onEven)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!whole) QuietButton("Whole photo", Modifier.weight(1f), onClick = onWhole)
                else if (photo.found != null) QuietButton("Find the page", Modifier.weight(1f), onClick = onFind)
                BigButton(if (whole) "Use as it is" else "Straighten it", Modifier.weight(1f), onClick = onUse)
            }
        }
    }
}
