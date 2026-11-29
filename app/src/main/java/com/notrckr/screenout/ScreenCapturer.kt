package com.notrckr.screenout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One VirtualDisplay for the whole MediaProjection session.
 *
 * Android 14+ allows a single createVirtualDisplay per consent token. Releasing
 * that display ends screen sharing, so this display stays up until [stop].
 * Frames are discarded until [captureNext] arms the next image.
 * Call [start], [captureNext], and [stop] from the main thread.
 * [Listener] is invoked on the main thread.
 */
internal class ScreenCapturer(
    private val context: Context,
    private val background: Handler,
    private val listener: Listener,
) {
    fun interface Listener {
        fun onCaptured(thumbnail: Bitmap?, savedUri: Uri?, failure: CaptureFailure)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val phase = AtomicInteger(CaptureFrames.DRAIN)
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private val timeout = Runnable { onTimeout() }

    val isActive: Boolean
        get() = virtualDisplay != null

    fun start(projection: MediaProjection): Boolean {
        if (virtualDisplay != null) return true
        return try {
            val windowManager = context.getSystemService(WindowManager::class.java) ?: return false
            val size = captureSize(windowManager)
            if (size.first < 2 || size.second < 2) return false
            Log.i(TAG, "Opening capture display ${size.first}x${size.second}")
            val reader = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, MAX_IMAGES)
            imageReader = reader
            reader.setOnImageAvailableListener({ imageReader -> onImage(imageReader) }, background)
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
            phase.set(CaptureFrames.DRAIN)
            virtualDisplay != null
        } catch (e: RuntimeException) {
            Log.e(TAG, "Could not open the capture display", e)
            releaseSurfaces()
            false
        }
    }

    /** Call after overlays are hidden. The next available frame is saved. */
    fun captureNext() {
        if (virtualDisplay == null || imageReader == null) {
            Log.e(TAG, "Capture requested with no virtual display")
            listener.onCaptured(null, null, CaptureFailure.NoDisplay)
            return
        }
        phase.set(CaptureFrames.TAKE)
        mainHandler.removeCallbacks(timeout)
        mainHandler.postDelayed(timeout, TIMEOUT_MS)
        // The listener only runs when a new buffer arrives. A frame may already
        // be queued, so also pull one on the reader thread.
        background.post {
            val reader = imageReader ?: return@post
            onImage(reader)
        }
    }

    fun stop() {
        phase.set(CaptureFrames.DRAIN)
        mainHandler.removeCallbacks(timeout)
        releaseSurfaces()
    }

    private fun onTimeout() {
        val previous = phase.getAndSet(CaptureFrames.DRAIN)
        if (CaptureFrames.shouldSave(previous)) {
            Log.e(TAG, "Timed out waiting for a capture frame")
            listener.onCaptured(null, null, CaptureFailure.NoFrame)
        }
    }

    private fun onImage(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not acquire capture frame", e)
            null
        } ?: return
        if (!CaptureFrames.shouldSave(phase.get()) ||
            !phase.compareAndSet(CaptureFrames.TAKE, CaptureFrames.DRAIN)
        ) {
            image.close()
            return
        }
        mainHandler.removeCallbacks(timeout)
        var full: Bitmap? = null
        var thumbnail: Bitmap? = null
        var uri: Uri? = null
        var failure = CaptureFailure.None
        try {
            full = imageToBitmap(image)
            image.close()
            uri = ScreenshotStore.save(context, full)
            if (uri == null) {
                failure = CaptureFailure.NotSaved
                Log.e(TAG, "Screenshot save returned no URI")
            } else {
                thumbnail = thumbnailOf(full)
                Log.i(TAG, "Screenshot saved")
            }
        } catch (e: RuntimeException) {
            failure = CaptureFailure.Unreadable
            Log.e(TAG, "Could not encode screenshot", e)
            closeQuietly(image)
        } finally {
            if (full != null && full !== thumbnail) full.recycle()
        }
        val deliveredThumb = if (uri != null) thumbnail else null
        if (deliveredThumb == null) thumbnail?.recycle()
        val deliveredUri = uri
        val deliveredFailure = if (uri != null) CaptureFailure.None else failure
        mainHandler.post { listener.onCaptured(deliveredThumb, deliveredUri, deliveredFailure) }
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
            CaptureFrames.evenSize(bounds.width()) to CaptureFrames.evenSize(bounds.height())
        } else {
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            CaptureFrames.evenSize(metrics.widthPixels) to CaptureFrames.evenSize(metrics.heightPixels)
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
        const val MAX_IMAGES = 3
        const val THUMB_MAX_PX = 360

        fun imageToBitmap(image: Image): Bitmap {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            if (pixelStride != 4) error("Unexpected pixel stride $pixelStride")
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

        fun thumbnailOf(source: Bitmap): Bitmap {
            val scale = min(
                1f,
                min(THUMB_MAX_PX / source.width.toFloat(), THUMB_MAX_PX / source.height.toFloat()),
            )
            if (scale >= 1f) return source
            val width = (source.width * scale).roundToInt().coerceAtLeast(1)
            val height = (source.height * scale).roundToInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(source, width, height, true)
        }
    }
}
