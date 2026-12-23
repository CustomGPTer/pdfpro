package uk.jj.pdfpro.pdf

import org.json.JSONObject
import uk.jj.pdfpro.App
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Keeps earlier copies of a PDF each time PDF Pro saves over it, so any save can be undone later,
 * even after the document has been closed. Copies live inside the app's private storage.
 */
object VersionHistory {
    class Version(val file: File, val savedAt: Long, val size: Long, val label: String)

    private fun root() = File(App.instance.filesDir, "versions").apply { mkdirs() }

    private fun key(path: String): String {
        val canonical = runCatching { File(path).canonicalPath }.getOrDefault(path)
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun dirFor(path: String) = File(root(), key(path))

    val enabled: Boolean get() = App.prefs.bool("versionHistory", true)
    val perDocument: Int get() = App.prefs.int("versionsPerDocument", 20)

    /** Called just before [target] is replaced by a newer save. Never throws: a failed copy must not block the save. */
    fun keep(target: File, label: String = "Before save") {
        // Vault documents get no plain copies outside the vault.
        if (!enabled || !target.isFile || target.length() == 0L || isPrivate(target.path)) return
        runCatching {
            val dir = dirFor(target.path).apply { mkdirs() }
            val existing = list(target.path)
            // Skip if the newest copy is the same bytes (for example two saves with nothing changed in between).
            existing.firstOrNull()?.let { last -> if (last.size == target.length() && sameBytes(last.file, target)) return }
            val now = System.currentTimeMillis()
            val copy = File(dir, "$now.pdf")
            val tmp = File(dir, "$now.part")
            target.copyTo(tmp, overwrite = true)
            Files.move(tmp.toPath(), copy.toPath(), StandardCopyOption.ATOMIC_MOVE)
            File(dir, "$now.json").writeText(JSONObject().put("label", label).put("path", target.absolutePath).put("name", target.name).toString())
            File(dir, "document.txt").writeText(target.absolutePath)
            prune(target.path)
            pruneTotal()
        }
    }

    /** Earlier copies of the document at [path], newest first. */
    fun list(path: String): List<Version> {
        val dir = dirFor(path)
        return (dir.listFiles { f -> f.name.endsWith(".pdf") } ?: emptyArray()).mapNotNull { f ->
            val at = f.name.removeSuffix(".pdf").toLongOrNull() ?: return@mapNotNull null
            val label = runCatching { JSONObject(File(dir, "$at.json").readText()).optString("label", "Before save") }.getOrDefault("Before save")
            Version(f, at, f.length(), label)
        }.sortedByDescending { it.savedAt }
    }

    /**
     * Puts [version] back in place of the document at [path]. The current file is kept as a version
     * first, so a restore can itself be undone.
     */
    fun restore(path: String, version: Version) {
        val target = File(path)
        val tmp = File(target.parentFile, ".pdfpro-restore-${System.currentTimeMillis()}.part")
        try {
            // Stage the chosen version first: keeping the current file can prune the oldest copy, which may be this one.
            version.file.copyTo(tmp, overwrite = true)
            check(tmp.length() > 0 && tmp.length() == version.size) { "The saved version could not be copied" }
            java.io.RandomAccessFile(tmp, "rw").use { it.fd.sync() }
            keep(target, "Before restoring an earlier version")
            if (enabled && !isPrivate(target.path) && list(path).none { it.size == target.length() && sameBytes(it.file, target) })
                throw IllegalStateException("The current version could not be kept, so nothing was changed")
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    /** Saves [version] as a separate PDF next to the original. */
    fun saveCopy(path: String, version: Version): File {
        val src = File(path)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HHmm", java.util.Locale.UK).format(java.util.Date(version.savedAt))
        val out = uk.jj.pdfpro.data.Library.uniqueFile(src.parentFile ?: App.outputDir(), src.name.removeSuffix(".pdf") + " (version $stamp).pdf")
        version.file.copyTo(out)
        return out
    }

    fun delete(version: Version) {
        version.file.delete()
        File(version.file.parentFile, version.file.name.removeSuffix(".pdf") + ".json").delete()
    }

    fun clearAll() { root().deleteRecursively() }

    fun totalBytes(): Long = root().walkTopDown().filter { it.isFile && it.name.endsWith(".pdf") }.sumOf { it.length() }

    /** True for documents inside the vault's working folder. */
    fun isPrivate(path: String): Boolean = runCatching {
        File(path).canonicalPath.startsWith(App.privateDir().canonicalPath + File.separator)
    }.getOrDefault(false)

    /** Deletes every earlier copy of the document at [path], for example when the document is deleted. */
    fun forget(path: String) { dirFor(path).deleteRecursively() }

    /** Moves a document's history along when the file is renamed or moved. */
    fun moved(from: String, to: String) {
        // A document moved into the vault takes no plain copies with it.
        if (isPrivate(to)) { forget(from); return }
        val a = dirFor(from); if (!a.isDirectory) return
        val b = dirFor(to); if (b.exists()) b.deleteRecursively()
        a.renameTo(b)
        File(b, "document.txt").writeText(to)
    }

    private fun prune(path: String) = list(path).drop(perDocument.coerceAtLeast(1)).forEach { delete(it) }

    /** Keeps all copies together under the size cap, dropping the oldest first. */
    private fun pruneTotal() {
        val cap = App.prefs.long("versionCapBytes", 1024L * 1024 * 1024)
        val all = root().walkTopDown().filter { it.isFile && it.name.endsWith(".pdf") }.sortedBy { it.name.removeSuffix(".pdf").toLongOrNull() ?: 0L }.toMutableList()
        var total = all.sumOf { it.length() }
        while (total > cap && all.size > 1) {
            val oldest = all.removeAt(0)
            total -= oldest.length()
            oldest.delete(); File(oldest.parentFile, oldest.name.removeSuffix(".pdf") + ".json").delete()
        }
    }

    private fun sameBytes(a: File, b: File): Boolean {
        fun hash(f: File) = MessageDigest.getInstance("SHA-256").let { md -> f.inputStream().use { s -> val buf = ByteArray(65536); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }; md.digest() }
        return runCatching { hash(a).contentEquals(hash(b)) }.getOrDefault(false)
    }
}
