package uk.jj.pdfpro

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import uk.jj.pdfpro.forms.Autofill
import uk.jj.pdfpro.pdf.Editor
import uk.jj.pdfpro.pdf.PdfDoc
import java.io.File

/** Runs the paragraph edit, add-fields and save steps in different orders and reports what the page holds. */
@RunWith(AndroidJUnit4::class)
class EditSequenceTest {
    private val report = StringBuilder()
    private fun log(s: String) { Log.i("EditSeq", s); report.append(s).append('\n') }

    private fun copy(name: String): File {
        val f = File(App.instance.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open("sample.pdf").use { i -> f.outputStream().use { i.copyTo(it) } }
        return f
    }

    private fun contents(d: PdfDoc, page: Int): String = runCatching {
        val c = d.pdfPage(page)!!.`object`.get("Contents")
        if (c.isArray) (0 until c.size()).joinToString(",", "[", "]") { k -> val it = c.get(k); "${if (it.isIndirect) "ref" + it.asIndirect() else "direct"}:${if (it.isStream) "stream" else if (it.isNull) "null" else "other"}" }
        else "${if (c.isIndirect) "ref" + c.asIndirect() else "direct"}:${if (c.isStream) "stream" else "other"}"
    }.getOrElse { "error ${it.message}" }

    private fun render(d: PdfDoc, page: Int): String = runCatching { d.thumbnail(page, 120).recycle(); "ok" }.getOrElse { "FAILED ${it.message}" }

    private fun edit(d: PdfDoc) {
        val blocks = d.text(0).blocks
        val b = blocks.first { bl -> bl.lines?.any { l -> buildString { l.chars.forEach { appendCodePoint(it.c) } }.contains("line 5") } == true }
        val para = Editor.paragraphAt(d, 0, (b.bbox.x0 + b.bbox.x1) / 2, (b.bbox.y0 + b.bbox.y1) / 2)!!
        val ok = Editor.replaceParagraph(d, para, "EXTRA WORDS ADDED TO TEST THE REFLOW " + para.text, "sans", para.bold, para.size, para.color, para.align)
        log("  edit ok=$ok note=${Editor.lastNote}")
        d.invalidate()
    }

    private fun fields(d: PdfDoc) {
        val list = (0 until d.pageCount).flatMap { Autofill.findBlanks(d, it) }
        val n = Autofill.addFields(d, list)
        log("  fields found=${list.size} added=$n")
        d.invalidate()
    }

    private fun run(name: String, steps: String) {
        log("== $name")
        val f = copy("$name.pdf")
        val d = PdfDoc.open(f.path)
        try {
            log("  start contents=${contents(d, 0)}")
            for (c in steps) {
                when (c) {
                    'e' -> edit(d); 'f' -> fields(d); 'u' -> { d.undo(); log("  undo") }
                    'r' -> { val j = File(App.instance.cacheDir, "$name.draft.pdf"); log("  draft: " + (runCatching { uk.jj.pdfpro.pdf.EditRecovery.record(d, j) }.exceptionOrNull()?.let { "FAILED " + it.message } ?: "ok")) }
                    's' -> log("  save in place: " + (runCatching { d.save() }.exceptionOrNull()?.let { "FAILED " + it.message } ?: "ok"))
                    'x' -> { val j = File(App.instance.cacheDir, "$name.draft.pdf"); log("  recover: " + (runCatching { d.recoverEdits(j) }.exceptionOrNull()?.let { "FAILED " + it.message } ?: "ok")) }
                }
                log("  after $c contents=${contents(d, 0)} render=${render(d, 0)}")
            }
            val out = File(App.instance.cacheDir, "$name-out.pdf")
            val r = runCatching { d.saveAs(out.path) }
            log("  save: ${r.exceptionOrNull()?.let { "FAILED " + it.message } ?: "ok"}")
        } catch (e: Throwable) { log("  threw ${e.javaClass.simpleName}: ${e.message}") } finally { d.close() }
    }

    @Test fun sequences() {
        run("edit", "e")
        run("editfields", "ef")
        run("draft", "erfr")
        run("draftsave", "erfrs")
        run("inplace", "efs")
        run("saveedit", "esfs")
        run("recover", "erxfs")
        run("undoafterdraft", "erfru")
        File(App.instance.getExternalFilesDir(null), "editseq.txt").writeText(report.toString())
        File("/sdcard/Download/editseq.txt").runCatching { writeText(report.toString()) }
    }
}
