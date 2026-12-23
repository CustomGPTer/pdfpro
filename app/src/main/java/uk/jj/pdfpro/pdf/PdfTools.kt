package uk.jj.pdfpro.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.DocumentWriter
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Rect
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * File-level tools. Each opens its own document handles, so they are safe to run on the MuBg thread
 * while another document is open in the reader. Every tool writes a new file and leaves the input untouched.
 */
object PdfTools {

    private const val FONT_KEY = "PdfProF1"

    /** Each font and each opacity gets its own resource name, so a second stamp never restyles the first. */
    private fun fontKey(fontObj: PDFObject) = "PdfProF" + fontObj.asIndirect()
    private fun gsKey(opacity: Float) = "PdfProGS" + (opacity.coerceIn(0f, 1f) * 1000).toInt()

    fun openPdf(path: String, password: String? = null, permission: Int = Document.PERMISSION_EDIT): PDFDocument {
        val d = Document.openDocument(path)
        if (d.needsPassword() && (password == null || !d.authenticatePassword(password))) { d.destroy(); throw NeedsPassword() }
        if (!d.hasPermission(permission)) { d.destroy(); error("The document owner restricted this action") }
        val pdf = d.asPDF() ?: run { d.destroy(); throw IllegalArgumentException("Not a PDF file") }
        try { PdfIntegrity.settle(pdf) } catch (error: Throwable) { pdf.destroy(); throw error }
        return pdf
    }

    /** Every tool saves through here: it refuses a late repair and checks the written file before it is kept. */
    private fun PDFDocument.saveChecked(out: String, options: String = SAVE, password: String? = null) =
        PdfIntegrity.save(this, out, options, password)

    private const val SAVE = "garbage=2,compress"

    fun blank(out: File, width: Float, height: Float, pageCount: Int) {
        require(pageCount in 1..500 && width > 0 && height > 0)
        val document = PDFDocument()
        val temporary = File.createTempFile("new-document-", ".part", out.parentFile)
        try {
            repeat(pageCount) {
                val page = document.addPage(Rect(0f, 0f, width, height), 0, document.newDictionary(), "")
                document.insertPage(-1, page)
            }
            document.saveChecked(temporary.absolutePath)
            java.nio.file.Files.move(temporary.toPath(), out.toPath())
        } finally {
            document.destroy()
            temporary.delete()
        }
    }

    // ---------- Pages ----------

    fun merge(inputs: List<String>, out: String, progress: (Int, Int) -> Unit = { _, _ -> }, passwords: Map<String, String> = emptyMap()) {
        val dst = PDFDocument()
        try {
            inputs.forEachIndexed { n, p ->
                progress(n, inputs.size)
                val src = openPdf(p, passwords[p], Document.PERMISSION_ASSEMBLE)
                try { uk.jj.pdfpro.ui.ToolJobs.checkpoint(); PageCopy.copy(src, (0 until src.countPages()).toList(), dst) } finally { src.destroy() }
            }
            dst.saveChecked(out)
        } finally { dst.destroy() }
    }

    /** Copies the listed pages (0-based, in the order given) into a new file. */
    fun extract(input: String, pages: List<Int>, out: String, password: String? = null) {
        val src = openPdf(input, password, Document.PERMISSION_ASSEMBLE)
        val dst = PDFDocument()
        try {
            PageCopy.copy(src, pages.filter { it in 0 until src.countPages() }, dst)
            dst.saveChecked(out)
        } finally { dst.destroy(); src.destroy() }
    }

    /** Splits into files of [every] pages each. Returns the files written. */
    fun split(input: String, every: Int, outDir: File, baseName: String, password: String? = null): List<File> {
        val src = openPdf(input, password, Document.PERMISSION_ASSEMBLE)
        val out = ArrayList<File>()
        try {
            val n = src.countPages()
            var start = 0
            var part = 1
            while (start < n) {
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                val end = min(n, start + max(1, every))
                val dst = PDFDocument()
                try {
                    uk.jj.pdfpro.ui.ToolJobs.checkpoint(); PageCopy.copy(src, (start until end).toList(), dst)
                    val f = uk.jj.pdfpro.data.Library.uniqueFile(outDir, "$baseName - part $part.pdf")
                    dst.saveChecked(f.absolutePath); out.add(f)
                } finally { dst.destroy() }
                start = end; part++
            }
        } finally { src.destroy() }
        return out
    }

    /**
     * Rebuilds a file from a page plan: [order] lists source page numbers in their new order (pages left
     * out are deleted); [rotate] maps a source page number to extra clockwise degrees.
     */
    fun rearrange(input: String, order: List<Int>, rotate: Map<Int, Int>, out: String) {
        val src = openPdf(input)
        try {
            for ((page, deg) in rotate) {
                if (page !in 0 until src.countPages() || deg % 360 == 0) continue
                val obj = src.findPage(page)
                val cur = runCatching { obj.getInheritable("Rotate").asInteger() }.getOrDefault(0)
                obj.put("Rotate", ((cur + deg) % 360 + 360) % 360)
            }
            src.rearrangePages(order.filter { it in 0 until src.countPages() }.toIntArray())
            src.saveChecked(out)
        } finally { src.destroy() }
    }

