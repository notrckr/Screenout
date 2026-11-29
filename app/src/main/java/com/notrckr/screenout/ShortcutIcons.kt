package com.notrckr.screenout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

/** App-private PNG cache for shortcut icons. */
internal object ShortcutIcons {
    fun save(context: Context, id: String, bitmap: Bitmap): String? {
        if (!id.matches(ID)) return null
        val directory = directory(context)
        if (!directory.isDirectory && !directory.mkdirs()) return null
        val name = "$id.png"
        val file = File(directory, name)
        val wrote = file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!wrote) {
            file.delete()
            return null
        }
        return name
    }

    fun decode(context: Context, name: String): Bitmap? {
        val file = file(context, name) ?: return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not decode shortcut icon", t)
            null
        }
    }

    fun delete(context: Context, name: String?) {
        file(context, name ?: return)?.delete()
    }

    fun bitmapFrom(drawable: Drawable): Bitmap? {
        return try {
            val width = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(MAX_EDGE) ?: MAX_EDGE
            val height = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(MAX_EDGE) ?: MAX_EDGE
            val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(canvas)
            bitmap
        } catch (t: Throwable) {
            Log.w(TAG, "Could not draw shortcut icon", t)
            null
        }
    }

    private fun file(context: Context, name: String): File? {
        val safe = ShortcutRecords.safeIconFile(name) ?: return null
        val file = File(directory(context), safe)
        return file.takeIf { it.isFile }
    }

    private fun directory(context: Context): File = File(context.applicationContext.filesDir, DIRECTORY)

    private const val DIRECTORY = "shortcuts"
    private const val MAX_EDGE = 128
    private const val TAG = "ShortcutIcons"
    private val ID = Regex("[A-Za-z0-9-]+")
}
