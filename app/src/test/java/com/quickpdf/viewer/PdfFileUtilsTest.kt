package com.quickpdf.viewer

import com.quickpdf.viewer.pdf.PdfFileUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfFileUtilsTest {

    @Test
    fun suggestedEditedNameFormatsCleanly() {
        assertEquals("invoice_edited.pdf", PdfFileUtils.suggestedEditedName("invoice.pdf"))
        assertEquals("INVOICE_edited.pdf", PdfFileUtils.suggestedEditedName("INVOICE.PDF"))
        assertEquals("invoice_edited.pdf", PdfFileUtils.suggestedEditedName("invoice_edited.pdf"))
        assertEquals("notes_edited.pdf", PdfFileUtils.suggestedEditedName("notes"))
        assertEquals("Document_edited.pdf", PdfFileUtils.suggestedEditedName("   "))
    }

    @Test
    fun formatFileSizeHandlesUnits() {
        assertEquals("", PdfFileUtils.formatFileSize(-1))
        assertEquals("512 B", PdfFileUtils.formatFileSize(512))
        assertEquals("1.5 KB", PdfFileUtils.formatFileSize(1536))
        assertEquals("2.0 MB", PdfFileUtils.formatFileSize(2 * 1024 * 1024))
    }
}
