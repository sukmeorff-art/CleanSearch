package com.example.search.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.search.engine.TextAnalysis
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class RenderedPdfPage(
    val bitmap: Bitmap,
    val pageIndex: Int,
    val pageCount: Int
)

/**
 * Zero-dependency visual fallback for scanned / image-only PDFs using Android's native
 * [PdfRenderer] API. Downloads the PDF to a bounded temp cache file and renders individual
 * pages on demand with proper resource closing and cleanup.
 */
class PdfPageRenderer(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val maxPdfBytes = 15L * 1024L * 1024L // 15 MB cap

    suspend fun downloadPdfToTempFile(context: Context, url: String): Result<File> = withContext(Dispatchers.IO) {
        val safeUrl = TextAnalysis.safeUrl(url)
            ?: return@withContext Result.failure(IllegalArgumentException("Blocked unsafe URL scheme."))

        val tempFile = File(context.cacheDir, "pdf_view_${UUID.randomUUID()}.pdf")
        try {
            val req = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", "CleanSearch/2.0 (Android PDF Viewer)")
                .header("Accept", "application/pdf,*/*")
                .build()

            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    val host = TextAnalysis.extractHost(safeUrl).ifBlank { "PDF host" }
                    return@withContext Result.failure(
                        IOException(AppErrorHandler.classifyHttpStatus(response.code, host, response.message).formatCompact())
                    )
                }
                val body = response.body ?: return@withContext Result.failure(IOException("Empty PDF response."))
                var total = 0L
                val buf = ByteArray(16 * 1024)
                FileOutputStream(tempFile).use { fos ->
                    body.byteStream().use { ins ->
                        while (true) {
                            val read = ins.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > maxPdfBytes) {
                                throw IOException("PDF exceeds 15 MB in-app preview cap. Use Download to open externally.")
                            }
                            fos.write(buf, 0, read)
                        }
                    }
                }
                if (total < 16L) {
                    throw IOException("Downloaded PDF is empty or corrupted.")
                }
            }
            Result.success(tempFile)
        } catch (ce: CancellationException) {
            runCatching { tempFile.delete() }
            throw ce
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            val host = TextAnalysis.extractHost(safeUrl).ifBlank { "PDF host" }
            Result.failure(IOException(AppErrorHandler.classifyThrowable(e, host).formatCompact(), e))
        }
    }

    suspend fun renderPage(
        pdfFile: File,
        pageIndex: Int,
        targetWidthPx: Int = 1080
    ): Result<RenderedPdfPage> = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() == 0L) {
            return@withContext Result.failure(IOException("PDF preview file is no longer available."))
        }
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            if (count <= 0) {
                return@withContext Result.failure(IOException("PDF contains no renderable pages."))
            }
            val safeIdx = pageIndex.coerceIn(0, count - 1)
            page = renderer.openPage(safeIdx)
            val clampedWidth = targetWidthPx.coerceIn(480, 1600)
            val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
            val heightPx = (clampedWidth * aspect).toInt().coerceIn(320, 2400)
            val bitmap = Bitmap.createBitmap(clampedWidth, heightPx, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            Result.success(RenderedPdfPage(bitmap = bitmap, pageIndex = safeIdx, pageCount = count))
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("Not enough memory to render this PDF page.", oom))
        } catch (se: SecurityException) {
            Result.failure(IOException("This PDF is password-protected and cannot be previewed.", se))
        } catch (e: Exception) {
            Result.failure(IOException("Unable to render PDF page: ${e.message ?: "invalid format"}", e))
        } finally {
            runCatching { page?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }
}
