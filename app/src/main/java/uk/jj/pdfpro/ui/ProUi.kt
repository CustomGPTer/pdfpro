package uk.jj.pdfpro.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colours for the tool badges. Each tool family has its own hue so the grid reads at a glance. */
object Hue {
    val Gold = Color(0xFFF6CB52)
    val Blue = Color(0xFF6E9BFF)
    val Green = Color(0xFF3FCB8E)
    val Violet = Color(0xFFB48CFF)
    val Coral = Color(0xFFFF8A6B)
    val Teal = Color(0xFF3CC8D2)
    val Rose = Color(0xFFFF7FA3)
    val Slate = Color(0xFF9AA3B2)
}

/** Background for top-level screens: the theme background with a soft accent glow at the top. */
@Composable
fun ProBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val dark = LocalDark.current
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.width * 1.1f
            drawCircle(
                Brush.radialGradient(listOf(accent.copy(alpha = if (dark) 0.13f else 0.10f), Color.Transparent), Offset(size.width * 0.85f, -r * 0.25f), r),
                radius = r, center = Offset(size.width * 0.85f, -r * 0.25f),
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

/** A raised card with a hairline border and a faint top highlight, used across the app. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val dark = LocalDark.current
    val shape = RoundedCornerShape(22.dp)
    val base = if (dark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    Column(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(if (dark) Color.White.copy(alpha = 0.035f) else Color.White, Color.Transparent)))
            .background(base)
            .border(BorderStroke(1.dp, if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.06f)), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
    ) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) { content() } }
}

/** A rounded square holding a line icon, tinted with a soft gradient of [tint]. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 44.dp, iconSize: Dp = 22.dp) {
    val dark = LocalDark.current
    val shape = RoundedCornerShape(size * 0.32f)
    Box(
        Modifier.size(size).clip(shape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = if (dark) 0.26f else 0.20f), tint.copy(alpha = if (dark) 0.12f else 0.08f))))
            .border(1.dp, tint.copy(alpha = if (dark) 0.28f else 0.22f), shape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(iconSize), tint = if (dark) tint else deepen(tint)) }
}

private fun deepen(c: Color) = Color(c.red * 0.62f, c.green * 0.62f, c.blue * 0.62f, 1f)

/** The gold PRO pill from the app icon. */
@Composable
fun ProPill(height: Dp = 18.dp) {
    Box(
        Modifier.height(height).clip(RoundedCornerShape(height / 2))
            .background(Brush.verticalGradient(listOf(Color(0xFFF8D66E), Color(0xFFD9A83A))))
            .padding(horizontal = height * 0.42f),
        contentAlignment = Alignment.Center,
    ) { Text("PRO", color = Color(0xFF141416), fontSize = (height.value * 0.58f).sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, maxLines = 1) }
}

/** "PDF" with the PRO pill: the app's wordmark. */
@Composable
fun Wordmark(size: Float = 26f) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("PDF", fontSize = size.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.width((size * 0.3f).dp))
        ProPill((size * 0.78f).dp)
    }
}

/** A tile in a tool grid: badge, name and a short line. */
@Composable
fun ToolTile(icon: ImageVector, title: String, tint: Color, modifier: Modifier = Modifier, subtitle: String? = null, onClick: () -> Unit) {
    GlassCard(modifier, onClick = onClick, padding = 14.dp) {
        IconBadge(icon, tint, 40.dp, 20.dp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A row in a settings or tool list: badge, title, description and an optional trailing slot. */
@Composable
fun ProRow(icon: ImageVector?, tint: Color, title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) IconBadge(icon, tint, 38.dp, 19.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/** Section heading in small capitals with the accent colour. */
@Composable
fun ProSection(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.4.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
        action?.invoke()
    }
}

/** Screen header used by the top-level tabs. */
@Composable
fun ProHeader(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/** A grouped block of rows, as in iOS-style settings: one card with dividers inside. */
@Composable
fun ProGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(22.dp),
        color = if (LocalDark.current) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (LocalDark.current) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.06f)),
    ) { Column(Modifier.padding(vertical = 4.dp), content = content) }
}
