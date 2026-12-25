package io.github.itzaeksia.daedalus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.Boxed
import io.github.itzaeksia.daedalus.HidePreview
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.Hidden
import io.github.itzaeksia.daedalus.theme.LocalShades

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HideSheet(boxed: Boxed, made: HidePreview, signed: Boolean, busy: Boolean, onFinish: (Finish) -> Unit, onClose: () -> Unit, onKeep: () -> Unit) {
    val shades = LocalShades.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = shades.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Hide this", Modifier.semantics { heading() }, color = shades.text, style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.fillMaxWidth().clip(CircleShape).border(1.dp, shades.line, CircleShape).padding(4.dp).selectableGroup()) {
                for ((finish, name) in listOf(Finish.BLEND to "Blend in", Finish.BAR to "Black bar")) {
                    val on = boxed.finish == finish
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(if (on) shades.main else shades.surface)
                            .selectable(on, role = Role.RadioButton) { if (!busy && !on) onFinish(finish) }.padding(horizontal = 8.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(name, color = if (on) shades.onAccent else shades.text, style = MaterialTheme.typography.labelLarge) }
                }
            }
            Snippet("Before", made.before)
            Snippet("After", made.after)
            for ((text, warn) in notes(made.hidden)) Note(if (warn) Glyph.EDIT else Glyph.CHECK, text, warn)
            if (signed) Note(Glyph.LOCK, "This PDF is digitally signed. Changing it breaks the signature.", warn = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietButton("Draw again", Modifier.weight(1f)) { if (!busy) onClose() }
                BigButton("Keep it", Modifier.weight(1f)) { if (!busy) onKeep() }
            }
        }
    }
}

/** What was hidden and how, in plain words. True marks something to look at closely. */
fun notes(hidden: Hidden): List<Pair<String, Boolean>> = buildList {
    if (hidden.words.isNotEmpty()) {
        val short = if (hidden.words.length > 70) hidden.words.take(67).trimEnd() + "…" else hidden.words
        add("Deleted from this page, not just covered: “$short”" to false)
    }
    if (hidden.pictures > 0) add((if (hidden.finish == Finish.BLEND) "That part of the picture was replaced to match the paper around it" else "That part of the picture was deleted") to false)
    if (hidden.words.isEmpty() && hidden.pictures == 0) add("Deleted from this page, not just covered" to false)
    if (hidden.smudge && hidden.finish == Finish.BLEND) add("The background here is busy, so a mark may show. Look closely before keeping it" to true)
    if (hidden.leftover) add("Part of something sticks out of the box and is still there. A bigger box would catch it" to true)
    if (hidden.named) add("The same words are in the file's title or contents list, which Daedalus can't change yet" to true)
}
