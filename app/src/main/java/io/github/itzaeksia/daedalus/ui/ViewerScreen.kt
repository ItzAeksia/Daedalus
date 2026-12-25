package io.github.itzaeksia.daedalus.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.Pages
import io.github.itzaeksia.daedalus.Shown
import io.github.itzaeksia.daedalus.Tapped
import io.github.itzaeksia.daedalus.theme.LocalShades
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ViewerScreen(
    shown: Shown, tapped: Tapped?, onBack: () -> Unit, onTap: (Int, Float, Float) -> Unit,
    onUndo: () -> Unit, onRedo: () -> Unit, onSave: () -> Unit,
) {
    val shades = LocalShades.current
    Column(Modifier.fillMaxSize()) {
        TopBar(shown.name, onBack) {
            StepButton(Glyph.UNDO, "Undo", shown.canUndo, onUndo)
            StepButton(Glyph.REDO, "Redo", shown.canRedo, onRedo)
            StepButton(Glyph.SAVE, "Save a copy", shown.unsaved, onSave)
        }
        PageList(shown.pages, tapped, Modifier.weight(1f).fillMaxWidth(), onTap)
    }
    if (!shown.canUndo && !shown.canRedo && tapped == null) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 18.dp), contentAlignment = Alignment.BottomCenter) {
        Text(
            "Tap any text to change it",
            Modifier.clip(CircleShape).background(shades.raised).padding(horizontal = 20.dp, vertical = 12.dp),
            color = shades.text, style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun StepButton(glyph: Glyph, says: String, on: Boolean, onClick: () -> Unit) {
    RoundButton(glyph, if (on) says else "$says, not available", Modifier.alpha(if (on) 1f else 0.35f)) { if (on) onClick() }
}

/** Every page in one long scroll. Two fingers zoom. */
@Composable
private fun PageList(pages: Pages, tapped: Tapped?, modifier: Modifier, onTap: (Int, Float, Float) -> Unit) {
    val shades = LocalShades.current
    val density = LocalDensity.current
    val list = rememberLazyListState()
    val across = rememberScrollState()
    var zoom by remember { mutableFloatStateOf(1f) }
    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } < 2) continue
                    val before = zoom
                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                    val grew = zoom / before - 1
                    val centre = event.calculateCentroid()
                    if (grew != 0f && centre != Offset.Unspecified) {
                        across.dispatchRawDelta((across.value + centre.x) * grew)
                        list.dispatchRawDelta((list.firstVisibleItemScrollOffset + centre.y) * grew)
                    }
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        },
    ) {
        val whole = maxWidth
        val wide = with(density) { whole.toPx() }
        // Redrawing sharply on every frame of a pinch would stutter, so wait until it settles.
        var sharp by remember { mutableFloatStateOf(1f) }
        LaunchedEffect(zoom) { delay(180); sharp = zoom }
        Box(Modifier.fillMaxSize().horizontalScroll(across)) {
            LazyColumn(
                Modifier.width(whole * zoom).fillMaxHeight(), state = list,
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pages.sizes.size) { index ->
                    OnePage(pages, index, (wide * sharp).roundToInt(), tapped?.takeIf { it.page == index }, onTap)
                }
            }
        }
        val here by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }
        if (pages.sizes.size > 1) Text(
            "$here of ${pages.sizes.size}",
            Modifier.align(Alignment.TopEnd).padding(14.dp).clip(CircleShape).background(shades.raised.copy(alpha = 0.92f)).padding(horizontal = 13.dp, vertical = 6.dp),
            color = shades.text, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun OnePage(pages: Pages, index: Int, width: Int, tapped: Tapped?, onTap: (Int, Float, Float) -> Unit) {
    val shades = LocalShades.current
    val size = pages.sizes[index]
    // Kept while the next one is drawn, so nothing flashes white.
    var picture by remember(index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pages, index, width) { withContext(Dispatchers.IO) { pages.draw(index, width) }?.let { picture = it } }
    val tap by rememberUpdatedState(onTap)
    Box(
        Modifier.fillMaxWidth().aspectRatio(size.width.toFloat() / size.height).background(Color.White).border(1.dp, shades.line)
            .testTag("page$index").semantics { contentDescription = "Page ${index + 1}" }
            .pointerInput(index) { detectTapGestures { tap(index, it.x / this.size.width, it.y / this.size.height) } },
    ) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        if (tapped != null) Canvas(Modifier.fillMaxSize()) {
            val pad = 3.dp.toPx()
            val at = Offset(tapped.place.left.toFloat() * this.size.width - pad, tapped.place.top.toFloat() * this.size.height - pad)
            val box = Size(
                (tapped.place.right - tapped.place.left).toFloat() * this.size.width + 2 * pad,
                (tapped.place.bottom - tapped.place.top).toFloat() * this.size.height + 2 * pad,
            )
            drawRoundRect(shades.main.copy(alpha = 0.22f), at, box, CornerRadius(5.dp.toPx()))
            drawRoundRect(shades.main, at, box, CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }
}
