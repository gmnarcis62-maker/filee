package com.filee.pro.feature.convert

import android.net.Uri
import com.filee.pro.core.formats.ConversionRoutePlanner
import com.filee.pro.core.formats.DetectionSource
import com.filee.pro.core.formats.FileValidationReport
import com.filee.pro.core.formats.FileValidityStatus
import com.filee.pro.core.formats.FormatRegistry
import com.filee.pro.core.formats.RoutePlanResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartOperationResolverTest {

    private fun validItem(
        name: String,
        formatId: String,
        size: Long = 1024L,
        archiveEntries: List<ArchiveEntryItem> = emptyList()
    ): InspectedFileItem {
        val fmt = FormatRegistry.findById(formatId)!!
        return InspectedFileItem(
            uri = Uri.parse("file:///tmp/$name"),
            displayName = name,
            claimedExtension = fmt.extension,
            mimeType = fmt.primaryMimeType,
            sizeBytes = size,
            validation = FileValidationReport(
                claimedFormat = fmt,
                mimeFormat = fmt,
                detectedFormat = fmt,
                detectionSource = DetectionSource.MAGIC_BYTES,
                validity = FileValidityStatus.VALID,
                hasExtensionMismatch = false,
                isProcessable = true,
                magicSignatureSummaryFa = "امضای معتبر",
                diagnosticMessageFa = null
            ),
            archiveEntries = archiveEntries
        )
    }

    private fun invalidItem(
        name: String,
        claimedExt: String,
        validity: FileValidityStatus,
        detectedFormatId: String? = null,
        size: Long = 0L
    ): InspectedFileItem {
        val detected = detectedFormatId?.let(FormatRegistry::findById)
        val claimed = FormatRegistry.findByExtension(claimedExt)
        return InspectedFileItem(
            uri = Uri.parse("file:///tmp/$name"),
            displayName = name,
            claimedExtension = claimedExt,
            mimeType = null,
            sizeBytes = size,
            validation = FileValidationReport(
                claimedFormat = claimed,
                mimeFormat = null,
                detectedFormat = detected,
                detectionSource = DetectionSource.UNKNOWN,
                validity = validity,
                hasExtensionMismatch = detected?.id != claimed?.id,
                isProcessable = false,
                magicSignatureSummaryFa = "نامعتبر",
                diagnosticMessageFa = "فایل نامعتبر یا خراب است."
            )
        )
    }

    @Test
    fun singleImageShowsImageOpsAndHidesPdfMediaArchiveExtractOps() {
        val plan = SmartOperationResolver.resolve(listOf(validItem("photo.png", "PNG")))
        val kinds = plan.operations.map { it.kind }.toSet()

        assertTrue(SmartOperationKind.IMAGE_CONVERT in kinds)
        assertTrue(SmartOperationKind.IMAGE_COMPRESS in kinds)
        assertTrue(SmartOperationKind.IMAGE_RESIZE_CROP in kinds)
        assertTrue(SmartOperationKind.IMAGE_EDIT in kinds)
        assertTrue(SmartOperationKind.IMAGE_TO_PDF in kinds)
        assertTrue(SmartOperationKind.ARCHIVE_CREATE in kinds)
        assertTrue(SmartOperationKind.VIEW_SPECS in kinds)

        assertFalse(SmartOperationKind.PDF_SPLIT in kinds)
        assertFalse(SmartOperationKind.VIDEO_CONVERT in kinds)
        assertFalse(SmartOperationKind.AUDIO_CONVERT in kinds)
        assertFalse(SmartOperationKind.ARCHIVE_EXTRACT in kinds)
    }

    @Test
    fun singlePdfShowsPdfOpsWithoutMergeWhileMultiplePdfsExposeMerge() {
        val singlePlan = SmartOperationResolver.resolve(listOf(validItem("doc.pdf", "PDF")))
        val singleKinds = singlePlan.operations.map { it.kind }.toSet()
        assertTrue(SmartOperationKind.PDF_COMPRESS in singleKinds)
        assertTrue(SmartOperationKind.PDF_SPLIT in singleKinds)
        assertTrue(SmartOperationKind.PDF_ROTATE in singleKinds)
        assertTrue(SmartOperationKind.PDF_TO_IMAGES in singleKinds)
        assertTrue(SmartOperationKind.PDF_TO_TEXT in singleKinds)
        assertFalse(SmartOperationKind.PDF_MERGE in singleKinds)

        val multiPlan = SmartOperationResolver.resolve(
            listOf(validItem("a.pdf", "PDF"), validItem("b.pdf", "PDF"))
        )
        val mergeOp = multiPlan.operations.firstOrNull { it.kind == SmartOperationKind.PDF_MERGE }
        assertTrue(mergeOp != null)
        assertTrue(mergeOp!!.combinesInputsIntoSingleOutput)
    }

    @Test
    fun singleVideoAndAudioExposeOnlySupportedMediaOperations() {
        val videoPlan = SmartOperationResolver.resolve(listOf(validItem("clip.mp4", "MP4")))
        val vKinds = videoPlan.operations.map { it.kind }.toSet()
        assertTrue(SmartOperationKind.VIDEO_CONVERT in vKinds)
        assertTrue(SmartOperationKind.VIDEO_COMPRESS in vKinds)
        assertTrue(SmartOperationKind.VIDEO_EXTRACT_AUDIO in vKinds)
        assertTrue(SmartOperationKind.VIDEO_EXTRACT_FRAME in vKinds)
        assertFalse(SmartOperationKind.AUDIO_CONVERT in vKinds)

        val audioPlan = SmartOperationResolver.resolve(listOf(validItem("song.mp3", "MP3")))
        val aKinds = audioPlan.operations.map { it.kind }.toSet()
        val audioConvert = audioPlan.operations.first { it.kind == SmartOperationKind.AUDIO_CONVERT }
        assertEquals(setOf("M4A", "WAV"), audioConvert.supportedTargets.map { it.id }.toSet())
        assertFalse(SmartOperationKind.VIDEO_EXTRACT_AUDIO in aKinds)

        // Multiple audio files do not invent an unimplemented audio-merge action
        val multiAudioPlan = SmartOperationResolver.resolve(
            listOf(validItem("a.mp3", "MP3"), validItem("b.mp3", "MP3"))
        )
        assertFalse(multiAudioPlan.operations.any { it.titleFa.contains("ادغام صدا") })
    }

    @Test
    fun validArchivesExposeExtractListConvertAnd7zExtractMapsToWritableZipTarget() {
        val zipPlan = SmartOperationResolver.resolve(
            listOf(
                validItem(
                    name = "bundle.zip",
                    formatId = "ZIP",
                    archiveEntries = listOf(ArchiveEntryItem("notes.txt", 120L, false))
                )
            )
        )
        val zKinds = zipPlan.operations.map { it.kind }.toSet()
        assertTrue(SmartOperationKind.ARCHIVE_EXTRACT in zKinds)
        assertTrue(SmartOperationKind.ARCHIVE_LIST_CONTENTS in zKinds)
        assertTrue(SmartOperationKind.ARCHIVE_CONVERT in zKinds)

        val sevenZItem = validItem("data.7z", "SEVEN_Z")
        val sevenZPlan = SmartOperationResolver.resolve(listOf(sevenZItem))
        val extractOp = sevenZPlan.operations.first { it.kind == SmartOperationKind.ARCHIVE_EXTRACT }
        val target = extractOp.supportedTargets.first()
        assertTrue(ConversionRoutePlanner.planRoute(sevenZItem.effectiveFormat!!, target) is RoutePlanResult.Supported)
    }

    @Test
    fun invalidEmptyCorruptAndUnsupportedFilesAreBlockedExceptDiagnosticViewSpecs() {
        val emptyPlan = SmartOperationResolver.resolve(
            listOf(invalidItem("empty.zip", "zip", FileValidityStatus.EMPTY, size = 0L))
        )
        assertTrue(emptyPlan.validFiles.isEmpty())
        assertEquals(listOf(SmartOperationKind.VIEW_SPECS), emptyPlan.operations.map { it.kind })

        val corruptPlan = SmartOperationResolver.resolve(
            listOf(invalidItem("broken.zip", "zip", FileValidityStatus.CORRUPT_OR_INVALID, size = 512L))
        )
        assertTrue(corruptPlan.validFiles.isEmpty())
        assertEquals(listOf(SmartOperationKind.VIEW_SPECS), corruptPlan.operations.map { it.kind })

        val rarPlan = SmartOperationResolver.resolve(
            listOf(invalidItem("locked.rar", "rar", FileValidityStatus.UNSUPPORTED_FORMAT, "RAR", size = 1024L))
        )
        assertTrue(rarPlan.validFiles.isEmpty())
        assertEquals(listOf(SmartOperationKind.VIEW_SPECS), rarPlan.operations.map { it.kind })
    }

    @Test
    fun multipleImagesAndMixedFormatsHandleCombinedActionsAndHintsProperly() {
        val multiImagePlan = SmartOperationResolver.resolve(
            listOf(validItem("one.png", "PNG"), validItem("two.jpg", "JPG"))
        )
        val imgToPdf = multiImagePlan.operations.firstOrNull { it.kind == SmartOperationKind.IMAGE_TO_PDF }
        assertTrue(imgToPdf != null)
        assertTrue(imgToPdf!!.combinesInputsIntoSingleOutput)
        val pack = multiImagePlan.operations.first { it.kind == SmartOperationKind.ARCHIVE_CREATE }
        assertTrue(pack.combinesInputsIntoSingleOutput)
        assertFalse(pack.supportedTargets.any { it.id == "GZ" })

        val mixedPlan = SmartOperationResolver.resolve(
            listOf(
                validItem("photo.png", "PNG"),
                validItem("doc.pdf", "PDF"),
                validItem("readme.txt", "TXT")
            )
        )
        val mixedKinds = mixedPlan.operations.map { it.kind }.toSet()
        assertFalse(SmartOperationKind.PDF_MERGE in mixedKinds)
        assertFalse(SmartOperationKind.IMAGE_TO_PDF in mixedKinds)
        assertTrue(SmartOperationKind.ARCHIVE_CREATE in mixedKinds)
        assertTrue(mixedPlan.multiFileHintsFa.isNotEmpty())
    }
}
