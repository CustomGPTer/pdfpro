package uk.jj.pdfpro

import org.junit.Test
import uk.jj.pdfpro.pdf.Packages
import java.io.File

/** Writes sample files for checking with outside tools (see the build notes). */
class PackagesTest {
    private fun jpeg(@Suppress("UNUSED_PARAMETER") w: Int, @Suppress("UNUSED_PARAMETER") h: Int): ByteArray = checkNotNull(javaClass.classLoader).getResourceAsStream("page.jpg").use { it.readBytes() }

    @Test fun writesSamples() {
        val dir = File(System.getProperty("java.io.tmpdir"), "pdfpro-samples").apply { mkdirs() }
        Packages.writePptx(File(dir, "sample.pptx"), listOf(Packages.Slide(jpeg(842, 595), 842, 595), Packages.Slide(jpeg(595, 842), 595, 842)))
        val chapters = listOf(Packages.Chapter("Page 1", listOf("# Introduction", "Hello & welcome <to> the \"book\".", "Second paragraph.")), Packages.Chapter("Page 2", listOf("More text here.")))
        Packages.writeEpub(File(dir, "sample.epub"), "Sample & Book", chapters)
        Packages.writeHtml(File(dir, "sample.html"), "Sample", chapters)
    }
}
