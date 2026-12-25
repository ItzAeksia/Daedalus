package io.github.itzaeksia.daedalus

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.itzaeksia.daedalus.pdf.CannotEdit
import io.github.itzaeksia.daedalus.pdf.Corners
import io.github.itzaeksia.daedalus.pdf.Photo
import io.github.itzaeksia.daedalus.pdf.Snap
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.sqrt

/** A photo on its way to becoming a page. */
class PhotoShown private constructor(val name: String, private val snap: Snap, val picture: ImageBitmap, val corners: Corners, val found: Corners?, val even: Boolean) {
    val wide get() = snap.wide
    val tall get() = snap.tall

    /** How many dots wide the finished page came out. */
    var usedWidth = 0
        private set

    fun with(moved: Corners) = PhotoShown(name, snap, picture, moved, found, even)
    fun lit(on: Boolean) = PhotoShown(name, snap, picture, corners, found, on)

    fun turned(): PhotoShown {
        val round = Photo.turn(snap)
        fun turn(c: Corners) = Corners(c.spots.map { io.github.itzaeksia.daedalus.pdf.Spot(1 - it.y, it.x) }.let { listOf(it[3], it[0], it[1], it[2]) })
        return PhotoShown(name, round, view(round), turn(corners), found?.let(::turn), even)
    }

    /** Flattens the page and puts it in a PDF. */
    fun make(to: File) {
        var flat = Photo.flatten(snap, corners)
        if (even) { if (flat === snap) flat = Snap(snap.wide, snap.tall, snap.dots.copyOf()); Photo.even(flat) }
        val picture = bitmap(flat)
        val jpeg = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 93, it) }.toByteArray()
        picture.recycle()
        usedWidth = flat.wide
        Photo.pdf(jpeg, flat.wide, flat.tall, to)
    }

    companion object {
        private const val MOST = 12_000_000.0

        fun read(from: ContentResolver, uri: Uri, name: String): PhotoShown {
            fun open() = from.openInputStream(uri) ?: throw CannotEdit("That photo couldn't be opened.")
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, size) }
            if (size.outWidth <= 0) throw CannotEdit("That isn't a photo Daedalus can open.")
            var step = 1
            while (size.outWidth.toDouble() / step * size.outHeight / step > MOST * 2.2) step *= 2
            val how = BitmapFactory.Options().apply { inSampleSize = step; inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB) }
            var picture = open().use { BitmapFactory.decodeStream(it, null, how) } ?: throw CannotEdit("That isn't a photo Daedalus can open.")
            val way = runCatching { open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
            val shrink = sqrt(MOST / (picture.width.toDouble() * picture.height)).coerceAtMost(1.0).toFloat()
            val fix = Matrix().apply {
                postScale(shrink, shrink)
                // Phones save photos sideways with a note saying which way is up.
                when (way) {
                    2 -> postScale(-1f, 1f)
                    3 -> postRotate(180f)
                    4 -> postScale(1f, -1f)
                    5 -> { postRotate(90f); postScale(-1f, 1f) }
                    6 -> postRotate(90f)
                    7 -> { postRotate(-90f); postScale(-1f, 1f) }
                    8 -> postRotate(-90f)
                }
            }
            if (!fix.isIdentity) picture = Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, fix, true).also { if (it !== picture) picture.recycle() }
            // Anything see-through sits on white, as it would on a page.
            val dots = IntArray(picture.width * picture.height)
            picture.getPixels(dots, 0, picture.width, 0, 0, picture.width, picture.height)
            if (picture.hasAlpha()) for (i in dots.indices) {
                val a = dots[i] ushr 24
                if (a < 255) dots[i] = intArrayOf(16, 8, 0).fold(0) { all, s -> all or (((dots[i] shr s and 255) * a + 255 * (255 - a)) / 255 shl s) }
            }
            val snap = Snap(picture.width, picture.height, dots)
            picture.recycle()
            if (snap.wide < 40 || snap.tall < 40) throw CannotEdit("That photo is too small to use.")
            val found = Photo.find(snap)
            return PhotoShown(name, snap, view(snap), found ?: Corners.whole, found, found != null)
        }

        private fun view(snap: Snap) = bitmap(Photo.shrink(snap, 1600)).asImageBitmap()

        private fun bitmap(snap: Snap): Bitmap {
            val out = Bitmap.createBitmap(snap.wide, snap.tall, Bitmap.Config.ARGB_8888)
            val row = IntArray(snap.wide)
            for (y in 0 until snap.tall) {
                for (x in 0 until snap.wide) row[x] = snap.dots[y * snap.wide + x] or (255 shl 24)
                out.setPixels(row, 0, snap.wide, 0, y, snap.wide, 1)
            }
            return out
        }
    }
}
