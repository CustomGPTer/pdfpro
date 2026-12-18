package uk.jj.pdfpro.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** PDF Pro's own line icons, drawn on a 24-unit grid with rounded 1.8-unit strokes. */
object ProIcons {
    private fun line(name: String, vararg paths: String, width: Float = 1.8f): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (d in paths) b.addPath(
            PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
        return b.build()
    }

    val Home = line("home", "M3.5 11 12 4l8.5 7", "M5.5 9.5V20h13V9.5", "M10 20v-5h4v5")
    val Folder = line("folder", "M3 6.5A1.5 1.5 0 0 1 4.5 5h4.2l2 2.2h8.8A1.5 1.5 0 0 1 21 8.7v9.8a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18.5z")
    val Scan = line("scan", "M4 8V6a2 2 0 0 1 2-2h2", "M16 4h2a2 2 0 0 1 2 2v2", "M20 16v2a2 2 0 0 1-2 2h-2", "M8 20H6a2 2 0 0 1-2-2v-2", "M4 12h16")
    val Grid = line("tools", "M4 5a1 1 0 0 1 1-1h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M13 5a1 1 0 0 1 1-1h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1z", "M4 14a1 1 0 0 1 1-1h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M16.5 13v7", "M13 16.5h7")
    val Sliders = line("settings", "M4 6.5h9", "M17 6.5h3", "M15 4.5v4", "M4 12h3", "M11 12h9", "M9 10v4", "M4 17.5h11", "M19 17.5h1", "M17 15.5v4")
    val Doc = line("document", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5")
    val Blank = line("blank", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5", "M12.5 11v6", "M9.5 14h6")
    val Edit = line("edit", "M14.5 5.5l4 4", "M4 20l1.2-4.6L15.6 5a2.1 2.1 0 0 1 3 0l.4.4a2.1 2.1 0 0 1 0 3L8.6 18.8z")
    val Sign = line("sign", "M3 16.5c2.2 0 3.2-6.5 5.6-6.5 2.2 0 .8 5.5 3 5.5 1.7 0 2.4-3 4-3 1.3 0 1.3 2 2.6 2H21", "M3 20.5h18")
    val Convert = line("convert", "M4 8h14", "M15 4.5 18.5 8 15 11.5", "M20 16H6", "M9 12.5 5.5 16 9 19.5")
    val Compress = line("compress", "M9 3.5V9H3.5", "M15 3.5V9h5.5", "M9 20.5V15H3.5", "M15 20.5V15h5.5")
    val Merge = line("merge", "M7 3.5v6c0 3 2 4.5 5 4.5h6", "M15 11l3 3-3 3", "M7 20.5v-3")
    val Split = line("split", "M12 3v18", "M6 8l-3.5 4L6 16", "M18 8l3.5 4-3.5 4")
    val Ocr = line("ocr", "M4 7.5V5.5a1.5 1.5 0 0 1 1.5-1.5h2", "M16.5 4h2A1.5 1.5 0 0 1 20 5.5v2", "M20 16.5v2a1.5 1.5 0 0 1-1.5 1.5h-2", "M7.5 20h-2A1.5 1.5 0 0 1 4 18.5v-2", "M8.5 9h7", "M12 9v7")
    val Shield = line("protect", "M12 3l7 2.8v5.4c0 4.4-3 7.9-7 9.8-4-1.9-7-5.4-7-9.8V5.8z", "M9.2 12.2l2 2 3.6-3.9")
    val Unlock = line("unlock", "M6 11h12v9.5H6z", "M8.5 11V8a3.5 3.5 0 0 1 6.7-1.4", "M12 14.5v2.5")
    val Lock = line("lock", "M6 11h12v9.5H6z", "M8.5 11V8a3.5 3.5 0 0 1 7 0v3", "M12 14.5v2.5")
    val Pages = line("pages", "M4 4h7v7H4z", "M13 4h7v7h-7z", "M4 13h7v7H4z", "M13 13h7v7h-7z")
    val Image = line("image", "M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z", "M4 16l4.5-4.5 4 4 2.5-2.5L20 18", "M15.5 9.5h.01")
    val Camera = line("camera", "M4 8.5A1.5 1.5 0 0 1 5.5 7H7.5L9.3 4.5h5.4L16.5 7h2A1.5 1.5 0 0 1 20 8.5v10a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z", "M12 17a3.8 3.8 0 1 0 0-7.6 3.8 3.8 0 0 0 0 7.6z")
    val Stamp = line("stamp", "M9.5 4h5l-1 7h-3z", "M5 14a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v2.5H5z", "M6.5 20h11")
    val Redact = line("redact", "M4 6h16", "M4 12h5", "M13 10.5h7v3h-7z", "M4 18h16")
    val Bolt = line("workflow", "M13.5 3 5 13.5h6.2L10.5 21 19 10.5h-6.2z")
    val Spark = line("ai", "M12 3.5l1.7 4.8 4.8 1.7-4.8 1.7L12 16.5l-1.7-4.8L5.5 10l4.8-1.7z", "M18.5 15.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z")
    val Drop = line("watermark", "M12 3.5c3 3.8 6 6.9 6 10.5a6 6 0 0 1-12 0c0-3.6 3-6.7 6-10.5z")
    val Hash = line("numbers", "M9.5 4 7.5 20", "M16.5 4l-2 16", "M4.5 9h15.5", "M3.5 15h15.5")
    val Text = line("text", "M5 6.5V4.5h14v2", "M12 4.5v15", "M9 19.5h6")
    val Layers = line("flatten", "M12 3.5l8.5 4.5L12 12.5 3.5 8z", "M3.5 12.5l8.5 4.5 8.5-4.5", "M3.5 16.5 12 21l8.5-4.5")
    val Compare = line("compare", "M12 3v18", "M5 6.5h4v11H5z", "M15 6.5h4v11h-4z")
    val Word = line("word", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5", "M9 12l1.3 5.5 1.7-4.5 1.7 4.5L15 12")
    val Sheet = line("sheet", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5", "M9 12.5h7", "M9 15.5h7", "M9 18.5h7", "M12.5 12.5v6")
    val Lines = line("plain text", "M7 3h7l5 5v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M14 3v5h5", "M9.5 13h6", "M9.5 16h6", "M9.5 19h3.5")
    val History = line("history", "M3.5 12a8.5 8.5 0 1 0 2.6-6.1", "M3.5 4.5V9H8", "M12 7.5v4.8l3 1.8")
    val Search = line("search", "M10.5 17.5a7 7 0 1 0 0-14 7 7 0 0 0 0 14z", "M15.5 15.5 21 21")
    val Plus = line("add", "M12 5v14", "M5 12h14")
    val Open = line("open", "M4 7.5A1.5 1.5 0 0 1 5.5 6h4l2 2h7A1.5 1.5 0 0 1 20 9.5v8A1.5 1.5 0 0 1 18.5 19h-13A1.5 1.5 0 0 1 4 17.5z", "M12 10.5v6", "M9.5 13l2.5-2.5 2.5 2.5")
    val Star = line("favourite", "M12 3.8l2.5 5.2 5.6.8-4.1 3.9 1 5.6-5-2.7-5 2.7 1-5.6-4.1-3.9 5.6-.8z")
    val Vault = line("vault", "M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z", "M12 9V7.5", "M12 16.5V15", "M7 20v1.5", "M17 20v1.5")
    val Chevron = line("more", "M9 5l7 7-7 7")
    val Sparkle = Spark
    val Fingerprint = line("fingerprint", "M6.2 7.2A7.5 7.5 0 0 1 19.5 12v1.2", "M4.5 11.5a7.6 7.6 0 0 1 .6-2.4", "M8 19.8c1.1-2 1.7-4.4 1.7-6.8a2.3 2.3 0 0 1 4.6 0c0 2.4-.3 4.6-1 6.6", "M12 13c0 3.2-.8 5.9-2.2 8", "M17.2 18.2c.4-1.5.6-3.2.6-5.2a5.8 5.8 0 0 0-9.4-4.5", "M5 15.5c.3-.8.5-1.6.5-2.5")
}
