package com.notrckr.screenout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Takes one screenshot from an existing [MediaProjection] and writes a PNG.
 *
 * The projection callback must already be registered. A virtual display is
 * created only for this shot and released immediately afterward, so the screen
 * is not mirrored between taps.
 * Call [capture] from the main thread. [Listener] is invoked on the main thread.
 */
internal class ScreenCapturer(
    private val context: Context,
    private val background: Handler,
    private val listener: Listener,
) {
    fun interface Listener {
        fun onCaptured(success: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val finished = AtomicBoolean(true)
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private val timeout = Runnable { tryFinish(success = false) }

    fun capture(projection: MediaProjection) {
        if (!finished.compareAndSet(true, false)) return
        try {
            val windowManager = context.getSystemService(WindowManager::class.java)
            if (windowManager == null) {
                tryFinish(success = false)
                return
            }
            val size = captureSize(windowManager)
            if (size.first < 1 || size.second < 1) {
                tryFinish(success = false)
                return
            }
            val reader = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ imageReader ->
                onImage(imageReader)
            }, background)
            virtualDisplay = projection.createVirtualDisplay(
                DISPLAY_NAME,
                size.first,
                size.second,
                context.resources.displayMetrics.densityDpi.coerceAtLeast(1),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                null,
            )
            mainHandler.postDelayed(timeout, TIMEOUT_MS)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not start screen capture", e)
            tryFinish(success = false)
        }
    }

    fun cancel() {
        if (!finished.compareAndSet(false, true)) return
        mainHandler.removeCallbacks(timeout)
        releaseSurfaces()
    }

    private fun onImage(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not acquire capture frame", e)
            null
        } ?: return
        if (!finished.compareAndSet(false, true)) {
            image.close()
            return
        }
        var bitmap: Bitmap? = null
        val success = try {
            bitmap = imageToBitmap(image)
            image.close()
            ScreenshotStore.save(context, bitmap)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not encode screenshot", e)
            closeQuietly(image)
            false
        } finally {
            bitmap?.recycle()
        }
        val captured = success
        mainHandler.post {
            mainHandler.removeCallbacks(timeout)
            releaseSurfaces()
            listener.onCaptured(captured)
        }
    }

    private fun tryFinish(success: Boolean) {
        if (!finished.compareAndSet(false, true)) return
        mainHandler.removeCallbacks(timeout)
        releaseSurfaces()
        mainHandler.post { listener.onCaptured(success) }
    }

    private fun releaseSurfaces() {
        val display: VirtualDisplay?
        val reader: ImageReader?
        synchronized(this) {
            display = virtualDisplay
            reader = imageReader
            virtualDisplay = null
            imageReader = null
        }
        try {
            display?.release()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not release virtual display", e)
        }
        try {
            reader?.close()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not close image reader", e)
        }
    }

    private fun captureSize(windowManager: WindowManager): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }

    private fun closeQuietly(image: Image) {
        try {
            image.close()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not close image", e)
        }
    }

    private companion object {
        const val TAG = "ScreenCapturer"
        const val DISPLAY_NAME = "Screenout"
        const val TIMEOUT_MS = 4_000L

        fun imageToBitmap(image: Image): Bitmap {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            if (pixelStride != 4) {
                error("Unexpected pixel stride $pixelStride")
            }
            val buffer = plane.buffer
            val width = image.width
            val height = image.height
            val rowPadding = plane.rowStride - pixelStride * width
            val paddedWidth = width + rowPadding / pixelStride
            buffer.rewind()
            val bitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)
            if (paddedWidth == width) return bitmap
            return Bitmap.createBitmap(bitmap, 0, 0, width, height).also { bitmap.recycle() }
        }
    }
}
