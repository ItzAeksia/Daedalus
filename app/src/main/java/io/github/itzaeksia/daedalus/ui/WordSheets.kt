package io.github.itzaeksia.daedalus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.Placing
import io.github.itzaeksia.daedalus.Rewriting
import io.github.itzaeksia.daedalus.pdf.Look
import io.github.itzaeksia.daedalus.pdf.NewText
import io.github.itzaeksia.daedalus.pdf.Written
import io.github.itzaeksia.daedalus.theme.LocalShades
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = LocalShades.current.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.semantics { heading() }, color = LocalShades.current.text, style = MaterialTheme.typography.headlineSmall)

/** Changing printed words in a scan or photo. */
@Composable
fun RewriteSheet(now: Rewriting, families: List<String>, signed: Boolean, busy: Boolean, onTry: (String, String, Look) -> Unit, onRetype: () -> Unit, onKeep: () -> Unit, onFonts: () -> Unit, onClose: () -> Unit) {
    val shades = LocalShades.current
    var old by remember(now.place) { mutableStateOf(now.old) }
    var new by remember(now.place) { mutableStateOf(now.new) }
    // Fills in the new words as the old ones are typed, until it's changed by hand.
    var touched by remember(now.place) { mutableStateOf(now.result != null) }
    Sheet(onClose) {
        val result = now.result
        if (result == null) {
            Title("Change words in the picture")
            OutlinedTextField(old, { if (!touched) new = it; old = it }, Modifier.fillMaxWidth(), label = { Text("What it says now") }, textStyle = MaterialTheme.typography.bodyLarge, maxLines = 4)
            Text("Type exactly what's in the box, so Daedalus can work out the font and size. You can leave it empty, but the match won't be as good.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(new, { new = it; touched = true }, Modifier.fillMaxWidth(), label = { Text("What it should say") }, textStyle = MaterialTheme.typography.bodyLarge, maxLines = 4)
            if (signed) Note(Glyph.LOCK, "This PDF is digitally signed. Changing it breaks the signature.", warn = true)
            if (new.isNotBlank() && new.trim() != old.trim()) BigButton("See the change", Modifier.fillMaxWidth()) { if (!busy) onTry(old, new, now.look) }
        } else {
            Title("Before and after")
            Snippet("Before", result.before)
            Snippet("After", result.after)
            for ((text, warn) in notes(result.made)) Note(if (warn) Glyph.EDIT else Glyph.CHECK, text, warn)
            FontRow(families, now.look.family, "Best match", { onTry(now.old, now.new, now.look.copy(family = it)) }, onFonts)
            StyleRow(
                now.look.bold ?: result.made.bold, now.look.slanted ?: result.made.slanted, "${(now.look.size * 100).roundToInt()}%",
                { if (!busy) onTry(now.old, now.new, now.look.copy(bold = it)) }, { if (!busy) onTry(now.old, now.new, now.look.copy(slanted = it)) },
                { by -> if (!busy) onTry(now.old, now.new, now.look.copy(size = (((now.look.size * 100).roundToInt() + 4 * by) / 100.0).coerceIn(0.6, 1.6))) },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietButton("Change again", Modifier.weight(1f)) { if (!busy) onRetype() }
                BigButton("Keep it", Modifier.weight(1f)) { if (!busy) onKeep() }
            }
        }
    }
}

/** How the new words were matched to the old ones, in plain words. True marks something to look at closely. */
fun notes(made: Written): List<Pair<String, Boolean>> = buildList {
    val alike = made.likeness
    when {
        alike == null -> add("Written in ${made.label}. Daedalus didn't know what was there before, so pick the font that looks closest" to true)
        alike >= 0.93 -> add("Written in ${made.label}, which matches the old words closely" to false)
        else -> add("Written in ${made.label}, the nearest font Daedalus has. Try the others below, or get the right one" to true)
    }
    if (made.tight) add("It's too long for the space, so it runs into what's next to it. Try a smaller size or fewer words" to true)
}

private val COLOURS = listOf("Black" to 0x000000, "Grey" to 0x555555, "Navy" to 0x1A237E, "Blue" to 0x1565C0, "Purple" to 0x6A1B9A, "Pink" to 0xD81B78, "Red" to 0xC62828, "Green" to 0x2E7D32, "White" to 0xFFFFFF)

/** Adding new text at a spot. */
@Composable
fun AddSheet(now: Placing, families: List<String>, signed: Boolean, busy: Boolean, onTry: (NewText) -> Unit, onRetype: () -> Unit, onKeep: () -> Unit, onFonts: () -> Unit, onClose: () -> Unit) {
    val shades = LocalShades.current
    var new by remember(now.page, now.u, now.v) { mutableStateOf(now.new) }
    val result = now.result
    fun change(to: NewText) { new = to; if (result != null && !busy) onTry(to) }
    Sheet(onClose) {
        if (result == null) {
            Title("Add text")
            OutlinedTextField(new.text, { new = new.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text("Your text") }, textStyle = MaterialTheme.typography.bodyLarge, maxLines = 6)
        } else {
            Title("Before and after")
            Snippet("Before", result.before)
            Snippet("After", result.after)
            if (result.made.off) Note(Glyph.EDIT, "Some of it runs off the edge of the page. Try a smaller size, or press Enter to start a new line", warn = true)
        }
        // While the last change is being drawn, taps would be lost, so the choices wait for it.
        FontRow(families, new.family, null, { if (it != null && !busy) change(new.copy(family = it)) }, onFonts)
        StyleRow(
            new.bold, new.slanted, if (new.size % 1.0 == 0.0) "${new.size.toInt()} pt" else "${new.size} pt",
            { if (!busy) change(new.copy(bold = it)) }, { if (!busy) change(new.copy(slanted = it)) },
            { by -> if (!busy) change(new.copy(size = (new.size + by * if (new.size >= 24) 2 else 1).coerceIn(4.0, 144.0))) },
        )
        LazyRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(COLOURS) { (name, colour) ->
                val on = new.colour == colour
                Box(
                    Modifier.size(48.dp).clip(CircleShape).border(if (on) 3.dp else 1.dp, if (on) shades.main else shades.line, CircleShape)
                        .selectable(on, role = Role.RadioButton) { if (!busy) change(new.copy(colour = colour)) }.semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF000000 or colour.toLong())).border(1.dp, shades.line, CircleShape)) }
            }
        }
        if (signed) Note(Glyph.LOCK, "This PDF is digitally signed. Changing it breaks the signature.", warn = true)
        if (result == null) { if (new.text.isNotBlank()) BigButton("See it on the page", Modifier.fillMaxWidth()) { if (!busy) onTry(new) } }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuietButton("Change words", Modifier.weight(1f)) { if (!busy) onRetype() }
            BigButton("Keep it", Modifier.weight(1f)) { if (!busy) onKeep() }
        }
        Text("In the wrong place? Close this and tap somewhere else. Your text comes with you.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
