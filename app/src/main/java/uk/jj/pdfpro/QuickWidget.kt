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

        private fun draw(context: Context, m: AppWidgetManager, ids: IntArray) {
            val last = App.prefs.str("lastOpenedName")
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
