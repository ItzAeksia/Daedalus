package io.github.itzaeksia.daedalus

import io.github.itzaeksia.daedalus.pdf.Added
import io.github.itzaeksia.daedalus.pdf.Box
import io.github.itzaeksia.daedalus.pdf.CannotEdit
import io.github.itzaeksia.daedalus.pdf.Change
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.Hidden
import io.github.itzaeksia.daedalus.pdf.Hider
import io.github.itzaeksia.daedalus.pdf.Letter
import io.github.itzaeksia.daedalus.pdf.Look
import io.github.itzaeksia.daedalus.pdf.Lookalikes
import io.github.itzaeksia.daedalus.pdf.NewText
import io.github.itzaeksia.daedalus.pdf.PageText
import io.github.itzaeksia.daedalus.pdf.PdfFile
import io.github.itzaeksia.daedalus.pdf.Sheet
import io.github.itzaeksia.daedalus.pdf.Written
import io.github.itzaeksia.daedalus.pdf.runAt
import java.io.Closeable
import java.io.File
import kotlin.math.roundToInt

/** What's under a tap, when it isn't text that can be changed directly. */
sealed class Under {
    class Words(val tapped: Tapped) : Under()
    /** A word in a scan, known because the scan can be searched. [place] is round the word. */
    class Printed(val word: String, val place: Box) : Under()
    object Picture : Under()
    object Nothing : Under()
}

/** Text someone tapped. [place] is in fractions of the page from the top left. */
class Tapped(val page: Int, val index: Int, val text: String, val place: Box, val refusal: String?)

/** A change that's been made in a copy, waiting for a yes or no. */
class Trial(val file: File, val view: File, val page: Int, val part: Box)

/**
 * One PDF being worked on. Every kept change is a new file in the app's private folder, which is what makes undo
 * simple and means the original is never written to.
 */
class Work(private val folder: File, original: File, private val password: String, private val lookalikes: Lookalikes, fromPhoto: Boolean = false) : Closeable {
    private class Version(val file: File, val view: File)

    private val versions = ArrayList<Version>()
    private var at = 0
    private var next = 0
    private var reader: PdfFile

    /** The version last saved outside the app. */
    private var savedAt: File? = if (fromPhoto) null else original

    val signed: Boolean
    val changesAllowed: Boolean

    init {
        reader = PdfFile.open(original, lookalikes, password)
        signed = reader.signed
        changesAllowed = reader.changesAllowed
        versions += Version(original, viewOf(original, reader.encrypted))
    }

    val file: File get() = versions[at].file
    val view: File get() = versions[at].view
    val canUndo get() = at > 0
    val canRedo get() = at < versions.lastIndex
    val unsaved get() = file != savedAt

    private fun fresh(kind: String) = File(folder, "${next++}-$kind.pdf")

    /** Android's viewer can't open locked files on most phones, so it gets an unlocked copy, deleted with the rest. */
    private fun viewOf(file: File, locked: Boolean): File {
        if (!locked) return file
        return fresh("view").also { to -> PdfFile.open(file, lookalikes, password).use { it.saveUnlocked(to) } }
    }

    @Synchronized
    fun under(page: Int, u: Double, v: Double): Under {
        val text = reader.text(page)
        val sheet = Sheet(text.page)
        val (x, y) = sheet.toPage(u, v)
        val run = text.runAt(x, y, REACH)
        val overPicture = text.pictures.any { it.box.grow(1.0).holds(Box(x, y, x, y)) }
        if (run != null && run.letters.any { it.state.hidden }) {
            // A scan that can be searched: work out which word was tapped.
            val word = words(run.letters).minByOrNull { w -> val b = w.map { it.ink }; maxOf(b.minOf { it.left } - x, x - b.maxOf { it.right }, 0.0) }
            if (word != null) {
                val ink = Box(word.minOf { it.ink.left }, word.minOf { it.ink.bottom }, word.maxOf { it.ink.right }, word.maxOf { it.ink.top })
                return Under.Printed(word.joinToString("") { it.text }, sheet.toScreen(ink.grow(0.06 * word.first().size)))
            }
        }
        if (run != null) return Under.Words(Tapped(page, text.runs.indexOf(run), run.text, sheet.toScreen(run.box), if (!changesAllowed) PdfFile.LOCKED else run.refusal))
        return if (overPicture) Under.Picture else Under.Nothing
    }

    private fun words(letters: List<Letter>): List<List<Letter>> {
        val out = arrayListOf(ArrayList<Letter>())
        for (l in letters) {
            val last = out.last().lastOrNull()
            if (l.text.isBlank()) { if (last != null) out += ArrayList<Letter>(); continue }
            if (last != null && l.start - last.end > 0.2 * l.size) out += ArrayList<Letter>()
            out.last() += l
        }
        return out.filter { it.isNotEmpty() }
    }

    /** True if a page has no text of its own, only pictures. */
    @Synchronized
    fun onlyPictures(page: Int): Boolean = reader.text(page).let { t -> t.pictures.isNotEmpty() && t.letters.none { !it.state.hidden && it.text.isNotBlank() } }

