package io.github.itzaeksia.daedalus.pdf

import java.io.File
import java.io.IOException
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The sites are played by made-up answers, so these run without the internet. */
class FontShopTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val real = File("src/main/assets/fonts/Carlito-Regular.ttf").readBytes()
    private val asked = ArrayList<String>()
    private fun shop(answer: (String) -> ByteArray?) = FontShop(folder.root) { asked += it; answer(it) }

    @Test
    fun `font names turn into the names sites use`() {
        assertEquals("open-sans", FontShop.slugs("ABCDEF+OpenSans-SemiBold").first())
        assertEquals("ibm-plex-sans", FontShop.slugs("IBMPlexSans").first())
        assertContains(FontShop.slugs("Open Sans Bold"), "open-sans")
        assertEquals("pt-serif", FontShop.slugs("PTSerif-Regular").first())
    }

    @Test
    fun `tries each site in turn and keeps what it finds`() {
        val about = """{"id":"lato","family":"Lato","defSubset":"latin","variants":{"400":{"normal":{"latin":{"url":{"ttf":"https:\/\/cdn.jsdelivr.net\/fontsource\/fonts\/lato@latest\/latin-400-normal.ttf"}}}}}}"""
        val got = assertIs<Hunt.Got>(shop { if ("api.fontsource" in it) about.toByteArray() else if (it.endsWith("latin-400-normal.ttf")) real else null }.find("Lato"))
        assertEquals("Fontsource", got.site)
        val fonts = Lookalikes(folder.root) { File("src/main/assets/fonts/$it").inputStream() }
        assertEquals("Carlito", fonts.added.single().family)

        assertEquals("Google Fonts", assertIs<Hunt.Got>(shop { if (it == "https://raw.githubusercontent.com/google/fonts/main/ofl/opensans/OpenSans-Regular.ttf") real else null }.find("Open Sans")).site)
        assertTrue(asked.all { it.startsWith("https://") })
    }

    @Test
    fun `says why when there's nothing`() {
        asked.clear()
        assertContains(assertIs<Hunt.Nothing>(shop { real }.find("Calibri-Bold")).why, "Carlito")
        assertTrue(asked.isEmpty(), "no point asking for a font that isn't free")
        assertEquals(listOf("OpenSans-Bold"), listOf("ABCDEF+Helvetica", "Carlito-Bold", "OpenSans-Bold").filter(FontShop::worthAsking))
        assertContains(assertIs<Hunt.Nothing>(shop { null }.find("Nosuchfont")).why, "spelling")
        assertContains(assertIs<Hunt.Nothing>(shop { throw IOException() }.find("Lato")).why, "connection")
    }

    @Test
    fun `only real fonts are kept`() {
        assertFailsWith<CannotEdit> { shop { null }.keep("<html>Not found</html>".toByteArray()) }
        assertFailsWith<CannotEdit> { shop { null }.keep(real.copyOf(4000)) }
        assertEquals(0, folder.root.listFiles()!!.size)
    }

    @Test
    fun `an added font is used for the PDFs that ask for it, and can be removed`() {
        shop { null }.keep(real)
        val fonts = Lookalikes(folder.root) { File("src/main/assets/fonts/$it").inputStream() }
        assertContains(fonts.families, "Carlito")
        fonts.remove("Carlito")
        assertTrue(fonts.added.isEmpty())
    }
}
