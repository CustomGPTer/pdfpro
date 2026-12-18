package uk.jj.pdfpro.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import uk.jj.pdfpro.App
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A stamp the user designed: a word or two, optional date and name lines, a colour and a frame. */
data class StampDef(val text: String, val withDate: Boolean, val withName: Boolean, val colour: Int, val frame: String) {
    fun toJson(): JSONObject = JSONObject().put("text", text).put("date", withDate).put("name", withName).put("colour", colour).put("frame", frame)
    companion object {
        fun from(o: JSONObject) = StampDef(o.optString("text"), o.optBoolean("date"), o.optBoolean("name"), o.optInt("colour", 0xFFB91C1C.toInt()), o.optString("frame", "box"))
        val COLOURS = listOf("Red" to 0xFFB91C1C.toInt(), "Green" to 0xFF15803D.toInt(), "Blue" to 0xFF1D4ED8.toInt(), "Purple" to 0xFF6D28D9.toInt(), "Black" to 0xFF111827.toInt())
        val STARTERS = listOf(
            StampDef("APPROVED", true, true, 0xFF15803D.toInt(), "box"), StampDef("RECEIVED", true, false, 0xFF1D4ED8.toInt(), "box"),
            StampDef("CHECKED", true, true, 0xFF6D28D9.toInt(), "round"), StampDef("REJECTED", true, true, 0xFFB91C1C.toInt(), "box"),
            StampDef("PAID", true, false, 0xFF15803D.toInt(), "round"), StampDef("COPY", false, false, 0xFF111827.toInt(), "box"),
        )
    }
}

/** The user's own stamps, kept with the app's settings. Starts with a useful set they can delete. */
object StampLibrary {
    fun all(): List<StampDef> {
        val raw = App.prefs.str("customStamps")
        if (raw.isBlank()) return StampDef.STARTERS
        return runCatching { JSONArray(raw).let { a -> (0 until a.length()).map { StampDef.from(a.getJSONObject(it)) } } }.getOrDefault(StampDef.STARTERS)
    }
    fun save(list: List<StampDef>) = App.prefs.set("customStamps", JSONArray(list.map { it.toJson() }).toString())

    /** Draws the stamp as a crisp transparent picture. Returns the PNG bytes and width/height ratio. */
    fun render(d: StampDef): Pair<ByteArray, Float> {
        val scale = 4f
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = d.colour; textSize = 30f * scale; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); letterSpacing = 0.08f }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = d.colour; textSize = 13f * scale; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val extra = buildList {
            if (d.withDate) add(SimpleDateFormat("d MMM yyyy", Locale.UK).format(Date()).uppercase(Locale.UK))
            if (d.withName && App.prefs.author.isNotBlank()) add(App.prefs.author.uppercase(Locale.UK))
        }
        val pad = 14f * scale
        val w = (maxOf(title.measureText(d.text), extra.maxOfOrNull { small.measureText(it) } ?: 0f) + pad * 2).coerceAtLeast(120f * scale)
        val h = pad * 2 + 30f * scale + extra.size * 17f * scale
        val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = d.colour; style = Paint.Style.STROKE; strokeWidth = 3.5f * scale }
        val inset = frame.strokeWidth
        val r = if (d.frame == "round") h / 2f else 8f * scale
        c.drawRoundRect(RectF(inset, inset, w - inset, h - inset), r, r, frame)
        if (d.frame != "round") c.drawRoundRect(RectF(inset * 2.6f, inset * 2.6f, w - inset * 2.6f, h - inset * 2.6f), r * 0.6f, r * 0.6f, frame.apply { strokeWidth = 1.2f * scale })
        title.textAlign = Paint.Align.CENTER; small.textAlign = Paint.Align.CENTER
        c.drawText(d.text, w / 2f, pad + 25f * scale, title)
        extra.forEachIndexed { i, t -> c.drawText(t, w / 2f, pad + 30f * scale + (i + 1) * 16f * scale - 2f * scale, small) }
        val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray() to (w / h)
    }
}

/**
 * Picks a stamp: the user's own designed stamps first, then the standard PDF stamps.
 * [onCustom] gets the rendered picture; [onStandard] the name of a standard stamp.
 */
@Composable
fun StampLibraryDialog(standard: List<String>, onDismiss: () -> Unit, onCustom: (ByteArray, Float, String) -> Unit, onStandard: (Int) -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Int?>(null) } // -1 = new
    val mine = remember(tick) { StampLibrary.all() }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Stamps") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MY STAMPS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                mine.forEachIndexed { i, d ->
                    val preview = remember(d, tick) { StampLibrary.render(d).first.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() } }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).clickable {
                            val (png, aspect) = StampLibrary.render(d); onCustom(png, aspect, d.text)
                        }.padding(6.dp), Alignment.Center) { Image(preview, d.text) }
                        TextButton(onClick = { editing = i }) { Text("Edit") }
                    }
                }
                TextButton(onClick = { editing = -1 }) { Text("+ New stamp") }
                Text("STANDARD", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                standard.forEachIndexed { i, n -> Text(n.replace(Regex("([a-z])([A-Z])"), "$1 $2"), Modifier.fillMaxWidth().clickable { onStandard(i) }.padding(vertical = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
    editing?.let { index ->
        val start = if (index >= 0) mine[index] else StampDef("", true, false, StampDef.COLOURS[0].second, "box")
        StampEditor(start, canDelete = index >= 0, onDismiss = { editing = null }, onDelete = {
            StampLibrary.save(mine.filterIndexed { i, _ -> i != index }); editing = null; tick++
        }) { d ->
            StampLibrary.save(if (index >= 0) mine.mapIndexed { i, o -> if (i == index) d else o } else mine + d); editing = null; tick++
        }
    }
}

@Composable
private fun StampEditor(start: StampDef, canDelete: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (StampDef) -> Unit) {
    var text by remember { mutableStateOf(start.text) }
    var date by remember { mutableStateOf(start.withDate) }
    var name by remember { mutableStateOf(start.withName) }
    var colour by remember { mutableStateOf(start.colour) }
    var frame by remember { mutableStateOf(start.frame) }
    val def = StampDef(text.uppercase(Locale.UK).take(24), date, name, colour, frame)
    val preview = remember(def) { if (def.text.isBlank()) null else StampLibrary.render(def).first.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() } }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (canDelete) "Edit stamp" else "New stamp") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp), Alignment.Center) { preview?.let { Image(it, null) } }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Words on the stamp") })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(date, { date = !date }, { Text("Today's date") })
                    FilterChip(name, { name = !name }, { Text("My name") })
                }
                if (name && App.prefs.author.isBlank()) Text("Set your name in Settings › Reading and editing.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((l, c) in StampDef.COLOURS) FilterChip(colour == c, { colour = c }, { Text(l) }) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(frame == "box", { frame = "box" }, { Text("Box") }); FilterChip(frame == "round", { frame = "round" }, { Text("Rounded") })
                }
            }
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(def) }) { Text("Save") } },
        dismissButton = { Row { if (canDelete) TextButton(onClick = onDelete) { Text("Delete") }; TextButton(onClick = onDismiss) { Text("Cancel") } } },
    )
}
