package uk.jj.pdfpro.pdf

import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writers for PowerPoint, EPUB and web-page files. Pure Kotlin, so they can be checked off the phone too. */
object Packages {
    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    fun esc(s: String): String = buildString(s.length + 8) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when {
                ch == '&' -> append("&amp;"); ch == '<' -> append("&lt;"); ch == '>' -> append("&gt;"); ch == '"' -> append("&quot;")
                ch.code < 32 && ch != '\t' && ch != '\n' -> {}
                ch.code == 0xFFFE || ch.code == 0xFFFF -> {}
                ch.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { append(ch).append(s[i + 1]); i++ }
                ch.isSurrogate() -> {}
                else -> append(ch)
            }
            i++
        }
    }

    private fun ZipOutputStream.put(name: String, body: String) = put(name, body.toByteArray(Charsets.UTF_8))
    private fun ZipOutputStream.put(name: String, bytes: ByteArray) { putNextEntry(ZipEntry(name)); write(bytes); closeEntry() }

    // ---------- PowerPoint ----------

    class Slide(val jpeg: ByteArray, val widthPx: Int, val heightPx: Int)

    /** One slide per page, each page shown as a sharp picture filling the slide (letterboxed if its shape differs). */
    fun writePptx(out: File, slides: List<Slide>) {
        require(slides.isNotEmpty())
        val cx = 12192000L
        val cy = (cx * slides[0].heightPx / slides[0].widthPx).coerceIn(914400L, 51206400L)
        val p = "http://schemas.openxmlformats.org/presentationml/2006/main"
        val a = "http://schemas.openxmlformats.org/drawingml/2006/main"
        val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val rel = "http://schemas.openxmlformats.org/package/2006/relationships"
        val relType = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        ZipOutputStream(FileOutputStream(out)).use { z ->
            z.put("[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>" +
                "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>" +
                "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>" +
                "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>" +
                "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
                slides.indices.joinToString("") { "<Override PartName=\"/ppt/slides/slide${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" } +
                "</Types>")
            z.put("_rels/.rels", XML + "<Relationships xmlns=\"$rel\"><Relationship Id=\"rId1\" Type=\"$relType/officeDocument\" Target=\"ppt/presentation.xml\"/></Relationships>")
            z.put("ppt/_rels/presentation.xml.rels", XML + "<Relationships xmlns=\"$rel\">" +
                "<Relationship Id=\"rId1\" Type=\"$relType/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"$relType/theme\" Target=\"theme/theme1.xml\"/>" +
                slides.indices.joinToString("") { "<Relationship Id=\"rId${it + 3}\" Type=\"$relType/slide\" Target=\"slides/slide${it + 1}.xml\"/>" } +
                "</Relationships>")
            z.put("ppt/presentation.xml", XML + "<p:presentation xmlns:a=\"$a\" xmlns:r=\"$r\" xmlns:p=\"$p\">" +
                "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst>" +
                "<p:sldIdLst>" + slides.indices.joinToString("") { "<p:sldId id=\"${256 + it}\" r:id=\"rId${it + 3}\"/>" } + "</p:sldIdLst>" +
                "<p:sldSz cx=\"$cx\" cy=\"$cy\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>")
            val emptyTree = "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
                "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr></p:spTree>"
            z.put("ppt/slideMasters/slideMaster1.xml", XML + "<p:sldMaster xmlns:a=\"$a\" xmlns:r=\"$r\" xmlns:p=\"$p\">" +
                "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>$emptyTree</p:cSld>" +
                "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
                "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>")
            z.put("ppt/slideMasters/_rels/slideMaster1.xml.rels", XML + "<Relationships xmlns=\"$rel\">" +
                "<Relationship Id=\"rId1\" Type=\"$relType/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"$relType/theme\" Target=\"../theme/theme1.xml\"/></Relationships>")
            z.put("ppt/slideLayouts/slideLayout1.xml", XML + "<p:sldLayout xmlns:a=\"$a\" xmlns:r=\"$r\" xmlns:p=\"$p\" type=\"blank\" preserve=\"1\">" +
                "<p:cSld name=\"Blank\">$emptyTree</p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>")
            z.put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", XML + "<Relationships xmlns=\"$rel\"><Relationship Id=\"rId1\" Type=\"$relType/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/></Relationships>")
            z.put("ppt/theme/theme1.xml", XML + theme(a))
            slides.forEachIndexed { i, s ->
                // Fit the page inside the slide, centred.
                val scale = minOf(cx.toDouble() / s.widthPx, cy.toDouble() / s.heightPx)
                val w = (s.widthPx * scale).toLong(); val h = (s.heightPx * scale).toLong()
                val x = (cx - w) / 2; val y = (cy - h) / 2
                z.put("ppt/media/image${i + 1}.jpeg", s.jpeg)
                z.put("ppt/slides/slide${i + 1}.xml", XML + "<p:sld xmlns:a=\"$a\" xmlns:r=\"$r\" xmlns:p=\"$p\"><p:cSld><p:spTree>" +
                    "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
                    "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
                    "<p:pic><p:nvPicPr><p:cNvPr id=\"2\" name=\"Page ${i + 1}\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
                    "<p:blipFill><a:blip r:embed=\"rId2\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>" +
                    "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic>" +
                    "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
                z.put("ppt/slides/_rels/slide${i + 1}.xml.rels", XML + "<Relationships xmlns=\"$rel\">" +
                    "<Relationship Id=\"rId1\" Type=\"$relType/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
                    "<Relationship Id=\"rId2\" Type=\"$relType/image\" Target=\"../media/image${i + 1}.jpeg\"/></Relationships>")
            }
        }
    }

    private fun theme(a: String): String {
        fun srgb(n: String, hex: String) = "<a:$n><a:srgbClr val=\"$hex\"/></a:$n>"
        val solid = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
        val line = "<a:ln w=\"6350\" cap=\"flat\" cmpd=\"sng\" algn=\"ctr\">$solid<a:prstDash val=\"solid\"/><a:miter lim=\"800000\"/></a:ln>"
        return "<a:theme xmlns:a=\"$a\" name=\"PDF Pro\"><a:themeElements>" +
            "<a:clrScheme name=\"PDF Pro\"><a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>" +
            srgb("dk2", "44546A") + srgb("lt2", "E7E6E6") + srgb("accent1", "4472C4") + srgb("accent2", "ED7D31") + srgb("accent3", "A5A5A5") +
            srgb("accent4", "FFC000") + srgb("accent5", "5B9BD5") + srgb("accent6", "70AD47") + srgb("hlink", "0563C1") + srgb("folHlink", "954F72") + "</a:clrScheme>" +
            "<a:fontScheme name=\"PDF Pro\"><a:majorFont><a:latin typeface=\"Calibri Light\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>" +
            "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
            "<a:fmtScheme name=\"PDF Pro\"><a:fillStyleLst>$solid$solid$solid</a:fillStyleLst><a:lnStyleLst>$line$line$line</a:lnStyleLst>" +
            "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>" +
            "<a:bgFillStyleLst>$solid$solid$solid</a:bgFillStyleLst></a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
    }

    // ---------- EPUB ----------

    /** A chapter: one PDF page's heading and paragraphs. Paragraphs marked as headings start with "#". */
    class Chapter(val title: String, val paragraphs: List<String>)
    /** Marks a heading paragraph; never part of extracted text. */
    const val HEADING = "\u0001"
    private fun langTag(lang: String) = lang.trim().takeIf { it.matches(Regex("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*")) } ?: "und"

    /** Writes a reflowable EPUB 3 book that any e-reader can open. */
    fun writeEpub(out: File, title: String, chapters: List<Chapter>, language: String = "") {
        val id = "urn:uuid:" + java.util.UUID.randomUUID()
        ZipOutputStream(FileOutputStream(out)).use { z ->
            // The mimetype entry must be first and stored uncompressed.
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            z.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = mime.size.toLong(); compressedSize = mime.size.toLong(); crc = CRC32().apply { update(mime) }.value })
            z.write(mime); z.closeEntry()
            z.put("META-INF/container.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
            val modified = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.UK).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
            z.put("OEBPS/content.opf", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bookid\">" +
                "<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"bookid\">$id</dc:identifier><dc:title>${esc(title)}</dc:title><dc:language>${langTag(language)}</dc:language>" +
                "<meta property=\"dcterms:modified\">$modified</meta></metadata><manifest>" +
                "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>" +
                chapters.indices.joinToString("") { "<item id=\"c${it + 1}\" href=\"c${it + 1}.xhtml\" media-type=\"application/xhtml+xml\"/>" } +
                "</manifest><spine>" + chapters.indices.joinToString("") { "<itemref idref=\"c${it + 1}\"/>" } + "</spine></package>")
            z.put("OEBPS/style.css", "body{font-family:serif;line-height:1.5;margin:0 5%}h1,h2{font-family:sans-serif;line-height:1.25}p{margin:0 0 .8em;text-align:left}")
            z.put("OEBPS/nav.xhtml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\" lang=\"${langTag(language)}\"><head><title>${esc(title)}</title></head><body>" +
                "<nav epub:type=\"toc\" id=\"toc\"><h1>Contents</h1><ol>" + chapters.mapIndexed { i, c -> "<li><a href=\"c${i + 1}.xhtml\">${esc(c.title)}</a></li>" }.joinToString("") + "</ol></nav></body></html>")
            chapters.forEachIndexed { i, c ->
                val body = c.paragraphs.joinToString("\n") { if (it.startsWith(HEADING)) "<h2>${esc(it.removePrefix(HEADING).trim())}</h2>" else "<p>${esc(it)}</p>" }
                z.put("OEBPS/c${i + 1}.xhtml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"${langTag(language)}\"><head><title>${esc(c.title)}</title>" +
                    "<link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/></head><body><h1>${esc(c.title)}</h1>\n$body</body></html>")
            }
        }
    }

    // ---------- Web page ----------

    /** A single self-contained web page with a section per PDF page. */
    fun writeHtml(out: File, title: String, chapters: List<Chapter>, language: String = "") {
        val body = chapters.joinToString("\n") { c ->
            "<section><h2 class=\"page\">${esc(c.title)}</h2>\n" + c.paragraphs.joinToString("\n") { if (it.startsWith(HEADING)) "<h3>${esc(it.removePrefix(HEADING).trim())}</h3>" else "<p>${esc(it)}</p>" } + "</section>"
        }
        out.writeText("<!DOCTYPE html>\n<html lang=\"${langTag(language)}\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>${esc(title)}</title>" +
            "<style>body{font:17px/1.6 Georgia,serif;max-width:46em;margin:2em auto;padding:0 1em;color:#1b1b1f;background:#fbfaf7}h1,h2,h3{font-family:system-ui,sans-serif}" +
            "h2.page{font-size:.8em;letter-spacing:.12em;text-transform:uppercase;color:#888;border-top:1px solid #ddd;padding-top:1em;margin-top:2.5em}" +
            "@media(prefers-color-scheme:dark){body{background:#121316;color:#e8e6e1}h2.page{border-color:#333}}</style></head>" +
            "<body><h1>${esc(title)}</h1>\n$body\n</body></html>")
    }
}
