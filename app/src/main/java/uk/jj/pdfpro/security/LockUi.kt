package uk.jj.pdfpro.security

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.pdfpro.ui.IconBadge
import uk.jj.pdfpro.ui.ProBackground
import uk.jj.pdfpro.ui.ProIcons
import uk.jj.pdfpro.ui.Wordmark
import kotlin.math.roundToInt

/**
 * Full-screen unlock with PDF Pro's own PIN or password, and the fingerprint shortcut if it is on.
 * [onFingerprint] shows the system prompt and calls back with the unlocking key.
 */
@Composable
fun LockScreen(
    title: String,
    subtitle: String,
    onUnlocked: (ByteArray) -> Unit,
    onFingerprint: (((ByteArray) -> Unit) -> Unit)?,
    onCancel: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var entry by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(ProLock.waitMs()) }
    val shake = remember { Animatable(0f) }
    val pin = ProLock.kind == "pin"
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait = ProLock.waitMs() } }
    LaunchedEffect(Unit) { if (ProLock.fingerprintOn && onFingerprint != null) onFingerprint(onUnlocked) }

    fun submit() {
        if (busy || entry.isEmpty() || wait > 0) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { ProLock.check(entry) } }
            busy = false
            result.exceptionOrNull()?.let { error = it.message ?: "Couldn't check it. Try again."; return@launch }
            val kek = result.getOrNull()
            if (kek != null) { onUnlocked(kek); return@launch }
            entry = ""; wait = ProLock.waitMs()
            error = if (wait > 0) "Too many tries." else "That ${if (pin) "PIN" else "password"} isn't right."
            for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, spring(stiffness = 4000f))
        }
    }

    ProBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Wordmark(20f) }
                if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel") }
            }
            Spacer(Modifier.weight(0.6f))
            IconBadge(ProIcons.Lock, MaterialTheme.colorScheme.primary, 68.dp, 32.dp)
            Spacer(Modifier.height(18.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(26.dp))
            Box(Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }) {
                if (pin) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.height(18.dp)) {
                    val shown = maxOf(entry.length, 4)
                    repeat(shown.coerceAtMost(12)) { i ->
                        val filled = i < entry.length
                        Box(Modifier.size(14.dp).clip(CircleShape)
                            .background(if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    }
                } else OutlinedTextField(
                    entry, { entry = it; error = "" }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                when { wait > 0 -> "Try again in ${(wait + 999) / 1000} s."; busy -> "Checking…"; else -> error },
                color = if (wait > 0 || error.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.height(22.dp),
            )
            Spacer(Modifier.weight(0.4f))
            if (pin) Keypad(
                onDigit = { if (entry.length < 12) { entry += it; error = "" } },
                onBack = { entry = entry.dropLast(1) },
                onOk = ::submit,
                onFingerprint = if (ProLock.fingerprintOn && onFingerprint != null) ({ onFingerprint(onUnlocked) }) else null,
            ) else {
                Button(onClick = ::submit, enabled = entry.isNotEmpty() && wait == 0L && !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Unlock") }
                if (ProLock.fingerprintOn && onFingerprint != null) TextButton(onClick = { onFingerprint(onUnlocked) }) { Text("Use fingerprint") }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Keypad(onDigit: (String) -> Unit, onBack: () -> Unit, onOk: () -> Unit, onFingerprint: (() -> Unit)?) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("fp", "0", "ok"))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            for (k in row) {
                val enabled = k != "fp" || onFingerprint != null
                Box(
                    Modifier.size(72.dp).clip(CircleShape)
                        .background(if (k == "ok") MaterialTheme.colorScheme.primary else if (enabled) MaterialTheme.colorScheme.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(enabled = enabled) { when (k) { "fp" -> onFingerprint?.invoke(); "ok" -> onOk(); else -> onDigit(k) } },
                    contentAlignment = Alignment.Center,
                ) {
                    when (k) {
                        "ok" -> Text("OK", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleMedium)
                        "fp" -> if (onFingerprint != null) Icon(ProIcons.Fingerprint, "Fingerprint", tint = MaterialTheme.colorScheme.primary)
                        else -> Text(k, fontSize = 26.sp, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
        Row(Modifier.width(72.dp * 3 + 44.dp), horizontalArrangement = Arrangement.End) { TextButton(onClick = onBack) { Text("Delete") } }
    }
}

/**
 * Dialog that sets (or changes) the PIN or password. It asks for the new one twice. With
 * [needsOld] it first asks for the current one so the vault key can be moved across.
 */
@Composable
fun SetSecretDialog(needsOld: Boolean, onDismiss: () -> Unit, onSet: (kek: ByteArray) -> Unit) {
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(if (ProLock.kind == "password") "password" else "pin") }
    var old by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val minLen = if (kind == "pin") 4 else 8
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (needsOld) "Change PIN or password" else "Choose a PIN or password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("It locks the vault${if (ProLock.appLock == "own") " and the app" else ""}. It can't be recovered if forgotten, and neither can what's in the vault.",
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(kind == "pin", { kind = "pin"; first = ""; second = "" }, { Text("PIN") })
                    FilterChip(kind == "password", { kind = "password"; first = ""; second = "" }, { Text("Password") })
                }
                val keyboard = KeyboardOptions(keyboardType = if (kind == "pin") KeyboardType.NumberPassword else KeyboardType.Password)
                if (needsOld) OutlinedTextField(old, { old = it }, label = { Text("Current PIN or password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(first, { first = if (kind == "pin") it.filter(Char::isDigit).take(12) else it }, label = { Text(if (kind == "pin") "New PIN (4–12 digits)" else "New password (8 or more characters)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(second, { second = if (kind == "pin") it.filter(Char::isDigit).take(12) else it }, label = { Text("Type it again") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth())
                if (first.isNotEmpty()) Text(strength(first, kind), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                when {
                    first.length < minLen -> error = "Use at least $minLen ${if (kind == "pin") "digits" else "characters"}."
                    first != second -> error = "The two entries don't match."
                    else -> { busy = true; scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            runCatching {
                                val oldKek = if (needsOld) ProLock.check(old) ?: error("The current PIN or password isn't right.") else null
                                ProLock.setSecret(kind, first, oldKek)
                            }
                        }
                        busy = false
                        result.onSuccess(onSet).onFailure { error = it.message ?: "Could not set it." }
                    } }
                }
            }) { Text(if (busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A plain-English estimate of how long the secret would take to guess offline. */
fun strength(secret: String, kind: String): String {
    val pool = if (kind == "pin") 10.0 else listOf(secret.any { it.isLowerCase() } to 26, secret.any { it.isUpperCase() } to 26, secret.any { it.isDigit() } to 10, secret.any { !it.isLetterOrDigit() } to 33).filter { it.first }.sumOf { it.second }.toDouble().coerceAtLeast(10.0)
    val guesses = Math.pow(pool, secret.length.toDouble()) / 2
    val perSecond = 1000.0 // scrypt with 32 MiB per guess: a well-equipped attacker with a copy of the app data
    val seconds = guesses / perSecond
    return "Time to guess on a fast computer: " + when {
        seconds < 3600 -> "under an hour"
        seconds < 86400 -> "about ${(seconds / 3600).roundToInt()} hours"
        seconds < 86400 * 365 -> "about ${(seconds / 86400).roundToInt()} days"
        seconds < 86400 * 365 * 1000.0 -> "about ${(seconds / 86400 / 365).roundToInt()} years"
        else -> "thousands of years or more"
    } + "."
}
