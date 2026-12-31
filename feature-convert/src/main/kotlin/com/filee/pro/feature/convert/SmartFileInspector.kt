package com.filee.pro.feature.convert

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.filee.pro.core.common.text.PersianNumberFormatter
import com.filee.pro.core.formats.DetectionSource
import com.filee.pro.core.formats.FileValidityStatus
import com.filee.pro.core.formats.FileValidationReport
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.formats.FormatDetector
import com.filee.pro.core.formats.FormatRegistry
import com.filee.pro.core.storage.SafFileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

typealias ArchiveEntryInspector = suspend (File, FormatDescriptor) -> Result<List<ArchiveEntryItem>>

object SmartFileInspector {

    private const val DEEP_INSPECT_MAX_BYTES = 64L * 1024L * 1024L

    suspend fun inspectUri(
        context: Context,
        safFileManager: SafFileManager,
        uri: Uri,
        archiveEntryInspector: ArchiveEntryInspector? = null
    ): Result<InspectedFileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val meta = safFileManager.inspectUri(uri).getOrThrow()
            val displayName = meta.displayName
            val claimedExt = extractExtension(displayName)
            val mimeType = meta.mimeType
            val sizeBytes = meta.sizeBytes.coerceAtLeast(0L)

            val headerBytes = resolver.openInputStream(uri)?.use { stream ->
                FormatDetector.readHeader(stream)
            } ?: ByteArray(0)

            val initialDetected = meta.detectedFormat
            val needsDeepTempCopy = sizeBytes in 1L..DEEP_INSPECT_MAX_BYTES && (
                initialDetected?.category == FormatCategory.ARCHIVE ||
                    initialDetected?.id in setOf("PDF", "DOCX", "XLSX", "PPTX", "EPUB", "CBZ", "JAR") ||
                    claimedExt.lowercase(Locale.US) in setOf("zip", "pdf", "cbz", "jar", "docx", "xlsx", "pptx", "epub", "tar", "gz", "tgz", "7z")
                )

