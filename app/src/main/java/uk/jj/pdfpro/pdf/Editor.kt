package uk.jj.pdfpro.pdf

import android.graphics.Color
import android.graphics.RectF
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.DefaultColorSpaces
import com.artifex.mupdf.fitz.Device
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.Path
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.Shade
import com.artifex.mupdf.fitz.StrokeState
import com.artifex.mupdf.fitz.Text
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class TextLineInfo(val page: Int, val rect: RectF, val text: String, val size: Float, val color: Int, val baseline: Float, val bold: Boolean)
class ImageHit(val page: Int, val rect: RectF, val png: ByteArray?)

/** A paragraph found on a page: its lines' boxes, the text with line breaks joined, and how it was set. */
class ParagraphInfo(
    val page: Int, val rect: RectF, val lineRects: List<RectF>, val text: String, val size: Float, val color: Int,
    val firstBaseline: Float, val leading: Float, val bold: Boolean, val align: String,
)

/** Basic content editing: replace a line of text, lift or delete a picture, add form fields. Runs on the reader thread. */
object Editor {

    fun lineAt(d: PdfDoc, page: Int, x: Float, y: Float): TextLineInfo? {
        val blocks = runCatching { d.text(page).blocks }.getOrNull() ?: return null
        for (b in blocks) for (line in b.lines ?: continue) {
            val bb = line.bbox
            if (x < bb.x0 - 2 || x > bb.x1 + 2 || y < bb.y0 - 2 || y > bb.y1 + 2) continue
            val cs = line.chars?.filter { !it.isWhitespace } ?: continue
            if (cs.isEmpty()) continue
            val text = buildString { line.chars.forEach { appendCodePoint(it.c) } }.trimEnd()
            val heights = cs.map { abs(it.quad.ll_y - it.quad.ul_y) }.sorted()
            val h = heights[heights.size / 2]
            val base = cs.map { it.origin.y }.sorted()[cs.size / 2]
            val argb = cs[0].argb
            val bold = cs.count { it.flags and 8 != 0 } > cs.size / 2
            return TextLineInfo(page, bb.toRectF(), text, max(4f, h * 0.86f), Color.rgb(Color.red(argb), Color.green(argb), Color.blue(argb)), base, bold)
        }
        return null
    }

    /** The whole paragraph (text block) under a point, or null if there is no text there. */
    fun paragraphAt(d: PdfDoc, page: Int, x: Float, y: Float): ParagraphInfo? {
        val blocks = runCatching { d.text(page).blocks }.getOrNull() ?: return null
        for (b in blocks) {
            val lines = b.lines?.filter { l -> l.chars?.any { !it.isWhitespace } == true } ?: continue
            if (lines.isEmpty()) continue
            val bb = b.bbox
            if (x < bb.x0 - 3 || x > bb.x1 + 3 || y < bb.y0 - 3 || y > bb.y1 + 3) continue
            // Only horizontal, left-to-right text can be re-laid out safely.
            if (lines.any { abs(it.dir.y) > 0.05f || it.dir.x < 0.9f }) return lineAt(d, page, x, y)?.let { l ->
                ParagraphInfo(page, l.rect, listOf(l.rect), l.text, l.size, l.color, l.baseline, l.size * 1.2f, l.bold, "left")
            }
            val chars = lines.flatMap { l -> l.chars.filter { !it.isWhitespace } }
            val heights = chars.map { abs(it.quad.ll_y - it.quad.ul_y) }.sorted()
            val size = max(4f, heights[heights.size / 2] * 0.86f)
            val baselines = lines.map { l -> l.chars.filter { !it.isWhitespace }.map { it.origin.y }.sorted().let { it[it.size / 2] } }
            val gaps = baselines.zipWithNext { a, b2 -> b2 - a }.filter { it > size * 0.6f }.sorted()
            val leading = if (gaps.isEmpty()) size * 1.2f else gaps[gaps.size / 2]
            val text = buildString {
                lines.forEachIndexed { i, l ->
                    val t = buildString { l.chars.forEach { appendCodePoint(it.c) } }.trim()
                    if (i > 0) { if (endsWith("-") && t.firstOrNull()?.isLowerCase() == true) setLength(length - 1) else append(' ') }
                    append(t)
                }
            }
            val argb = chars[0].argb
            val bold = chars.count { it.flags and 8 != 0 } > chars.size / 2
            val left = lines.map { it.bbox.x0 }; val right = lines.map { it.bbox.x1 }
            val spread = { v: List<Float> -> (v.maxOrNull() ?: 0f) - (v.minOrNull() ?: 0f) }
            val centres = lines.map { (it.bbox.x0 + it.bbox.x1) / 2f }
            val align = when {
                lines.size < 2 || spread(left) < size * 0.6f -> "left"
                spread(centres) < size * 0.6f -> "centre"
                spread(right) < size * 0.6f -> "right"
                else -> "left"
            }
            return ParagraphInfo(page, bb.toRectF(), lines.map { it.bbox.toRectF() }, text, size, Color.rgb(Color.red(argb), Color.green(argb), Color.blue(argb)), baselines.first(), leading, bold, align)
        }
        return null
    }

