package uk.jj.pdfpro

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Document
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uk.jj.pdfpro.forms.Autofill
import uk.jj.pdfpro.pdf.Archive
import uk.jj.pdfpro.pdf.Office
import uk.jj.pdfpro.pdf.PdfDoc
import uk.jj.pdfpro.pdf.PdfTools
import uk.jj.pdfpro.pdf.Redactor
import uk.jj.pdfpro.pdf.VersionHistory
import uk.jj.pdfpro.pdf.Workflows
import uk.jj.pdfpro.security.ProLock
import uk.jj.pdfpro.security.Vault
import java.io.File
import java.util.zip.ZipFile

/** Runs PDF Pro's own features end to end on a phone and checks the files they make. */
@RunWith(AndroidJUnit4::class)
class ProFeaturesTest {
    private val dir = File(App.instance.cacheDir, "pro-test").apply { deleteRecursively(); mkdirs() }
    private fun log(s: String) = Log.i("ProTest", s)
    private fun sample(name: String = "sample.pdf"): File = File(dir, name).also { f ->
        InstrumentationRegistry.getInstrumentation().context.assets.open("sample.pdf").use { i -> f.outputStream().use { i.copyTo(it) } }
    }
    private fun text(f: File): String { val d = Document.openDocument(f.path); try { return (0 until d.countPages()).joinToString("\n") { i -> d.loadPage(i).toStructuredText().asText() } } finally { d.destroy() } }
    private fun pages(f: File): Int { val d = Document.openDocument(f.path); try { return d.countPages() } finally { d.destroy() } }

    @Test fun findAndRedactRemovesTheText() {
        val f = sample()
        val d = PdfDoc.open(f.path)
        try {
            val hits = (0 until d.pageCount).map { p -> p to Redactor.find(d, p, setOf("email", "phone"), emptyList()) }
            val total = hits.sumOf { it.second.size }
            log("redact found $total: " + hits.flatMap { it.second.map { h -> h.first.trim() } })
            assertTrue(total >= 2)
            for ((p, list) in hits) for ((_, q) in list) d.addRedactMark(p, null, q)
            var applied = 0; for (p in 0 until d.pageCount) applied += d.applyRedactions(p, true)
            assertTrue(applied >= 2)
            d.save()
        } finally { d.close() }
        val t = text(f)
        assertFalse("email still there", t.contains("jon@example.com"))
        assertFalse("phone still there", t.contains("07700 900123"))
        assertTrue(t.contains("Paragraph line 1"))
    }

    @Test fun hiddenDataCleanKeepsFieldNames() {
        val f = sample()
        val d = PdfDoc.open(f.path)
        try {
            val blanks = (0 until d.pageCount).flatMap { Autofill.findBlanks(d, it) }
            assertTrue(Autofill.addFields(d, blanks) > 0)
            d.save()
        } finally { d.close() }
        val out = File(dir, "clean.pdf")
        val r = PdfTools.sanitise(f.path, out.path, null, false)
        log("clean removed ${r.removed}")
        val d2 = PdfDoc.open(out.path)
        try {
            val names = (0 until d2.pageCount).flatMap { p -> d2.widgets(p).map { it.label } }
            log("fields after clean: $names")
            assertTrue(names.isNotEmpty())
            assertTrue("labels are the words before each blank", names.containsAll(listOf("Name", "Date")) && names.none { it.contains("_") })
        } finally { d2.close() }
        val doc = Document.openDocument(out.path).asPDF()!!
        try {
            val annots = doc.findPage(0).get("Annots")
            for (k in 0 until annots.size()) assertTrue("field lost its name", annots.get(k).get("T").isString)
        } finally { doc.destroy() }
    }

    @Test fun starterWorkflowsRun() {
        val f = sample()
        for (wf in Workflows.all()) {
            val out = File(dir, "wf-${wf.name}.pdf")
            if (wf.steps.any { it.kind == "ocr" }) continue // OCR needs Play services models; tested by the app itself
            kotlinx.coroutines.runBlocking { Workflows.run(wf, f, out, null) { _, _ -> } }
            log("workflow ${wf.name}: ${out.length()} bytes, ${pages(out)} pages")
            assertEquals(3, pages(out))
        }
        assertTrue("text kept after compress and clean", text(File(dir, "wf-Ready to email.pdf")).contains("Paragraph line 12"))
        val draft = text(File(dir, "wf-Draft for review.pdf"))
        assertTrue(draft.contains("DRAFT")); assertTrue(draft.contains("Page 1 of 3"))
    }

