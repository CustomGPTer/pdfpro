package uk.jj.pdfpro

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private const val LENGTH = 2100f
private val Ivory = Color(0xFFF4F1EA)
private val GoldTop = Color(0xFFF8D66E)
private val GoldBottom = Color(0xFFD9A83A)
private val GoldFold = Color(0xFFB8892A)
private val Ink = Color(0xFF161618)

/** Progress through the part of the timeline between [from] and [to] milliseconds, eased. */
private fun Float.phase(from: Float, to: Float, ease: Boolean = true): Float {
    val x = ((this * LENGTH - from) / (to - from)).coerceIn(0f, 1f)
    return if (ease) 1f - (1f - x) * (1f - x) * (1f - x) else x
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * PDF Pro's opening: a blank sheet rises, its corner folds, a gold signature is written across it,
 * then the sheet becomes the gold page of the app icon and the name settles underneath. Drawn live
 * (no video), about two seconds, and a tap skips it.
 */
@Composable
fun OpeningScreen(onFinished: () -> Unit, frozenAt: Float? = null) {
    val clock = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var skipping by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (frozenAt != null) return@LaunchedEffect
        clock.animateTo(1f, tween(LENGTH.toInt(), easing = LinearEasing))
        onFinished()
    }
    val t = frozenAt ?: clock.value
    val out = t.phase(1780f, 2100f, ease = false)
    val particles = remember { List(30) { i -> Triple(((i * 73) % 100) / 100f, ((i * 37) % 100) / 100f, 0.6f + ((i * 53) % 40) / 100f) } }
    val signature = remember { Path() }
    val shadow = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - out; val s = 1f + 0.06f * out; scaleX = s; scaleY = s }
            .background(Color(0xFF0E0F12))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (!skipping) { skipping = true; scope.launch { clock.snapTo(maxOf(clock.value, 1780f / LENGTH)); clock.animateTo(1f, tween(260, easing = LinearEasing)); onFinished() } }
            }
            .semantics { contentDescription = "PDF Pro" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val centre = Offset(w / 2f, h / 2f - 46.dp.toPx())

            // Backdrop: graphite vignette, a warm glow that grows behind the icon, and drifting gold dust.
            drawRect(Brush.radialGradient(listOf(Color(0xFF1B1C21), Color(0xFF0E0F12), Color(0xFF08090A)), centre, maxOf(w, h) * 0.75f))
            val glow = t.phase(300f, 1500f)
            val gr = 220.dp.toPx() * (0.7f + 0.3f * glow)
            drawCircle(Brush.radialGradient(listOf(GoldTop.copy(alpha = 0.20f * glow), Color.Transparent), centre, gr), gr, centre)
            for ((x, y, sp) in particles) {
                val py = ((y - t * 0.22f * sp) % 1f + 1f) % 1f
                val a = (0.08f + 0.22f * sin((t * 6f + x * 9f) * PI.toFloat()).let { it * it }) * t.phase(0f, 400f)
                drawCircle(GoldTop.copy(alpha = a), (1.2f + sp).dp.toPx(), Offset(x * w, py * h))
            }

            // Phases.
            val rise = t.phase(0f, 480f)
            val lines = t.phase(220f, 700f)
            val fold = t.phase(340f, 720f)
            val write = t.phase(620f, 1180f, ease = false)
            val morph = t.phase(1120f, 1500f)
            val pill = t.phase(1340f, 1600f)
            val sweep = t.phase(1460f, 1820f, ease = false)

            // The icon tile appears behind the sheet as it shrinks into the icon's page.
            val tile = 120.dp.toPx()
            val tileScale = mix(0.86f, 1f, morph)
            if (morph > 0f) {
                val ts = tile * tileScale
                val tl = Offset(centre.x - ts / 2f, centre.y - ts / 2f)
                val rr = CornerRadius(ts * 0.26f)
                drawCircle(Brush.radialGradient(listOf(GoldTop.copy(alpha = 0.22f * morph), Color.Transparent), centre, ts * 0.95f), ts * 0.95f, centre)
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF232327), Color(0xFF121214)), tl.y, tl.y + ts), tl, Size(ts, ts), rr, alpha = morph)
                drawRoundRect(GoldTop.copy(alpha = 0.22f * morph), tl, Size(ts, ts), rr, style = Stroke(1.dp.toPx()))
                // PRO pill, as on the icon.
                if (pill > 0f) {
                    val u = ts / 108f
                    val pw = 46.5f * u * mix(0.6f, 1f, pill); val ph = 14.5f * u * mix(0.6f, 1f, pill)
                    val pc = Offset(centre.x, tl.y + 84.75f * u)
                    drawRoundRect(Brush.verticalGradient(listOf(GoldTop, GoldBottom), pc.y - ph / 2, pc.y + ph / 2), Offset(pc.x - pw / 2, pc.y - ph / 2), Size(pw, ph), CornerRadius(ph / 2), alpha = pill)
                    drawPro(pc, ph, pill)
                }
            }

            // The sheet.
            val sw = 128.dp.toPx(); val sh = 168.dp.toPx()
            val u = sw / 128f
            val endScale = (tile / 108f * 36f) / sw
            val iconDocCentreY = centre.y + (40f - 54f) / 108f * tile
            val scale = mix(1f, endScale, morph)
            val cx = centre.x
            val cy = mix(centre.y + mix(110.dp.toPx(), 0f, rise), iconDocCentreY, morph)
            val angle = mix(mix(-11f, -4f, rise), 0f, morph)
            withTransform({
                translate(cx - sw / 2f, cy - sh / 2f)
                rotate(angle, Offset(sw / 2f, sh / 2f))
                scale(scale, scale, Offset(sw / 2f, sh / 2f))
            }) {
                val foldSize = mix(26f, 42.7f, morph) * u * fold
                val body = Path().apply {
                    val r = 10f * u
                    moveTo(r, 0f); lineTo(sw - foldSize, 0f); lineTo(sw, foldSize); lineTo(sw, sh - r)
                    quadraticBezierTo(sw, sh, sw - r, sh); lineTo(r, sh); quadraticBezierTo(0f, sh, 0f, sh - r)
                    lineTo(0f, r); quadraticBezierTo(0f, 0f, r, 0f); close()
                }
                // Soft drop shadow, fading as the sheet becomes part of the icon.
                drawIntoNative { c ->
                    shadow.color = android.graphics.Color.TRANSPARENT
                    shadow.setShadowLayer(26.dp.toPx(), 0f, 14.dp.toPx(), Color.Black.copy(alpha = 0.55f * rise * (1f - morph)).toArgb())
                    c.drawPath(body.asAndroid(), shadow.apply { color = Ivory.copy(alpha = rise * (1f - morph)).toArgb() })
                }
                drawPath(body, lerp(Ivory, GoldBottom, morph), alpha = rise)
                if (morph > 0f) drawPath(body, Brush.verticalGradient(listOf(GoldTop, GoldBottom), 0f, sh), alpha = morph)

                // Paper detail: a heading and lines of text that type themselves in.
                val grey = Color(0xFF2A2B30)
                val fadeOld = 1f - morph
                fun bar(x: Float, y: Float, width: Float, height: Float, p: Float, c: Color, a: Float) {
                    if (p <= 0f || a <= 0f) return
                    drawRoundRect(c, Offset(x * u, y * u), Size(width * u * p, height * u), CornerRadius(height * u / 2f), alpha = a)
                }
                bar(18f, 24f, 58f, 8f, (lines * 3f).coerceIn(0f, 1f), grey, 0.88f * fadeOld)
                val widths = floatArrayOf(92f, 92f, 78f, 92f, 56f)
                for (i in widths.indices) bar(18f, 46f + i * 12f, widths[i], 5f, (lines * 3f - 0.4f * (i + 1)).coerceIn(0f, 1f), grey, 0.42f * fadeOld)
                // The icon's three bold lines replace them during the morph.
                val iconLines = floatArrayOf(61.5f, 89.4f, 117.3f)
                for ((i, y) in iconLines.withIndex()) bar(24.9f, y, if (i == 2) 49.8f else 78.2f, 13.6f, 1f, Ink, morph)

                // Folded corner: gold underside on paper, then the icon's darker fold.
                if (foldSize > 0f) {
                    val corner = Path().apply { moveTo(sw - foldSize, 0f); lineTo(sw, foldSize); lineTo(sw - foldSize + 3f * u, foldSize - 3f * u); close() }
                    val flap = Path().apply {
                        moveTo(sw - foldSize, 0f); lineTo(sw - foldSize, foldSize - 6f * u * (1f - morph))
                        quadraticBezierTo(sw - foldSize, foldSize, sw - foldSize + 6f * u * (1f - morph), foldSize); lineTo(sw, foldSize); close()
                    }
                    drawPath(corner, Color.Black.copy(alpha = 0.18f * (1f - morph)))
                    drawPath(flap, Brush.linearGradient(listOf(GoldTop, GoldFold), Offset(sw - foldSize, 0f), Offset(sw, foldSize)), alpha = rise * (1f - morph))
                    drawPath(flap, GoldFold, alpha = morph)
                }

                // The gold signature, written left to right with a bright nib.
                if (write > 0f && morph < 1f) {
                    signature.reset()
                    signature.moveTo(16f * u, 140f * u)
                    signature.cubicTo(26f * u, 112f * u, 40f * u, 108f * u, 42f * u, 126f * u)
                    signature.cubicTo(44f * u, 146f * u, 54f * u, 140f * u, 58f * u, 124f * u)
                    signature.cubicTo(62f * u, 106f * u, 74f * u, 110f * u, 74f * u, 128f * u)
                    signature.cubicTo(74f * u, 142f * u, 90f * u, 136f * u, 96f * u, 120f * u)
                    signature.cubicTo(100f * u, 112f * u, 106f * u, 118f * u, 113f * u, 114f * u)
                    val pm = PathMeasure().apply { setPath(signature, false) }
                    val done = Path()
                    pm.getSegment(0f, pm.length * write, done, true)
                    drawPath(done, Brush.horizontalGradient(listOf(GoldBottom, GoldTop), 16f * u, 113f * u), alpha = 1f - morph,
                        style = Stroke(3.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    if (write < 1f) {
                        val nib = pm.getPosition(pm.length * write)
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), GoldTop.copy(alpha = 0.6f), Color.Transparent), nib, 9f * u), 9f * u, nib)
                    }
                }

                // A sweep of light across the finished page.
                if (sweep in 0.001f..0.999f) clipPath(body) {
                    val x = mix(-sw, sw * 2f, sweep)
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent), Offset(x - 40f * u, 0f), Offset(x + 40f * u, sh * 0.35f)))
                }
            }
        }

        // Name and line underneath the icon.
        val name = t.phase(1300f, 1680f)
        val line = t.phase(1440f, 1820f)
        Column(
            Modifier.offset(y = 74.dp).graphicsLayer { alpha = name; translationY = (1f - name) * 22.dp.toPx() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicText("PDF ", style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Black, color = Color(0xFFF3F1EC), letterSpacing = (-0.5f + 3f * (1f - name)).sp))
                androidx.compose.foundation.text.BasicText("Pro", style = TextStyle(brush = Brush.verticalGradient(listOf(GoldTop, GoldBottom)), fontSize = 38.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5f + 3f * (1f - name)).sp))
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.text.BasicText(
                "READ  ·  EDIT  ·  SIGN  ·  SCAN",
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp, color = Color(0xFFB9B6AE), textAlign = TextAlign.Center),
                modifier = Modifier.graphicsLayer { alpha = line; translationY = (1f - line) * 10.dp.toPx() },
            )
        }
    }
}

