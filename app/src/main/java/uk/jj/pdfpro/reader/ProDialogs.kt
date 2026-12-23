package uk.jj.pdfpro.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.pdfpro.forms.Autofill
import uk.jj.pdfpro.pdf.Redactor
import uk.jj.pdfpro.ui.toast

/** Finds personal details by pattern (and chosen words) across the document and marks them for redaction. */
@Composable
fun FindRedactDialog(s: Session, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chosen = remember { mutableStateMapOf<String, Boolean>().apply { putAll(mapOf("email" to true, "phone" to true, "ni" to true, "card" to true)) } }
    var words by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Find and redact") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("Matches are marked in red across every page. Check them, then press Apply redactions to remove them for good.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(4.dp))
                for (p in Redactor.PATTERNS) Row(Modifier.fillMaxWidth().clickable { chosen[p.key] = chosen[p.key] != true }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(chosen[p.key] == true, { chosen[p.key] = it }); Text(p.label)
                }
                OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth(), label = { Text("Also these words or names (comma separated)") })
                if (busy) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.width(20.dp)); Spacer(Modifier.width(10.dp)); Text("Searching…") }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                val keys = chosen.filterValues { it }.keys.toSet()
                val list = words.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                scope.launch {
                    // Each page is searched on its own, so a page that can't be read is named instead of looking like "no matches".
                    val found = s.read { d -> (0 until d.pageCount).map { p -> p to runCatching { Redactor.find(d, p, keys, list) }.getOrNull() } }
                    val failed = found.orEmpty().filter { it.second == null }.map { it.first + 1 }
                    val hits = found.orEmpty().mapNotNull { (p, h) -> h?.let { p to it } }
                    val total = hits.sumOf { it.second.size }
                    val error = if (total > 0) s.editAwait { d -> for ((p, list2) in hits) for ((_, quads) in list2) d.addRedactMark(p, null, quads) } else null
                    busy = false; onDismiss()
                    ctx.toast(when {
                        found == null -> "This document couldn't be searched, so nothing was marked."
                        error != null -> "Matches were found but couldn't be marked: ${error.message ?: "the document couldn't be changed"}."
                        total == 0 && failed.isEmpty() -> "Nothing matching was found."
                        total == 0 -> "Nothing matching was found on the pages that could be read. Page ${failed.joinToString()} couldn't be read: check it yourself."
                        failed.isEmpty() -> "$total found and marked. Check them, then press Apply redactions."
                        else -> "$total found and marked. Page ${failed.joinToString()} couldn't be read: check it yourself."
                    })
                }
            }) { Text("Find") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Shows which empty fields can be filled from My details, lets the user untick any, then fills them. */
@Composable
fun FillDetailsDialog(s: Session, onDismiss: () -> Unit, onEditDetails: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var proposals by remember { mutableStateOf<List<Autofill.Proposal>?>(null) }
    val off = remember { mutableStateListOf<Int>() }
    LaunchedEffect(Unit) {
        val details = withContext(Dispatchers.IO) { Autofill.load() }
        proposals = if (details.isEmpty()) emptyList() else s.read { Autofill.proposals(it, details) } ?: emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fill from my details") },
        text = {
            val list = proposals
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                when {
                    list == null -> CircularProgressIndicator()
                    list.isEmpty() -> Text("No empty fields matched your details. Add or check your details, or use Find blanks to make a flat form fillable first.")
                    else -> list.forEachIndexed { i, p ->
                        Row(Modifier.fillMaxWidth().clickable { if (i in off) off.remove(i) else off.add(i) }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(i !in off, { if (it) off.remove(i) else off.add(i) })
                            Column {
                                Text(p.value)
                                Text("${p.label} · page ${p.page + 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val list = proposals.orEmpty()
            if (list.isEmpty()) TextButton(onClick = { onDismiss(); onEditDetails() }) { Text("My details") }
            else TextButton(onClick = {
                val use = list.filterIndexed { i, _ -> i !in off }
                scope.launch {
                    val rejected = ArrayList<String>()
                    val error = s.editAwait { d -> for (p in use) if (!d.setWidgetText(p.page, p.index, p.value)) rejected.add("${p.label} (page ${p.page + 1})") }
                    val filled = use.size - rejected.size
                    ctx.toast(when {
                        error != null -> "The fields couldn't be filled: ${error.message ?: "the document couldn't be changed"}."
                        rejected.isEmpty() -> "$filled field${if (filled == 1) "" else "s"} filled."
                        else -> "$filled field${if (filled == 1) "" else "s"} filled. Not accepted: ${rejected.joinToString()}."
                    })
                }
                onDismiss()
            }) { Text("Fill") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Turns the blanks on a flat form (underscores and dotted lines) into fillable fields. */
@Composable
fun FindBlanksDialog(s: Session, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var blanks by remember { mutableStateOf<List<Autofill.Blank>?>(null) }
    LaunchedEffect(Unit) { blanks = s.read { d -> (0 until d.pageCount).flatMap { Autofill.findBlanks(d, it) } } ?: emptyList() }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Make this form fillable") },
        text = {
            val list = blanks
            when {
                list == null -> CircularProgressIndicator()
                list.isEmpty() -> Text("No blanks were found. This works on forms with underlines (____) or dotted lines to write on. Scanned forms need OCR first.")
                else -> Text("${list.size} blank${if (list.size == 1) "" else "s"} found on ${list.map { it.page }.distinct().size} page(s). Each becomes a text field you can type into, named after the words next to it.")
            }
        },
        confirmButton = {
            val list = blanks.orEmpty()
            TextButton(enabled = list.isNotEmpty(), onClick = {
                onDismiss()
                scope.launch {
                    val error = s.editAwait { d -> Autofill.addFields(d, list) }
                    s.view?.let { it.formHighlight = true; it.invalidate() }
                    ctx.toast(if (error == null) "${list.size} field${if (list.size == 1) "" else "s"} added." else "The fields couldn't be added: ${error.message ?: "the document couldn't be changed"}.")
                }
            }) { Text("Add fields") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Editor for My details. Saved encrypted on this phone. */
@Composable
fun DetailsEditor(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val values = remember { mutableStateMapOf<String, String>().apply { putAll(Autofill.load()) } }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("My details") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Used to fill in forms when you ask. Stored encrypted on this phone only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (item in Autofill.ITEMS) OutlinedTextField(values[item.key].orEmpty(), { values[item.key] = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(item.label) })
            }
        },
        confirmButton = { TextButton(onClick = { runCatching { Autofill.save(values.toMap()) }.onFailure { ctx.toast("Your details could not be saved.") }; onDismiss() }) { Text("Save") } },
        dismissButton = { Row { TextButton(onClick = { Autofill.clear(); onDismiss() }) { Text("Delete all") }; TextButton(onClick = onDismiss) { Text("Cancel") } } },
    )
}
