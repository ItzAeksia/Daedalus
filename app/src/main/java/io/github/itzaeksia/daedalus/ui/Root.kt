package io.github.itzaeksia.daedalus.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.itzaeksia.daedalus.BuildConfig
import io.github.itzaeksia.daedalus.MainViewModel
import io.github.itzaeksia.daedalus.data.Settings
import io.github.itzaeksia.daedalus.pdf.Box as Area
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.theme.LocalShades
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun DaedalusRoot(model: MainViewModel, settings: Settings) {
    val shades = LocalShades.current
    var looking by rememberSaveable { mutableStateOf(false) }
    var fonts by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf<Int?>(null) }
    var pageToSave by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    var leaving by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::open) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let(model::save) }
    val savePicture = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { it?.let { to -> model.savePicture(to, pageToSave) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { from -> model.openPhoto(from) } }
    // The phone's own camera app takes the photo, so Daedalus needs no camera permission.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) model.openPhoto(Uri.fromFile(cameraFile(context)), cameraFile(context)) }
    val shown = model.shown
    fun leave() { if (shown?.unsaved == true) leaving = true else model.close() }

    Box(Modifier.fillMaxSize().background(shades.bg)) {
        AnimatedContent(
            targetState = if (looking) "look" else if (model.photo != null) "photo" else if (shown != null) "pdf" else "home",
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.97f)) togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                "look" -> { BackHandler { looking = false }; LookScreen(settings, model::change) { looking = false } }
                "pdf" -> if (shown != null) {
                    BackHandler(onBack = ::leave)
                    ViewerScreen(
                        shown, model.tool, model.framing,
                        model.tapped?.let { Marked(it.page, it.place) } ?: model.boxed?.let { Marked(it.page, it.place) } ?: model.rewriting?.let { Marked(it.page, it.place) }
                            ?: model.placing?.let { Marked(it.page, it.result?.trial?.part ?: Area(it.u, it.v + 0.012, it.u + 0.004, it.v - 0.012)) },
                        onBack = ::leave, onTap = model::tap, onTool = model::use, onBox = model::box, onUndo = model::undo, onRedo = model::redo, onSave = { saving = it },
                    )
                }
                "photo" -> model.photo?.let { photo ->
                    BackHandler(onBack = model::closePhoto)
                    StraightenScreen(photo, model::closePhoto, model::moveCorner, model::turnPhoto, model::wholePhoto, model::findAgain, model::evenPhoto, model::usePhoto)
                }
                else -> HomeScreen(
                    onOpen = { pick.launch(arrayOf("application/pdf")) }, onPhoto = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onCamera = {
                        val file = cameraFile(context).apply { parentFile!!.mkdirs(); delete() }
                        try { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file)) } catch (e: ActivityNotFoundException) { model.message = "There's no camera app on this phone." }
                    },
                    onFonts = { fonts = true }, onLook = { looking = true },
                )
            }
        }
        model.tapped?.let { tapped -> EditSheet(tapped, model.preview, shown?.signed == true, model.busy != null, model.families, model::tryChange, model::findFont, { fonts = true }, model::backToTyping, model::keep, model::stopEditing) }
        model.boxed?.let { box ->
            box.result?.let { HideSheet(box, it, shown?.signed == true, model.busy != null, { finish -> model.hide(box.page, box.place, finish) }, model::stopHiding, model::keepHidden) }
        }
        model.rewriting?.let { RewriteSheet(it, model.families, shown?.signed == true, model.busy != null, model::rewrite, model::rewordAgain, model::keepRewritten, { fonts = true }, model::stopRewriting) }
        model.placing?.let { AddSheet(it, model.families, shown?.signed == true, model.busy != null, model::add, model::retypeAdded, model::keepAdded, { fonts = true }, model::stopAdding) }
        Waiting(model.busy)
        // The fonts page shows its own messages.
        if (!fonts) Notice(model.message) { model.message = null }
    }
    if (fonts) FontsPage(model) { fonts = false; model.hunted = null; model.message = null }
    saving?.let { page ->
        SaveChoice(
            shown?.pages?.sizes?.size ?: 1, page, onClose = { saving = null },
            onPdf = { saving = null; save.launch("${shown?.name} edited.pdf") },
            onPicture = { saving = null; pageToSave = page; savePicture.launch("${shown?.name} edited.jpg") },
        )
    }
    model.askPassword?.let { wrong -> PasswordDialog(wrong, model::forgetLocked, model::unlock) }
    if (leaving) Ask(
        "Leave without saving?", "Your changes will be lost. The original PDF is untouched either way.", "Leave",
        onNo = { leaving = false }, onYes = { leaving = false; model.close() },
    )
}

