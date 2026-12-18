package uk.jj.pdfpro.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import uk.jj.pdfpro.App

/** Accent themes. "Signature" is PDF Pro's own gold; the rest can be picked in Settings. */
val THEMES = listOf(
    "signature" to "Signature gold", "sapphire" to "Sapphire", "emerald" to "Emerald", "amethyst" to "Amethyst",
    "rose" to "Rose", "copper" to "Copper", "graphite" to "Graphite", "wallpaper" to "Match my wallpaper",
)

/** Swatch shown for each theme in Settings. */
fun themeSwatch(key: String): Color = when (key) {
    "sapphire" -> Color(0xFF6E9BFF); "emerald" -> Color(0xFF3FCB8E); "amethyst" -> Color(0xFFB48CFF)
    "rose" -> Color(0xFFFF7FA3); "copper" -> Color(0xFFE8945A); "graphite" -> Color(0xFFB9BEC8)
    "wallpaper" -> Color(0xFF9AA0A6); else -> Color(0xFFF6CB52)
}

val DARK_MODES = listOf("system" to "Follow phone", "light" to "Light", "dark" to "Dark", "midnight" to "Midnight black")

/** Accent pair for each theme: (bright accent used on dark surfaces, deep accent used on light surfaces). */
private fun accents(theme: String): Pair<Color, Color> = when (theme) {
    "sapphire" -> Color(0xFF8DB0FF) to Color(0xFF2453C9)
    "emerald" -> Color(0xFF5FD9A3) to Color(0xFF0F7A4E)
    "amethyst" -> Color(0xFFC4A3FF) to Color(0xFF6A3FC9)
    "rose" -> Color(0xFFFF97B5) to Color(0xFFB8285A)
    "copper" -> Color(0xFFF0A673) to Color(0xFF9A4A16)
    "graphite" -> Color(0xFFD3D7DE) to Color(0xFF3F4652)
    else -> Color(0xFFF6CB52) to Color(0xFF8A6200)
}

private fun scheme(theme: String, dark: Boolean, midnight: Boolean): ColorScheme {
    val (bright, deep) = accents(theme)
    return if (dark) {
        val bg = if (midnight) Color(0xFF000000) else Color(0xFF0E0F12)
        darkColorScheme(
            primary = bright, onPrimary = Color(0xFF17130A),
            primaryContainer = lerp(bright, bg, 0.78f), onPrimaryContainer = lerp(bright, Color.White, 0.55f),
            secondary = lerp(bright, Color.White, 0.35f), onSecondary = Color(0xFF17130A),
            secondaryContainer = lerp(bright, bg, 0.84f), onSecondaryContainer = lerp(bright, Color.White, 0.6f),
            tertiary = Color(0xFF8FB4FF), tertiaryContainer = Color(0xFF1B2741), onTertiaryContainer = Color(0xFFD9E3FF),
            background = bg, onBackground = Color(0xFFECEBE7), surface = bg, onSurface = Color(0xFFECEBE7),
            surfaceVariant = if (midnight) Color(0xFF1A1A1C) else Color(0xFF24262B), onSurfaceVariant = Color(0xFFA9ABB2),
            surfaceContainerLowest = if (midnight) Color(0xFF000000) else Color(0xFF0B0C0E),
            surfaceContainerLow = if (midnight) Color(0xFF0A0A0B) else Color(0xFF131417),
            surfaceContainer = if (midnight) Color(0xFF111113) else Color(0xFF18191D),
            surfaceContainerHigh = if (midnight) Color(0xFF18181B) else Color(0xFF1F2025),
            surfaceContainerHighest = if (midnight) Color(0xFF202024) else Color(0xFF282A30),
            outline = Color(0xFF3A3C43), outlineVariant = Color(0xFF2A2C31),
            error = Color(0xFFFF8A80), errorContainer = Color(0xFF4A1512),
        )
    } else lightColorScheme(
        primary = deep, onPrimary = Color.White,
        primaryContainer = lerp(deep, Color.White, 0.84f), onPrimaryContainer = lerp(deep, Color.Black, 0.55f),
        secondary = lerp(deep, Color.Black, 0.2f), secondaryContainer = lerp(deep, Color.White, 0.88f), onSecondaryContainer = lerp(deep, Color.Black, 0.6f),
        tertiary = Color(0xFF2453C9), tertiaryContainer = Color(0xFFDCE6FF), onTertiaryContainer = Color(0xFF0E2766),
        background = Color(0xFFF6F5F1), onBackground = Color(0xFF16171A), surface = Color(0xFFF6F5F1), onSurface = Color(0xFF16171A),
        surfaceVariant = Color(0xFFE7E5DF), onSurfaceVariant = Color(0xFF5D5F66),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFAF7), surfaceContainer = Color(0xFFF0EEE9),
        surfaceContainerHigh = Color(0xFFEAE8E2), surfaceContainerHighest = Color(0xFFE3E1DA),
        outline = Color(0xFFC9C6BE), outlineVariant = Color(0xFFDDDAD3),
    )
}

