package io.github.itzaeksia.daedalus.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.Pages
import io.github.itzaeksia.daedalus.Shown
import io.github.itzaeksia.daedalus.Tool
import io.github.itzaeksia.daedalus.pdf.Box as Area
import io.github.itzaeksia.daedalus.theme.LocalShades
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The part of a page being worked on. */
class Marked(val page: Int, val place: Area)

@Composable
fun ViewerScreen(
    shown: Shown, tool: Tool, framing: Boolean, marked: Marked?, onBack: () -> Unit, onTap: (Int, Float, Float) -> Unit,
    onTool: (Tool) -> Unit, onBox: (Int, Area) -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onSave: (Int) -> Unit,
) {
    val shades = LocalShades.current
    val boxing = tool == Tool.HIDE || framing
    var here by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TopBar(shown.name, onBack) {
            StepButton(Glyph.UNDO, "Undo", shown.canUndo, onUndo)
            StepButton(Glyph.REDO, "Redo", shown.canRedo, onRedo)
            StepButton(Glyph.SAVE, "Save a copy", true) { onSave(here) }
        }
        PageList(shown.pages, marked, boxing, Modifier.weight(1f).fillMaxWidth(), onTap, onBox) { here = it }
    }
    if (marked == null) Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(10.dp, Alignment.Bottom), Alignment.CenterHorizontally,
    ) {
        if (tool != Tool.EDIT || framing || !shown.canUndo && !shown.canRedo) Text(
            when {
                tool == Tool.HIDE -> "Drag a box over what you want to hide"
                tool == Tool.ADD -> "Tap where you want the text to start"
                framing -> "Drag a box closely round the words to change"
                else -> "Tap any text to change it"
            },
            Modifier.clip(CircleShape).background(shades.raised).padding(horizontal = 18.dp, vertical = 9.dp),
            color = shades.text, style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.padding(horizontal = 6.dp).clip(CircleShape).background(shades.raised).border(1.dp, shades.line, CircleShape).horizontalScroll(rememberScrollState()).padding(5.dp).selectableGroup()) {
            ModePill(Glyph.EDIT, "Edit text", tool == Tool.EDIT) { onTool(Tool.EDIT) }
            ModePill(Glyph.TEXT, "Add text", tool == Tool.ADD) { onTool(Tool.ADD) }
            ModePill(Glyph.HIDE, "Hide", tool == Tool.HIDE) { onTool(Tool.HIDE) }
        }
    }
}

