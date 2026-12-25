package io.github.itzaeksia.daedalus

import io.github.itzaeksia.daedalus.pdf.Box
import io.github.itzaeksia.daedalus.pdf.CannotEdit
import io.github.itzaeksia.daedalus.pdf.Change
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.Hidden
import io.github.itzaeksia.daedalus.pdf.Hider
import io.github.itzaeksia.daedalus.pdf.Lookalikes
import io.github.itzaeksia.daedalus.pdf.PdfFile
import io.github.itzaeksia.daedalus.pdf.Sheet
import io.github.itzaeksia.daedalus.pdf.runAt
import java.io.Closeable
import java.io.File

/** Text someone tapped. [place] is in fractions of the page from the top left. */
class Tapped(val page: Int, val index: Int, val text: String, val place: Box, val refusal: String?)

/** A change that's been made in a copy, waiting for a yes or no. */
class Trial(val file: File, val view: File, val page: Int, val part: Box)

/**
 * One PDF being worked on. Every kept change is a new file in the app's private folder, which is what makes undo
 * simple and means the original is never written to.
 */
class Work(private val folder: File, original: File, private val password: String, private val lookalikes: Lookalikes) : Closeable {
    private class Version(val file: File, val view: File)

    private val versions = ArrayList<Version>()
    private var at = 0
    private var next = 0
    private var reader: PdfFile

    /** The version last saved outside the app. */
    private var savedAt: File = original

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
    fun textAt(page: Int, u: Double, v: Double): Tapped? {
        val text = reader.text(page)
        val sheet = Sheet(text.page)
        val (x, y) = sheet.toPage(u, v)
        val run = text.runAt(x, y, REACH) ?: return null
        val refusal = if (!changesAllowed) PdfFile.LOCKED else run.refusal
        return Tapped(page, text.runs.indexOf(run), run.text, sheet.toScreen(run.box), refusal)
    }

    /** Makes the change in a new file. Null if [wanted] is what's already there. */
    @Synchronized
    fun attempt(tapped: Tapped, wanted: String): Pair<Trial, Change>? {
        PdfFile.open(file, lookalikes, password).use { pdf ->
            val text = pdf.text(tapped.page)
            val run = text.runs[tapped.index]
            val sheet = Sheet(text.page)
            val change = pdf.editor(text).change(run, wanted) ?: return null
            val locked = pdf.encrypted
            val to = fresh("edit")
            pdf.save(to)
            return Trial(to, viewOf(to, locked), tapped.page, sheet.toScreen(change.area)) to change
        }
    }

    /** Hides what's in a box, in a new file. [box] is in fractions of the page from the top left. */
    @Synchronized
    fun hide(page: Int, box: Box, finish: Finish): Pair<Trial, Hidden> {
        PdfFile.open(file, lookalikes, password).use { pdf ->
            val text = pdf.text(page)
            val sheet = Sheet(text.page)
            val (x, y) = sheet.toPage(box.left, box.top)
            val (x2, y2) = sheet.toPage(box.right, box.bottom)
            val area = Box(minOf(x, x2), minOf(y, y2), maxOf(x, x2), maxOf(y, y2))
            val hidden = pdf.hider(text).hide(area, finish)
            val locked = pdf.encrypted
            val to = fresh("hide")
            pdf.save(to)
            // Trust the saved file, not the plan.
            if (PdfFile.open(to, lookalikes, password).use { Hider.remains(it.text(page), area) }) {
                to.delete()
                throw CannotEdit("Some of the words couldn't be removed properly, so nothing was hidden.")
            }
            return Trial(to, viewOf(to, locked), page, box) to hidden
        }
    }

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
