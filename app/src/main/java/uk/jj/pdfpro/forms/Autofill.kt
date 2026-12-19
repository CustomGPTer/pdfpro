package uk.jj.pdfpro.forms

import android.graphics.RectF
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import uk.jj.pdfpro.App
import uk.jj.pdfpro.pdf.Editor
import uk.jj.pdfpro.pdf.PdfDoc
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * "My details" for filling forms. Kept on this phone only, encrypted with a key held in the
 * phone's secure hardware, and used only when the user presses Fill from my details.
 */
object Autofill {
    class Item(val key: String, val label: String, val words: List<String>)

    val ITEMS = listOf(
        Item("title", "Title", listOf("title", "salutation", "mr/mrs", "prefix")),
        Item("first", "First name", listOf("first name", "forename", "given name", "firstname", "christian name")),
        Item("last", "Surname", listOf("surname", "last name", "family name", "lastname")),
        Item("full", "Full name", listOf("full name", "name", "your name", "print name", "applicant")),
        Item("email", "Email", listOf("email", "e-mail")),
        Item("phone", "Phone", listOf("phone", "telephone", "mobile", "tel", "contact number")),
        Item("address1", "Address line 1", listOf("address line 1", "address 1", "street", "address", "house")),
        Item("address2", "Address line 2", listOf("address line 2", "address 2")),
        Item("town", "Town or city", listOf("town", "city", "locality")),
        Item("county", "County", listOf("county", "region", "state")),
        Item("postcode", "Postcode", listOf("postcode", "post code", "postal code", "zip")),
        Item("country", "Country", listOf("country", "nationality")),
        Item("dob", "Date of birth", listOf("date of birth", "dob", "birth date")),
        Item("company", "Company", listOf("company", "organisation", "organization", "employer", "business")),
        Item("job", "Job title", listOf("job title", "position", "occupation", "role")),
    )

    private const val ALIAS = "pdfpro-details"
    private fun file() = File(App.instance.filesDir, "details.bin")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return gen.generateKey()
    }

    fun load(): Map<String, String> = runCatching {
        val blob = file().readBytes()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12)) }
        val o = JSONObject(String(c.doFinal(blob, 12, blob.size - 12)))
        o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.isNotBlank() }
    }.getOrDefault(emptyMap())

    fun save(values: Map<String, String>) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = c.doFinal(JSONObject(values.filterValues { it.isNotBlank() }).toString().toByteArray())
        val tmp = File(file().path + ".part"); tmp.writeBytes(c.iv + ct); tmp.renameTo(file())
    }

    fun clear() { file().delete() }

    /** The detail that best fits a field's label or name, or null. Longer, more specific words win. */
    fun match(label: String): Item? {
        val l = label.lowercase().replace('_', ' ').replace(Regex("[^a-z0-9/ -]"), " ").replace(Regex("\\s+"), " ").trim()
        if (l.isEmpty()) return null
        // General words like "name" or "address" lose to anything more specific in the same label.
        val weak = setOf("name", "address", "title", "house", "street", "state", "role", "position", "region")
        var best: Item? = null; var bestScore = Int.MIN_VALUE
        for (item in ITEMS) for (w in item.words) {
            if (!(l == w || Regex("(^|[^a-z])" + Regex.escape(w) + "($|[^a-z])").containsMatchIn(l))) continue
            val score = w.length - if (w in weak) 10 else 0
            if (score > bestScore) { best = item; bestScore = score }
        }
        return best
    }

    /** Value for an item, composing full name from first and last names when only those are saved. */
    fun value(item: Item, details: Map<String, String>): String? = details[item.key] ?: when (item.key) {
        "full" -> listOfNotNull(details["first"], details["last"]).joinToString(" ").ifBlank { null }
        else -> null
    }

    class Proposal(val page: Int, val index: Int, val label: String, val item: Item, val value: String)

    /** Empty text fields in the document that a saved detail fits. Runs on the reader thread. */
    fun proposals(d: PdfDoc, details: Map<String, String>): List<Proposal> = buildList {
        for (p in 0 until d.pageCount) for (w in d.widgets(p)) {
            if (w.kind != "text" || w.readOnly || w.value.isNotBlank()) continue
            val item = match(w.label) ?: continue
            val v = value(item, details) ?: continue
            add(Proposal(p, w.index, w.label.ifBlank { item.label }, item, v))
        }
    }

    class Blank(val page: Int, val rect: RectF, val label: String)

    /**
     * Finds places on a flat (non-fillable) form where something should be written: runs of
     * underscores or dot leaders. The words just before each gap become the field's label.
     */
    fun findBlanks(d: PdfDoc, page: Int): List<Blank> {
        val existing = d.widgets(page).map { it.rect }
        val out = ArrayList<Blank>()
        for (block in d.text(page).blocks) for (line in block.lines ?: continue) {
            val chars = line.chars ?: continue
            var i = 0
            var from = 0 // where the words for the next blank start: after the previous blank on the line
            while (i < chars.size) {
                val c = chars[i].c
                if (c == '_'.code || c == '.'.code || c == 0x2026) {
                    var j = i
                    while (j + 1 < chars.size && (chars[j + 1].c == c || (c == '.'.code && chars[j + 1].c == ' '.code))) j++
                    val run = j - i + 1
                    if ((c == '_'.code && run >= 4) || (c != '_'.code && run >= 6)) {
                        val a = chars[i].quad; val b = chars[j].quad
                        val h = (line.bbox.y1 - line.bbox.y0).coerceAtLeast(10f)
                        val rect = RectF(a.ul_x, line.bbox.y1 - h * 1.25f, b.ur_x, line.bbox.y1 + 1f)
                        val label = buildString { for (k in from until i) appendCodePoint(chars[k].c) }.trim().trimEnd(':', ' ', '.', '_').takeLast(40).trim()
                        if (existing.none { RectF.intersects(it, rect) } && rect.width() > 20f) out.add(Blank(page, rect, label))
                        from = j + 1
                    }
                    i = j + 1
                } else i++
            }
        }
        return out
    }

    fun addFields(d: PdfDoc, blanks: List<Blank>): Int = blanks.count { Editor.addTextField(d, it.page, it.rect, false, it.label) }
}
