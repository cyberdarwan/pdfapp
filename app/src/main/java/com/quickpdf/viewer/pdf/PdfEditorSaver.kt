package com.quickpdf.viewer.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import com.quickpdf.viewer.model.NormPoint
import com.quickpdf.viewer.model.PageEntry
import com.quickpdf.viewer.model.PdfAnnotation
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Losslessly applies annotations (pen, highlighter, text, vector signature) and page operations
 * (rotate, reorder, delete) to an existing PDF using PdfBox-Android, preserving original vector
 * content and selectable text.
 */
object PdfEditorSaver {

    private const val MAX_RAM_BYTES = 8L * 1024L * 1024L
    private const val MAX_TEXT_BITMAP_DIM = 2048

    @Volatile
    private var pdfBoxInitialized = false

    fun ensureInitialized(context: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    @Throws(IOException::class)
    suspend fun saveToUri(
        context: Context,
        sourceFile: File,
        pages: List<PageEntry>,
        destinationUri: Uri
    ) = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "share").apply { mkdirs() }
        val tempOut = File(outDir, "export_${UUID.randomUUID()}.pdf")
        try {
            saveToFile(context, sourceFile, pages, tempOut)
            val stream = context.contentResolver.openOutputStream(destinationUri, "w")
                ?: throw IOException("Cannot write to destination URI")
            stream.use { dst ->
                tempOut.inputStream().use { src ->
                    src.copyTo(dst, bufferSize = 32 * 1024)
                }
                dst.flush()
            }
        } finally {
            tempOut.delete()
        }
    }

    @Throws(IOException::class)
    suspend fun saveToFile(
        context: Context,
        sourceFile: File,
        pages: List<PageEntry>,
        destinationFile: File
    ) = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        if (pages.isEmpty()) throw IOException("Cannot save a PDF with zero pages")

        val mem = MemoryUsageSetting.setupMixed(MAX_RAM_BYTES).setTempDir(context.cacheDir)
        try {
            PDDocument.load(sourceFile, mem).use { doc ->
                val originalPages = (0 until doc.numberOfPages).map { doc.getPage(it) }

                val pageTree = doc.pages
                for (p in originalPages) {
                    pageTree.remove(p)
                }

                for (entry in pages) {
                    val pdPage = originalPages.getOrNull(entry.originalIndex) ?: continue
                    val origRot = PdfCoordinateMapper.normalizeRotation(pdPage.rotation)

                    if (entry.annotations.isNotEmpty()) {
                        writeAnnotations(doc, pdPage, entry.annotations, origRot)
                    }

                    val extra = PdfCoordinateMapper.normalizeRotation(entry.extraRotationDeg)
                    if (extra != 0) {
                        pdPage.rotation = (origRot + extra) % 360
                    }
                    doc.addPage(pdPage)
                }

                destinationFile.parentFile?.mkdirs()
                doc.save(destinationFile)
            }
        } catch (e: LinkageError) {
            // Raised only if an unsupported PKCS#7 public-key-encrypted PDF touches excluded BouncyCastle classes.
            throw IOException("Unsupported encrypted PDF format", e)
        }
    }

    private fun writeAnnotations(
        doc: PDDocument,
        page: PDPage,
        annotations: List<PdfAnnotation>,
        origRotationDeg: Int
    ) {
        val rawBox = page.cropBox ?: page.mediaBox
        val cropBox = PdfRect(rawBox.lowerLeftX, rawBox.lowerLeftY, rawBox.width, rawBox.height)
        val (renderedW, renderedH) = PdfCoordinateMapper.renderedDimensionsPt(cropBox, origRotationDeg)

        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            val highlights = annotations.filterIsInstance<PdfAnnotation.Stroke>().filter { it.isHighlight }
            if (highlights.isNotEmpty()) {
                cs.saveGraphicsState()
                val gs = PDExtendedGraphicsState().apply {
                    strokingAlphaConstant = 0.42f
                    nonStrokingAlphaConstant = 0.42f
                    try {
                        blendMode = BlendMode.MULTIPLY
                    } catch (_: Exception) {
                    }
                }
                cs.setGraphicsStateParameters(gs)
                for (hl in highlights) {
                    writeStroke(
                        cs,
                        hl.points,
                        hl.color,
                        (hl.widthRatio * renderedW).coerceAtLeast(2f),
                        true,
                        cropBox,
                        origRotationDeg
                    )
                }
                cs.restoreGraphicsState()
            }

            for (ann in annotations) {
                when (ann) {
                    is PdfAnnotation.Stroke -> if (!ann.isHighlight) {
                        cs.saveGraphicsState()
                        writeStroke(
                            cs,
                            ann.points,
                            ann.color,
                            (ann.widthRatio * renderedW).coerceAtLeast(0.75f),
                            false,
                            cropBox,
                            origRotationDeg
                        )
                        cs.restoreGraphicsState()
                    }
                    is PdfAnnotation.Signature -> {
                        cs.saveGraphicsState()
                        val sigWidthPt = ann.width * renderedW
                        val lw = (sigWidthPt * 0.018f).coerceIn(0.8f, 4f)
                        for (stroke in ann.strokes) {
                            val mapped = stroke.map { p ->
                                NormPoint(ann.x + p.x * ann.width, ann.y + p.y * ann.height)
                            }
                            writeStroke(cs, mapped, ann.color, lw, false, cropBox, origRotationDeg)
                        }
                        cs.restoreGraphicsState()
                    }
                    is PdfAnnotation.Text -> {
                        cs.saveGraphicsState()
                        writeText(doc, cs, ann, cropBox, renderedH, origRotationDeg)
                        cs.restoreGraphicsState()
                    }
                }
            }
        }
    }

    private fun writeStroke(
        cs: PDPageContentStream,
        points: List<NormPoint>,
        color: Int,
        lineWidthPt: Float,
        isHighlight: Boolean,
        cropBox: PdfRect,
        origRotationDeg: Int
    ) {
        if (points.isEmpty()) return
        cs.setStrokingColor(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
        cs.setLineWidth(lineWidthPt)
        cs.setLineCapStyle(if (isHighlight) 2 else 1)
        cs.setLineJoinStyle(1)

        val first = PdfCoordinateMapper.baseToPdf(points[0].x, points[0].y, cropBox, origRotationDeg)
        if (points.size == 1) {
            cs.moveTo(first.x, first.y)
            cs.lineTo(first.x + 0.1f, first.y)
            cs.stroke()
            return
        }

        cs.moveTo(first.x, first.y)
        var p0x = first.x
        var p0y = first.y
        var ctrlX = first.x
        var ctrlY = first.y
        for (i in 1 until points.size) {
            val curr = PdfCoordinateMapper.baseToPdf(points[i].x, points[i].y, cropBox, origRotationDeg)
            val midX = (ctrlX + curr.x) * 0.5f
            val midY = (ctrlY + curr.y) * 0.5f
            val cp1x = p0x + (2f / 3f) * (ctrlX - p0x)
            val cp1y = p0y + (2f / 3f) * (ctrlY - p0y)
            val cp2x = midX + (2f / 3f) * (ctrlX - midX)
            val cp2y = midY + (2f / 3f) * (ctrlY - midY)
            cs.curveTo(cp1x, cp1y, cp2x, cp2y, midX, midY)
            p0x = midX
            p0y = midY
            ctrlX = curr.x
            ctrlY = curr.y
        }
        cs.lineTo(ctrlX, ctrlY)
        cs.stroke()
    }

    private fun writeText(
        doc: PDDocument,
        cs: PDPageContentStream,
        ann: PdfAnnotation.Text,
        cropBox: PdfRect,
        renderedH: Float,
        origRotationDeg: Int
    ) {
        val fontSizePt = (ann.fontSizeRatio * renderedH).coerceIn(6f, 144f)
        val lines = ann.text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val font = PDType1Font.HELVETICA
        val totalRot = PdfCoordinateMapper.normalizeRotation(origRotationDeg + ann.rotationDeg)
        val rad = Math.toRadians(totalRot.toDouble())
        val origin = PdfCoordinateMapper.baseToPdf(ann.x, ann.y, cropBox, origRotationDeg)

        val allWinAnsi = lines.all { line ->
            try {
                font.encode(line)
                true
            } catch (_: Exception) {
                false
            }
        }

        if (allWinAnsi) {
            cs.setNonStrokingColor(Color.red(ann.color) / 255f, Color.green(ann.color) / 255f, Color.blue(ann.color) / 255f)
            cs.setFont(font, fontSizePt)
            val lineStepPt = fontSizePt * 1.25f
            cs.beginText()
            for (i in lines.indices) {
                val yDownPt = fontSizePt * 0.88f + i * lineStepPt
                val matrix = Matrix.getRotateInstance(rad, origin.x, origin.y)
                matrix.concatenate(Matrix.getTranslateInstance(0f, -yDownPt))
                cs.setTextMatrix(matrix)
                cs.showText(lines[i])
            }
            cs.endText()
        } else {
            val baseScale = 3f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ann.color
                textSize = fontSizePt
                typeface = Typeface.SANS_SERIF
            }
            val rawLineH = paint.textSize * 1.25f
            val rawMaxW = lines.maxOfOrNull { paint.measureText(it) } ?: paint.textSize
            val rawW = max(rawMaxW, 8f) + 4f
            val rawH = max(lines.size * rawLineH, fontSizePt) + 4f

            // Clamp rasterized Unicode fallback so pasted large text cannot trigger OOM.
            val maxAllowedScale = min(MAX_TEXT_BITMAP_DIM / rawW, MAX_TEXT_BITMAP_DIM / rawH)
            val scale = min(baseScale, maxAllowedScale).coerceAtLeast(0.5f)
            paint.textSize = fontSizePt * scale
            val lineH = paint.textSize * 1.25f

            val bmpW = ceil(rawW * scale).toInt().coerceIn(4, MAX_TEXT_BITMAP_DIM)
            val bmpH = ceil(rawH * scale).toInt().coerceIn(4, MAX_TEXT_BITMAP_DIM)
            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val img = try {
                val canvas = Canvas(bmp)
                for (i in lines.indices) {
                    canvas.drawText(lines[i], 2f * scale, -paint.ascent() + i * lineH + 2f, paint)
                }
                LosslessFactory.createFromImage(doc, bmp)
            } finally {
                bmp.recycle()
            }

            val widthPt = bmpW / scale
            val heightPt = bmpH / scale
            val matrix = Matrix.getRotateInstance(rad, origin.x, origin.y)
            matrix.concatenate(Matrix.getTranslateInstance(0f, -heightPt))
            matrix.concatenate(Matrix.getScaleInstance(widthPt, heightPt))
            cs.drawImage(img, matrix)
        }
    }
}
