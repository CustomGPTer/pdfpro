package uk.jj.pdfpro.security

import org.json.JSONObject
import uk.jj.pdfpro.App
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted vault. Each document is stored as its own sealed file: a fresh AES-256 key per
 * file encrypts it in authenticated 1 MiB chunks, and that key is sealed with the vault's public
 * key. The matching private key is itself encrypted under the PIN or password.
 *
 * Because sealing needs only the public key, anything left unencrypted after a crash is sealed
 * again the next time the app starts, without asking for the PIN. Opening needs the PIN.
 *
 * While the vault is open, documents are decrypted into the app's private folder (inside the
 * app's own storage, which other apps cannot read) so the reader and tools work on them as usual.
 */
object Vault {
    private const val MAGIC = "PDFPROV1"
    private const val CHUNK = 1 shl 20
    private val rng = SecureRandom()
    private val p get() = App.prefs
    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)

    @Volatile private var privateKey: PrivateKey? = null

    // Test hooks: a folder and public key standing in for the app's storage, and a fault injected before a file is sealed.
    internal var testRoot: File? = null
    internal var testPublic: PublicKey? = null
    internal var testFailBefore: ((File) -> Unit)? = null

    val exists: Boolean get() = testPublic != null || p.str("vaultPublic").isNotEmpty()
    val isOpen: Boolean get() = privateKey != null

    private fun store() = (testRoot?.let { File(it, "vault") } ?: File(App.instance.filesDir, "vault")).apply { mkdirs() }
    private fun open() = testRoot?.let { File(it, "private").apply { mkdirs() } } ?: App.privateDir()
    private fun mapFile() = testRoot?.let { File(it, "vault-map.json") } ?: File(App.instance.noBackupFilesDir, "vault-map.json")
    /** Present while a seal has encrypted everything and is removing the open copies. */
    private fun commitFile() = testRoot?.let { File(it, "vault-commit") } ?: File(App.instance.noBackupFilesDir, "vault-commit")
    /** Files that are part-written by a save or move, never documents in their own right. */
    private fun transient(f: File) = f.name.endsWith(".part") || f.name.endsWith(".saving.pdf")

    fun count(): Int = store().listFiles { f -> f.name.endsWith(".pdfv") }?.size ?: 0

    private fun publicKey(): PublicKey = testPublic ?: KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(ProLock.unb64(p.str("vaultPublic"))))

    /** Makes a new vault whose private key is sealed under [kek]. */
    fun create(kek: ByteArray) {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072, rng) }.generateKeyPair()
        p.set("vaultPrivate", ProLock.b64(gcmSeal(kek, pair.private.encoded)))
        p.set("vaultPublic", ProLock.b64(pair.public.encoded))
        privateKey = pair.private
        writeMap(JSONObject())
    }

    /** Moves the private key from an old PIN or password to a new one. */
    fun rewrap(oldKek: ByteArray, newKek: ByteArray) {
        val raw = gcmOpen(oldKek, ProLock.unb64(p.str("vaultPrivate")))
        p.set("vaultPrivate", ProLock.b64(gcmSeal(newKek, raw)))
    }

    /** Opens the vault with [kek] and decrypts every document into the private folder. */
    @Synchronized
    fun unlock(kek: ByteArray, progress: (Int, Int) -> Unit = { _, _ -> }) {
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(gcmOpen(kek, ProLock.unb64(p.str("vaultPrivate")))))
        // Anything still unencrypted from before goes back in first. If that can't finish (for example the
        // phone is full), the open copies are still the working documents, so carry on using them.
        if (runCatching { seal() }.isFailure && open().listFiles { f -> f.isFile && !transient(f) }.orEmpty().isNotEmpty()) { privateKey = key; return }
        val files = store().listFiles { f -> f.name.endsWith(".pdfv") }.orEmpty().sortedBy { it.name }
        val map = JSONObject()
        files.forEachIndexed { i, f ->
            val id = f.name.removeSuffix(".pdfv")
            var out: File? = null
            runCatching {
                val meta = f.inputStream().buffered().use { input -> decrypt(input, key, null) }
                val name = uniqueName(meta.optString("name", "$id.pdf"))
                out = File(open(), name)
                f.inputStream().buffered().use { input -> out!!.outputStream().use { o -> decrypt(input, key, o) } }
                map.put(id, JSONObject().put("name", name).put("size", out!!.length()).put("mtime", out!!.lastModified()))
                // Written after every document, so if the app stops part way through, the next seal
                // knows which open copies belong to which sealed file and makes no duplicates.
                writeMap(map)
            }.onFailure { out?.delete() } // a file that can't be read stays sealed as it is
            progress(i + 1, files.size)
        }
        writeMap(map)
        privateKey = key
    }

    /** True when [kek] opens this vault. Used to confirm the PIN or password before destructive actions. */
    fun verify(kek: ByteArray): Boolean = runCatching { gcmOpen(kek, ProLock.unb64(p.str("vaultPrivate"))); true }.getOrDefault(false)

    /**
     * Forgets the key first, so the vault always needs the PIN again, then seals the private folder.
     * If sealing fails the open copies are kept and sealing is retried later; the error is passed on.
     */
    @Synchronized
    fun lock() { privateKey = null; seal() }

    /**
     * Encrypts anything new or changed in the private folder, removes sealed copies of documents
     * that were moved out or deleted, then deletes the unencrypted copies. Needs only the public key.
     */
    @Synchronized
    fun seal() {
        if (!exists) return
        // Every document is sealed and checked before any open copy is removed, and each step is
        // recorded, so a failed or interrupted lock can be retried without losing a document.
        val plain = open().listFiles { f -> f.isFile && !transient(f) }.orEmpty()
        val map = readMap()
        val finishing = commitFile().isFile
        val pub = publicKey()
        val working = JSONObject(map.toString())
        val sealedNow = JSONObject()
        for (f in plain) {
            val id = working.keys().asSequence().firstOrNull { working.getJSONObject(it).optString("name") == f.name }
            val known = id?.let { working.getJSONObject(it) }
            val unchanged = known != null && known.optLong("size") == f.length() && known.optLong("mtime") == f.lastModified() && File(store(), "$id.pdfv").isFile
            val target = id ?: newId()
            if (!unchanged) {
                testFailBefore?.invoke(f)
                val size = f.length(); val mtime = f.lastModified()
                val tmp = File(store(), "$target.part")
                try {
                    java.io.FileOutputStream(tmp).use { fo -> val o = fo.buffered(); f.inputStream().buffered().use { i -> encrypt(i, o, pub, JSONObject().put("name", f.name).put("added", System.currentTimeMillis())) }; o.flush(); fo.fd.sync() }
                    check(f.length() == size && f.lastModified() == mtime) { "${f.name} changed while it was being sealed" }
                    verifySealed(tmp, size)
                    java.nio.file.Files.move(tmp.toPath(), File(store(), "$target.pdfv").toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally { tmp.delete() }
            }
            val entry = JSONObject().put("name", f.name).put("size", f.length()).put("mtime", f.lastModified())
            working.put(target, entry); sealedNow.put(target, entry)
            writeMap(working)
        }
        // Everything open is sealed. Only documents missing before this seal began were moved out or deleted
        // by the user; when finishing an interrupted seal, missing copies were removed by that seal instead.
        val removed = if (finishing) emptyList() else map.keys().asSequence().filter { !sealedNow.has(it) }.toList()
        writeMap(sealedNow)
        java.io.FileOutputStream(commitFile()).use { it.write(1); it.fd.sync() }
        for (id in removed) File(store(), "$id.pdfv").delete()
        for (f in plain) f.delete()
        open().listFiles()?.forEach { it.deleteRecursively() }
        writeMap(JSONObject())
        commitFile().delete()
        store().listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    /** Reads back a sealed file's structure and checks it holds exactly [plainSize] bytes in complete chunks. */
    private fun verifySealed(file: File, plainSize: Long) {
        DataInputStream(file.inputStream().buffered()).use { inp ->
            val magic = ByteArray(8).also { inp.readFully(it) }
            check(String(magic, Charsets.US_ASCII) == MAGIC) { "Sealed file check failed" }
            inp.skipBytes(inp.readUnsignedShort()); inp.skipBytes(12)
            var index = 0L; var total = 0L
            while (true) {
                val len = inp.readInt(); val last = inp.readBoolean()
                check(len in 16..(CHUNK + 16)) { "Sealed file check failed" }
                check(inp.skipBytes(len) == len) { "Sealed file check failed" }
                if (index > 0) total += len - 16
                index++
                if (last) break
            }
            check(inp.read() == -1 && index >= 2 && total == plainSize) { "Sealed file check failed" }
        }
    }

    /** Seals leftovers after the app restarted, unless the vault has since been opened. */
    @Synchronized
    fun sealIfClosed() { if (!isOpen) seal() }

    /** Wipes the vault entirely: every sealed document and the keys. */
    @Synchronized
    fun destroy() {
        privateKey = null
        store().deleteRecursively(); open().listFiles()?.forEach { it.deleteRecursively() }; mapFile().delete()
        p.remove("vaultPublic"); p.remove("vaultPrivate")
    }

    // ---- File format ----

    private fun encrypt(input: InputStream, output: OutputStream, pub: PublicKey, meta: JSONObject) {
        val fileKey = ByteArray(32).also(rng::nextBytes)
        val wrapped = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply { init(Cipher.ENCRYPT_MODE, pub, oaep) }.doFinal(fileKey)
        val base = ByteArray(12).also(rng::nextBytes)
        val out = DataOutputStream(output)
        out.write(MAGIC.toByteArray(Charsets.US_ASCII))
        out.writeShort(wrapped.size); out.write(wrapped); out.write(base)
        val key = SecretKeySpec(fileKey, "AES")
        // Chunk 0 holds the name and date; the document follows in 1 MiB chunks.
        var index = 0L
        fun chunk(data: ByteArray, len: Int, last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(base, index))); updateAAD(aad(index, last)) }
            val ct = c.doFinal(data, 0, len)
            out.writeInt(ct.size); out.writeBoolean(last); out.write(ct)
            index++
        }
        val m = meta.toString().toByteArray()
        chunk(m, m.size, false)
        val buf = ByteArray(CHUNK)
        var pending = readFully(input, buf)
        while (true) {
            val next = ByteArray(CHUNK)
            val n = if (pending == CHUNK) readFully(input, next) else 0
            val last = n <= 0
            chunk(buf, pending, last)
            if (last) break
            System.arraycopy(next, 0, buf, 0, n); pending = n
        }
        out.flush()
        fileKey.fill(0)
    }

    /** Decrypts a sealed file. With [output] null, returns only the name and date; otherwise writes the document. */
    private fun decrypt(input: InputStream, key: PrivateKey, output: OutputStream?): JSONObject {
        val inp = DataInputStream(input)
        val magic = ByteArray(8).also { inp.readFully(it) }
        check(String(magic, Charsets.US_ASCII) == MAGIC) { "Not a vault file" }
        val wrapped = ByteArray(inp.readUnsignedShort()).also { inp.readFully(it) }
        val base = ByteArray(12).also { inp.readFully(it) }
        val fileKey = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply { init(Cipher.DECRYPT_MODE, key, oaep) }.doFinal(wrapped)
        val k = SecretKeySpec(fileKey, "AES")
        var index = 0L
        var meta = JSONObject()
        while (true) {
            val len = inp.readInt(); val last = inp.readBoolean()
            check(len in 16..(CHUNK + 16)) { "Damaged vault file" }
            val ct = ByteArray(len).also { inp.readFully(it) }
            val pt = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, nonce(base, index))); updateAAD(aad(index, last)) }.doFinal(ct)
            if (index == 0L) { meta = JSONObject(String(pt)); if (output == null) return meta }
            else output?.write(pt)
            index++
            if (last) break
        }
        check(index >= 2) { "Damaged vault file" }
        return meta
    }

    private fun nonce(base: ByteArray, index: Long) = base.copyOf().also { n -> for (i in 0 until 8) n[4 + i] = (n[4 + i].toInt() xor (index ushr (8 * (7 - i))).toInt()).toByte() }
    private fun aad(index: Long, last: Boolean) = java.nio.ByteBuffer.allocate(9).putLong(index).put(if (last) 1 else 0).array()

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) { val n = input.read(buf, total, buf.size - total); if (n < 0) break; total += n }
        return total
    }

    private fun gcmSeal(key: ByteArray, data: ByteArray): ByteArray {
        val iv = ByteArray(12).also(rng::nextBytes)
        return iv + Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }.doFinal(data)
    }

    private fun gcmOpen(key: ByteArray, blob: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, 12)) }.doFinal(blob, 12, blob.size - 12)

    private fun newId(): String = ByteArray(9).also(rng::nextBytes).joinToString("") { "%02x".format(it) }
    private fun uniqueName(name: String): String {
        val clean = name.replace('/', '-').ifBlank { "Document.pdf" }
        if (!File(open(), clean).exists()) return clean
        val stem = clean.removeSuffix(".pdf"); var i = 2
        while (File(open(), "$stem ($i).pdf").exists()) i++
        return "$stem ($i).pdf"
    }
    private fun readMap(): JSONObject = runCatching { JSONObject(mapFile().readText()) }.getOrDefault(JSONObject())
    private fun writeMap(m: JSONObject) { mapFile().writeText(m.toString()) }

    /** For tests: every sealed document's name and bytes, opened with [key]. */
    internal fun testContents(key: PrivateKey): Map<String, ByteArray> = store().listFiles { f -> f.name.endsWith(".pdfv") }.orEmpty().associate { f ->
        val meta = f.inputStream().buffered().use { decrypt(it, key, null) }
        meta.optString("name") to java.io.ByteArrayOutputStream().also { o -> f.inputStream().buffered().use { decrypt(it, key, o) } }.toByteArray()
    }
    internal fun testUnlockInto(key: PrivateKey) {
        val map = JSONObject()
        for (f in store().listFiles { x -> x.name.endsWith(".pdfv") }.orEmpty()) {
            val meta = f.inputStream().buffered().use { decrypt(it, key, null) }
            val out = File(open(), meta.optString("name")); f.inputStream().buffered().use { i -> out.outputStream().use { o -> decrypt(i, key, o) } }
            map.put(f.name.removeSuffix(".pdfv"), JSONObject().put("name", out.name).put("size", out.length()).put("mtime", out.lastModified()))
        }
        writeMap(map)
    }

    /** For tests: round-trips data through the file format. */
    internal fun selfTest(data: ByteArray): Boolean {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val sealed = java.io.ByteArrayOutputStream().also { encrypt(data.inputStream(), it, pair.public, JSONObject().put("name", "t.pdf")) }.toByteArray()
        val back = java.io.ByteArrayOutputStream().also { decrypt(sealed.inputStream(), pair.private, it) }.toByteArray()
        return back.contentEquals(data)
    }
}
