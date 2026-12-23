package com.quickpdf.viewer.pdf

import android.content.Context
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

sealed class SearchResult {
    data class Success(val originalPages: List<Int>) : SearchResult()
    data object Error : SearchResult()
}

/**
 * Lightweight background text search across pages using PdfBox-Android.
 * Uses bounded mixed memory/temp-file storage and preserves coroutine cancellation.
 */
object PdfTextSearcher {

    private const val MAX_RAM_BYTES = 8L * 1024L * 1024L

    suspend fun searchOriginalPages(
        context: Context,
        sourceFile: File,
        query: String
    ): SearchResult = withContext(Dispatchers.IO) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return@withContext SearchResult.Success(emptyList())
        PdfEditorSaver.ensureInitialized(context)

        val mem = MemoryUsageSetting.setupMixed(MAX_RAM_BYTES).setTempDir(context.cacheDir)
        val matches = ArrayList<Int>()
        try {
            PDDocument.load(sourceFile, mem).use { doc ->
                val stripper = PDFTextStripper()
                for (i in 1..doc.numberOfPages) {
                    ensureActive()
                    stripper.startPage = i
                    stripper.endPage = i
                    val text = stripper.getText(doc) ?: continue
                    if (text.lowercase().contains(needle)) {
                        matches.add(i - 1)
                    }
                }
            }
            SearchResult.Success(matches)
        } catch (e: CancellationException) {
            throw e
        } catch (_: LinkageError) {
            SearchResult.Error
        } catch (_: Exception) {
            SearchResult.Error
        }
    }
}
