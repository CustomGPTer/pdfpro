package uk.jj.pdfpro

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import uk.jj.pdfpro.pdf.Editor
import uk.jj.pdfpro.pdf.Office
import uk.jj.pdfpro.pdf.Redactor
import uk.jj.pdfpro.security.Vault
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator

class Rev3ChecksTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val root = Files.createTempDirectory("vault-test").toFile()
    private fun private() = File(root, "private").apply { mkdirs() }
    private fun write(name: String, text: String) = File(private(), name).apply { writeText(text) }

    private fun setup() { Vault.testRoot = root; Vault.testPublic = pair.public; Vault.testFailBefore = null }
    @After fun tidy() { Vault.testRoot = null; Vault.testPublic = null; Vault.testFailBefore = null; root.deleteRecursively() }

    @Test fun retryingAFailedLockKeepsEveryDocument() {
        setup()
        write("one.pdf", "first document"); write("two.pdf", "second document")
        Vault.seal()                      // control round trip
        Vault.testUnlockInto(pair.private)
        File(private(), "two.pdf").appendText(" edited")
        File(private(), "one.pdf").appendText(" edited")
        Vault.testFailBefore = { if (it.name == "two.pdf") throw java.io.IOException("No space left") }
        assertTrue(runCatching { Vault.seal() }.isFailure)
        assertTrue("Open copies must survive a failed lock", File(private(), "one.pdf").isFile && File(private(), "two.pdf").isFile)
        Vault.testFailBefore = null
        Vault.seal()                      // retry
        val back = Vault.testContents(pair.private)
        assertEquals(setOf("one.pdf", "two.pdf"), back.keys)
        assertEquals("first document edited", String(back.getValue("one.pdf")))
        assertEquals("second document edited", String(back.getValue("two.pdf")))
    }

    @Test fun dotNamedDocumentIsSealedNotDeleted() {
        setup()
        write("control.pdf", "control"); write(".notes.pdf", "notes")
        Vault.seal()
        assertEquals(setOf("control.pdf", ".notes.pdf"), Vault.testContents(pair.private).keys)
    }

    @Test fun userDeletionIsStillHonoured() {
        setup()
        write("keep.pdf", "keep"); write("gone.pdf", "gone")
        Vault.seal(); Vault.testUnlockInto(pair.private)
        File(private(), "gone.pdf").delete()
        Vault.seal()
        assertEquals(setOf("keep.pdf"), Vault.testContents(pair.private).keys)
    }

    @Test fun excelKeepsAmbiguousNumbersAsText() {
        assertNull(Office.numberCell("1,23"))
        assertNull(Office.numberCell("1.234,56"))
        assertNull(Office.numberCell("007"))
        assertEquals("1234.56", Office.numberCell("1,234.56"))
        assertEquals("1250.00", Office.numberCell("£1,250.00"))
        assertEquals("-12.5", Office.numberCell("-12.5"))
    }

    @Test fun longIdentifiersWrapInsideTheWidth() {
        val lines = Editor.wrap("ID " + "X".repeat(60) + " end", 8f) { it.length.toFloat() }
        assertTrue(lines.toString(), lines.all { it.length <= 8 })
        assertEquals("ID " + "X".repeat(60) + " end", lines.joinToString(" ").replace(Regex("(?<=X) (?=X)"), ""))
    }

    @Test fun moneyMatchesWholeAmounts() {
        val money = Redactor.PATTERNS.first { it.key == "money" }.regex
        assertEquals("£9.9", money.find("pay £9.9 now")!!.value)
        assertEquals("£1 205.55", money.find("total £1 205.55 due")!!.value)
        assertEquals("£1,250.00", money.find("£1,250.00")!!.value)
    }
}
