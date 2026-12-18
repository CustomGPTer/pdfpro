package uk.jj.pdfpro

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test
import uk.jj.pdfpro.ui.ProThemeFor
import uk.jj.pdfpro.ui.Welcome
import uk.jj.pdfpro.ui.ProBackground
import uk.jj.pdfpro.ui.ToolTile
import uk.jj.pdfpro.ui.ProIcons
import uk.jj.pdfpro.ui.Hue
import uk.jj.pdfpro.ui.ProHeader
import uk.jj.pdfpro.ui.ProSection
import uk.jj.pdfpro.ui.Wordmark
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Renders key screens to pictures so the design can be checked without a phone. */
class LookTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 100.0)

    @Test fun opening() {
        for (ms in listOf(300, 700, 1000, 1350, 1700)) paparazzi.snapshot("opening-$ms") {
            ProThemeFor("signature", true) { OpeningScreen({}, frozenAt = ms / 2100f) }
        }
    }

    @Test fun welcome() {
        for (dark in listOf(true, false)) for (p in 0..2) paparazzi.snapshot("welcome-$p-${if (dark) "dark" else "light"}") {
            ProThemeFor("signature", dark) { Welcome({}, p) }
        }
    }

    @Test fun tiles() {
        for ((theme, dark) in listOf("signature" to true, "signature" to false, "sapphire" to true, "emerald" to false)) paparazzi.snapshot("tiles-$theme-$dark") {
            ProThemeFor(theme, dark) {
                ProBackground {
                    Column {
                        Row(Modifier.padding(20.dp)) { Wordmark(28f) }
                        ProHeader("Tools", "19 tools, all included")
                        ProSection("Create")
                        val items = listOf(Triple(ProIcons.Scan, "Scan to PDF", Hue.Gold), Triple(ProIcons.Edit, "Edit text", Hue.Blue), Triple(ProIcons.Shield, "Add a password", Hue.Coral), Triple(ProIcons.Word, "PDF to Word", Hue.Violet), Triple(ProIcons.Compress, "Compress", Hue.Green), Triple(ProIcons.Merge, "Merge", Hue.Blue))
                        for (row in items.chunked(2)) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for ((i, t, h) in row) ToolTile(i, t, h, Modifier.weight(1f).height(140.dp), "A short line about what it does.") {}
                        }
                    }
                }
            }
        }
    }
}
