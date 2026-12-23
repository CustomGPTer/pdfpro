package uk.jj.pdfpro.extras

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uk.jj.pdfpro.App
import uk.jj.pdfpro.ui.toast
import java.io.File

/**
 * PDFs opened from Google Drive or another app through the phone's file picker are edited as a local
 * copy, and every save is written straight back to the original. No Google sign-in is involved:
 * the picker grants access to that one file.
 */
object WriteBack {
    private fun map(): JSONObject = runCatching { JSONObject(App.prefs.str("writeBack")) }.getOrDefault(JSONObject())
    /** The content digest of the original as it was when PDF Pro last read or wrote it, per local copy. */
    private fun bases(): JSONObject = runCatching { JSONObject(App.prefs.str("writeBackBase")) }.getOrDefault(JSONObject())
    private fun key(path: String) = runCatching { File(path).canonicalPath }.getOrDefault(path)

    private val lock = kotlinx.coroutines.sync.Mutex()

    fun register(path: String, uri: Uri) {
        val k = key(path)
        App.prefs.set("writeBack", map().put(k, uri.toString()).toString())
        runCatching { App.prefs.set("writeBackBase", bases().put(k, digest(File(path))).toString()) }
    }

    /**
     * Drops any link from [path] to an original elsewhere. Called whenever a file is copied in, moved
     * or deleted, so a new file that happens to reuse a name can never be saved over an old original.
     */
    fun forget(path: String) {
        val k = key(path)
        val m = map(); if (m.has(k)) { m.remove(k); App.prefs.set("writeBack", m.toString()) }
        val b = bases(); if (b.has(k)) { b.remove(k); App.prefs.set("writeBackBase", b.toString()) }
    }

    fun source(path: String): Uri? = map().optString(key(path)).takeIf { it.isNotEmpty() }?.let(Uri::parse)

    /** Where the original lives, in words: "Google Drive", "OneDrive" or the app's name. */
    fun place(uri: Uri): String = when {
        uri.authority?.contains("google.android.apps.docs") == true -> "Google Drive"
        uri.authority?.contains("microsoft.skydrive") == true -> "OneDrive"
        uri.authority?.contains("dropbox") == true -> "Dropbox"
        else -> "the original file"
    }

    private fun digest(f: File): String = f.inputStream().use { digest(it) }
    private fun digest(input: java.io.InputStream): String {
        val md = java.security.MessageDigest.getInstance("SHA-256"); val buf = ByteArray(65536)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    private fun readDigest(uri: Uri): String? = runCatching { App.instance.contentResolver.openInputStream(uri)?.use { digest(it) } }.getOrNull()

    private class Conflict : Exception()

    /**
     * Called after PDF Pro saves [path] in place. A checked snapshot is taken at once, so a later rename, move
     * or delete can't change what is written. The original is only replaced if it is still the version PDF Pro
     * last saw; the result is read back and compared before success is reported.
     */
    fun saved(path: String) {
        val uri = source(path) ?: return
        val k = key(path)
        val base = bases().optString(k).takeIf { it.isNotEmpty() }
        val snapshot = runCatching {
            File.createTempFile("writeback-", ".pdf", App.instance.cacheDir).also { tmp -> File(path).copyTo(tmp, overwrite = true); check(tmp.length() > 0) }
        }.getOrNull()
        if (snapshot == null) { App.instance.toast("Saved on this phone, but it couldn't be written back to ${place(uri)}. Use Share to send it there."); return }
        App.instance.scope.launch {
            // One write at a time, so two quick saves can't interleave in the original.
            val outcome = lock.withLock {
                withContext(Dispatchers.IO) {
                    try {
                        val expected = digest(snapshot)
                        val current = readDigest(uri)
                        if (base == null || current == null || current != base) throw Conflict()
                        // Keep the original's bytes until the new copy is confirmed, so a failed write can be undone.
                        val backup = File.createTempFile("writeback-original-", ".pdf", App.instance.cacheDir)
                        try {
                            checkNotNull(App.instance.contentResolver.openInputStream(uri)).use { i -> backup.outputStream().use { i.copyTo(it) } }
                            val first = runCatching { write(uri, snapshot, "wt") }
                            // Only a provider that refuses "wt" when opening gets "w"; any other failure is not retried.
                            val refusedMode = first.exceptionOrNull().let { it is IllegalArgumentException || it is UnsupportedOperationException || it is java.io.FileNotFoundException }
                            val written = if (first.isSuccess) readDigest(uri) == expected
                                else refusedMode && runCatching { write(uri, snapshot, "w"); readDigest(uri) == expected }.getOrDefault(false)
                            if (written) {
                                App.prefs.set("writeBackBase", bases().put(k, expected).toString())
                                "ok"
                            } else {
                                val restored = runCatching { write(uri, backup, "wt"); readDigest(uri) == base }.getOrDefault(false)
                                if (restored) "failed" else {
                                    val keep = uk.jj.pdfpro.data.Library.uniqueFile(App.outputDir(), File(path).name.removeSuffix(".pdf") + " (original before save).pdf")
                                    backup.copyTo(keep); uk.jj.pdfpro.data.Library.register(keep); "damaged:" + App.outputLocation(keep)
                                }
                            }
                        } finally { backup.delete() }
                    } catch (_: Conflict) { "conflict" }
                    catch (_: Exception) { "failed" }
                    finally { snapshot.delete() }
                }
            }
            App.instance.toast(when {
                outcome == "ok" -> "Saved back to ${place(uri)}."
                outcome == "conflict" -> if (base == null) "Saved on this phone. Open it again from ${place(uri)} to turn on saving back there." else "Saved on this phone only: the copy in ${place(uri)} changed since you opened it. Use Save a copy or Share to keep both."
                outcome.startsWith("damaged:") -> "Writing back to ${place(uri)} failed. The original's earlier content is kept in ${outcome.removePrefix("damaged:")}."
                else -> "Saved on this phone, but it couldn't be written back to ${place(uri)}. Use Share to send it there."
            })
        }
    }

    private fun write(uri: Uri, from: File, mode: String) {
        checkNotNull(App.instance.contentResolver.openOutputStream(uri, mode)).use { o -> from.inputStream().use { it.copyTo(o) } }
    }
}
