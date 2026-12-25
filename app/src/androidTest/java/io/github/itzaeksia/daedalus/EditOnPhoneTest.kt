package io.github.itzaeksia.daedalus

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.itzaeksia.daedalus.pdf.Box
import io.github.itzaeksia.daedalus.pdf.Finish
import io.github.itzaeksia.daedalus.pdf.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** The whole job with Android's own viewer: find the text by tapping, change it, and check what it draws. */
@RunWith(AndroidJUnit4::class)
class EditOnPhoneTest {
    private fun check(name: String, old: String, new: String, match: Match, page: Int = 0, password: String = "") {
        val folder = File(phone.cacheDir, "check").apply { deleteRecursively(); mkdirs() }
        val original = File(folder, "original.pdf").also { sample(name).copyTo(it) }
        val bytes = original.readBytes()
        Work(folder, original, password, phoneFonts()).use { work ->
            val place = find(original, page, old, password)
            val tapped = (work.under(page, place.first, place.second) as Under.Words).tapped
            assertTrue(tapped.text, old in tapped.text)
            val before = Pages(work.view).use { it.draw(page, 1200)!! }
            val (trial, change) = work.attempt(tapped, tapped.text.replaceFirst(old, new), null)!!
            assertEquals(match, change.match)
            work.keep(trial)
            val after = Pages(work.view).use { it.draw(page, 1200)!! }

            assertEquals(before.width to before.height, after.width to after.height)
            assertOnly(name, before, after, trial.part)
            assertTrue("the original was written to", bytes.contentEquals(original.readBytes()))
            work.undo()
            assertEquals(original, work.file)
        }
    }

    /** Something changed inside [part] of the page, and nothing anywhere else. */
    private fun assertOnly(name: String, before: Bitmap, after: Bitmap, part: Box) {
        var inside = 0
        var outside = 0
        for (y in 0 until before.height) for (x in 0 until before.width) {
            if (same(before.getPixel(x, y), after.getPixel(x, y))) continue
            val u = x.toDouble() / before.width
            val v = y.toDouble() / before.height
            if (u in part.left - 0.005..part.right + 0.005 && v in part.top - 0.005..part.bottom + 0.005) inside++ else if (!nudged(before, after, x, y)) outside++
        }
        assertTrue("$name: nothing changed", inside > 0)
        assertTrue("$name: $outside dots changed elsewhere on the page", outside < 30)
    }

    private fun checkHide(name: String, box: Box, page: Int = 0) {
        val folder = File(phone.cacheDir, "check").apply { deleteRecursively(); mkdirs() }
        val original = File(folder, "original.pdf").also { sample(name).copyTo(it) }
        Work(folder, original, "", phoneFonts()).use { work ->
            val before = Pages(work.view).use { it.draw(page, 1200)!! }
            for (finish in Finish.entries) {
                val (trial, _) = work.hide(page, box, finish)
                assertOnly("$name $finish", before, Pages(trial.view).use { it.draw(page, 1200)!! }, box)
                work.discard(trial)
            }
        }
    }

    private fun same(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) < 180

    /** Old LaTeX letters are tiny pictures that snap to whole dots, so rounding alone can put one a single dot away. */
    private fun nudged(before: Bitmap, after: Bitmap, x: Int, y: Int): Boolean {
        val now = after.getPixel(x, y)
        return (-1..1).any { dx -> (-1..1).any { dy -> x + dx in 0 until before.width && y + dy in 0 until before.height && same(before.getPixel(x + dx, y + dy), now) } }
    }

    private fun find(file: File, page: Int, text: String, password: String): Pair<Double, Double> =
        io.github.itzaeksia.daedalus.pdf.PdfFile.open(file, phoneFonts(), password).use { pdf ->
            val words = pdf.text(page)
            val box = io.github.itzaeksia.daedalus.pdf.Sheet(words.page).toScreen(words.runs.first { text in it.text }.box)
            (box.left + box.right) / 2 to (box.top + box.bottom) / 2
        }

    @Test fun hideText() = checkHide("private", Box(0.2, 0.18, 0.4, 0.15))
    @Test fun hideOnScan() = checkHide("scan-with-words", Box(0.1, 0.2, 0.7, 0.12))
    @Test fun hideOnStrips() = checkHide("scan-in-strips", Box(0.2, 0.2, 0.75, 0.1))
    @Test fun hideOnTurnedPage() = checkHide("rotated", Box(0.8, 0.5, 0.95, 0.1))

    @Test fun invoice() = check("invoice", "late payment", "late journey", Match.TWIN)
    @Test fun date() = check("letter", "31 January 2027", "07 January 2031", Match.EXACT)
    @Test fun amount() = check("statement", "27.85", "127.85", Match.EXACT)
    @Test fun standardFont() = check("statement", "Photography", "Photograph", Match.EXACT)
    @Test fun turned() = check("rotated", "31 January 2027", "07 January 2031", Match.EXACT)
    @Test fun latex() = check("latex", "Signed", "Quartz", Match.CLOSE)
    @Test fun longFile() = check("500-pages", "14 November 2026", "07 August 2031", Match.EXACT, page = 436)
    @Test fun withPassword() = check("password", "Travel", "Trains", Match.EXACT, password = "daedalus")
    @Test fun lockedByOwner() = check("locked-by-owner", "late payment", "late payments", Match.EXACT)
}
