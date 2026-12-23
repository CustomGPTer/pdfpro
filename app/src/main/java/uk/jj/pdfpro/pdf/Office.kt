package uk.jj.pdfpro.pdf

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/** Basic, on-device exports to Word and Excel. Text and simple tables carry over; page layout does not. */
object Office {

    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                // Characters XML cannot hold make Word and Excel refuse the whole file.
                ch.code < 32 && ch != '\t' && ch != '\n' -> {}
                ch.code == 0xFFFE || ch.code == 0xFFFF -> {}
                ch.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { sb.append(ch).append(s[i + 1]); i++ }
                ch.isSurrogate() -> {}
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private fun ZipOutputStream.put(name: String, body: String) {
        putNextEntry(ZipEntry(name)); write(body.toByteArray(Charsets.UTF_8)); closeEntry()
    }

    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    fun toDocx(input: String, out: String, password: String? = null, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            val body = StringBuilder()
            val allBlocks = pageBlocks(d)
            for (i in 0 until d.pageCount) {
                progress(i, d.pageCount)
                val blocks = allBlocks[i]
                for (b in blocks) {
                    val lines = b.lines ?: continue
                    val sb = StringBuilder()
                    var heightSum = 0f; var heightN = 0; var bold = 0; var chars = 0
                    for (line in lines) {
                        val cs = line.chars ?: continue
                        val t = buildString { cs.forEach { appendCodePoint(it.c) } }.trim()
                        if (t.isEmpty()) continue
                        for (c in cs) {
                            heightSum += abs(c.quad.ll_y - c.quad.ul_y); heightN++
                            if (c.flags and 8 != 0) bold++
                            chars++
                        }
                        if (sb.isNotEmpty()) { if (sb.endsWith("-") && sb.length > 1 && sb[sb.length - 2].isLetter()) sb.setLength(sb.length - 1) else sb.append(' ') }
                        sb.append(t)
                    }
                    if (sb.isBlank()) continue
                    val pt = if (heightN > 0) (heightSum / heightN * 0.78f).coerceIn(6f, 48f) else 11f
                    val half = (pt * 2).roundToInt()
                    val isBold = chars > 0 && bold > chars / 2
                    body.append("<w:p><w:pPr><w:spacing w:after=\"120\"/></w:pPr><w:r><w:rPr>")
                    if (isBold) body.append("<w:b/>")
                    body.append("<w:sz w:val=\"$half\"/></w:rPr><w:t xml:space=\"preserve\">").append(esc(sb.toString())).append("</w:t></w:r></w:p>")
                }
                if (i < d.pageCount - 1) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
            }
            ZipOutputStream(FileOutputStream(File(out))).use { z ->
                z.put("[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
                z.put("_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
                z.put("word/document.xml", XML + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
                    body + "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>")
            }
        } finally { d.close() }
    }

    private class Cell(val x: Float, val y: Float, val h: Float, val text: String)

    private fun colName(i: Int): String {
        var n = i; val sb = StringBuilder()
        do { sb.insert(0, ('A' + n % 26)); n = n / 26 - 1 } while (n >= 0)
        return sb.toString()
    }

    /**
     * The value to store as a number, or null to keep the text as it is. Only unambiguous forms are converted:
     * plain numbers and comma-grouped thousands with a full stop for decimals. Decimal commas, other groupings,
     * identifiers with leading zeros and anything else stay text, so no value is changed.
     */
    fun numberCell(text: String): String? {
        val t = text.trim().removePrefix("£").removePrefix("$").removePrefix("€").trim()
        val plain = Regex("-?\\d+(\\.\\d+)?"); val grouped = Regex("-?\\d{1,3}(,\\d{3})+(\\.\\d+)?")
        val n = when { t.matches(plain) -> t; t.matches(grouped) -> t.replace(",", ""); else -> return null }
        val digits = n.removePrefix("-")
        if (n.length >= 15 || (digits.length > 1 && digits.startsWith("0") && !digits.startsWith("0."))) return null
        return n
    }

    /** Text blocks of every page; any page that can't be read stops the export instead of leaving it blank. */
    private fun pageBlocks(d: PdfDoc): List<Array<com.artifex.mupdf.fitz.StructuredText.TextBlock>> {
        val failed = ArrayList<Int>()
        val pages = (0 until d.pageCount).map { i -> runCatching { d.text(i).blocks ?: emptyArray() }.getOrElse { failed.add(i + 1); emptyArray() } }
        check(failed.isEmpty()) { "Text on page ${failed.joinToString()} couldn't be read, so nothing was saved" }
        check(pages.any { p -> p.any { b -> b.lines?.any { l -> l.chars?.any { !Character.isWhitespace(it.c) } == true } == true } }) { "No text was found. This looks like a scan: use Make searchable first" }
        return pages
    }

    fun toXlsx(input: String, out: String, password: String? = null, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            val sheets = ArrayList<String>()
            val allBlocks = pageBlocks(d)
            for (i in 0 until d.pageCount) {
                progress(i, d.pageCount)
                val cells = ArrayList<Cell>()
                val blocks = allBlocks[i]
                for (b in blocks) for (line in b.lines ?: continue) {
                    val t = buildString { line.chars?.forEach { appendCodePoint(it.c) } }.trim()
                    if (t.isNotEmpty()) cells.add(Cell(line.bbox.x0, (line.bbox.y0 + line.bbox.y1) / 2f, line.bbox.y1 - line.bbox.y0, t))
                }
                // rows: cells whose centres sit within half a line of each other
                cells.sortBy { it.y }
                val rows = ArrayList<ArrayList<Cell>>()
                for (c in cells) {
                    val last = rows.lastOrNull()
                    if (last != null && abs(last[0].y - c.y) < maxOf(3f, last[0].h * 0.5f)) last.add(c) else rows.add(arrayListOf(c))
                }
                // columns: cluster the left edges
                val edges = cells.map { it.x }.sorted()
                val cols = ArrayList<Float>()
                for (e in edges) if (cols.isEmpty() || e - cols.last() > 14f) cols.add(e)
                val sb = StringBuilder(XML + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
                rows.forEachIndexed { r, row ->
                    sb.append("<row r=\"${r + 1}\">")
                    val used = HashSet<Int>()
                    for (c in row.sortedBy { it.x }) {
                        var ci = cols.indexOfLast { it <= c.x + 0.5f }.coerceAtLeast(0)
                        while (!used.add(ci)) ci++
                        val ref = colName(ci) + (r + 1)
                        val num = numberCell(c.text)
                        if (num != null) {
                            sb.append("<c r=\"$ref\"><v>$num</v></c>")
                        } else sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(esc(c.text)).append("</t></is></c>")
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData></worksheet>")
                sheets.add(sb.toString())
            }
            if (sheets.isEmpty()) sheets.add(XML + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData/></worksheet>")
            ZipOutputStream(FileOutputStream(File(out))).use { z ->
                val types = StringBuilder(XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
                val wb = StringBuilder(XML + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>")
                val rels = StringBuilder(XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
                sheets.forEachIndexed { k, _ ->
                    types.append("<Override PartName=\"/xl/worksheets/sheet${k + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
                    wb.append("<sheet name=\"Page ${k + 1}\" sheetId=\"${k + 1}\" r:id=\"rId${k + 1}\"/>")
                    rels.append("<Relationship Id=\"rId${k + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${k + 1}.xml\"/>")
                }
                z.put("[Content_Types].xml", types.append("</Types>").toString())
                z.put("_rels/.rels", XML + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
                z.put("xl/workbook.xml", wb.append("</sheets></workbook>").toString())
                z.put("xl/_rels/workbook.xml.rels", rels.append("</Relationships>").toString())
                sheets.forEachIndexed { k, s -> z.put("xl/worksheets/sheet${k + 1}.xml", s) }
            }
        } finally { d.close() }
    }

    /** Each page's paragraphs, with larger text marked as headings ("#"), for EPUB and web-page export. */
    private fun chapters(d: PdfDoc, progress: (Int, Int) -> Unit): List<Packages.Chapter> {
        val pages = ArrayList<List<Pair<String, Float>>>()
        val sizes = ArrayList<Float>()
        val allBlocks = pageBlocks(d)
        for (i in 0 until d.pageCount) {
            progress(i, d.pageCount * 2)
            val paras = ArrayList<Pair<String, Float>>()
            for (b in allBlocks[i]) {
                val lines = b.lines ?: continue
                val sb = StringBuilder(); var hs = 0f; var hn = 0
                for (line in lines) {
                    val cs = line.chars ?: continue
                    val t = buildString { cs.forEach { appendCodePoint(it.c) } }.trim()
                    if (t.isEmpty()) continue
                    cs.forEach { hs += abs(it.quad.ll_y - it.quad.ul_y); hn++ }
                    if (sb.isNotEmpty()) { if (sb.endsWith("-") && sb.length > 1 && sb[sb.length - 2].isLetter()) sb.setLength(sb.length - 1) else sb.append(' ') }
                    sb.append(t)
                }
                if (sb.isBlank() || hn == 0) continue
                val h = hs / hn; paras.add(sb.toString() to h); sizes.add(h)
            }
            pages.add(paras)
        }
        val body = sizes.sorted().getOrElse(sizes.size / 2) { 10f }
        return pages.mapIndexed { i, paras ->
            // Headings are flagged by a control character that can't occur in extracted text, so a literal "#" stays text.
            Packages.Chapter("Page ${i + 1}", paras.map { (t, h) -> if (h > body * 1.3f && t.length < 140) Packages.HEADING + t else t })
        }
    }

    fun toEpub(input: String, out: String, password: String? = null, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            Packages.writeEpub(File(out), d.title.ifBlank { File(input).name.removeSuffix(".pdf") }, chapters(d, progress), d.language)
        } finally { d.close() }
    }

    fun toHtml(input: String, out: String, password: String? = null, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            Packages.writeHtml(File(out), d.title.ifBlank { File(input).name.removeSuffix(".pdf") }, chapters(d, progress), d.language)
        } finally { d.close() }
    }

    /** One slide per page, each a sharp picture of the page, so the layout comes across exactly. */
    fun toPptx(input: String, out: String, password: String? = null, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val d = PdfDoc.open(input, password, trackRevision = false)
        try {
            require(d.copyAllowed) { "This PDF restricts copying" }
            require(d.pageCount <= 300) { "PowerPoint export is limited to 300 pages" }
            val slides = ArrayList<Packages.Slide>()
            for (i in 0 until d.pageCount) {
                progress(i, d.pageCount)
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                d.measureMore(i, 1)
                val sz = d.sizes[i]
                val scale = 1920f / maxOf(sz[0], sz[1])
                val w = (sz[0] * scale).toInt().coerceAtLeast(1); val h = (sz[1] * scale).toInt().coerceAtLeast(1)
                val bmp = d.render(i, scale, 0, 0, w, h, false)
                val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
                bmp.recycle()
                slides.add(Packages.Slide(bytes, w, h))
            }
            Packages.writePptx(File(out), slides)
        } finally { d.close() }
    }
}
