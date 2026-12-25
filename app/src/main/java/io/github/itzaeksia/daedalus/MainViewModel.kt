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
import io.github.itzaeksia.daedalus.pdf.Box
import io.github.itzaeksia.daedalus.pdf.CannotEdit
import io.github.itzaeksia.daedalus.pdf.Change
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.Hidden
import io.github.itzaeksia.daedalus.pdf.Lookalikes
import io.github.itzaeksia.daedalus.pdf.NeedsPassword
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** The PDF on screen. A new one is made after every change, so the screen knows to redraw. */
class Shown(val name: String, val pages: Pages, val signed: Boolean, val canUndo: Boolean, val canRedo: Boolean, val unsaved: Boolean)

class Preview(val before: ImageBitmap, val after: ImageBitmap, val change: Change, internal val trial: Trial)

/** A box drawn over something to hide. [place] is in fractions of the page from the top left. [result] arrives once it's been tried. */
class Boxed(val page: Int, val place: Box, val finish: Finish, val result: HidePreview?)

class HidePreview(val before: ImageBitmap, val after: ImageBitmap, val hidden: Hidden, internal val trial: Trial)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)
    val settings: StateFlow<Settings> = store.settings
    fun change(edit: (Settings) -> Settings) = store.change(edit)

    var shown by mutableStateOf<Shown?>(null)
        private set
    var tapped by mutableStateOf<Tapped?>(null)
        private set
    var preview by mutableStateOf<Preview?>(null)
        private set
    /** True while dragging draws a box to hide something, instead of scrolling. */
    var hiding by mutableStateOf(false)
        private set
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
    private val lookalikes by lazy { Lookalikes { app.assets.open("fonts/$it") } }

    init {
        PDFBoxResourceLoader.init(app)
        // Anything left by a crash.
        root.deleteRecursively()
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

    fun open(uri: Uri) = run("Opening") {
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

    private suspend fun start(copy: File, name: String, password: String) {
        try {
            val (opened, pages) = withContext(Dispatchers.IO) {
                val opened = Work(copy.parentFile!!, copy, password, lookalikes)
                try { opened to Pages(opened.view) } catch (e: Exception) { opened.close(); throw e }
            }
            closeNow()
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

    fun tap(page: Int, u: Float, v: Float) = run("Reading the text") {
        val work = work ?: return@run
        val found = withContext(Dispatchers.IO) { work.textAt(page, u.toDouble(), v.toDouble()) }
        when {
            found == null -> message = "There's no text there to change."
            found.refusal != null -> message = found.refusal
            else -> { preview = null; tapped = found }
        }
    }

    fun tryChange(wanted: String) = run("Making the change") {
        val work = work ?: return@run
        val target = tapped ?: return@run
        val pages = shown?.pages ?: return@run
        val text = wanted.replace('\n', ' ')
        val made = withContext(Dispatchers.IO) {
            val (trial, change) = work.attempt(target, text) ?: return@withContext null
            try {
                Pages(trial.view).use { new ->
                    // Some files hold text that never shows, such as the words behind a scan.
                    val same = pages.draw(target.page, 1000)!!.sameAs(new.draw(target.page, 1000)!!)
                    if (same) throw CannotEdit("Nothing you can see changed, so those words are probably part of a picture. The change wasn't kept.")
                    val part = around(trial.part, target.place, pages, target.page)
                    Preview(pages.drawPart(target.page, part, PART_WIDTH)!!.asImageBitmap(), new.drawPart(target.page, part, PART_WIDTH)!!.asImageBitmap(), change, trial)
                }
            } catch (e: Throwable) {
                work.discard(trial)
                throw e
            }
        }
        if (made == null) message = "That's the same as what's there now." else preview = made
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

    fun hideMode(on: Boolean) {
        stopHiding()
        hiding = on
    }

    fun hide(page: Int, place: Box, finish: Finish) = run("Hiding it") {
        val work = work ?: return@run
        val pages = shown?.pages ?: return@run
        val last = boxed?.result
        boxed = Boxed(page, place, finish, last)
        try {
            val made = withContext(Dispatchers.IO) {
                val (trial, hidden) = work.hide(page, place, finish)
                try {
                    Pages(trial.view).use { new ->
                        val part = nearby(place, pages, page)
                        HidePreview(pages.drawPart(page, part, PART_WIDTH)!!.asImageBitmap(), new.drawPart(page, part, PART_WIDTH)!!.asImageBitmap(), hidden, trial)
                    }
                } catch (e: Throwable) {
                    work.discard(trial)
                    throw e
                }
            }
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

    fun close() {
        stopEditing()
        hideMode(false)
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
        return (asked ?: uri.lastPathSegment?.substringAfterLast('/') ?: "PDF").removeSuffix(".pdf").removeSuffix(".PDF")
    }

    private companion object { const val PART_WIDTH = 1100 }
}