    /** Inserts all pages of [other] (or one blank page when [other] is null) before page [at]. */
    fun insert(input: String, at: Int, other: String?, out: String) {
        val src = openPdf(input)
        try {
            if (other == null) {
                val b = (src.loadPage(min(at, src.countPages() - 1).coerceAtLeast(0))).bounds
                val pg = src.addPage(Rect(0f, 0f, b.x1 - b.x0, b.y1 - b.y0), 0, src.newDictionary(), "")
                src.insertPage(at, pg)
            } else {
                val o = openPdf(other)
                try { PageCopy.copy(o, (0 until o.countPages()).toList(), src, at) } finally { o.destroy() }
            }
            src.saveChecked(out)
        } finally { src.destroy() }
    }

    /** Trims each listed page by the given margins (points, measured on the upright page). */
    fun crop(input: String, pages: List<Int>, left: Float, top: Float, right: Float, bottom: Float, out: String) {
        val src = openPdf(input)
        try {
            for (i in pages) {
                val pg = src.loadPage(i) as? PDFPage ?: continue
                val b = pg.bounds
                val r = Rect(b.x0 + left, b.y0 + top, b.x1 - right, b.y1 - bottom)
                // Passed as the upright box: the engine applies the page's own transform.
                if (r.x1 - r.x0 > 20 && r.y1 - r.y0 > 20) pg.setCropBox(r)
                pg.destroy()
            }
            src.saveChecked(out)
        } finally { src.destroy() }
    }

