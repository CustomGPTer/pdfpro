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
                        ProHeader("Tools", "${uk.jj.pdfpro.ui.T.entries.size} tools, all included")
                        ProSection("Create")
                        val items = listOf(Triple(ProIcons.Scan, "Scan to PDF", Hue.Gold), Triple(ProIcons.Edit, "Edit text", Hue.Blue), Triple(ProIcons.Shield, "Add a password", Hue.Coral), Triple(ProIcons.Word, "PDF to Word", Hue.Violet), Triple(ProIcons.Compress, "Compress", Hue.Green), Triple(ProIcons.Merge, "Merge", Hue.Blue))
                        for (row in items.chunked(2)) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for ((i, t, h) in row) ToolTile(i, t, h, Modifier.weight(1f).height(140.dp), uk.jj.pdfpro.ui.T.entries.firstOrNull { it.title == t }?.about ?: "Change the words on a page, right in the reader.") {}
                        }
                    }
                }
            }
        }
    }
}

/** In-memory settings so screens that read preferences can be drawn in tests. */
class MemPrefs : android.content.SharedPreferences {
    val m = HashMap<String, Any?>()
    override fun getAll(): MutableMap<String, *> = m
    override fun getString(k: String?, d: String?) = m[k] as? String ?: d
    override fun getStringSet(k: String?, d: MutableSet<String>?) = d
    override fun getInt(k: String?, d: Int) = m[k] as? Int ?: d
    override fun getLong(k: String?, d: Long) = m[k] as? Long ?: d
    override fun getFloat(k: String?, d: Float) = m[k] as? Float ?: d
    override fun getBoolean(k: String?, d: Boolean) = m[k] as? Boolean ?: d
    override fun contains(k: String?) = m.containsKey(k)
    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        override fun putString(k: String?, v: String?) = apply { m[k!!] = v }
        override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { m[k!!] = v }
        override fun putInt(k: String?, v: Int) = apply { m[k!!] = v }
        override fun putLong(k: String?, v: Long) = apply { m[k!!] = v }
        override fun putFloat(k: String?, v: Float) = apply { m[k!!] = v }
        override fun putBoolean(k: String?, v: Boolean) = apply { m[k!!] = v }
        override fun remove(k: String?) = apply { m.remove(k) }
        override fun clear() = apply { m.clear() }
        override fun commit() = true
        override fun apply() {}
    }
    override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
}

class ToolsLookTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 100.0)
    @Test fun tools() {
        App.prefs = Prefs(MemPrefs())
        val owner = object : androidx.activity.result.ActivityResultRegistryOwner {
            override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) {}
            }
        }
        paparazzi.snapshot("tools") {
            androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner) {
                ProThemeFor("signature", false) { ProBackground { uk.jj.pdfpro.ui.ToolsTab() } }
            }
        }
    }
}
