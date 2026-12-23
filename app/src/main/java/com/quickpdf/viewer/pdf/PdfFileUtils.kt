package com.quickpdf.viewer.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PdfMeta(val name: String, val sizeBytes: Long)

object PdfFileUtils {

    fun queryMeta(context: Context, uri: Uri): PdfMeta {
        var name: String? = null
        var size = -1L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }

        if (name.isNullOrBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/') ?: "Document.pdf"
        }
        return PdfMeta(name!!, size)
    }

    fun suggestedEditedName(originalName: String): String {
        val clean = originalName.trim().ifEmpty { "Document.pdf" }
        return if (clean.lowercase(Locale.ROOT).endsWith(".pdf")) {
            val base = clean.dropLast(4)
            if (base.endsWith("_edited")) "$base.pdf" else "${base}_edited.pdf"
        } else {
            "${clean}_edited.pdf"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 0) return ""
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun formatDate(ms: Long): String {
        if (ms <= 0L) return ""
        return SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ms))
    }

    fun cleanupOldCache(context: Context, activeWorkFile: File? = null) {
        val now = System.currentTimeMillis()
        val shareCutoff = now - 60 * 60 * 1000L // 1 hour for exported share files
        val workCutoff = now - 15 * 60 * 1000L  // 15 min for orphaned work copies

        File(context.cacheDir, "share").listFiles()?.forEach { file ->
            if (file.lastModified() < shareCutoff) file.delete()
        }
        File(context.cacheDir, "work").listFiles()?.forEach { file ->
            if (file != activeWorkFile && file.lastModified() < workCutoff) file.delete()
        }
    }
}
