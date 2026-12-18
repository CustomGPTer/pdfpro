package uk.jj.pdfpro.extras

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

    fun register(path: String, uri: Uri) {
        val m = map().put(File(path).canonicalPath, uri.toString())
        App.prefs.set("writeBack", m.toString())
    }

    fun source(path: String): Uri? = map().optString(runCatching { File(path).canonicalPath }.getOrDefault(path)).takeIf { it.isNotEmpty() }?.let(Uri::parse)

    /** Where the original lives, in words: "Google Drive", "OneDrive" or the app's name. */
    fun place(uri: Uri): String = when {
        uri.authority?.contains("google.android.apps.docs") == true -> "Google Drive"
        uri.authority?.contains("microsoft.skydrive") == true -> "OneDrive"
        uri.authority?.contains("dropbox") == true -> "Dropbox"
        else -> "the original file"
    }

    /** Called after PDF Pro saves [path] in place. Copies it back to where it was opened from. */
    fun saved(path: String) {
        val uri = source(path) ?: return
        App.instance.scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(App.instance.contentResolver.openOutputStream(uri, "wt")).use { o -> File(path).inputStream().use { it.copyTo(o) } }
                }.isSuccess
            }
            App.instance.toast(if (ok) "Saved back to ${place(uri)}." else "Saved on this phone, but it couldn't be written back to ${place(uri)}. Use Share to send it there.")
        }
    }
}
