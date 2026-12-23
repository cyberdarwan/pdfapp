package com.quickpdf.viewer

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Verifies that core PdfBox-Android save/load/stroke/blend/reorder/delete/rotation operations
 * run without org.bouncycastle on the classpath.
 */
class PdfBoxNoBouncyCastleTest {

    @Test
    fun pdfBoxBouncyCastleArtifactsAreAbsent() {
        val cp = System.getProperty("java.class.path").orEmpty()
        assertTrue("bcprov-jdk15to18 must be excluded from pdfbox-android", !cp.contains("bcprov-jdk15to18"))
        assertTrue("bcpkix must be excluded from pdfbox-android", !cp.contains("bcpkix-"))
        assertTrue("bcutil must be excluded from pdfbox-android", !cp.contains("bcutil-"))
    }

    @Test
    fun createAnnotateReorderRotateAndReloadWithoutBouncyCastle() {
        val tmpDir = Files.createTempDirectory("quickpdf_test").toFile()
        val src = File(tmpDir, "src.pdf")
        val out = File(tmpDir, "out.pdf")
        try {
            // Create 3-page PDF
            PDDocument().use { doc ->
                repeat(3) { doc.addPage(PDPage(PDRectangle.A4)) }
                doc.save(src)
            }

            // Reload with MemoryUsageSetting, append pen + highlight strokes, rotate, reorder, delete page 1
            val mem = MemoryUsageSetting.setupMixed(2L * 1024L * 1024L).setTempDir(tmpDir)
            PDDocument.load(src, mem).use { doc ->
                assertEquals(3, doc.numberOfPages)
                val orig = (0 until doc.numberOfPages).map { doc.getPage(it) }
                orig.forEach { doc.pages.remove(it) }

                val kept = listOf(orig[2], orig[0])
                PDPageContentStream(doc, kept[0], PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    val gs = PDExtendedGraphicsState().apply {
                        strokingAlphaConstant = 0.42f
                        blendMode = BlendMode.MULTIPLY
                    }
                    cs.setGraphicsStateParameters(gs)
                    cs.setStrokingColor(1f, 0.9f, 0f)
                    cs.setLineWidth(12f)
                    cs.moveTo(50f, 500f)
                    cs.lineTo(250f, 500f)
                    cs.stroke()
                }
                kept[1].rotation = 90
                kept.forEach { doc.addPage(it) }
                doc.save(out)
            }

            assertTrue(out.exists() && out.length() > 100)
            PDDocument.load(out).use { reloaded ->
                assertEquals(2, reloaded.numberOfPages)
                assertEquals(0, reloaded.getPage(0).rotation)
                assertEquals(90, reloaded.getPage(1).rotation)
            }
        } finally {
            src.delete()
            out.delete()
            tmpDir.delete()
        }
    }
}
