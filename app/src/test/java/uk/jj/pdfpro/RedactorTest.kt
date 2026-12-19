package uk.jj.pdfpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.jj.pdfpro.forms.Autofill
import uk.jj.pdfpro.pdf.Redactor

class RedactorTest {
    private fun hits(key: String, text: String) = Redactor.PATTERNS.first { it.key == key }.let { p -> p.regex.findAll(text).map { it.value }.filter(p.check).toList() }

    @Test fun patterns() {
        assertEquals(listOf("jon.smith@example.co.uk"), hits("email", "Contact jon.smith@example.co.uk today"))
        assertEquals(1, hits("phone", "Call 07700 900123 or").size)
        assertEquals(1, hits("phone", "Office: +44 161 496 0000.").size)
        assertEquals(1, hits("phone", "Ring (0161) 496 0000 today").size)
        assertEquals(1, hits("phone", "Ring (01632) 960123 today").size)
        assertEquals(listOf("M5 4WT"), hits("postcode", "Salford M5 4WT, UK"))
        assertEquals(1, hits("ni", "NI: JT 12 34 56 C").size)
        assertTrue(hits("card", "Card 4111 1111 1111 1111 exp").isNotEmpty())
        assertTrue(hits("card", "Ref 1234 5678 9012 3456").isEmpty())
        assertEquals(listOf("£1,250.00"), hits("money", "Total £1,250.00 due"))
        assertTrue(Redactor.luhn("4111111111111111")); assertFalse(Redactor.luhn("4111111111111112"))
    }

    @Test fun formLabels() {
        assertEquals("postcode", Autofill.match("Post code:")?.key)
        assertEquals("first", Autofill.match("First name")?.key)
        assertEquals("last", Autofill.match("Surname")?.key)
        assertEquals("full", Autofill.match("Name")?.key)
        assertEquals("email", Autofill.match("E-mail address")?.key)
        assertEquals("dob", Autofill.match("Date of birth (DD/MM/YYYY)")?.key)
        assertEquals(null, Autofill.match("Signature"))
    }
}
