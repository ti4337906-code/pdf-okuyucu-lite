package com.notdefterim.lite

import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.multipdf.Splitter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.artifex.mupdf.fitz.Document as FitzDocument
import com.artifex.mupdf.fitz.PDFDocument as FitzPdfDocument
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

data class LiteStroke(
    val pageIndex: Int,
    val isHighlighter: Boolean,
    val colorInt: Int,
    val strokeWidthNorm: Float,
    val points: List<Pair<Float, Float>>
)

data class RecentPdf(
    val title: String,
    val path: String,
    val pageCount: Int,
    val openedAtMs: Long,
    val lastPage: Int = 0,
    val fileSizeBytes: Long = 0L,
    val folder: String = "",
    val isFavorite: Boolean = false
)

data class PdfMeta(
    val pageCount: Int,
    val pageRatios: List<Float>,
    val cacheVersion: Int = 10
)

data class PdfSecurityReport(
    val isSafe: Boolean,
    val fileSizeMb: Float,
    val headerValid: Boolean,
    val warnings: List<String>
)

data class SearchHit(
    val pageIndex: Int,
    val matchRectNorm: RectF?,
    val snippet: String = "",
    val isOcrMatch: Boolean = false
)

data class PageTextBlock(
    val text: String,
    val rectNorm: RectF?
)

data class PageTextResult(
    val fullText: String,
    val blocks: List<PageTextBlock>,
    val source: String // "NATIVE" | "OCR" | "EMPTY"
)

data class VlmExportResult(
    val imageUri: Uri,
    val extractedText: String,
    val textSource: String
)

enum class SortMode { RECENT, SIZE, ALPHA }

enum class CompressLevel(val label: String, val maxDimPx: Int, val jpegQuality: Int) {
    HIGH_QUALITY("Yüksek Kalite", 2200, 82),
    BALANCED("Dengeli (Önerilen)", 1550, 66),
    AGGRESSIVE("Agresif (Max)", 1100, 48)
}

data class CompressResult(
    val uri: Uri,
    val originalBytes: Long,
    val compressedBytes: Long,
    val usedMuPdfEngine: Boolean
) {
    val savedPercent: Int
        get() = if (originalBytes > 0L) {
            (((originalBytes - compressedBytes) * 100L) / originalBytes).toInt().coerceIn(0, 99)
        } else 0
}

object PdfLiteEngine {
    private const val PREFS_NAME = "lite_prefs"
    private const val KEY_RECENTS = "recents"
    private const val KEY_RECENTS_BACKUP = "recents_corrupt_backup"
    private const val KEY_FOLDERS = "folders"
    private const val KEY_MIGRATION_VER = "storage_migration_ver"
    private const val CURRENT_MIGRATION_VER = 10
    private const val CACHE_SCHEMA_VERSION = 10

    // Native Honor 400 display width is 1264 px -> 1260 px gives 1:1 sharpness
    private const val RENDER_WIDTH = 1260
    private const val THUMB_WIDTH = 300
    private const val WEBP_QUALITY = 85
    private const val MAX_BITMAP_DIM = 4096
    private const val MAX_EAGER_META_PAGES = 500
    private const val MAX_RECENTS_COUNT = 500
    private const val MIN_USABLE_SPACE_BYTES = 256L * 1024L * 1024L
    private const val SOFT_DISK_CACHE_LIMIT_BYTES = 500L * 1024L * 1024L
    private const val LARGE_FILE_WARN_MB = 300f

    private val TR_LOCALE: Locale = Locale.forLanguageTag("tr-TR")
    private val prefsLock = Any()
    private val tmpSeq = AtomicLong(1L)
    private val docLocks = ConcurrentHashMap<String, Any>()
    private val inFlightRenders = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()
    private val RESERVED_FOLDERS = setOf("__FAV__", "__ALL__", "__UNFILED__")

    // Pre-compiled security scan regexes (covers hex-escaped names like /Java#53cript)
    private val PDF_HEX_ESCAPE_REGEX = Regex("#([0-9A-Fa-f]{2})")
    private val DANGEROUS_PDF_TAG_REGEX = Regex(
        "/(JavaScript|JS|OpenAction|AA|Launch|URI|SubmitForm|RichMedia|EmbeddedFile|XFA|GoToR|JBIG2Decode)(?![A-Za-z0-9_])"
    )

    // KB-based LruCaches to prevent OOM on large PDFs
    private val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt().coerceAtLeast(64 * 1024)
    private val pageCacheSizeKb = (maxMemoryKb / 6).coerceIn(32 * 1024, 96 * 1024)
    private val thumbCacheSizeKb = (maxMemoryKb / 24).coerceIn(8 * 1024, 16 * 1024)

    private val pageCache = object : LruCache<String, Bitmap>(pageCacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val thumbCache = object : LruCache<String, Bitmap>(thumbCacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    private fun lockForDoc(docId: String): Any = docLocks.computeIfAbsent(docId) { Any() }

    fun handleTrimMemory(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                pageCache.evictAll()
                thumbCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                pageCache.trimToSize((pageCache.maxSize() / 4).coerceAtLeast(8 * 1024))
                thumbCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                pageCache.trimToSize((pageCache.maxSize() / 2).coerceAtLeast(16 * 1024))
            }
        }
    }

    fun clearMemoryCaches() {
        pageCache.evictAll()
        thumbCache.evictAll()
    }

