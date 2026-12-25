package io.github.itzaeksia.daedalus.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdfwriter.COSWriter
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.util.UUID

class NeedsPassword : Exception()

/** An open PDF. Changes go to a new file, so the one it was opened from is never written to. */
class PdfFile private constructor(private val document: PDDocument, private val password: String, private val lookalikes: Lookalikes) : Closeable {
    val pages: Int get() = document.numberOfPages
    val encrypted: Boolean get() = document.isEncrypted

    /** Editing breaks a digital signature, so the person is warned first. */
    val signed: Boolean get() = runCatching { document.signatureDictionaries.isNotEmpty() }.getOrDefault(false)

    /** Some locked files can be read by anyone but only changed by their owner. That's respected. */
    val changesAllowed: Boolean get() = document.currentAccessPermission.let { it.isOwnerPermission || it.canModify() }

    fun text(page: Int) = PageText(document.getPage(page))

    /** [family] swaps the font of whatever is changed for one chosen by name. */
    fun editor(text: PageText, family: String? = null): TextEditor { checkAllowed(); return TextEditor(document, text, lookalikes, family) }
    fun hider(text: PageText): Hider { checkAllowed(); return Hider(document, text, lookalikes) }

    fun adder(text: PageText): TextAdder { checkAllowed(); return TextAdder(document, text, lookalikes) }

    private fun checkAllowed() { if (!changesAllowed) throw CannotEdit(LOCKED) }

    fun save(to: File) {
        if (document.isEncrypted) {
            val permission = document.currentAccessPermission
            // Opened without the owner's password: keep their limits by leaving that password unknown.
            val owner = if (permission.isOwnerPermission) password else UUID.randomUUID().toString()
            document.protect(StandardProtectionPolicy(owner, password, permission).apply { encryptionKeyLength = 256; isPreferAES = true })
        }
        write(to)
    }

    /** For Android's own viewer, which can't open locked files on most phones. */
    fun saveUnlocked(to: File) {
        document.isAllSecurityToBeRemoved = true
        write(to)
    }

    /** Writes the older kind of index, since PdfBox leaves a gap in the newer kind that some checkers complain about. */
    private fun write(to: File) {
        val raw = document.document
        raw.setIsXRefStream(false)
        for (key in listOf("Type", "W", "Index", "Filter", "DecodeParms", "Length", "XRefStm")) raw.trailer.removeItem(COSName.getPDFName(key))
        to.outputStream().buffered().use { out -> NameKeeper(out).use { it.write(document) } }
    }

    override fun close() = document.close()

    companion object {
        const val LOCKED = "Whoever made this PDF locked it against changes."

        fun open(file: File, lookalikes: Lookalikes, password: String = ""): PdfFile = try {
            PdfFile(PDDocument.load(file, password, MemoryUsageSetting.setupMixed(48L * 1024 * 1024)), password, lookalikes)
        } catch (e: InvalidPasswordException) {
            throw NeedsPassword()
        }
    }
}

/**
 * Older Chinese, Japanese and Korean files name their fonts in bytes that aren't Unicode. PdfBox reads those as
 * Windows letters but writes them back as Unicode, which loses the font. This writes back the bytes that were there.
 */
private class NameKeeper(out: OutputStream) : COSWriter(out) {
    override fun visitFromName(name: COSName): Any? {
        val text = name.name
        if (text.all { it.code < 128 }) return super.visitFromName(name)
        if ('\uFFFD' in text) throw CannotEdit("This PDF has a font name that can't be saved safely, so it's been left alone.")
        val bytes = if (WINDOWS.newEncoder().canEncode(text)) text.toByteArray(WINDOWS) else text.toByteArray()
        val out = standardOutput
        out.write('/'.code)
        for (byte in bytes) {
            val c = byte.toInt() and 0xff
            if (c in 33..126 && c.toChar() !in "#/()<>[]{}%") out.write(c) else out.write("#%02X".format(c).toByteArray())
        }
        return null
    }

    private companion object { val WINDOWS = charset("windows-1252") }
}
