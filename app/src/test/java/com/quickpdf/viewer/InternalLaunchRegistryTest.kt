package com.quickpdf.viewer

import com.quickpdf.viewer.pdf.InternalLaunchRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InternalLaunchRegistryTest {

    @Test
    fun tokenIsSingleUseAndBoundToUri() {
        val uri = "content://com.android.externalstorage.documents/document/primary:test.pdf"
        val token = InternalLaunchRegistry.issue(uri, startPage = 5, fromRecents = true)

        // Wrong URI must not consume a valid payload
        assertNull(InternalLaunchRegistry.consume(token, "content://other/file.pdf"))
        // Replay after failed mismatch must also fail (already removed)
        assertNull(InternalLaunchRegistry.consume(token, uri))

        val token2 = InternalLaunchRegistry.issue(uri, startPage = -3, fromRecents = false)
        val payload = InternalLaunchRegistry.consume(token2, uri)
        assertNotNull(payload)
        assertEquals(0, payload!!.startPage)
        assertEquals(false, payload.fromRecents)
        // Replay rejected
        assertNull(InternalLaunchRegistry.consume(token2, uri))
        assertNull(InternalLaunchRegistry.consume(null, uri))
        assertNull(InternalLaunchRegistry.consume("forged-token", uri))
    }
}
