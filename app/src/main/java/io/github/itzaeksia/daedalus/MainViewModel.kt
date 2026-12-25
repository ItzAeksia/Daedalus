package io.github.itzaeksia.daedalus

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.github.itzaeksia.daedalus.data.Settings
import io.github.itzaeksia.daedalus.data.SettingsStore
import io.github.itzaeksia.daedalus.pdf.Added
import io.github.itzaeksia.daedalus.pdf.Box
import io.github.itzaeksia.daedalus.pdf.CannotEdit
import io.github.itzaeksia.daedalus.pdf.Change
import io.github.itzaeksia.daedalus.pdf.Corners
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.FontShop
import io.github.itzaeksia.daedalus.pdf.Hidden
import io.github.itzaeksia.daedalus.pdf.Hunt
import io.github.itzaeksia.daedalus.pdf.Look
import io.github.itzaeksia.daedalus.pdf.Lookalikes
import io.github.itzaeksia.daedalus.pdf.NeedsPassword
import io.github.itzaeksia.daedalus.pdf.NewText
import io.github.itzaeksia.daedalus.pdf.Spot
import io.github.itzaeksia.daedalus.pdf.Written
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The PDF on screen. A new one is made after every change, so the screen knows to redraw. */
class Shown(val name: String, val pages: Pages, val signed: Boolean, val canUndo: Boolean, val canRedo: Boolean, val unsaved: Boolean)

/** Something tried out, waiting for a yes or no. */
class Tried<T>(val before: ImageBitmap, val after: ImageBitmap, val made: T, internal val trial: Trial)

/** A box drawn over something to hide. [place] is in fractions of the page from the top left. [result] arrives once it's been tried. */
class Boxed(val page: Int, val place: Box, val finish: Finish, val result: Tried<Hidden>?)

/** Printed words in a scan or photo being replaced. [old] is what they say, if that's known. */
class Rewriting(val page: Int, val place: Box, val old: String, val new: String, val look: Look, val result: Tried<Written>?)

/** New text being added at a spot. */
class Placing(val page: Int, val u: Double, val v: Double, val new: NewText, val result: Tried<Added>?)