@Composable
fun HomeScreen(onOpen: () -> Unit, onPhoto: () -> Unit, onCamera: () -> Unit, onFonts: () -> Unit, onLook: () -> Unit) {
    val shades = LocalShades.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daedalus", Modifier.weight(1f).padding(start = 6.dp).semantics { heading() }, color = shades.text, style = MaterialTheme.typography.headlineLarge)
            RoundButton(Glyph.TEXT, "Fonts", onClick = onFonts)
            RoundButton(Glyph.LOOK, "Look", onClick = onLook)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(shades.shadedGradient).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Labyrinth(listOf(Color.White.copy(alpha = 0.75f), Color.White), Modifier.padding(top = 10.dp).size(132.dp))
            Text("Fix a PDF", color = Color.White, style = MaterialTheme.typography.displaySmall)
            Text("Change the words, add your own, or hide something for good.", color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Row(
                Modifier.padding(top = 6.dp, bottom = 4.dp).clip(CircleShape).background(Color.White).clickable(onClick = onOpen).padding(horizontal = 26.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                GlyphIcon(Glyph.OPEN, Color(0xFF1B1140), size = 22.dp)
                Text("Open a PDF", color = Color(0xFF1B1140), style = MaterialTheme.typography.labelLarge)
            }
        }
        Card {
            Text("Got it on paper?", color = shades.text, style = MaterialTheme.typography.titleMedium)
            Text("Photograph a page. Daedalus straightens it, and you can change the words in it.", Modifier.padding(top = 4.dp, bottom = 12.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuietButton("Take a photo", Modifier.weight(1f), Glyph.CAMERA, onClick = onCamera)
                QuietButton("Pick a photo", Modifier.weight(1f), Glyph.PHOTO, onClick = onPhoto)
            }
        }
        Card {
            Text("Your original is safe", color = shades.text, style = MaterialTheme.typography.titleMedium)
            Text("Daedalus works on a copy, and shows you before and after each change.", Modifier.padding(top = 4.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
        }
        Card {
            Text("Test version ${BuildConfig.VERSION_NAME}", color = shades.text, style = MaterialTheme.typography.titleMedium)
            Text(
                "This one is for trying out text changes, photos of pages, fonts and hiding things. Moving pages and signing come later.",
                Modifier.padding(top = 4.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium,
            )
            Text("Made by ItzAeksia. Free and open source, with no ads. It only goes online when you ask it to find a font.", Modifier.padding(top = 8.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Kept in the app's own private space, and deleted as soon as it's been read. */
private fun cameraFile(context: Context) = File(context.cacheDir, "camera/photo.jpg")

@Composable
private fun SaveChoice(pages: Int, page: Int, onClose: () -> Unit, onPdf: () -> Unit, onPicture: () -> Unit) {
    val shades = LocalShades.current
    AlertDialog(
        onDismissRequest = onClose, confirmButton = {}, containerColor = shades.surface, titleContentColor = shades.text,
        title = { Text("Save a copy", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("As a PDF", Modifier.fillMaxWidth(), onClick = onPdf)
                QuietButton(if (pages > 1) "Page ${page + 1} as a picture" else "As a picture", Modifier.fillMaxWidth(), Glyph.PHOTO, onClick = onPicture)
            }
        },
    )
}

/** Only appears if something takes long enough to notice. */
@Composable
private fun Waiting(doing: String?) {
    var late by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(doing) { if (doing != null) delay(250); late = doing }
    AnimatedVisibility(late != null, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
        val shades = LocalShades.current
        Box(contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(CircleShape).background(shades.raised).padding(horizontal = 22.dp, vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), color = shades.main, strokeWidth = 3.dp)
                Text("${late ?: doing ?: ""}…", color = shades.text, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun Notice(message: String?, onClose: () -> Unit) {
    if (message == null) return
    val shades = LocalShades.current
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("OK", color = shades.main, style = MaterialTheme.typography.labelLarge) } },
        text = { Text(message, color = shades.text, style = MaterialTheme.typography.bodyLarge) },
        containerColor = shades.surface,
    )
}

@Composable
private fun Ask(title: String, about: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) {
    val shades = LocalShades.current
    AlertDialog(
        onDismissRequest = onNo,
        confirmButton = { TextButton(onClick = onYes) { Text(yes, color = shades.bad, style = MaterialTheme.typography.labelLarge) } },
        dismissButton = { TextButton(onClick = onNo) { Text("Stay", color = shades.text, style = MaterialTheme.typography.labelLarge) } },
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(about, style = MaterialTheme.typography.bodyLarge) },
        containerColor = shades.surface, titleContentColor = shades.text, textContentColor = shades.muted,
    )
}

@Composable
private fun PasswordDialog(wrong: Boolean, onClose: () -> Unit, onUnlock: (String) -> Unit) {
    val shades = LocalShades.current
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = { onUnlock(typed) }, enabled = typed.isNotEmpty()) { Text("Unlock", style = MaterialTheme.typography.labelLarge) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = shades.text, style = MaterialTheme.typography.labelLarge) } },
        title = { Text("This PDF has a password", style = MaterialTheme.typography.headlineSmall) },
        text = {
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, isError = wrong,
                supportingText = if (wrong) { { Text("That's not the right password.") } } else null,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        containerColor = shades.surface, titleContentColor = shades.text,
    )
}
