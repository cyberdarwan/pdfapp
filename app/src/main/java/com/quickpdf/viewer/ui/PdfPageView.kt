package com.quickpdf.viewer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.quickpdf.viewer.model.EditorTool
import com.quickpdf.viewer.model.NormPoint
import com.quickpdf.viewer.model.PdfAnnotation
import com.quickpdf.viewer.model.ReadingMode
import com.quickpdf.viewer.pdf.PdfCoordinateMapper
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Renders a single PDF page bitmap together with its rotation-synchronized annotations
 * (pen, highlighter, text, and vector signature) and handles interactive editing touches.
 */
class PdfPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        fun onAddAnnotation(pageId: Long, annotation: PdfAnnotation)
        fun onUpdateAnnotation(pageId: Long, annotation: PdfAnnotation)
        fun onRemoveAnnotation(pageId: Long, annotationId: String)
        fun onRequestAddText(pageId: Long, baseX: Float, baseY: Float)
        fun onRequestEditText(pageId: Long, annotation: PdfAnnotation.Text)
        fun onRequestPlaceSignature(pageId: Long, baseX: Float, baseY: Float)
    }

    var listener: Listener? = null

    private var pageId: Long = -1L
    private var bitmap: Bitmap? = null
    private var extraRotationDeg: Int = 0
    private var annotations: List<PdfAnnotation> = emptyList()
    private var readingMode: ReadingMode = ReadingMode.NORMAL

    var activeTool: EditorTool = EditorTool.VIEW
        set(value) {
            if (field != value) {
                field = value
                if (value != EditorTool.SIGN && value != EditorTool.TEXT) {
                    selectedAnnotationId = null
                }
                invalidate()
            }
        }
    var strokeColor: Int = Color.parseColor("#111111")
    var strokeWidthRatio: Float = 0.0045f
    var highlightColor: Int = Color.parseColor("#FFE600")
    var highlightWidthRatio: Float = 0.026f

    private var selectedAnnotationId: String? = null
    private val erasedIdsInGesture = HashSet<String>()
    private val activeStrokePoints = ArrayList<NormPoint>()
    private var isDrawingStroke = false
    private val strokePath = Path()
    private val destRect = RectF()
    private val tempRect = RectF()

    // Drag / resize state for text & signature
    private enum class DragMode { NONE, MOVE_TEXT, MOVE_SIG, RESIZE_SIG }
    private var dragMode = DragMode.NONE
    private var dragOriginal: PdfAnnotation? = null
    private var dragCurrent: PdfAnnotation? = null
    private var dragStartBase = NormPoint(0f, 0f)
    private var dragMoved = false

    private val density = resources.displayMetrics.density

    private val paperPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val penPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.SANS_SERIF
        style = Paint.Style.FILL
    }

    private val sigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C93B2B")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        pathEffect = DashPathEffect(floatArrayOf(5f * density, 4f * density), 0f)
    }

    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C93B2B")
        style = Paint.Style.FILL
    }

    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9A9AA3")
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
    }

    private var pageNumberLabel: String = ""

    private val darkFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                -0.92f, 0f, 0f, 0f, 240f,
                0f, -0.92f, 0f, 0f, 240f,
                0f, 0f, -0.92f, 0f, 242f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    private val sepiaFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.96f, 0.04f, 0f, 0f, 4f,
                0.02f, 0.90f, 0.02f, 0f, 0f,
                0f, 0.02f, 0.78f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    private val multiplyXfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)

    fun bind(
        pageId: Long,
        pageNumber: Int,
        extraRotationDeg: Int,
        annotations: List<PdfAnnotation>,
        readingMode: ReadingMode,
        bitmap: Bitmap?
    ) {
        this.pageId = pageId
        this.pageNumberLabel = pageNumber.toString()
        this.extraRotationDeg = PdfCoordinateMapper.normalizeRotation(extraRotationDeg)
        this.annotations = annotations
        this.readingMode = readingMode
        this.bitmap = bitmap
        if (selectedAnnotationId != null && annotations.none { it.id == selectedAnnotationId }) {
            selectedAnnotationId = null
        }
        invalidate()
    }

    fun setBitmap(bitmap: Bitmap?) {
        this.bitmap = bitmap
        invalidate()
    }

    private fun baseDimensions(): Pair<Float, Float> {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        return if (extraRotationDeg in setOf(90, 270)) h to w else w to h
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paperPaint.color = when (readingMode) {
            ReadingMode.DARK -> Color.parseColor("#18181B")
            ReadingMode.SEPIA -> Color.parseColor("#F4ECD8")
            ReadingMode.NORMAL -> Color.WHITE
        }
        canvas.drawRect(0f, 0f, w, h, paperPaint)

        val (baseW, baseH) = baseDimensions()

        // Use an offscreen layer only when drawing highlights with MULTIPLY blend so it blends against the page
        val hasHighlights = annotations.any { it is PdfAnnotation.Stroke && it.isHighlight } ||
            (isDrawingStroke && activeTool == EditorTool.HIGHLIGHT)
        val useMultiplyLayer = hasHighlights && readingMode != ReadingMode.DARK

        val saveCount = if (useMultiplyLayer) {
            canvas.saveLayer(0f, 0f, w, h, null)
        } else {
            canvas.save()
        }

        when (extraRotationDeg) {
            90 -> {
                canvas.translate(w, 0f)
                canvas.rotate(90f)
            }
            180 -> {
                canvas.translate(w, h)
                canvas.rotate(180f)
            }
            270 -> {
                canvas.translate(0f, h)
                canvas.rotate(270f)
            }
        }

        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            bitmapPaint.colorFilter = when (readingMode) {
                ReadingMode.DARK -> darkFilter
                ReadingMode.SEPIA -> sepiaFilter
                ReadingMode.NORMAL -> null
            }
            destRect.set(0f, 0f, baseW, baseH)
            canvas.drawBitmap(bmp, null, destRect, bitmapPaint)
        } else {
            placeholderPaint.color = if (readingMode == ReadingMode.DARK) {
                Color.parseColor("#52525B")
            } else {
                Color.parseColor("#A1A1AA")
            }
            canvas.drawText(pageNumberLabel, baseW / 2f, baseH / 2f, placeholderPaint)
        }

        // Draw highlights first so ink & text remain crisp on top
        for (ann in annotations) {
            if (ann is PdfAnnotation.Stroke && ann.isHighlight) {
                drawStroke(canvas, ann, baseW, baseH)
            }
        }
        if (isDrawingStroke && activeTool == EditorTool.HIGHLIGHT && activeStrokePoints.isNotEmpty()) {
            drawStrokePoints(canvas, activeStrokePoints, highlightColor, highlightWidthRatio, true, baseW, baseH)
        }

        // Draw pen strokes, text, and signatures
        for (ann in annotations) {
            val effective = if (dragCurrent != null && dragCurrent?.id == ann.id) dragCurrent!! else ann
            when (effective) {
                is PdfAnnotation.Stroke -> if (!effective.isHighlight) drawStroke(canvas, effective, baseW, baseH)
                is PdfAnnotation.Text -> drawText(canvas, effective, baseW, baseH)
                is PdfAnnotation.Signature -> drawSignature(canvas, effective, baseW, baseH)
            }
        }

        if (isDrawingStroke && activeTool == EditorTool.PEN && activeStrokePoints.isNotEmpty()) {
            drawStrokePoints(canvas, activeStrokePoints, strokeColor, strokeWidthRatio, false, baseW, baseH)
        }

        canvas.restoreToCount(saveCount)
    }

    private fun drawStroke(canvas: Canvas, stroke: PdfAnnotation.Stroke, baseW: Float, baseH: Float) {
        drawStrokePoints(canvas, stroke.points, stroke.color, stroke.widthRatio, stroke.isHighlight, baseW, baseH)
    }

    private fun drawStrokePoints(
        canvas: Canvas,
        points: List<NormPoint>,
        color: Int,
        widthRatio: Float,
        isHighlight: Boolean,
        baseW: Float,
        baseH: Float
    ) {
        if (points.isEmpty()) return
        val paint = if (isHighlight) highlightPaint else penPaint
        paint.color = if (isHighlight) color else displayInkColor(color)
        if (isHighlight) {
            paint.alpha = if (readingMode == ReadingMode.DARK) 105 else 110
            paint.xfermode = if (readingMode == ReadingMode.DARK) null else multiplyXfermode
        } else {
            paint.alpha = 255
            paint.xfermode = null
        }
        paint.strokeWidth = (widthRatio * baseW).coerceAtLeast(if (isHighlight) 6f else 1.5f)

        if (points.size == 1) {
            canvas.drawPoint(points[0].x * baseW, points[0].y * baseH, paint)
            return
        }

        strokePath.reset()
        var prevX = points[0].x * baseW
        var prevY = points[0].y * baseH
        strokePath.moveTo(prevX, prevY)
        for (i in 1 until points.size) {
            val cx = points[i].x * baseW
            val cy = points[i].y * baseH
            val midX = (prevX + cx) * 0.5f
            val midY = (prevY + cy) * 0.5f
            strokePath.quadTo(prevX, prevY, midX, midY)
            prevX = cx
            prevY = cy
        }
        strokePath.lineTo(prevX, prevY)
        canvas.drawPath(strokePath, paint)
    }

    private fun displayInkColor(color: Int): Int {
        if (readingMode != ReadingMode.DARK) return color
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        return if (lum < 80f) {
            Color.rgb((240 - r).coerceIn(0, 255), (240 - g).coerceIn(0, 255), (242 - b).coerceIn(0, 255))
        } else {
            color
        }
    }

    private fun computeLocalTextSize(ann: PdfAnnotation.Text, baseH: Float): Pair<Float, Float> {
        val textSize = (ann.fontSizeRatio * baseH).coerceIn(10f, 180f)
        textPaint.textSize = textSize
        val lines = ann.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var maxLineW = 0f
        for (line in lines) {
            maxLineW = max(maxLineW, textPaint.measureText(line))
        }
        val lineHeight = textSize * 1.25f
        return max(maxLineW, 24f * density) to (lines.size * lineHeight)
    }

    private fun isPointInText(
        ann: PdfAnnotation.Text,
        px: Float,
        py: Float,
        baseW: Float,
        baseH: Float,
        extraPad: Float
    ): Boolean {
        val (boxW, boxH) = computeLocalTextSize(ann, baseH)
        val dx = px - ann.x * baseW
        val dy = py - ann.y * baseH
        val (lx, ly) = when (PdfCoordinateMapper.normalizeRotation(ann.rotationDeg)) {
            90 -> (-dy) to dx
            180 -> (-dx) to (-dy)
            270 -> dy to (-dx)
            else -> dx to dy
        }
        val pad = 6f * density + extraPad
        return lx in -pad..(boxW + pad) && ly in -pad..(boxH + pad)
    }

    private fun drawText(canvas: Canvas, ann: PdfAnnotation.Text, baseW: Float, baseH: Float) {
        val textSize = (ann.fontSizeRatio * baseH).coerceIn(10f, 180f)
        textPaint.textSize = textSize
        textPaint.color = displayInkColor(ann.color)
        val lines = ann.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val lineHeight = textSize * 1.25f
        val anchorX = ann.x * baseW
        val anchorY = ann.y * baseH

        canvas.save()
        canvas.translate(anchorX, anchorY)
        val rot = PdfCoordinateMapper.normalizeRotation(ann.rotationDeg)
        if (rot != 0) canvas.rotate(-rot.toFloat())

        val baselineOffset = -textPaint.ascent()
        for (i in lines.indices) {
            canvas.drawText(lines[i], 0f, baselineOffset + i * lineHeight, textPaint)
        }

        if (selectedAnnotationId == ann.id && activeTool == EditorTool.TEXT) {
            val (boxW, boxH) = computeLocalTextSize(ann, baseH)
            val pad = 6f * density
            tempRect.set(-pad, -pad, boxW + pad, boxH + pad)
            canvas.drawRoundRect(tempRect, 4f * density, 4f * density, selectionPaint)
        }
        canvas.restore()
    }

    private fun drawSignature(canvas: Canvas, ann: PdfAnnotation.Signature, baseW: Float, baseH: Float) {
        val left = ann.x * baseW
        val top = ann.y * baseH
        val sigW = ann.width * baseW
        val sigH = ann.height * baseH
        sigPaint.color = displayInkColor(ann.color)
        sigPaint.strokeWidth = (sigW * 0.018f).coerceIn(1.8f, 7f)

        for (stroke in ann.strokes) {
            if (stroke.isEmpty()) continue
            if (stroke.size == 1) {
                canvas.drawPoint(left + stroke[0].x * sigW, top + stroke[0].y * sigH, sigPaint)
                continue
            }
            strokePath.reset()
            var px = left + stroke[0].x * sigW
            var py = top + stroke[0].y * sigH
            strokePath.moveTo(px, py)
            for (i in 1 until stroke.size) {
                val cx = left + stroke[i].x * sigW
                val cy = top + stroke[i].y * sigH
                strokePath.quadTo(px, py, (px + cx) * 0.5f, (py + cy) * 0.5f)
                px = cx
                py = cy
            }
            strokePath.lineTo(px, py)
            canvas.drawPath(strokePath, sigPaint)
        }

        if (selectedAnnotationId == ann.id && activeTool == EditorTool.SIGN) {
            val pad = 4f * density
            tempRect.set(left - pad, top - pad, left + sigW + pad, top + sigH + pad)
            canvas.drawRoundRect(tempRect, 4f * density, 4f * density, selectionPaint)

            val r = 10f * density
            // Bottom-right resize handle
            canvas.drawCircle(tempRect.right, tempRect.bottom, r, handleFillPaint)
            val d = r * 0.42f
            canvas.drawLine(tempRect.right - d, tempRect.bottom - d, tempRect.right + d, tempRect.bottom + d, handleStrokePaint)

            // Top-right delete handle
            canvas.drawCircle(tempRect.right, tempRect.top, r, handleFillPaint)
            canvas.drawLine(tempRect.right - d, tempRect.top - d, tempRect.right + d, tempRect.top + d, handleStrokePaint)
            canvas.drawLine(tempRect.right + d, tempRect.top - d, tempRect.right - d, tempRect.top + d, handleStrokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (activeTool == EditorTool.VIEW || width == 0 || height == 0) {
            return false
        }
        if (event.pointerCount > 1) {
            cancelActiveGesture()
            return false
        }

        val vx = (event.x / width).coerceIn(0f, 1f)
        val vy = (event.y / height).coerceIn(0f, 1f)
        val basePt = PdfCoordinateMapper.viewToBase(vx, vy, extraRotationDeg)
        val (baseW, baseH) = baseDimensions()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                return handleDown(basePt, baseW, baseH)
            }
            MotionEvent.ACTION_MOVE -> {
                return handleMove(basePt, baseW, baseH)
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                erasedIdsInGesture.clear()
                val handled = handleUp(basePt, baseW, baseH)
                if (handled) performClick()
                return handled
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                erasedIdsInGesture.clear()
                cancelActiveGesture()
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean = super.performClick()

    private fun handleDown(pt: NormPoint, baseW: Float, baseH: Float): Boolean {
        when (activeTool) {
            EditorTool.PEN, EditorTool.HIGHLIGHT -> {
                isDrawingStroke = true
                activeStrokePoints.clear()
                activeStrokePoints.add(pt)
                invalidate()
                return true
            }
            EditorTool.ERASE -> {
                eraseAt(pt, baseW, baseH)
                return true
            }
            EditorTool.TEXT -> {
                val hit = hitTestText(pt, baseW, baseH)
                if (hit != null) {
                    selectedAnnotationId = hit.id
                    dragMode = DragMode.MOVE_TEXT
                    dragOriginal = hit
                    dragCurrent = hit
                    dragStartBase = pt
                    dragMoved = false
                } else {
                    selectedAnnotationId = null
                    dragMode = DragMode.NONE
                    dragStartBase = pt
                    dragMoved = false
                }
                invalidate()
                return true
            }
            EditorTool.SIGN -> {
                // Check handles on currently selected signature first
                val selectedSig = annotations.filterIsInstance<PdfAnnotation.Signature>()
                    .firstOrNull { it.id == selectedAnnotationId }
                if (selectedSig != null) {
                    val pad = 4f * density
                    val left = selectedSig.x * baseW - pad
                    val top = selectedSig.y * baseH - pad
                    val right = (selectedSig.x + selectedSig.width) * baseW + pad
                    val bottom = (selectedSig.y + selectedSig.height) * baseH + pad
                    val px = pt.x * baseW
                    val py = pt.y * baseH
                    val hitRadius = 22f * density

                    if (hypot(px - right, py - top) <= hitRadius) {
                        selectedAnnotationId = null
                        listener?.onRemoveAnnotation(pageId, selectedSig.id)
                        invalidate()
                        return true
                    }
                    if (hypot(px - right, py - bottom) <= hitRadius) {
                        dragMode = DragMode.RESIZE_SIG
                        dragOriginal = selectedSig
                        dragCurrent = selectedSig
                        dragStartBase = pt
                        dragMoved = false
                        return true
                    }
                    if (px in left..right && py in top..bottom) {
                        dragMode = DragMode.MOVE_SIG
                        dragOriginal = selectedSig
                        dragCurrent = selectedSig
                        dragStartBase = pt
                        dragMoved = false
                        return true
                    }
                }

                val hitSig = hitTestSignature(pt, baseW, baseH)
                if (hitSig != null) {
                    selectedAnnotationId = hitSig.id
                    dragMode = DragMode.MOVE_SIG
                    dragOriginal = hitSig
                    dragCurrent = hitSig
                    dragStartBase = pt
                    dragMoved = false
                } else {
                    selectedAnnotationId = null
                    dragMode = DragMode.NONE
                    dragStartBase = pt
                    dragMoved = false
                }
                invalidate()
                return true
            }
            EditorTool.VIEW -> return false
        }
    }

    private fun handleMove(pt: NormPoint, baseW: Float, baseH: Float): Boolean {
        when (activeTool) {
            EditorTool.PEN, EditorTool.HIGHLIGHT -> {
                if (!isDrawingStroke) return false
                val last = activeStrokePoints.lastOrNull()
                if (last == null || hypot(pt.x - last.x, pt.y - last.y) >= 0.002f) {
                    activeStrokePoints.add(pt)
                    invalidate()
                }
                return true
            }
            EditorTool.ERASE -> {
                eraseAt(pt, baseW, baseH)
                return true
            }
            EditorTool.TEXT -> {
                if (dragMode == DragMode.MOVE_TEXT) {
                    val orig = dragOriginal as? PdfAnnotation.Text ?: return false
                    val dx = pt.x - dragStartBase.x
                    val dy = pt.y - dragStartBase.y
                    if (hypot(dx * baseW, dy * baseH) > 5f * density) dragMoved = true
                    dragCurrent = orig.copy(
                        x = (orig.x + dx).coerceIn(0.01f, 0.92f),
                        y = (orig.y + dy).coerceIn(0.01f, 0.95f)
                    )
                    invalidate()
                    return true
                }
            }
            EditorTool.SIGN -> {
                val orig = dragOriginal as? PdfAnnotation.Signature ?: return true
                val dx = pt.x - dragStartBase.x
                val dy = pt.y - dragStartBase.y
                if (hypot(dx * baseW, dy * baseH) > 4f * density) dragMoved = true
                when (dragMode) {
                    DragMode.MOVE_SIG -> {
                        dragCurrent = orig.copy(
                            x = (orig.x + dx).coerceIn(0f, (1f - orig.width).coerceAtLeast(0f)),
                            y = (orig.y + dy).coerceIn(0f, (1f - orig.height).coerceAtLeast(0f))
                        )
                        invalidate()
                    }
                    DragMode.RESIZE_SIG -> {
                        val aspect = (orig.height * baseH) / (orig.width * baseW).coerceAtLeast(1f)
                        val newW = (orig.width + dx).coerceIn(0.10f, (0.95f - orig.x).coerceAtLeast(0.10f))
                        val newH = ((newW * baseW * aspect) / baseH).coerceIn(0.03f, (0.95f - orig.y).coerceAtLeast(0.03f))
                        dragCurrent = orig.copy(width = newW, height = newH)
                        invalidate()
                    }
                    else -> {}
                }
                return true
            }
            EditorTool.VIEW -> return false
        }
        return true
    }

    private fun handleUp(pt: NormPoint, baseW: Float, baseH: Float): Boolean {
        when (activeTool) {
            EditorTool.PEN, EditorTool.HIGHLIGHT -> {
                if (isDrawingStroke && activeStrokePoints.isNotEmpty()) {
                    val isHl = activeTool == EditorTool.HIGHLIGHT
                    val stroke = PdfAnnotation.Stroke(
                        points = activeStrokePoints.toList(),
                        color = if (isHl) highlightColor else strokeColor,
                        widthRatio = if (isHl) highlightWidthRatio else strokeWidthRatio,
                        isHighlight = isHl
                    )
                    isDrawingStroke = false
                    activeStrokePoints.clear()
                    listener?.onAddAnnotation(pageId, stroke)
                    invalidate()
                }
                return true
            }
            EditorTool.TEXT -> {
                val orig = dragOriginal as? PdfAnnotation.Text
                val curr = dragCurrent as? PdfAnnotation.Text
                if (dragMode == DragMode.MOVE_TEXT && orig != null && curr != null) {
                    if (dragMoved) {
                        listener?.onUpdateAnnotation(pageId, curr)
                    } else {
                        listener?.onRequestEditText(pageId, orig)
                    }
                } else if (!dragMoved && hypot((pt.x - dragStartBase.x) * baseW, (pt.y - dragStartBase.y) * baseH) < 12f * density) {
                    listener?.onRequestAddText(pageId, pt.x.coerceIn(0.03f, 0.85f), pt.y.coerceIn(0.03f, 0.92f))
                }
                clearDragState()
                invalidate()
                return true
            }
            EditorTool.SIGN -> {
                val curr = dragCurrent
                if ((dragMode == DragMode.MOVE_SIG || dragMode == DragMode.RESIZE_SIG) && curr != null && dragMoved) {
                    listener?.onUpdateAnnotation(pageId, curr)
                } else if (dragMode == DragMode.NONE &&
                    hypot((pt.x - dragStartBase.x) * baseW, (pt.y - dragStartBase.y) * baseH) < 12f * density
                ) {
                    listener?.onRequestPlaceSignature(pageId, pt.x, pt.y)
                }
                clearDragState()
                invalidate()
                return true
            }
            EditorTool.ERASE -> return true
            EditorTool.VIEW -> return false
        }
    }

    fun selectAnnotation(id: String?) {
        selectedAnnotationId = id
        invalidate()
    }

    private fun clearDragState() {
        dragMode = DragMode.NONE
        dragOriginal = null
        dragCurrent = null
        dragMoved = false
    }

    private fun cancelActiveGesture() {
        if (isDrawingStroke || dragMode != DragMode.NONE) {
            isDrawingStroke = false
            activeStrokePoints.clear()
            clearDragState()
            invalidate()
        }
    }

    private fun eraseAt(pt: NormPoint, baseW: Float, baseH: Float) {
        val px = pt.x * baseW
        val py = pt.y * baseH
        val radius = 18f * density

        for (ann in annotations.asReversed()) {
            if (ann.id in erasedIdsInGesture) continue
            val hit = when (ann) {
                is PdfAnnotation.Text -> isPointInText(ann, px, py, baseW, baseH, radius * 0.5f)
                is PdfAnnotation.Signature -> {
                    tempRect.set(
                        ann.x * baseW - radius * 0.5f,
                        ann.y * baseH - radius * 0.5f,
                        (ann.x + ann.width) * baseW + radius * 0.5f,
                        (ann.y + ann.height) * baseH + radius * 0.5f
                    )
                    tempRect.contains(px, py)
                }
                is PdfAnnotation.Stroke -> {
                    val threshold = max(radius, ann.widthRatio * baseW * 0.65f)
                    isPointNearPolyline(px, py, ann.points, baseW, baseH, threshold)
                }
            }
            if (hit) {
                erasedIdsInGesture.add(ann.id)
                if (selectedAnnotationId == ann.id) selectedAnnotationId = null
                annotations = annotations.filterNot { it.id == ann.id }
                listener?.onRemoveAnnotation(pageId, ann.id)
                invalidate()
                return
            }
        }
    }

    private fun hitTestText(pt: NormPoint, baseW: Float, baseH: Float): PdfAnnotation.Text? {
        val px = pt.x * baseW
        val py = pt.y * baseH
        for (ann in annotations.asReversed()) {
            if (ann is PdfAnnotation.Text && isPointInText(ann, px, py, baseW, baseH, 10f * density)) {
                return ann
            }
        }
        return null
    }

    private fun hitTestSignature(pt: NormPoint, baseW: Float, baseH: Float): PdfAnnotation.Signature? {
        val px = pt.x * baseW
        val py = pt.y * baseH
        for (ann in annotations.asReversed()) {
            if (ann is PdfAnnotation.Signature) {
                tempRect.set(
                    ann.x * baseW - 8f * density,
                    ann.y * baseH - 8f * density,
                    (ann.x + ann.width) * baseW + 8f * density,
                    (ann.y + ann.height) * baseH + 8f * density
                )
                if (tempRect.contains(px, py)) return ann
            }
        }
        return null
    }

    private fun isPointNearPolyline(
        px: Float,
        py: Float,
        points: List<NormPoint>,
        baseW: Float,
        baseH: Float,
        threshold: Float
    ): Boolean {
        if (points.isEmpty()) return false
        val tSq = threshold * threshold
        if (points.size == 1) {
            val dx = px - points[0].x * baseW
            val dy = py - points[0].y * baseH
            return dx * dx + dy * dy <= tSq
        }
        for (i in 0 until points.size - 1) {
            val ax = points[i].x * baseW
            val ay = points[i].y * baseH
            val bx = points[i + 1].x * baseW
            val by = points[i + 1].y * baseH
            if (distToSegmentSq(px, py, ax, ay, bx, by) <= tSq) return true
        }
        return false
    }

    private fun distToSegmentSq(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val abx = bx - ax
        val aby = by - ay
        val lenSq = abx * abx + aby * aby
        if (lenSq < 1e-4f) {
            val dx = px - ax
            val dy = py - ay
            return dx * dx + dy * dy
        }
        val t = min(1f, max(0f, ((px - ax) * abx + (py - ay) * aby) / lenSq))
        val cx = ax + t * abx
        val cy = ay + t * aby
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy
    }
}
