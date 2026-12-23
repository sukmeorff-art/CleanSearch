package com.example.search.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.search.engine.FileCatalog
import com.example.search.engine.FileLinkItem
import com.example.search.engine.TextAnalysis
import com.example.search.util.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SavedDownloadInfo(
    val fileName: String,
    val displayLocation: String,
    val bytesWritten: Long,
    val fileCount: Int = 1,
    val contentUri: Uri? = null,
    val failedCount: Int = 0
)

/**
 * Zero-permission file & web-asset downloader for Android.
 * Uses MediaStore.Downloads (API 29+) with fallback to app-specific Downloads directory (API 24-28),
 * requiring zero broad storage permissions while saving HTML, JS, CSS, JSON, PDF, media, archives,
 * or multi-file ZIP bundles directly to the user's Downloads/CleanSearch folder.
 */
class FileDownloader(
    @Volatile private var client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    fun updateClient(newClient: OkHttpClient) {
        client = newClient
    }

    private val maxSingleFileBytes = 32L * 1024L * 1024L // 32 MB safety cap per file
    private val maxZipEntryBytes = 6L * 1024L * 1024L    // 6 MB per entry in batch ZIP

    suspend fun downloadSingleFile(
        context: Context,
        url: String,
        suggestedFileName: String? = null,
        extensionHint: String? = null
    ): Result<SavedDownloadInfo> = withContext(Dispatchers.IO) {
        val safeUrl = TextAnalysis.safeUrl(url)
            ?: return@withContext Result.failure(IllegalArgumentException("Blocked unsafe URL scheme."))

        try {
            val req = Request.Builder()
                .url(safeUrl)
                .header("User-Agent", "CleanSearch/2.0 (Android Asset Downloader)")
                .header("Accept", "*/*")
                .build()

            var lastFailure: Exception? = null
            for (attempt in 0..1) {
                try {
                    client.newCall(req).execute().use { response ->
                        if (!response.isSuccessful) {
                            val host = TextAnalysis.extractHost(safeUrl).ifBlank { "Server" }
                            if (attempt == 0 && AppErrorHandler.isTransientHttpCode(response.code)) {
                                lastFailure = IOException(AppErrorHandler.classifyHttpStatus(response.code, host, response.message).formatCompact())
                                return@use
                            }
                            return@withContext Result.failure(
                                IOException(AppErrorHandler.classifyHttpStatus(response.code, host, response.message).formatCompact())
                            )
                        }
                        val contentType = response.header("Content-Type").orEmpty()
                        val headerExt = inferExtFromContentType(contentType)
                        val ext = extensionHint?.lowercase(Locale.ROOT)?.trimStart('.')
                            ?: FileCatalog.detectExtensionFromUrl(safeUrl)
                            ?: headerExt
                            ?: "html"
                        val baseName = suggestedFileName?.takeIf { it.isNotBlank() }
                            ?: FileCatalog.suggestFileName(safeUrl, ext)
                        val finalName = if (baseName.contains('.')) baseName else "$baseName.$ext"
                        val mimeType = contentType.substringBefore(';').trim()
                            .ifBlank { FileCatalog.mimeTypeForExtension(ext) }

                        val body = response.body ?: return@withContext Result.failure(IOException("Empty response body from server."))
                        val bytes = readBounded(body.byteStream(), maxSingleFileBytes)
                        val saved = writeToDownloads(context, finalName, mimeType, bytes)
                        return@withContext Result.success(
                            SavedDownloadInfo(
                                fileName = finalName,
                                displayLocation = saved.second,
                                bytesWritten = bytes.size.toLong(),
                                fileCount = 1,
                                contentUri = saved.first
                            )
                        )
                    }
                    if (attempt == 0 && lastFailure != null) {
                        delay(500L)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (io: IOException) {
                    lastFailure = io
                    if (attempt == 0 && AppErrorHandler.classifyThrowable(io).isRetryable) {
                        delay(450L)
                    } else {
                        throw io
                    }
                }
            }
            val finalErr = lastFailure ?: IOException("Download failed.")
            Result.failure(IOException(AppErrorHandler.classifyThrowable(finalErr, TextAnalysis.extractHost(safeUrl)).formatCompact(), finalErr))
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("File is too large for available device memory.", oom))
        } catch (e: Exception) {
            val host = TextAnalysis.extractHost(safeUrl).ifBlank { "Server" }
            Result.failure(IOException(AppErrorHandler.classifyThrowable(e, host).formatCompact(), e))
        }
    }

    /**
     * Saves in-memory bytes (such as synthesized TTS .wav audio) directly to Downloads/CleanSearch
     * with zero storage permissions via MediaStore.Downloads (API 29+) or app-specific fallback.
     */
    suspend fun saveBytesToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<SavedDownloadInfo> = withContext(Dispatchers.IO) {
        try {
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_')
                .ifBlank { "cleansearch_audio.wav" }
            val saved = writeToDownloads(context, safeName, mimeType, bytes)
            Result.success(
                SavedDownloadInfo(
                    fileName = safeName,
                    displayLocation = saved.second,
                    bytesWritten = bytes.size.toLong(),
                    fileCount = 1,
                    contentUri = saved.first
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("Not enough memory to save audio file.", oom))
        } catch (e: Exception) {
            Result.failure(IOException(AppErrorHandler.classifyThrowable(e, "Audio export").formatCompact(), e))
        }
    }

    /**
     * Downloads a list of web files (HTML, JS, CSS, JSON, PDF, images, etc.) concurrently
     * and bundles them into a single ZIP archive inside Downloads/CleanSearch, including a
     * manifest.txt mapping every saved entry back to its source URL.
     */
    suspend fun downloadBundleAsZip(
        context: Context,
        items: List<FileLinkItem>,
        bundleLabel: String = "web_assets",
        maxFiles: Int = 80,
        onProgress: suspend (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<SavedDownloadInfo> = withContext(Dispatchers.IO) {
        val targets = items.take(maxFiles.coerceIn(1, 200))
        if (targets.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No files selected to download."))
        }

        try {
            val usedNames = HashSet<String>()
            val manifest = StringBuilder()
            manifest.appendLine("CleanSearch Web Asset Bundle")
            manifest.appendLine("Total requested: ${targets.size}")
            manifest.appendLine()

            val zipBuffer = ByteArrayOutputStream()
            var succeeded = 0
            var failed = 0
            var completed = 0

            ZipOutputStream(zipBuffer).use { zos ->
                // Fetch in bounded waves of 4 to stay fast without overwhelming mobile sockets
                val waves = targets.chunked(4)
                for (wave in waves) {
                    val fetchedWave = coroutineScope {
                        wave.map { item ->
                            async {
                                val bytes = runCatching { fetchBytesForZip(item.url) }.getOrNull()
                                item to bytes
                            }
                        }.awaitAll()
                    }
                    for ((item, bytes) in fetchedWave) {
                        completed++
                        if (bytes != null && bytes.isNotEmpty()) {
                            val folder = item.category.label.lowercase(Locale.ROOT).replace('/', '_')
                            val entryName = uniqueZipPath(folder, item.fileName, usedNames)
                            zos.putNextEntry(ZipEntry(entryName))
                            zos.write(bytes)
                            zos.closeEntry()
                            manifest.appendLine("[OK ${bytes.size} B] $entryName <- ${item.url}")
                            succeeded++
                        } else {
                            manifest.appendLine("[FAILED] ${item.url}")
                            failed++
                        }
                        onProgress(completed, targets.size)
                    }
                }

                // Append manifest.txt
                zos.putNextEntry(ZipEntry("manifest.txt"))
                zos.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            if (succeeded == 0) {
                return@withContext Result.failure(IOException("None of the ${targets.size} files could be downloaded."))
            }

            val cleanLabel = bundleLabel.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36).ifBlank { "web_assets" }
            val zipName = "cleansearch_${cleanLabel}_${System.currentTimeMillis() % 100000}.zip"
            val zipBytes = zipBuffer.toByteArray()
            val saved = writeToDownloads(context, zipName, "application/zip", zipBytes)
            Result.success(
                SavedDownloadInfo(
                    fileName = zipName,
                    displayLocation = saved.second,
                    bytesWritten = zipBytes.size.toLong(),
                    fileCount = succeeded,
                    contentUri = saved.first,
                    failedCount = failed
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            Result.failure(IOException("ZIP bundle exceeded available memory. Filter fewer files and retry.", oom))
        } catch (e: Exception) {
            Result.failure(IOException(AppErrorHandler.classifyThrowable(e, "ZIP bundle download").formatCompact(), e))
        }
    }

    private fun fetchBytesForZip(url: String): ByteArray? {
        val safe = TextAnalysis.safeUrl(url) ?: return null
        val req = Request.Builder()
            .url(safe)
            .header("User-Agent", "CleanSearch/2.0 (Android Bundle Downloader)")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            readBounded(body.byteStream(), maxZipEntryBytes)
        }
    }

    private fun writeToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Pair<Uri?, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CleanSearch")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IOException("Unable to open Downloads output stream")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return uri to "Downloads/CleanSearch/$fileName"
                } catch (e: Exception) {
                    // Clean up orphaned pending MediaStore row so no broken 0-byte file remains
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            }
        }

        // API 24-28 or MediaStore fallback: app-specific Downloads directory (zero permissions)
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "CleanSearch")
        dir.mkdirs()
        val dest = File(dir, fileName)
        FileOutputStream(dest).use { it.write(bytes) }
        return Uri.fromFile(dest) to dest.absolutePath
    }

    private fun uniqueZipPath(folder: String, fileName: String, used: MutableSet<String>): String {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "file.bin" }
        var candidate = "$folder/$safeName"
        if (used.add(candidate)) return candidate
        val base = safeName.substringBeforeLast('.')
        val ext = if (safeName.contains('.')) ".${safeName.substringAfterLast('.')}" else ""
        var counter = 2
        while (true) {
            candidate = "$folder/${base}_$counter$ext"
            if (used.add(candidate)) return candidate
            counter++
        }
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("File exceeded safety size cap (${maxBytes / (1024 * 1024)} MB)")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun inferExtFromContentType(contentType: String): String? {
        val lower = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when {
            lower == "text/html" -> "html"
            lower.contains("javascript") -> "js"
            lower == "text/css" -> "css"
            lower.contains("json") -> "json"
            lower.contains("xml") || lower.contains("rss") || lower.contains("atom") -> "xml"
            lower == "text/csv" -> "csv"
            lower == "text/plain" -> "txt"
            lower == "application/pdf" -> "pdf"
            lower == "image/svg+xml" -> "svg"
            lower == "image/png" -> "png"
            lower == "image/jpeg" -> "jpg"
            lower == "image/webp" -> "webp"
            lower == "image/gif" -> "gif"
            lower == "application/zip" -> "zip"
            lower == "application/wasm" -> "wasm"
            lower == "font/woff2" -> "woff2"
            lower == "font/woff" -> "woff"
            lower == "audio/mpeg" -> "mp3"
            lower == "video/mp4" -> "mp4"
            else -> null
        }
    }
}