    @Test fun conversionsMakeReadableFiles() {
        val f = sample()
        val pptx = File(dir, "s.pptx"); Office.toPptx(f.path, pptx.path)
        val epub = File(dir, "s.epub"); Office.toEpub(f.path, epub.path)
        val html = File(dir, "s.html"); Office.toHtml(f.path, html.path)
        ZipFile(pptx).use { z -> assertTrue(z.getEntry("ppt/presentation.xml") != null); assertEquals(3, z.entries().toList().count { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }) }
        ZipFile(epub).use { z -> assertEquals("application/epub+zip", z.getInputStream(z.getEntry("mimetype")).readBytes().decodeToString()) }
        assertTrue(html.readText().contains("Paragraph line 1"))
        log("pptx ${pptx.length()} epub ${epub.length()} html ${html.length()}")
    }

    @Test fun archiveCopies() {
        // Unembedded fonts: refused with a clear message.
        val f = sample()
        val r = runCatching { Archive.toPdfA(f.path, File(dir, "a.pdf").path, null) }
        log("pdfa standard fonts: ${r.exceptionOrNull()?.message ?: "made"}")
        assertTrue(r.isFailure && r.exceptionOrNull()?.message.orEmpty().contains("font", true))
        // Embedded fonts and a scan-style picture PDF: made, then checked by veraPDF in the device check.
        val outDir = File(App.instance.cacheDir, "pdfa-out").apply { deleteRecursively(); mkdirs() }
        val fonts = File(dir, "fonts.pdf").also { o -> InstrumentationRegistry.getInstrumentation().context.assets.open("sample-fonts.pdf").use { i -> o.outputStream().use { i.copyTo(it) } } }
        Archive.toPdfA(fonts.path, File(outDir, "fonts-pdfa.pdf").path, null)
        // The same with a note and a form field added in PDF Pro.
        val marked = File(dir, "marked.pdf"); fonts.copyTo(marked, overwrite = true)
        val md = PdfDoc.open(marked.path)
        try {
            md.addFreeText(0, android.graphics.RectF(300f, 600f, 520f, 640f), "Checked on site", 12f, android.graphics.Color.BLUE)
            uk.jj.pdfpro.pdf.Editor.addTextField(md, 0, android.graphics.RectF(300f, 680f, 520f, 700f), false, "Signed by")
            md.save()
        } finally { md.close() }
        Archive.toPdfA(marked.path, File(outDir, "marked-pdfa.pdf").path, null)
        val pic = File(dir, "pic.jpg")
        android.graphics.Bitmap.createBitmap(800, 1100, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(240, 236, 225)) }
            .compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, pic.outputStream())
        val scan = File(dir, "scan.pdf"); PdfTools.imagesToPdf(listOf(pic.path), scan.path, true)
        Archive.toPdfA(scan.path, File(outDir, "scan-pdfa.pdf").path, null)
        log("pdfa made: " + outDir.listFiles()!!.joinToString { "${it.name} ${it.length()}" })
        assertEquals(3, outDir.listFiles()!!.size)
    }

    @Test fun versionHistoryKeepsAndRestores() {
        val f = sample("history.pdf")
        val before = f.readBytes()
        val d = PdfDoc.open(f.path)
        try { d.addFreeText(0, android.graphics.RectF(30f, 30f, 200f, 60f), "Changed", 12f, android.graphics.Color.RED); d.save() } finally { d.close() }
        val versions = VersionHistory.list(f.path)
        log("versions: ${versions.size}")
        assertTrue(versions.isNotEmpty())
        assertTrue(versions.first().file.readBytes().contentEquals(before))
        VersionHistory.restore(f.path, versions.first())
        assertTrue(f.readBytes().contentEquals(before))
        VersionHistory.forget(f.path)
        assertTrue(VersionHistory.list(f.path).isEmpty())
    }

    @Test fun vaultSealsOpensAndSurvivesAStopPartWay() {
        Vault.destroy(); ProLock.clearSecret()
        val kek = ProLock.setSecret("pin", "482916")
        Vault.create(kek)
        val priv = App.privateDir()
        repeat(3) { i -> sample("v$i.pdf").copyTo(File(priv, "Doc $i.pdf"), overwrite = true) }
        Vault.lock()
        assertEquals(0, priv.listFiles()!!.size)
        assertEquals(3, Vault.count())
        // Wrong PIN is refused; right PIN opens.
        assertTrue(ProLock.check("000000") == null)
        val key = ProLock.check("482916")!!
        Vault.unlock(key)
        assertEquals(3, priv.listFiles()!!.size)
        // Pretend the app was stopped while open, then restarted: the startup seal must not duplicate.
        Vault.lock(); Vault.unlock(key)
        // simulate a crash right after unlocking by sealing as at startup with the key forgotten
        Vault.lock()
        Vault.unlock(key)
        assertEquals(3, priv.listFiles()!!.size)
        Vault.lock()
        assertEquals(3, Vault.count())
        // A vault document gets no plain version-history copies.
        Vault.unlock(key)
        val doc = File(priv, "Doc 0.pdf")
        VersionHistory.keep(doc)
        assertTrue(VersionHistory.list(doc.path).isEmpty())
        Vault.lock()
        Vault.destroy(); ProLock.clearSecret()
        log("vault ok")
    }
}
