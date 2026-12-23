package uk.jj.pdfpro.ui

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Button
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.pdfpro.App
import uk.jj.pdfpro.MuBg
import uk.jj.pdfpro.data.Library
import uk.jj.pdfpro.data.PdfFile
import uk.jj.pdfpro.extras.Ocr
import uk.jj.pdfpro.pdf.Office
import uk.jj.pdfpro.pdf.PdfTools
import uk.jj.pdfpro.reader.Reader
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class T(val title: String, val about: String, val section: String) {
    BLANK("Blank PDF", "Choose a paper size, orientation and page count.", "Create"),
    SCAN("Scan to PDF", "Photograph paper with the camera. Edges are found and straightened, and the text is made searchable.", "Create"),
    IMG2PDF("Pictures to PDF", "Turn photos or screenshots into one PDF.", "Create"),
    ANY2PDF("Other file to PDF", "Text, web pages, ebooks and basic Word, Excel or PowerPoint files.", "Create"),
    OCR("Make searchable (OCR)", "Reads the words on scanned pages so you can search, select and copy them.", "Improve"),
    COMPRESS("Compress", "Make a PDF smaller for email by squeezing its pictures.", "Improve"),
    FLATTEN("Flatten", "Bake notes, drawings and filled-in form answers into the pages so they cannot be changed.", "Improve"),
    MERGE("Merge", "Join several PDFs into one, in the order you pick them.", "Pages"),
    COMPARE("Compare revisions", "Compare corresponding page numbers visually. Changes are highlighted in a separate PDF.", "Pages"),
    SPLIT("Split", "Cut a PDF into smaller files every so many pages.", "Pages"),
    NUMBERS("Page numbers", "Print a number on every page.", "Pages"),
    HEADFOOT("Header and footer", "Print a line of text at the top and bottom of every page.", "Pages"),
    WATERMARK("Watermark", "Print faint text such as DRAFT across every page.", "Pages"),
    PROTECT("Add a password", "Lock a PDF so it needs a password to open, and choose what others may do with it.", "Protect"),
    UNLOCK("Remove a password", "Save an unlocked copy of a PDF whose password you know.", "Protect"),
    SANITISE("Remove hidden data", "Strip properties, metadata, scripts, attachments and names on comments before you share.", "Protect"),
    PDF2DOCX("PDF to Word", "Basic: the text and headings come across, the page layout does not.", "Convert"),
    PDF2XLSX("PDF to Excel", "Basic: simple tables come across as rows and columns, one sheet per page.", "Convert"),
    PDF2IMG("PDF to pictures", "Save each page as a JPG or PNG.", "Convert"),
    PDF2PPTX("PDF to PowerPoint", "One slide per page, each page kept exactly as it looks.", "Convert"),
    PDF2EPUB("PDF to ebook (EPUB)", "Reflowable text for any e-reader, with headings kept.", "Convert"),
    PDF2HTML("PDF to web page", "One tidy HTML page that reads well on any screen.", "Convert"),
    PDFA("Archive copy (PDF/A)", "A long-term archive version with its colour profile and details built in.", "Convert"),
    PDF2TXT("PDF to plain text", "Save just the words as a text file.", "Convert"),
    ;

    val icon: androidx.compose.ui.graphics.vector.ImageVector get() = when (this) {
        BLANK -> ProIcons.Blank; SCAN -> ProIcons.Scan; IMG2PDF -> ProIcons.Image; ANY2PDF -> ProIcons.Convert
        OCR -> ProIcons.Ocr; COMPRESS -> ProIcons.Compress; FLATTEN -> ProIcons.Layers; MERGE -> ProIcons.Merge
        COMPARE -> ProIcons.Compare; SPLIT -> ProIcons.Split; NUMBERS -> ProIcons.Hash; HEADFOOT -> ProIcons.Text
        WATERMARK -> ProIcons.Drop; PROTECT -> ProIcons.Shield; UNLOCK -> ProIcons.Unlock; SANITISE -> ProIcons.Redact; PDF2DOCX -> ProIcons.Word
        PDF2XLSX -> ProIcons.Sheet; PDF2IMG -> ProIcons.Image; PDF2TXT -> ProIcons.Lines
        PDF2PPTX -> ProIcons.Pages; PDF2EPUB -> ProIcons.Doc; PDF2HTML -> ProIcons.Text; PDFA -> ProIcons.Vault
    }
    val hue: androidx.compose.ui.graphics.Color get() = when (section) {
        "Create" -> Hue.Gold; "Improve" -> Hue.Green; "Pages" -> Hue.Blue; "Protect" -> Hue.Coral; else -> Hue.Violet
    }
}

private typealias Result = ToolResult
private val out get() = ToolJobs.outputDirectory

