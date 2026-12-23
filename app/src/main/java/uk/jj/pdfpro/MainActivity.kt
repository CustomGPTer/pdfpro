package uk.jj.pdfpro

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.pdfpro.data.Library
import uk.jj.pdfpro.extras.Speaker
import uk.jj.pdfpro.extras.Updates
import uk.jj.pdfpro.reader.Reader
import uk.jj.pdfpro.reader.ReaderScreen
import uk.jj.pdfpro.ui.FilesTab
import uk.jj.pdfpro.ui.HomeTab
import uk.jj.pdfpro.ui.PdfProTheme
import uk.jj.pdfpro.ui.SettingsTab
import uk.jj.pdfpro.ui.ToolsTab
import uk.jj.pdfpro.ui.importUri
import uk.jj.pdfpro.ui.ProBackground
import uk.jj.pdfpro.ui.ProIcons
import uk.jj.pdfpro.ui.ProPill
import uk.jj.pdfpro.ui.Welcome
import uk.jj.pdfpro.security.LockScreen
import uk.jj.pdfpro.security.ProLock
import uk.jj.pdfpro.security.SetSecretDialog
import uk.jj.pdfpro.security.Vault
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.Color
import uk.jj.pdfpro.ui.openUrl
import uk.jj.pdfpro.ui.toast
import java.io.File

