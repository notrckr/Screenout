package com.notrckr.screenout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Screenshot canvas with a crop rectangle and freehand ink.
 * Strokes are stored in bitmap pixels so a save does not depend on the view size.
 */
internal class MarkupView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    constructor(context: Context) : this(context, null)

    enum class Mode { Draw, Crop }

    var mode: Mode = Mode.Draw
        set(value) {
            field = value
            activeStroke = null
            invalidate()
        }

    var inkColor: Int = Color.WHITE
    var inkWidthPx: Float = 12f

    private var source: Bitmap? = null
    private val strokes = ArrayList<Stroke>()
    private val history = ArrayDeque<Action>()
    private var crop = CropMath.full()
    private var activeStroke: Stroke? = null
    private var cropDrag: CropDrag? = null
    private val imageMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint().apply { color = 0x99000000.toInt() }
    private val cropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun setImage(bitmap: Bitmap) {
        source = bitmap
        strokes.clear()
        history.clear()
        crop = CropMath.full()
        activeStroke = null
        requestLayout()
        invalidate()
    }

    fun setCropPreset(preset: Float?) {
        val image = source ?: return
        val aspect = image.width / image.height.toFloat()
        val previous = crop
        crop = CropMath.centered(aspect, preset)
        if (previous != crop) history.addLast(Action.CropChanged(previous))
        invalidate()
    }

    fun undo() {
        when (val action = history.removeLastOrNull()) {
            is Action.StrokeAdded -> strokes.remove(action.stroke)
            is Action.CropChanged -> crop = action.previous
            null -> Unit
        }
        invalidate()
    }

    fun hasEdits(): Boolean = history.isNotEmpty()

    fun render(): Bitmap {
        val image = source ?: error("No screenshot to render")
        val pixels = pixelCrop(image)
        val width = pixels.width().coerceAtLeast(1)
        val height = pixels.height().coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawBitmap(image, pixels, Rect(0, 0, width, height), bitmapPaint)
        for (stroke in strokes) {
            drawStroke(canvas, stroke, -pixels.left.toFloat(), -pixels.top.toFloat(), useImageMatrix = false)
        }
        return output
    }

    override fun onDraw(canvas: Canvas) {
        val image = source ?: return
        updateMatrix(image)
        canvas.drawBitmap(image, imageMatrix, bitmapPaint)
        for (stroke in strokes) {
            drawStroke(canvas, stroke, 0f, 0f, useImageMatrix = true)
        }
        activeStroke?.let { drawStroke(canvas, it, 0f, 0f, useImageMatrix = true) }
        if (mode == Mode.Crop) drawCrop(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val image = source ?: return false
        updateMatrix(image)
        when (mode) {
            Mode.Draw -> onDrawTouch(event)
            Mode.Crop -> onCropTouch(event, image)
        }
        return true
    }

    private fun onDrawTouch(event: MotionEvent) {
        val point = toBitmap(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (point == null) return
                activeStroke = Stroke(inkColor, inkWidthPx / viewScale(), mutableListOf(point))
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (point != null) activeStroke?.points?.add(point)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (point != null) activeStroke?.points?.add(point)
                commitActiveStroke()
            }
        }
    }

    private fun commitActiveStroke() {
        val stroke = activeStroke
        activeStroke = null
        if (stroke != null && stroke.points.isNotEmpty()) {
            strokes.add(stroke)
            history.addLast(Action.StrokeAdded(stroke))
        }
        invalidate()
    }

    private fun onCropTouch(event: MotionEvent, image: Bitmap) {
        val mapped = floatArrayOf(event.x, event.y)
        inverseMatrix.mapPoints(mapped)
        val nx = (mapped[0] / image.width).coerceIn(0f, 1f)
        val ny = (mapped[1] / image.height).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val handle = hitHandle(event.x, event.y) ?: CropHandle.Move
                if (handle == CropHandle.Move && !containsNorm(crop, nx, ny)) {
                    cropDrag = null
                    return
                }
                cropDrag = CropDrag(handle, crop, nx, ny)
            }
            MotionEvent.ACTION_MOVE -> {
                val drag = cropDrag ?: return
                val dx = nx - drag.originX
                val dy = ny - drag.originY
                crop = if (drag.handle == CropHandle.Move) {
                    CropMath.move(drag.start, dx, dy)
                } else {
                    resize(drag.start, drag.handle, dx, dy)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val drag = cropDrag
                cropDrag = null
                if (drag != null && drag.start != crop) {
                    history.addLast(Action.CropChanged(drag.start))
                }
            }
        }
    }

    private fun resize(start: NormRect, handle: CropHandle, dx: Float, dy: Float): NormRect {
        var left = start.left
        var top = start.top
        var right = start.right
        var bottom = start.bottom
        if (handle == CropHandle.Left || handle == CropHandle.TopLeft || handle == CropHandle.BottomLeft) {
            left += dx
        }
        if (handle == CropHandle.Right || handle == CropHandle.TopRight || handle == CropHandle.BottomRight) {
            right += dx
        }
        if (handle == CropHandle.Top || handle == CropHandle.TopLeft || handle == CropHandle.TopRight) {
            top += dy
        }
        if (handle == CropHandle.Bottom || handle == CropHandle.BottomLeft || handle == CropHandle.BottomRight) {
            bottom += dy
        }
        return CropMath.clamp(NormRect(left, top, right, bottom))
    }

    private fun drawCrop(canvas: Canvas) {
        val image = source ?: return
        val viewRect = toView(crop, image)
        canvas.drawRect(0f, 0f, width.toFloat(), viewRect.top, shadePaint)
        canvas.drawRect(0f, viewRect.bottom, width.toFloat(), height.toFloat(), shadePaint)
        canvas.drawRect(0f, viewRect.top, viewRect.left, viewRect.bottom, shadePaint)
        canvas.drawRect(viewRect.right, viewRect.top, width.toFloat(), viewRect.bottom, shadePaint)
        canvas.drawRect(viewRect, cropPaint)
        val radius = handleRadius()
        for (point in arrayOf(
            viewRect.left to viewRect.top,
            viewRect.right to viewRect.top,
            viewRect.left to viewRect.bottom,
            viewRect.right to viewRect.bottom,
        )) {
            canvas.drawCircle(point.first, point.second, radius, handlePaint)
        }
    }

    private fun drawStroke(
        canvas: Canvas,
        stroke: Stroke,
        offsetX: Float,
        offsetY: Float,
        useImageMatrix: Boolean,
    ) {
        if (stroke.points.isEmpty()) return
        inkPaint.color = stroke.color
        inkPaint.strokeWidth = stroke.width
        canvas.save()
        if (useImageMatrix) canvas.concat(imageMatrix)
        if (stroke.points.size == 1) {
            val point = stroke.points.first()
            inkPaint.style = Paint.Style.FILL
            canvas.drawCircle(point.first + offsetX, point.second + offsetY, stroke.width / 2f, inkPaint)
            inkPaint.style = Paint.Style.STROKE
        } else {
            val path = Path()
            stroke.points.forEachIndexed { index, point ->
                val x = point.first + offsetX
                val y = point.second + offsetY
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, inkPaint)
        }
        canvas.restore()
    }

    private fun updateMatrix(image: Bitmap) {
        val scale = minOf(width / image.width.toFloat(), height / image.height.toFloat())
        val dx = (width - image.width * scale) / 2f
        val dy = (height - image.height * scale) / 2f
        imageMatrix.setScale(scale, scale)
        imageMatrix.postTranslate(dx, dy)
        imageMatrix.invert(inverseMatrix)
    }

    private fun viewScale(): Float {
        val image = source ?: return 1f
        if (width == 0 || height == 0) return 1f
        return minOf(width / image.width.toFloat(), height / image.height.toFloat())
    }

    private fun toBitmap(x: Float, y: Float): Pair<Float, Float>? {
        val image = source ?: return null
        val mapped = floatArrayOf(x, y)
        inverseMatrix.mapPoints(mapped)
        if (mapped[0] < 0f || mapped[1] < 0f || mapped[0] > image.width || mapped[1] > image.height) {
            return null
        }
        return mapped[0] to mapped[1]
    }

    private fun toView(rect: NormRect, image: Bitmap): RectF {
        val points = floatArrayOf(
            rect.left * image.width,
            rect.top * image.height,
            rect.right * image.width,
            rect.bottom * image.height,
        )
        imageMatrix.mapPoints(points)
        return RectF(points[0], points[1], points[2], points[3])
    }

    private fun hitHandle(x: Float, y: Float): CropHandle? {
        val image = source ?: return null
        val rect = toView(crop, image)
        val radius = handleRadius() * 2f
        val corners = listOf(
            CropHandle.TopLeft to (rect.left to rect.top),
            CropHandle.TopRight to (rect.right to rect.top),
            CropHandle.BottomLeft to (rect.left to rect.bottom),
            CropHandle.BottomRight to (rect.right to rect.bottom),
        )
        for ((handle, point) in corners) {
            if (hypot(x - point.first, y - point.second) <= radius) return handle
        }
        if (abs(x - rect.left) <= radius && y in rect.top..rect.bottom) return CropHandle.Left
        if (abs(x - rect.right) <= radius && y in rect.top..rect.bottom) return CropHandle.Right
        if (abs(y - rect.top) <= radius && x in rect.left..rect.right) return CropHandle.Top
        if (abs(y - rect.bottom) <= radius && x in rect.left..rect.right) return CropHandle.Bottom
        return null
    }

    private fun handleRadius(): Float = resources.displayMetrics.density * 7f

    private fun pixelCrop(image: Bitmap): Rect {
        val left = (crop.left * image.width).toInt().coerceIn(0, image.width - 1)
        val top = (crop.top * image.height).toInt().coerceIn(0, image.height - 1)
        val right = (crop.right * image.width).toInt().coerceIn(left + 1, image.width)
        val bottom = (crop.bottom * image.height).toInt().coerceIn(top + 1, image.height)
        return Rect(left, top, right, bottom)
    }

    private fun containsNorm(rect: NormRect, x: Float, y: Float): Boolean {
        return x in rect.left..rect.right && y in rect.top..rect.bottom
    }

    private data class Stroke(
        val color: Int,
        val width: Float,
        val points: MutableList<Pair<Float, Float>>,
    )

    private data class CropDrag(
        val handle: CropHandle,
        val start: NormRect,
        val originX: Float,
        val originY: Float,
    )

    private sealed class Action {
        data class StrokeAdded(val stroke: Stroke) : Action()
        data class CropChanged(val previous: NormRect) : Action()
    }
}
