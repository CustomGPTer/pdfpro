package uk.jj.pdfpro.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.bouncycastle.crypto.generators.SCrypt
import uk.jj.pdfpro.App
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * PDF Pro's own PIN or password. It locks the app (if chosen) and the encrypted vault.
 * The secret is never stored: a slow scrypt hash of it unlocks a key, and a check value
 * tells a right secret from a wrong one. A fingerprint can be added as a shortcut.
 */
object ProLock {
    private const val BIO_ALIAS = "pdfpro-fingerprint"
    private val rng = SecureRandom()
    private val p get() = App.prefs

    /** "pin", "password" or "" when none is set. */
    val kind: String get() = p.str("secretKind")
    val hasSecret: Boolean get() = kind.isNotEmpty() && p.str("secretVerifier").isNotEmpty()

    /** How the app itself locks: "off", "device" (phone screen lock) or "own" (this PIN or password). */
    var appLock: String
        get() = p.str("appLockKind", if (p.appLock) "device" else "off")
        set(v) { p.set("appLockKind", v); p.appLock = v != "off"; runCatching { uk.jj.pdfpro.QuickWidget.refresh(uk.jj.pdfpro.App.instance) } }

    val fingerprintOn: Boolean get() = p.str("bioWrapped").isNotEmpty()

    fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    /**
     * scrypt cost: 2^15 (32 MiB of memory) where the phone lets the app use enough memory, otherwise
     * 2^14 (16 MiB). Slow enough to make guessing expensive, quick enough to feel instant. The cost
     * chosen is stored with the secret, so it is always checked the same way.
     */
    private fun costForThisPhone(): Int = if (Runtime.getRuntime().maxMemory() >= 128L shl 20) 15 else 14
    private val cost: Int get() = p.int("secretCost", 15)

    fun derive(secret: String, salt: ByteArray, logN: Int = cost): ByteArray =
        SCrypt.generate(secret.toByteArray(Charsets.UTF_8), salt, 1 shl logN, 8, 1, 32)

    private fun verifier(kek: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(kek, "HmacSHA256")) }.doFinal("pdfpro-lock-v1".toByteArray())

    /** Sets a new secret. If the vault exists, its key is moved under the new secret (needs [oldKek]). Returns the new key. */
    fun setSecret(kind: String, secret: String, oldKek: ByteArray? = null): ByteArray {
        require(kind == "pin" || kind == "password")
        val salt = ByteArray(16).also(rng::nextBytes)
        // Step down if the phone can't spare the memory right now (never below 2^13, 8 MiB).
        var logN = costForThisPhone()
        var kek: ByteArray
        while (true) {
            try { kek = derive(secret, salt, logN); break } catch (oom: OutOfMemoryError) { if (logN <= 13) throw oom; logN--; System.gc() }
        }
        if (Vault.exists) Vault.rewrap(checkNotNull(oldKek) { "Enter the current PIN or password first" }, kek)
        p.set("secretKind", kind); p.set("secretSalt", b64(salt)); p.set("secretVerifier", b64(verifier(kek))); p.set("secretCost", logN)
        p.set("failedAttempts", 0); p.set("lockoutUntil", 0L)
        disableFingerprint()
        return kek
    }

    /** Remaining wait before another attempt is allowed, in milliseconds. */
    fun waitMs(): Long = (p.long("lockoutUntil") - System.currentTimeMillis()).coerceAtLeast(0L)

    /** Checks [secret]. Returns the unlocking key, or null if wrong (and counts the failure). */
    fun check(secret: String): ByteArray? {
        if (!hasSecret || waitMs() > 0) return null
        // If memory is short, free some and try once more; a second failure is reported, not counted as a wrong try.
        val kek = try { derive(secret, unb64(p.str("secretSalt"))) } catch (oom: OutOfMemoryError) {
            System.gc()
            try { derive(secret, unb64(p.str("secretSalt"))) } catch (again: OutOfMemoryError) { throw IllegalStateException("The phone is short of memory. Close some apps and try again.") }
        }
        if (MessageDigest.isEqual(verifier(kek), unb64(p.str("secretVerifier")))) {
            p.set("failedAttempts", 0); p.set("lockoutUntil", 0L)
            return kek
        }
        val n = p.int("failedAttempts") + 1
        p.set("failedAttempts", n)
        if (n >= 5) p.set("lockoutUntil", System.currentTimeMillis() + 30_000L * (1L shl (n - 5).coerceAtMost(6)))
        return null
    }

    fun clearSecret() {
        p.remove("secretKind"); p.remove("secretSalt"); p.remove("secretVerifier"); p.remove("secretCost"); disableFingerprint()
        if (appLock == "own") appLock = "off"
    }

    // ---- Fingerprint shortcut ----

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** A cipher, ready for the fingerprint prompt, that will seal [kek] when the fingerprint is accepted. */
    fun fingerprintSealCipher(): Cipher {
        val ks = keystore()
        if (ks.containsAlias(BIO_ALIAS)) ks.deleteEntry(BIO_ALIAS)
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(BIO_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true).build()
        )
        val key = gen.generateKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    fun finishFingerprintSetup(authorised: Cipher, kek: ByteArray) {
        val ct = authorised.doFinal(kek)
        p.set("bioWrapped", b64(authorised.iv + ct))
    }

    /** A cipher for the fingerprint prompt that will open the sealed key, or null if the fingerprint shortcut is gone. */
    fun fingerprintOpenCipher(): Cipher? = runCatching {
        val blob = unb64(p.str("bioWrapped"))
        val key = keystore().getKey(BIO_ALIAS, null) as SecretKey
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12)) }
    }.getOrElse { disableFingerprint(); null }

    fun openWithFingerprint(authorised: Cipher): ByteArray? = runCatching {
        val blob = unb64(p.str("bioWrapped"))
        authorised.doFinal(blob, 12, blob.size - 12)
    }.getOrNull()?.takeIf { MessageDigest.isEqual(verifier(it), unb64(p.str("secretVerifier"))) }

    fun disableFingerprint() {
        p.remove("bioWrapped")
        runCatching { keystore().deleteEntry(BIO_ALIAS) }
    }
}
