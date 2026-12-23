package uk.jj.pdfpro

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home-screen widget: Scan, the last document, and Sign, each one tap away. */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    companion object {
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, QuickWidget::class.java))
            if (ids.isNotEmpty()) draw(context, m, ids)
        }

        private fun launch(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getActivity(context, code, Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        /** Keeps the widget's recent document correct when a file is renamed, moved, deleted or made private. */
        fun fileChanged(old: String, new: String?) {
            val last = App.prefs.str("lastOpenedPath")
            if (last.isEmpty() || runCatching { java.io.File(last).canonicalPath == java.io.File(old).canonicalPath }.getOrDefault(last == old).not()) return
            if (new == null || uk.jj.pdfpro.pdf.VersionHistory.isPrivate(new)) { App.prefs.remove("lastOpenedPath"); App.prefs.remove("lastOpenedName") }
            else { App.prefs.set("lastOpenedPath", new); App.prefs.set("lastOpenedName", java.io.File(new).name) }
            runCatching { refresh(App.instance) }
        }

        private fun draw(context: Context, m: AppWidgetManager, ids: IntArray) {
            val path = App.prefs.str("lastOpenedPath")
            val valid = path.isNotEmpty() && java.io.File(path).isFile && !uk.jj.pdfpro.pdf.VersionHistory.isPrivate(path)
            // With the app lock on, the widget never shows a document name.
            val last = if (valid && !App.prefs.appLock) App.prefs.str("lastOpenedName") else ""
            val v = RemoteViews(context.packageName, R.layout.widget_quick)
            v.setTextViewText(R.id.recent, if (last.isBlank()) "Scan, open or sign in one tap" else last.removeSuffix(".pdf"))
            v.setOnClickPendingIntent(R.id.scan, launch(context, "uk.jj.pdfpro.SCAN", 1))
            v.setOnClickPendingIntent(R.id.open, launch(context, "uk.jj.pdfpro.RECENT", 2))
            v.setOnClickPendingIntent(R.id.sign, launch(context, "uk.jj.pdfpro.SIGN", 3))
            v.setOnClickPendingIntent(R.id.title, launch(context, Intent.ACTION_MAIN, 4))
            m.updateAppWidget(ids, v)
        }
    }
}
