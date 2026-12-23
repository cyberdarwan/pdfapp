package com.quickpdf.viewer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.quickpdf.viewer.model.NormPoint
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class SignaturePadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class ExportedSignature(
        val strokes: List<List<NormPoint>>,
        /** Width / height ratio of the signature bounding box. */
        val aspectRatio: Float
    )

    private val strokes = ArrayList<ArrayList<NormPoint>>()
    private var currentStroke: ArrayList<NormPoint>? = null
    private val path = Path()
    private val density = resources.displayMetrics.density

    var inkColor: Int = Color.parseColor("#111111")
        set(value) {
            field = value
            paint.color = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = inkColor
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E4E4E7")
        strokeWidth = 1f * density
    }

    fun isEmpty(): Boolean = strokes.isEmpty()

    fun clear() {
        strokes.clear()
        currentStroke = null
        invalidate()
    }

    fun exportNormalized(): ExportedSignature? {
        if (strokes.isEmpty()) return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        for (s in strokes) {
            for (p in s) {
                minX = min(minX, p.x)
                minY = min(minY, p.y)
                maxX = max(maxX, p.x)
                maxY = max(maxY, p.y)
            }
        }
        val boxW = max(maxX - minX, 24f * density)
        val boxH = max(maxY - minY, 16f * density)
        val padX = boxW * 0.05f
        val padY = boxH * 0.08f
        val totalW = boxW + padX * 2f
        val totalH = boxH + padY * 2f
        val originX = minX - padX
        val originY = minY - padY

        val normalized = strokes.map { s ->
            s.map { p ->
                NormPoint(
                    ((p.x - originX) / totalW).coerceIn(0f, 1f),
                    ((p.y - originY) / totalH).coerceIn(0f, 1f)
                )
            }
        }
        return ExportedSignature(normalized, (totalW / totalH).coerceIn(0.6f, 6f))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val guideY = height * 0.72f
        canvas.drawLine(24f * density, guideY, width - 24f * density, guideY, guidePaint)

        for (s in strokes) {
            if (s.isEmpty()) continue
            if (s.size == 1) {
                canvas.drawPoint(s[0].x, s[0].y, paint)
                continue
            }
            path.reset()
            var px = s[0].x
            var py = s[0].y
            path.moveTo(px, py)
            for (i in 1 until s.size) {
                val cx = s[i].x
                val cy = s[i].y
                path.quadTo(px, py, (px + cx) * 0.5f, (py + cy) * 0.5f)
                px = cx
                py = cy
            }
            path.lineTo(px, py)
            canvas.drawPath(path, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x.coerceIn(0f, width.toFloat())
        val y = event.y.coerceIn(0f, height.toFloat())
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val s = ArrayList<NormPoint>().apply { add(NormPoint(x, y)) }
                strokes.add(s)
                currentStroke = s
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val s = currentStroke ?: return false
                val last = s.last()
                if (hypot(x - last.x, y - last.y) >= 2f) {
                    s.add(NormPoint(x, y))
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                currentStroke = null
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                currentStroke = null
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean = super.performClick()
}
