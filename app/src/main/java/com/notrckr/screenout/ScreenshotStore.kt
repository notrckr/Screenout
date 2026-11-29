package com.notrckr.screenout

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes a PNG into Pictures/Screenout.
 * API 29+ uses MediaStore. Older releases use the public Pictures directory
 * and require WRITE_EXTERNAL_STORAGE, which the manifest limits to API 28.
 */
internal object ScreenshotStore {
    fun save(context: Context, bitmap: Bitmap): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveMediaStore(context, bitmap)
            } else {
                saveLegacy(context, bitmap)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not write screenshot", e)
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "Storage permission missing for screenshot", e)
            null
        }
    }

    fun delete(context: Context, uri: Uri): Boolean {
        return try {
            if (uri.authority == fileProviderAuthority(context)) {
                deleteLegacyFile(uri)
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not delete screenshot", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not delete screenshot", e)
            false
        }
    }

    fun fileProviderAuthority(context: Context): String = "${context.packageName}.files"

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveMediaStore(context: Context, bitmap: Bitmap): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, ScreenshotNames.displayName(System.currentTimeMillis()))
            put(MediaStore.MediaColumns.MIME_TYPE, MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, ScreenshotNames.RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("PNG compress failed")
                }
            } ?: throw IOException("No output stream")
            val published = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            if (resolver.update(uri, published, null, null) < 1) {
                deletePending(resolver, uri)
                null
            } else {
                uri
            }
        } catch (e: Exception) {
            deletePending(resolver, uri)
            Log.w(TAG, "Could not write screenshot", e)
            null
        }
    }

    private fun deletePending(resolver: android.content.ContentResolver, uri: android.net.Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not remove the unfinished screenshot", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, bitmap: Bitmap): Uri? {
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(pictures, ScreenshotNames.ALBUM)
        if (!dir.exists() && !dir.mkdirs()) return null
        val name = ScreenshotNames.displayName(System.currentTimeMillis())
        val file = File(dir, name)
        FileOutputStream(file).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("PNG compress failed")
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, MIME)
            put(MediaStore.Images.Media.DATA, file.absolutePath)
        }
        val inserted = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (inserted != null) return inserted
        return FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
    }

    @Suppress("DEPRECATION")
    private fun deleteLegacyFile(uri: Uri): Boolean {
        val name = uri.lastPathSegment ?: return false
        if (!ScreenshotNames.isSafeFileName(name)) return false
        val pictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        return File(pictures, "${ScreenshotNames.ALBUM}/$name").delete()
    }

    private const val TAG = "ScreenshotStore"
    private const val MIME = "image/png"
}
