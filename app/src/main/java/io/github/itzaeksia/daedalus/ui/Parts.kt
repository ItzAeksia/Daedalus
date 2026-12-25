package io.github.itzaeksia.daedalus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.daedalus.theme.LocalShades

val CardShape = RoundedCornerShape(22.dp)
val TileShape = RoundedCornerShape(14.dp)

@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, says: String? = null) {
    Icon(glyph.image, contentDescription = says, tint = tint, modifier = modifier.size(size))
}

@Composable
fun RoundButton(glyph: Glyph, says: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shades = LocalShades.current
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(glyph, shades.text, says = says) }
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(Glyph.BACK, "Back", onClick = onBack)
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() },
            color = LocalShades.current.text,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.semantics { heading() },
        color = LocalShades.current.text,
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, onClick: () -> Unit) {
    val shades = LocalShades.current
    Row(
        modifier.heightIn(min = 54.dp).widthIn(min = 160.dp).clip(CircleShape).background(shades.main)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, shades.onAccent, size = 20.dp)
        Text(text, color = shades.onAccent, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, colour: Color = LocalShades.current.text, onClick: () -> Unit) {
    val shades = LocalShades.current
    Row(
        modifier.heightIn(min = 50.dp).clip(CircleShape).border(1.dp, shades.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, colour, size = 20.dp)
        Text(text, color = colour, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(CardShape).background(LocalShades.current.surface).padding(18.dp)) { content() }
}

@Composable
fun SwitchRow(title: String, about: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val shades = LocalShades.current
    Row(
        Modifier.fillMaxWidth().clip(TileShape).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = shades.text, style = MaterialTheme.typography.bodyLarge)
            Text(about, color = shades.muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, onCheckedChange = null)
    }
}
