package com.filee.pro.core.conversion

import android.net.Uri
import com.filee.pro.core.domain.conversion.ConversionHistoryEntry
import com.filee.pro.core.domain.conversion.ConversionJob
import com.filee.pro.core.domain.conversion.ConversionQueueRepository
import com.filee.pro.core.domain.conversion.HistoryRepository
import com.filee.pro.core.domain.conversion.JobStatus
import com.filee.pro.core.domain.conversion.RecentFileEntry
import com.filee.pro.core.domain.conversion.RecentFilesRepository
import com.filee.pro.core.engineapi.ConversionInputFile
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.ConversionOutputArtifact
import com.filee.pro.core.engineapi.ConversionRequest
import com.filee.pro.core.engineapi.ConversionResult
import com.filee.pro.core.engineapi.EngineRegistry
import com.filee.pro.core.engineapi.PdfOperation
import com.filee.pro.core.engineapi.ArchiveOperation
import com.filee.pro.core.formats.ConversionRoutePlanner
import com.filee.pro.core.formats.ConversionStep
import com.filee.pro.core.formats.EngineIds
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.formats.FormatDetector
import com.filee.pro.core.formats.FormatRegistry
import com.filee.pro.core.formats.RoutePlanResult
import com.filee.pro.core.storage.SafFileManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ConversionCoordinator(
    private val safFileManager: SafFileManager,
    private val engineRegistry: EngineRegistry,
    private val queueRepository: ConversionQueueRepository,
    private val historyRepository: HistoryRepository,
    private val recentFilesRepository: RecentFilesRepository,
    private val maxConcurrentJobs: Int = 2,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val concurrencyGate = Semaphore(maxConcurrentJobs.coerceAtLeast(1))
    private val activeJobs = ConcurrentHashMap<String, Job>()

    suspend fun enqueueAndStart(
        uris: List<Uri>,
        targetFormat: FormatDescriptor,
        options: ConversionOptions = ConversionOptions(),
        overrideSourceFormat: FormatDescriptor? = null,
        combineMultipleInputsIntoSingleJob: Boolean = false
    ): List<ConversionJob> {
        if (uris.isEmpty()) return emptyList()
        safFileManager.cleanupStaleWorkDirs()

        val batchId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val optionsJson = options.toJsonString()
        val jobsToEnqueue = mutableListOf<ConversionJob>()

        val inspected = uris.map { uri ->
            safFileManager.takePersistableReadPermissionIfPossible(uri)
            val meta = safFileManager.inspectUri(uri).getOrNull()
            val resolvedFormat = overrideSourceFormat ?: meta?.detectedFormat
            if (meta != null && resolvedFormat != null) {
                recentFilesRepository.recordRecent(
                    RecentFileEntry(
                        uriString = uri.toString(),
                        displayName = meta.displayName,
                        formatId = resolvedFormat.id,
                        sizeBytes = meta.sizeBytes.coerceAtLeast(0L),
                        lastUsedEpochMs = now
                    )
                )
            }
            Triple(uri, meta, resolvedFormat)
        }

        val isMultiInputSingleJob = combineMultipleInputsIntoSingleJob ||
            (uris.size > 1 && (
                options.pdfOperation == PdfOperation.MERGE ||
                    options.archiveOperation == ArchiveOperation.CREATE_ARCHIVE ||
                    (targetFormat.id == "PDF" && inspected.all { it.third?.id in setOf("JPG", "PNG", "WEBP", "BMP", "PDF") })
                ))

        if (isMultiInputSingleJob) {
            val firstFormat = inspected.firstNotNullOfOrNull { it.third } ?: FormatRegistry.findById("PNG")!!
            val totalSize = inspected.sumOf { it.second?.sizeBytes?.coerceAtLeast(0L) ?: 0L }
            val firstName = inspected.firstOrNull()?.second?.displayName ?: "batch_file"
            val combinedName = if (uris.size > 1) {
                "${SafFileManager.stripKnownExtensions(firstName)} (+${uris.size - 1})"
            } else {
                firstName
            }
            jobsToEnqueue.add(
                ConversionJob(
                    id = UUID.randomUUID().toString(),
                    batchId = batchId,
                    inputUris = uris.map { it.toString() },
                    inputName = combinedName,
                    inputFormatId = firstFormat.id,
                    targetFormatId = targetFormat.id,
                    inputSizeBytes = totalSize,
                    status = JobStatus.PENDING,
                    progressPercent = 0,
                    stageFa = "در صف پردازش",
                    optionsJson = optionsJson,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        } else {
            inspected.forEachIndexed { index, (uri, meta, format) ->
                val formatId = format?.id ?: "UNKNOWN"
                val displayName = meta?.displayName ?: "file_${index + 1}"
                val size = meta?.sizeBytes?.coerceAtLeast(0L) ?: 0L
                jobsToEnqueue.add(
                    ConversionJob(
                        id = UUID.randomUUID().toString(),
                        batchId = batchId,
                        inputUris = listOf(uri.toString()),
                        inputName = displayName,
                        inputFormatId = formatId,
                        targetFormatId = targetFormat.id,
                        inputSizeBytes = size,
                        status = JobStatus.PENDING,
                        progressPercent = 0,
                        stageFa = "در صف پردازش",
                        optionsJson = optionsJson,
                        createdAtEpochMs = now + index,
                        updatedAtEpochMs = now + index
                    )
                )
            }
        }

        queueRepository.enqueueJobs(jobsToEnqueue)
        jobsToEnqueue.forEach { job -> launchJob(job.id) }
        return jobsToEnqueue
    }

    fun launchJob(jobId: String) {
        if (activeJobs[jobId]?.isActive == true) return
        val coroutineJob = scope.launch {
            try {
                concurrencyGate.withPermit {
                    executeJob(jobId)
                }
            } finally {
                activeJobs.remove(jobId)
            }
        }
        activeJobs[jobId] = coroutineJob
    }

    suspend fun cancelJob(jobId: String) {
        activeJobs.remove(jobId)?.cancel()
        queueRepository.markCancelled(jobId)
        safFileManager.cleanupJobWorkDir(jobId)
    }

    suspend fun retryJob(jobId: String) {
        queueRepository.retryJob(jobId)
        launchJob(jobId)
    }

    suspend fun executeJob(jobId: String): ConversionResult {
        val job = queueRepository.getJob(jobId)
            ?: return ConversionResult.Failure("JOB_NOT_FOUND", "کار مورد نظر در صف یافت نشد.")
        if (job.status == JobStatus.CANCELLED) {
            return ConversionResult.Failure("CANCELLED", "تبدیل لغو شده است.")
        }

        val workDir = safFileManager.workDirForJob(job.id)
        val outputStageDir = File(workDir, "output").apply { mkdirs() }

        try {
            queueRepository.updateProgress(
                jobId = job.id,
                status = JobStatus.RUNNING,
                progressPercent = 5,
                stageFa = "در حال خواندن و بررسی فایل ورودی..."
            )

            val sourceFormat = FormatRegistry.findById(job.inputFormatId)
                ?: return failJob(job, "فرمت فایل ورودی قابل شناسایی نیست.")
            val targetFormat = FormatRegistry.findById(job.targetFormatId)
                ?: return failJob(job, "فرمت خروجی انتخاب‌شده معتبر نیست.")
            val options = ConversionOptions.fromJsonString(job.optionsJson)

            val writableArchives = setOf("ZIP", "TAR", "TAR_GZ", "GZ", "TAR_BZ2", "TAR_XZ", "JAR", "CBZ")
            val isExplicitArchiveCreation =
                options.archiveOperation == ArchiveOperation.CREATE_ARCHIVE && targetFormat.id in writableArchives

            val steps = if (isExplicitArchiveCreation) {
                listOf(ConversionStep(sourceFormat.id, targetFormat.id, EngineIds.ARCHIVE))
            } else {
                when (val routePlan = ConversionRoutePlanner.planRoute(sourceFormat, targetFormat)) {
                    is RoutePlanResult.Supported -> routePlan.steps
                    is RoutePlanResult.Unsupported -> return failJob(job, routePlan.reasonFa)
                }
            }

            // Copy inputs from SAF into private workDir
            val copiedInputs = mutableListOf<ConversionInputFile>()
            job.inputUris.forEachIndexed { idx, uriStr ->
                val uri = Uri.parse(uriStr)
                val copied = safFileManager.copyUriToWorkFile(uri, workDir).getOrElse { err ->
                    return failJob(job, mapFriendlyErrorMessage(err, "خطا در خواندن فایل ورودی."))
                }
                val itemFormat = if (idx == 0 && !isExplicitArchiveCreation) {
                    sourceFormat
                } else {
                    FormatDetector.detectFile(copied).format ?: sourceFormat
                }
                copiedInputs.add(
                    ConversionInputFile(
                        file = copied,
                        displayName = copied.name,
                        format = itemFormat,
                        sizeBytes = copied.length()
                    )
                )
            }

            val baseName = SafFileManager.stripKnownExtensions(
                copiedInputs.firstOrNull()?.displayName ?: job.inputName
            ).ifBlank { "filee_output" }

            var currentInputs: List<ConversionInputFile> = copiedInputs
            var finalArtifacts: List<ConversionOutputArtifact> = emptyList()
            var lastEngineId = steps.first().engineId
            var summaryFa = "تبدیل با موفقیت انجام شد."
            val totalSteps = steps.size.coerceAtLeast(1)

            for ((stepIndex, step) in steps.withIndex()) {
                val stepSource = FormatRegistry.findById(step.sourceFormatId) ?: sourceFormat
                val stepTarget = FormatRegistry.findById(step.targetFormatId) ?: targetFormat
                // اگر موتور پیشنهادی مسیر، ورودی را نمی‌شناسد (مثل HEIC به PDF) موتور سازگار انتخاب می‌شود
                val planned = engineRegistry.engineById(step.engineId)
                val engine = planned?.takeIf { it.supports(stepSource, stepTarget, options) }
                    ?: engineRegistry.findEngine(stepSource, stepTarget, options)
                    ?: planned
                    ?: return failJob(job, "موتور پردازش (${step.engineId}) در دسترس نیست.")

                lastEngineId = engine.descriptor.id
                val stepOutputDir = File(outputStageDir, "step_$stepIndex").apply { mkdirs() }
                val stepBaseName = if (stepIndex == totalSteps - 1) baseName else "bridge_$stepIndex"

                val stepRequest = ConversionRequest(
                    jobId = job.id,
                    inputs = currentInputs,
                    targetFormat = stepTarget,
                    outputDir = stepOutputDir,
                    outputBaseName = stepBaseName,
                    options = options
                )

                val basePercent = 10 + (stepIndex * 80) / totalSteps
                val spanPercent = 80 / totalSteps

                val result = engine.convert(stepRequest) { progress ->
                    val scaled = (basePercent + (progress.percent * spanPercent) / 100).coerceIn(10, 92)
                    queueRepository.updateProgress(
                        jobId = job.id,
                        status = JobStatus.RUNNING,
                        progressPercent = scaled,
                        stageFa = progress.stageFa,
                        engineId = engine.descriptor.id
                    )
                }

                when (result) {
                    is ConversionResult.Failure -> {
                        // پیام‌های انگلیسی کتابخانه‌ها به کاربر نشان داده نمی‌شود
                        val message = if (result.messageFa.any { it in '\u0600'..'\u06FF' }) {
                            result.messageFa
                        } else {
                            result.cause?.let { mapFriendlyErrorMessage(it, GENERIC_FAILURE_FA) }
                                ?.takeIf { msg -> msg.any { it in '\u0600'..'\u06FF' } }
                                ?: GENERIC_FAILURE_FA
                        }
                        return failJob(job, message, result.cause)
                    }
                    is ConversionResult.Success -> {
                        summaryFa = result.summaryFa
                        finalArtifacts = result.artifacts
                        if (finalArtifacts.isEmpty()) {
                            return failJob(job, "موتور تبدیل هیچ فایل خروجی تولید نکرد.")
                        }
                        val invalidArtifact = finalArtifacts.firstOrNull { !isValidArtifact(it.file, it.format.id) }
                        if (invalidArtifact != null) {
                            return failJob(
                                job,
                                "خروجی تولیدشده (${invalidArtifact.displayName}) خالی یا نامعتبر است."
                            )
                        }
                        currentInputs = finalArtifacts.map { art ->
                            ConversionInputFile(
                                file = art.file,
                                displayName = art.displayName,
                                format = art.format,
                                sizeBytes = art.sizeBytes
                            )
                        }
                    }
                }
            }

            if (finalArtifacts.size == 1 &&
                copiedInputs.size == 1 &&
                isPureCompressionRoute(sourceFormat, targetFormat, options, copiedInputs.size)
            ) {
                val originalFile = copiedInputs.first().file
                val generatedArtifact = finalArtifacts.first()
                if (originalFile.exists() &&
                    originalFile.length() > 0L &&
                    generatedArtifact.file.length() > originalFile.length() &&
                    isValidArtifact(originalFile, targetFormat.id)
                ) {
                    val preservedFile = File(outputStageDir, generatedArtifact.displayName)
                    if (originalFile.absolutePath != preservedFile.absolutePath) {
                        originalFile.copyTo(preservedFile, overwrite = true)
                    }
                    finalArtifacts = listOf(
                        generatedArtifact.copy(
                            file = preservedFile,
                            sizeBytes = preservedFile.length()
                        )
                    )
                    summaryFa = "$summaryFa (چون خروجی فشرده‌شده بزرگ‌تر از اصل بود، فایل اصلی با حجم کمتر حفظ شد.)"
                }
            }

            queueRepository.updateProgress(
                jobId = job.id,
                status = JobStatus.RUNNING,
                progressPercent = 95,
                stageFa = "در حال ذخیره‌سازی نهایی فایل خروجی...",
                engineId = lastEngineId
            )

            // Keep EXTRACT_ARCHIVE extracted files independent (never re-zip them);
            // bundle other multi-artifact outputs (e.g., PDF -> multiple PNG pages) when needed.
            val exportSourceFile: File
            val exportFileName: String
            val exportMimeType: String
            var exportedArtifactsForResult: List<ConversionOutputArtifact> = finalArtifacts
            val totalExportSizeBytes: Long
            var recordedTargetFormatId = job.targetFormatId

            if (finalArtifacts.size == 1) {
                val single = finalArtifacts.first()
                val persisted = safFileManager.persistExportFile(single.file, single.displayName).getOrElse { err ->
                    return failJob(job, mapFriendlyErrorMessage(err, "خطا در ذخیره فایل نهایی."))
                }
                exportSourceFile = persisted
                exportFileName = persisted.name
                exportMimeType = single.mimeType
                totalExportSizeBytes = persisted.length()
                exportedArtifactsForResult = listOf(
                    single.copy(file = persisted, displayName = persisted.name, sizeBytes = persisted.length())
                )
            } else if (options.archiveOperation == ArchiveOperation.EXTRACT_ARCHIVE) {
                val persistedArtifacts = mutableListOf<ConversionOutputArtifact>()
                finalArtifacts.forEach { artifact ->
                    val persisted = safFileManager.persistExportFile(artifact.file, artifact.displayName).getOrElse { err ->
                        return failJob(job, mapFriendlyErrorMessage(err, "خطا در ذخیره فایل استخراج‌شده."))
                    }
                    persistedArtifacts.add(
                        artifact.copy(
                            file = persisted,
                            displayName = persisted.name,
                            sizeBytes = persisted.length()
                        )
                    )
                }
                val primary = persistedArtifacts.first()
                exportSourceFile = primary.file
                exportFileName = primary.displayName
                exportMimeType = primary.mimeType
                totalExportSizeBytes = persistedArtifacts.sumOf { it.sizeBytes }
                exportedArtifactsForResult = persistedArtifacts
                summaryFa = "${persistedArtifacts.size} فایل به‌صورت مستقل استخراج و ذخیره شد."
            } else {
                val bundleZip = File(outputStageDir, "${baseName}_outputs.zip")
                ZipOutputStream(bundleZip.outputStream()).use { zipOut ->
                    val usedNames = mutableSetOf<String>()
                    finalArtifacts.forEachIndexed { idx, artifact ->
                        val entryName = if (usedNames.add(artifact.displayName)) {
                            artifact.displayName
                        } else {
                            "${idx + 1}_${artifact.displayName}"
                        }
                        zipOut.putNextEntry(ZipEntry(entryName))
                        artifact.file.inputStream().use { it.copyTo(zipOut) }
                        zipOut.closeEntry()
                    }
                }
                val persisted = safFileManager.persistExportFile(bundleZip, bundleZip.name).getOrElse { err ->
                    return failJob(job, mapFriendlyErrorMessage(err, "خطا در ذخیره فایل نهایی."))
                }
                exportSourceFile = persisted
                exportFileName = persisted.name
                exportMimeType = "application/zip"
                totalExportSizeBytes = persisted.length()
                recordedTargetFormatId = "ZIP"
                // خروجی‌های موقت در finally پاک می‌شوند؛ نتیجه باید به ZIP ماندگار اشاره کند.
                val zipFormat = FormatRegistry.findById("ZIP") ?: targetFormat
                exportedArtifactsForResult = listOf(
                    ConversionOutputArtifact(
                        file = persisted,
                        displayName = persisted.name,
                        format = zipFormat,
                        sizeBytes = persisted.length(),
                        mimeType = exportMimeType
                    )
                )
            }

            val shareUri = safeShareableUriString(exportSourceFile)

            queueRepository.markCompleted(
                jobId = job.id,
                outputUri = shareUri,
                outputFilePath = exportSourceFile.absolutePath,
                outputName = exportFileName,
                outputMimeType = exportMimeType,
                outputSizeBytes = totalExportSizeBytes,
                stageFa = summaryFa,
                engineId = lastEngineId
            )

            historyRepository.record(
                ConversionHistoryEntry(
                    id = UUID.randomUUID().toString(),
                    jobId = job.id,
                    inputName = job.inputName,
                    inputFormatId = job.inputFormatId,
                    outputName = exportFileName,
                    targetFormatId = recordedTargetFormatId,
                    outputUri = shareUri,
                    outputFilePath = exportSourceFile.absolutePath,
                    outputMimeType = exportMimeType,
                    inputSizeBytes = job.inputSizeBytes,
                    outputSizeBytes = totalExportSizeBytes,
                    status = JobStatus.COMPLETED,
                    engineId = lastEngineId,
                    createdAtEpochMs = System.currentTimeMillis()
                )
            )

            return ConversionResult.Success(
                artifacts = exportedArtifactsForResult,
                engineId = lastEngineId,
                durationMs = System.currentTimeMillis() - job.createdAtEpochMs,
                summaryFa = summaryFa
            )
        } catch (cancelled: CancellationException) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                queueRepository.markCancelled(job.id)
            }
            throw cancelled
        } catch (t: Throwable) {
            return failJob(job, mapFriendlyErrorMessage(t, "خطای غیرمنتظره هنگام پردازش فایل رخ داد."), t)
        } finally {
            safFileManager.cleanupJobWorkDir(job.id)
        }
    }

    private val GENERIC_FAILURE_FA = "تبدیل این فایل ممکن نشد؛ از سالم بودن فایل ورودی مطمئن شوید."

    private fun mapFriendlyErrorMessage(t: Throwable, fallback: String): String {
        val msg = t.message.orEmpty()
        return when {
            msg.isBlank() -> fallback
            msg.any { it in '\u0600'..'\u06FF' } -> msg
            msg.contains("No space", ignoreCase = true) || msg.contains("ENOSPC", ignoreCase = true) ->
                "فضای خالی حافظه دستگاه برای انجام این عملیات کافی نیست."
            msg.contains("Permission", ignoreCase = true) || t is SecurityException ->
                "دسترسی به این فایل امکان‌پذیر نیست. لطفاً فایل را دوباره انتخاب کنید."
            else -> fallback
        }
    }

    private suspend fun failJob(
        job: ConversionJob,
        messageFa: String,
        cause: Throwable? = null
    ): ConversionResult.Failure {
        queueRepository.markFailed(job.id, messageFa)
        historyRepository.record(
            ConversionHistoryEntry(
                id = UUID.randomUUID().toString(),
                jobId = job.id,
                inputName = job.inputName,
                inputFormatId = job.inputFormatId,
                outputName = job.inputName,
                targetFormatId = job.targetFormatId,
                outputUri = null,
                outputFilePath = null,
                outputMimeType = null,
                inputSizeBytes = job.inputSizeBytes,
                outputSizeBytes = 0L,
                status = JobStatus.FAILED,
                errorMessageFa = messageFa,
                engineId = job.engineId,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        return ConversionResult.Failure("CONVERSION_FAILED", messageFa, cause)
    }

    private fun safeShareableUriString(file: File): String {
        return runCatching {
            safFileManager.uriForExportedFile(file).toString()
        }.getOrElse {
            Uri.fromFile(file).toString()
        }
    }

    internal fun isPureCompressionRoute(
        sourceFormat: FormatDescriptor,
        targetFormat: FormatDescriptor,
        options: ConversionOptions,
        inputCount: Int
    ): Boolean {
        if (inputCount != 1 || sourceFormat.id != targetFormat.id) return false
        return when (targetFormat.id) {
            "PDF" -> (options.pdfOperation == PdfOperation.AUTO ||
                options.pdfOperation == PdfOperation.CONVERT_OR_COMPRESS) &&
                options.pageRangeSpec.isBlank()
            "JPG", "PNG", "WEBP" -> options.maxWidthPx == null &&
                options.maxHeightPx == null &&
                kotlin.math.abs(options.rotationDegrees) < 0.01f &&
                !options.flipHorizontal &&
                !options.flipVertical &&
                !options.grayscale &&
                !options.removeBackground &&
                !options.stripExifMetadata &&
                options.cropLeftRatio <= 0.001f &&
                options.cropTopRatio <= 0.001f &&
                options.cropRightRatio >= 0.999f &&
                options.cropBottomRatio >= 0.999f
            "ZIP" -> options.archiveOperation == ArchiveOperation.AUTO ||
                options.archiveOperation == ArchiveOperation.CONVERT_ARCHIVE
            else -> false
        }
    }

    internal fun isValidArtifact(file: File, formatId: String): Boolean {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return false
        val header = ByteArray(12)
        val readCount = runCatching {
            file.inputStream().use { input ->
                var total = 0
                while (total < header.size) {
                    val n = input.read(header, total, header.size - total)
                    if (n <= 0) break
                    total += n
                }
                total
            }
        }.getOrElse { return false }

        if (readCount <= 0) return false
        return when (formatId.uppercase()) {
            "PDF" -> readCount >= 4 &&
                header[0] == '%'.code.toByte() &&
                header[1] == 'P'.code.toByte() &&
                header[2] == 'D'.code.toByte() &&
                header[3] == 'F'.code.toByte()
            "PNG" -> readCount >= 4 &&
                header[0] == 0x89.toByte() &&
                header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() &&
                header[3] == 0x47.toByte()
            "JPG", "JPEG" -> readCount >= 3 &&
                header[0] == 0xFF.toByte() &&
                header[1] == 0xD8.toByte() &&
                header[2] == 0xFF.toByte()
            "WEBP", "WAV", "AVI" -> readCount >= 4 &&
                header[0] == 'R'.code.toByte() &&
                header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() &&
                header[3] == 'F'.code.toByte()
            // خروجی با پسوند WEBM باید واقعاً کانتینر WebM (سرآیند EBML) باشد
            "WEBM" -> readCount >= 4 &&
                header[0] == 0x1A.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0xDF.toByte() &&
                header[3] == 0xA3.toByte()
            "ZIP", "JAR", "CBZ", "EPUB", "DOCX", "XLSX" -> readCount >= 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                (header[2] == 0x03.toByte() || header[2] == 0x05.toByte()) &&
                (header[3] == 0x04.toByte() || header[3] == 0x06.toByte())
            else -> true
        }
    }
}
