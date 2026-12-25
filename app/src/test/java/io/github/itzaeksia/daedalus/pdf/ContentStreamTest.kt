package io.github.itzaeksia.daedalus.pdf

import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ContentStreamTest {
    private fun read(text: String) = ContentStream(text.toByteArray(Charsets.ISO_8859_1)).read()

    @Test
    fun `each instruction knows its own bytes`() {
        val page = "q 1 0 0 1 5 5 cm\nBT /F1 12 Tf (Hello) Tj ET Q"
        assertEquals(
            listOf("q", "1 0 0 1 5 5 cm", "BT", "/F1 12 Tf", "(Hello) Tj", "ET", "Q"),
            read(page).map { page.substring(it.start, it.end) },
        )
    }

    @Test
    fun `strings with escapes, brackets and hex`() {
        val shown = read("(a\\)b(c)\\101\\n) Tj <48 656C6> Tj").map { (it.args[0] as Text).bytes }
        assertContentEquals("a)b(c)A\n".toByteArray(), shown[0])
        assertContentEquals(byteArrayOf(0x48, 0x65, 0x6C, 0x60), shown[1])
    }

    @Test
    fun `a picture inside the page is stepped over`() {
        val ops = read("BI /W 2 /H 2 ID \u0001EI(\u0002) Tj\u0003\nEI Q\nBT ET")
        assertEquals(listOf("BI", "Q", "BT", "ET"), ops.map { it.name })
    }

    @Test
    fun `damaged pages don't stop it`() {
        assertEquals(listOf("Tj"), read(") ] >> } (still here) Tj").map { it.name })
        read("(never closed")
        read("[1 2 <41")
        read("BI /W 1 ID nothing after")
        assertEquals(-5.0, read("--5 Tc")[0].number(0))
    }
}
