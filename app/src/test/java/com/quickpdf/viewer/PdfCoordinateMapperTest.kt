package com.quickpdf.viewer

import com.quickpdf.viewer.pdf.PdfCoordinateMapper
import com.quickpdf.viewer.pdf.PdfRect
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfCoordinateMapperTest {

    private val eps = 1e-4f

    @Test
    fun viewAndBaseRoundTripAllRotations() {
        val points = listOf(0.2f to 0.3f, 0f to 0f, 1f to 0f, 0f to 1f, 0.83f to 0.17f)
        for (rot in listOf(0, 90, 180, 270, 360, -90)) {
            for ((vx, vy) in points) {
                val base = PdfCoordinateMapper.viewToBase(vx, vy, rot)
                val back = PdfCoordinateMapper.baseToView(base.x, base.y, rot)
                assertEquals("rot=$rot x", vx, back.x, eps)
                assertEquals("rot=$rot y", vy, back.y, eps)
            }
        }
    }

    @Test
    fun viewToBaseRotation90Corners() {
        // Rotating a portrait page 90° CW puts original bottom-left (0,1) at viewer top-left (0,0)
        val tl = PdfCoordinateMapper.viewToBase(0f, 0f, 90)
        assertEquals(0f, tl.x, eps)
        assertEquals(1f, tl.y, eps)

        val tr = PdfCoordinateMapper.viewToBase(1f, 0f, 90)
        assertEquals(0f, tr.x, eps)
        assertEquals(0f, tr.y, eps)
    }

    @Test
    fun baseToPdfWithCropBoxOffsetAndRotations() {
        val crop = PdfRect(lowerLeftX = 10f, lowerLeftY = 20f, width = 600f, height = 800f)

        // /Rotate 0: top-left (0,0) -> PDF (10, 820), bottom-right (1,1) -> (610, 20)
        val r0tl = PdfCoordinateMapper.baseToPdf(0f, 0f, crop, 0)
        assertEquals(10f, r0tl.x, eps)
        assertEquals(820f, r0tl.y, eps)
        val r0br = PdfCoordinateMapper.baseToPdf(1f, 1f, crop, 0)
        assertEquals(610f, r0br.x, eps)
        assertEquals(20f, r0br.y, eps)

        // /Rotate 90: viewer top-left (0,0) -> PDF bottom-left (10, 20)
        val r90tl = PdfCoordinateMapper.baseToPdf(0f, 0f, crop, 90)
        assertEquals(10f, r90tl.x, eps)
        assertEquals(20f, r90tl.y, eps)
        // viewer top-right (1,0) -> PDF top-left (10, 820)
        val r90tr = PdfCoordinateMapper.baseToPdf(1f, 0f, crop, 90)
        assertEquals(10f, r90tr.x, eps)
        assertEquals(820f, r90tr.y, eps)

        // /Rotate 180: viewer top-left (0,0) -> PDF bottom-right (610, 20)
        val r180tl = PdfCoordinateMapper.baseToPdf(0f, 0f, crop, 180)
        assertEquals(610f, r180tl.x, eps)
        assertEquals(20f, r180tl.y, eps)

        // /Rotate 270: viewer top-left (0,0) -> PDF top-right (610, 820)
        val r270tl = PdfCoordinateMapper.baseToPdf(0f, 0f, crop, 270)
        assertEquals(610f, r270tl.x, eps)
        assertEquals(820f, r270tl.y, eps)
    }

    @Test
    fun renderedDimensionsSwapOnQuarterTurns() {
        val crop = PdfRect(0f, 0f, 612f, 792f)
        assertEquals(612f to 792f, PdfCoordinateMapper.renderedDimensionsPt(crop, 0))
        assertEquals(792f to 612f, PdfCoordinateMapper.renderedDimensionsPt(crop, 90))
        assertEquals(612f to 792f, PdfCoordinateMapper.renderedDimensionsPt(crop, 180))
        assertEquals(792f to 612f, PdfCoordinateMapper.renderedDimensionsPt(crop, 270))
    }
}
