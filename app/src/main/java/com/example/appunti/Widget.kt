package com.example.appunti

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.io.File

class NotesWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val v = RemoteViews(c.packageName, R.layout.widget)
            v.setRemoteAdapter(R.id.grid, Intent(c, NotesService::class.java))
            val pi = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setPendingIntentTemplate(R.id.grid, pi)
            m.updateAppWidget(id, v)
        }
    }
}

class NotesService : RemoteViewsService() {
    override fun onGetViewFactory(i: Intent): RemoteViewsFactory = Factory(applicationContext)
}

class Factory(private val c: Context) : RemoteViewsService.RemoteViewsFactory {
    private var files = listOf<File>()
    override fun onCreate() {}
    override fun onDataSetChanged() { files = Store.list(c).take(12) }
    override fun onDestroy() {}
    override fun getCount() = files.size
    override fun getViewAt(p: Int): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.item)
        Store.thumb(files[p], 180)?.let { v.setImageViewBitmap(R.id.img, it) }
        v.setOnClickFillInIntent(R.id.img, Intent())
        return v
    }
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount() = 1
    override fun getItemId(p: Int) = p.toLong()
    override fun hasStableIds() = false
}
