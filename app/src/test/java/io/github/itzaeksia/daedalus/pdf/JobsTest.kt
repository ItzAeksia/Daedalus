package io.github.itzaeksia.daedalus.pdf

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs a list of edits on real PDFs, for checking the results in other readers. Skipped unless
 * -Ddaedalus.jobs names a file with one tab-separated edit per line: input, output, page, old, new. A sixth
 * column of "tap" goes through the same route as tapping a line in the app.
 */
class JobsTest {
    @Test
    fun runJobs() {
        val list = System.getProperty("daedalus.jobs")
        assumeTrue(list != null)
        val report = File("$list.out").printWriter()
        for (row in File(list!!).readLines()) {
            val (from, to, page, old, new) = row.split('\t')
            val tapped = row.endsWith("\ttap")
            val started = System.nanoTime()
            val result = runCatching {
                PdfFile.open(File(from), testFonts).use { pdf ->
                    val text = pdf.text(page.toInt())
                    val editor = pdf.editor(text)
                    val c = if (tapped) {
                        val run = text.runs.firstOrNull { old in it.text } ?: return@use "missing"
                        run.refusal?.let { return@use "refused\t$it" }
                        editor.change(run, run.text.replaceFirst(old, new))!!
                    } else editor.replaceFirst(old, new) ?: return@use "missing"
                    pdf.save(File(to))
                    listOf("ok", c.match, c.font, c.missing, c.side, c.squeezed, c.overflow, c.area.csv(), c.newText.csv()).joinToString("\t")
                }
            }.getOrElse { "error\t${it.javaClass.simpleName}: ${it.message}\t${it.stackTrace.firstOrNull { s -> "daedalus" in s.className }}" }
            report.println("${row.removeSuffix("\ttap")}\t${(System.nanoTime() - started) / 1_000_000}\t$result")
        }
        report.close()
    }

    private fun Box.csv() = "$left,$bottom,$right,$top"
}

val testFonts = Lookalikes { File("src/main/assets/fonts/$it").inputStream() }