    /** Words in a scan under a box, if the scan can be searched. */
    @Synchronized
    fun printed(page: Int, box: Box): String {
        val text = reader.text(page)
        val area = Sheet(text.page).area(box)
        return text.letters.filter { it.state.hidden }.groupBy { it.lineKey }.values.map { line ->
            words(line.filter { l -> area.holds(l.ink.let { val x = (it.left + it.right) / 2; val y = (it.bottom + it.top) / 2; Box(x, y, x, y) }) }).joinToString(" ") { w -> w.joinToString("") { it.text } }
        }.filter { it.isNotBlank() }.joinToString("\n")
    }

    /** New text that looks like what's nearest to a spot. */
    @Synchronized
    fun like(page: Int, u: Double, v: Double): NewText? {
        val text = reader.text(page)
        val (x, y) = Sheet(text.page).toPage(u, v)
        val near = text.letters.filter { !it.state.hidden && it.text.isNotBlank() }.minByOrNull { l -> val dx = maxOf(l.ink.left - x, 0.0, x - l.ink.right); val dy = maxOf(l.ink.bottom - y, 0.0, y - l.ink.top); dx * dx + dy * dy } ?: return null
        val name = near.font.name.lowercase()
        return NewText("", lookalikes.pick(near.font).family, Lookalikes.weightOf(name, false) >= 600, Lookalikes.isSlanted(name), (near.size * 2).roundToInt() / 2.0)
    }

    private fun Sheet.area(box: Box): Box {
        val (x, y) = toPage(box.left, box.top)
        val (x2, y2) = toPage(box.right, box.bottom)
        return Box(minOf(x, x2), minOf(y, y2), maxOf(x, x2), maxOf(y, y2))
    }

    /** Tries something out in a new file. [make] says what changed and where, or null if nothing did. */
    @Synchronized
    private fun <T> trial(kind: String, page: Int, make: (PdfFile, PageText, Sheet) -> Pair<T, Box>?): Pair<Trial, T>? {
        PdfFile.open(file, lookalikes, password).use { pdf ->
            val text = pdf.text(page)
            val (made, part) = make(pdf, text, Sheet(text.page)) ?: return null
            val locked = pdf.encrypted
            val to = fresh(kind)
            pdf.save(to)
            return Trial(to, viewOf(to, locked), page, part) to made
        }
    }

    /** Makes the change in a new file, in the font called [family] if there is one. Null if [wanted] is what's already there. */
    fun attempt(tapped: Tapped, wanted: String, family: String?): Pair<Trial, Change>? = trial("edit", tapped.page) { pdf, text, sheet ->
        pdf.editor(text, family).change(text.runs[tapped.index], wanted)?.let { it to sheet.toScreen(it.area) }
    }

    /** Hides what's in a box, in a new file. [box] is in fractions of the page from the top left. */
    fun hide(page: Int, box: Box, finish: Finish): Pair<Trial, Hidden> {
        val made = trial("hide", page) { pdf, text, sheet -> pdf.hider(text).hide(sheet.area(box), finish) to box }!!
        // Trust the saved file, not the plan.
        val left = PdfFile.open(made.first.file, lookalikes, password).use { pdf -> pdf.text(page).let { Hider.remains(it, Sheet(it.page).area(box)) } }
        if (left) {
            discard(made.first)
            throw CannotEdit("Some of the words couldn't be removed properly, so nothing was hidden.")
        }
        return made
    }

    /** Replaces the words in a box in a scan or photo, inside the picture itself. */
    fun rewrite(page: Int, box: Box, old: String?, new: String, look: Look): Pair<Trial, Written> =
        trial("words", page) { pdf, text, sheet -> pdf.hider(text).rewrite(sheet.area(box), old, new, look) to box }!!

    fun add(page: Int, u: Double, v: Double, new: NewText): Pair<Trial, Added> =
        trial("add", page) { pdf, text, sheet -> pdf.adder(text).add(u, v, new).let { it to sheet.toScreen(it.area) } }!!

    @Synchronized
    fun keep(trial: Trial) {
        while (versions.lastIndex > at) versions.removeAt(versions.lastIndex).let { drop(it.file, it.view) }
        versions += Version(trial.file, trial.view)
        move(at + 1)
    }

    fun discard(trial: Trial) = drop(trial.file, trial.view)

    @Synchronized
    fun undo() { if (canUndo) move(at - 1) }

    @Synchronized
    fun redo() { if (canRedo) move(at + 1) }

    fun markSaved() { savedAt = file }

    private fun move(to: Int) {
        at = to
        reader.close()
        reader = PdfFile.open(file, lookalikes, password)
    }

    private fun drop(vararg files: File) = files.forEach { if (it != savedAt) it.delete() }

    override fun close() {
        reader.close()
        folder.deleteRecursively()
    }

    companion object {
        /** How far from the text a tap can land, in PDF points. */
        const val REACH = 10.0
    }
}
