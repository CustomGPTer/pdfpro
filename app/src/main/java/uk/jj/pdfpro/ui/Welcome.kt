package uk.jj.pdfpro.ui

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.verticalScroll

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private class Card(val title: String, val body: String, val art: Int)

private val cards = listOf(
    Card("Every PDF tool,\nin your pocket", "Read, mark up, edit text, sign, scan, convert and compress. Everything that other apps charge for is here.", 0),
    Card("Private by design", "No adverts, no tracking and no account. Your documents stay on your phone, with an encrypted vault for the private ones.", 1),
    Card("Pro tools,\nall included", "Version history on every save, saved workflows, smart forms, real redaction and certificate signing. All free.", 2),
)

/** Three cards shown once, on first run, straight after the opening screen. */
@Composable
fun Welcome(onDone: () -> Unit, startPage: Int = 0) {
    val pager = rememberPagerState(startPage) { cards.size }
    val scope = rememberCoroutineScope()
    ProBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(start = 8.dp).weight(1f)) { Wordmark(22f) }
                TextButton(onClick = onDone) { Text("Skip", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                val c = cards[page]
                val shown by animateFloatAsState(if (pager.currentPage == page) 1f else 0f, tween(500), label = "card")
                // Short windows get smaller artwork (none when very short), and the card scrolls so every line is reachable.
                val tall = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
                val art = when { tall < 420 -> 0; tall < 600 -> 140; else -> 260 }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (art > 0) Box(Modifier.size(art.dp).graphicsLayer { alpha = 0.4f + 0.6f * shown; val s = 0.92f + 0.08f * shown; scaleX = s; scaleY = s }) { Art(c.art, shown) }
                    Spacer(Modifier.height(if (art > 0) 28.dp else 8.dp))
                    Text(c.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Text(c.body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(cards.size) { i ->
                        val on = pager.currentPage == i
                        Box(Modifier.height(8.dp).width(if (on) 24.dp else 8.dp).clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
                    }
                }
                val last = pager.currentPage == cards.lastIndex
                Button(
                    onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    shape = CircleShape, contentPadding = ButtonDefaults.ContentPadding,
                ) { Text(if (last) "Get started" else "Next") }
            }
        }
    }
}

@Composable
private fun Art(kind: Int, shown: Float) {
    val accent = MaterialTheme.colorScheme.primary
    val dark = LocalDark.current
    val paper = if (dark) Color(0xFFF1EEE7) else Color.White
    val line = Color(0xFF2A2B30)
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent), c, size.minDimension * 0.6f), size.minDimension * 0.6f, c)
        when (kind) {
            0 -> {
                // A fanned stack of pages with a gold page on top.
                val w = size.width * 0.42f; val h = w * 1.36f
                for (i in 0..2) {
                    val a = (-14f + i * 14f) * shown
                    rotate(a, c) {
                        val tl = Offset(c.x - w / 2f, c.y - h / 2f)
                        val top = i == 2
                        drawRoundRect(Color.Black.copy(alpha = 0.18f), tl + Offset(0f, 8f), Size(w, h), CornerRadius(18f))
                        if (top) drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF8D66E), Color(0xFFD9A83A)), tl.y, tl.y + h), tl, Size(w, h), CornerRadius(18f))
                        else drawRoundRect(paper, tl, Size(w, h), CornerRadius(18f))
                        val ink = if (top) Color(0xFF161618) else line.copy(alpha = 0.35f)
                        for (k in 0..4) drawRoundRect(ink, tl + Offset(w * 0.16f, h * (0.24f + k * 0.12f)), Size(w * (if (k == 4) 0.4f else 0.68f), h * 0.045f), CornerRadius(8f))
                    }
                }
            }
            1 -> {
                // A shield holding a padlock.
                val s = size.minDimension * 0.62f
                val shield = Path().apply {
                    moveTo(c.x, c.y - s * 0.55f)
                    lineTo(c.x + s * 0.42f, c.y - s * 0.38f)
                    cubicTo(c.x + s * 0.44f, c.y + s * 0.1f, c.x + s * 0.24f, c.y + s * 0.42f, c.x, c.y + s * 0.56f)
                    cubicTo(c.x - s * 0.24f, c.y + s * 0.42f, c.x - s * 0.44f, c.y + s * 0.1f, c.x - s * 0.42f, c.y - s * 0.38f)
                    close()
                }
                drawPath(shield, Brush.verticalGradient(listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.6f)), c.y - s * 0.55f, c.y + s * 0.56f))
                drawPath(shield, Color.White.copy(alpha = 0.25f), style = Stroke(3f))
                val bw = s * 0.34f; val bh = s * 0.26f
                drawRoundRect(Color(0xFF161618), Offset(c.x - bw / 2f, c.y - bh * 0.1f), Size(bw, bh), CornerRadius(10f))
                drawArc(Color(0xFF161618), 180f, 180f, false, Offset(c.x - bw * 0.32f, c.y - bh * 0.95f), Size(bw * 0.64f, bh * 1.4f), style = Stroke(s * 0.05f, cap = StrokeCap.Round))
                drawCircle(accent, s * 0.03f, Offset(c.x, c.y + bh * 0.4f))
            }
            else -> {
                // A grid of tool badges popping in one after another.
                val hues = listOf(Hue.Gold, Hue.Blue, Hue.Green, Hue.Violet, Hue.Coral, Hue.Teal, Hue.Rose, Hue.Slate, Hue.Gold)
                val cell = size.minDimension * 0.24f; val gap = cell * 0.22f
                val start = c - Offset((cell * 3 + gap * 2) / 2f, (cell * 3 + gap * 2) / 2f)
                for (i in 0 until 9) {
                    val p = ((shown * 9f - i * 0.6f) / 3f).coerceIn(0f, 1f)
                    val sc = 0.6f + 0.4f * p
                    val tl = start + Offset((i % 3) * (cell + gap), (i / 3) * (cell + gap))
                    val inset = cell * (1f - sc) / 2f
                    drawRoundRect(hues[i].copy(alpha = 0.25f * p + 0.05f), tl + Offset(inset, inset), Size(cell * sc, cell * sc), CornerRadius(cell * 0.3f))
                    drawRoundRect(hues[i].copy(alpha = 0.7f * p), tl + Offset(inset, inset), Size(cell * sc, cell * sc), CornerRadius(cell * 0.3f), style = Stroke(2f))
                    drawCircle(hues[i].copy(alpha = p), cell * 0.14f * sc, tl + Offset(cell / 2f, cell / 2f))
                }
            }
        }
    }
}