@Composable
fun ToolsTab(shortcut: String? = null, consumed: () -> Unit = {}, scanHub: Boolean = false) {
    val ctx = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<T?>(null) }
    var params by remember { mutableStateOf<Triple<T, List<PdfFile>, Map<String, String>>?>(null) }
    var inputRequest by remember { mutableStateOf<PdfInputRequest?>(null) }
    var pendingJob by remember { mutableStateOf<(() -> Unit)?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val job = pendingJob
        pendingJob = null
        job?.invoke()
    }
    val busy = ToolJobs.busy
    val progress = ToolJobs.progress
    var createBlank by remember { mutableStateOf(false) }
    var scanOptions by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var paper by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("A4") }
    var colour by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Colour") }
    var dpi by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(200) }
    var quality by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(85) }
    var scanScript by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Latin") }
    var scanMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Document") }

    fun run(label: String, work: suspend ((Int, Int) -> Unit) -> Result) {
        if (ToolJobs.busy != null || pendingJob != null) return
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !App.prefs.bool("askedPdfJobNotifications")) {
            App.prefs.set("askedPdfJobNotifications", true)
            pendingJob = { ToolJobs.run(label, work) }
            askNotifications.launch(permission)
        } else ToolJobs.run(label, work)
    }
    fun named(f: PdfFile, suffix: String, ext: String = "pdf") = Library.uniqueFile(out, f.name.removeSuffix(".pdf") + " ($suffix).$ext")

    suspend fun batch(files: List<PdfFile>, suffix: String, ext: String = "pdf", mime: String = "application/pdf",
                      progress: (Int, Int) -> Unit, work: (PdfFile, File) -> Unit): Result = withContext(MuBg) {
        val completed = mutableListOf<File>()
        val failures = mutableListOf<String>()
        for ((index, input) in files.withIndex()) {
            ToolJobs.checkpoint()
            val tmp = File.createTempFile("pdfpro-export-", ".part", out)
            try {
                work(input, tmp)
                ToolJobs.checkpoint()
                check(tmp.length() > 0) { "Empty output" }
                val target = named(input, suffix, ext)
                java.nio.file.Files.move(tmp.toPath(), target.toPath())
                completed.add(target)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (e: Exception) {
                failures.add("${input.name} — ${e.message ?: "could not process file"}")
            } finally { tmp.delete() }
            progress(index + 1, files.size)
        }
        if (completed.isEmpty()) error(failures.joinToString("\n"))
        val summary = "${completed.size} of ${files.size} saved." + if (failures.isEmpty()) "" else "\n" + failures.joinToString("\n")
        Result(completed, summary, mime)
    }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages.orEmpty()
        if (pages.isEmpty()) return@rememberLauncherForActivityResult
        run("Saving your scan") { progress ->
            val dir = java.nio.file.Files.createTempDirectory(App.instance.cacheDir.toPath(), "scan-").toFile()
            try {
                val images = withContext(kotlinx.coroutines.Dispatchers.IO) { pages.map { page ->
                    ToolJobs.checkpoint()
                    ctx.importUri(page.imageUri, dir, "jpg") ?: error("A scanned page could not be read")
                } }
                val raw = File(dir, "scan.pdf")
                val pagesIn = if (scanMode == "ID card") listOf(withContext(kotlinx.coroutines.Dispatchers.Default) { composeIdCard(images, File(dir, "card.jpg")) }) else images
                // An ID card page is already drawn at real size on A4, so it goes in as A4 whatever paper is chosen.
                val idCard = scanMode == "ID card"
                withContext(MuBg) { PdfTools.imagesToPdf(pagesIn.map { it.path }, raw.path, idCard || paper != "Image size", quality, if (idCard) "A4" else paper, dpi, colour, progress, fullPage = idCard) }
                val target = Library.uniqueFile(out, "Scan " + (if (scanMode == "Document") "" else "$scanMode ") + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.UK).format(Date()) + ".pdf")
                val message = if (scanScript == "Off") {
                    raw.copyTo(target)
                    "Scan saved."
                } else try {
                    val count = Ocr.makeSearchable(raw.path, target.path, progress, scanScript)
                    "Scan saved. Text recognised on $count of ${pages.size} pages."
                } catch (stop: kotlinx.coroutines.CancellationException) { throw stop }
                catch (error: Exception) {
                    raw.copyTo(target, overwrite = true)
                    "Scan saved. OCR could not finish: ${error.message ?: "recognition failed"}."
                }
                Result(listOf(target), message)
            } finally { dir.deleteRecursively() }
        }
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        run("Building PDF") { p ->
            val dir = App.workFile("images").also { it.deleteRecursively() }
            val files = withContext(kotlinx.coroutines.Dispatchers.IO) { uris.map { ctx.importUri(it, dir, "jpg") ?: error("A selected picture could not be read") } }
            val target = Library.uniqueFile(out, "Pictures " + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.UK).format(Date()) + ".pdf")
            withContext(MuBg) { PdfTools.imagesToPdf(files.map { it.absolutePath }, target.absolutePath, true, progress = p) }
            Result(listOf(target), "${files.size} picture(s) saved as one PDF.")
        }
    }
    val pickAny = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val src = withContext(kotlinx.coroutines.Dispatchers.IO) {
                ctx.importUri(uri, App.workFile("convert").also { it.deleteRecursively() })
            }
            if (src == null) ctx.toast("The file could not be read.") else {
                inputRequest = PdfInputRequest(listOf(src), warnSigned = true) { passwords ->
                    run("Converting to PDF") {
                        val target = Library.uniqueFile(out, src.name.substringBeforeLast('.') + ".pdf")
                        withContext(MuBg) { PdfTools.anyToPdf(src.absolutePath, target.absolutePath, passwords[src.path]) }
                        Result(listOf(target), "Converted to PDF.")
                    }
                }
            }
        }
    }

    fun start(t: T) {
        when (t) {
            T.BLANK -> createBlank = true
            T.SCAN -> scanOptions = true
            T.IMG2PDF -> pickImages.launch("image/*")
            T.ANY2PDF -> pickAny.launch(arrayOf("*/*"))
            else -> picking = t
        }
    }

    if (scanOptions) FormDialog("Scan settings", emptyList(), "Open scanner", onDismiss = { scanOptions = false }, extra = {
        @Composable fun options(label: String, values: List<String>, selected: String, choose: (String) -> Unit) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState())) { values.forEach { FilterChip(it == selected, { choose(it) }, { Text(Ocr.label(it)) }) } }
        }
        options("Type", listOf("Document", "ID card", "Receipt", "Whiteboard"), scanMode) {
            scanMode = it
            when (it) { "Receipt" -> { paper = "Image size"; colour = "Greyscale" }; "Whiteboard" -> { paper = "Image size"; colour = "Colour" }; else -> paper = "A4" }
        }
        if (scanMode == "ID card") Text("Scan the front, then the back. Both sides go on one A4 page at their real size.", style = MaterialTheme.typography.bodySmall)
        // ID cards are always laid out at real size on A4, so the paper choice doesn't apply to them.
        if (scanMode != "ID card") options("Paper", listOf("A4", "A3", "Letter", "Image size"), paper) { paper = it }
        options("Colour", listOf("Colour", "Greyscale", "Black and white"), colour) { colour = it }
        options("Resolution limit (dpi)", listOf("150", "200", "300"), dpi.toString()) { dpi = it.toInt() }
        options("Image quality (%)", listOf("65", "85", "100"), quality.toString()) { quality = it.toInt() }
        options("Searchable text", listOf("Off") + Ocr.scripts, scanScript) { scanScript = it }
    }) {
        scanOptions = false
                val opts = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(if (scanMode == "ID card") 2 else 60)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
                if (activity == null) ctx.toast("The scanner could not open from this screen.") else {
                    GmsDocumentScanning.getClient(opts).getStartScanIntent(activity)
                        .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
                        .addOnFailureListener { ctx.toast("The scanner could not start. It needs Google Play services and may be downloading on first use. Try again in a minute.") }
                }
    }
    var workflows by remember { mutableStateOf(uk.jj.pdfpro.pdf.Workflows.all()) }
    var runWorkflow by remember { mutableStateOf<uk.jj.pdfpro.pdf.Workflows.Workflow?>(null) }
    var editWorkflow by remember { mutableStateOf<Int?>(null) } // -1 = new
    runWorkflow?.let { wf ->
        FilePickerDialog("Run “${wf.name}” on…", multi = true, onDismiss = { runWorkflow = null }) { files ->
            runWorkflow = null
            inputRequest = PdfInputRequest(files.map { File(it.path) }, warnSigned = true) { passwords ->
                run(wf.name) { p ->
                    val done = ArrayList<File>(); val failed = ArrayList<String>()
                    files.forEachIndexed { i, f ->
                        val target = named(f, wf.name.lowercase(Locale.UK))
                        try { withContext(MuBg) { uk.jj.pdfpro.pdf.Workflows.run(wf, File(f.path), target, passwords[f.path]) { step, steps -> p(i * steps + step, files.size * steps) } }; done.add(target) }
                        catch (stop: kotlinx.coroutines.CancellationException) { target.delete(); throw stop }
                        catch (e: Exception) { target.delete(); failed.add("${f.name}: ${e.message ?: "failed"}") }
                    }
                    if (done.isEmpty()) error(failed.joinToString("\n"))
                    Result(done, "${wf.name}: ${done.size} of ${files.size} done." + if (failed.isEmpty()) "" else "\n" + failed.joinToString("\n"))
                }
            }
        }
    }
    editWorkflow?.let { index ->
        WorkflowEditor(if (index >= 0) workflows[index] else null, onDismiss = { editWorkflow = null },
            onDelete = if (index >= 0) ({ workflows = workflows.filterIndexed { i, _ -> i != index }; uk.jj.pdfpro.pdf.Workflows.save(workflows); editWorkflow = null }) else null,
        ) { wf -> workflows = if (index >= 0) workflows.mapIndexed { i, o -> if (i == index) wf else o } else workflows + wf; uk.jj.pdfpro.pdf.Workflows.save(workflows); editWorkflow = null }
    }
    var editShortcut by remember { mutableStateOf(false) }
    var signShortcut by remember { mutableStateOf(false) }
    if (signShortcut) FilePickerDialog("Choose a PDF to sign", multi = false, onDismiss = { signShortcut = false }) { files ->
        signShortcut = false
        files.firstOrNull()?.let { Reader.open(it.path); Reader.current?.startSigning = true }
    }
    androidx.compose.runtime.LaunchedEffect(shortcut) {
        if (shortcut == "EDIT") editShortcut = true else if (shortcut == "SIGN") signShortcut = true else T.entries.firstOrNull { it.name == shortcut }?.let { start(it) }
        if (shortcut != null) consumed()
    }
    if (editShortcut) FilePickerDialog("Choose a PDF to edit", multi = false, onDismiss = { editShortcut = false }) { files ->
        editShortcut = false
        files.firstOrNull()?.let { Reader.open(it.path); Reader.current?.startEditing = true }
    }

    val notificationsOff = android.os.Build.VERSION.SDK_INT >= 33 && App.prefs.bool("askedPdfJobNotifications") &&
        ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
    val openNotificationSettings = {
        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    if (scanHub) ScanHub(paper, colour, scanScript, onScan = { start(T.SCAN) }, onPictures = { start(T.IMG2PDF) }, onOcr = { start(T.OCR) })
    else {
        var filter by remember { mutableStateOf("") }
        val shown = T.entries.filter { filter.isBlank() || it.title.contains(filter, true) || it.about.contains(filter, true) }
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Adaptive(160.dp), Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { ProHeader("Tools", "${T.entries.size} tools, all included") }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { SearchField(filter, { filter = it }, "Find a tool") }
            if (notificationsOff) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { TextButton(onClick = openNotificationSettings) { Text("Turn on progress notifications for long jobs") } }
            if (filter.isBlank()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { ProSection("Workflows", Modifier.padding(start = 0.dp), action = { TextButton(onClick = { editWorkflow = -1 }) { Text("New") } }) }
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        workflows.forEachIndexed { i, wf ->
                            GlassCard(Modifier.width(220.dp), padding = 14.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconBadge(ProIcons.Bolt, Hue.Gold, 36.dp, 18.dp); Spacer(Modifier.width(10.dp))
                                    Text(wf.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(wf.steps.joinToString(" → ") { it.title }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, minLines = 3)
                                Row {
                                    TextButton(onClick = { runWorkflow = wf }) { Text("Run") }
                                    TextButton(onClick = { editWorkflow = i }) { Text("Edit") }
                                }
                            }
                        }
                    }
                }
            }
            for (section in shown.map { it.section }.distinct()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { ProSection(section, Modifier.padding(start = 0.dp)) }
                items(shown.filter { it.section == section }.size) { i ->
                    val t = shown.filter { it.section == section }[i]
                    ToolTile(t.icon, t.title, t.hue, Modifier.fillMaxWidth().height(150.dp), t.about) { start(t) }
                }
            }
        }
    }

    if (createBlank) {
        val name = remember { Field("Document name", "Untitled") }
        val count = remember { Field("Pages (1–500)", "1", number = true) }
        var paper by remember { mutableStateOf("A4") }
        var landscape by remember { mutableStateOf(false) }
        val sizes = mapOf("A5" to (420f to 595f), "A4" to (595f to 842f), "A3" to (842f to 1191f), "Letter" to (612f to 792f))
        FormDialog("New document", listOf(name, count), "Create", onDismiss = { createBlank = false }, extra = {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (key in sizes.keys) FilterChip(paper == key, { paper = key }, { Text(key) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Landscape", Modifier.weight(1f)); Switch(landscape, { landscape = it }) }
        }) {
            val n = count.value.toIntOrNull()
            val base = name.value.trim().removeSuffix(".pdf")
            if (n == null || n !in 1..500 || base.isBlank() || base.any { it == '/' || it == '\\' || it.isISOControl() }) {
                ctx.toast("Enter a filename and a page count from 1 to 500.")
            } else {
                val (w, h) = sizes.getValue(paper)
                createBlank = false
                run("Creating document") {
                    val target = Library.uniqueFile(out, "$base.pdf")
                    withContext(MuBg) { PdfTools.blank(target, if (landscape) h else w, if (landscape) w else h, n) }
                    Result(listOf(target), "$n page${if (n == 1) "" else "s"} · $paper")
                }
            }
        }
    }
    picking?.let { t ->
        val multi = t in setOf(T.MERGE, T.COMPARE, T.COMPRESS, T.WATERMARK, T.PROTECT, T.PDF2TXT, T.PDF2DOCX, T.PDF2XLSX)
        FilePickerDialog(if (t == T.COMPARE) "Pick original, then revision" else if (t == T.MERGE) "Pick the PDFs to merge, in order" else if (multi) "Pick one or more PDFs" else "Pick a PDF", multi = multi, onDismiss = { picking = null }) { files ->
            picking = null
            val f = files.first()
            val proceed: (Map<String, String>) -> Unit = { passwords ->
                when (t) {
                T.COMPARE -> if (files.size != 2) ctx.toast("Choose exactly two PDFs, original first.") else run("Comparing pages") { p ->
                    val target = named(f, "comparison")
                    val n = withContext(MuBg) { uk.jj.pdfpro.pdf.RevisionDiff.compare(f.path, files[1].path, target, passwords[f.path], passwords[files[1].path], p) }
                    if (n == 0) Result(emptyList(), "No visual differences found at the comparison resolution.")
                    else Result(listOf(target), "$n changed page(s). The report compares pages by their position in each file.")
                }
                T.MERGE -> if (files.size < 2) ctx.toast("Pick at least two PDFs to merge.") else run("Merging") { p ->
                    val target = named(f, "merged"); withContext(MuBg) { PdfTools.merge(files.map { it.path }, target.absolutePath, p, passwords) }; Result(listOf(target), "${files.size} PDFs merged.")
                }
                T.FLATTEN -> run("Flattening") { val target = named(f, "flattened"); withContext(MuBg) { PdfTools.flatten(f.path, target.absolutePath, passwords[f.path]) }; Result(listOf(target), "Flattened copy saved.") }
                T.PDF2DOCX -> run("Converting to Word") { p -> batch(files, "text", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", p) { input, target -> Office.toDocx(input.path, target.path, passwords[input.path]) } }
                T.PDF2XLSX -> run("Converting to Excel") { p -> batch(files, "tables", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", p) { input, target -> Office.toXlsx(input.path, target.path, passwords[input.path]) } }
                T.PDF2PPTX -> run("Converting to PowerPoint") { p -> batch(files, "slides", "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", p) { input, target -> Office.toPptx(input.path, target.path, passwords[input.path]) } }
                T.PDF2EPUB -> run("Making an ebook") { p -> batch(files, "ebook", "epub", "application/epub+zip", p) { input, target -> Office.toEpub(input.path, target.path, passwords[input.path]) } }
                T.PDF2HTML -> run("Making a web page") { p -> batch(files, "web page", "html", "text/html", p) { input, target -> Office.toHtml(input.path, target.path, passwords[input.path]) } }
                T.PDFA -> run("Making archive copies") { p -> batch(files, "PDF-A", progress = p) { input, target -> uk.jj.pdfpro.pdf.Archive.toPdfA(input.path, target.path, passwords[input.path]) } }
                T.PDF2TXT -> run("Saving text") { p -> batch(files, "text", "txt", "text/plain", p) { input, target -> PdfTools.toText(input.path, target.path, passwords[input.path]) } }
                    else -> params = Triple(t, files, passwords)
                }
            }
            // Every tool that rewrites a PDF warns about signed input, including cleaning and removing a password.
            inputRequest = PdfInputRequest(
                files.map { File(it.path) },
                warnSigned = t in setOf(T.MERGE, T.FLATTEN, T.OCR, T.SPLIT, T.COMPRESS, T.PROTECT, T.NUMBERS, T.HEADFOOT, T.WATERMARK, T.SANITISE, T.UNLOCK),
                ready = proceed,
            )
        }
    }

    inputRequest?.let { PdfPasswordGate(it) { inputRequest = null } }

    params?.let { (t, files, passwords) ->
        val f = files.first()
        val close = { params = null }
        when (t) {
            T.OCR -> {
                val range = remember { Field("Pages (blank for all)", "") }
                var script by remember { mutableStateOf("Latin") }
                FormDialog("Make searchable", listOf(range), "Recognise", "Select the writing system and pages, for example 1, 3-5. Existing text is retained.", onDismiss = close, extra = {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        for (item in Ocr.scripts) FilterChip(script == item, { script = item }, { Text(Ocr.label(item)) })
                    }
                }) {
                    close()
                    run("Recognising ${Ocr.label(script)} text") { progress ->
                        val target = named(f, "searchable")
                        val count = Ocr.makeSearchable(f.path, target.path, progress, script, range.value, passwords[f.path])
                        if (count == 0) { target.delete(); Result(emptyList(), "No new text found on the selected pages.") }
                        else Result(listOf(target), "$count page${if (count == 1) "" else "s"} made searchable.")
                    }
                }
            }
            T.SPLIT -> {
                val n = remember { Field("Pages in each file", "1", number = true) }
                FormDialog("Split", listOf(n), "Split", "${f.name} has ${f.pages} pages.", onDismiss = close) {
                    close(); val every = n.value.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    run("Splitting") { val list = withContext(MuBg) { PdfTools.split(f.path, every, out, f.name.removeSuffix(".pdf"), passwords[f.path]) }; Result(list, "Split into ${list.size} files.") }
                }
            }
            T.COMPRESS -> {
                var level by remember { mutableIntStateOf(1) }
                FormDialog("Compress", emptyList(), "Compress", "Smaller files have softer pictures. Text stays sharp at every level.", onDismiss = close, extra = {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Light", "Balanced", "Smallest", "Lossless").forEachIndexed { i, l -> FilterChip(level == i, { level = i }, { Text(l) }) } }
                }) {
                    close()
                    run("Compressing") { p ->
                        batch(files, "smaller", progress = p) { input, target ->
                            check(PdfTools.compress(input.path, target.path, level, password = passwords[input.path]) > 0) { "This setting produced no size saving" }
                        }
                    }
                }
            }
            T.PROTECT -> {
                val open = remember { Field("Password to open (leave empty for none)", password = true) }
                val owner = remember { Field("Password to change permissions", password = true) }
                var print by remember { mutableStateOf(true) }; var copy by remember { mutableStateOf(true) }
                var edit by remember { mutableStateOf(false) }; var annotate by remember { mutableStateOf(true) }
                FormDialog("Add a password", listOf(open, owner), "Protect", onDismiss = close, extra = {
                    for ((l, v, set) in listOf(Triple("Allow printing", print) { b: Boolean -> print = b }, Triple("Allow copying text", copy) { b: Boolean -> copy = b }, Triple("Allow editing pages", edit) { b: Boolean -> edit = b }, Triple("Allow notes and form filling", annotate) { b: Boolean -> annotate = b }))
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(l, Modifier.weight(1f)); Switch(v, set) }
                }) {
                    val restricted = !(print && copy && edit && annotate)
                    if (open.value.isEmpty() && owner.value.isEmpty()) ctx.toast("Enter at least one password.")
                    else if (restricted && (owner.value.isEmpty() || owner.value == open.value)) ctx.toast("To restrict printing, copying or editing, enter a different password to change permissions. Anyone with that password can change everything.")
                    else { close(); run("Protecting") { p -> batch(files, "protected", progress = p) { input, target -> PdfTools.protect(input.path, target.path, open.value, owner.value, print, copy, edit, annotate, passwords[input.path]) } } }
                }
            }
            T.SANITISE -> {
                var comments by remember { mutableStateOf(false) }
                FormDialog("Remove hidden data", emptyList(), "Clean", "A cleaned copy is saved next to the original. Visible page content is not changed.", onDismiss = close, extra = {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Also remove comments, notes and markup", Modifier.weight(1f)); Switch(comments, { comments = it }) }
                }) {
                    close(); run("Removing hidden data") {
                        val target = named(f, "cleaned")
                        val r = withContext(MuBg) { PdfTools.sanitise(f.path, target.absolutePath, passwords[f.path], comments) }
                        val removedText = if (r.removed.isEmpty()) "Nothing hidden was found." else "Removed: " + r.removed.joinToString(", ") + "."
                        Result(listOf(target), if (r.retained.isEmpty()) "$removedText The saved copy was checked again." else "$removedText Still present, so not a clean copy: " + r.retained.joinToString(", ") + ". Check it before sharing.")
                    }
                }
            }
            T.UNLOCK -> {
                val pw = remember { Field("Current password", password = true) }
                if (pw.value.isEmpty()) passwords[f.path]?.let { pw.value = it }
                FormDialog("Remove a password", listOf(pw), "Unlock", "The copy saved is no longer signed: any digital signature on the original won't apply to it.", onDismiss = close) {
                    close(); run("Unlocking") { val target = named(f, "unlocked"); withContext(MuBg) { PdfTools.unlock(f.path, pw.value, target.absolutePath) }; Result(listOf(target), "Unlocked copy saved.") }
                }
            }
            T.NUMBERS -> {
                val fmt = remember { Field("Text ({n} = number, {total} = last number, {count} = pages numbered)", "Page {n} of {total}") }
                val start = remember { Field("Start counting at", "1", number = true) }
                var pos by remember { mutableIntStateOf(0) }; var skip by remember { mutableStateOf(false) }
                FormDialog("Page numbers", listOf(fmt, start), "Add", onDismiss = close, extra = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Bottom centre", "Bottom right", "Top right").forEachIndexed { i, l -> val v = intArrayOf(0, 1, 4)[i]; FilterChip(pos == v, { pos = v }, { Text(l) }) } }
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Skip the first page", Modifier.weight(1f)); Switch(skip, { skip = it }) }
                }) {
                    close(); run("Adding numbers") { val target = named(f, "numbered"); withContext(MuBg) { PdfTools.pageNumbers(f.path, target.absolutePath, pos, start.value.toIntOrNull() ?: 1, fmt.value, 10f, skip, passwords[f.path]) }; Result(listOf(target), "Numbered copy saved.") }
                }
            }
            T.HEADFOOT -> {
                val h = remember { Field("Header") }; val ft = remember { Field("Footer") }
                FormDialog("Header and footer", listOf(h, ft), "Add", "Use {n} for the page number and {total} for the last page.", onDismiss = close) {
                    close(); run("Adding header and footer") { val target = named(f, "headed"); withContext(MuBg) { PdfTools.headerFooter(f.path, target.absolutePath, h.value, ft.value, 9f, passwords[f.path]) }; Result(listOf(target), "Copy saved.") }
                }
            }
            T.WATERMARK -> {
                val text = remember { Field("Text", "DRAFT") }
                var opacity by remember { mutableFloatStateOf(0.18f) }; var diagonal by remember { mutableStateOf(true) }
                FormDialog("Watermark", listOf(text), "Add", onDismiss = close, extra = {
                    Text("Strength"); androidx.compose.material3.Slider(opacity, { opacity = it }, valueRange = 0.05f..0.6f)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Diagonal", Modifier.weight(1f)); Switch(diagonal, { diagonal = it }) }
                }) {
                    close(); if (text.value.isNotBlank()) run("Adding watermark") { p ->
                        batch(files, "watermarked", progress = p) { input, target -> PdfTools.watermark(input.path, target.path, text.value, (420f / maxOf(3, text.value.length)).coerceIn(28f, 96f), opacity, if (diagonal) 45f else 0f, 0xFF808080.toInt(), passwords[input.path]) }
                    }
                }
            }
            T.PDF2IMG -> {
                var jpeg by remember { mutableStateOf(true) }; var dpi by remember { mutableIntStateOf(150) }
                FormDialog("PDF to pictures", emptyList(), "Convert", onDismiss = close, extra = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { FilterChip(jpeg, { jpeg = true }, { Text("JPG") }); FilterChip(!jpeg, { jpeg = false }, { Text("PNG") }) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (d in listOf(100, 150, 300)) FilterChip(dpi == d, { dpi = d }, { Text(if (d == 100) "Small" else if (d == 150) "Medium" else "Print quality") }) }
                }) {
                    close(); run("Saving pictures") { p ->
                        val dir = File(out, f.name.removeSuffix(".pdf") + " pages").apply { mkdirs() }
                        val list = withContext(MuBg) { PdfTools.toImages(f.path, dir, f.name.removeSuffix(".pdf"), dpi, jpeg, progress = p, password = passwords[f.path]) }
                        Result(list, "${list.size} picture(s) exported.", if (jpeg) "image/jpeg" else "image/png")
                    }
                }
            }
            else -> close()
        }
    }

    busy?.let { BusyDialog(it, progress, ToolJobs::requestCancel) }
    ToolJobs.result?.let { r ->
        AlertDialog(onDismissRequest = { ToolJobs.result = null }, title = { Text("Operation result") },
            text = { Text(r.message + if (r.files.isEmpty()) "" else "\n\nSaved to " + App.outputLocation(if (r.files.size == 1) r.files[0] else r.files[0].parentFile!!)) },
            confirmButton = {
                if (r.files.isEmpty()) TextButton(onClick = { ToolJobs.result = null }) { Text("OK") }
                else TextButton(onClick = { ToolJobs.result = null; val f = r.files.first(); if (f.name.endsWith(".pdf", true)) Reader.open(f.absolutePath) else ctx.openWith(f, r.mime) }) { Text("Open") }
            },
            dismissButton = { if (r.files.isNotEmpty()) Row { TextButton(onClick = { ctx.shareFiles(r.files, r.mime) }) { Text("Share") }; TextButton(onClick = { ToolJobs.result = null }) { Text("Close") } } })
    }
}


/** The Scan tab: a large start button, quick routes to pictures and OCR, and the latest scans. */
@Composable
private fun ScanHub(paper: String, colour: String, script: String, onScan: () -> Unit, onPictures: () -> Unit, onOcr: () -> Unit) {
    val rev = Library.revision.intValue
    val scans by androidx.compose.runtime.produceState(emptyList<PdfFile>(), rev) {
        value = withContext(kotlinx.coroutines.Dispatchers.IO) { App.db.allFiles().filter { it.name.startsWith("Scan ") }.sortedByDescending { it.mtime }.take(12) }
    }
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "scan")
    val sweep by pulse.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2200), androidx.compose.animation.core.RepeatMode.Reverse), label = "line")
    val accent = MaterialTheme.colorScheme.primary
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item { ProHeader("Scan", "Paper to a clean, searchable PDF") }
        item {
            GlassCard(Modifier.fillMaxWidth().padding(16.dp), onClick = onScan, padding = 20.dp) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(170.dp)) {
                    val w = size.width * 0.46f; val h = size.height * 0.9f
                    val tl = androidx.compose.ui.geometry.Offset((size.width - w) / 2f, (size.height - h) / 2f)
                    drawRoundRect(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.92f), tl, androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(14f))
                    for (k in 0..5) drawRoundRect(androidx.compose.ui.graphics.Color(0xFF2A2B30).copy(alpha = 0.35f), tl + androidx.compose.ui.geometry.Offset(w * 0.14f, h * (0.16f + k * 0.12f)),
                        androidx.compose.ui.geometry.Size(w * (if (k == 5) 0.4f else 0.72f), h * 0.04f), androidx.compose.ui.geometry.CornerRadius(6f))
                    val m = 14.dp.toPx(); val arm = 22.dp.toPx(); val sw = 3.dp.toPx()
                    val o = tl - androidx.compose.ui.geometry.Offset(m, m); val e = tl + androidx.compose.ui.geometry.Offset(w + m, h + m)
                    val cap = androidx.compose.ui.graphics.StrokeCap.Round
                    drawLine(accent, o, o + androidx.compose.ui.geometry.Offset(arm, 0f), sw, cap); drawLine(accent, o, o + androidx.compose.ui.geometry.Offset(0f, arm), sw, cap)
                    drawLine(accent, androidx.compose.ui.geometry.Offset(e.x, o.y), androidx.compose.ui.geometry.Offset(e.x - arm, o.y), sw, cap); drawLine(accent, androidx.compose.ui.geometry.Offset(e.x, o.y), androidx.compose.ui.geometry.Offset(e.x, o.y + arm), sw, cap)
                    drawLine(accent, androidx.compose.ui.geometry.Offset(o.x, e.y), androidx.compose.ui.geometry.Offset(o.x + arm, e.y), sw, cap); drawLine(accent, androidx.compose.ui.geometry.Offset(o.x, e.y), androidx.compose.ui.geometry.Offset(o.x, e.y - arm), sw, cap)
                    drawLine(accent, e, e - androidx.compose.ui.geometry.Offset(arm, 0f), sw, cap); drawLine(accent, e, e - androidx.compose.ui.geometry.Offset(0f, arm), sw, cap)
                    val y = tl.y + h * sweep
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, accent.copy(alpha = 0.35f)), y - 40f, y), tl.copy(y = y - 40f), androidx.compose.ui.geometry.Size(w, 40f))
                    drawLine(accent, androidx.compose.ui.geometry.Offset(tl.x - 6f, y), androidx.compose.ui.geometry.Offset(tl.x + w + 6f, y), 2.dp.toPx(), cap)
                }
                Spacer(Modifier.height(18.dp))
                Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(ProIcons.Camera, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text("Start scanning", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(10.dp))
                Text("Edges found and straightened · $paper · $colour · ${if (script == "Off") "no OCR" else "searchable (${Ocr.label(script)})"}",
                    Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolTile(ProIcons.Image, "Pictures to PDF", Hue.Blue, Modifier.weight(1f), "From your gallery", onPictures)
                ToolTile(ProIcons.Ocr, "Make searchable", Hue.Green, Modifier.weight(1f), "OCR an existing PDF", onOcr)
            }
        }
        if (scans.isNotEmpty()) item { ProSection("Recent scans") }
        items(scans.size) { i -> FileRow(scans[i], { Reader.open(scans[i].path) }, null) }
    }
}


