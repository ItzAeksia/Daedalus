package io.github.itzaeksia.daedalus

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.unit.IntSize
import io.github.itzaeksia.daedalus.pdf.Box
import java.io.Closeable
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Draws pages with Android's own PDF viewer, which only does one at a time. */
class Pages(file: File) : Closeable {
    private val renderer = PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
    private var closed = false

    /** Page sizes, for laying them out before they're drawn. */
    val sizes: List<IntSize> = List(renderer.pageCount) { i -> renderer.openPage(i).use { IntSize(it.width.coerceAtLeast(1), it.height.coerceAtLeast(1)) } }

    /** Null if the file has been closed since this was asked for. */
    fun draw(page: Int, width: Int): Bitmap? {
        val size = sizes[page]
        val shape = size.height.toDouble() / size.width
        val wide = minOf(width.toDouble(), sqrt(MOST_PIXELS / shape)).roundToInt().coerceAtLeast(1)
        return draw(page, wide, (wide * shape).roundToInt().coerceAtLeast(1), Matrix().apply { setScale(wide / size.width.toFloat(), wide / size.width.toFloat()) })
    }

    /** One part of a page, enlarged. [part] is in fractions of the page from the top left. */
    fun drawPart(page: Int, part: Box, width: Int): Bitmap? {
        val size = sizes[page]
        val scale = (width / ((part.right - part.left) * size.width)).toFloat()
        val tall = ((part.bottom - part.top) * size.height * scale).roundToInt().coerceIn(1, width * 2)
        return draw(page, width, tall, Matrix().apply {
            setScale(scale, scale)
            postTranslate((-part.left * size.width * scale).toFloat(), (-part.top * size.height * scale).toFloat())
        })
    }

    @Synchronized
    private fun draw(page: Int, width: Int, height: Int, matrix: Matrix): Bitmap? {
        if (closed) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        renderer.openPage(page).use { it.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        return bitmap
    }

    @Synchronized
    override fun close() {
        if (!closed) renderer.close()
        closed = true
    }

    private companion object { const val MOST_PIXELS = 12_000_000.0 }
}