            var tempInspectFile: File? = null
            try {
                if (needsDeepTempCopy) {
                    val tempFile = File.createTempFile("inspect_", "_${SafFileManager.sanitizeFileName(displayName)}", context.cacheDir)
                    val copied = runCatching {
                        resolver.openInputStream(uri)?.use { inp ->
                            tempFile.outputStream().use { out -> inp.copyTo(out) }
                        }
                    }
                    if (copied.isSuccess && tempFile.exists()) {
                        tempInspectFile = tempFile
                    } else {
                        tempFile.delete()
                    }
                }

                val report = FormatDetector.analyzeStructure(
                    fileName = displayName,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    headerBytes = headerBytes,
                    localFileForDeepCheck = tempInspectFile
                )

                val effectiveFormat = report.detectedFormat
                val specs = mutableListOf<FileSpecEntry>()
                specs.add(FileSpecEntry("نام فایل", displayName))
                if (claimedExt.isNotBlank()) {
                    specs.add(FileSpecEntry("پسوند نام فایل", claimedExt.uppercase(Locale.US)))
                }
                specs.add(
                    FileSpecEntry(
                        "حجم",
                        if (sizeBytes > 0L) PersianNumberFormatter.formatFileSize(sizeBytes) else "۰ بایت (خالی)"
                    )
                )
                if (!mimeType.isNullOrBlank()) {
                    specs.add(FileSpecEntry("نوع ثبت‌شده (MIME)", mimeType))
                }
                specs.add(
                    FileSpecEntry(
                        "نوع واقعی فایل",
                        effectiveFormat?.let { "${it.displayNameFa} (${it.id})" } ?: "نامشخص یا نامعتبر"
                    )
                )
                specs.add(FileSpecEntry("بررسی امضای فایل", report.magicSignatureSummaryFa))

                var archiveEntries: List<ArchiveEntryItem> = emptyList()
                var archiveError: String? = null

                if (report.isProcessable && effectiveFormat != null) {
                    when {
                        effectiveFormat.category == FormatCategory.IMAGE && effectiveFormat.id != "SVG" -> {
                            extractImageSpecs(context, uri, specs)
                        }
                        effectiveFormat.id == "PDF" -> {
                            extractPdfSpecs(context, uri, headerBytes, specs)
                        }
                        effectiveFormat.category == FormatCategory.VIDEO -> {
                            extractMediaSpecs(context, uri, isVideo = true, specs = specs)
                        }
                        effectiveFormat.category == FormatCategory.AUDIO -> {
                            extractMediaSpecs(context, uri, isVideo = false, specs = specs)
                        }
                        effectiveFormat.id in setOf("ZIP", "CBZ", "JAR", "TAR", "TAR_GZ", "GZ", "TAR_BZ2", "TAR_XZ", "SEVEN_Z") -> {
                            val fileForArchive = tempInspectFile
                            if (fileForArchive != null) {
                                val listed = if (archiveEntryInspector != null) {
                                    archiveEntryInspector(fileForArchive, effectiveFormat)
                                } else {
                                    listZipFallback(fileForArchive, effectiveFormat)
                                }
                                listed.fold(
                                    onSuccess = { list ->
                                        archiveEntries = list
                                        val fileOnlyCount = list.count { !it.isDirectory }
                                        specs.add(
                                            FileSpecEntry(
                                                "تعداد فایل‌های داخل بایگانی",
                                                "${PersianNumberFormatter.formatInteger(fileOnlyCount.toLong())} فایل"
                                            )
                                        )
                                    },
                                    onFailure = { err ->
                                        archiveError = err.message ?: "خواندن فهرست فایل‌های داخل بایگانی ناموفق بود."
                                    }
                                )
                            }
                        }
                    }
                }

                // If archive entry inspection revealed an unreadable corrupt archive stream, update report honestly
                val finalReport = if (archiveError != null && effectiveFormat?.category == FormatCategory.ARCHIVE) {
                    FileValidationReport(
                        claimedFormat = report.claimedFormat,
                        mimeFormat = report.mimeFormat,
                        detectedFormat = report.detectedFormat,
                        detectionSource = DetectionSource.UNKNOWN,
                        validity = FileValidityStatus.CORRUPT_OR_INVALID,
                        hasExtensionMismatch = report.hasExtensionMismatch,
                        isProcessable = false,
                        magicSignatureSummaryFa = "بایگانی آسیب‌دیده",
                        diagnosticMessageFa = archiveError
                    )
                } else {
                    report
                }

                InspectedFileItem(
                    uri = uri,
                    displayName = displayName,
                    claimedExtension = claimedExt,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    validation = finalReport,
                    specs = specs,
                    archiveEntries = archiveEntries,
                    archiveInspectErrorFa = archiveError
                )
            } finally {
                tempInspectFile?.delete()
            }
        }
    }

    private fun extractImageSpecs(
        context: Context,
        uri: Uri,
        specs: MutableList<FileSpecEntry>
    ) {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                val w = PersianNumberFormatter.formatInteger(opts.outWidth.toLong())
                val h = PersianNumberFormatter.formatInteger(opts.outHeight.toLong())
                specs.add(FileSpecEntry("ابعاد تصویر", "$w × $h پیکسل"))
            }
        }
    }

    private fun extractPdfSpecs(
        context: Context,
        uri: Uri,
        headerBytes: ByteArray,
        specs: MutableList<FileSpecEntry>
    ) {
        val headerStr = String(headerBytes, Charsets.ISO_8859_1)
        val ver = Regex("""%PDF-(\d\.\d)""").find(headerStr)?.groupValues?.getOrNull(1)
        if (!ver.isNullOrBlank()) {
            specs.add(FileSpecEntry("نسخه استاندارد PDF", PersianNumberFormatter.formatVersion(ver)))
        }
        runCatching {
            val pfd: ParcelFileDescriptor? = context.contentResolver.openFileDescriptor(uri, "r")
            pfd?.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val count = renderer.pageCount
                    if (count > 0) {
                        specs.add(
                            FileSpecEntry(
                                "تعداد صفحات",
                                "${PersianNumberFormatter.formatInteger(count.toLong())} صفحه"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun extractMediaSpecs(
        context: Context,
        uri: Uri,
        isVideo: Boolean,
        specs: MutableList<FileSpecEntry>
    ) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            if (durationMs != null && durationMs > 0L) {
                specs.add(FileSpecEntry("مدت زمان", formatDurationFa(durationMs)))
            }
            if (isVideo) {
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (width != null && height != null && width > 0 && height > 0) {
                    val w = PersianNumberFormatter.formatInteger(width.toLong())
                    val h = PersianNumberFormatter.formatInteger(height.toLong())
                    specs.add(FileSpecEntry("وضوح ویدیو", "$w × $h"))
                }
            }
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            if (bitrateBps != null && bitrateBps > 0L) {
                val kbps = (bitrateBps / 1000L).coerceAtLeast(1L)
                specs.add(
                    FileSpecEntry(
                        "نرخ بیت فعلی",
                        "${PersianNumberFormatter.formatInteger(kbps)} kbps"
                    )
                )
            }
        } catch (_: Throwable) {
            // Device codecs or mocked Uri may not expose retriever metadata in unit tests
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun listZipFallback(file: File, format: FormatDescriptor): Result<List<ArchiveEntryItem>> = runCatching {
        if (format.id in setOf("ZIP", "CBZ", "JAR")) {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().take(500).map { entry ->
                    ArchiveEntryItem(
                        path = entry.name,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        isDirectory = entry.isDirectory
                    )
                }.toList()
            }
        } else {
            emptyList()
        }
    }

    private fun formatDurationFa(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        val raw = if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
        return PersianNumberFormatter.toPersianDigits(raw)
    }

    private fun extractExtension(name: String): String {
        val lower = name.lowercase(Locale.US)
        return when {
            lower.endsWith(".tar.gz") -> "tar.gz"
            lower.endsWith(".tar.bz2") -> "tar.bz2"
            lower.endsWith(".tar.xz") -> "tar.xz"
            name.contains('.') -> name.substringAfterLast('.', "")
            else -> ""
        }
    }
}
