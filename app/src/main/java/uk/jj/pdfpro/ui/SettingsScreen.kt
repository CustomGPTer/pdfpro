package uk.jj.pdfpro.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import uk.jj.pdfpro.security.ProLock
import uk.jj.pdfpro.security.Vault
import uk.jj.pdfpro.security.SetSecretDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.jj.pdfpro.App
import uk.jj.pdfpro.BuildConfig
import uk.jj.pdfpro.data.Library
import uk.jj.pdfpro.extras.Ai
import uk.jj.pdfpro.extras.Updates
import uk.jj.pdfpro.sign.DigitalId

@Composable
private fun Toggle(label: String, about: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange)
    }
}

@Composable
private fun Line(label: String, about: String = "", action: String = "", onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().then(if (action.isNotEmpty()) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action.isNotEmpty()) Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun ChipRow(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, l) in options) FilterChip(selected == k, { onPick(k) }, { Text(l) })
    }
}

@Composable
fun SettingsTab(onAuthenticate: (String, () -> Unit) -> Unit, onUpdate: (Updates.Release) -> Unit, onFingerprint: (ByteArray, (Boolean) -> Unit) -> Unit, onLockVault: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = App.prefs
    p.version.value
    var dialog by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var idTick by remember { mutableIntStateOf(0) }
    var pendingP12 by remember { mutableStateOf<ByteArray?>(null) }
    var backupUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) { backupUri = uri; dialog = "exportBackup" } }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { backupUri = uri; dialog = "restoreBackup" } }
    val pickP12 = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { ctx.readBytes(it) }?.let { pendingP12 = it; dialog = "importId" } }

    var secretDialog by remember { mutableStateOf<String?>(null) } // "own-lock", "set", "change", "fingerprint"
    var askKey by remember { mutableStateOf<((ByteArray) -> Unit)?>(null) }
    val versionsUsed by androidx.compose.runtime.produceState(0L, dialog) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uk.jj.pdfpro.pdf.VersionHistory.totalBytes() } }
    @Composable fun Divider() = androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ProHeader("Settings", "PDF Pro ${BuildConfig.VERSION_NAME}")

        ProSection("Appearance")
        ProGroup {
            Text("Accent", Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((k, l) in THEMES.filter { it.first != "wallpaper" || android.os.Build.VERSION.SDK_INT >= 31 }) Column(Modifier.width(72.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable { p.theme = k }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (k == "wallpaper") androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Hue.Rose, Hue.Gold, Hue.Green, Hue.Blue, Hue.Violet, Hue.Rose)) else androidx.compose.ui.graphics.SolidColor(themeSwatch(k)))
                        .border(if (p.theme == k) 3.dp else 1.dp, if (p.theme == k) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.CircleShape),
                        contentAlignment = Alignment.Center) { if (p.theme == k) Icon(Icons.Default.Check, null, tint = androidx.compose.ui.graphics.Color(0xFF141416), modifier = Modifier.size(18.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text(l, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Divider()
            Text("Mode", Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            ChipRow(DARK_MODES, p.darkMode) { p.darkMode = it }
            Spacer(Modifier.height(10.dp))
        }

        ProSection("Reading and editing")
        ProGroup {
            Toggle("Save changes automatically", "Notes and edits are written into the PDF when you leave it. Turn off to save by hand.", p.autoSave) { p.autoSave = it }
            Divider()
            Toggle("Keep the screen on while reading", "", p.keepAwake) { p.keepAwake = it }
            Divider()
            Toggle("Pen draws, finger moves the page", "Once a stylus has been used, fingers and palms stop drawing.", p.stylusOnlyInk) { p.stylusOnlyInk = it }
            Divider()
            Line("Your name on notes", p.author.ifBlank { "Not set. Notes are added without a name." }, "Change") { dialog = "author" }
        }

        ProSection("Version history")
        ProGroup {
            Toggle("Keep earlier versions", "Each time PDF Pro saves over a document, the copy before it is kept so you can go back. Open a document and choose Version history.", uk.jj.pdfpro.pdf.VersionHistory.enabled) { p.set("versionHistory", it) }
            Divider()
            Text("Versions kept per document", Modifier.padding(start = 16.dp, top = 10.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            ChipRow(listOf("5" to "5", "10" to "10", "20" to "20", "50" to "50"), uk.jj.pdfpro.pdf.VersionHistory.perDocument.toString()) { p.set("versionsPerDocument", it.toInt()) }
            Spacer(Modifier.height(6.dp))
            Divider()
            Line("Space used", humanSize(versionsUsed) + " (up to 1 GB, oldest removed first)", "Clear") { dialog = "clearVersions" }
        }

        ProSection("Security")
        ProGroup {
            Text("App lock", Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            Text("Locks PDF Pro after it has been away for a minute.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChipRow(listOf("off" to "Off", "device" to "Phone screen lock", "own" to "PDF Pro PIN or password"), ProLock.appLock) { choice ->
                when (choice) {
                    "off" -> if (ProLock.appLock == "off") Unit else onAuthenticate("Turn off app lock") { ProLock.appLock = "off" }
                    "device" -> onAuthenticate("Turn on app lock") { ProLock.appLock = "device" }
                    else -> if (ProLock.hasSecret) askKey = { ProLock.appLock = "own" } else secretDialog = "own-lock"
                }
            }
            Spacer(Modifier.height(8.dp))
            Divider()
            Line(
                if (ProLock.hasSecret) "PDF Pro ${if (ProLock.kind == "pin") "PIN" else "password"}" else "PDF Pro PIN or password",
                if (ProLock.hasSecret) "Opens the vault${if (ProLock.appLock == "own") " and the app" else ""}." else "Not set. Needed for the vault, and for locking the app with its own PIN.",
                if (ProLock.hasSecret) "Change" else "Set",
            ) { secretDialog = if (ProLock.hasSecret) "change" else "set" }
            if (ProLock.hasSecret) {
                Divider()
                Toggle("Unlock with fingerprint", "A shortcut for the PIN or password. It stops working if the phone's fingerprints change.", ProLock.fingerprintOn) { on ->
                    if (!on) ProLock.disableFingerprint() else askKey = { kek -> onFingerprint(kek) { ok -> ctx.toast(if (ok) "Fingerprint unlock is on." else "Fingerprint unlock was not turned on."); p.version.value++ } }
                }
            }
            Divider()
            Line(
                "Encrypted vault",
                when {
                    !Vault.exists -> "Keep private PDFs encrypted inside the app. Open Files › Vault to start."
                    Vault.isOpen -> "Open now. It locks itself a minute after you leave the app."
                    else -> "${Vault.count()} document${if (Vault.count() == 1) "" else "s"}, locked and encrypted."
                },
                if (Vault.isOpen) "Lock now" else if (Vault.exists) "Delete" else "",
            ) { if (Vault.isOpen) onLockVault() else if (Vault.exists) dialog = "deleteVault" }
            Divider()
            idTick.let {
                if (DigitalId.exists()) Line("Digital ID", "A certificate for digitally signing PDFs is stored in the app.", "Remove") { dialog = "deleteId" }
                else {
                    Line("Digital ID", "Needed for certificate signatures. A self-made ID shows as unverified to other people until they choose to trust it.", "Create") { dialog = "createId" }
                    Line("", "Already have a .p12 or .pfx file from a certificate provider?", "Import") { pickP12.launch(arrayOf("*/*")) }
                }
            }
        }

        ProSection("Library")
        ProGroup {
            Line("Look for PDFs again", if (Library.scanning.value) "Scanning…" else "Scans the whole phone for PDF files.", "Scan") { Library.scan() }
            Divider()
            Line("Folders to leave out", p.excludedFolders.joinToString(", ") { it.substringAfterLast('/') }.ifBlank { "None" }, "Edit") { dialog = "excluded" }
            Divider()
            Toggle("Search inside documents", "Builds an index of the words in every PDF, once, in the background. " + Library.status.value, p.indexText) { p.indexText = it; if (it) Library.startIndexing() }
            Divider()
            Line("Search index", "Rebuild after large library changes, or clear the stored text and pause indexing.", "Manage") { dialog = "index" }
        }

        ProSection("Google Drive")
        ProGroup { DriveSettings() }

        ProSection("Encrypted backup")
        ProGroup {
            Line("Back up library settings", "Preferences, bookmarks, tags, favourites and reading positions for documents outside the vault.", "Back up") { createBackup.launch("PDFPro-library.pdbak") }
            Divider()
            Line("Restore a backup", "Restores settings and merges bookmarks for matching files already in your library.", "Restore") { openBackup.launch(arrayOf("*/*")) }
        }

        ProSection("AI (optional)")
        ProGroup {
            Toggle("Summaries and questions", "Uses your own account with an AI provider. Off by default. Text is only sent when you press a button in a document.", p.aiEnabled) { p.aiEnabled = it }
            if (p.aiEnabled) {
                ChipRow(Ai.PROVIDERS, p.aiProvider) { p.aiProvider = it; p.aiModel = "" }
                Line("API key for ${Ai.PROVIDERS.firstOrNull { it.first == p.aiProvider }?.second ?: p.aiProvider}", if (p.aiKey.isBlank()) "Not set" else "Saved (ends ${p.aiKey.takeLast(4)})", "Change") { dialog = "aiKey" }
                Line("Model", p.aiModel.ifBlank { "Not chosen" }, "Choose") {
                    scope.launch {
                        val provider = p.aiProvider
                        runCatching { Ai.models(provider, p.aiKey) }.onSuccess { if (p.aiProvider != provider) return@onSuccess; models = it; if (it.isEmpty()) ctx.toast("No models were returned for that key.") else dialog = "aiModel" }
                            .onFailure { ctx.toast("Could not list models: ${it.message}") }
                    }
                }
            }
        }

        ProSection("Updates")
        ProGroup {
            Toggle("Tell me about new versions", "Checks torusapps.com about once a day. Nothing is installed without you.", p.updateCheck) { p.updateCheck = it }
            Divider()
            Line("Version ${BuildConfig.VERSION_NAME}", "", "Check now") {
                scope.launch { val r = Updates.check(); if (r != null) onUpdate(r) else ctx.toast("You have the latest version, or torusapps.com could not be reached.") }
            }
        }

        ProSection("About")
        ProGroup {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Wordmark(22f); Spacer(Modifier.width(12.dp))
                Text(uk.jj.pdfpro.TorusLinks.DEVELOPER, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Divider()
            Line("More apps", "Other free, private apps from Torus Apps", "Open") { ctx.openUrl(uk.jj.pdfpro.TorusLinks.HOME) }
            Divider()
            Line("Website", "torusapps.com/pdfpro", "Open") { ctx.openUrl(uk.jj.pdfpro.TorusLinks.PAGE) }
            Divider()
            Line("Privacy policy", "torusapps.com/privacy", "Open") { ctx.openUrl(uk.jj.pdfpro.TorusLinks.PRIVACY) }
            Divider()
            Line("Email", uk.jj.pdfpro.TorusLinks.EMAIL, "Write") { ctx.openUrl("mailto:" + uk.jj.pdfpro.TorusLinks.EMAIL) }
            Divider()
            Line("Source code", "github.com/${Updates.REPO}", "Open") { ctx.openUrl("https://github.com/${Updates.REPO}") }
        }
        Text(
            "PDF Pro is free software released under the GNU Affero General Public License, version 3. Its source code is published at github.com/${Updates.REPO}.\n\n" +
                "It is built on MuPDF by Artifex Software (AGPL v3), PdfBox-Android (Apache 2.0), Bouncy Castle (MIT licence), Google ML Kit and the Android Jetpack libraries (Apache 2.0). PDF/A copies use the Liberation fonts (SIL Open Font License 1.1) and the Compact ICC sRGB profile (CC0).\n\n" +
                "PDF Pro has no adverts and no tracking. Your files stay on your phone unless you choose to share them.",
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
    }

    when (secretDialog) {
        null -> {}
        "fingerprint" -> {}
        else -> SetSecretDialog(needsOld = secretDialog == "change", onDismiss = { secretDialog = null }) { _ ->
            if (secretDialog == "own-lock") ProLock.appLock = "own"
            secretDialog = null; ctx.toast("Saved."); p.version.value++
        }
    }
    askKey?.let { then -> KeyDialog(onDismiss = { askKey = null }) { kek -> askKey = null; then(kek); p.version.value++ } }

    val close = { dialog = "" }
    if (backupBusy) BusyDialog("Processing encrypted backup", null)
    when (dialog) {
        "exportBackup", "restoreBackup" -> {
            val write = dialog == "exportBackup"
            val password = remember(dialog) { Field("Backup password", password = true) }
            val confirm = remember(dialog) { Field("Confirm password", password = true) }
            FormDialog(if (write) "Encrypt backup" else "Restore backup", if (write) listOf(password, confirm) else listOf(password),
                if (write) "Save" else "Restore", onDismiss = close) {
                val uri = backupUri
                if (password.value.isEmpty() || (write && (password.value.length < 8 || password.value != confirm.value))) ctx.toast("Enter a matching password of at least eight characters for a new backup.")
                else if (uri != null) {
                    val secret = password.value.toCharArray(); password.value = ""; confirm.value = ""; backupUri = null; close(); backupBusy = true
                    scope.launch {
                        val message = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (write) {
                                val bytes = uk.jj.pdfpro.data.LibraryBackup.export(secret)
                                checkNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                                "Encrypted backup saved."
                            } else checkNotNull(ctx.contentResolver.openInputStream(uri)).use { uk.jj.pdfpro.data.LibraryBackup.restore(it, secret) }
                        } } catch (e: Exception) { "Backup operation failed. Check the password, file and available storage." }
                        finally { secret.fill(' '); backupBusy = false }
                        Library.changed(); ctx.toast(message)
                    }
                }
            }
        }
        "index" -> ChoiceDialog("Manage search index", listOf("Rebuild from documents", "Clear index and pause"), -1, close) { Library.resetIndex(it == 0) }
        "author" -> { val f = remember { Field("Name", p.author) }; FormDialog("Your name on notes", listOf(f), "Save", onDismiss = close) { p.author = f.value.trim(); close() } }
        "excluded" -> {
            val f = remember { Field("One folder per line", p.excludedFolders.joinToString("\n"), lines = 4) }
            FormDialog("Folders to leave out", listOf(f), "Save", "Type the full path, for example /storage/emulated/0/WhatsApp", onDismiss = close) {
                p.excludedFolders = f.value.lines().map { it.trim().trimEnd('/') }.filter { it.startsWith("/") }.toSet(); close(); Library.scan()
            }
        }
        "aiKey" -> { val f = remember { Field("API key", p.aiKey, password = true) }; FormDialog("AI key", listOf(f), "Save", "The key is kept on this phone only and is sent only to the provider you picked.", onDismiss = close) { p.aiKey = f.value.trim(); close() } }
        "aiModel" -> ChoiceDialog("Model", models, models.indexOf(p.aiModel), close) { p.aiModel = models[it] }
        "createId" -> {
            val n = remember { Field("Full name", p.author) }; val e = remember { Field("Email (optional)") }; val o = remember { Field("Organisation (optional)") }
            val pw = remember { Field("Choose a password for this ID", password = true) }
            FormDialog("Create a digital ID", listOf(n, e, o, pw), "Create", "You will type this password each time you sign. It cannot be recovered.", onDismiss = close) {
                if (n.value.isBlank() || pw.value.length < 4) ctx.toast("Enter your name and a password of at least 4 characters.")
                else { close(); scope.launch { val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { DigitalId.create(n.value.trim(), e.value.trim(), o.value.trim(), pw.value) }; idTick++; ctx.toast(if (ok) "Digital ID created." else "The ID could not be created.") } }
            }
        }
        "importId" -> {
            val pw = remember { Field("Password for the file", password = true) }
            FormDialog("Import a digital ID", listOf(pw), "Import", onDismiss = { pendingP12 = null; close() }) {
                val ok = pendingP12?.let { DigitalId.import(it, pw.value) } == true
                pendingP12 = null; close(); idTick++
                ctx.toast(if (ok) "Digital ID imported." else "That file or password was not accepted.")
            }
        }
        "clearVersions" -> ConfirmDialog("Clear version history?", "All earlier versions of every document are deleted. Your documents themselves are not changed.", "Clear", close) {
            scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uk.jj.pdfpro.pdf.VersionHistory.clearAll() }; ctx.toast("Version history cleared.") }
        }
        "deleteVault" -> ConfirmDialog("Delete the vault?", "Every document in the vault is destroyed and cannot be recovered. Move anything you want to keep out of the vault first. You'll be asked for your PIN or password.", "Delete everything", close) {
            close()
            askKey = { kek ->
                if (!Vault.verify(kek)) ctx.toast("That PIN or password doesn't open the vault, so nothing was deleted.")
                else { Vault.destroy(); Library.scan(); ctx.toast(if (Vault.exists || Vault.count() > 0) "The vault could not be fully deleted." else "The vault was deleted.") }
            }
        }
        "deleteId" -> ConfirmDialog("Remove the digital ID?", "Documents you have already signed stay signed. You will not be able to sign new ones with this ID.", "Remove", close) { DigitalId.delete(); idTick++ }
    }
}


/** Asks for the current PIN or password and returns the unlocking key. */
@Composable
private fun KeyDialog(onDismiss: () -> Unit, onKey: (ByteArray) -> Unit) {
    val scope = rememberCoroutineScope()
    val f = remember { Field(if (ProLock.kind == "pin") "PIN" else "Password", password = true, number = ProLock.kind == "pin") }
    var error by remember { mutableStateOf("") }
    FormDialog("Confirm it's you", listOf(f), "Continue", error.ifEmpty { "Enter your PDF Pro ${if (ProLock.kind == "pin") "PIN" else "password"}." }, onDismiss = onDismiss) {
        scope.launch {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { ProLock.check(f.value) } }
            val kek = result.getOrNull()
            if (result.isFailure) { f.value = ""; error = result.exceptionOrNull()?.message ?: "Couldn't check it. Try again." }
            else if (kek != null) onKey(kek) else { f.value = ""; error = if (ProLock.waitMs() > 0) "Too many tries. Wait a moment." else "That isn't right. Try again." }
        }
    }
}
