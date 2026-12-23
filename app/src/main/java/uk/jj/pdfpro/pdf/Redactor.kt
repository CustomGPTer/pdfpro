package uk.jj.pdfpro.pdf

/**
 * Finds personal details on a page by pattern, for marking up as redactions. Matching runs over
 * each page's text with the position of every character kept, so a match becomes exact boxes.
 */
object Redactor {
    class Pattern(val key: String, val label: String, val regex: Regex, val check: (String) -> Boolean = { true })

    val PATTERNS = listOf(
        Pattern("email", "Email addresses", Regex("""[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")),
        Pattern("phone", "Phone numbers (UK)", Regex("""(?<![\d+])(?:\+44\s?\(?0?\)?\s?|\(?0)(?:\d\)?[\s-]?){9,10}(?!\d)""")),
        Pattern("postcode", "Postcodes (UK)", Regex("""\b(?:GIR ?0AA|[A-PR-UWYZ][A-HK-Y]?\d[A-HJKPS-UW\d]? ?\d[ABD-HJLNP-UW-Z]{2})\b""", RegexOption.IGNORE_CASE)),
        Pattern("ni", "National Insurance numbers", Regex("""\b(?!BG|GB|NK|KN|TN|NT|ZZ)[A-CEGHJ-PR-TW-Z][A-CEGHJ-NPR-TW-Z] ?\d{2} ?\d{2} ?\d{2} ?[A-D]\b""", RegexOption.IGNORE_CASE)),
        Pattern("card", "Bank card numbers", Regex("""(?<!\d)(?:\d[ -]?){12,18}\d(?!\d)"""), ::luhn),
        Pattern("sortcode", "Sort codes and account numbers", Regex("""\b\d{2}-\d{2}-\d{2}\b|\b(?<!\d)\d{8}(?!\d)\b""")),
        Pattern("date", "Dates", Regex("""\b\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4}\b|\b\d{1,2}(?:st|nd|rd|th)? (?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]* \d{4}\b""", RegexOption.IGNORE_CASE)),
        Pattern("money", "Amounts of money", Regex("""[£$€][ \u00A0]?\d{1,3}(?:[,\u00A0\u202F ]\d{3})+(?:\.\d+)?(?!\d)|[£$€][ \u00A0]?\d+(?:\.\d+)?(?!\d)""")),
        Pattern("url", "Web addresses", Regex("""\bhttps?://\S+|\bwww\.\S+""", RegexOption.IGNORE_CASE)),
    )

    fun luhn(raw: String): Boolean {
        val digits = raw.filter(Char::isDigit)
        if (digits.length !in 13..19) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c -> var d = c - '0'; if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }; sum += d }
        return sum % 10 == 0
    }

    /** Text found on [page] by the chosen patterns (and any plain [words]); each hit is its text and character boxes. */
    fun find(d: PdfDoc, page: Int, keys: Set<String>, words: List<String>): List<Pair<String, List<FloatArray>>> {
        val chars = ArrayList<FloatArray?>()
        val text = buildString {
            for (block in d.text(page).blocks) {
                for (line in block.lines ?: continue) {
                    for (c in line.chars ?: continue) {
                        appendCodePoint(c.c)
                        repeat(Character.charCount(c.c)) { chars.add(c.quad.toArray()) }
                    }
                    append('\n'); chars.add(null)
                }
            }
        }
        val out = ArrayList<Pair<String, List<FloatArray>>>()
        fun add(range: IntRange) {
            val quads = range.mapNotNull { chars.getOrNull(it) }
            if (quads.isNotEmpty()) out.add(text.substring(range) to quads)
        }
        for (p in PATTERNS.filter { it.key in keys }) for (m in p.regex.findAll(text)) if (p.check(m.value)) add(m.range)
        for (w in words.map { it.trim() }.filter { it.isNotEmpty() }) {
            // A single letter in an alphabetic script only matches as a whole word; other single characters (such as 王) match anywhere.
            val whole = w.codePointCount(0, w.length) == 1 && Character.isLetterOrDigit(w.codePointAt(0)) && Character.UnicodeScript.of(w.codePointAt(0)) in setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK, Character.UnicodeScript.COMMON)
            var at = text.indexOf(w, ignoreCase = true)
            while (at >= 0) {
                val end = at + w.length
                val alone = !whole || ((at == 0 || !Character.isLetterOrDigit(text[at - 1])) && (end >= text.length || !Character.isLetterOrDigit(text[end])))
                if (alone) add(at until end)
                at = text.indexOf(w, end, ignoreCase = true)
            }
        }
        return out
    }
}
