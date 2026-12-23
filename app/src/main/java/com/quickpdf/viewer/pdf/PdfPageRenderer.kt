package com.quickpdf.viewer.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.quickpdf.viewer.model.PageSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

sealed class PdfOpenException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class PermissionDenied(cause: Throwable? = null) : PdfOpenException("Permission denied", cause)
    class PasswordProtected(cause: Throwable? = null) : PdfOpenException("Password protected", cause)
    class TooLarge : PdfOpenException("PDF exceeds maximum allowed size")
    class InvalidPdf(cause: Throwable? = null) : PdfOpenException("Invalid PDF", cause)
    class EmptyPdf : PdfOpenException("Empty PDF")
    class IoError(cause: Throwable? = null) : PdfOpenException("IO error", cause)
}

/**
 * Thread-safe, memory-bounded wrapper around Android's built-in PdfRenderer.
 * Copies the source URI into a local scratch file using a bounded, cancellable stream copy
 * with PDF magic-header validation and guaranteed cleanup on failure.
 */
class PdfPageRenderer(private val context: Context) {

    private val mutex = Mutex()
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    @Volatile
    var workingFile: File? = null
        private set

    var pageSizes: List<PageSize> = emptyList()
        private set

    private val bitmapCache: LruCache<String, Bitmap> = run {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheKb = (maxKb / 6).coerceIn(8 * 1024, 48 * 1024)
        object : LruCache<String, Bitmap>(cacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    @Throws(PdfOpenException::class)
    suspend fun open(uri: Uri): List<PageSize> = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeLocked()

            val input = try {
                context.contentResolver.openInputStream(uri)
                    ?: throw PdfOpenException.IoError(IOException("Null input stream"))
            } catch (e: SecurityException) {
                throw PdfOpenException.PermissionDenied(e)
            } catch (e: PdfOpenException) {
                throw e
            } catch (e: Exception) {
                throw PdfOpenException.IoError(e)
            }

            val workDir = File(context.cacheDir, "work").apply { mkdirs() }
            val tempFile = File(workDir, "active_${UUID.randomUUID()}.pdf")

            try {
                copyBoundedPdf(input, tempFile)

                val descriptor = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdfRenderer = try {
                    PdfRenderer(descriptor)
                } catch (e: SecurityException) {
                    descriptor.close()
                    throw PdfOpenException.PasswordProtected(e)
                } catch (e: IOException) {
                    descriptor.close()
                    throw PdfOpenException.InvalidPdf(e)
                } catch (t: Throwable) {
                    descriptor.close()
                    throw t
                }

                val sizes = try {
                    if (pdfRenderer.pageCount <= 0) {
                        throw PdfOpenException.EmptyPdf()
                    }
                    ArrayList<PageSize>(pdfRenderer.pageCount).apply {
                        for (i in 0 until pdfRenderer.pageCount) {
                            currentCoroutineContext().ensureActive()
                            pdfRenderer.openPage(i).use { page ->
                                add(PageSize(page.width, page.height))
                            }
                        }
                    }
                } catch (t: Throwable) {
                    try {
                        pdfRenderer.close()
                    } catch (_: Exception) {
                    }
                    try {
                        descriptor.close()
                    } catch (_: Exception) {
                    }
                    throw t
                }

                workingFile = tempFile
                pfd = descriptor
                renderer = pdfRenderer
                pageSizes = sizes
                sizes
            } catch (e: CancellationException) {
                tempFile.delete()
                throw e
            } catch (e: PdfOpenException) {
                tempFile.delete()
                throw e
            } catch (t: Throwable) {
                tempFile.delete()
                throw PdfOpenException.IoError(t)
            }
        }
    }

    private suspend fun copyBoundedPdf(input: java.io.InputStream, dest: File) {
        val buf = ByteArray(32 * 1024)
        val header = ByteArray(1024)
        var headerFilled = 0
        var total = 0L

        input.use { src ->
            dest.outputStream().use { dst ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = src.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PDF_BYTES) {
                        throw PdfOpenException.TooLarge()
                    }
                    if (headerFilled < header.size) {
                        val toCopy = minOf(read, header.size - headerFilled)
                        System.arraycopy(buf, 0, header, headerFilled, toCopy)
                        headerFilled += toCopy
                    }
                    dst.write(buf, 0, read)
                }
            }
        }

        if (total == 0L) throw PdfOpenException.EmptyPdf()
        if (!PdfUriValidator.hasPdfMagicHeader(header, headerFilled)) {
            throw PdfOpenException.InvalidPdf()
        }
    }

    suspend fun renderPage(originalIndex: Int, targetWidthPx: Int): Bitmap? {
        val clampedWidth = targetWidthPx.coerceIn(120, 2600)
        val bucketWidth = ((clampedWidth + 31) / 32) * 32
        val key = "p_${originalIndex}_$bucketWidth"

        bitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        return withContext(Dispatchers.IO) {
            mutex.withLock {
                bitmapCache.get(key)?.let { cached ->
                    if (!cached.isRecycled) return@withLock cached
                }
                val r = renderer ?: return@withLock null
                if (originalIndex !in 0 until r.pageCount) return@withLock null

                try {
                    r.openPage(originalIndex).use { page ->
                        val aspect = page.height.coerceAtLeast(1).toFloat() /
                            page.width.coerceAtLeast(1).toFloat()
                        var w = bucketWidth
                        var h = (w * aspect).toInt()
                        if (h > MAX_RENDER_HEIGHT) {
                            h = MAX_RENDER_HEIGHT
                            w = (h / aspect).toInt().coerceAtLeast(1)
                        } else if (h < 1) {
                            h = 1
                        }
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmapCache.put(key, bitmap)
                        bitmap
                    }
                } catch (_: OutOfMemoryError) {
                    bitmapCache.evictAll()
                    null
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    fun getCachedPage(originalIndex: Int, preferredWidthPx: Int): Bitmap? {
        val bucketWidth = ((preferredWidthPx.coerceIn(120, 2600) + 31) / 32) * 32
        return bitmapCache.get("p_${originalIndex}_$bucketWidth")?.takeIf { !it.isRecycled }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeLocked()
        }
    }

    private fun closeLocked() {
        bitmapCache.evictAll()
        try {
            renderer?.close()
        } catch (_: Exception) {
        }
        renderer = null
        try {
            pfd?.close()
        } catch (_: Exception) {
        }
        pfd = null
        workingFile?.delete()
        workingFile = null
        pageSizes = emptyList()
    }

    companion object {
        const val MAX_PDF_BYTES = 150L * 1024L * 1024L
        private const val MAX_RENDER_HEIGHT = 3600
    }
}