/** The letters P, R and O of the icon's pill, drawn as strokes so they match the launcher icon exactly. */
private fun DrawScope.drawPro(centre: Offset, pillHeight: Float, alpha: Float) {
    val k = pillHeight / 14.5f * 1.55f
    fun p(x: Float, y: Float) = Offset(centre.x + (x - 54f) * k, centre.y + (y - 84f) * k)
    val path = Path().apply {
        moveTo(p(45.5f, 87f).x, p(45.5f, 87f).y); lineTo(p(45.5f, 81f).x, p(45.5f, 81f).y); lineTo(p(47.8f, 81f).x, p(47.8f, 81f).y)
        cubicTo(p(50f, 81f).x, p(50f, 81f).y, p(50f, 84.2f).x, p(50f, 84.2f).y, p(47.8f, 84.2f).x, p(47.8f, 84.2f).y); lineTo(p(45.5f, 84.2f).x, p(45.5f, 84.2f).y)
        moveTo(p(51.5f, 87f).x, p(51.5f, 87f).y); lineTo(p(51.5f, 81f).x, p(51.5f, 81f).y); lineTo(p(53.8f, 81f).x, p(53.8f, 81f).y)
        cubicTo(p(56f, 81f).x, p(56f, 81f).y, p(56f, 84.2f).x, p(56f, 84.2f).y, p(53.8f, 84.2f).x, p(53.8f, 84.2f).y); lineTo(p(51.5f, 84.2f).x, p(51.5f, 84.2f).y)
        moveTo(p(53.6f, 84.2f).x, p(53.6f, 84.2f).y); lineTo(p(55.4f, 87f).x, p(55.4f, 87f).y)
        addOval(androidx.compose.ui.geometry.Rect(p(57.3f, 81f), p(62.5f, 87f)))
    }
    drawPath(path, Color(0xFF141416), alpha = alpha, style = Stroke(1.3f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawIntoNative(block: (android.graphics.Canvas) -> Unit) = drawContext.canvas.nativeCanvas.let(block)
private fun Path.asAndroid(): android.graphics.Path = asAndroidPath()