    private fun Rect.normalised() = Rect(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))

    // ---------- Stamping text onto pages ----------

    private fun pdfString(s: String): String {
        val sb = StringBuilder("(")
        for (ch in s) {
            val c = if (ch.code in 32..255) ch.code else '?'.code
            when {
                ch == '(' || ch == ')' || ch == '\\' -> sb.append('\\').append(ch)
                c > 126 -> sb.append('\\').append(String.format(Locale.ROOT, "%03o", c))
                else -> sb.append(c.toChar())
            }
        }
        return sb.append(')').toString()
    }

    fun textWidth(font: Font, s: String, size: Float): Float {
        var w = 0f
        for (ch in s) w += font.advanceGlyph(font.encodeCharacter(if (ch.code in 32..255) ch.code else '?'.code))
        return w * size
    }

    private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v)

    /**
     * Returns a resource dictionary that belongs to [page] alone. Many PDFs share one resource dictionary between
     * pages, or inherit it from the page tree; writing into that would add every page's entries to every page.
     */
    private fun resources(doc: PDFDocument, page: PDFObject): PDFObject {
        val own = page.get("Resources")
        val res = when {
            own == null || own.isNull -> page.getInheritable("Resources").let { if (it == null || it.isNull) doc.newDictionary() else copyDict(doc, it) }
            own.isIndirect -> copyDict(doc, own)
            else -> return own
        }
        page.put("Resources", res)
        return res
    }

    /** Same as [resources] for a sub-dictionary such as Font or XObject: a shared one is copied first. */
    private fun subDict(doc: PDFDocument, parent: PDFObject, key: String): PDFObject {
        val d = parent.get(key)
        val own = when {
            d == null || d.isNull -> doc.newDictionary()
            d.isIndirect -> copyDict(doc, d)
            else -> return d
        }
        parent.put(key, own)
        return own
    }

    private fun copyDict(doc: PDFDocument, source: PDFObject): PDFObject {
        val from = source.resolve()
        val copy = doc.newDictionary()
        if (from.isDictionary) for (key in from) copy.put(key, from.get(key))
        return copy
    }

    /** Appends drawing commands written in upright top-left page coordinates (points, y down). */
    private fun appendContent(doc: PDFDocument, pageNo: Int, body: String) {
        val pg = doc.loadPage(pageNo) as PDFPage
        val inv = Matrix.Inverted(pg.transform)
        val obj = doc.findPage(pageNo)
        val cm = "${f(inv.a)} ${f(inv.b)} ${f(inv.c)} ${f(inv.d)} ${f(inv.e)} ${f(inv.f)} cm\n"
        val old = obj.get("Contents")
        val arr = doc.newArray()
        arr.append(doc.addStream("q\n"))
        if (old != null && !old.isNull) { if (old.isArray) for (k in 0 until old.size()) arr.append(old.get(k)) else arr.append(old) }
        arr.append(doc.addStream("\nQ\nq\n$cm$body\nQ\n"))
        obj.put("Contents", arr)
        pg.destroy()
    }

    private fun ensureFont(doc: PDFDocument, pageNo: Int, fontObj: PDFObject, opacity: Float): String {
        val res = resources(doc, doc.findPage(pageNo))
        val key = fontKey(fontObj)
        subDict(doc, res, "Font").put(key, fontObj)
        if (opacity < 1f) {
            val gs = doc.newDictionary(); gs.put("ca", opacity); gs.put("CA", opacity)
            subDict(doc, res, "ExtGState").put(gsKey(opacity), gs)
        }
        return key
    }

    private fun textCmd(text: String, size: Float, x: Float, y: Float, rgb: FloatArray, angleDeg: Float = 0f, opacity: Float = 1f, invisible: Boolean = false, hScale: Float = 100f, font: String = FONT_KEY): String {
        val a = Math.toRadians(angleDeg.toDouble())
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return buildString {
            if (opacity < 1f) append("/${gsKey(opacity)} gs\n")
            append("BT\n/$font ${f(size)} Tf\n")
            if (invisible) append("3 Tr\n")
            if (hScale != 100f) append("${f(hScale)} Tz\n")
            append("${f(rgb[0])} ${f(rgb[1])} ${f(rgb[2])} rg\n")
            append("${f(c)} ${f(-s)} ${f(-s)} ${f(-c)} ${f(x)} ${f(y)} Tm\n")
            append(pdfString(text)).append(" Tj\nET\n")
        }
    }

    /** position: 0 = bottom centre, 1 = bottom right, 2 = bottom left, 3 = top centre, 4 = top right, 5 = top left. */
    fun pageNumbers(input: String, out: String, position: Int, start: Int, format: String, size: Float, skipFirst: Boolean, password: String? = null) {
        val doc = openPdf(input, password)
        val font = Font("Helvetica")
        try {
            val fo = doc.addSimpleFont(font, 0)
            val n = doc.countPages()
            for (i in 0 until n) {
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                if (skipFirst && i == 0) continue
                val counted = n - if (skipFirst) 1 else 0
                // {total} is the last number shown, so it follows the chosen start; {count} is how many pages are numbered.
                val label = format.replace("{n}", (start + i - if (skipFirst) 1 else 0).toString()).replace("{total}", (start + counted - 1).toString()).replace("{count}", counted.toString())
                stampEdge(doc, i, fo, font, label, size, position, floatArrayOf(0.2f, 0.2f, 0.2f))
            }
            doc.saveChecked(out)
        } finally { font.destroy(); doc.destroy() }
    }

    private fun stampEdge(doc: PDFDocument, pageNo: Int, fo: PDFObject, font: Font, text: String, size: Float, position: Int, rgb: FloatArray) {
        if (text.isBlank()) return
        val pg = doc.loadPage(pageNo); val b = pg.bounds; pg.destroy()
        val w = textWidth(font, text, size)
        val margin = 28f
        val x = when (position % 3) { 0 -> (b.x0 + b.x1 - w) / 2f; 1 -> b.x1 - margin - w; else -> b.x0 + margin }
        val y = if (position < 3) b.y1 - margin + size * 0.3f else b.y0 + margin
        if (text.any { it.code > 126 }) {
            textOverlay(doc, pageNo) { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = android.graphics.Color.rgb(rgb[0], rgb[1], rgb[2]) }
                val width = paint.measureText(text)
                val left = when (position % 3) { 0 -> (b.x0 + b.x1 - width) / 2; 1 -> b.x1 - margin - width; else -> b.x0 + margin }
                canvas.drawText(text, left, y, paint)
            }
        } else {
            val key = ensureFont(doc, pageNo, fo, 1f)
            appendContent(doc, pageNo, textCmd(text, size, x, y, rgb, font = key))
        }
    }

    fun headerFooter(input: String, out: String, header: String, footer: String, size: Float, password: String? = null) {
        val doc = openPdf(input, password)
        val font = Font("Helvetica")
        try {
            val fo = doc.addSimpleFont(font, 0)
            val n = doc.countPages()
            for (i in 0 until n) {
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                fun fill(s: String) = s.replace("{n}", (i + 1).toString()).replace("{total}", n.toString())
                stampEdge(doc, i, fo, font, fill(header), size, 3, floatArrayOf(0.25f, 0.25f, 0.25f))
                stampEdge(doc, i, fo, font, fill(footer), size, 0, floatArrayOf(0.25f, 0.25f, 0.25f))
            }
            doc.saveChecked(out)
        } finally { font.destroy(); doc.destroy() }
    }

    fun watermark(input: String, out: String, text: String, size: Float, opacity: Float, angle: Float, color: Int, password: String? = null) {
        val doc = openPdf(input, password)
        val font = Font("Helvetica-Bold")
        try {
            val fo = doc.addSimpleFont(font, 0)
            val w = textWidth(font, text, size)
            val a = Math.toRadians(angle.toDouble())
            for (i in 0 until doc.countPages()) {
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                val pg = doc.loadPage(i); val b = pg.bounds; pg.destroy()
                val cx = (b.x0 + b.x1) / 2f; val cy = (b.y0 + b.y1) / 2f
                val x = cx - (cos(a) * w / 2).toFloat() - (sin(a) * size * 0.35).toFloat()
                val y = cy + (sin(a) * w / 2).toFloat() + (cos(a) * size * 0.35).toFloat()
                if (text.any { it.code > 126 }) {
                    textOverlay(doc, i) { canvas ->
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = (255 * opacity).toInt(); textSize = size; textAlign = android.graphics.Paint.Align.CENTER }
                        canvas.rotate(-angle, cx, cy)
                        canvas.drawText(text, cx, cy + size * .35f, paint)
                    }
                    continue
                }
                val key = ensureFont(doc, i, fo, opacity)
                appendContent(doc, i, textCmd(text, size, x, y, color.toRgb(), angle, opacity, font = key))
            }
            doc.saveChecked(out)
        } finally { font.destroy(); doc.destroy() }
    }

    class OcrLine(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)

    /** Android shapes and embeds system fonts, including fallback fonts for mixed scripts. */
    private fun textOverlay(doc: PDFDocument, pageNo: Int, invisible: Boolean = false, draw: (android.graphics.Canvas) -> Unit) {
        val source = doc.loadPage(pageNo)
        val bounds = try { source.bounds } finally { source.destroy() }
        val w = kotlin.math.ceil(bounds.x1 - bounds.x0).toInt().coerceAtLeast(1)
        val h = kotlin.math.ceil(bounds.y1 - bounds.y0).toInt().coerceAtLeast(1)
        val surface = android.graphics.pdf.PdfDocument()
        val bytes = ByteArrayOutputStream()
        try {
            val page = surface.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, 1).create())
            try { page.canvas.translate(-bounds.x0, -bounds.y0); draw(page.canvas) } finally { surface.finishPage(page) }
            surface.writeTo(bytes)
        } finally { surface.close() }
        val generated = Document.openDocument(bytes.toByteArray(), "pdf")
        val keep = ArrayList<PDFObject>()
        fun <T : PDFObject?> T.held(): T { if (this != null) keep.add(this); return this }
        try {
            val source = generated.asPDF() ?: error("The text layer could not be built")
            val page = source.findPage(0).held()
            val map = doc.newPDFGraftMap()
            val form = doc.newDictionary()
            form.put("Type", doc.newName("XObject")); form.put("Subtype", doc.newName("Form"))
            if (invisible) { val group = doc.newDictionary(); group.put("S", doc.newName("Transparency")); group.put("I", true); form.put("Group", group) }
            form.put("BBox", map.graftObject(page.getInheritable("MediaBox").held()))
            form.put("Resources", map.graftObject(page.getInheritable("Resources").held()))
            val contents = page.get("Contents").held()
            val buffer = com.artifex.mupdf.fitz.Buffer()
            try {
                if (contents.isArray) for (n in 0 until contents.size()) { buffer.writeBytes(contents.get(n).held().readStream()); buffer.writeBytes(byteArrayOf(10)) }
                else buffer.writeBytes(contents.readStream())
                val ref = doc.addStream(buffer, form)
                val key = "PdfProText" + ref.asIndirect()
                val resources = resources(doc, doc.findPage(pageNo))
                subDict(doc, resources, "XObject").put(key, ref)
                val state = if (invisible) {
                    val gs = doc.newDictionary(); gs.put("ca", 0f); gs.put("CA", 0f)
                    val stateName = key + "Hidden"
                    subDict(doc, resources, "ExtGState").put(stateName, gs)
                    "/$stateName gs "
                } else ""
                appendContent(doc, pageNo, "${state}1 0 0 -1 ${f(bounds.x0)} ${f(bounds.y0 + h)} cm /$key Do")
            } finally { buffer.destroy(); map.destroy() }
        } finally {
            // Wrappers from the temporary document must go before it does, never later on the finalizer thread.
            for (obj in keep) if (obj !== PDFObject.Null) runCatching { obj.destroy() }
            generated.destroy()
        }
    }

    fun unicodeTextLayer(doc: PDFDocument, pageNo: Int, lines: List<OcrLine>) = textOverlay(doc, pageNo, invisible = true) { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        for (line in lines) {
            paint.textSize = max(4f, line.h * .8f)
            paint.textScaleX = 1f
            val width = paint.measureText(line.text)
            if (width > 0) {
                paint.textScaleX = (line.w / width).coerceIn(.2f, 5f)
                canvas.drawText(line.text, line.x, line.y + line.h * .82f, paint)
            }
        }
    }

    /** Draws replacement text straight onto the page (used by the basic text editor). */
    fun drawText(doc: PDFDocument, pageNo: Int, text: String, x: Float, baseline: Float, size: Float, color: Int, fontName: String) {
        if (text.any { it.code > 126 }) {
            textOverlay(doc, pageNo) { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color; textSize = size
                    typeface = android.graphics.Typeface.create(if (fontName.contains("Times")) "serif" else if (fontName.contains("Courier")) "monospace" else "sans-serif", if (fontName.contains("Bold")) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                }
                canvas.drawText(text, x, baseline, paint)
            }
            return
        }
        val font = Font(fontName)
        try {
            val fo = doc.addSimpleFont(font, 0)
            val res = resources(doc, doc.findPage(pageNo))
            val key = "PdfPro" + fontName.filter { it.isLetterOrDigit() }
            subDict(doc, res, "Font").put(key, fo)
            appendContent(doc, pageNo, textCmd(text, size, x, baseline, color.toRgb(), font = key))
        } finally { font.destroy() }
    }

    /** Width of [text] in points when drawn at [size] in one of the standard PDF fonts (or the closest Android font for other characters). */
    fun measure(text: String, size: Float, fontName: String): Float {
        if (text.any { it.code > 126 }) {
            val paint = android.graphics.Paint().apply {
                textSize = size
                typeface = android.graphics.Typeface.create(if (fontName.contains("Times")) "serif" else if (fontName.contains("Courier")) "monospace" else "sans-serif", if (fontName.contains("Bold")) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
            return paint.measureText(text)
        }
        val font = Font(fontName)
        try { return text.sumOf { font.advanceGlyph(font.encodeCharacter(it.code), false).toDouble() }.toFloat() * size }
        finally { font.destroy() }
    }

    /** Draws several lines of text in one go: the font is added once and every line goes in one content stream. */
    fun drawLines(doc: PDFDocument, pageNo: Int, lines: List<Triple<String, Float, Float>>, size: Float, color: Int, fontName: String) {
        if (lines.isEmpty()) return
        if (lines.any { (t, _, _) -> t.any { it.code > 126 } }) {
            textOverlay(doc, pageNo) { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color; textSize = size
                    typeface = android.graphics.Typeface.create(if (fontName.contains("Times")) "serif" else if (fontName.contains("Courier")) "monospace" else "sans-serif", if (fontName.contains("Bold")) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                }
                for ((t, x, y) in lines) canvas.drawText(t, x, y, paint)
            }
            return
        }
        val font = Font(fontName)
        try {
            val fo = doc.addSimpleFont(font, 0)
            val res = resources(doc, doc.findPage(pageNo))
            val key = "PdfPro" + fontName.filter { it.isLetterOrDigit() }
            subDict(doc, res, "Font").put(key, fo)
            appendContent(doc, pageNo, lines.joinToString("") { (t, x, y) -> textCmd(t, size, x, y, color.toRgb(), font = key) })
        } finally { font.destroy() }
    }

    // ---------- Security ----------

    fun protect(input: String, out: String, openPw: String, ownerPw: String, print: Boolean, copy: Boolean, edit: Boolean, annotate: Boolean, password: String? = null) {
        require(openPw.isNotEmpty() || ownerPw.isNotEmpty()) { "Enter a password" }
        require(listOf(openPw, ownerPw).all { it.toByteArray(Charsets.UTF_8).size <= 127 }) { "PDF passwords are limited to 127 UTF-8 bytes" }
        val restricted = !(print && copy && edit && annotate)
        // Restrictions only mean something with a separate owner password: the opening password must not unlock them.
        require(!restricted || (ownerPw.isNotEmpty() && ownerPw != openPw)) { "Restrictions need a separate password to change permissions, different from the password to open" }
        val owner = ownerPw.ifEmpty { java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString() }
        val policy = com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission().apply {
            setCanPrint(print)
            setCanPrintFaithful(print)
            setCanExtractContent(copy)
            setCanExtractForAccessibility(true)
            setCanModify(edit)
            setCanAssembleDocument(edit)
            setCanModifyAnnotations(annotate)
            setCanFillInForm(annotate)
        }
        val memory = com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(uk.jj.pdfpro.App.instance.cacheDir)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(File(input), password.orEmpty(), memory).use { pdf ->
            require(pdf.currentAccessPermission.isOwnerPermission) { "The owner password is required to change protection" }
            pdf.protect(com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy(owner, openPw, policy).apply {
                encryptionKeyLength = 256
                isPreferAES = true
            })
            pdf.save(out)
        }
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(File(out), openPw, memory).use { check(it.isEncrypted); if (restricted) check(!it.currentAccessPermission.isOwnerPermission) { "The opening password would also grant full rights" } }
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(File(out), owner, memory).use { check(it.currentAccessPermission.isOwnerPermission) }
    }

    fun unlock(input: String, password: String, out: String) {
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(File(input), password, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly().setTempDir(uk.jj.pdfpro.App.instance.cacheDir)).use { pdf ->
            require(pdf.currentAccessPermission.isOwnerPermission) { "Enter the owner password to remove protection" }
            pdf.isAllSecurityToBeRemoved = true
            pdf.save(out)
        }
    }

    fun flatten(input: String, out: String, password: String? = null) {
        val doc = openPdf(input, password)
        try { doc.bake(true, true); doc.saveChecked(out, "garbage=2,compress,encrypt=keep", password) } finally { doc.destroy() }
    }

    /** What [sanitise] removed, and anything still found in the saved copy, for the summary shown afterwards. */
    class Sanitised(val removed: List<String>, val retained: List<String> = emptyList())

    private val RISKY_ACTIONS = setOf("JavaScript", "Launch", "ImportData", "SubmitForm", "ResetForm", "Rendition", "GoToE", "GoToR")
    private fun risky(a: PDFObject?): Boolean = a != null && a.isDictionary && a.get("S").asName() in RISKY_ACTIONS

    /** Removes actions and associated files from a form field and its parents. */
    private fun cleanField(o: PDFObject, removed: MutableSet<String>, depth: Int = 0) {
        if (depth > 32 || !o.isDictionary) return
        if (o.get("AA").isDictionary) { o.delete("AA"); removed.add("Field and annotation actions") }
        if (risky(o.get("A"))) { o.delete("A"); removed.add("Scripts and actions in links and fields") }
        if (o.get("AF").let { it.isArray || it.isDictionary }) { o.delete("AF"); removed.add("Associated files") }
        val kids = o.get("Kids"); if (kids.isArray) for (k in 0 until kids.size()) cleanField(kids.get(k).resolve(), removed, depth + 1)
    }

    /** Looks through a saved copy for anything the cleaner is meant to have removed. */
    private fun leftovers(path: String, password: String?): List<String> {
        val doc = openPdf(path, password)
        val found = linkedSetOf<String>()
        try {
            val root = doc.trailer.get("Root")
            if (root.get("Names").let { it.isDictionary && (it.get("EmbeddedFiles").isDictionary || it.get("JavaScript").isDictionary) }) found.add("Attached files or scripts")
            if (root.get("AF").let { it.isArray || it.isDictionary }) found.add("Associated files")
            for (i in 0 until doc.countPages()) {
                val pg = doc.findPage(i)
                if (pg.get("AF").let { it.isArray || it.isDictionary }) found.add("Associated files")
                val annots = pg.get("Annots"); if (!annots.isArray) continue
                for (k in 0 until annots.size()) { val a = annots.get(k).resolve()
                    if (a.get("Subtype").asName() == "FileAttachment") found.add("File attachments on pages")
                    if (a.get("AA").isDictionary || risky(a.get("A"))) found.add("Actions in links and fields")
                    if (a.get("AF").let { it.isArray || it.isDictionary }) found.add("Associated files")
                }
            }
        } finally { doc.destroy() }
        return found.toList()
    }

    /**
     * Strips hidden data: document properties, XMP metadata, JavaScript, embedded files, page
     * thumbnails, the author on comments, and (optionally) all comments and form data. The saved
     * file is fully rewritten, so nothing removed survives in older revisions inside the file.
     */
    fun sanitise(input: String, out: String, password: String?, removeComments: Boolean): Sanitised {
        val doc = openPdf(input, password)
        val removed = linkedSetOf<String>()
        try {
            val trailer = doc.trailer
            val info = trailer.get("Info")
            if (info != null && info.isDictionary && info.size() > 0) { trailer.delete("Info"); removed.add("Document properties (title, author, software, dates)") }
            val root = trailer.get("Root")
            if (root.get("Metadata").isStream) { root.delete("Metadata"); removed.add("XMP metadata") }
            if (root.get("OpenAction").let { it.isDictionary && it.get("S").asName() == "JavaScript" }) { root.delete("OpenAction"); removed.add("JavaScript that runs on opening") }
            if (root.get("AA").isDictionary) { root.delete("AA"); removed.add("Document actions") }
            val names = root.get("Names")
            if (names.isDictionary) {
                if (names.get("JavaScript").isDictionary) { names.delete("JavaScript"); removed.add("JavaScript") }
                if (names.get("EmbeddedFiles").isDictionary) { names.delete("EmbeddedFiles"); removed.add("Attached files") }
            }
            if (root.get("PieceInfo").isDictionary) { root.delete("PieceInfo"); removed.add("Private application data") }
            if (root.get("AF").let { it.isArray || it.isDictionary }) { root.delete("AF"); removed.add("Associated files") }
            root.get("AcroForm").let { form -> if (form.isDictionary) { val fs = form.get("Fields"); if (fs.isArray) for (k in 0 until fs.size()) cleanField(fs.get(k).resolve(), removed) } }
            for (i in 0 until doc.countPages()) {
                val pg = doc.findPage(i)
                if (pg.get("AF").let { it.isArray || it.isDictionary }) { pg.delete("AF"); removed.add("Associated files") }
                if (pg.get("Thumb").isStream) { pg.delete("Thumb"); removed.add("Page thumbnails") }
                if (pg.get("PieceInfo").isDictionary) { pg.delete("PieceInfo"); removed.add("Private application data") }
                if (pg.get("AA").isDictionary) { pg.delete("AA"); removed.add("Page actions") }
                val annots = pg.get("Annots")
                if (annots.isArray) {
                    for (k in annots.size() - 1 downTo 0) {
                        val a = annots.get(k).resolve()
                        if (a.get("Subtype").asName() == "FileAttachment") { annots.delete(k); removed.add("File attachments on pages"); continue }
                        cleanField(a, removed)
                    }
                    if (removeComments) {
                        var kept = 0
                        for (k in annots.size() - 1 downTo 0) {
                            val a = annots.get(k)
                            // Form fields and ordinary navigation links stay; comments and markup go.
                            if (a.get("Subtype").asName() in setOf("Widget", "Link")) { kept++; continue }
                            annots.delete(k); removed.add("Comments and markup")
                        }
                        if (kept == 0) pg.delete("Annots")
                    } else for (k in 0 until annots.size()) {
                        val a = annots.get(k)
                        // On a form field T is the field's name, not a person's, so fields keep it.
                        if (a.get("Subtype").asName() != "Widget" && a.get("T").isString) { a.delete("T"); removed.add("Names on comments") }
                    }
                }
            }
            doc.saveChecked(out, "garbage=4,compress,clean,encrypt=keep", password)
        } finally { doc.destroy() }
        return Sanitised(removed.toList(), leftovers(out, password))
    }

    fun setMetadata(input: String, out: String, title: String, author: String, subject: String, keywords: String) {
        val doc = openPdf(input)
        try {
            doc.setMetaData(Document.META_INFO_TITLE, title); doc.setMetaData(Document.META_INFO_AUTHOR, author)
            doc.setMetaData(Document.META_INFO_SUBJECT, subject); doc.setMetaData(Document.META_INFO_KEYWORDS, keywords)
            doc.saveChecked(out)
        } finally { doc.destroy() }
    }

    fun metadata(input: String): Map<String, String> {
        val d = Document.openDocument(input)
        return try {
            if (d.needsPassword()) return mapOf("Encryption" to "Password protected")
            linkedMapOf(
                "Title" to d.getMetaData(Document.META_INFO_TITLE), "Author" to d.getMetaData(Document.META_INFO_AUTHOR),
                "Subject" to d.getMetaData(Document.META_INFO_SUBJECT), "Keywords" to d.getMetaData(Document.META_INFO_KEYWORDS),
                "Created with" to d.getMetaData(Document.META_INFO_CREATOR), "Producer" to d.getMetaData(Document.META_INFO_PRODUCER),
                "Format" to d.getMetaData(Document.META_FORMAT), "Encryption" to d.getMetaData(Document.META_ENCRYPTION),
                "Pages" to d.countPages().toString(),
            ).filterValues { !it.isNullOrBlank() }.mapValues { it.value ?: "" }
        } finally { d.destroy() }
    }

    // ---------- Compress ----------

    /** level 0 = light, 1 = balanced, 2 = smallest. Returns bytes saved (may be negative: caller keeps the original then). */
    fun compress(input: String, out: String, level: Int, progress: (Int, Int) -> Unit = { _, _ -> }, password: String? = null): Long {
        if (level == 3) {
            val doc = openPdf(input, password)
            try {
                doc.saveChecked(out, "garbage=4,compress,compress-fonts,compress-images")
            } finally { doc.destroy() }
            return File(input).length() - File(out).length()
        }
        val quality = intArrayOf(82, 68, 50)[level]
        val maxDim = intArrayOf(2400, 1600, 1100)[level]
        val doc = openPdf(input, password)
        try {
            val n = doc.countObjects()
            for (num in 1 until n) {
                if (num % 20 == 0) progress(num, n)
                runCatching {
                    val obj = doc.newIndirect(num, 0)
                    val dict = obj.resolve()
                    if (!obj.isStream || dict.get("Subtype")?.asName() != "Image") return@runCatching
                    if (dict.get("ImageMask")?.asBoolean() == true) return@runCatching
                    if (dict.get("SMask")?.let { !it.isNull } == true || dict.get("Mask")?.let { !it.isNull } == true) return@runCatching
                    val w = dict.get("Width").asInteger(); val h = dict.get("Height").asInteger()
                    val raw = obj.readRawStream()
                    if (raw.size < 20_000 || w < 64 || h < 64) return@runCatching
                    val img = doc.loadImage(obj)
                    val pix = img.toPixmap()
                    val png = try { pix.asPNG().asByteArray() } finally { pix.destroy(); img.destroy() }
                    val opts = BitmapFactory.Options()
                    var sample = 1
                    while (max(w, h) / sample > maxDim * 1.25f) sample *= 2
                    opts.inSampleSize = sample
                    val bmp = BitmapFactory.decodeByteArray(png, 0, png.size, opts) ?: return@runCatching
                    val scaled = if (max(bmp.width, bmp.height) > maxDim) {
                        val k = maxDim.toFloat() / max(bmp.width, bmp.height)
                        Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * k).toInt()), max(1, (bmp.height * k).toInt()), true)
                    } else bmp
                    val grey = dict.get("ColorSpace")?.let { it.isName && it.asName() == "DeviceGray" } == true
                    val bos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, bos)
                    val jpg = bos.toByteArray()
                    val nw = scaled.width; val nh = scaled.height
                    if (scaled !== bmp) scaled.recycle(); bmp.recycle()
                    if (jpg.size >= raw.size * 0.9 || grey) return@runCatching
                    val buf = Buffer(); buf.writeBytes(jpg)
                    obj.writeRawStream(buf)
                    dict.put("Filter", doc.newName("DCTDecode")); dict.delete("DecodeParms"); dict.delete("Decode")
                    dict.put("ColorSpace", doc.newName("DeviceRGB")); dict.put("BitsPerComponent", 8)
                    dict.put("Width", nw); dict.put("Height", nh)
                }
            }
            if (level > 0) runCatching { doc.subsetFonts() }
            doc.saveChecked(out, "garbage=4,compress,compress-fonts")
        } finally { doc.destroy() }
        return File(input).length() - File(out).length()
    }

    // ---------- Convert ----------

    fun toImages(input: String, outDir: File, baseName: String, dpi: Int, jpeg: Boolean, pages: List<Int>? = null, progress: (Int, Int) -> Unit = { _, _ -> }, password: String? = null): List<File> {
        val d = PdfDoc.open(input, password, trackRevision = false)
        val out = ArrayList<File>()
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            val list = pages ?: (0 until d.pageCount).toList()
            list.forEachIndexed { k, i ->
                progress(k, list.size)
                d.measureMore(i, 1)
                var scale = dpi / 72f
                val s = d.sizes[i]
                val limit = 4096f / max(s[0], s[1])
                if (scale > limit) scale = limit
                val bmp = d.render(i, scale, 0, 0, (s[0] * scale).toInt(), (s[1] * scale).toInt(), false)
                val f = File(outDir, "$baseName - page ${i + 1}." + if (jpeg) "jpg" else "png")
                FileOutputStream(f).use { bmp.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 90, it) }
                bmp.recycle(); out.add(f)
            }
        } finally { d.close() }
        return out
    }

    fun loadUpright(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim * 1.25f) sample *= 2
        var bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setScale(-1f, 1f); matrix.postRotate(-90f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setScale(-1f, 1f); matrix.postRotate(90f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (!matrix.isIdentity) {
            val transformed = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (transformed !== bmp) bmp.recycle()
            bmp = transformed
        }
        return bmp
    }

    /** fit: true = each page is A4 with the picture centred, false = page matches the picture. */
    fun imagesToPdf(images: List<String>, out: String, fit: Boolean, quality: Int = 85, paper: String = "A4", dpi: Int = 220, colour: String = "Colour", progress: (Int, Int) -> Unit = { _, _ -> }, fullPage: Boolean = false) {
        require(images.isNotEmpty()) { "Choose at least one readable image" }
        val doc = PDFDocument()
        try {
            images.forEachIndexed { n, path ->
                progress(n, images.size)
                val longest = when (paper) { "A3" -> 16.54f; "Letter" -> 11f; else -> 11.70f }
                val bmp = loadUpright(path, (longest * dpi).toInt().coerceIn(512, 4962)) ?: error("Could not read image ${n + 1}")
                try {
                    val adjusted = if (colour == "Colour") bmp else {
                        val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
                        val row = IntArray(out.width)
                        for (y in 0 until out.height) {
                            out.getPixels(row, 0, out.width, 0, y, out.width, 1)
                            for (x in row.indices) {
                                val c = row[x]
                                val grey = (android.graphics.Color.red(c) * 77 + android.graphics.Color.green(c) * 150 + android.graphics.Color.blue(c) * 29) shr 8
                                val v = if (colour == "Black and white") (if (grey >= 160) 255 else 0) else grey
                                row[x] = android.graphics.Color.argb(android.graphics.Color.alpha(c), v, v, v)
                            }
                            out.setPixels(row, 0, out.width, 0, y, out.width, 1)
                        }
                        out
                    }
                    try {
                        val bytes = ByteArrayOutputStream()
                        val lossless = quality == 100 || adjusted.hasAlpha()
                        check(adjusted.compress(if (lossless) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, bytes))
                        addImagePage(doc, bytes.toByteArray(), bmp.width, bmp.height, fit, paper, fullPage)
                    } finally { if (adjusted !== bmp) adjusted.recycle() }
                } finally { bmp.recycle() }
            }
            doc.saveChecked(out)
        } finally { doc.destroy() }
    }

    fun addImagePage(doc: PDFDocument, jpeg: ByteArray, w: Int, h: Int, fit: Boolean, paper: String = "A4", fullPage: Boolean = false) {
        val img = Image(jpeg)
        try {
            val ref = doc.addImage(img)
            val pw: Float; val ph: Float; val dw: Float; val dh: Float
            if (fit) {
                val land = w > h
                val (short, long) = when (paper) { "Letter" -> 612f to 792f; "A3" -> 842f to 1191f; else -> 595f to 842f }
                pw = if (land) long else short; ph = if (land) short else long
                val margin = if (fullPage) 0f else 36f
                val k = min((pw - margin) / w, (ph - margin) / h); dw = w * k; dh = h * k
            } else {
                val k = min(1f, 1440f / max(w, h)).let { if (max(w, h) * it < 400f) 400f / max(w, h) else it }
                pw = w * k; ph = h * k; dw = pw; dh = ph
            }
            val res = doc.newDictionary(); val xo = doc.newDictionary(); xo.put("Im0", ref); res.put("XObject", xo)
            val content = "q ${f(dw)} 0 0 ${f(dh)} ${f((pw - dw) / 2)} ${f((ph - dh) / 2)} cm /Im0 Do Q"
            doc.insertPage(-1, doc.addPage(Rect(0f, 0f, pw, ph), 0, res, content))
        } finally { img.destroy() }
    }

    /** Converts anything the engine can lay out (text, HTML, EPUB, XPS, images, basic Office files) into a PDF. */
    fun anyToPdf(input: String, out: String, password: String? = null) {
        val d = Document.openDocument(input)
        try {
            if (d.needsPassword() && (password == null || !d.authenticatePassword(password))) throw NeedsPassword()
            require(d.hasPermission(Document.PERMISSION_COPY)) { "This file restricts conversion" }
            if (d.isReflowable) d.layout(595f, 842f, 11f)
            val w = DocumentWriter(out, "pdf", "compress")
            try {
                for (i in 0 until d.countPages()) {
                    uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                    val p = d.loadPage(i)
                    val dev = w.beginPage(p.bounds)
                    p.run(dev, Matrix.Identity(), null)
                    w.endPage(); p.destroy()
                }
            } finally { w.close(); w.destroy() }
        } finally { d.destroy() }
    }

    fun toText(input: String, out: String, password: String? = null) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            val failed = ArrayList<Int>(); var any = false
            val pages = (0 until d.pageCount).map { i -> uk.jj.pdfpro.ui.ToolJobs.checkpoint(); runCatching { d.text(i).asText() }.getOrElse { failed.add(i + 1); "" }.also { if (it.isNotBlank()) any = true } }
            check(failed.isEmpty()) { "Text on page ${failed.joinToString()} couldn't be read, so nothing was saved" }
            check(any) { "No text was found. This looks like a scan: use Make searchable first" }
            File(out).bufferedWriter().use { w -> for (t in pages) { w.write(t); w.write("\n\u000C\n") } }
        } finally { d.close() }
    }
}