private fun lerp(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

private val ProType = androidx.compose.material3.Typography().let { t ->
    fun androidx.compose.ui.text.TextStyle.tight(weight: FontWeight, spacing: Float) = copy(fontWeight = weight, letterSpacing = spacing.sp)
    t.copy(
        displaySmall = t.displaySmall.tight(FontWeight.Bold, -0.5f),
        headlineLarge = t.headlineLarge.tight(FontWeight.Bold, -0.5f),
        headlineMedium = t.headlineMedium.tight(FontWeight.Bold, -0.4f),
        headlineSmall = t.headlineSmall.tight(FontWeight.SemiBold, -0.2f),
        titleLarge = t.titleLarge.tight(FontWeight.SemiBold, -0.1f),
        titleMedium = t.titleMedium.tight(FontWeight.SemiBold, 0f),
        titleSmall = t.titleSmall.tight(FontWeight.SemiBold, 0.1f),
        labelLarge = t.labelLarge.tight(FontWeight.SemiBold, 0.1f),
    )
}

private val ProShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(30.dp),
)

/** True while the app is drawn in a dark scheme. Used for glows and glass that differ by mode. */
val LocalDark = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun PdfProTheme(content: @Composable () -> Unit) {
    val prefs = App.prefs
    val mode = prefs.darkMode
    val dark = when (mode) { "dark", "midnight" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    ProThemeFor(prefs.theme, dark, mode == "midnight", content)
}

/** The theme for an explicit accent and mode. Used by [PdfProTheme] and by screenshot tests. */
@Composable
fun ProThemeFor(theme: String, dark: Boolean, midnight: Boolean = false, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val colours = if (theme == "wallpaper" && android.os.Build.VERSION.SDK_INT >= 31) {
        val d = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        if (midnight) d.copy(background = Color.Black, surface = Color.Black) else d
    } else scheme(theme, dark, midnight)
    androidx.compose.runtime.CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(colorScheme = colours, typography = ProType, shapes = ProShapes, content = content)
    }
}

// ---- Small shared dialogs ----

class Field(val label: String, initial: String = "", val number: Boolean = false, val password: Boolean = false, val lines: Int = 1) {
    var value by mutableStateOf(initial)
}

@Composable
fun FormDialog(title: String, fields: List<Field>, confirm: String = "OK", note: String = "", onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium)
                for (f in fields) OutlinedTextField(
                    value = f.value, onValueChange = { f.value = it }, label = { Text(f.label) }, singleLine = f.lines == 1, minLines = f.lines,
                    keyboardOptions = KeyboardOptions(keyboardType = if (f.number) KeyboardType.Decimal else if (f.password) KeyboardType.Password else KeyboardType.Text),
                    visualTransformation = if (f.password) PasswordVisualTransformation() else VisualTransformation.None, modifier = Modifier.fillMaxWidth(),
                )
                extra()
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String = "OK", onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun BusyDialog(message: String, progress: Float?, cancel: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = {}, confirmButton = { cancel?.let { TextButton(onClick = it) { Text("Cancel") } } },
        title = { Text(message) },
        text = {
            Column {
                if (progress != null && progress > 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                if (progress != null && progress > 0f) Text("${(progress * 100).toInt()}%")
                Spacer(Modifier.height(4.dp))
            }
        },
    )
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int = -1, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, o ->
                    TextButton(onClick = { onDismiss(); onPick(i) }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (i == selected) "●" else "○", color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(o, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

val SWATCHES = listOf(0xFFFFD400, 0xFF7CFC6B, 0xFF5BC8FF, 0xFFFF8AD8, 0xFFFF9F43, 0xFFE11D48, 0xFF2563EB, 0xFF16A34A, 0xFF7C3AED, 0xFF111827, 0xFFFFFFFF).map { it.toInt() }

fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(java.util.Locale.UK, "%.1f GB", bytes / 1073741824.0)
    bytes >= 1L shl 20 -> String.format(java.util.Locale.UK, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

fun humanDate(ms: Long): String = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).format(java.util.Date(ms))