    fun docIdForPath(pdfPath: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(pdfPath.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun pdfStorageDir(context: Context): File =
        File(context.filesDir, "lite_pdfs").apply { if (!exists()) mkdirs() }

    private fun optRootDir(context: Context): File =
        File(context.filesDir, "pdf_opt").apply { if (!exists()) mkdirs() }

    private fun exportsDir(context: Context): File =
        File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }

    private fun docOptDir(context: Context, docId: String): File =
        File(optRootDir(context), docId).apply { if (!exists()) mkdirs() }

    private fun pagesDir(context: Context, docId: String): File =
        File(docOptDir(context, docId), "pages").apply { if (!exists()) mkdirs() }

    private fun pageFile(context: Context, docId: String, pageIndex: Int): File =
        File(pagesDir(context, docId), "p_$pageIndex.webp")

    private fun isInsideDir(target: File, allowedParent: File): Boolean = try {
        val parentCanon = allowedParent.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
        target.canonicalPath.startsWith(parentCanon)
    } catch (_: Throwable) {
        false
    }

    private fun atomicWriteBytes(target: File, bytes: ByteArray): Boolean {
        val parent = target.parentFile ?: return false
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.${tmpSeq.incrementAndGet()}.tmp")
        return try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                try { fos.fd.sync() } catch (_: Throwable) {}
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun atomicWriteWebp(target: File, bitmap: Bitmap, quality: Int): Boolean {
        val parent = target.parentFile ?: return false
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${target.name}.${tmpSeq.incrementAndGet()}.tmp")
        return try {
            val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(tmp).use { fos ->
                bitmap.compress(fmt, quality, fos)
                fos.flush()
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    // -------------------------------------------------------------------------
    // Startup Migration & Orphan Garbage Collection
    // -------------------------------------------------------------------------
    suspend fun runStartupMaintenance(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_MIGRATION_VER, 0) < CURRENT_MIGRATION_VER) {
            val legacyDir = File(context.cacheDir, "pdf_opt")
            if (legacyDir.exists() && legacyDir.isDirectory) {
                legacyDir.listFiles()?.forEach { oldDocDir ->
                    if (oldDocDir.isDirectory) {
                        val oldStrokes = File(oldDocDir, "strokes.json")
                        if (oldStrokes.exists()) {
                            val newDocDir = docOptDir(context, oldDocDir.name)
                            val newStrokes = File(newDocDir, "strokes.json")
                            if (!newStrokes.exists()) {
                                runCatching { oldStrokes.copyTo(newStrokes, overwrite = false) }
                            }
                        }
                    }
                }
                val deleted = legacyDir.deleteRecursively()
                if (deleted || !legacyDir.exists()) {
                    prefs.edit().putInt(KEY_MIGRATION_VER, CURRENT_MIGRATION_VER).apply()
                }
            } else {
                prefs.edit().putInt(KEY_MIGRATION_VER, CURRENT_MIGRATION_VER).apply()
            }
        }
        pruneOrphansIfNeeded(context)
        enforceDiskCacheLimit(context, activeDocId = null)
    }

    private fun pruneOrphansIfNeeded(context: Context) {
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val activePaths: Set<String>
        val activeDocIds: Set<String>
        synchronized(prefsLock) {
            val recents = readRecentsUnlocked(prefs)
            activePaths = recents.map { it.path }.toSet()
            activeDocIds = recents.map { docIdForPath(it.path) }.toSet()
            val editor = prefs.edit()
            var removedKeys = false
            for (k in prefs.all.keys) {
                if (k.startsWith("lp_")) {
                    val id = k.removePrefix("lp_")
                    if (id !in activeDocIds) {
                        editor.remove(k)
                        removedKeys = true
                    }
                }
            }
            if (removedKeys) editor.apply()
        }

        val pdfDir = pdfStorageDir(context)
        pdfDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp")) {
                if (now - f.lastModified() > 60_000L) f.delete()
            } else if (f.isFile && f.absolutePath !in activePaths && now - f.lastModified() > 60_000L) {
                if (isInsideDir(f, pdfDir)) f.delete()
            }
        }

        val optDir = optRootDir(context)
        optDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name !in activeDocIds && now - dir.lastModified() > 60_000L) {
                if (isInsideDir(dir, optDir)) dir.deleteRecursively()
            }
        }

