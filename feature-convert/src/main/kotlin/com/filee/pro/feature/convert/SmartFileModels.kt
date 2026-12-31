package com.filee.pro.feature.convert

import android.net.Uri
import com.filee.pro.core.engineapi.ArchiveOperation
import com.filee.pro.core.engineapi.PdfOperation
import com.filee.pro.core.formats.FileValidationReport
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.formats.FormatRegistry

data class FileSpecEntry(
    val labelFa: String,
    val value: String
)

data class ArchiveEntryItem(
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

data class InspectedFileItem(
    val uri: Uri,
    val displayName: String,
    val claimedExtension: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val validation: FileValidationReport,
    val overrideFormatId: String? = null,
    val specs: List<FileSpecEntry> = emptyList(),
    val archiveEntries: List<ArchiveEntryItem> = emptyList(),
    val archiveInspectErrorFa: String? = null
) {
    val effectiveFormat: FormatDescriptor?
        get() = overrideFormatId?.let(FormatRegistry::findById) ?: validation.detectedFormat
}

enum class SmartOperationKind {
    IMAGE_CONVERT,
    IMAGE_COMPRESS,
    IMAGE_RESIZE_CROP,
    IMAGE_EDIT,
    IMAGE_TO_PDF,
    PDF_COMPRESS,
    PDF_MERGE,
    PDF_SPLIT,
    PDF_TO_IMAGES,
    PDF_TO_TEXT,
    PDF_ROTATE,
    VIDEO_CONVERT,
    VIDEO_COMPRESS,
    VIDEO_EXTRACT_AUDIO,
    VIDEO_EXTRACT_FRAME,
    AUDIO_CONVERT,
    ARCHIVE_EXTRACT,
    ARCHIVE_LIST_CONTENTS,
    ARCHIVE_CONVERT,
    ARCHIVE_CREATE,
    DOCUMENT_CONVERT,
    DOCUMENT_TO_PDF,
    TEXT_EXTRACT,
    SPREADSHEET_DATA_CONVERT,
    EBOOK_CONVERT,
    SUBTITLE_CONVERT,
    CAD_3D_FONT_CONVERT,
    VIEW_SPECS
}

data class SmartOperationOption(
    val kind: SmartOperationKind,
    val titleFa: String,
    val descriptionFa: String,
    val supportedTargets: List<FormatDescriptor> = emptyList(),
    val defaultTargetId: String? = supportedTargets.firstOrNull()?.id,
    val requiresTargetChoice: Boolean = supportedTargets.size > 1,
    val combinesInputsIntoSingleOutput: Boolean = false,
    val defaultPdfOperation: PdfOperation = PdfOperation.AUTO,
    val defaultArchiveOperation: ArchiveOperation = ArchiveOperation.AUTO
)
