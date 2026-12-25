package io.github.itzaeksia.daedalus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.itzaeksia.daedalus.MainViewModel
import io.github.itzaeksia.daedalus.theme.LocalShades

/** Fonts in a row to swipe through. [first] is an extra choice at the start, for leaving it to Daedalus. */
@Composable
fun FontRow(families: List<String>, chosen: String?, first: String?, onPick: (String?) -> Unit, onMore: () -> Unit) {
    val shades = LocalShades.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Font", color = shades.muted, style = MaterialTheme.typography.labelMedium)
        LazyRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (first != null) item { Choice(first, chosen == null) { onPick(null) } }
            items(families) { name -> Choice(name, chosen == name) { onPick(name) } }
            item {
                Row(
                    Modifier.heightIn(min = 48.dp).clip(CircleShape).border(1.dp, shades.line, CircleShape).clickable(role = Role.Button, onClick = onMore).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlyphIcon(Glyph.PLUS, shades.link, size = 18.dp)
                    Text("Get more", color = shades.link, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun Choice(name: String, on: Boolean, onClick: () -> Unit) {
    val shades = LocalShades.current
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) shades.main else shades.raised).selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(name, color = if (on) shades.onAccent else shades.text, style = MaterialTheme.typography.labelLarge) }
}

/** Bold, italic, smaller and bigger. */
@Composable
fun StyleRow(bold: Boolean, slanted: Boolean, size: String, onBold: (Boolean) -> Unit, onSlanted: (Boolean) -> Unit, onSize: (Int) -> Unit) {
    val shades = LocalShades.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Toggle("B", "Bold", bold, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black), onBold)
        Toggle("I", "Italic", slanted, MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic), onSlanted)
        Box(Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).background(shades.raised), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Glyph.MINUS, "Smaller") { onSize(-1) }
            Text(size, Modifier.semantics { contentDescription = "Size $size" }, color = shades.text, style = MaterialTheme.typography.labelLarge)
            RoundButton(Glyph.PLUS, "Bigger") { onSize(1) }
        }
    }
}

@Composable
private fun Toggle(letter: String, says: String, on: Boolean, style: TextStyle, onChange: (Boolean) -> Unit) {
    val shades = LocalShades.current
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (on) shades.main else shades.raised).toggleable(on, role = Role.Checkbox, onValueChange = onChange).semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) { Text(letter, color = if (on) shades.onAccent else shades.text, style = style) }
}

/** Finding, adding and removing fonts. Opens over whatever is there, so nothing typed is lost. */
@Composable
fun FontsPage(model: MainViewModel, onClose: () -> Unit) {
    val shades = LocalShades.current
    var name by rememberSaveable { mutableStateOf("") }
    val busy = model.busy != null
    // Phones disagree about what kind of file a font is, so any file can be picked and it's checked after.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::addFont) }
    fun look() { if (name.isNotBlank() && !busy) model.findFont(name.trim()) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(shades.bg)) {
            TopBar("Fonts", onClose)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Card {
                    Text("Find a font", color = shades.text, style = MaterialTheme.typography.titleMedium)
                    Text("Looks on Fontsource, Google Fonts, then Font Squirrel. Only the name you type is sent.", Modifier.padding(top = 4.dp, bottom = 10.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Font name") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { look() }),
                    )
                    BigButton("Find it", Modifier.fillMaxWidth().padding(top = 10.dp)) { look() }
                    if (busy) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = shades.main, strokeWidth = 3.dp)
                        Text("${model.busy}…", color = shades.text, style = MaterialTheme.typography.bodyMedium)
                    } else (model.hunted ?: model.message)?.let { Text(it, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = shades.text, style = MaterialTheme.typography.bodyMedium) }
                }
                QuietButton("Add a font file", Modifier.fillMaxWidth(), Glyph.OPEN) { if (!busy) { model.message = null; pick.launch(arrayOf("*/*")) } }
                SectionTitle("Your fonts", Modifier.padding(top = 6.dp))
                if (model.ownFamilies.isEmpty()) Text("None yet. The ones you find or add show up here.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                for (family in model.ownFamilies) Row(
                    Modifier.fillMaxWidth().clip(TileShape).background(shades.surface).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(family, Modifier.weight(1f), color = shades.text, style = MaterialTheme.typography.bodyLarge)
                    RoundButton(Glyph.BIN, "Remove $family") { model.removeFont(family) }
                }
                SectionTitle("Built in", Modifier.padding(top = 6.dp))
                Text("Liberation Sans matches Arial, Liberation Serif matches Times New Roman, Liberation Mono matches Courier New, Carlito matches Calibri, and Caladea matches Cambria.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