/** What a finger does to the page. */
enum class Tool { EDIT, ADD, HIDE }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)
    val settings: StateFlow<Settings> = store.settings
    fun change(edit: (Settings) -> Settings) = store.change(edit)

    var shown by mutableStateOf<Shown?>(null)
        private set
    var tapped by mutableStateOf<Tapped?>(null)
        private set
    var preview by mutableStateOf<Tried<Change>?>(null)
        private set
    var tool by mutableStateOf(Tool.EDIT)
        private set
    /** True in the edit tool while dragging draws a box round words in a picture. */
    var framing by mutableStateOf(false)
        private set
    var rewriting by mutableStateOf<Rewriting?>(null)
        private set
    var placing by mutableStateOf<Placing?>(null)
        private set
    var photo by mutableStateOf<PhotoShown?>(null)
        private set
    /** Every font there is to choose from. Changes when one is added or removed. */
    var families by mutableStateOf<List<String>>(emptyList())
        private set
    var ownFamilies by mutableStateOf<List<String>>(emptyList())
        private set
    /** What came of the last look for a font. */
    var hunted by mutableStateOf<String?>(null)
    var boxed by mutableStateOf<Boxed?>(null)
        private set
    /** What's being waited for, in words. */
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    /** Set while a locked file waits for its password. True after a wrong one. */
    var askPassword by mutableStateOf<Boolean?>(null)
        private set

    private var work: Work? = null
    private var waiting: Pair<File, String>? = null
    private val root = File(app.cacheDir, "work")
    private val fontFolder = File(app.filesDir, "fonts")
    private val lookalikes by lazy { Lookalikes(fontFolder) { app.assets.open("fonts/$it") } }
    private val shop by lazy { FontShop(fontFolder) }
    /** How the last piece of added text looked, so the next one starts the same. */
    private var lastAdded: NewText? = null
    /** Set when the open file began as a photo: how many dots wide it is. */
    private var photoWidth = 0
    /** The open file is one page with nothing on it but a picture. */
    private var allPicture = false

    init {
        PDFBoxResourceLoader.init(app)
        // Anything left by a crash.
        root.deleteRecursively()
        viewModelScope.launch { withContext(Dispatchers.IO) { lookalikes.families }; showFonts() }
    }

    private fun showFonts() {
        families = lookalikes.families
        ownFamilies = lookalikes.added.map { it.family }.distinct()
    }

    private fun run(doing: String, task: suspend () -> Unit) {
        if (busy != null) return
        busy = doing
        viewModelScope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CannotEdit) {
                message = e.message
            } catch (e: OutOfMemoryError) {
                message = "This PDF is too big for the memory Daedalus has. Your original hasn't been touched."
            } catch (e: Exception) {
                message = "That didn't work: ${e.message ?: e.javaClass.simpleName}. Your original hasn't been touched."
            } finally {
                busy = null
            }
        }
    }

    /** Opens a PDF, or a photo if that's what it is. */
    fun open(uri: Uri) {
        val kind = getApplication<Application>().contentResolver.getType(uri).orEmpty()
        if (kind.startsWith("image/")) openPhoto(uri) else openPdf(uri)
    }

    fun openPhoto(uri: Uri, once: File? = null) = run("Finding the page") {
        val made = withContext(Dispatchers.Default) {
            try { PhotoShown.read(getApplication<Application>().contentResolver, uri, if (once != null) "Photo" else nameOf(uri)) } finally { once?.delete() }
        }
        if (made.found == null) message = "Daedalus couldn't make out the page's edges. Drag the corners onto them, or use the photo as it is."
        photo = made
    }

    fun turnPhoto() = run("Turning") { val now = photo ?: return@run; photo = withContext(Dispatchers.Default) { now.turned() } }
    fun moveCorner(which: Int, to: Spot) { photo = photo?.let { p -> p.with(Corners(p.corners.spots.toMutableList().also { it[which] = to })) } }
    fun wholePhoto() { photo = photo?.with(Corners.whole) }
    fun findAgain() { photo = photo?.let { p -> p.found?.let(p::with) } }
    fun evenPhoto(on: Boolean) { photo = photo?.lit(on) }
    fun closePhoto() { photo = null }

    fun usePhoto() = run("Straightening") {
        val now = photo ?: return@run
        if (!now.corners.sound) throw CannotEdit("Those corners don't make a page. Move them so the lines don't cross.")
        val copy = withContext(Dispatchers.Default) {
            val folder = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            File(folder, "original.pdf").also { now.make(it) }
        }
        start(copy, now.name, "", now.usedWidth)
        photo = null
    }

    fun openPdf(uri: Uri) = run("Opening") {
        val (copy, name) = withContext(Dispatchers.IO) {
            val folder = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            val copy = File(folder, "original.pdf")
            val source = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw CannotEdit("That file couldn't be opened.")
            source.use { from -> copy.outputStream().use(from::copyTo) }
            copy to nameOf(uri)
        }
        start(copy, name, "")
    }

    fun unlock(password: String) {
        val (copy, name) = waiting ?: return
        run("Unlocking") { start(copy, name, password) }
    }

    fun forgetLocked() {
        waiting?.first?.parentFile?.deleteRecursively()
        waiting = null
        askPassword = null
    }

    private suspend fun start(copy: File, name: String, password: String, photoWide: Int = 0) {
        try {
            val (opened, pages) = withContext(Dispatchers.IO) {
                val opened = Work(copy.parentFile!!, copy, password, lookalikes, photoWide > 0)
                try { opened to Pages(opened.view) } catch (e: Exception) { opened.close(); throw e }
            }
            closeNow()
            tapped = null; preview = null; boxed = null; rewriting = null; placing = null; lastAdded = null
            photoWidth = photoWide
            tool = Tool.EDIT
            allPicture = withContext(Dispatchers.IO) { runCatching { opened.onlyPictures(0) && (photoWide > 0 || pages.sizes.size == 1) }.getOrDefault(false) }
            framing = allPicture
            waiting = null
            askPassword = null
            work = opened
            show(name, pages)
        } catch (e: NeedsPassword) {
            waiting?.first?.takeIf { it != copy }?.parentFile?.deleteRecursively()
            waiting = copy to name
            askPassword = password.isNotEmpty()
        }
    }

    private fun show(name: String, pages: Pages) {
        val work = work ?: return
        val old = shown?.pages
        shown = Shown(name, pages, work.signed, work.canUndo, work.canRedo, work.unsaved)
        if (old !== pages) viewModelScope.launch(Dispatchers.IO) { old?.close() }
    }

    fun tap(page: Int, u: Float, v: Float) {
        if (tool == Tool.ADD) return place(page, u.toDouble(), v.toDouble())
        run("Reading the text") {
            val work = work ?: return@run
            when (val found = withContext(Dispatchers.IO) { work.under(page, u.toDouble(), v.toDouble()) }) {
                is Under.Words -> if (found.tapped.refusal != null) message = found.tapped.refusal else { preview = null; tapped = found.tapped }
                is Under.Printed -> rewriting = Rewriting(page, found.place, found.word, found.word, Look(), null)
                Under.Picture -> if (framing) message = "Drag a box closely round the words you want to change." else framing = true
                Under.Nothing -> message = "There's no text there to change."
            }
        }
    }

    /** Runs something on a copy, then draws it before and after. */
    private suspend fun <T> tryOut(page: Int, make: (Work) -> Pair<Trial, T>?, part: (Trial, Pages) -> Box, mustShow: Boolean = false): Tried<T>? {
        val work = work ?: return null
        val pages = shown?.pages ?: return null
        return withContext(Dispatchers.IO) {
            val (trial, made) = make(work) ?: return@withContext null
            try {
                Pages(trial.view).use { new ->
                    // Some files hold text that never shows, such as the words behind a scan.
                    if (mustShow && pages.draw(page, 1000)!!.sameAs(new.draw(page, 1000)!!)) throw CannotEdit("Nothing you can see changed, so those words are probably part of a picture. The change wasn't kept.")
                    val where = part(trial, pages)
                    Tried(pages.drawPart(page, where, PART_WIDTH)!!.asImageBitmap(), new.drawPart(page, where, PART_WIDTH)!!.asImageBitmap(), made, trial)
                }
            } catch (e: Throwable) {
                work.discard(trial)
                throw e
            }
        }
    }

    fun tryChange(wanted: String, family: String?) = run("Making the change") { change(wanted, family) }

    private suspend fun change(wanted: String, family: String?) {
        val target = tapped ?: return
        val made = tryOut(target.page, { it.attempt(target, wanted.replace('\n', ' '), family) }, { trial, pages -> around(trial.part, target.place, pages, target.page) }, mustShow = true)
        if (made == null) { message = "That's the same as what's there now."; return }
        preview?.let { work?.discard(it.trial) }
        preview = made
    }

    fun rewrite(old: String, new: String, look: Look) = run("Changing the picture") {
        val now = rewriting ?: return@run
        val made = tryOut(now.page, { it.rewrite(now.page, now.place, old.trim().ifEmpty { null }, new.trimEnd(), look) }, { _, pages -> nearby(now.place, pages, now.page) })
        now.result?.let { work?.discard(it.trial) }
        rewriting = Rewriting(now.page, now.place, old, new, look, made)
    }

    fun rewordAgain() {
        val now = rewriting ?: return
        now.result?.let { work?.discard(it.trial) }
        rewriting = Rewriting(now.page, now.place, now.old, now.new, now.look, null)
    }

    fun stopRewriting() {
        rewriting?.result?.let { work?.discard(it.trial) }
        rewriting = null
    }

    fun keepRewritten() {
        val trial = rewriting?.result?.trial ?: return
        swap("Keeping it") { it.keep(trial) }
        rewriting = null
    }

    private fun place(page: Int, u: Double, v: Double) = run("Reading the text") {
        val work = work ?: return@run
        val start = lastAdded ?: withContext(Dispatchers.IO) { work.like(page, u, v) } ?: NewText("", size = 14.0)
        placing = Placing(page, u, v, start, null)
    }

    fun add(new: NewText) = run("Adding it") {
        val now = placing ?: return@run
        val made = tryOut(now.page, { it.add(now.page, now.u, now.v, new) }, { trial, pages -> nearby(trial.part, pages, now.page) })
        now.result?.let { work?.discard(it.trial) }
        lastAdded = new
        placing = Placing(now.page, now.u, now.v, new, made)
    }

    fun retypeAdded() {
        val now = placing ?: return
        now.result?.let { work?.discard(it.trial) }
        placing = Placing(now.page, now.u, now.v, now.new, null)
    }

    /** Closes the sheet but remembers what was typed, so the next tap can put it somewhere else. */
    fun stopAdding() {
        placing?.result?.let { work?.discard(it.trial) }
        placing = null
    }

    fun keepAdded() {
        val trial = placing?.result?.trial ?: return
        swap("Keeping it") { it.keep(trial) }
        lastAdded = lastAdded?.copy(text = "")
        placing = null
    }

    /** Looks for a font online. If that was to match text being changed, tries the change again with it. */
    fun findFont(name: String, retry: String? = null) = run("Looking for the font") {
        hunted = null
        when (val got = withContext(Dispatchers.IO) { shop.find(name).also { lookalikes.refresh() } }) {
            is Hunt.Got -> {
                showFonts()
                hunted = "Added ${got.family} from ${got.site}."
                if (retry != null) change(retry, null)
            }
            is Hunt.Nothing -> if (retry != null) message = got.why else hunted = got.why
        }
    }

    fun addFont(uri: Uri) = run("Adding the font") {
        hunted = null
        val font = withContext(Dispatchers.IO) {
            val source = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw CannotEdit("That file couldn't be opened.")
            val data = source.use { from -> val out = java.io.ByteArrayOutputStream(); from.copyTo(out); out.toByteArray() }
            shop.keep(data).also { lookalikes.refresh() }
        }
        showFonts()
        hunted = "Added ${font.family} ${font.style}."
    }

    fun removeFont(family: String) = run("Removing the font") {
        withContext(Dispatchers.IO) { lookalikes.remove(family) }
        if (lastAdded?.family == family) lastAdded = lastAdded?.copy(family = "Liberation Sans")
        hunted = null
        showFonts()
    }

    /** The changed line with a little space around it, and no smaller than is comfortable to look at. */
    private fun around(change: Box, line: Box, pages: Pages, page: Int): Box {
        val size = pages.sizes[page]
        val least = 170.0 / size.width
        val middle = (change.left + change.right) / 2
        val wide = maxOf(change.right - change.left + 24.0 / size.width, least).coerceAtMost(1.0)
        val left = (middle - wide / 2).coerceIn(0.0, 1.0 - wide)
        val pad = 7.0 / size.height
        return Box(left, minOf(change.bottom + pad, 1.0), left + wide, maxOf(change.top - pad, 0.0))
    }

    fun use(wanted: Tool) {
        stopHiding()
        // Tapping Edit again puts scrolling back after boxing words in a picture.
        framing = wanted == Tool.EDIT && allPicture && !(tool == Tool.EDIT && framing)
        tool = wanted
    }

    /** A box was drawn: hide what's in it, or change the words in it. */
    fun box(page: Int, place: Box) {
        if (tool == Tool.HIDE) return hide(page, place, Finish.BLEND)
        run("Reading the picture") {
            val work = work ?: return@run
            val known = withContext(Dispatchers.IO) { work.printed(page, place) }
            rewriting = Rewriting(page, place, known, known, Look(), null)
        }
    }

    fun hide(page: Int, place: Box, finish: Finish) = run("Hiding it") {
        val work = work ?: return@run
        val last = boxed?.result
        boxed = Boxed(page, place, finish, last)
        try {
            val made = tryOut(page, { it.hide(page, place, finish) }, { _, pages -> nearby(place, pages, page) })
            last?.let { work.discard(it.trial) }
            boxed = Boxed(page, place, finish, made)
        } catch (e: Throwable) {
            last?.let { work.discard(it.trial) }
            boxed = null
            throw e
        }
    }

    /** The box with plenty around it, since a bad match only shows next to the real thing. */
    private fun nearby(box: Box, pages: Pages, page: Int): Box {
        val size = pages.sizes[page]
        val tall = ((box.bottom - box.top) * size.height + 44).coerceAtMost(size.height.toDouble())
        val wide = maxOf((box.right - box.left) * size.width + 60, 190.0, tall * 1.1).coerceAtMost(size.width.toDouble())
        val left = ((box.left + box.right) / 2 - wide / size.width / 2).coerceIn(0.0, 1 - wide / size.width)
        val top = ((box.top + box.bottom) / 2 - tall / size.height / 2).coerceIn(0.0, 1 - tall / size.height)
        return Box(left, top + tall / size.height, left + wide / size.width, top)
    }

    fun stopHiding() {
        boxed?.result?.let { work?.discard(it.trial) }
        boxed = null
    }

    fun keepHidden() {
        val trial = boxed?.result?.trial ?: return
        swap("Keeping it") { it.keep(trial) }
        boxed = null
    }

    fun backToTyping() {
        preview?.let { work?.discard(it.trial) }
        preview = null
    }

    fun stopEditing() {
        backToTyping()
        tapped = null
    }

    fun keep() {
        val trial = preview?.trial ?: return
        swap("Keeping it") { it.keep(trial) }
        preview = null
        tapped = null
    }

    fun undo() = swap("Undoing") { it.undo() }
    fun redo() = swap("Redoing") { it.redo() }

    private fun swap(doing: String, how: (Work) -> Unit) = run(doing) {
        val work = work ?: return@run
        val name = shown?.name ?: return@run
        show(name, withContext(Dispatchers.IO) { how(work); Pages(work.view) })
    }

    fun save(to: Uri) = run("Saving") {
        val work = work ?: return@run
        withContext(Dispatchers.IO) {
            val out = getApplication<Application>().contentResolver.openOutputStream(to, "wt") ?: throw CannotEdit("That place couldn't be written to.")
            out.use { o -> work.file.inputStream().use { it.copyTo(o) } }
            work.markSaved()
        }
        shown?.let { show(it.name, it.pages) }
        message = "Saved. Your original is unchanged."
    }

    /** Saves one page as a picture, at the photo's own size if it started as one. */
    fun savePicture(to: Uri, page: Int) = run("Saving") {
        val work = work ?: return@run
        val pages = shown?.pages ?: return@run
        withContext(Dispatchers.IO) {
            val picture = pages.draw(page, if (photoWidth > 0) photoWidth else 2480) ?: return@withContext
            val out = getApplication<Application>().contentResolver.openOutputStream(to, "wt") ?: throw CannotEdit("That place couldn't be written to.")
            out.use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            picture.recycle()
            if (pages.sizes.size == 1) work.markSaved()
        }
        shown?.let { show(it.name, it.pages) }
        message = "Saved as a picture. Your original is unchanged."
    }

    fun close() {
        stopEditing()
        stopRewriting()
        stopAdding()
        lastAdded = null
        use(Tool.EDIT)
        framing = false
        viewModelScope.launch { closeNow() }
    }

    private suspend fun closeNow() {
        val old = work
        val pages = shown?.pages
        work = null
        shown = null
        withContext(Dispatchers.IO) { pages?.close(); old?.close() }
    }

    override fun onCleared() {
        shown?.pages?.close()
        work?.close()
    }

    private fun nameOf(uri: Uri): String {
        val asked = runCatching {
            getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return (asked ?: uri.lastPathSegment?.substringAfterLast('/') ?: "PDF").replace(Regex("\\.(pdf|jpe?g|png|webp|heic|heif)$", RegexOption.IGNORE_CASE), "")
    }

    private companion object { const val PART_WIDTH = 1100 }
}