        // Clean temporary VLM export PNGs older than 2 hours
        val expDir = exportsDir(context)
        expDir.listFiles()?.forEach { f ->
            if (f.isFile && now - f.lastModified() > 2L * 3600L * 1000L) {
                if (isInsideDir(f, expDir)) f.delete()
            }
        }
    }

    private fun enforceDiskCacheLimit(context: Context, activeDocId: String?) {
        val root = optRootDir(context)
        val docDirs = root.listFiles()?.filter { it.isDirectory } ?: return
        data class DirUsage(val docId: String, val pagesDir: File, val bytes: Long, val lastUsed: Long)
        val usages = docDirs.map { dir ->
            val pDir = File(dir, "pages")
            var sum = 0L
            if (pDir.exists()) {
                pDir.listFiles()?.forEach { if (it.isFile) sum += it.length() }
            }
            val metaFile = File(dir, "meta.json")
            val lastUsed = if (metaFile.exists()) metaFile.lastModified() else dir.lastModified()
            DirUsage(dir.name, pDir, sum, lastUsed)
        }
        var totalBytes = usages.sumOf { it.bytes }
        if (totalBytes <= SOFT_DISK_CACHE_LIMIT_BYTES) return

        for (u in usages.sortedBy { it.lastUsed }) {
            if (totalBytes <= (SOFT_DISK_CACHE_LIMIT_BYTES * 8L / 10L)) break
            if (u.docId == activeDocId || u.bytes == 0L) continue
            if (isInsideDir(u.pagesDir, root)) {
                u.pagesDir.listFiles()?.forEach { if (it.isFile) it.delete() }
                totalBytes -= u.bytes
            }
        }
    }

    // -------------------------------------------------------------------------
    // Security Scanner & Import
    // -------------------------------------------------------------------------
    suspend fun inspectPdfSecurity(pdfPath: String): PdfSecurityReport = withContext(Dispatchers.IO) {
        val file = File(pdfPath)
        if (!file.exists()) {
            return@withContext PdfSecurityReport(false, 0f, false, listOf("Dosya bulunamadı"))
        }
        val sizeMb = file.length().toFloat() / (1024f * 1024f)
        val warnings = mutableListOf<String>()
        var headerValid = false

        try {
            FileInputStream(file).use { fis ->
                val headBuf = ByteArray(1024)
                val headRead = fis.read(headBuf)
                if (headRead >= 5) {
                    val headStr = String(headBuf, 0, headRead, Charsets.ISO_8859_1)
                    val idx = headStr.indexOf("%PDF-")
                    headerValid = idx in 0..512 &&
                        idx + 7 < headStr.length &&
                        (headStr[idx + 5] == '1' || headStr[idx + 5] == '2') &&
                        headStr[idx + 6] == '.'
                }
            }
        } catch (_: Throwable) {}

        if (!headerValid) {
            warnings.add("Geçersiz PDF başlığı (%PDF-1.x/2.x bulunamadı)")
        }
        if (sizeMb > LARGE_FILE_WARN_MB) {
            warnings.add(String.format(TR_LOCALE, "Büyük dosya (%.1f MB) — belleği korumak için kademeli yüklenir", sizeMb))
        }

        val foundTags = linkedSetOf<String>()
        try {
            val maxScanBytes = 4L * 1024L * 1024L
            val chunkSize = 64 * 1024
            val overlap = 64
            val buf = ByteArray(chunkSize)
            var tail = ""
            var scanned = 0L

            FileInputStream(file).use { fis ->
                while (scanned < maxScanBytes) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    scanned += n
                    val raw = tail + String(buf, 0, n, Charsets.ISO_8859_1)
                    val normalized = if (raw.contains('#')) {
                        PDF_HEX_ESCAPE_REGEX.replace(raw) { m ->
                            val code = m.groupValues[1].toIntOrNull(16)
                            if (code != null && code in 33..126) code.toChar().toString() else m.value
                        }
                    } else raw

                    for (m in DANGEROUS_PDF_TAG_REGEX.findAll(normalized)) {
                        foundTags.add(m.groupValues[1])
                    }
                    tail = if (raw.length > overlap) raw.substring(raw.length - overlap) else raw
                }
            }
        } catch (_: Throwable) {}

        val tagMap = mapOf(
            "JavaScript" to "Gömülü JavaScript kodu (çalıştırılmaz, yalıtıldı)",
            "JS" to "Gömülü JS betiği (çalıştırılmaz, yalıtıldı)",
            "OpenAction" to "Otomatik açılış eylemi (engellendi)",
            "AA" to "Ek otomatik tetikleyici (engellendi)",
            "Launch" to "Harici uygulama başlatma komutu (engellendi)",
            "URI" to "Harici web bağlantısı (uygulama çevrimdışıdır)",
            "SubmitForm" to "Form gönderme eylemi (engellendi)",
            "RichMedia" to "Gömülü multimedya nesnesi (devre dışı)",
            "EmbeddedFile" to "PDF içi gömülü dosya eki (açılmaz)",
            "XFA" to "XFA dinamik form yapısı (statik render)",
            "GoToR" to "Harici belge yönlendirmesi (engellendi)",
            "JBIG2Decode" to "JBIG2 sıkıştırmalı tarama katmanı"
        )
        for (tag in foundTags) {
            tagMap[tag]?.let { warnings.add(it) }
        }

        val isSafe = headerValid && foundTags.none {
            it in setOf("JavaScript", "JS", "OpenAction", "AA", "Launch", "SubmitForm", "XFA")
        }
        PdfSecurityReport(isSafe, sizeMb, headerValid, warnings)
    }

    suspend fun importPdfUri(context: Context, uri: Uri): Pair<String, String>? = withContext(Dispatchers.IO) {
        val selfAuthority = "${context.packageName}.fileprovider"
        if (uri.authority == selfAuthority) {
            return@withContext null
        }
        val storageDir = pdfStorageDir(context)
        if (storageDir.usableSpace < MIN_USABLE_SPACE_BYTES) {
            return@withContext null
        }

        var displayName = "Belge.pdf"
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) displayName = name
                }
            }
        } catch (_: Throwable) {}
        if (!displayName.lowercase(TR_LOCALE).endsWith(".pdf")) {
            displayName = "$displayName.pdf"
        }

        val tmpFile = File(storageDir, "import_${tmpSeq.incrementAndGet()}.tmp")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            var checkedSpaceAt = 0L
            var headerChecked = false
            var headerValid = false

            val rawStream = context.contentResolver.openInputStream(uri)
                ?: context.contentResolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }
            rawStream?.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        if (!headerChecked) {
                            headerChecked = true
                            val head = String(buf, 0, n.coerceAtMost(1024), Charsets.ISO_8859_1)
                            val idx = head.indexOf("%PDF-")
                            headerValid = idx in 0..1016 &&
                                idx + 6 < head.length &&
                                (head[idx + 5] == '1' || head[idx + 5] == '2') &&
                                head[idx + 6] == '.'
                            if (!headerValid) return@withContext null
                        }
                        md.update(buf, 0, n)
                        output.write(buf, 0, n)
                        totalBytes += n
                        if (totalBytes - checkedSpaceAt >= 16L * 1024L * 1024L) {
                            checkedSpaceAt = totalBytes
                            if (storageDir.usableSpace < MIN_USABLE_SPACE_BYTES) {
                                return@withContext null
                            }
                        }
                    }
                    output.flush()
                }
            } ?: return@withContext null

            if (!headerValid || totalBytes < 16L) return@withContext null

            val hashPrefix = md.digest().take(8).joinToString("") { "%02x".format(it) }
            val finalFile = File(storageDir, "${hashPrefix}_${totalBytes}.pdf")
            if (finalFile.exists() && finalFile.length() == totalBytes) {
                tmpFile.delete()
            } else {
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                }
            }
            Pair(finalFile.absolutePath, displayName.removeSuffix(".pdf").removeSuffix(".PDF"))
        } catch (_: Throwable) {
            null
        } finally {
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    // -------------------------------------------------------------------------
    // PDF Metadata, Page Rendering, Background WebP Optimization & Thumbnails
    // -------------------------------------------------------------------------
    suspend fun getOrBuildMeta(context: Context, pdfPath: String): PdfMeta = withContext(Dispatchers.IO) {
        val file = File(pdfPath)
        if (!file.exists()) return@withContext PdfMeta(0, emptyList())
        val docId = docIdForPath(pdfPath)
        val docDir = docOptDir(context, docId)
        val metaFile = File(docDir, "meta.json")

        // Sweep any leftover .tmp files in pagesDir
        pagesDir(context, docId).listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp")) f.delete()
        }

        if (metaFile.exists()) {
            try {
                val obj = JSONObject(metaFile.readText())
                val ver = obj.optInt("cacheVersion", 0)
                val srcSize = obj.optLong("sourceSize", -1L)
                val count = obj.optInt("pageCount", 0)
                val arr = obj.optJSONArray("ratios")
                if (ver == CACHE_SCHEMA_VERSION && srcSize == file.length() && count > 0 && arr != null && arr.length() == count) {
                    val ratios = List(count) { i -> arr.optDouble(i, 1.414).toFloat().coerceIn(0.35f, 3.5f) }
                    metaFile.setLastModified(System.currentTimeMillis())
                    return@withContext PdfMeta(count, ratios, ver)
                }
            } catch (_: Throwable) {
                metaFile.delete()
            }
        }

        synchronized(lockForDoc(docId)) {
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val count = renderer.pageCount
                        if (count <= 0) return@withContext PdfMeta(0, emptyList())
                        val ratios = ArrayList<Float>(count)
                        val eagerCount = count.coerceAtMost(MAX_EAGER_META_PAGES)
                        var fallbackRatio = 1.414f
                        for (i in 0 until eagerCount) {
                            renderer.openPage(i).use { p ->
                                val w = p.width.coerceAtLeast(1)
                                val h = p.height.coerceAtLeast(1)
                                val r = (h.toFloat() / w.toFloat()).coerceIn(0.35f, 3.5f)
                                if (i == 0) fallbackRatio = r
                                ratios.add(r)
                            }
                        }
                        for (i in eagerCount until count) {
                            ratios.add(fallbackRatio)
                        }
                        val obj = JSONObject().apply {
                            put("cacheVersion", CACHE_SCHEMA_VERSION)
                            put("renderWidth", RENDER_WIDTH)
                            put("webpQuality", WEBP_QUALITY)
                            put("sourceSize", file.length())
                            put("lastOpenedAt", System.currentTimeMillis())
                            put("pageCount", count)
                            put("ratios", JSONArray().apply { ratios.forEach { put(it.toDouble()) } })
                        }
                        atomicWriteBytes(metaFile, obj.toString().toByteArray(Charsets.UTF_8))
                        PdfMeta(count, ratios, CACHE_SCHEMA_VERSION)
                    }
                }
            } catch (_: Throwable) {
                PdfMeta(0, emptyList())
            }
        }
    }

    fun getCachedPageBitmap(pdfPath: String, pageIndex: Int): Bitmap? {
        val key = "${docIdForPath(pdfPath)}_$pageIndex"
        return pageCache.get(key)
    }

    private fun decodeRgb565(file: File): Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
        if (bmp == null) {
            file.delete() // Auto-heal corrupt WebP file
        }
        return bmp
    }

    suspend fun renderPageBitmap(context: Context, pdfPath: String, pageIndex: Int): Bitmap? {
        val docId = docIdForPath(pdfPath)
        val cacheKey = "${docId}_$pageIndex"
        pageCache.get(cacheKey)?.let { return it }

        // Deduplicate concurrent requests for the same page
        val newDeferred = CompletableDeferred<Bitmap?>()
        val existing = inFlightRenders.putIfAbsent(cacheKey, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        return try {
            val result = withContext(Dispatchers.IO) {
                pageCache.get(cacheKey)?.let { return@withContext it }

                val diskFile = pageFile(context, docId, pageIndex)
                decodeRgb565(diskFile)?.let {
                    pageCache.put(cacheKey, it)
                    return@withContext it
                }

                val file = File(pdfPath)
                if (!file.exists()) return@withContext null

                synchronized(lockForDoc(docId)) {
                    decodeRgb565(diskFile)?.let {
                        pageCache.put(cacheKey, it)
                        return@synchronized it
                    }
                    var tempArgb: Bitmap? = null
                    try {
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            PdfRenderer(pfd).use { renderer ->
                                if (pageIndex !in 0 until renderer.pageCount) return@synchronized null
                                renderer.openPage(pageIndex).use { page ->
                                    val aspect = (page.height.toFloat() / page.width.coerceAtLeast(1).toFloat())
                                        .coerceIn(0.35f, 3.5f)
                                    val w = RENDER_WIDTH.coerceIn(1, MAX_BITMAP_DIM)
                                    val h = (w * aspect).roundToInt().coerceIn(1, MAX_BITMAP_DIM)
                                    tempArgb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    tempArgb!!.eraseColor(Color.WHITE)
                                    page.render(tempArgb!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                    atomicWriteWebp(diskFile, tempArgb!!, WEBP_QUALITY)
                                    val rgb565 = tempArgb!!.copy(Bitmap.Config.RGB_565, false)
                                    if (rgb565 != null) {
                                        pageCache.put(cacheKey, rgb565)
                                        rgb565
                                    } else {
                                        null
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        null
                    } finally {
                        tempArgb?.recycle()
                    }
                }
            }
            newDeferred.complete(result)
            result
        } catch (t: Throwable) {
            newDeferred.complete(null)
            throw t
        } finally {
            inFlightRenders.remove(cacheKey, newDeferred)
        }
    }

    suspend fun optimizePdfInBackground(
        context: Context,
        pdfPath: String,
        startPage: Int,
        onProgress: (done: Int, total: Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val file = File(pdfPath)
        if (!file.exists()) return@withContext
        val docId = docIdForPath(pdfPath)
        val pDir = pagesDir(context, docId)

        // Let foreground startPage render smoothly first
        delay(250L)

        val meta = getOrBuildMeta(context, pdfPath)
        val total = meta.pageCount
        if (total <= 0) return@withContext

        // Single directory scan to verify true cache completeness
        val existingSet = pDir.list()?.toHashSet() ?: hashSetOf()
        val missingPages = (0 until total).filter { idx -> "p_$idx.webp" !in existingSet }
        if (missingPages.isEmpty()) {
            onProgress(total, total)
            return@withContext
        }

        val ordered = missingPages.sortedBy { kotlin.math.abs(it - startPage) }
        var done = total - missingPages.size
        onProgress(done, total)

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            for (idx in ordered) {
                coroutineContext.ensureActive()
                val target = pageFile(context, docId, idx)
                if (target.exists() && target.length() > 0L) {
                    done++
                    onProgress(done, total)
                    continue
                }
                val cacheKey = "${docId}_$idx"
                if (inFlightRenders.containsKey(cacheKey)) {
                    delay(40L)
                    continue
                }
                synchronized(lockForDoc(docId)) {
                    if (!target.exists() || target.length() == 0L) {
                        var tempArgb: Bitmap? = null
                        try {
                            renderer.openPage(idx).use { page ->
                                val aspect = (page.height.toFloat() / page.width.coerceAtLeast(1).toFloat())
                                    .coerceIn(0.35f, 3.5f)
                                val w = RENDER_WIDTH.coerceIn(1, MAX_BITMAP_DIM)
                                val h = (w * aspect).roundToInt().coerceIn(1, MAX_BITMAP_DIM)
                                tempArgb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                tempArgb!!.eraseColor(Color.WHITE)
                                page.render(tempArgb!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                atomicWriteWebp(target, tempArgb!!, WEBP_QUALITY)
                            }
                        } catch (_: Throwable) {
                        } finally {
                            tempArgb?.recycle()
                        }
                    }
                }
                done++
                onProgress(done, total)
            }
            enforceDiskCacheLimit(context, activeDocId = docId)
        } catch (_: Throwable) {
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    suspend fun getOrRenderThumbnail(context: Context, pdfPath: String): Bitmap? = withContext(Dispatchers.IO) {
        val docId = docIdForPath(pdfPath)
        thumbCache.get(docId)?.let { return@withContext it }

        val thumbFile = File(docOptDir(context, docId), "thumb.webp")
        decodeRgb565(thumbFile)?.let {
            thumbCache.put(docId, it)
            return@withContext it
        }

        val file = File(pdfPath)
        if (!file.exists()) return@withContext null

        synchronized(lockForDoc(docId)) {
            decodeRgb565(thumbFile)?.let {
                thumbCache.put(docId, it)
                return@synchronized it
            }
            var tempArgb: Bitmap? = null
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@synchronized null
                        renderer.openPage(0).use { page ->
                            val aspect = (page.height.toFloat() / page.width.coerceAtLeast(1).toFloat())
                                .coerceIn(0.4f, 2.5f)
                            val w = THUMB_WIDTH
                            val h = (w * aspect).roundToInt().coerceIn(1, 900)
                            tempArgb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            tempArgb!!.eraseColor(Color.WHITE)
                            page.render(tempArgb!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            atomicWriteWebp(thumbFile, tempArgb!!, 80)
                            val rgb = tempArgb!!.copy(Bitmap.Config.RGB_565, false)
                            if (rgb != null) thumbCache.put(docId, rgb)
                            rgb
                        }
                    }
                }
            } catch (_: Throwable) {
                null
            } finally {
                tempArgb?.recycle()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Native API 35 Text Extraction, On-Device Offline ML Kit OCR & VLM Export
    // -------------------------------------------------------------------------
    private suspend fun runMlKitOcr(bitmap: Bitmap): Pair<String, List<PageTextBlock>> =
        suspendCancellableCoroutine { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val bw = bitmap.width.coerceAtLeast(1).toFloat()
            val bh = bitmap.height.coerceAtLeast(1).toFloat()

            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    val blocks = mutableListOf<PageTextBlock>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val txt = line.text.trim()
                            if (txt.isNotEmpty()) {
                                val box = line.boundingBox
                                val norm = if (box != null) {
                                    RectF(
                                        (box.left / bw).coerceIn(0f, 1f),
                                        (box.top / bh).coerceIn(0f, 1f),
                                        (box.right / bw).coerceIn(0f, 1f),
                                        (box.bottom / bh).coerceIn(0f, 1f)
                                    )
                                } else null
                                blocks.add(PageTextBlock(txt, norm))
                            }
                        }
                    }
                    runCatching { recognizer.close() }
                    if (cont.isActive) cont.resume(Pair(visionText.text.trim(), blocks))
                }
                .addOnFailureListener {
                    runCatching { recognizer.close() }
                    if (cont.isActive) cont.resume(Pair("", emptyList()))
                }
        }

    suspend fun extractPageTextAndBlocks(
        context: Context,
        pdfPath: String,
        pageIndex: Int,
        forceOcr: Boolean = false
    ): PageTextResult = withContext(Dispatchers.IO) {
        val file = File(pdfPath)
        if (!file.exists()) return@withContext PageTextResult("", emptyList(), "EMPTY")
        val docId = docIdForPath(pdfPath)

        // 1. Try native Android 15 (API 35) PdfRenderer.Page.getTextContents() first
        if (!forceOcr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val nativeResult = synchronized(lockForDoc(docId)) {
                try {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { renderer ->
                            if (pageIndex !in 0 until renderer.pageCount) return@synchronized null
                            renderer.openPage(pageIndex).use { page ->
                                val pw = page.width.coerceAtLeast(1).toFloat()
                                val ph = page.height.coerceAtLeast(1).toFloat()
                                val contents = page.textContents
                                val blocks = mutableListOf<PageTextBlock>()
                                val sb = StringBuilder()
                                for (item in contents) {
                                    val t = item.text.trim()
                                    if (t.isNotEmpty()) {
                                        if (sb.isNotEmpty()) sb.append('\n')
                                        sb.append(t)
                                        val firstBounds = item.bounds.firstOrNull()
                                        val norm = if (firstBounds != null) {
                                            RectF(
                                                (firstBounds.left / pw).coerceIn(0f, 1f),
                                                (firstBounds.top / ph).coerceIn(0f, 1f),
                                                (firstBounds.right / pw).coerceIn(0f, 1f),
                                                (firstBounds.bottom / ph).coerceIn(0f, 1f)
                                            )
                                        } else null
                                        blocks.add(PageTextBlock(t, norm))
                                    }
                                }
                                val full = sb.toString().trim()
                                if (full.length >= 12) PageTextResult(full, blocks, "NATIVE") else null
                            }
                        }
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (nativeResult != null) return@withContext nativeResult
        }

        // 2. Automatic On-Device Offline ML Kit OCR fallback (works on scanned/image/VLM PDFs!)
        val bmp = renderPageBitmap(context, pdfPath, pageIndex)
            ?: return@withContext PageTextResult("", emptyList(), "EMPTY")
        val argb = if (bmp.config != Bitmap.Config.ARGB_8888) {
            bmp.copy(Bitmap.Config.ARGB_8888, false)
        } else null
        val targetBmp = argb ?: bmp
        return@withContext try {
            val (ocrText, blocks) = runMlKitOcr(targetBmp)
            if (ocrText.isNotBlank()) {
                PageTextResult(ocrText, blocks, "OCR")
            } else {
                PageTextResult("", emptyList(), "EMPTY")
            }
        } finally {
            argb?.recycle()
        }
    }

    suspend fun exportPageForVlm(
        context: Context,
        pdfPath: String,
        pageIndex: Int
    ): VlmExportResult? = withContext(Dispatchers.IO) {
        val file = File(pdfPath)
        if (!file.exists()) return@withContext null
        val docId = docIdForPath(pdfPath)
        val outFile = File(exportsDir(context), "vlm_${docId}_p${pageIndex + 1}.png")

        val rendered = synchronized(lockForDoc(docId)) {
            var tempArgb: Bitmap? = null
            try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (pageIndex !in 0 until renderer.pageCount) return@synchronized false
                        renderer.openPage(pageIndex).use { page ->
                            val aspect = (page.height.toFloat() / page.width.coerceAtLeast(1).toFloat())
                                .coerceIn(0.35f, 3.5f)
                            val w = 1600
                            val h = (w * aspect).roundToInt().coerceIn(1, MAX_BITMAP_DIM)
                            tempArgb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            tempArgb!!.eraseColor(Color.WHITE)
                            page.render(tempArgb!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            FileOutputStream(outFile).use { fos ->
                                tempArgb!!.compress(Bitmap.CompressFormat.PNG, 100, fos)
                                fos.flush()
                            }
                            true
                        }
                    }
                }
            } catch (_: Throwable) {
                false
            } finally {
                tempArgb?.recycle()
            }
        }
        if (!rendered || !outFile.exists()) return@withContext null

        val textRes = extractPageTextAndBlocks(context, pdfPath, pageIndex)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        VlmExportResult(uri, textRes.fullText, textRes.source)
    }

    // -------------------------------------------------------------------------
    // Native API 35 Search + On-Device Offline OCR Search for Scanned PDFs
    // -------------------------------------------------------------------------
    suspend fun searchPdfContent(pdfPath: String, query: String): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return@withContext emptyList()

        val file = File(pdfPath)
        if (!file.exists()) return@withContext emptyList()
        val docId = docIdForPath(pdfPath)
        val hits = mutableListOf<SearchHit>()

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                synchronized(lockForDoc(docId)) {
                    renderer.openPage(i).use { page ->
                        val pw = page.width.coerceAtLeast(1).toFloat()
                        val ph = page.height.coerceAtLeast(1).toFloat()
                        val matches = page.searchText(q)
                        for (match in matches) {
                            val r = match.bounds.firstOrNull()
                            val norm = if (r != null) {
                                RectF(
                                    (r.left / pw).coerceIn(0f, 1f),
                                    (r.top / ph).coerceIn(0f, 1f),
                                    (r.right / pw).coerceIn(0f, 1f),
                                    (r.bottom / ph).coerceIn(0f, 1f)
                                )
                            } else null
                            hits.add(SearchHit(i, norm, isOcrMatch = false))
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
        hits
    }

    suspend fun searchPdfWithOcr(
        context: Context,
        pdfPath: String,
        query: String,
        onPageScanned: (done: Int, total: Int) -> Unit
    ): List<SearchHit> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase(TR_LOCALE)
        if (q.isEmpty()) return@withContext emptyList()
        val meta = getOrBuildMeta(context, pdfPath)
        val total = meta.pageCount
        if (total <= 0) return@withContext emptyList()

        val hits = mutableListOf<SearchHit>()
        for (i in 0 until total) {
            coroutineContext.ensureActive()
            val bmp = renderPageBitmap(context, pdfPath, i)
            if (bmp != null) {
                val argb = if (bmp.config != Bitmap.Config.ARGB_8888) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else null
                try {
                    val (_, blocks) = runMlKitOcr(argb ?: bmp)
                    for (b in blocks) {
                        if (b.text.lowercase(TR_LOCALE).contains(q)) {
                            hits.add(SearchHit(i, b.rectNorm, snippet = b.text, isOcrMatch = true))
                        }
                    }
                } finally {
                    argb?.recycle()
                }
            }
            onPageScanned(i + 1, total)
        }
        hits
    }

    // -------------------------------------------------------------------------
    // Strokes Persistence (Atomic)
    // -------------------------------------------------------------------------
    suspend fun loadStrokes(context: Context, pdfPath: String): List<LiteStroke> = withContext(Dispatchers.IO) {
        val docId = docIdForPath(pdfPath)
        val file = File(docOptDir(context, docId), "strokes.json")
        if (!file.exists()) return@withContext emptyList()
        try {
            val arr = JSONArray(file.readText())
            val out = ArrayList<LiteStroke>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ptsArr = o.getJSONArray("pts")
                val pts = ArrayList<Pair<Float, Float>>(ptsArr.length())
                for (j in 0 until ptsArr.length()) {
                    val p = ptsArr.getJSONArray(j)
                    pts.add(Pair(p.getDouble(0).toFloat(), p.getDouble(1).toFloat()))
                }
                out.add(
                    LiteStroke(
                        pageIndex = o.getInt("p"),
                        isHighlighter = o.optBoolean("h", true),
                        colorInt = o.getInt("c"),
                        strokeWidthNorm = o.optDouble("w", 0.018).toFloat(),
                        points = pts
                    )
                )
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun saveStrokes(context: Context, pdfPath: String, strokes: List<LiteStroke>) = withContext(Dispatchers.IO) {
        val docId = docIdForPath(pdfPath)
        val file = File(docOptDir(context, docId), "strokes.json")
        val arr = JSONArray()
        for (s in strokes) {
            val ptsArr = JSONArray()
            for (pt in s.points) {
                ptsArr.put(JSONArray().put(pt.first.toDouble()).put(pt.second.toDouble()))
            }
            arr.put(
                JSONObject().apply {
                    put("p", s.pageIndex)
                    put("h", s.isHighlighter)
                    put("c", s.colorInt)
                    put("w", s.strokeWidthNorm.toDouble())
                    put("pts", ptsArr)
                }
            )
        }
        atomicWriteBytes(file, arr.toString().toByteArray(Charsets.UTF_8))
    }

    // -------------------------------------------------------------------------
    // Library, Folders & Last Page (Serialized, Zero Race, Single Source of Truth)
    // -------------------------------------------------------------------------
    private fun readRecentsUnlocked(prefs: android.content.SharedPreferences): List<RecentPdf> {
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<RecentPdf>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val path = o.optString("path", "")
                if (path.isNotBlank() && File(path).exists()) {
                    val docId = docIdForPath(path)
                    val jsonLp = o.optInt("lastPage", 0)
                    val liveLp = prefs.getInt("lp_$docId", jsonLp)
                    list.add(
                        RecentPdf(
                            title = o.optString("title", "Belge"),
                            path = path,
                            pageCount = o.optInt("pageCount", 0),
                            openedAtMs = o.optLong("openedAtMs", 0L),
                            lastPage = liveLp,
                            fileSizeBytes = o.optLong("fileSizeBytes", File(path).length()),
                            folder = o.optString("folder", ""),
                            isFavorite = o.optBoolean("isFavorite", false)
                        )
                    )
                }
            }
            list
        } catch (_: Throwable) {
            if (!prefs.contains(KEY_RECENTS_BACKUP)) {
                prefs.edit().putString(KEY_RECENTS_BACKUP, raw).apply()
            }
            emptyList()
        }
    }

    private fun serializeRecents(list: List<RecentPdf>): String {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject().apply {
                    put("title", r.title)
                    put("path", r.path)
                    put("pageCount", r.pageCount)
                    put("openedAtMs", r.openedAtMs)
                    put("lastPage", r.lastPage)
                    put("fileSizeBytes", r.fileSizeBytes)
                    put("folder", r.folder)
                    put("isFavorite", r.isFavorite)
                }
            )
        }
        return arr.toString()
    }

    fun loadRecents(context: Context): List<RecentPdf> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return synchronized(prefsLock) { readRecentsUnlocked(prefs) }
    }

    fun loadLastPage(context: Context, pdfPath: String): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("lp_${docIdForPath(pdfPath)}", 0).coerceAtLeast(0)
    }

    // Single source of truth: ONLY updates lightweight Int key; zero recents JSON rewrite!
    fun saveLastPage(context: Context, pdfPath: String, pageIndex: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt("lp_${docIdForPath(pdfPath)}", pageIndex.coerceAtLeast(0)).apply()
    }

    fun saveRecent(context: Context, title: String, pdfPath: String, pageCount: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fileSize = File(pdfPath).let { if (it.exists()) it.length() else 0L }
        val docId = docIdForPath(pdfPath)
        val evicted = mutableListOf<RecentPdf>()

        synchronized(prefsLock) {
            val list = readRecentsUnlocked(prefs).toMutableList()
            val idx = list.indexOfFirst { it.path == pdfPath }
            val existing = if (idx >= 0) list.removeAt(idx) else null
            val liveLp = prefs.getInt("lp_$docId", existing?.lastPage ?: 0)
            val updated = RecentPdf(
                title = existing?.title?.takeIf { it.isNotBlank() } ?: title,
                path = pdfPath,
                pageCount = if (pageCount > 0) pageCount else (existing?.pageCount ?: 0),
                openedAtMs = System.currentTimeMillis(),
                lastPage = liveLp,
                fileSizeBytes = if (fileSize > 0L) fileSize else (existing?.fileSizeBytes ?: 0L),
                folder = existing?.folder ?: "",
                isFavorite = existing?.isFavorite ?: false
            )
            list.add(0, updated)

            // Only evict oldest unprotected items if library exceeds 500 PDFs
            while (list.size > MAX_RECENTS_COUNT) {
                val evictIdx = list.indexOfLast {
                    !it.isFavorite && it.folder.isBlank() &&
                        !File(docOptDir(context, docIdForPath(it.path)), "strokes.json").exists()
                }
                if (evictIdx < 0) break
                evicted.add(list.removeAt(evictIdx))
            }
            prefs.edit().putString(KEY_RECENTS, serializeRecents(list)).apply()
        }

        for (ev in evicted) {
            deletePdfFilesInternal(context, ev.path)
        }
    }

    fun renameRecent(context: Context, pdfPath: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(prefsLock) {
            val list = readRecentsUnlocked(prefs).map {
                if (it.path == pdfPath) it.copy(title = clean) else it
            }
            prefs.edit().putString(KEY_RECENTS, serializeRecents(list)).apply()
        }
    }

    fun toggleFavorite(context: Context, pdfPath: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(prefsLock) {
            val list = readRecentsUnlocked(prefs).map {
                if (it.path == pdfPath) it.copy(isFavorite = !it.isFavorite) else it
            }
            prefs.edit().putString(KEY_RECENTS, serializeRecents(list)).apply()
        }
    }

    fun setPdfFolder(context: Context, pdfPath: String, folderName: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(prefsLock) {
            val list = readRecentsUnlocked(prefs).map {
                if (it.path == pdfPath) it.copy(folder = folderName) else it
            }
            prefs.edit().putString(KEY_RECENTS, serializeRecents(list)).apply()
        }
    }

    fun deletePdf(context: Context, pdfPath: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val docId = docIdForPath(pdfPath)
        synchronized(prefsLock) {
            val list = readRecentsUnlocked(prefs).filterNot { it.path == pdfPath }
            prefs.edit()
                .putString(KEY_RECENTS, serializeRecents(list))
                .remove("lp_$docId")
                .apply()
        }
        deletePdfFilesInternal(context, pdfPath)
    }

    private fun deletePdfFilesInternal(context: Context, pdfPath: String) {
        val docId = docIdForPath(pdfPath)
        thumbCache.remove(docId)
        val f = File(pdfPath)
        if (isInsideDir(f, pdfStorageDir(context))) f.delete()
        val optDir = File(optRootDir(context), docId)
        if (isInsideDir(optDir, optRootDir(context))) optDir.deleteRecursively()
    }

    fun loadFolders(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return synchronized(prefsLock) {
            val raw = prefs.getString(KEY_FOLDERS, null) ?: return@synchronized emptyList()
            try {
                val arr = JSONArray(raw)
                List(arr.length()) { i -> arr.optString(i, "") }.filter { it.isNotBlank() }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }

    fun addFolder(context: Context, rawName: String): Boolean {
        val clean = rawName.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 64) return false
        if (clean.startsWith("__") || clean.uppercase(Locale.ROOT) in RESERVED_FOLDERS) return false
        if (clean.any { it.isISOControl() }) return false

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(prefsLock) {
            val current = loadFolders(context).toMutableList()
            if (current.any { it.equals(clean, ignoreCase = true) }) return false
            current.add(clean)
            prefs.edit().putString(KEY_FOLDERS, JSONArray(current).toString()).apply()
        }
        return true
    }

    fun deleteFolder(context: Context, folderName: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        synchronized(prefsLock) {
            val folders = loadFolders(context).filterNot { it == folderName }
            val recents = readRecentsUnlocked(prefs).map {
                if (it.folder == folderName) it.copy(folder = "") else it
            }
            prefs.edit()
                .putString(KEY_FOLDERS, JSONArray(folders).toString())
                .putString(KEY_RECENTS, serializeRecents(recents))
                .apply()
        }
    }

    // -------------------------------------------------------------------------
    // Split, Merge, Share, Print (Memory-Safe & Cancellation-Safe)
    // -------------------------------------------------------------------------
    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBox(context: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    pdfBoxInitialized = true
                }
            }
        }
    }

    private fun savePdfToDownloads(context: Context, displayName: String, writer: (FileOutputStream) -> Unit): Uri? {
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9çğıöşüÇĞİÖŞÜ _-]"), "_").ifBlank { "Belge" }
        val fileName = if (safeName.lowercase(TR_LOCALE).endsWith(".pdf")) safeName else "$safeName.pdf"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                context.contentResolver.openFileDescriptor(uri, "w")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { writer(it) }
                } ?: throw IllegalStateException("Descriptor null")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                uri
            } catch (_: Throwable) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                null
            }
        } else {
            val outDir = exportsDir(context)
            val outFile = File(outDir, fileName)
            try {
                FileOutputStream(outFile).use { writer(it) }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            } catch (_: Throwable) {
                outFile.delete()
                null
            }
        }
    }

    // 100% Lossless Vector PDF Split (ZERO bitmap rasterization -> strictly smaller file size!)
    suspend fun splitPdfPages(
        context: Context,
        pdfPath: String,
        startPage1Based: Int,
        endPage1Based: Int,
        outputName: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Uri? = withContext(Dispatchers.IO) {
        val src = File(pdfPath)
        if (!src.exists()) return@withContext null
        ensurePdfBox(context)

        var srcDoc: PDDocument? = null
        var splitDocs: List<PDDocument> = emptyList()
        try {
            srcDoc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())
            val pageCount = srcDoc.numberOfPages
            if (pageCount <= 0) return@withContext null

            val s = startPage1Based.coerceIn(1, pageCount)
            val e = endPage1Based.coerceIn(s, pageCount)
            val total = (e - s) + 1
            onProgress(0, total)
            coroutineContext.ensureActive()

            val splitter = Splitter().apply {
                setStartPage(s)
                setEndPage(e)
                setSplitAtPage(total)
            }
            splitDocs = splitter.split(srcDoc)
            val outDoc = splitDocs.firstOrNull() ?: return@withContext null
            onProgress(total, total)

            savePdfToDownloads(context, outputName) { fos ->
                outDoc.save(fos)
                fos.flush()
            }
        } catch (_: Throwable) {
            null
        } finally {
            for (d in splitDocs) runCatching { d.close() }
            runCatching { srcDoc?.close() }
        }
    }

    // 100% Lossless Vector PDF Merge (preserves original text, vectors, OCR layers & size!)
    suspend fun mergePdfs(
        context: Context,
        pdfPaths: List<String>,
        outputName: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Uri? = withContext(Dispatchers.IO) {
        val validFiles = pdfPaths.map { File(it) }.filter { it.exists() }
        if (validFiles.size < 2) return@withContext null
        ensurePdfBox(context)

        try {
            val totalFiles = validFiles.size
            onProgress(0, totalFiles)
            val merger = PDFMergerUtility()
            validFiles.forEachIndexed { idx, file ->
                coroutineContext.ensureActive()
                merger.addSource(file)
                onProgress(idx + 1, totalFiles)
            }
            savePdfToDownloads(context, outputName) { fos ->
                merger.destinationStream = fos
                merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                fos.flush()
            }
        } catch (_: Throwable) {
            null
        }
    }

    // -------------------------------------------------------------------------
    // 2-Stage Hybrid Ultra PDF Compressor (Pass 1: PDFBox Content-Aware Image &
    // Bloat Optimizer + Cross-Page Dedup | Pass 2: Native Artifex MuPDF C Engine)
    // -------------------------------------------------------------------------
    private fun isNearlyGrayscale(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return false
        val stepX = (w / 14).coerceAtLeast(1)
        val stepY = (h / 14).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                if (kotlin.math.abs(r - g) > 14 || kotlin.math.abs(g - b) > 14 || kotlin.math.abs(r - b) > 14) {
                    return false
                }
                x += stepX
            }
            y += stepY
        }
        return true
    }

    private fun toGrayscaleBitmap(src: Bitmap, boostContrast: Boolean): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        if (boostContrast) {
            val c = 1.18f
            val t = (-0.5f * c + 0.5f) * 255f
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun optimizeResourcesRecursive(
        doc: PDDocument,
        resources: PDResources?,
        level: CompressLevel,
        visitedStreams: HashSet<COSStream>,
        dedupByHash: HashMap<String, PDImageXObject>,
        depth: Int = 0
    ) {
        if (resources == null || depth > 5) return
        val names = try { resources.xObjectNames.toList() } catch (_: Throwable) { return }
        for (name in names) {
            val xobj = try { resources.getXObject(name) } catch (_: Throwable) { continue }
            when (xobj) {
                is PDFormXObject -> {
                    val cos = xobj.cosObject
                    if (visitedStreams.add(cos)) {
                        optimizeResourcesRecursive(doc, xobj.resources, level, visitedStreams, dedupByHash, depth + 1)
                    }
                }
                is PDImageXObject -> {
                    val cos = xobj.cosObject
                    // Skip tiny icons, stencil masks, or alpha-masked logos to preserve sharp transparency
                    if (xobj.isStencil || xobj.softMask != null) continue
                    val origLen = cos.length
                    if (origLen < 12 * 1024L) continue
                    if (!visitedStreams.add(cos)) continue

                    var rawBmp: Bitmap? = null
                    var scaledBmp: Bitmap? = null
                    var grayBmp: Bitmap? = null
                    try {
                        rawBmp = xobj.image ?: continue
                        val origW = rawBmp.width
                        val origH = rawBmp.height
                        if (origW < 64 || origH < 64) continue

                        val maxSide = max(origW, origH)
                        val targetBmp = if (maxSide > level.maxDimPx) {
                            val scale = level.maxDimPx.toFloat() / maxSide.toFloat()
                            val nw = (origW * scale).roundToInt().coerceAtLeast(1)
                            val nh = (origH * scale).roundToInt().coerceAtLeast(1)
                            scaledBmp = Bitmap.createScaledBitmap(rawBmp, nw, nh, true)
                            scaledBmp!!
                        } else {
                            rawBmp
                        }

                        val isGray = isNearlyGrayscale(targetBmp)
                        val encodeBmp = if (isGray) {
                            grayBmp = toGrayscaleBitmap(targetBmp, boostContrast = (level == CompressLevel.AGGRESSIVE))
                            grayBmp!!
                        } else {
                            targetBmp
                        }

                        val baos = ByteArrayOutputStream()
                        val effectiveQ = if (isGray) (level.jpegQuality - 6).coerceAtLeast(38) else level.jpegQuality
                        encodeBmp.compress(Bitmap.CompressFormat.JPEG, effectiveQ, baos)
                        val jpegBytes = baos.toByteArray()

                        // Strict size guard: only replace if at least 8% smaller than original stream
                        if (jpegBytes.size.toLong() < (origLen * 92L) / 100L) {
                            val digest = MessageDigest.getInstance("SHA-256").digest(jpegBytes)
                            val hash = digest.take(12).joinToString("") { "%02x".format(it) }
                            val replacement = dedupByHash.getOrPut(hash) {
                                PDImageXObject.createFromByteArray(doc, jpegBytes, name.name)
                            }
                            resources.put(name, replacement)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        grayBmp?.recycle()
                        scaledBmp?.recycle()
                        rawBmp?.recycle()
                    }
                }
            }
        }
    }

    suspend fun compressPdfUltra(
        context: Context,
        pdfPath: String,
        level: CompressLevel,
        outputName: String,
        onStatus: (stageText: String, progress: Float) -> Unit = { _, _ -> }
    ): CompressResult? = withContext(Dispatchers.IO) {
        val src = File(pdfPath)
        if (!src.exists()) return@withContext null
        val origBytes = src.length()
        if (origBytes <= 0L) return@withContext null
        ensurePdfBox(context)

        val workDir = exportsDir(context)
        val seq = tmpSeq.incrementAndGet()
        val pass1File = File(workDir, "cmp_p1_$seq.pdf")
        val pass2File = File(workDir, "cmp_p2_$seq.pdf")

        var pdDoc: PDDocument? = null
        var fitzDoc: FitzDocument? = null
        try {
            // PASS 1: PDFBox Content-Aware Image Optimization + Dedup + Invisible Bloat Stripping
            onStatus("Aşama 1/2: Görseller ve gömülü nesneler optimize ediliyor...", 0.05f)
            pdDoc = PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly())
            val totalPages = pdDoc.numberOfPages.coerceAtLeast(1)

            // Strip invisible Adobe Illustrator / Photoshop PieceInfo & XMP metadata bloat
            runCatching {
                pdDoc.documentCatalog.metadata = null
                pdDoc.documentCatalog.cosObject.removeItem(COSName.PIECE_INFO)
                pdDoc.documentCatalog.cosObject.removeItem(COSName.METADATA)
            }

            val visitedStreams = HashSet<COSStream>()
            val dedupByHash = HashMap<String, PDImageXObject>()
            for (i in 0 until pdDoc.numberOfPages) {
                coroutineContext.ensureActive()
                val page = pdDoc.getPage(i)
                runCatching {
                    page.cosObject.removeItem(COSName.PIECE_INFO)
                    page.cosObject.removeItem(COSName.THUMB)
                    page.cosObject.removeItem(COSName.METADATA)
                }
                optimizeResourcesRecursive(pdDoc, page.resources, level, visitedStreams, dedupByHash)
                val frac = 0.05f + 0.65f * ((i + 1).toFloat() / totalPages.toFloat())
                onStatus("Aşama 1/2: Sayfa ${i + 1}/$totalPages optimize edildi", frac)
            }
            pdDoc.save(pass1File)
            pdDoc.close()
            pdDoc = null

            // PASS 2: Native Artifex MuPDF C Engine (garbage=4 stream dedup + PDF 1.5 Object Streams + Flate)
            coroutineContext.ensureActive()
            onStatus("Aşama 2/2: MuPDF C motoru nesne akışlarını sıkıştırıyor...", 0.78f)
            var muPdfOk = false
            try {
                fitzDoc = FitzDocument.openDocument(pass1File.absolutePath)
                val pdfFitz = fitzDoc as? FitzPdfDocument
                if (pdfFitz != null) {
                    pdfFitz.save(
                        pass2File.absolutePath,
                        "garbage=4,deflate,compress,compress-images,compress-fonts,clean"
                    )
                    if (pass2File.exists() && pass2File.length() > 128L) {
                        muPdfOk = true
                    }
                }
            } catch (_: Throwable) {
                muPdfOk = false
            } finally {
                runCatching { fitzDoc?.destroy() }
                fitzDoc = null
            }

            // Pick the strictly smallest valid file (guaranteed never larger than original!)
            val candidates = mutableListOf<Pair<File, Boolean>>()
            if (muPdfOk && pass2File.exists() && pass2File.length() > 128L) {
                candidates.add(Pair(pass2File, true))
            }
            if (pass1File.exists() && pass1File.length() > 128L) {
                candidates.add(Pair(pass1File, false))
            }
            candidates.add(Pair(src, false))

            val best = candidates.minByOrNull { it.first.length() } ?: Pair(src, false)
            onStatus("Kaydediliyor...", 0.95f)

            val uri = savePdfToDownloads(context, outputName) { fos ->
                FileInputStream(best.first).use { fis ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                    }
                    fos.flush()
                }
            } ?: return@withContext null

            onStatus("Tamamlandı", 1f)
            CompressResult(
                uri = uri,
                originalBytes = origBytes,
                compressedBytes = best.first.length(),
                usedMuPdfEngine = best.second
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { fitzDoc?.destroy() }
            runCatching { pdDoc?.close() }
            if (pass1File.exists()) pass1File.delete()
            if (pass2File.exists()) pass2File.delete()
        }
    }

    fun sharePdf(context: Context, pdfPath: String, title: String) {
        val file = File(pdfPath)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "PDF Paylaş"))
    }

    fun printPdf(context: Context, pdfPath: String, title: String) {
        val file = File(pdfPath)
        if (!file.exists()) return
        val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("$title.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                if (cancellationSignal?.isCanceled == true) {
                                    callback.onWriteCancelled()
                                    return
                                }
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                            }
                            output.flush()
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Throwable) {
                    callback.onWriteFailed(e.message)
                }
            }
        }
        pm.print(title, adapter, null)
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(TR_LOCALE, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(TR_LOCALE, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
