package uk.jj.pdfpro

import org.junit.Assert.assertTrue
import org.junit.Test
import uk.jj.pdfpro.security.Vault
import uk.jj.pdfpro.security.strength

class VaultFormatTest {
    @Test fun roundTripsEverySize() {
        val chunk = 1 shl 20
        val rnd = java.util.Random(7)
        for (size in listOf(0, 1, 4096, chunk - 1, chunk, chunk + 1, 3 * chunk + 5)) {
            val data = ByteArray(size).also(rnd::nextBytes)
            assertTrue("size $size", Vault.selfTest(data))
        }
    }

    @Test fun strengthWording() {
        assertTrue(strength("1234", "pin").contains("under an hour"))
        assertTrue(strength("Correct-Horse-Battery-9", "password").contains("thousands of years"))
    }
}
