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
            // "photo" jobs find the page in a plain .ppm picture, then write it flattened, with even light.
            if (row.endsWith("\tphoto")) {
                val snap = readPpm(File(from))
                val started = System.nanoTime()
                val corners = Photo.find(snap)
                val found = System.nanoTime()
                val flat = Photo.flatten(snap, corners ?: Corners.whole)
                writePpm(flat, File("$to-flat.ppm"))
                Photo.even(flat)
                writePpm(flat, File("$to-even.ppm"))
                report.println("$row\t${corners?.spots?.joinToString { "%.4f %.4f".format(it.x, it.y) }}\t${flat.wide}x${flat.tall}\t${(found - started) / 1_000_000}ms\t${(System.nanoTime() - found) / 1_000_000}ms")
                continue
            }
            // "add" jobs give the place in fractions of the page, then the text.
            if (row.endsWith("\tadd")) {
                val result = runCatching {
                    PdfFile.open(File(from), testFonts).use { pdf ->
                        val (u, v) = old.split(',').map { it.toDouble() }
                        val a = pdf.adder(pdf.text(page.toInt())).add(u, v, NewText(new.replace("\\n", "\n"), "Carlito", bold = true, size = 16.0, colour = 0xC2185B))
                        pdf.save(File(to))
                        "ok\t${a.font}\t${a.off}\t${a.area.csv()}"
                    }
                }.getOrElse { "error\t$it" }
                report.println("$row\t$result")
                continue
            }
            // "hide" jobs give the box in fractions of the page, then the finish.
            if (row.endsWith("\thide")) {
                val result = runCatching {
                    PdfFile.open(File(from), testFonts).use { pdf ->
                        val text = pdf.text(page.toInt())
                        val (u, v, u2, v2) = old.split(',').map { it.toDouble() }
                        val sheet = Sheet(text.page)
                        val a = sheet.toPage(u, v)
                        val b = sheet.toPage(u2, v2)
                        val area = Box(minOf(a.first, b.first), minOf(a.second, b.second), maxOf(a.first, b.first), maxOf(a.second, b.second))
                        if (new.startsWith("write|")) {
                            // "write|old|new" replaces words in the picture under the box.
                            val (_, was, now) = new.split('|')
                            val w = pdf.hider(text).rewrite(area, was.ifEmpty { null }, now, Look())
                            pdf.save(File(to))
                            return@use listOf("ok", w.label, w.likeness?.let { "%.3f".format(it) }, w.tight).joinToString("\t")
                        }
                        val h = pdf.hider(text).hide(area, Finish.valueOf(new))
                        pdf.save(File(to))
                        listOf("ok", h.words, h.pictures, h.smudge, h.leftover, h.named).joinToString("\t")
                    }
                }.getOrElse { "error\t${it.javaClass.simpleName}: ${it.message}\t${it.stackTrace.firstOrNull { s -> "daedalus" in s.className }}" }
                report.println("$row\t$result")
                continue
            }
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

fun readPpm(file: File): Snap {
    val all = file.readBytes()
    var at = 0
    fun word(): String { val from = at; while (all[at].toInt().toChar() !in " \n") at++; return String(all, from, at++ - from) }
    word()
    val wide = word().toInt()
    val tall = word().toInt()
    word()
    return Snap(wide, tall, IntArray(wide * tall) { i -> (all[at + 3 * i].toInt() and 255 shl 16) or (all[at + 3 * i + 1].toInt() and 255 shl 8) or (all[at + 3 * i + 2].toInt() and 255) })
}

fun writePpm(snap: Snap, file: File) = file.writeBytes("P6 ${snap.wide} ${snap.tall} 255\n".toByteArray() + ByteArray(snap.dots.size * 3) { (snap.dots[it / 3] shr (16 - 8 * (it % 3))).toByte() })
