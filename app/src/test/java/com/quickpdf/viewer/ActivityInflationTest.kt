package com.quickpdf.viewer

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupMenu
import com.quickpdf.viewer.model.NormPoint
import com.quickpdf.viewer.model.PdfAnnotation
import com.quickpdf.viewer.model.ReadingMode
import com.quickpdf.viewer.pdf.InternalLaunchRegistry
import com.quickpdf.viewer.ui.PdfPageView
import com.quickpdf.viewer.ui.SignaturePadView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityInflationTest {

    private val allLayouts = listOf(
        R.layout.activity_main,
        R.layout.activity_viewer,
        R.layout.item_pdf_page,
        R.layout.item_recent_pdf,
        R.layout.item_page_thumb,
        R.layout.dialog_signature,
        R.layout.dialog_text_annotation,
        R.layout.sheet_organize_pages
    )

    @Test
    fun mainActivityLaunchesCleanly() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(controller.get().findViewById(R.id.btnOpenPdf))
    }

    @Test
    fun viewerActivityInflatesWithContentUri() {
        val uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Asample.pdf")
        val token = InternalLaunchRegistry.issue(uri.toString(), startPage = 0, fromRecents = false)
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(ViewerActivity.EXTRA_LAUNCH_TOKEN, token)
        }
        val controller = Robolectric.buildActivity(ViewerActivity::class.java, intent).create()
        val activity = controller.get()
        assertNotNull(activity.findViewById(R.id.zoomContainer))
        assertNotNull(activity.findViewById(R.id.rvPages))
        assertFalse(activity.isFinishing)
    }

    @Test
    fun viewerActivityRejectsFileAndSelfProviderUris() {
        val fileIntent = Intent(Intent.ACTION_VIEW, Uri.parse("file:///data/data/io.github.cyberdarwan.quickpdf/shared_prefs/a.xml"))
        val fileActivity = Robolectric.buildActivity(ViewerActivity::class.java, fileIntent).create().get()
        assertTrue(fileActivity.isFinishing)

        val selfIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("content://${fileActivity.packageName}.fileprovider/shared_pdfs/x.pdf")
        )
        val selfActivity = Robolectric.buildActivity(ViewerActivity::class.java, selfIntent).create().get()
        assertTrue(selfActivity.isFinishing)
    }

    @Test
    fun allLayoutsAndMenuInflateInLightMode() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val inflater = LayoutInflater.from(activity)
        val parent = FrameLayout(activity)
        for (resId in allLayouts) {
            assertNotNull("Failed inflating $resId", inflater.inflate(resId, parent, false))
        }
        val popup = PopupMenu(activity, parent)
        popup.menuInflater.inflate(R.menu.menu_viewer, popup.menu)
        assertTrue(popup.menu.size() >= 4)
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun allLayoutsInflateInDarkMode() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val inflater = LayoutInflater.from(activity)
        val parent = FrameLayout(activity)
        for (resId in allLayouts) {
            assertNotNull("Failed inflating $resId in night mode", inflater.inflate(resId, parent, false))
        }
    }

    @Test
    fun customViewsDrawWithoutCrashingAcrossModesAndRotations() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val pageView = PdfPageView(activity)
        pageView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(560, View.MeasureSpec.EXACTLY)
        )
        pageView.layout(0, 0, 400, 560)

        val annotations = listOf(
            PdfAnnotation.Stroke(
                points = listOf(NormPoint(0.1f, 0.1f), NormPoint(0.5f, 0.5f), NormPoint(0.8f, 0.2f)),
                color = Color.BLACK,
                widthRatio = 0.005f,
                isHighlight = false
            ),
            PdfAnnotation.Stroke(
                points = listOf(NormPoint(0.2f, 0.3f), NormPoint(0.7f, 0.3f)),
                color = Color.YELLOW,
                widthRatio = 0.03f,
                isHighlight = true
            ),
            PdfAnnotation.Text(
                x = 0.2f,
                y = 0.4f,
                text = "Hello\nWorld",
                color = Color.BLACK,
                fontSizeRatio = 0.025f,
                rotationDeg = 90
            ),
            PdfAnnotation.Signature(
                x = 0.3f,
                y = 0.7f,
                width = 0.3f,
                height = 0.1f,
                strokes = listOf(listOf(NormPoint(0f, 0.5f), NormPoint(1f, 0.5f))),
                color = Color.BLUE
            )
        )

        val bmp = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        for (mode in ReadingMode.entries) {
            for (rot in listOf(0, 90, 180, 270)) {
                pageView.bind(1L, 1, rot, annotations, mode, null)
                pageView.draw(canvas)
            }
        }
        bmp.recycle()

        val sigPad = SignaturePadView(activity)
        sigPad.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY)
        )
        sigPad.layout(0, 0, 300, 150)
        val sigBmp = Bitmap.createBitmap(300, 150, Bitmap.Config.ARGB_8888)
        sigPad.draw(Canvas(sigBmp))
        sigBmp.recycle()
    }

    @Test
    fun viewerActivityBlocksScreenshotsByDefault() {
        val uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3Asample.pdf")
        val token = InternalLaunchRegistry.issue(uri.toString(), startPage = 0, fromRecents = false)
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(ViewerActivity.EXTRA_LAUNCH_TOKEN, token)
        }
        val activity = Robolectric.buildActivity(ViewerActivity::class.java, intent).create().get()
        assertTrue((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
    }
}
