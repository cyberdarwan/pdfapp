package com.quickpdf.viewer

import com.quickpdf.viewer.pdf.PdfUriValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfUriValidatorTest {

    private val pkg = "io.github.cyberdarwan.quickpdf"

    @Test
    fun allowsExternalContentUrisOnly() {
        assertTrue(PdfUriValidator.isAllowedExternalUri("content", "com.android.externalstorage.documents", pkg))
        assertTrue(PdfUriValidator.isAllowedExternalUri("content", "com.whatsapp.provider.media", pkg))
        assertTrue(PdfUriValidator.isAllowedExternalUri("CONTENT", "com.google.android.apps.docs.storage", pkg))
    }

    @Test
    fun rejectsFileSelfProviderAndOtherSchemes() {
        assertFalse(PdfUriValidator.isAllowedExternalUri("file", "", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("file", null, pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("http", "example.com", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("https", "example.com", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("javascript", "alert(1)", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri(null, "com.example", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("content", null, pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("content", "", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("content", "$pkg.fileprovider", pkg))
        assertFalse(PdfUriValidator.isAllowedExternalUri("content", "COM.QUICKPDF.VIEWER.FILEPROVIDER", pkg))
    }

    @Test
    fun validatesPdfMagicHeader() {
        assertTrue(PdfUriValidator.hasPdfMagicHeader("%PDF-1.7\n".toByteArray()))
        assertTrue(PdfUriValidator.hasPdfMagicHeader("\uFEFF%PDF-2.0".toByteArray()))
        assertTrue(PdfUriValidator.hasPdfMagicHeader("   junk %PDF-1.4 body".toByteArray()))
        assertFalse(PdfUriValidator.hasPdfMagicHeader("PK\u0003\u0004zipfile".toByteArray()))
        assertFalse(PdfUriValidator.hasPdfMagicHeader("%PDF".toByteArray()))
        assertFalse(PdfUriValidator.hasPdfMagicHeader(ByteArray(0)))
        val late = ByteArray(1100) { 'A'.code.toByte() }
        "%PDF-1.7".toByteArray().copyInto(late, destinationOffset = 1050)
        assertFalse(PdfUriValidator.hasPdfMagicHeader(late))
    }

    @Test
    fun sanitizesShareFilenamesSafely() {
        assertEquals("invoice.pdf", PdfUriValidator.sanitizeShareFilename("invoice.pdf"))
        assertEquals("invoice.pdf", PdfUriValidator.sanitizeShareFilename("invoice"))
        assertEquals("evil.pdf", PdfUriValidator.sanitizeShareFilename("../../shared_prefs/evil.pdf").substringAfterLast("_"))
        assertFalse(PdfUriValidator.sanitizeShareFilename("../../evil.pdf").contains("/"))
        assertFalse(PdfUriValidator.sanitizeShareFilename("...hidden.pdf").startsWith("."))
        assertEquals("Document.pdf", PdfUriValidator.sanitizeShareFilename("..."))
        assertEquals("Document.pdf", PdfUriValidator.sanitizeShareFilename("///"))
        assertEquals("Document.pdf", PdfUriValidator.sanitizeShareFilename(null))
        val huge = "a".repeat(300) + ".pdf"
        val sanitized = PdfUriValidator.sanitizeShareFilename(huge)
        assertTrue(sanitized.length <= 80)
        assertTrue(sanitized.endsWith(".pdf"))
    }
}
