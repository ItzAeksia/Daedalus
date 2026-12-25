package io.github.itzaeksia.daedalus.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.Tapped
import io.github.itzaeksia.daedalus.Tried
import io.github.itzaeksia.daedalus.pdf.Change
import io.github.itzaeksia.daedalus.pdf.FontShop
import io.github.itzaeksia.daedalus.pdf.Match
import io.github.itzaeksia.daedalus.theme.LocalShades

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditSheet(
    tapped: Tapped, preview: Tried<Change>?, signed: Boolean, busy: Boolean,
    families: List<String>, onTry: (String, String?) -> Unit, onFind: (String, String) -> Unit, onFonts: () -> Unit, onRetype: () -> Unit, onKeep: () -> Unit, onClose: () -> Unit,
) {
    val shades = LocalShades.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = shades.surface) {
        EditSteps(tapped, preview, signed, busy, families, onTry, onFind, onFonts, onRetype, onKeep)
    }
}

@Composable
fun EditSteps(tapped: Tapped, preview: Tried<Change>?, signed: Boolean, busy: Boolean, families: List<String>, onTry: (String, String?) -> Unit, onFind: (String, String) -> Unit, onFonts: () -> Unit, onRetype: () -> Unit, onKeep: () -> Unit) {
    var typed by remember(tapped) { mutableStateOf(tapped.text) }
    AnimatedContent(preview, contentKey = { it != null }, label = "edit step") { made ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (made == null) Typing(typed, { typed = it }, typed != tapped.text && !busy, signed) { onTry(typed, null) }
            else Compare(made, busy, families, { onTry(typed, it) }, { onFind(it, typed) }, onFonts, onRetype, onKeep)
        }
    }
}

@Composable
private fun Typing(typed: String, onType: (String) -> Unit, ready: Boolean, signed: Boolean, onTry: () -> Unit) {
    val shades = LocalShades.current
    Text("Change the text", Modifier.semantics { heading() }, color = shades.text, style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(typed, onType, Modifier.fillMaxWidth(), label = { Text("Text") }, textStyle = MaterialTheme.typography.bodyLarge, maxLines = 6)
    if (signed) Note(Glyph.LOCK, "This PDF is digitally signed. Changing it breaks the signature.", warn = true)
    if (ready) BigButton("See the change", Modifier.fillMaxWidth(), onClick = onTry)
    else Text("Change something above, then you'll see it before it's kept.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Compare(made: Tried<Change>, busy: Boolean, families: List<String>, onFont: (String?) -> Unit, onFind: (String) -> Unit, onFonts: () -> Unit, onRetype: () -> Unit, onKeep: () -> Unit) {
    val shades = LocalShades.current
    Text("Before and after", Modifier.semantics { heading() }, color = shades.text, style = MaterialTheme.typography.headlineSmall)
    Snippet("Before", made.before)
    Snippet("After", made.after)
    for ((text, warn) in notes(made.made)) Note(if (warn) Glyph.EDIT else Glyph.CHECK, text, warn)
    if ((made.made.match == Match.CLOSE || made.made.match == Match.TWIN) && FontShop.worthAsking(made.made.asked)) QuietButton("Find ${made.made.asked.take(28)} online", Modifier.fillMaxWidth(), Glyph.SAVE) { if (!busy) onFind(made.made.asked) }
    FontRow(families, if (made.made.match == Match.CHOSEN) families.firstOrNull { made.made.font.startsWith(it) } else null, "Best match", { if (!busy) onFont(it) }, onFonts)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuietButton("Change again", Modifier.weight(1f)) { if (!busy) onRetype() }
        BigButton("Keep it", Modifier.weight(1f)) { if (!busy) onKeep() }
    }
}

@Composable
internal fun Snippet(title: String, picture: ImageBitmap) {
    val shades = LocalShades.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = shades.muted, style = MaterialTheme.typography.labelMedium)
        Image(
            picture, "$title the change", Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(TileShape).border(1.dp, shades.line, TileShape).background(Color.White),
            contentScale = ContentScale.Fit,
        )
    }
}

/** What was done to fit the change in, in plain words. True marks something to look at closely. */
fun notes(change: Change): List<Pair<String, Boolean>> = buildList {
    val lacking = "This PDF's font doesn't include ${change.missing.codePoints().toArray().joinToString(", ") { String(Character.toChars(it)) }}"
    when (change.match) {
        Match.EXACT -> add("Uses the PDF's own font" to false)
        Match.SAME -> add("Uses ${change.font}, from your fonts" to false)
        Match.CHOSEN -> add("Uses ${change.font}, the font you chose" to false)
        Match.TWIN -> add("$lacking, so this uses ${change.font}, a free font with the same letter widths" to false)
        Match.CLOSE -> add("$lacking, so this uses ${change.font}, the closest font Daedalus has. It may look a little different" to true)
    }
    if (change.squeezed) add("The words after it were moved slightly closer together to fit" to false)
    if (change.overflow > 0) add("It's a bit long for the space. Check the end of the line" to true)
}

@Composable
internal fun Note(glyph: Glyph, text: String, warn: Boolean) {
    val shades = LocalShades.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        GlyphIcon(glyph, if (warn) shades.warn else shades.link, Modifier.padding(top = 1.dp), size = 20.dp)
        Text(text, Modifier.weight(1f), color = shades.text, style = MaterialTheme.typography.bodyMedium)
    }
}
