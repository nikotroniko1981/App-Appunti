package com.example.appunti

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

object Store {
    private fun dir(c: Context) = File(c.filesDir, "notes").apply { mkdirs() }

    fun list(c: Context): List<File> =
        (dir(c).listFiles { f -> f.extension == "png" } ?: emptyArray()).sortedByDescending { it.name }

    fun png(c: Context, id: String) = File(dir(c), "$id.png")
    fun txt(c: Context, id: String) = File(dir(c), "$id.txt")
    fun json(c: Context, id: String) = File(dir(c), "$id.json")
    fun img(c: Context, name: String) = File(File(dir(c), "img").apply { mkdirs() }, name)
    fun saveDoc(c: Context, id: String, json: String, text: String, thumb: Bitmap) {
        json(c, id).writeText(json)
        save(c, thumb, text, id)
    }
    fun audio(c: Context, id: String) = File(dir(c), "$id.m4a")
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
        try {
            val a = org.json.JSONObject(json(c, id).readText()).getJSONArray("blocks")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (o.optString("t") == "i") img(c, o.optString("f")).delete()
            }
        } catch (e: Exception) { }
        f.delete(); txt(c, id).delete(); audio(c, id).delete(); json(c, id).delete()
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

    fun audioBitmap(id: String): Bitmap {
        val b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(0xFFBBDEFB.toInt())
        val p = Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER; color = Color.BLACK }
        p.textSize = 240f; cv.drawText("\uD83C\uDFA4", 300f, 330f, p)
        p.textSize = 56f; cv.drawText("Nota vocale", 300f, 450f, p)
        val d = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY).format(Date(id.toLongOrNull() ?: 0L))
        p.textSize = 40f; cv.drawText(d, 300f, 520f, p)
        return b
    }

    fun decodeUri(c: Context, uri: Uri, max: Int = 1600): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        val bmp = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
        val rot = c.contentResolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
            }
        } ?: 0f
        if (bmp != null && rot != 0f)
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
        else bmp
    } catch (e: Exception) { null }
}