class MainActivity : FragmentActivity() {
    private var locked by mutableStateOf(false)
    private var privateUnlocked by mutableStateOf(false)
    private var hasAccess by mutableStateOf(false)
    private var update by mutableStateOf<Updates.Release?>(null)
    private var leftAt = 0L
    private lateinit var speaker: Speaker
    private var vaultPrompt by mutableStateOf(false)
    private var vaultSetup by mutableStateOf(false)
    private var vaultBusy by mutableStateOf<String?>(null)
    private var relockJob: kotlinx.coroutines.Job? = null
    private var launchAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        speaker = Speaker(this, App.instance.scope)
        locked = App.prefs.appLock
        if (savedInstanceState == null) handleIntent(intent)
        // The opening and welcome play when PDF Pro is started from its icon, not when a PDF, a shortcut
        // or the widget opens it, so the document comes straight up.
        val fromIcon = intent?.action == null || intent?.action == Intent.ACTION_MAIN
        val first = savedInstanceState == null && fromIcon
        setContent {
            PdfProTheme {
                var opening by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(first) }
                var welcome by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(fromIcon && !App.prefs.bool("welcomed")) }
                Root()
                // A document opened from another app comes first; the welcome waits until it is closed.
                if (welcome && !opening && Reader.current == null) Welcome({ App.prefs.set("welcomed", true); welcome = false })
                if (opening) OpeningScreen(onFinished = { opening = false })
            }
        }
        if (locked) unlock()
        maybeCheckUpdate()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Storage.LEGACY_REQUEST) { hasAccess = Storage.hasAllFiles(); if (hasAccess) Library.scan() }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    override fun onResume() {
        super.onResume()
        // With an app lock on, the recent-apps preview doesn't show what was on screen (Android 13 and later).
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!App.prefs.appLock)
        val access = Storage.hasAllFiles()
        if (access != hasAccess || access) { hasAccess = access; Library.scan() }
        uk.jj.pdfpro.extras.Drive.sync(this)
        val away = leftAt > 0 && System.currentTimeMillis() - leftAt > 60_000
        if (App.prefs.appLock && away && !locked) { locked = true; unlock() }
        if (away && (privateUnlocked || Vault.isOpen)) relockVault()
        if (App.prefs.long("vaultSealError") > 0 && !Vault.isOpen) App.instance.scope.launch {
            val sealed = withContext(Dispatchers.IO) { runCatching { Vault.seal() }.isSuccess }
            if (sealed) App.prefs.remove("vaultSealError") else toast("Some vault documents still aren't encrypted. Free some space so PDF Pro can finish.")
        }
        App.prefs.str("vaultLostEdits").takeIf { it.isNotEmpty() }?.let { name -> App.prefs.remove("vaultLostEdits"); toast("The latest unsaved edits to $name couldn't be kept when the vault locked.") }
    }

    override fun onPause() { super.onPause(); leftAt = System.currentTimeMillis(); Reader.saveAll(); uk.jj.pdfpro.extras.Drive.sync(this) }

    override fun onStart() { super.onStart(); relockJob?.cancel(); relockJob = null }

    override fun onStop() {
        super.onStop()
        // Seal the vault a minute after the app leaves the screen, even if it is never reopened.
        if (Vault.isOpen) relockJob = App.instance.scope.launch { kotlinx.coroutines.delay(60_000); relockVault() }
    }

    /** Opens the vault: sets it up first if needed, otherwise asks for the PIN or password. */
    private fun openVault() {
        when {
            Vault.isOpen -> privateUnlocked = true
            !ProLock.hasSecret -> vaultSetup = true
            else -> vaultPrompt = true
        }
    }

    private fun vaultKey(kek: ByteArray) {
        vaultPrompt = false
        App.instance.scope.launch {
            vaultBusy = "Opening the vault"
            val ok = withContext(Dispatchers.IO) { runCatching { if (!Vault.exists) Vault.create(kek) else Vault.unlock(kek) }.isSuccess }
            vaultBusy = null
            if (ok) { privateUnlocked = true; Library.scan() } else toast("The vault could not be opened.")
        }
    }

    /** Closes any vault documents, seals the vault and forgets its key. */
    private fun relockVault() {
        privateUnlocked = false
        if (!Vault.isOpen) return
        val open = Reader.sessions.filter { it.isPrivate }
        // Vault documents are always saved and closed before sealing, even with automatic saving off,
        // so locking can't stall on a question while the app is in the background. If a save fails the
        // document is closed without it: the vault must not stay open.
        fun next(i: Int) {
            if (i < open.size) {
                val s = open[i]
                val close = { discard: Boolean -> Reader.closeTab(s, discard = discard) { next(i + 1) } }
                // If a save fails, the edits are written as a separate document in the vault folder, so they
                // are sealed with the vault rather than lost.
                if (s.doc == null || s !in Reader.sessions) close(true)
                else s.save(failed = { s.preserveEdits { kept -> if (!kept) App.prefs.set("vaultLostEdits", s.name); close(true) } }, then = { close(false) })
                return
            }
            App.instance.scope.launch {
                val sealed = withContext(Dispatchers.IO) { runCatching { Vault.lock() }.isSuccess }
                if (sealed) App.prefs.remove("vaultSealError") else App.prefs.set("vaultSealError", System.currentTimeMillis())
                Library.scan()
                if (!sealed) toast("The vault is locked, but some documents couldn't be encrypted yet. Free some space; PDF Pro tries again next time.")
            }
        }
        next(0)
    }

    /** Shows the fingerprint prompt for the PDF Pro PIN or password shortcut. */
    private fun fingerprint(onKey: (ByteArray) -> Unit) {
        val cipher = ProLock.fingerprintOpenCipher() ?: run { toast("Fingerprint unlock was switched off because the phone's fingerprints changed. Use your PIN or password."); return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                result.cryptoObject?.cipher?.let { ProLock.openWithFingerprint(it) }?.let(onKey)
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Unlock with fingerprint").setNegativeButtonText("Use PIN or password")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build(),
            BiometricPrompt.CryptoObject(cipher),
        )
    }

    /** Turns on the fingerprint shortcut for the current PIN or password. */
    fun enableFingerprint(kek: ByteArray, done: (Boolean) -> Unit) {
        if (BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            toast("Add a fingerprint in the phone's settings first."); done(false); return
        }
        val cipher = runCatching { ProLock.fingerprintSealCipher() }.getOrElse { toast("Fingerprint unlock isn't available on this phone."); done(false); return }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                done(result.cryptoObject?.cipher?.let { runCatching { ProLock.finishFingerprintSetup(it, kek) }.isSuccess } == true)
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = done(false)
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Confirm your fingerprint").setNegativeButtonText("Cancel")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build(),
            BiometricPrompt.CryptoObject(cipher),
        )
    }
    override fun onDestroy() { super.onDestroy(); speaker.shutdown() }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            "uk.jj.pdfpro.SCAN", "uk.jj.pdfpro.SIGN" -> { launchAction = intent.action; Reader.hide(); return }
            "uk.jj.pdfpro.RECENT" -> {
                val last = File(App.prefs.str("lastOpenedPath"))
                if (last.isFile && !uk.jj.pdfpro.pdf.VersionHistory.isPrivate(last.path)) Reader.open(last.path) else toast("No recent document yet.")
                return
            }
        }
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        }
        uri ?: return
        App.instance.scope.launch {
            val file = withContext(Dispatchers.IO) { resolve(uri) }
            if (file == null) toast("That file could not be opened.") else {
                // Opened from Drive or another app with permission to change it: saves go back there too.
                if (file.absolutePath.startsWith(File(App.outputDir(), "Opened").absolutePath)) {
                    uk.jj.pdfpro.extras.WriteBack.forget(file.absolutePath)
                    if (uri.scheme == "content" && intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                        // Keep the permission after a restart where the other app allows it.
                        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                        uk.jj.pdfpro.extras.WriteBack.register(file.absolutePath, uri)
                    }
                }
                Library.register(file); Reader.open(file.absolutePath)
            }
        }
    }

    /** Uses the real file when it can be reached directly (so edits save in place); otherwise keeps a copy in Documents/PDF Pro/Opened. */
    private fun resolve(uri: Uri): File? {
        if (uri.scheme == "file") return uri.path?.let { File(it) }?.takeIf { it.canRead() }
        if (Storage.hasAllFiles()) runCatching {
            contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { p -> File(p).takeIf { it.canRead() && it.canWrite() }?.let { return it } }
            }
        }
        return importUri(uri, File(App.outputDir(), "Opened"), "pdf")
    }

    private fun authenticate(title: String, onOk: () -> Unit) {
        val kinds = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(kinds) != BiometricManager.BIOMETRIC_SUCCESS) { toast("Set up a screen lock on this phone first."); return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(kinds).build())
    }

    private fun unlock() { if (ProLock.appLock != "own" || !ProLock.hasSecret) authenticate("Unlock PDF Pro") { locked = false } }

    private fun maybeCheckUpdate() {
        val p = App.prefs
        if (!p.updateCheck || System.currentTimeMillis() - p.long("lastUpdateCheck") < 20L * 3600_000) return
        App.instance.scope.launch { p.set("lastUpdateCheck", System.currentTimeMillis()); Updates.check()?.let { if (p.str("skippedVersion") != it.version) update = it } }
    }

    @Composable
    private fun Root() {
        val current = Reader.current
        // While the vault is open or a vault document is showing, the screen can't be captured and the
        // recent-apps preview is blank.
        val secret = privateUnlocked || Vault.isOpen || current?.isPrivate == true
        LaunchedEffect(secret) {
            if (secret) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        LaunchedEffect(current != null, App.prefs.keepAwake) {
            if (current != null && App.prefs.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                locked && ProLock.appLock == "own" && ProLock.hasSecret -> LockScreen(
                    "PDF Pro is locked", "Enter your ${if (ProLock.kind == "pin") "PIN" else "password"} to continue.",
                    onUnlocked = { locked = false }, onFingerprint = { done -> fingerprint(done) },
                )
                locked -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    uk.jj.pdfpro.ui.IconBadge(ProIcons.Lock, MaterialTheme.colorScheme.primary, 68.dp, 32.dp)
                    Text("PDF Pro is locked", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                    Button(onClick = { unlock() }) { Text("Unlock") }
                }
                vaultPrompt -> LockScreen(
                    "Open the vault", "Enter your ${if (ProLock.kind == "pin") "PIN" else "password"}. Documents in the vault are encrypted.",
                    onUnlocked = ::vaultKey, onFingerprint = { done -> fingerprint(done) }, onCancel = { vaultPrompt = false },
                )
                current?.isPrivate == true && !privateUnlocked -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    Text("This document is in the vault", Modifier.padding(12.dp))
                    Button(onClick = { openVault() }) { Text("Unlock") }
                    TextButton(onClick = { Reader.hide() }) { Text("Back") }
                }
                current != null && Reader.split?.let { it !== current && it in Reader.sessions && (!it.isPrivate || privateUnlocked) } == true -> {
                    val other = Reader.split!!
                    BoxWithConstraints {
                        val across = maxWidth > maxHeight
                        val pane: @Composable (androidx.compose.ui.Modifier, uk.jj.pdfpro.reader.Session) -> Unit = { m, sess ->
                            Box(m) { androidx.compose.runtime.key(sess) { ReaderScreen(sess, speaker) { Reader.split = null; Reader.hide() } } }
                        }
                        if (across) Row(Modifier.fillMaxSize()) { pane(Modifier.weight(1f).fillMaxSize(), current); androidx.compose.material3.VerticalDivider(); pane(Modifier.weight(1f).fillMaxSize(), other) }
                        else Column(Modifier.fillMaxSize()) { pane(Modifier.weight(1f).fillMaxWidth(), current); HorizontalDivider(); pane(Modifier.weight(1f).fillMaxWidth(), other) }
                    }
                }
                current != null -> ReaderScreen(current, speaker) { Reader.hide() }
                else -> Home()
            }
        }
        if (vaultSetup) SetSecretDialog(needsOld = false, onDismiss = { vaultSetup = false }) { kek -> vaultSetup = false; vaultKey(kek) }
        vaultBusy?.let { uk.jj.pdfpro.ui.BusyDialog(it, null) }
        update?.let { r ->
            AlertDialog(onDismissRequest = { update = null }, title = { Text("Update available") },
                text = { Text(r.notes.ifBlank { "PDF Pro ${r.version} is out." } + "\n\nIts page on torusapps.com opens in your browser. Install it over the top and your settings are kept.") },
                confirmButton = { TextButton(onClick = { update = null; openUrl(r.apkUrl.ifBlank { r.pageUrl }) }) { Text("Open page") } },
                dismissButton = { Row { TextButton(onClick = { App.prefs.set("skippedVersion", r.version); update = null }) { Text("Skip this version") }; TextButton(onClick = { update = null }) { Text("Later") } } })
        }
    }

    @Composable
    private fun Home() {
        var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
        var shortcut by remember { mutableStateOf<String?>(null) }
        val tabs = listOf("Home" to ProIcons.Home, "Files" to ProIcons.Folder, "Scan" to ProIcons.Scan, "Tools" to ProIcons.Grid, "Settings" to ProIcons.Sliders)
        val grant = { Storage.request(this) }
        LaunchedEffect(launchAction) {
            when (launchAction) { "uk.jj.pdfpro.SCAN" -> { tab = 2; shortcut = "SCAN" }; "uk.jj.pdfpro.SIGN" -> { tab = 3; shortcut = "SIGN" } }
            launchAction = null
        }
        val body: @Composable () -> Unit = {
            when (tab) {
                0 -> HomeTab(!hasAccess, grant, { tab = 1 }) { if (it == "SCAN") tab = 2 else { shortcut = it; tab = 3 } }
                1 -> FilesTab(privateUnlocked, ::openVault, ::relockVault)
                2 -> ToolsTab(shortcut, { shortcut = null }, scanHub = true)
                3 -> ToolsTab(shortcut, { shortcut = null })
                else -> SettingsTab({ title, ok -> authenticate(title, ok) }, { update = it }, ::enableFingerprint, ::relockVault)
            }
        }
        val itemColours = @Composable {
            NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.onSurface,
                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ProBackground {
            BoxWithConstraints {
                if (maxWidth >= 600.dp) Row(Modifier.fillMaxSize()) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, header = { Box(Modifier.padding(vertical = 16.dp)) { ProPill(20.dp) } }) {
                        tabs.forEachIndexed { i, (l, ic) -> NavigationRailItem(tab == i, { tab = i }, icon = { Icon(ic, l) }, label = { Text(l) }) }
                    }
                    Column(Modifier.fillMaxSize().statusBarsPadding()) { OpenTabs(); body() }
                } else Scaffold(
                    containerColor = Color.Transparent,
                    bottomBar = {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), thickness = 0.5.dp)
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                                tabs.forEachIndexed { i, (l, ic) -> NavigationBarItem(tab == i, { tab = i }, icon = { Icon(ic, l) }, label = { Text(l) }, colors = itemColours()) }
                            }
                        }
                    },
                ) { pad ->
                    Column(Modifier.fillMaxSize().padding(pad)) { OpenTabs(); body() }
                }
            }
        }
    }

    /** Documents still open in the background: one tap goes back to them. */
    @Composable
    private fun OpenTabs() {
        val visible = Reader.sessions.filter { !it.isPrivate || privateUnlocked }
        if (visible.isEmpty()) return
        // Scrolls sideways so every tab is reachable on a narrow phone, and each can be closed from here.
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Open (${visible.size} of 6):", style = MaterialTheme.typography.labelMedium)
            for (s in visible) {
                TextButton(onClick = { Reader.current = s }) { Text(s.name.removeSuffix(".pdf").take(18), maxLines = 1) }
                androidx.compose.material3.IconButton(onClick = { Reader.closeTab(s) }) { Text("✕") }
            }
        }
    }
}
