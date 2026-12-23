package com.quickpdf.viewer.pdf

import com.quickpdf.viewer.model.NormPoint

data class PdfRect(
    val lowerLeftX: Float,
    val lowerLeftY: Float,
    val width: Float,
    val height: Float
)

data class PdfPoint(val x: Float, val y: Float)

/**
 * Pure coordinate conversion helpers between:
 *  - View space: normalized [0..1] top-left origin on the displayed page (including user rotation).
 *  - Base space: normalized [0..1] top-left origin on the page's original PdfRenderer output
 *    (which already incorporates the PDF's own /Rotate entry).
 *  - PDF space: unrotated PDF user-space points inside the page's cropBox (bottom-left origin).
 */
object PdfCoordinateMapper {

    fun normalizeRotation(deg: Int): Int = ((deg % 360) + 360) % 360

    fun viewToBase(vx: Float, vy: Float, extraRotationDeg: Int): NormPoint =
        when (normalizeRotation(extraRotationDeg)) {
            90 -> NormPoint(vy, 1f - vx)
            180 -> NormPoint(1f - vx, 1f - vy)
            270 -> NormPoint(1f - vy, vx)
            else -> NormPoint(vx, vy)
        }

    fun baseToView(bx: Float, by: Float, extraRotationDeg: Int): NormPoint =
        when (normalizeRotation(extraRotationDeg)) {
            90 -> NormPoint(1f - by, bx)
            180 -> NormPoint(1f - bx, 1f - by)
            270 -> NormPoint(by, 1f - bx)
            else -> NormPoint(bx, by)
        }

    fun baseToPdf(bx: Float, by: Float, cropBox: PdfRect, originalPdfRotationDeg: Int): PdfPoint {
        val (u, v) = when (normalizeRotation(originalPdfRotationDeg)) {
            90 -> by to bx
            180 -> (1f - bx) to by
            270 -> (1f - by) to (1f - bx)
            else -> bx to (1f - by)
        }
        return PdfPoint(
            x = cropBox.lowerLeftX + u * cropBox.width,
            y = cropBox.lowerLeftY + v * cropBox.height
        )
    }

    /** Returns the visible page width & height in PDF points for a given original /Rotate. */
    fun renderedDimensionsPt(cropBox: PdfRect, originalPdfRotationDeg: Int): Pair<Float, Float> =
        if (normalizeRotation(originalPdfRotationDeg) in setOf(90, 270)) {
            cropBox.height to cropBox.width
        } else {
            cropBox.width to cropBox.height
        }
}
