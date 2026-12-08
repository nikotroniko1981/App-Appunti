package com.example.appunti

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

object Store {
    private fun dir(c: Context) = File(c.filesDir, "notes").apply { mkdirs() }

    fun list(c: Context): List<File> =
        (dir(c).listFiles { f -> f.extension == "png" } ?: emptyArray()).sortedByDescending { it.name }

    fun png(c: Context, id: String) = File(dir(c), "$id.png")
    fun txt(c: Context, id: String) = File(dir(c), "$id.txt")
    fun readText(c: Context, id: String): String? = txt(c, id).takeIf { it.exists() }?.readText()

    fun save(c: Context, bmp: Bitmap, text: String?, id: String? = null) {
        val nid = id ?: System.currentTimeMillis().toString()
        png(c, nid).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (text != null) txt(c, nid).writeText(text)
        refreshWidget(c)
        Dropbox.syncNote(c, nid)
    }

    fun delete(c: Context, f: File) {
        val id = f.nameWithoutExtension
        f.delete(); txt(c, id).delete()
        refreshWidget(c)
    }

    private fun refreshWidget(c: Context) {
        val m = AppWidgetManager.getInstance(c)
        val ids = m.getAppWidgetIds(ComponentName(c, NotesWidget::class.java))
        m.notifyAppWidgetViewDataChanged(ids, R.id.grid)
    }

    fun textBitmap(t: String): Bitmap {
        val p = TextPaint().apply { color = Color.BLACK; textSize = 44f; isAntiAlias = true }
        val l = StaticLayout.Builder.obtain(t, 0, t.length, p, 540).build()
        val h = (l.height + 60).coerceIn(600, 4000)
        val b = Bitmap.createBitmap(600, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(0xFFFFF9C4.toInt())
        cv.translate(30f, 30f)
        l.draw(cv)
        return b
    }

    fun thumb(f: File, max: Int): Bitmap? = BitmapFactory.decodeFile(f.path)?.let {
        val s = max.toFloat() / maxOf(it.width, it.height)
        Bitmap.createScaledBitmap(it, (it.width * s).toInt().coerceAtLeast(1), (it.height * s).toInt().coerceAtLeast(1), true)
    }
}