    /** Standard font for a family and weight. */
    fun fontFor(family: String, bold: Boolean): String = when (family) {
        "serif" -> if (bold) "Times-Bold" else "Times-Roman"
        "mono" -> if (bold) "Courier-Bold" else "Courier"
        else -> if (bold) "Helvetica-Bold" else "Helvetica"
    }

    /** Breaks [text] into lines no wider than [width], keeping the writer's own line breaks. Words too long for a line are split. */
    fun wrap(text: String, width: Float, size: Float, fontName: String): List<String> = wrap(text, width) { PdfTools.measure(it, size, fontName) }

    /** Wrapping with any measure, so it can be checked without a font engine. */
    fun wrap(text: String, width: Float, measure: (String) -> Float): List<String> {
        val out = ArrayList<String>()
        fun pieces(word: String): List<String> {
            if (measure(word) <= width) return listOf(word)
            // Break by whole characters (never inside a surrogate pair) so no line is wider than the area.
            val parts = ArrayList<String>(); var cur = StringBuilder(); var i = 0
            while (i < word.length) {
                val n = Character.charCount(word.codePointAt(i)); val ch = word.substring(i, i + n)
                if (cur.isNotEmpty() && measure(cur.toString() + ch) > width) { parts.add(cur.toString()); cur = StringBuilder() }
                cur.append(ch); i += n
            }
            if (cur.isNotEmpty()) parts.add(cur.toString())
            return parts
        }
        for (para in text.split('\n')) {
            var line = ""
            for (word in para.split(' ').filter { it.isNotEmpty() }.flatMap(::pieces)) {
                val trial = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(trial) > width) { out.add(line); line = word } else line = trial
            }
            out.add(line)
        }
        return out
    }

    /** Edits that work through a temporary redaction must not consume the user's own marks on the page. */
    private fun requireNoMarks(d: PdfDoc, page: Int) {
        val marks = runCatching { d.pdfPage(page)?.annotations.orEmpty().count { it.type == PDFAnnotation.TYPE_REDACT } }.getOrDefault(0)
        if (marks > 0) throw EditRefused("This page has redaction marks waiting. Apply or remove them first, then make this edit.")
    }

    /**
     * Removes the paragraph's text (pictures and drawings underneath stay) and sets [newText] in its
     * place, wrapped to the paragraph's width with the same size, spacing and alignment unless changed.
     */
    /** Set by [replaceParagraph] when the new text had to be made smaller or runs into the text below. */
    @Volatile var lastNote: String? = null

    /** How far down the paragraph may grow before it meets other text below it, in page units. */
    private fun roomBelow(d: PdfDoc, para: ParagraphInfo): Float {
        val r = para.rect
        val pageBottom = runCatching { d.pdfPage(para.page)?.bounds?.y1 }.getOrNull() ?: (r.bottom + 400f)
        var limit = pageBottom - 24f
        val blocks = runCatching { d.text(para.page).blocks }.getOrNull() ?: return limit
        for (b in blocks) {
            val bb = b.bbox
            if (b.lines?.any { l -> l.chars?.any { !it.isWhitespace } == true } != true) continue
            if (bb.y0 < r.bottom - 1f || bb.x1 < r.left || bb.x0 > r.right) continue
            if (abs(bb.y0 - r.top) < 0.5f && abs(bb.x0 - r.left) < 0.5f) continue
            limit = min(limit, bb.y0 - 1f)
        }
        return limit
    }

    fun replaceParagraph(d: PdfDoc, para: ParagraphInfo, newText: String, family: String, bold: Boolean, size: Float, color: Int, align: String): Boolean {
        val font = fontFor(family, bold)
        lastNote = null
        requireNoMarks(d, para.page)
        val ok = d.operation("Edit text") { pdf ->
            val pg = d.pdfPage(para.page) ?: return@operation false
            val limit = roomBelow(d, para)
            for (r in para.lineRects) {
                val a = pg.createAnnotation(PDFAnnotation.TYPE_REDACT)
                a.rect = Rect(r.left + 0.3f, r.top + r.height() * 0.12f, r.right - 0.3f, r.bottom - r.height() * 0.12f)
                a.update()
            }
            pg.applyRedactions(false, 0, 0, 0)
            pg.update()
            d.invalidate()
            val width = para.rect.width().coerceAtLeast(size * 4)
            // Keep the new text inside the space the paragraph can use: if it runs into the text
            // below, make it a little smaller (down to three quarters of the chosen size).
            var use = size
            var lines: List<String>
            var leading: Float
            while (true) {
                leading = para.leading * (use / para.size)
                lines = if (newText.isBlank()) emptyList() else wrap(newText.trim(), width, use, font)
                val firstBase = para.firstBaseline + (use - size) * 0.8f
                val bottom = firstBase + (lines.size - 1).coerceAtLeast(0) * leading + use * 0.25f
                if (bottom <= limit || use <= size * 0.75f) {
                    lastNote = when {
                        bottom > limit -> "The new text is longer than the space the paragraph had and runs into the text below. Shorten it, or undo."
                        use < size -> "The text was set at %.1f pt so it fits the paragraph's space.".format(use)
                        else -> null
                    }
                    break
                }
                use -= 0.5f
            }
            val firstBase = para.firstBaseline + (use - size) * 0.8f
            val placed = lines.mapIndexed { i, t ->
                val w = PdfTools.measure(t, use, font)
                val x = when (align) { "centre" -> para.rect.left + (width - w) / 2f; "right" -> para.rect.left + width - w; else -> para.rect.left }
                Triple(t, x, firstBase + i * leading)
            }
            PdfTools.drawLines(pdf, para.page, placed, use, color, font)
            true
        } == true
        d.invalidate()
        return ok
    }

    /** Adds new text to the page itself (not as a note), wrapped to [width] inside [height], starting at the top-left corner given. */
    fun addText(d: PdfDoc, page: Int, x: Float, top: Float, width: Float, text: String, family: String, bold: Boolean, size: Float, color: Int, align: String, height: Float = Float.MAX_VALUE): Boolean {
        val font = fontFor(family, bold)
        val lines = wrap(text.trim(), width, size, font)
        val needed = size * 0.9f + (lines.size - 1).coerceAtLeast(0) * size * 1.25f + size * 0.3f
        val pageBottom = runCatching { d.pdfPage(page)?.bounds?.y1 }.getOrNull() ?: Float.MAX_VALUE
        if (top + needed > minOf(top + height, pageBottom)) throw EditRefused("That text needs more room than the area you drew. Draw a bigger area or use smaller text.")
        return d.operation("Add text") { pdf ->
            val placed = lines.mapIndexed { i, t ->
                val w = PdfTools.measure(t, size, font)
                val lx = when (align) { "centre" -> x + (width - w) / 2f; "right" -> x + width - w; else -> x }
                Triple(t, lx, top + size * 0.9f + i * size * 1.25f)
            }
            PdfTools.drawLines(pdf, page, placed, size, color, font)
            true
        } == true
    }

    /** Removes the original line and draws [newText] in its place with a standard font. */
    fun replaceLine(d: PdfDoc, line: TextLineInfo, newText: String, family: String): Boolean {
        val font = when (family) {
            "serif" -> if (line.bold) "Times-Bold" else "Times-Roman"
            "mono" -> if (line.bold) "Courier-Bold" else "Courier"
            else -> if (line.bold) "Helvetica-Bold" else "Helvetica"
        }
        requireNoMarks(d, line.page)
        val ok = d.operation("Edit text") { pdf ->
            val pg = d.pdfPage(line.page) ?: return@operation false
            val a = pg.createAnnotation(PDFAnnotation.TYPE_REDACT)
            val r = line.rect
            a.rect = Rect(r.left + 0.3f, r.top + r.height() * 0.12f, r.right - 0.3f, r.bottom - r.height() * 0.12f)
            a.update()
            // keep pictures and line art, remove only the text under the mark
            pg.applyRedactions(false, 0, 0, 0)
            pg.update()
            d.invalidate()
            if (newText.isNotBlank()) PdfTools.drawText(pdf, line.page, newText, r.left, line.baseline, line.size, line.color, font)
            true
        } == true
        d.invalidate()
        return ok
    }

    /** Finds the pictures drawn on a page and where they sit. */
    fun images(d: PdfDoc, page: Int, withPixels: Boolean): List<ImageHit> {
        val out = ArrayList<ImageHit>()
        val dev = object : Device() {
            override fun close() {}
            override fun fillPath(path: Path?, evenOdd: Boolean, ctm: Matrix?, cs: ColorSpace?, color: FloatArray?, alpha: Float, cp: Int) {}
            override fun strokePath(path: Path?, stroke: StrokeState?, ctm: Matrix?, cs: ColorSpace?, color: FloatArray?, alpha: Float, cp: Int) {}
            override fun clipPath(path: Path?, evenOdd: Boolean, ctm: Matrix?) {}
            override fun clipStrokePath(path: Path?, stroke: StrokeState?, ctm: Matrix?) {}
            override fun fillText(text: Text?, ctm: Matrix?, cs: ColorSpace?, color: FloatArray?, alpha: Float, cp: Int) {}
            override fun strokeText(text: Text?, stroke: StrokeState?, ctm: Matrix?, cs: ColorSpace?, color: FloatArray?, alpha: Float, cp: Int) {}
            override fun clipText(text: Text?, ctm: Matrix?) {}
            override fun clipStrokeText(text: Text?, stroke: StrokeState?, ctm: Matrix?) {}
            override fun ignoreText(text: Text?, ctm: Matrix?) {}
            override fun fillShade(shd: Shade?, ctm: Matrix?, alpha: Float, cp: Int) {}
            override fun fillImage(img: Image?, ctm: Matrix?, alpha: Float, cp: Int) {
                if (img == null || ctm == null) return
                val xs = floatArrayOf(ctm.e, ctm.a + ctm.e, ctm.c + ctm.e, ctm.a + ctm.c + ctm.e)
                val ys = floatArrayOf(ctm.f, ctm.b + ctm.f, ctm.d + ctm.f, ctm.b + ctm.d + ctm.f)
                val r = RectF(xs.min(), ys.min(), xs.max(), ys.max())
                if (r.width() < 6f || r.height() < 6f) return
                val png = if (withPixels) runCatching { val p = img.toPixmap(); try { p.asPNG().asByteArray() } finally { p.destroy() } }.getOrNull() else null
                out.add(ImageHit(page, r, png))
            }
            override fun fillImageMask(img: Image?, ctm: Matrix?, cs: ColorSpace?, color: FloatArray?, alpha: Float, cp: Int) {}
            override fun clipImageMask(img: Image?, ctm: Matrix?) {}
            override fun popClip() {}
            override fun beginMask(area: Rect?, luminosity: Boolean, cs: ColorSpace?, bc: FloatArray?, cp: Int) {}
            override fun endMask() {}
            override fun beginGroup(area: Rect?, cs: ColorSpace?, isolated: Boolean, knockout: Boolean, blendmode: Int, alpha: Float) {}
            override fun endGroup() {}
            override fun beginTile(area: Rect?, view: Rect?, xstep: Float, ystep: Float, ctm: Matrix?, id: Int, docId: Int): Int = 0
            override fun endTile() {}
            override fun renderFlags(set: Int, clear: Int) {}
            override fun setDefaultColorSpaces(dcs: DefaultColorSpaces?) {}
            override fun beginLayer(name: String?) {}
            override fun endLayer() {}
            override fun beginStructure(standard: Int, raw: String?, uid: Int) {}
            override fun endStructure() {}
            override fun beginMetatext(meta: Int, text: String?) {}
            override fun endMetatext() {}
        }
        runCatching { d.page(page).runPageContents(dev, Matrix.Identity(), null) }
        return out
    }

    fun imageAt(d: PdfDoc, page: Int, x: Float, y: Float, withPixels: Boolean): ImageHit? {
        val list = images(d, page, false).filter { it.rect.contains(x, y) }
        val hit = list.minByOrNull { it.rect.width() * it.rect.height() } ?: return null
        if (!withPixels) return hit
        return images(d, page, true).firstOrNull { abs(it.rect.left - hit.rect.left) < 0.5f && abs(it.rect.top - hit.rect.top) < 0.5f && abs(it.rect.width() - hit.rect.width()) < 0.5f }
    }

    /** Removal works on an area, so it is refused when another picture overlaps the chosen one. */
    fun requireAlone(d: PdfDoc, page: Int, rect: RectF) {
        val others = images(d, page, false).filterNot { abs(it.rect.left - rect.left) < 0.5f && abs(it.rect.top - rect.top) < 0.5f && abs(it.rect.width() - rect.width()) < 0.5f && abs(it.rect.height() - rect.height()) < 0.5f }
        if (others.any { RectF.intersects(it.rect, rect) }) throw EditRefused("This picture overlaps another picture, so it can't be removed or lifted on its own.")
    }

    /** Deletes the picture inside [rect] from the page content (text and line art are kept). */
    fun removeImage(d: PdfDoc, page: Int, rect: RectF): Boolean {
        requireNoMarks(d, page)
        requireAlone(d, page, rect)
        val ok = d.operation("Remove picture") {
            val pg = d.pdfPage(page) ?: return@operation false
            val a = pg.createAnnotation(PDFAnnotation.TYPE_REDACT)
            a.rect = Rect(rect.left + 1f, rect.top + 1f, rect.right - 1f, rect.bottom - 1f)
            a.update()
            pg.applyRedactions(false, 1, 0, 1)
            pg.update(); true
        } == true
        d.invalidate()
        return ok
    }

    // ---- Form fields ----

    private fun pdfRect(d: PdfDoc, page: Int, rect: RectF): Rect {
        val pg = d.pdfPage(page)!!
        val r = rect.toMu().transform(Matrix.Inverted(pg.transform))
        return Rect(min(r.x0, r.x1), min(r.y0, r.y1), max(r.x0, r.x1), max(r.y0, r.y1))
    }

    private fun acroForm(pdf: PDFDocument): PDFObject {
        val root = pdf.trailer.get("Root").resolve()
        var af = root.get("AcroForm")
        if (af == null || af.isNull) { af = pdf.createObject().also { it.writeObject(pdf.newDictionary()) }; root.put("AcroForm", af) }
        af = af.resolve()
        if (af.get("Fields").let { it == null || it.isNull }) af.put("Fields", pdf.newArray())
        if (af.get("DA").let { it == null || it.isNull }) af.put("DA", "/Helv 0 Tf 0 g")
        var dr = af.get("DR")
        if (dr == null || dr.isNull) { dr = pdf.newDictionary(); af.put("DR", dr) }
        dr = dr.resolve()
        var fonts = dr.get("Font")
        if (fonts == null || fonts.isNull) { fonts = pdf.newDictionary(); dr.put("Font", fonts) }
        fonts = fonts.resolve()
        if (fonts.get("Helv").let { it == null || it.isNull }) {
            val f = Font("Helvetica")
            try { fonts.put("Helv", pdf.addSimpleFont(f, 0)) } finally { f.destroy() }
        }
        af.put("NeedAppearances", true)
        return af
    }

    private fun attach(pdf: PDFDocument, page: Int, widget: PDFObject) {
        val pageObj = pdf.findPage(page)
        if (pageObj.isIndirect) widget.put("P", pageObj)
        val ref = pdf.createObject().also { it.writeObject(widget) }
        var annots = pageObj.get("Annots")
        if (annots == null || annots.isNull) { annots = pdf.newArray(); pageObj.put("Annots", annots) }
        annots.resolve().append(ref)
        acroForm(pdf).get("Fields").resolve().append(ref)
    }

    private fun uniqueName(pdf: PDFDocument, base: String): String {
        val n = runCatching { acroForm(pdf).get("Fields").resolve().size() }.getOrDefault(0)
        return "$base ${n + 1}"
    }

    fun addTextField(d: PdfDoc, page: Int, rect: RectF, multiline: Boolean, label: String = ""): Boolean {
        val ok = d.operation("Add text field") { pdf ->
            val w = pdf.newDictionary()
            w.put("Type", pdf.newName("Annot")); w.put("Subtype", pdf.newName("Widget")); w.put("FT", pdf.newName("Tx"))
            w.put("T", uniqueName(pdf, label.ifBlank { "Text" })); w.put("Rect", pdfRect(d, page, rect)); w.put("F", 4)
            if (label.isNotBlank()) w.put("TU", label)
            w.put("DA", "/Helv 0 Tf 0 g")
            if (multiline) w.put("Ff", 4096)
            val mk = pdf.newDictionary(); val bc = pdf.newArray(); bc.push(0.4f); bc.push(0.4f); bc.push(0.4f); mk.put("BC", bc); w.put("MK", mk)
            attach(pdf, page, w); true
        } == true
        d.invalidate()
        return ok
    }

    fun addCheckbox(d: PdfDoc, page: Int, rect: RectF): Boolean {
        val ok = d.operation("Add tick box") { pdf ->
            val r = pdfRect(d, page, rect)
            val bw = r.x1 - r.x0; val bh = r.y1 - r.y0
            fun form(body: String): PDFObject {
                val dict = pdf.newDictionary()
                dict.put("Type", pdf.newName("XObject")); dict.put("Subtype", pdf.newName("Form")); dict.put("BBox", Rect(0f, 0f, bw, bh))
                return pdf.addStream(body, dict)
            }
            val border = "q 0.8 w 0.4 0.4 0.4 RG 0.4 0.4 ${bw - 0.8f} ${bh - 0.8f} re S Q\n"
            val tick = "q ${max(1f, min(bw, bh) * 0.12f)} w 0 0 0 RG 1 J 1 j ${bw * 0.2f} ${bh * 0.5f} m ${bw * 0.42f} ${bh * 0.24f} l ${bw * 0.8f} ${bh * 0.8f} l S Q\n"
            val n = pdf.newDictionary(); n.put("Yes", form(border + tick)); n.put("Off", form(border))
            val ap = pdf.newDictionary(); ap.put("N", n)
            val w = pdf.newDictionary()
            w.put("Type", pdf.newName("Annot")); w.put("Subtype", pdf.newName("Widget")); w.put("FT", pdf.newName("Btn"))
            w.put("T", uniqueName(pdf, "Tick")); w.put("Rect", r); w.put("F", 4)
            w.put("AP", ap); w.put("AS", pdf.newName("Off")); w.put("V", pdf.newName("Off"))
            attach(pdf, page, w); true
        } == true
        d.invalidate()
        return ok
    }

    fun addSignatureField(d: PdfDoc, page: Int, rect: RectF): Int {
        var index = -1
        d.operation("Add signature field") {
            val pg = d.pdfPage(page) ?: return@operation
            val w = pg.createSignature()
            w.rect = rect.toMu(); w.update(); pg.update()
            index = (pg.widgets?.size ?: 0) - 1
        }
        return index
    }
}

