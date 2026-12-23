package uk.jj.pdfpro.pdf

import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject

/**
 * Copies pages between documents. The engine's page graft leaves out annotations, so they are copied here:
 * notes, markup, stamps, form fields (with their values) and links. Links to pages that were copied are pointed
 * at the new pages; links to pages that were left behind are dropped. Popups are recreated by viewers.
 */
object PageCopy {
    private val SKIP = setOf("P", "Parent", "Popup", "IRT", "StructParent", "Kids")

    fun copy(src: PDFDocument, pages: List<Int>, dst: PDFDocument, at: Int = -1) {
        val map = dst.newPDFGraftMap()
        val placed = ArrayList<Pair<Int, Int>>() // source page index to destination index
        var insertAt = if (at < 0) dst.countPages() else at
        for (i in pages) {
            if (i !in 0 until src.countPages()) continue
            map.graftPage(insertAt, src, i)
            placed.add(i to insertAt); insertAt++
        }
        val pageObjects = placed.associate { (s, d) -> src.findPage(s).asIndirect() to dst.findPage(d) }.filterKeys { it != 0 }
        val fields = ensureFields(dst)
        val used = existingNames(fields)
        for ((s, d) in placed) {
            val from = src.findPage(s).get("Annots")
            if (from == null || !from.isArray || from.size() == 0) continue
            val target = dst.findPage(d)
            val annots = dst.newArray()
            for (k in 0 until from.size()) {
                val a = from.get(k).resolve()
                val subtype = a.get("Subtype").asName()
                if (subtype == "Popup") continue
                val copy = dst.newDictionary()
                var keep = true
                for (key in a) {
                    val name = key.asName()
                    if (name in SKIP) continue
                    val value = a.get(key)
                    if (name == "Dest" || name == "A") {
                        val fixed = remapLink(dst, map, value, pageObjects)
                        if (fixed == null) { if (subtype == "Link") keep = false; continue }
                        copy.put(key, fixed); continue
                    }
                    copy.put(key, map.graftObject(value))
                }
                if (!keep) continue
                val widget = subtype == "Widget"
                if (widget) {
                    for (inherited in listOf("FT", "Ff", "DA", "Q", "V", "DV", "Opt", "MaxLen")) {
                        if (copy.get(inherited).let { it != null && !it.isNull }) continue
                        val v = a.getInheritable(inherited)
                        if (v != null && !v.isNull) copy.put(inherited, map.graftObject(v))
                    }
                    if (a.getInheritable("FT").asName() == "Sig") { copy.delete("V"); copy.delete("AP"); copy.delete("AS") }
                    val base = fullName(a).ifBlank { "Field" }
                    var name = base; var n = 2
                    while (name in used) name = "$base ($n)".also { n++ }
                    used.add(name); copy.put("T", name)
                }
                val ref = dst.addObject(copy)
                if (target.isIndirect) ref.put("P", target)
                annots.push(ref)
                if (widget) fields.push(ref)
            }
            if (annots.size() > 0) target.put("Annots", annots)
        }
        map.destroy()
    }

    /** Points a link at the copied page, or returns null when it targets a page that wasn't copied. */
    private fun remapLink(dst: PDFDocument, map: com.artifex.mupdf.fitz.PDFGraftMap, value: PDFObject, pages: Map<Int, PDFObject>): PDFObject? {
        val v = value.resolve()
        fun fixDest(d: PDFObject): PDFObject? {
            val dest = d.resolve()
            if (!dest.isArray || dest.size() == 0) return null // named destinations live in the source document
            val first = dest.get(0)
            if (!first.isIndirect) return map.graftObject(dest)
            val page = pages[first.asIndirect()] ?: return null
            val out = dst.newArray(); out.push(page)
            for (k in 1 until dest.size()) out.push(map.graftObject(dest.get(k)))
            return out
        }
        if (v.isArray || v.isString || v.isName) return fixDest(v)
        if (!v.isDictionary) return null
        return when (v.get("S").asName()) {
            "GoTo" -> fixDest(v.get("D"))?.let { d -> dst.newDictionary().also { it.put("S", dst.newName("GoTo")); it.put("D", d) } }
            "URI" -> map.graftObject(v)
            else -> null // other actions (scripts, launches) are not carried into a new document
        }
    }

    private fun ensureFields(dst: PDFDocument): PDFObject {
        val root = dst.trailer.get("Root")
        var form = root.get("AcroForm")
        if (form == null || !form.isDictionary) { form = dst.addObject(dst.newDictionary()); root.put("AcroForm", form) }
        var fields = form.get("Fields")
        if (fields == null || !fields.isArray) { fields = dst.newArray(); form.put("Fields", fields) }
        return fields
    }

    private fun existingNames(fields: PDFObject): MutableSet<String> {
        val out = HashSet<String>()
        for (k in 0 until fields.size()) runCatching { fields.get(k).resolve().get("T").asString() }.getOrNull()?.let { if (it.isNotEmpty()) out.add(it) }
        return out
    }

    private fun fullName(a: PDFObject): String {
        val parts = ArrayList<String>(); var o: PDFObject? = a; var guard = 0
        while (o != null && !o.isNull && guard++ < 32) { runCatching { o!!.get("T").asString() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { parts.add(0, it) }; o = o.get("Parent").takeIf { it != null && !it.isNull } }
        return parts.joinToString(".")
    }
}