/** Builds or edits a workflow: a name and an ordered list of steps with their settings. */
@Composable
private fun WorkflowEditor(start: uk.jj.pdfpro.pdf.Workflows.Workflow?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (uk.jj.pdfpro.pdf.Workflows.Workflow) -> Unit) {
    var name by remember { mutableStateOf(start?.name ?: "") }
    // Edits work on copies of each step, so Cancel leaves the saved workflow exactly as it was.
    val steps = remember { androidx.compose.runtime.mutableStateListOf<uk.jj.pdfpro.pdf.Workflows.Step>().apply { start?.steps?.map { uk.jj.pdfpro.pdf.Workflows.Step(it.kind, org.json.JSONObject(it.params.toString())) }?.let(::addAll) } }
    var tick by remember { mutableIntStateOf(0) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (start == null) "New workflow" else "Edit workflow") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") })
                tick.let {
                    steps.forEachIndexed { i, step ->
                        GlassCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${i + 1}. ${step.title}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(enabled = i > 0, onClick = { steps.add(i - 1, steps.removeAt(i)) }) { Text("↑") }
                                TextButton(onClick = { steps.removeAt(i) }) { Text("✕") }
                            }
                            val p = step.params
                            when (step.kind) {
                                "ocr" -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (sc in Ocr.scripts) FilterChip(p.optString("script", "Latin") == sc, { p.put("script", sc); tick++ }, { Text(Ocr.label(sc)) })
                                }
                                "compress" -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Light", "Balanced", "Smallest").forEachIndexed { k, l -> FilterChip(p.optInt("level", 1) == k, { p.put("level", k); tick++ }, { Text(l) }) }
                                }
                                "watermark" -> androidx.compose.material3.OutlinedTextField(p.optString("text", "DRAFT"), { p.put("text", it); tick++ }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Watermark text") })
                                "numbers" -> androidx.compose.material3.OutlinedTextField(p.optString("format", "Page {n} of {total}"), { p.put("format", it); tick++ }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Format") })
                                "headerfooter" -> {
                                    androidx.compose.material3.OutlinedTextField(p.optString("header"), { p.put("header", it); tick++ }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Header") })
                                    androidx.compose.material3.OutlinedTextField(p.optString("footer"), { p.put("footer", it); tick++ }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Footer") })
                                }
                                "clean" -> Row(verticalAlignment = Alignment.CenterVertically) { Text("Remove comments too", Modifier.weight(1f)); Switch(p.optBoolean("comments"), { p.put("comments", it); tick++ }) }
                                "protect" -> androidx.compose.material3.OutlinedTextField(p.optString("password"), { p.put("password", it); tick++ }, Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text(if (p.optString("secret").isNotEmpty() && p.optString("password").isEmpty()) "Password for the result (kept; type to change)" else "Password for the result") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                            }
                        }
                    }
                }
                Text("Add a step", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((k, l) in uk.jj.pdfpro.pdf.Workflows.KINDS) androidx.compose.material3.AssistChip(onClick = { steps.add(uk.jj.pdfpro.pdf.Workflows.Step(k)); tick++ }, label = { Text(l) })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && steps.isNotEmpty() && steps.none { it.kind == "protect" && it.params.optString("password").length < 4 && it.params.optString("secret").isEmpty() }, onClick = {
                onSave(uk.jj.pdfpro.pdf.Workflows.Workflow(name.trim(), steps.map { uk.jj.pdfpro.pdf.Workflows.Step(it.kind, org.json.JSONObject(it.params.toString())) }))
            }) { Text("Save") }
        },
        dismissButton = { Row { onDelete?.let { TextButton(onClick = it) { Text("Delete") } }; TextButton(onClick = onDismiss) { Text("Cancel") } } },
    )
}


/** Puts the front and back of an ID-sized card (85.6 × 54 mm) at real size on one A4 page, at 200 dpi. */
private fun composeIdCard(sides: List<File>, out: File): File {
    val dpi = 200f
    val pageW = (210f / 25.4f * dpi).toInt(); val pageH = (297f / 25.4f * dpi).toInt()
    val cardW = (85.6f / 25.4f * dpi); val cardH = (54f / 25.4f * dpi)
    val page = android.graphics.Bitmap.createBitmap(pageW, pageH, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(page); c.drawColor(android.graphics.Color.WHITE)
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
    sides.take(2).forEachIndexed { i, f ->
        val bmp = PdfTools.loadUpright(f.path, 2000) ?: return@forEachIndexed
        // Cards photographed upright are turned to landscape first.
        val src = if (bmp.height > bmp.width) android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(90f) }, true) else bmp
        val left = (pageW - cardW) / 2f; val top = pageH * 0.12f + i * (cardH + pageH * 0.06f)
        c.drawBitmap(src, null, android.graphics.RectF(left, top, left + cardW, top + cardH), paint)
        if (src !== bmp) src.recycle(); bmp.recycle()
    }
    java.io.FileOutputStream(out).use { page.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
    page.recycle()
    return out
}