/** Page-level changes made directly to the open document (each is one undo step). */
object PageOps {
    fun rotate(d: PdfDoc, pages: List<Int>, degrees: Int) = d.operation("Rotate pages") { pdf ->
        for (i in pages) {
            val o = pdf.findPage(i)
            val cur = runCatching { o.getInheritable("Rotate").asInteger() }.getOrDefault(0)
            o.put("Rotate", ((cur + degrees) % 360 + 360) % 360)
        }
    }

    fun arrange(d: PdfDoc, order: List<Int>) = d.operation("Arrange pages") { it.rearrangePages(order.toIntArray()) }

    fun insertBlank(d: PdfDoc, at: Int) = d.operation("Insert page") { pdf ->
        val s = d.sizes[min(max(0, at - 1), d.pageCount - 1)]
        pdf.insertPage(at, pdf.addPage(Rect(0f, 0f, s[0], s[1]), 0, pdf.newDictionary(), ""))
    }

    fun duplicate(d: PdfDoc, selected: List<Int>) = d.operation("Arrange pages") { pdf ->
        // Copy page content into an independent document before grafting it back.
        val copy = com.artifex.mupdf.fitz.PDFDocument()
        try {
            for (index in selected.sortedDescending()) {
                copy.graftPage(-1, pdf, index)
                pdf.graftPage(index + 1, copy, copy.countPages() - 1)
                duplicateAnnotations(pdf, pdf.findPage(index), pdf.findPage(index + 1))
            }
        } finally { copy.destroy() }
    }

