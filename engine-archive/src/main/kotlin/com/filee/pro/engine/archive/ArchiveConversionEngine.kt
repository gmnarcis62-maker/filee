package com.filee.pro.engine.archive

import com.filee.pro.core.engineapi.ArchiveOperation
import com.filee.pro.core.engineapi.ConversionEngine
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.ConversionOutputArtifact
import com.filee.pro.core.engineapi.ConversionProgress
import com.filee.pro.core.engineapi.ConversionRequest
import com.filee.pro.core.engineapi.ConversionResult
import com.filee.pro.core.engineapi.EngineDescriptor
import com.filee.pro.core.engineapi.EngineRuntimeStatus
import com.filee.pro.core.formats.EngineIds
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.formats.FormatDetector
import com.filee.pro.core.storage.SafFileManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveException
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.ArchiveOutputStream
import org.apache.commons.compress.archivers.jar.JarArchiveOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.UnsupportedZipFeatureException
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile as CommonsZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipException

data class ArchiveEntrySummary(
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

class ArchiveConversionEngine : ConversionEngine {

    internal var maxExtractedBytes: Long = MAX_EXTRACTED_BYTES

    private val readableArchives = setOf("ZIP", "TAR", "TAR_GZ", "GZ", "TAR_BZ2", "TAR_XZ", "JAR", "CBZ", "SEVEN_Z")
    private val writableArchives = setOf("ZIP", "TAR", "TAR_GZ", "GZ", "TAR_BZ2", "TAR_XZ", "JAR", "CBZ")

    override val descriptor: EngineDescriptor = EngineDescriptor(
        id = EngineIds.ARCHIVE,
        nameFa = "موتور بایگانی و فشرده‌سازی",
        descriptionFa = "ایجاد، استخراج، بررسی محتوا و تبدیل امن بین ZIP، TAR، TAR.GZ، TAR.BZ2، TAR.XZ، JAR، CBZ و استخراج 7Z",
        categories = listOf(FormatCategory.ARCHIVE, FormatCategory.PACKAGE_DISK),
        libraryName = "Apache Commons Compress + Tukaani XZ",
        libraryVersion = "1.27.1 + XZ 1.10",
        licenseSpdx = "Apache-2.0",
        status = EngineRuntimeStatus.READY,
        supportedInputFormats = readableArchives.toList(),
        supportedOutputFormats = writableArchives.toList(),
        limitationsFa = "فرمت اختصاصی RAR و ساخت فایل جدید 7Z پشتیبانی نمی‌شوند (استخراج 7Z فعال است)."
    )

    override fun supports(
        input: FormatDescriptor,
        target: FormatDescriptor,
        options: ConversionOptions
    ): Boolean {
        if (options.archiveOperation == ArchiveOperation.CREATE_ARCHIVE) {
            return target.id in writableArchives
        }
        return input.id in readableArchives && target.id in writableArchives
    }

    suspend fun inspectArchiveEntries(
        archiveFile: File,
        format: FormatDescriptor
    ): Result<List<ArchiveEntrySummary>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() <= 0L) {
                throw IOException("فایل بایگانی خالی است یا روی حافظه یافت نشد.")
            }

            val entries = mutableListOf<ArchiveEntrySummary>()
            when (format.id) {
                "ZIP", "CBZ", "JAR" -> {
                    CommonsZipFile.builder().setFile(archiveFile).get().use { zipFile ->
                        val enumEntries = zipFile.entries
                        while (enumEntries.hasMoreElements()) {
                            currentCoroutineContext().ensureActive()
                            val entry = enumEntries.nextElement()
                            entries.add(
                                ArchiveEntrySummary(
                                    path = entry.name,
                                    sizeBytes = entry.size.coerceAtLeast(0L),
                                    isDirectory = entry.isDirectory
                                )
                            )
                            if (entries.size >= MAX_LIST_ENTRIES) break
                        }
                    }
                }

                "SEVEN_Z" -> {
                    SevenZFile.builder().setFile(archiveFile).get().use { sevenZ ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val entry = sevenZ.nextEntry ?: break
                            entries.add(
                                ArchiveEntrySummary(
                                    path = entry.name,
                                    sizeBytes = entry.size.coerceAtLeast(0L),
                                    isDirectory = entry.isDirectory
                                )
                            )
                            if (entries.size >= MAX_LIST_ENTRIES) break
                        }
                    }
                }

                "GZ" -> {
                    // Validate gzip stream header/integrity cleanly
                    GzipCompressorInputStream(BufferedInputStream(archiveFile.inputStream())).use { gz ->
                        val buf = ByteArray(1024)
                        var size = 0L
                        while (size < 64L * 1024L * 1024L) {
                            val r = gz.read(buf)
                            if (r <= 0) break
                            size += r
                        }
                        entries.add(
                            ArchiveEntrySummary(
                                path = archiveFile.name.removeSuffix(".gz").ifBlank { "data" },
                                sizeBytes = size,
                                isDirectory = false
                            )
                        )
                    }
                }

                "TAR", "TAR_GZ", "TAR_BZ2", "TAR_XZ" -> {
                    openTarStream(archiveFile, format).use { tarIn ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val entry = tarIn.nextEntry ?: break
                            entries.add(
                                ArchiveEntrySummary(
                                    path = entry.name,
                                    sizeBytes = entry.size.coerceAtLeast(0L),
                                    isDirectory = entry.isDirectory
                                )
                            )
                            if (entries.size >= MAX_LIST_ENTRIES) break
                        }
                    }
                }

                else -> throw IOException("نمایش فهرست برای فرمت ${format.id} پشتیبانی نمی‌شود.")
            }

            entries
        }.recoverCatching { t ->
            throw IOException(mapArchiveErrorMessage(t), t)
        }
    }

    override suspend fun convert(
        request: ConversionRequest,
        onProgress: suspend (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            if (request.inputs.isEmpty()) {
                return@withContext ConversionResult.Failure("NO_INPUT", "هیچ فایلی برای بایگانی انتخاب نشده است.")
            }
            val target = request.targetFormat
            val firstInput = request.inputs.first()

            // Multi-file packing OR explicit CREATE_ARCHIVE
            if (request.inputs.size > 1 ||
                request.options.archiveOperation == ArchiveOperation.CREATE_ARCHIVE ||
                firstInput.format.id !in readableArchives
            ) {
                return@withContext createArchiveFromFiles(request, onProgress, startMs)
            }

            // Explicit EXTRACT_ARCHIVE -> extracts entries cleanly as independent artifacts
            if (request.options.archiveOperation == ArchiveOperation.EXTRACT_ARCHIVE) {
                return@withContext extractArchiveToArtifacts(firstInput.file, firstInput.format, request, onProgress, startMs)
            }

            // GZ single-file recompression/copy
            if (firstInput.format.id == "GZ" && target.id == "GZ") {
                val outFile = File(request.outputDir, "${request.outputBaseName}.gz")
                firstInput.file.copyTo(outFile, overwrite = true)
                return@withContext singleSuccess(outFile, target, startMs, "فایل GZIP بازبینی و ذخیره شد.")
            }

            // Extract archive safely to staging dir, then re-pack into target archive format
            val stageDir = File(request.outputDir, "_archive_stage_${System.nanoTime()}").apply { mkdirs() }
            try {
                onProgress(ConversionProgress(15, "در حال بررسی و استخراج محتوای فایل فشرده..."))
                val extractedCount = extractArchiveSafely(firstInput.file, firstInput.format, stageDir)
                if (extractedCount == 0) {
                    return@withContext ConversionResult.Failure(
                        "EMPTY_ARCHIVE",
                        "بایگانی ورودی خالی است یا فایل قابل استخراجی ندارد."
                    )
                }

                onProgress(ConversionProgress(60, "در حال ساخت بایگانی با فرمت ${target.id}..."))
                val outFile = File(request.outputDir, "${request.outputBaseName}.${target.extension}")
                val level = request.options.compressionLevel.coerceIn(1, 9)
                packDirectoryToArchive(stageDir, target, outFile, level)

                onProgress(ConversionProgress(100, "تبدیل بایگانی کامل شد"))
                return@withContext singleSuccess(
                    outFile,
                    target,
                    startMs,
                    "$extractedCount فایل به فرمت ${target.id} تبدیل و بسته‌بندی شد."
                )
            } finally {
                stageDir.deleteRecursively()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ConversionResult.Failure(
                errorCode = "ARCHIVE_ERROR",
                messageFa = mapArchiveErrorMessage(t),
                cause = t
            )
        }
    }

    private suspend fun createArchiveFromFiles(
        request: ConversionRequest,
        onProgress: suspend (ConversionProgress) -> Unit,
        startMs: Long
    ): ConversionResult {
        val target = request.targetFormat
        if (target.id == "GZ" && request.inputs.size > 1) {
            return ConversionResult.Failure(
                "GZ_SINGLE_FILE_ONLY",
                "فرمت GZ فقط برای فشرده‌سازی یک فایل است. برای بسته‌بندی چند فایل، فرمت ZIP یا TAR.GZ را انتخاب کنید."
            )
        }

        val validInputs = request.inputs.filter { it.file.exists() && it.file.isFile }
        if (validInputs.isEmpty()) {
            return ConversionResult.Failure("NO_READABLE_INPUT", "فایل ورودی معتبری برای فشرده‌سازی یافت نشد.")
        }

        val stageDir = File(request.outputDir, "_pack_stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            validInputs.forEachIndexed { idx, input ->
                currentCoroutineContext().ensureActive()
                onProgress(
                    ConversionProgress(
                        percent = ((idx * 45) / validInputs.size).coerceIn(5, 45),
                        stageFa = "آماده‌سازی فایل ${idx + 1} از ${validInputs.size}..."
                    )
                )
                val dest = SafFileManager.uniqueFileInDir(
                    stageDir,
                    SafFileManager.sanitizeFileName(input.displayName)
                )
                input.file.copyTo(dest, overwrite = true)
            }

            onProgress(ConversionProgress(65, "در حال ساخت فایل فشرده ${target.id}..."))
            val outFile = File(request.outputDir, "${request.outputBaseName}.${target.extension}")
            val level = request.options.compressionLevel.coerceIn(1, 9)
            if (target.id == "GZ") {
                val singleFile = stageDir.listFiles()?.firstOrNull()
                    ?: return ConversionResult.Failure("EMPTY_INPUT", "فایلی برای فشرده‌سازی GZ یافت نشد.")
                val gzParams = GzipParameters().apply { compressionLevel = level }
                GzipCompressorOutputStream(BufferedOutputStream(outFile.outputStream()), gzParams).use { gzOut ->
                    singleFile.inputStream().use { it.copyTo(gzOut) }
                }
            } else {
                packDirectoryToArchive(stageDir, target, outFile, level)
            }

            if (!outFile.exists() || outFile.length() <= 0L) {
                return ConversionResult.Failure("ARCHIVE_WRITE_EMPTY", "فایل فشرده خروجی ایجاد نشد یا خالی است.")
            }

            onProgress(ConversionProgress(100, "بایگانی با موفقیت ساخته شد"))
            return singleSuccess(
                outFile,
                target,
                startMs,
                "${validInputs.size} فایل در بایگانی ${target.id} بسته‌بندی شد."
            )
        } finally {
            stageDir.deleteRecursively()
        }
    }

    private suspend fun extractArchiveToArtifacts(
        archiveFile: File,
        format: FormatDescriptor,
        request: ConversionRequest,
        onProgress: suspend (ConversionProgress) -> Unit,
        startMs: Long
    ): ConversionResult {
        val extractDir = File(request.outputDir, "extracted").apply { mkdirs() }
        onProgress(ConversionProgress(30, "در حال استخراج امن فایل‌ها..."))
        val count = extractArchiveSafely(archiveFile, format, extractDir)
        if (count == 0) {
            return ConversionResult.Failure("EMPTY_ARCHIVE", "هیچ فایلی درون این بایگانی یافت نشد.")
        }
        val files = extractDir.walkTopDown().filter { it.isFile }.toList()
        if (files.isEmpty()) {
            return ConversionResult.Failure("EMPTY_ARCHIVE", "بایگانی فقط شامل پوشه‌های خالی است و فایلی برای استخراج ندارد.")
        }
        val fallbackTxt = com.filee.pro.core.formats.FormatRegistry.findById("TXT") ?: request.targetFormat
        val artifacts = files.map { f ->
            val fmt = FormatDetector.detectFile(f).format ?: fallbackTxt
            ConversionOutputArtifact(
                file = f,
                displayName = f.name,
                format = fmt,
                sizeBytes = f.length(),
                mimeType = fmt.primaryMimeType
            )
        }
        onProgress(ConversionProgress(100, "استخراج کامل شد"))
        return ConversionResult.Success(
            artifacts = artifacts,
            engineId = descriptor.id,
            durationMs = System.currentTimeMillis() - startMs,
            summaryFa = "${artifacts.size} فایل با موفقیت از بایگانی استخراج شد."
        )
    }

    private suspend fun extractArchiveSafely(
        archiveFile: File,
        format: FormatDescriptor,
        destDir: File
    ): Int {
        if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() <= 0L) {
            throw IOException("فایل بایگانی خالی است یا قابل خواندن نیست.")
        }

        val canonicalRoot = destDir.canonicalPath + File.separator
        var fileCount = 0
        var totalExtractedBytes = 0L

        if (format.id == "GZ") {
            val innerName = SafFileManager.sanitizeFileName(
                archiveFile.name.removeSuffix(".gz").ifBlank { "extracted_data" }
            )
            val target = safeResolveOutputFile(destDir, canonicalRoot, innerName)
            GzipCompressorInputStream(BufferedInputStream(archiveFile.inputStream())).use { gzIn ->
                target.outputStream().use { out ->
                    totalExtractedBytes += copyWithByteLimit(gzIn, out, maxExtractedBytes - totalExtractedBytes)
                }
            }
            return 1
        }

        if (format.id in setOf("ZIP", "CBZ", "JAR")) {
            // Always use seekable ZipFile for ZIP containers instead of sequential ZipArchiveInputStream
            // to avoid `Unexpected record signature: 0x0` errors and inspect the central directory reliably.
            CommonsZipFile.builder().setFile(archiveFile).get().use { zipFile ->
                val entriesEnum = zipFile.entries
                while (entriesEnum.hasMoreElements()) {
                    currentCoroutineContext().ensureActive()
                    val entry = entriesEnum.nextElement()
                    if (entry.isDirectory) continue
                    if (entry.generalPurposeBit.usesEncryption()) {
                        throw UnsupportedZipFeatureException(
                            UnsupportedZipFeatureException.Feature.ENCRYPTION,
                            entry
                        )
                    }
                    if (!zipFile.canReadEntryData(entry)) {
                        throw UnsupportedZipFeatureException(
                            UnsupportedZipFeatureException.Feature.METHOD,
                            entry
                        )
                    }
                    fileCount++
                    if (fileCount > MAX_ARCHIVE_ENTRIES) {
                        throw IOException("تعداد فایل‌های داخل بایگانی از حد مجاز امنیتی بیشتر است.")
                    }
                    val target = uniqueTarget(safeResolveOutputFile(destDir, canonicalRoot, entry.name))
                    target.parentFile?.mkdirs()
                    zipFile.getInputStream(entry).use { entryIn ->
                        target.outputStream().use { out ->
                            totalExtractedBytes += copyWithByteLimit(
                                entryIn,
                                out,
                                maxExtractedBytes - totalExtractedBytes
                            )
                        }
                    }
                }
            }
            return fileCount
        }

        if (format.id == "SEVEN_Z") {
            SevenZFile.builder().setFile(archiveFile).get().use { sevenZ ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = sevenZ.nextEntry ?: break
                    if (entry.isDirectory) continue
                    fileCount++
                    if (fileCount > MAX_ARCHIVE_ENTRIES) {
                        throw IOException("تعداد فایل‌های داخل بایگانی از حد مجاز امنیتی بیشتر است.")
                    }
                    val target = uniqueTarget(safeResolveOutputFile(destDir, canonicalRoot, entry.name))
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = sevenZ.read(buf)
                            if (read <= 0) break
                            totalExtractedBytes += read
                            if (totalExtractedBytes > maxExtractedBytes) {
                                throw IOException("حجم استخراج‌شده از بایگانی از حد مجاز امنیتی فراتر رفت.")
                            }
                            out.write(buf, 0, read)
                        }
                    }
                }
            }
            return fileCount
        }

        openTarStream(archiveFile, format).use { archiveIn ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry: ArchiveEntry = archiveIn.nextEntry ?: break
                if (entry.isDirectory) continue
                fileCount++
                if (fileCount > MAX_ARCHIVE_ENTRIES) {
                    throw IOException("تعداد فایل‌های داخل بایگانی از حد مجاز امنیتی بیشتر است.")
                }
                val target = uniqueTarget(safeResolveOutputFile(destDir, canonicalRoot, entry.name))
                target.parentFile?.mkdirs()
                target.outputStream().use { out ->
                    totalExtractedBytes += copyWithByteLimit(archiveIn, out, maxExtractedBytes - totalExtractedBytes)
                }
            }
        }
        return fileCount
    }

    private suspend fun copyWithByteLimit(
        input: InputStream,
        output: OutputStream,
        remainingBytes: Long
    ): Long {
        val buf = ByteArray(32 * 1024)
        var copied = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buf)
            if (read <= 0) break
            copied += read
            if (copied > remainingBytes) {
                throw IOException("حجم استخراج‌شده از بایگانی از حد مجاز امنیتی فراتر رفت.")
            }
            output.write(buf, 0, read)
        }
        return copied
    }

    private suspend fun packDirectoryToArchive(
        sourceDir: File,
        targetFormat: FormatDescriptor,
        outFile: File,
        compressionLevel: Int
    ) {
        val files = sourceDir.walkTopDown().filter { it.isFile }.toList()
        if (files.isEmpty()) {
            throw IOException("هیچ فایلی برای بسته‌بندی وجود ندارد.")
        }
        if (targetFormat.id == "GZ") {
            if (files.size > 1) {
                throw IOException("فرمت GZ فقط یک فایل را نگه می‌دارد؛ برای این بایگانی ZIP یا TAR.GZ را انتخاب کنید.")
            }
            val first = files.first()
            val gzParams = GzipParameters().apply { this.compressionLevel = compressionLevel }
            GzipCompressorOutputStream(BufferedOutputStream(outFile.outputStream()), gzParams).use { gzOut ->
                first.inputStream().use { it.copyTo(gzOut) }
            }
            return
        }

        openArchiveOutputStream(outFile, targetFormat, compressionLevel).use { archiveOut ->
            for (file in files) {
                currentCoroutineContext().ensureActive()
                val relPath = file.relativeTo(sourceDir).invariantSeparatorsPath
                val entry = createEntry(archiveOut, file, relPath)
                archiveOut.putArchiveEntry(entry)
                file.inputStream().use { it.copyTo(archiveOut) }
                archiveOut.closeArchiveEntry()
            }
            archiveOut.finish()
        }
    }

    private fun openTarStream(file: File, format: FormatDescriptor): ArchiveInputStream<*> {
        val buffered = BufferedInputStream(file.inputStream())
        return when (format.id) {
            "TAR" -> TarArchiveInputStream(buffered, "UTF-8")
            "TAR_GZ" -> TarArchiveInputStream(GzipCompressorInputStream(buffered), "UTF-8")
            "TAR_BZ2" -> TarArchiveInputStream(BZip2CompressorInputStream(buffered), "UTF-8")
            "TAR_XZ" -> TarArchiveInputStream(XZCompressorInputStream(buffered), "UTF-8")
            else -> throw IOException("فرمت بایگانی ورودی (${format.id}) پشتیبانی نمی‌شود.")
        }
    }

    private fun openArchiveOutputStream(
        file: File,
        format: FormatDescriptor,
        compressionLevel: Int
    ): ArchiveOutputStream<ArchiveEntry> {
        val buffered = BufferedOutputStream(file.outputStream())
        val level = compressionLevel.coerceIn(1, 9)
        @Suppress("UNCHECKED_CAST")
        return when (format.id) {
            "ZIP", "CBZ" -> ZipArchiveOutputStream(buffered).apply {
                setLevel(level)
                setEncoding("UTF-8")
                setUseLanguageEncodingFlag(true)
                setFallbackToUTF8(true)
                setCreateUnicodeExtraFields(ZipArchiveOutputStream.UnicodeExtraFieldPolicy.ALWAYS)
            }
            "JAR" -> JarArchiveOutputStream(buffered).apply {
                setLevel(level)
                setEncoding("UTF-8")
                setUseLanguageEncodingFlag(true)
                setFallbackToUTF8(true)
            }
            "TAR" -> TarArchiveOutputStream(buffered, "UTF-8").apply {
                setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            }
            "TAR_GZ" -> {
                val gzParams = GzipParameters().apply { this.compressionLevel = level }
                TarArchiveOutputStream(GzipCompressorOutputStream(buffered, gzParams), "UTF-8").apply {
                    setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                }
            }
            "TAR_BZ2" -> TarArchiveOutputStream(BZip2CompressorOutputStream(buffered), "UTF-8").apply {
                setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            }
            "TAR_XZ" -> TarArchiveOutputStream(XZCompressorOutputStream(buffered), "UTF-8").apply {
                setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            }
            else -> throw IOException("فرمت بایگانی خروجی (${format.id}) پشتیبانی نمی‌شود.")
        } as ArchiveOutputStream<ArchiveEntry>
    }

    private fun createEntry(
        archiveOut: ArchiveOutputStream<ArchiveEntry>,
        file: File,
        entryName: String
    ): ArchiveEntry {
        return when (archiveOut) {
            is TarArchiveOutputStream -> TarArchiveEntry(file, entryName)
            is JarArchiveOutputStream -> ZipArchiveEntry(file, entryName)
            is ZipArchiveOutputStream -> ZipArchiveEntry(file, entryName)
            else -> archiveOut.createArchiveEntry(file, entryName)
        }
    }

    /** ورودی‌های هم‌نام داخل بایگانی نباید یکدیگر را بازنویسی کنند. */
    private fun uniqueTarget(target: File): File {
        val parent = target.parentFile ?: return target
        return if (target.exists()) SafFileManager.uniqueFileInDir(parent, target.name) else target
    }

    private fun safeResolveOutputFile(destDir: File, canonicalRoot: String, rawEntryName: String): File {
        val cleanName = rawEntryName.replace('\\', '/').trimStart('/')
        val candidate = File(destDir, cleanName)
        val canonicalPath = candidate.canonicalPath
        if (!canonicalPath.startsWith(canonicalRoot)) {
            throw SecurityException("تلاش مشکوک برای پیمایش مسیر خارج از پوشه مقصد مسدود شد.")
        }
        return candidate
    }

    private fun singleSuccess(
        outFile: File,
        target: FormatDescriptor,
        startMs: Long,
        summaryFa: String
    ): ConversionResult.Success = ConversionResult.Success(
        artifacts = listOf(
            ConversionOutputArtifact(
                file = outFile,
                displayName = outFile.name,
                format = target,
                sizeBytes = outFile.length(),
                mimeType = target.primaryMimeType
            )
        ),
        engineId = descriptor.id,
        durationMs = System.currentTimeMillis() - startMs,
        summaryFa = summaryFa
    )

    private fun mapArchiveErrorMessage(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            t is PasswordRequiredException ||
                t is UnsupportedZipFeatureException ||
                msg.contains("password", ignoreCase = true) ||
                msg.contains("encrypted", ignoreCase = true) ||
                msg.contains("encryption", ignoreCase = true) ->
                "این فایل فشرده رمزگذاری شده است و باز کردن بایگانی‌های دارای رمز عبور به‌صورت آفلاین پشتیبانی نمی‌شود."

            msg.contains("Unexpected record signature", ignoreCase = true) ||
                msg.contains("Central Directory", ignoreCase = true) ||
                msg.contains("end of central directory", ignoreCase = true) ||
                msg.contains("not a zip archive", ignoreCase = true) ||
                msg.contains("Gzip-compressed format", ignoreCase = true) ||
                t is ZipException ||
                t is EOFException ||
                t is ArchiveException ->
                "این فایل فشرده خراب، ناقص یا با فرمت اشتباه ذخیره شده است و ساختار معتبری برای استخراج ندارد."

            t is SecurityException || msg.contains("Zip-Slip", ignoreCase = true) ->
                "فایل فشرده شامل مسیرهای ناامن بود و به‌دلیل حفاظت امنیتی مسدود شد."

            msg.contains("فایل") || msg.contains("بایگانی") || msg.contains("فرمت") ->
                msg

            else ->
                "امکان پردازش این فایل فشرده وجود ندارد؛ از سالم بودن فایل مطمئن شوید."
        }
    }

    companion object {
        private const val MAX_ARCHIVE_ENTRIES = 5000
        private const val MAX_LIST_ENTRIES = 1000
        private const val MAX_EXTRACTED_BYTES = 512L * 1024L * 1024L
    }
}