@Composable
private fun ModePill(glyph: Glyph, name: String, on: Boolean, onClick: () -> Unit) {
    val shades = LocalShades.current
    val back by animateColorAsState(if (on) shades.main else shades.main.copy(alpha = 0f), label = "mode")
    val front = if (on) shades.onAccent else shades.text
    Row(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(back).selectable(on, role = Role.Tab, onClick = onClick).padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, front, size = 20.dp)
        Text(name, color = front, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun StepButton(glyph: Glyph, says: String, on: Boolean, onClick: () -> Unit) {
    RoundButton(glyph, if (on) says else "$says, not available", Modifier.alpha(if (on) 1f else 0.35f)) { if (on) onClick() }
}

/** Every page in one long scroll. Two fingers zoom. */
@Composable
private fun PageList(
    pages: Pages, marked: Marked?, hiding: Boolean, modifier: Modifier, onTap: (Int, Float, Float) -> Unit, onBox: (Int, Area) -> Unit, onHere: (Int) -> Unit,
) {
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
                    // One finger may be busy drawing a box, so two can move the page as well.
                    val pan = event.calculatePan()
                    across.dispatchRawDelta(-pan.x)
                    list.dispatchRawDelta(-pan.y)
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
        Box(Modifier.fillMaxSize().horizontalScroll(across, enabled = !hiding)) {
            LazyColumn(
                Modifier.width(whole * zoom).fillMaxHeight(), state = list, userScrollEnabled = !hiding,
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 130.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pages.sizes.size) { index ->
                    OnePage(pages, index, (wide * sharp).roundToInt(), marked?.takeIf { it.page == index }?.place, hiding, onTap, onBox)
                }
            }
        }
        // The page taking up most of the screen, not one that's nearly scrolled away.
        val here by remember { derivedStateOf { val v = list.layoutInfo; (v.visibleItemsInfo.maxByOrNull { minOf(it.offset + it.size, v.viewportEndOffset) - maxOf(it.offset, v.viewportStartOffset) }?.index ?: 0) + 1 } }
        LaunchedEffect(here) { onHere(here - 1) }
        if (pages.sizes.size > 1) Text(
            "$here of ${pages.sizes.size}",
            Modifier.align(Alignment.TopEnd).padding(14.dp).clip(CircleShape).background(shades.raised.copy(alpha = 0.92f)).padding(horizontal = 13.dp, vertical = 6.dp),
            color = shades.text, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun OnePage(pages: Pages, index: Int, width: Int, marked: Area?, hiding: Boolean, onTap: (Int, Float, Float) -> Unit, onBox: (Int, Area) -> Unit) {
    val shades = LocalShades.current
    val size = pages.sizes[index]
    // Kept while the next one is drawn, so nothing flashes white.
    var picture by remember(index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pages, index, width) { withContext(Dispatchers.IO) { pages.draw(index, width) }?.let { picture = it } }
    val tap by rememberUpdatedState(onTap)
    val finish by rememberUpdatedState(onBox)
    var drawn by remember(index) { mutableStateOf<Area?>(null) }
    Box(
        Modifier.fillMaxWidth().aspectRatio(size.width.toFloat() / size.height).background(Color.White).border(1.dp, shades.line)
            .testTag("page$index").semantics { contentDescription = "Page ${index + 1}" }
            .pointerInput(index, hiding) {
                if (!hiding) return@pointerInput detectTapGestures { tap(index, it.x / this.size.width, it.y / this.size.height) }
                fun area(from: Offset, to: Offset): Area {
                    fun u(x: Float) = (x / this.size.width).coerceIn(0f, 1f).toDouble()
                    fun v(y: Float) = (y / this.size.height).coerceIn(0f, 1f).toDouble()
                    return Area(u(minOf(from.x, to.x)), v(maxOf(from.y, to.y)), u(maxOf(from.x, to.x)), v(minOf(from.y, to.y)))
                }
                awaitEachGesture {
                    // The box starts where the finger landed, not where it was first seen to move.
                    val from = awaitFirstDown().position
                    val first = currentEvent.changes.first().id
                    val moving = awaitTouchSlopOrCancellation(first) { change, _ -> change.consume() }
                    if (moving == null) {
                        // Lifted without moving: that's a tap, unless a second finger came down to zoom.
                        val lifted = currentEvent.changes.size == 1 && currentEvent.changes.none { it.pressed || it.isConsumed }
                        if (lifted) tap(index, from.x / this@pointerInput.size.width, from.y / this@pointerInput.size.height)
                        return@awaitEachGesture
                    }
                    var to = moving.position
                    drawn = area(from, to)
                    val finished = drag(moving.id) { change ->
                        change.consume()
                        to = change.position
                        drawn = area(from, to)
                    }
                    val done = drawn
                    drawn = null
                    if (finished && done != null && abs(to.x - from.x) > 6.dp.toPx() && abs(to.y - from.y) > 4.dp.toPx()) finish(index, done)
                }
            },
    ) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        val show = drawn ?: marked
        if (show != null) Canvas(Modifier.fillMaxSize()) {
            val pad = if (hiding) 0f else 3.dp.toPx()
            val at = Offset(show.left.toFloat() * this.size.width - pad, show.top.toFloat() * this.size.height - pad)
            val box = Size(
                (show.right - show.left).toFloat() * this.size.width + 2 * pad,
                (show.bottom - show.top).toFloat() * this.size.height + 2 * pad,
            )
            drawRoundRect(shades.main.copy(alpha = 0.22f), at, box, CornerRadius(5.dp.toPx()))
            drawRoundRect(shades.main, at, box, CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx()))
        }
    }
}
