package com.gregmking.modemade.search

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.SizeF
import android.widget.RemoteViews

/** Opens the panel from the home screen. It looks like the field, and never shows a question. */
class AskWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, views(context))

    internal companion object {
        fun views(context: Context) = RemoteViews(mapOf(
            SizeF(40f, 40f) to view(context, R.layout.widget_small),
            SizeF(130f, 40f) to view(context, R.layout.widget_half),
            SizeF(220f, 40f) to view(context, R.layout.widget),
        ))

        internal fun view(context: Context, layout: Int) =
            RemoteViews(context.packageName, layout).apply {
                setOnClickPendingIntent(R.id.ask, SearchActivity.pending(context))
                // Only some looks have it.
                setOnClickPendingIntent(R.id.talk, SearchActivity.pendingTalk(context))
            }

        private fun of(context: Context) = ComponentName(context, AskWidget::class.java)

        fun isPlaced(context: Context) = AppWidgetManager.getInstance(context)?.getAppWidgetIds(of(context))?.isNotEmpty() == true

        /** Not every home screen lets an app offer one. */
        fun canAdd(context: Context) = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        /** Android asks first. */
        fun add(context: Context) { AppWidgetManager.getInstance(context).requestPinAppWidget(of(context), null, null) }
    }
}