    private fun duplicateAnnotations(pdf: PDFDocument, source: PDFObject, target: PDFObject) {
        val original = source.get("Annots")
        if (original == null || !original.isArray || original.size() == 0) return
        val annotations = pdf.newArray()
        val copies = (0 until original.size()).map { pdf.createObject().also { it.writeObject(pdf.newDictionary()) } }
        val references = (0 until original.size()).associate { original.get(it).asIndirect() to copies[it] }
        val fields = pdf.trailer.get("Root")?.get("AcroForm")?.get("Fields")
        for (i in copies.indices) {
            val from = original.get(i).resolve()
            val to = copies[i]
            val widget = from.get("Subtype").asName() == "Widget"
            val signature = widget && from.getInheritable("FT").asName() == "Sig"
            for (key in from) {
                val name = key.asName()
                if (name in setOf("P", "NM", "StructParent", "Parent", "Popup", "IRT", "Kids")) continue
                if (signature && name in setOf("V", "DV", "AP", "AS")) continue
                to.put(key, from.get(key))
            }
            if (target.isIndirect) to.put("P", target)
            to.put("NM", java.util.UUID.randomUUID().toString())
            for (link in listOf("Popup", "IRT", "Parent")) {
                if (widget && link == "Parent") continue
                val ref = from.get(link)
                if (ref != null && ref.isIndirect) references[ref.asIndirect()]?.let { to.put(link, it) }
            }
            if (widget) {
                for (name in listOf("FT", "Ff", "DA", "Q", "V", "DV", "Opt", "MaxLen")) {
                    if (signature && name in setOf("V", "DV")) continue
                    val value = from.getInheritable(name)
                    if (value != null && !value.isNull) to.put(name, value)
                }
                to.put("T", "PDF Pro copy " + to.asIndirect())
                check(fields != null && fields.isArray) { "This document has an invalid form field tree" }
                fields.append(to)
            }
            annotations.append(to)
        }
        target.put("Annots", annotations)
    }

    fun insertFrom(d: PdfDoc, at: Int, path: String, password: String? = null) = d.operation("Insert pages") { pdf ->
        val o = PdfTools.openPdf(path, password, Document.PERMISSION_ASSEMBLE)
        try { PageCopy.copy(o, (0 until o.countPages()).toList(), pdf, at) } finally { o.destroy() }
    }

    fun crop(d: PdfDoc, pages: List<Int>, left: Float, top: Float, right: Float, bottom: Float) = d.operation("Crop pages") {
        for (i in pages) {
            val pg = d.pdfPage(i) ?: continue
            val b = pg.bounds
            val r = Rect(b.x0 + left, b.y0 + top, b.x1 - right, b.y1 - bottom)
            if (r.x1 - r.x0 < 20f || r.y1 - r.y0 < 20f) continue
            // The engine converts from the upright page itself, so the box is passed as shown on screen.
            pg.setCropBox(r)
        }
    }
}
