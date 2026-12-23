package com.quickpdf.viewer.ui

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Wraps the vertical PDF RecyclerView to provide smooth pinch-to-zoom, double-tap zoom,
 * horizontal panning, and overflow vertical scrolling across pages.
 *
 * When [isDrawingMode] is true, single-finger touches pass straight through to the active
 * page's [PdfPageView] for drawing/annotating, while two-finger gestures always pinch-zoom
 * and pan cleanly (canceling any in-progress single-finger stroke).
 */
class ZoomablePdfContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var isDrawingMode: Boolean = false
    var onSingleTap: (() -> Unit)? = null
    var onZoomSettled: ((Float) -> Unit)? = null

    var currentScale: Float = 1f
        private set

    private var tx: Float = 0f
    private var ty: Float = 0f

    private val minScale = 1f
    private val maxScale = 4f
    private val doubleTapScale = 2.25f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var isMultiPointerGesture = false
    private var isPanning = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var zoomAnimator: ValueAnimator? = null

    private val contentChild: View? get() = if (childCount > 0) getChildAt(0) else null
    private val recyclerView: RecyclerView? get() = contentChild as? RecyclerView

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                zoomAnimator?.cancel()
                lastFocusX = detector.focusX
                lastFocusY = detector.focusY
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val factor = detector.scaleFactor
                val targetScale = (currentScale * factor).coerceIn(minScale, maxScale)
                val ratio = targetScale / currentScale

                val fx = detector.focusX
                val fy = detector.focusY

                tx = fx - (fx - tx) * ratio + (fx - lastFocusX)
                val desiredTy = fy - (fy - ty) * ratio + (fy - lastFocusY)
                currentScale = targetScale
                applyVerticalDelta(desiredTy - ty)
                clampAndApply()

                lastFocusX = fx
                lastFocusY = fy
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                if (currentScale < 1.03f) {
                    resetZoom(animate = true)
                } else {
                    onZoomSettled?.invoke(currentScale)
                }
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!isDrawingMode) {
                    onSingleTap?.invoke()
                    return true
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isDrawingMode) return false
                val target = if (currentScale > 1.35f) 1f else doubleTapScale
                animateZoomTo(target, e.x, e.y)
                return true
            }
        }
    )

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (width == 0 || height == 0 || contentChild == null) {
            return super.dispatchTouchEvent(ev)
        }

        val action = ev.actionMasked

        if (action == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount >= 2) {
            if (!isMultiPointerGesture) {
                isMultiPointerGesture = true
                isPanning = false
                // Cancel any active single-finger touch (e.g. stroke in progress) in children
                val cancel = MotionEvent.obtain(ev).apply {
                    this.action = MotionEvent.ACTION_CANCEL
                }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            lastFocusX = focalX(ev)
            lastFocusY = focalY(ev)
        }

        scaleDetector.onTouchEvent(ev)
        if (!isDrawingMode && ev.pointerCount == 1 && !isMultiPointerGesture) {
            gestureDetector.onTouchEvent(ev)
        }

        if (isMultiPointerGesture) {
            if (action == MotionEvent.ACTION_MOVE && ev.pointerCount >= 2 && !scaleDetector.isInProgress) {
                val fx = focalX(ev)
                val fy = focalY(ev)
                panBy(fx - lastFocusX, fy - lastFocusY)
                lastFocusX = fx
                lastFocusY = fy
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                isMultiPointerGesture = false
            } else if (action == MotionEvent.ACTION_POINTER_UP && ev.pointerCount == 2) {
                // Keep ignoring remaining single finger until all fingers lift so we don't draw a dot
            }
            return true
        }

        // Single-finger panning while zoomed in during VIEW mode
        if (!isDrawingMode && currentScale > 1.01f) {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    zoomAnimator?.cancel()
                    downX = ev.x
                    downY = ev.y
                    lastTouchX = ev.x
                    lastTouchY = ev.y
                    isPanning = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - lastTouchX
                    val dy = ev.y - lastTouchY
                    if (!isPanning && hypot(ev.x - downX, ev.y - downY) > touchSlop) {
                        isPanning = true
                    }
                    if (isPanning) {
                        panBy(dx, dy)
                        lastTouchX = ev.x
                        lastTouchY = ev.y
                        return true
                    }
                    lastTouchX = ev.x
                    lastTouchY = ev.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isPanning = false
                }
            }
            return true
        }

        return super.dispatchTouchEvent(ev)
    }

    private fun panBy(dx: Float, dy: Float) {
        tx += dx
        applyVerticalDelta(dy)
        clampAndApply()
    }

    private fun applyVerticalDelta(dy: Float) {
        val rv = recyclerView
        val minTy = -(height * (currentScale - 1f))
        if (rv == null) {
            ty = (ty + dy).coerceIn(minTy, 0f)
            return
        }

        val proposedTy = ty + dy
        val clampedTy = proposedTy.coerceIn(minTy, 0f)
        val overflow = proposedTy - clampedTy
        ty = clampedTy

        if (abs(overflow) > 0.5f) {
            val scrollPx = (-overflow / currentScale).toInt()
            if (scrollPx != 0) {
                rv.scrollBy(0, scrollPx)
            }
        }
    }

    private fun clampAndApply() {
        val child = contentChild ?: return
        val minTx = -(width * (currentScale - 1f)).coerceAtLeast(0f)
        val minTy = -(height * (currentScale - 1f)).coerceAtLeast(0f)
        tx = tx.coerceIn(minTx, 0f)
        ty = ty.coerceIn(minTy, 0f)

        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = currentScale
        child.scaleY = currentScale
        child.translationX = tx
        child.translationY = ty
    }

    fun animateZoomTo(targetScale: Float, focusX: Float = width / 2f, focusY: Float = height / 2f) {
        zoomAnimator?.cancel()
        val startScale = currentScale
        val startTx = tx
        val startTy = ty
        val clampedTarget = targetScale.coerceIn(minScale, maxScale)
        val ratio = clampedTarget / startScale
        val endMinTx = -(width * (clampedTarget - 1f)).coerceAtLeast(0f)
        val endMinTy = -(height * (clampedTarget - 1f)).coerceAtLeast(0f)
        val endTx = if (clampedTarget <= 1.01f) 0f else (focusX - (focusX - startTx) * ratio).coerceIn(endMinTx, 0f)
        val endTy = if (clampedTarget <= 1.01f) 0f else (focusY - (focusY - startTy) * ratio).coerceIn(endMinTy, 0f)

        zoomAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                currentScale = startScale + (clampedTarget - startScale) * f
                tx = startTx + (endTx - startTx) * f
                ty = startTy + (endTy - startTy) * f
                clampAndApply()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    onZoomSettled?.invoke(currentScale)
                }
            })
            start()
        }
    }

    fun resetZoom(animate: Boolean = false) {
        if (animate) {
            animateZoomTo(1f)
        } else {
            zoomAnimator?.cancel()
            currentScale = 1f
            tx = 0f
            ty = 0f
            clampAndApply()
            onZoomSettled?.invoke(1f)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldw > 0 && w != oldw) {
            resetZoom(animate = false)
        }
    }

    private fun focalX(ev: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until ev.pointerCount) sum += ev.getX(i)
        return sum / ev.pointerCount.coerceAtLeast(1)
    }

    private fun focalY(ev: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until ev.pointerCount) sum += ev.getY(i)
        return sum / ev.pointerCount.coerceAtLeast(1)
    }
}
