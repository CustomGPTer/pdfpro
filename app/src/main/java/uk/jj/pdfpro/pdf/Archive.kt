package uk.jj.pdfpro.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDOutputIntent
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import uk.jj.pdfpro.App
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Makes a PDF/A-2b archive copy. Every font must be built into the file. The standard PDF fonts
 * (Helvetica, Times and Courier, which PDF Pro's own notes and fields use too) are replaced with the
 * bundled Liberation fonts, which have the same letter widths, so nothing moves on the page. Any other
 * font that isn't built in can't be fixed without the original, so the copy is refused. It removes what PDF/A forbids
 * (encryption, JavaScript, attached files, launch actions), makes comments printable, and adds the
 * sRGB colour profile and the matching XMP metadata that identify the file as PDF/A-2b.
 */
object Archive {
    fun toPdfA(input: String, out: String, password: String?) {
        val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(App.instance.cacheDir)
        PDDocument.load(File(input), password.orEmpty(), memory).use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true

            val missing = sortedSetOf<String>()
            val seen = HashSet<Any>()
            val standIns = HashMap<String, com.tom_roush.pdfbox.pdmodel.font.PDFont>()
            // [rendered] false is for the form's default fonts, which only matter if a viewer redraws a field:
            // they get stand-ins where possible but don't stop the copy.
            fun scan(res: PDResources?, depth: Int, rendered: Boolean = true) {
                if (res == null || depth > 6 || !seen.add(res.cosObject)) return
                for (name in res.fontNames) runCatching { res.getFont(name) }.getOrNull()?.let { f ->
                    val standIn = if (!f.isEmbedded) standIn(doc, f, standIns) else null
                    if (standIn != null) res.put(name, standIn)
                    else if (rendered && !f.isEmbedded && f.cosObject.getNameAsString(COSName.SUBTYPE) != "Type3") missing.add(f.name ?: name.name)
                    // PDF/A wants an explicit CIDToGIDMap on TrueType CID fonts. Leaving it out means
                    // Identity, so writing Identity changes nothing in how the text looks.
                    (f as? com.tom_roush.pdfbox.pdmodel.font.PDType0Font)?.descendantFont?.cosObject?.let { cid ->
                        if (cid.getNameAsString(COSName.SUBTYPE) == "CIDFontType2" && !cid.containsKey(COSName.CID_TO_GID_MAP))
                            cid.setItem(COSName.CID_TO_GID_MAP, COSName.IDENTITY)
                    }
                }
                for (name in res.xObjectNames) (runCatching { res.getXObject(name) }.getOrNull() as? PDFormXObject)?.let { scan(it.resources, depth + 1) }
            }
            // The form comes first: reading it can make missing field appearances, and those need
            // checking for fonts too, with the pages below.
            doc.documentCatalog.acroForm?.let { form ->
                scan(form.defaultResources, 1, rendered = false)
                // PDF/A doesn't allow viewers to be asked to redraw fields.
                form.cosObject.removeItem(COSName.getPDFName("NeedAppearances"))
            }
            for (page in doc.pages) {
                scan(page.resources, 0)
                for (a in runCatching { page.annotations }.getOrDefault(emptyList())) {
                    val ap = a.appearance ?: continue
                    // Every appearance (normal, rollover, down, and each on/off state) is scanned.
                    for (entry in listOfNotNull(ap.normalAppearance, ap.rolloverAppearance, ap.downAppearance)) {
                        if (entry.isStream) scan(entry.appearanceStream?.resources, 1)
                        else entry.subDictionary?.values?.forEach { scan(it.resources, 1) }
                    }
                }
            }
            require(missing.isEmpty()) {
                "These fonts aren't built into the PDF, so it can't be made into PDF/A: ${missing.take(6).joinToString(", ")}" +
                    (if (missing.size > 6) " and ${missing.size - 6} more" else "") + ". Print it to PDF again with fonts embedded, then try once more."
            }

            val catalog = doc.documentCatalog
            val cos = catalog.cosObject
            val open = cos.getDictionaryObject(COSName.OPEN_ACTION) as? com.tom_roush.pdfbox.cos.COSDictionary
            if (open?.getNameAsString(COSName.S) in setOf("JavaScript", "Launch")) cos.removeItem(COSName.OPEN_ACTION)
            cos.removeItem(COSName.AA)
            (cos.getDictionaryObject(COSName.NAMES) as? com.tom_roush.pdfbox.cos.COSDictionary)?.let { names ->
                names.removeItem(COSName.JAVA_SCRIPT); names.removeItem(COSName.EMBEDDED_FILES)
            }
            for (page in doc.pages) {
                page.cosObject.removeItem(COSName.AA)
                for (a in runCatching { page.annotations }.getOrDefault(emptyList())) {
                    if (a.subtype == "Popup") continue
                    a.isPrinted = true; a.isHidden = false; a.isInvisible = false; a.isNoView = false
                    a.cosObject.removeItem(COSName.AA)
                }
            }

            // Colour profile.
            val icc = App.instance.assets.open("sRGB-v2-micro.icc").use { it.readBytes() }
            val intent = PDOutputIntent(doc, icc.inputStream())
            intent.info = "sRGB IEC61966-2.1"; intent.outputCondition = "sRGB IEC61966-2.1"
            intent.outputConditionIdentifier = "sRGB IEC61966-2.1"; intent.registryName = "http://www.color.org"
            catalog.outputIntents = listOf(intent)

            // Document information and the matching XMP metadata.
            val info = doc.documentInformation
            val now = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            val title = info.title?.takeIf { it.isNotBlank() } ?: File(input).name.removeSuffix(".pdf")
            info.title = title; info.producer = "PDF Pro"; info.modificationDate = now
            if (info.creationDate == null) info.creationDate = now
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val created = iso.format(info.creationDate.time); val modified = iso.format(now.time)
            fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val xmp = """<?xpacket begin="${'\uFEFF'}" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/"><pdfaid:part>2</pdfaid:part><pdfaid:conformance>B</pdfaid:conformance></rdf:Description>
<rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:format>application/pdf</dc:format><dc:title><rdf:Alt><rdf:li xml:lang="x-default">${esc(title)}</rdf:li></rdf:Alt></dc:title></rdf:Description>
<rdf:Description rdf:about="" xmlns:xmp="http://ns.adobe.com/xap/1.0/"><xmp:CreateDate>$created</xmp:CreateDate><xmp:ModifyDate>$modified</xmp:ModifyDate></rdf:Description>
<rdf:Description rdf:about="" xmlns:pdf="http://ns.adobe.com/pdf/1.3/"><pdf:Producer>PDF Pro</pdf:Producer></rdf:Description>
</rdf:RDF></x:xmpmeta>
<?xpacket end="w"?>"""
            // Keep only what the XMP above mirrors, so the two never disagree.
            info.author = null; info.subject = null; info.keywords = null; info.creator = null
            val meta = PDMetadata(doc); meta.importXMPMetadata(xmp.toByteArray(Charsets.UTF_8)); catalog.metadata = meta

            doc.version = 1.7f
            val tmp = File("$out.part")
            // [out] may be a staging file the caller already created, so replace it rather than fail.
            try { doc.save(tmp); check(tmp.length() > 0); java.nio.file.Files.move(tmp.toPath(), File(out).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) } finally { tmp.delete() }
        }
    }

    /** Bundled Liberation stand-ins for the standard PDF fonts: the same widths, so text stays where it was. */
    private fun standIn(doc: PDDocument, f: com.tom_roush.pdfbox.pdmodel.font.PDFont, cache: HashMap<String, com.tom_roush.pdfbox.pdmodel.font.PDFont>): com.tom_roush.pdfbox.pdmodel.font.PDFont? {
        val simple = f as? com.tom_roush.pdfbox.pdmodel.font.PDSimpleFont ?: return null
        if (f.cosObject.getNameAsString(COSName.SUBTYPE) !in setOf("Type1", "TrueType", "MMType1")) return null
        val base = (f.name ?: return null).substringAfter('+').replace(" ", "").replace(",", "-")
        val family = when {
            base.startsWith("Helvetica", true) || base.startsWith("Arial", true) || base.equals("Helv", true) -> "Sans"
            base.startsWith("Times", true) || base.equals("TiRo", true) -> "Serif"
            base.startsWith("Courier", true) || base.equals("Cour", true) -> "Mono"
            else -> return null
        }
        val lower = base.lowercase()
        val bold = "bold" in lower
        val italic = "italic" in lower || "oblique" in lower
        val style = when { bold && italic -> "BoldItalic"; bold -> "Bold"; italic -> "Italic"; else -> "Regular" }
        val encoding = simple.encoding ?: com.tom_roush.pdfbox.pdmodel.font.encoding.WinAnsiEncoding.INSTANCE
        // A font whose encoding was built from its own glyph list can't be re-encoded safely.
        if (encoding is com.tom_roush.pdfbox.pdmodel.font.encoding.BuiltInEncoding) return null
        val key = "$family-$style-${System.identityHashCode(encoding)}"
        cache[key]?.let { return it }
        return runCatching {
            App.instance.assets.open("fonts/Liberation$family-$style.ttf").use { input ->
                com.tom_roush.pdfbox.pdmodel.font.PDTrueTypeFont.load(doc, input, encoding)
            }
        }.getOrNull()?.also { cache[key] = it }
    }
}
