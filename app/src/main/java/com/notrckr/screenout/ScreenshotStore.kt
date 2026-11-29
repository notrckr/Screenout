package com.notrckr.screenout

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes a PNG into Pictures/Screenout.
 * API 29+ uses MediaStore. Older releases use the public Pictures directory
 * and require WRITE_EXTERNAL_STORAGE, which the manifest limits to API 28.
 */
internal object ScreenshotStore {
    fun save(context: Context, bitmap: Bitmap): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveMediaStore(context, bitmap)
            } else {
                saveLegacy(context, bitmap)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write screenshot", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Storage permission missing for screenshot", e)
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveMediaStore(context: Context, bitmap: Bitmap): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, ScreenshotNames.displayName(System.currentTimeMillis()))
            put(MediaStore.MediaColumns.MIME_TYPE, MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, ScreenshotNames.RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("PNG compress failed")
                }
            } ?: throw IOException("No output stream")
            val published = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, published, null, null)
            true
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, bitmap: Bitmap): Boolean {
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(pictures, ScreenshotNames.ALBUM)
        if (!dir.exists() && !dir.mkdirs()) return false
        val file = File(dir, ScreenshotNames.displayName(System.currentTimeMillis()))
        FileOutputStream(file).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("PNG compress failed")
            }
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(MIME), null)
        return true
    }

    private const val TAG = "ScreenshotStore"
    private const val MIME = "image/png"
}
