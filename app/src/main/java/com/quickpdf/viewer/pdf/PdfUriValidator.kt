package com.quickpdf.viewer.pdf

import java.util.Locale

/**
 * Pure validation & sanitization helpers for incoming URIs and exported filenames.
 * Kept free of Android framework types so unit tests exercise the real logic.
 */
object PdfUriValidator {

    private const val MAX_SHARE_FILENAME_LEN = 80
    private val UNSAFE_CHARS = Regex("[^a-zA-Z0-9._-]")

    fun isAllowedExternalUri(scheme: String?, authority: String?, packageName: String): Boolean {
        if (!scheme.equals("content", ignoreCase = true)) return false
        if (authority.isNullOrBlank()) return false
        if (authority.equals("$packageName.fileprovider", ignoreCase = true)) return false
        return true
    }

    fun hasPdfMagicHeader(headerBytes: ByteArray, length: Int = headerBytes.size): Boolean {
        val limit = minOf(length, headerBytes.size, 1024)
        if (limit < 5) return false
        for (i in 0..limit - 5) {
            if (headerBytes[i] == '%'.code.toByte() &&
                headerBytes[i + 1] == 'P'.code.toByte() &&
                headerBytes[i + 2] == 'D'.code.toByte() &&
                headerBytes[i + 3] == 'F'.code.toByte() &&
                headerBytes[i + 4] == '-'.code.toByte()
            ) {
                return true
            }
        }
        return false
    }

    fun sanitizeShareFilename(rawName: String?): String {
        val replaced = rawName.orEmpty()
            .replace(UNSAFE_CHARS, "_")
            .trimStart('.', '_')
        val withoutExt = if (replaced.lowercase(Locale.ROOT).endsWith(".pdf")) {
            replaced.dropLast(4).trimEnd('.', '_')
        } else {
            replaced.trimEnd('.', '_')
        }
        val base = withoutExt
            .ifBlank { "Document" }
            .take(MAX_SHARE_FILENAME_LEN - 4)
        return "$base.pdf"
    }
}
