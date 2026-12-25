package io.github.itzaeksia.daedalus

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.github.itzaeksia.daedalus.pdf.Lookalikes
import java.io.File

private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
val phone get() = instrumentation.targetContext

fun phoneFonts(): Lookalikes {
    PDFBoxResourceLoader.init(phone)
    return Lookalikes { phone.assets.open("fonts/$it") }
}

/** Puts a test PDF where the app can read it. */
fun sample(name: String): File = File(phone.cacheDir, "samples/$name.pdf").also { to ->
    to.parentFile!!.mkdirs()
    instrumentation.context.assets.open("$name.pdf").use { from -> to.outputStream().use(from::copyTo) }
}

/** Saved with the results, so screens can be checked without installing anything. */
fun keepPicture(name: String, picture: Bitmap) {
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
    File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

fun keepScreen(name: String) = instrumentation.uiAutomation.takeScreenshot()?.let { keepPicture(name, it) }

fun keepWords(name: String, words: String) {
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
    File(folder, "$name.txt").writeText(words)
}
