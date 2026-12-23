package com.quickpdf.viewer.model

import java.util.UUID

enum class EditorTool {
    VIEW,
    PEN,
    HIGHLIGHT,
    TEXT,
    SIGN,
    ERASE
}

enum class ReadingMode {
    NORMAL,
    DARK,
    SEPIA;

    fun next(): ReadingMode = when (this) {
        NORMAL -> DARK
        DARK -> SEPIA
        SEPIA -> NORMAL
    }
}

/**
 * Normalized point in [0..1] x [0..1] relative to the page's original rendered orientation
 * (top-left origin, Y increasing downward), prior to any user-applied extra rotation.
 */
data class NormPoint(val x: Float, val y: Float)

sealed interface PdfAnnotation {
    val id: String

    data class Stroke(
        override val id: String = UUID.randomUUID().toString(),
        val points: List<NormPoint>,
        val color: Int,
        /** Stroke width divided by the page's original rendered width. */
        val widthRatio: Float,
        val isHighlight: Boolean
    ) : PdfAnnotation

    data class Text(
        override val id: String = UUID.randomUUID().toString(),
        /** Normalized top-left anchor in base page space. */
        val x: Float,
        val y: Float,
        val text: String,
        val color: Int,
        /** Font size divided by the page's original rendered height. */
        val fontSizeRatio: Float,
        /** Page's extraRotationDeg (CW) when this text was created, so it stays upright. */
        val rotationDeg: Int = 0
    ) : PdfAnnotation

    data class Signature(
        override val id: String = UUID.randomUUID().toString(),
        /** Normalized bounding box in base page space. */
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        /** Vector strokes normalized inside [0..1] x [0..1] of this signature's bounding box. */
        val strokes: List<List<NormPoint>>,
        val color: Int
    ) : PdfAnnotation
}

data class PageSize(val width: Int, val height: Int)

data class PageEntry(
    val id: Long,
    val originalIndex: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    /** Additional clockwise rotation applied by the user: 0, 90, 180, or 270. */
    val extraRotationDeg: Int = 0,
    val annotations: List<PdfAnnotation> = emptyList()
) {
    fun displayWidthRatio(): Float {
        val w = originalWidth.coerceAtLeast(1).toFloat()
        val h = originalHeight.coerceAtLeast(1).toFloat()
        return if (extraRotationDeg % 180 == 90) h / w else w / h
    }

    fun isQuarterTurn(): Boolean = ((extraRotationDeg % 360) + 360) % 360 in setOf(90, 270)
}

data class RecentPdf(
    val uriString: String,
    val name: String,
    val sizeBytes: Long,
    val pageCount: Int,
    val lastOpenedMs: Long,
    val lastPage: Int = 0
)
