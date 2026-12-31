package com.filee.pro.feature.convert

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filee.pro.core.common.text.PersianNumberFormatter
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.PdfPageSize
import com.filee.pro.core.formats.FileValidityStatus
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.ui.components.BidiFormatChip
import com.filee.pro.core.ui.components.BidiLtrText
import com.filee.pro.core.ui.components.FiloErrorCard
import com.filee.pro.core.ui.components.FiloErrorTranslator
import com.filee.pro.core.ui.components.FiloGlassCard
import com.filee.pro.core.ui.components.FiloOutlinedButton
import com.filee.pro.core.ui.components.FiloPrimaryButton
import com.filee.pro.core.ui.components.FiloStatusPill
import com.filee.pro.core.ui.components.FiloStatusTone
import com.filee.pro.core.ui.components.FiloSurfaceCard
import com.filee.pro.core.ui.theme.FiloThemeTokens
import kotlin.math.roundToInt

@Composable
internal fun InspectedFilesCard(
    items: List<InspectedFileItem>,
    onPickFiles: () -> Unit,
    onAddMoreFiles: () -> Unit,
    onRemoveAt: (Int) -> Unit,
    onRemoveInvalid: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    FiloSurfaceCard(
        modifier = modifier.testTag("inspected_files_card"),
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (items.isEmpty()) "فایل انتخاب‌شده" else "فایل‌های انتخاب‌شده (${
                    PersianNumberFormatter.formatInteger(items.size.toLong())
                })",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (items.isNotEmpty()) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.testTag("convert_clear_files_button")
                ) {
                    Text("پاک‌کردن همه")
                }
            }
        }

        if (items.isEmpty()) {
            FiloPrimaryButton(
                text = "انتخاب فایل از حافظه دستگاه",
                icon = Icons.Outlined.FolderOpen,
                onClick = onPickFiles,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("convert_pick_files_button")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEachIndexed { index, item ->
                    InspectedSingleFileRow(
                        index = index,
                        item = item,
                        onRemove = { onRemoveAt(index) }
                    )
                }
            }

            if (items.any { !it.validation.isProcessable } && items.any { it.validation.isProcessable }) {
                FiloOutlinedButton(
                    text = "حذف فایل‌های نامعتبر از فهرست",
                    onClick = onRemoveInvalid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("convert_remove_invalid_button")
                )
            }

            FiloOutlinedButton(
                text = "افزودن فایل دیگر",
                icon = Icons.Outlined.Add,
                onClick = onAddMoreFiles,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("convert_pick_files_button")
            )
        }
    }
}

@Composable
private fun InspectedSingleFileRow(
    index: Int,
    item: InspectedFileItem,
    onRemove: () -> Unit
) {
    val validation = item.validation
    val tone = when (validation.validity) {
        FileValidityStatus.VALID -> FiloStatusTone.COMPLETED
        FileValidityStatus.EXTENSION_MISMATCH -> FiloStatusTone.WARNING
        FileValidityStatus.EMPTY,
        FileValidityStatus.CORRUPT_OR_INVALID,
        FileValidityStatus.UNSUPPORTED_FORMAT,
        FileValidityStatus.UNREADABLE -> FiloStatusTone.FAILED
    }
    val statusLabel = when (validation.validity) {
        FileValidityStatus.VALID -> "سالم"
        FileValidityStatus.EXTENSION_MISMATCH -> "پسوند متفاوت"
        FileValidityStatus.EMPTY -> "خالی (۰ بایت)"
        FileValidityStatus.CORRUPT_OR_INVALID -> "نامعتبر / خراب"
        FileValidityStatus.UNSUPPORTED_FORMAT -> "پشتیبانی‌نشده"
        FileValidityStatus.UNREADABLE -> "غیرقابل خواندن"
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.testTag("inspected_file_row_$index")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = iconForCategory(item.effectiveFormat?.category),
                    contentDescription = null,
                    tint = if (validation.isProcessable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    BidiLtrText(
                        text = item.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    val metaLine = buildString {
                        append(
                            if (item.sizeBytes > 0L) PersianNumberFormatter.formatFileSize(item.sizeBytes)
                            else "۰ بایت"
                        )
                        val realFmt = item.effectiveFormat
                        if (realFmt != null) {
                            append(" • ")
                            append(realFmt.displayNameFa)
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BidiFormatChip(label = item.effectiveFormat?.id ?: item.claimedExtension.uppercase().ifBlank { "?" })
                FiloStatusPill(label = statusLabel, tone = tone)
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("convert_remove_file_$index")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "حذف فایل"
                    )
                }
            }

            if (!validation.diagnosticMessageFa.isNullOrBlank()) {
                if (validation.validity == FileValidityStatus.EXTENSION_MISMATCH) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = FiloThemeTokens.colors.warning,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = validation.diagnosticMessageFa!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else if (!validation.isProcessable) {
                    FiloErrorCard(
                        error = FiloErrorTranslator.fromRawMessage(validation.diagnosticMessageFa),
                        cardTestTag = "file_invalid_error_card_$index"
                    )
                }
            }
        }
    }
}

@Composable
internal fun SmartOperationOptionCard(
    option: SmartOperationOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = when (option.kind) {
        SmartOperationKind.ARCHIVE_CREATE,
        SmartOperationKind.ARCHIVE_EXTRACT,
        SmartOperationKind.ARCHIVE_LIST_CONTENTS,
        SmartOperationKind.ARCHIVE_CONVERT -> FiloThemeTokens.colors.warning

        SmartOperationKind.IMAGE_TO_PDF,
        SmartOperationKind.PDF_MERGE,
        SmartOperationKind.PDF_COMPRESS,
        SmartOperationKind.PDF_SPLIT,
        SmartOperationKind.PDF_TO_IMAGES,
        SmartOperationKind.PDF_TO_TEXT,
        SmartOperationKind.PDF_ROTATE -> MaterialTheme.colorScheme.secondary

        SmartOperationKind.VIEW_SPECS -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    FiloSurfaceCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_op_${option.kind.name}"),
        containerColor = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        borderColor = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = iconForOperation(option.kind),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(26.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = option.titleFa,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = option.descriptionFa,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "انتخاب‌شده",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContextualOperationSettingsCard(
    operation: SmartOperationOption,
    selectedTarget: FormatDescriptor?,
    onSelectTarget: (FormatDescriptor) -> Unit,
    options: ConversionOptions,
    onOptionsChange: (ConversionOptions) -> Unit,
    inspectedItems: List<InspectedFileItem>,
    modifier: Modifier = Modifier
) {
    FiloSurfaceCard(
        modifier = modifier.testTag("convert_options_panel"),
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "تنظیمات «${operation.titleFa}»",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (operation.requiresTargetChoice && operation.supportedTargets.isNotEmpty()) {
            Text(
                text = "فرمت خروجی را انتخاب کنید:",
                style = MaterialTheme.typography.labelLarge
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                operation.supportedTargets.forEach { target ->
                    FilterChip(
                        selected = selectedTarget?.id == target.id,
                        onClick = { onSelectTarget(target) },
                        label = { Text("${target.id} • ${target.displayNameFa}") },
                        modifier = Modifier.testTag("target_format_chip_${target.id}")
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        when (operation.kind) {
            SmartOperationKind.IMAGE_CONVERT,
            SmartOperationKind.IMAGE_COMPRESS -> {
                QualitySliderSection(options, onOptionsChange)
                OptionSwitchRow(
                    title = "حذف اطلاعات موقعیت و دوربین (EXIF)",
                    checked = options.stripExifMetadata,
                    onCheckedChange = { onOptionsChange(options.copy(stripExifMetadata = it)) }
                )
            }

            SmartOperationKind.IMAGE_RESIZE_CROP -> {
                Text("حداکثر عرض تصویر:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "اصلی", 800 to "۸۰۰px", 1080 to "۱۰۸۰px", 1920 to "۱۹۲۰px").forEach { (w, label) ->
                        FilterChip(
                            selected = options.maxWidthPx == w,
                            onClick = { onOptionsChange(options.copy(maxWidthPx = w, maxHeightPx = w)) },
                            label = { Text(label) }
                        )
                    }
                }
                Text("برش خودکار نسبت تصویر:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "اصلی" to Triple(0f, 1f, Pair(0f, 1f)),
                        "۱:۱ مربع" to Triple(0.1f, 0.9f, Pair(0.1f, 0.9f)),
                        "۱۶:۹ عریض" to Triple(0f, 1f, Pair(0.18f, 0.82f))
                    ).forEach { (label, coords) ->
                        val selected = kotlin.math.abs(options.cropLeftRatio - coords.first) < 0.01f &&
                            kotlin.math.abs(options.cropTopRatio - coords.third.first) < 0.01f
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onOptionsChange(
                                    options.copy(
                                        cropLeftRatio = coords.first,
                                        cropRightRatio = coords.second,
                                        cropTopRatio = coords.third.first,
                                        cropBottomRatio = coords.third.second
                                    )
                                )
                            },
                            label = { Text(label) }
                        )
                    }
                }
                QualitySliderSection(options, onOptionsChange)
            }

            SmartOperationKind.IMAGE_EDIT -> {
                Text("زاویه چرخش تصویر:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0f to "۰°", 90f to "۹۰°", 180f to "۱۸۰°", 270f to "۲۷۰°").forEach { (deg, label) ->
                        FilterChip(
                            selected = kotlin.math.abs(options.rotationDegrees - deg) < 0.1f,
                            onClick = { onOptionsChange(options.copy(rotationDegrees = deg)) },
                            label = { Text(label) }
                        )
                    }
                }
                OptionSwitchRow(
                    title = "سیاه‌وسفید کردن تصویر",
                    checked = options.grayscale,
                    onCheckedChange = { onOptionsChange(options.copy(grayscale = it)) }
                )
                OptionSwitchRow(
                    title = "حذف پس‌زمینه ساده (شفاف‌سازی)",
                    checked = options.removeBackground,
                    onCheckedChange = { onOptionsChange(options.copy(removeBackground = it)) },
                    testTag = "option_remove_background_switch"
                )
                if (options.removeBackground) {
                    Text(
                        text = "آستانه تشخیص پس‌زمینه: ${PersianNumberFormatter.formatInteger(options.backgroundColorTolerance.toLong())}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = options.backgroundColorTolerance.toFloat(),
                        onValueChange = { onOptionsChange(options.copy(backgroundColorTolerance = it.roundToInt())) },
                        valueRange = 15f..90f
                    )
                }
                OptionSwitchRow(
                    title = "حذف اطلاعات EXIF",
                    checked = options.stripExifMetadata,
                    onCheckedChange = { onOptionsChange(options.copy(stripExifMetadata = it)) }
                )
            }

            SmartOperationKind.IMAGE_TO_PDF -> {
                Text("اندازه صفحه PDF:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfPageSize.entries.forEach { pageSize ->
                        FilterChip(
                            selected = options.pdfPageSize == pageSize,
                            onClick = { onOptionsChange(options.copy(pdfPageSize = pageSize)) },
                            label = { Text(pageSize.labelFa) }
                        )
                    }
                }
                QualitySliderSection(options, onOptionsChange)
            }

            SmartOperationKind.PDF_COMPRESS -> {
                OptionSwitchRow(
                    title = "فشرده‌سازی تصاویر داخل صفحات PDF",
                    checked = options.compressPdfImages,
                    onCheckedChange = { onOptionsChange(options.copy(compressPdfImages = it)) }
                )
            }

            SmartOperationKind.PDF_SPLIT -> {
                OutlinedTextField(
                    value = options.pageRangeSpec,
                    onValueChange = { onOptionsChange(options.copy(pageRangeSpec = it)) },
                    label = { Text("شماره یا بازه صفحات (مثلاً 1-3, 5)") },
                    placeholder = { Text("خالی = تمام صفحات") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_page_range_input")
                )
            }

            SmartOperationKind.PDF_TO_IMAGES -> {
                Text("وضوح خروجی تصویر:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(120 to "۱۲۰ DPI (سبک)", 150 to "۱۵۰ DPI (استاندارد)", 200 to "۲۰۰ DPI (باکیفیت)").forEach { (dpi, label) ->
                        FilterChip(
                            selected = options.pdfRenderDpi == dpi,
                            onClick = { onOptionsChange(options.copy(pdfRenderDpi = dpi)) },
                            label = { Text(label) }
                        )
                    }
                }
                QualitySliderSection(options, onOptionsChange)
                OutlinedTextField(
                    value = options.pageRangeSpec,
                    onValueChange = { onOptionsChange(options.copy(pageRangeSpec = it)) },
                    label = { Text("محدوده صفحات (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            SmartOperationKind.PDF_ROTATE,
            SmartOperationKind.PDF_TO_TEXT -> {
                OutlinedTextField(
                    value = options.pageRangeSpec,
                    onValueChange = { onOptionsChange(options.copy(pageRangeSpec = it)) },
                    label = { Text("محدوده صفحات (اختیاری، مثال: 1-3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            SmartOperationKind.VIDEO_CONVERT,
            SmartOperationKind.VIDEO_COMPRESS -> {
                Text("وضوح ویدیوی خروجی:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "وضوح اصلی", 480 to "۴۸۰p (کم‌حجم)", 720 to "۷۲۰p (HD)", 1080 to "۱۰۸۰p (Full HD)").forEach { (h, label) ->
                        FilterChip(
                            selected = options.targetVideoHeightPx == h,
                            onClick = { onOptionsChange(options.copy(targetVideoHeightPx = h)) },
                            label = { Text(label) }
                        )
                    }
                }
                OptionSwitchRow(
                    title = "حفظ صدای ویدیو",
                    checked = options.preserveAudio,
                    onCheckedChange = { onOptionsChange(options.copy(preserveAudio = it)) }
                )
            }

            SmartOperationKind.VIDEO_EXTRACT_FRAME -> {
                Text("زمان فریم موردنظر:", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(500L to "۰٫۵ ثانیه", 1000L to "۱ ثانیه", 3000L to "۳ ثانیه", 5000L to "۵ ثانیه").forEach { (ms, label) ->
                        FilterChip(
                            selected = options.frameTimestampMs == ms,
                            onClick = { onOptionsChange(options.copy(frameTimestampMs = ms)) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            SmartOperationKind.AUDIO_CONVERT -> {
                Text(
                    text = "فرمت M4A برای کاهش حجم و پخش روی موبایل ایده‌آل است؛ فرمت WAV کیفیت خام و بدون افت را حفظ می‌کند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SmartOperationKind.ARCHIVE_CREATE,
            SmartOperationKind.ARCHIVE_CONVERT -> {
                Text(
                    text = "سطح فشرده‌سازی: ${PersianNumberFormatter.formatInteger(options.compressionLevel.toLong())} از ۹",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = options.compressionLevel.toFloat(),
                    onValueChange = { onOptionsChange(options.copy(compressionLevel = it.roundToInt().coerceIn(1, 9))) },
                    valueRange = 1f..9f,
                    steps = 7
                )
            }

            SmartOperationKind.ARCHIVE_EXTRACT -> {
                val entryCount = inspectedItems.firstOrNull()?.archiveEntries?.count { !it.isDirectory } ?: 0
                val summary = if (entryCount > 0) {
                    "این بایگانی شامل ${PersianNumberFormatter.formatInteger(entryCount.toLong())} فایل است و تمام فایل‌ها به‌صورت مستقل استخراج و ذخیره می‌شوند."
                } else {
                    "تمامی فایل‌های داخل بایگانی به‌صورت امن و مستقل استخراج و ذخیره می‌شوند."
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SmartOperationKind.ARCHIVE_LIST_CONTENTS -> {
                val item = inspectedItems.firstOrNull()
                ArchiveContentsPreviewBox(item)
            }

            SmartOperationKind.SPREADSHEET_DATA_CONVERT -> {
                val showCsvDelimiter = selectedTarget?.id in setOf("CSV", "TSV") ||
                    inspectedItems.any { it.effectiveFormat?.id in setOf("CSV", "TSV") }
                val showPrettyJson = selectedTarget?.id in setOf("JSON", "GEOJSON")
                if (showPrettyJson) {
                    OptionSwitchRow(
                        title = "مرتب‌سازی خوانای JSON",
                        checked = options.prettyJson,
                        onCheckedChange = { onOptionsChange(options.copy(prettyJson = it)) }
                    )
                }
                if (showCsvDelimiter) {
                    Text("جداکننده ستون‌های CSV:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("," to "کاما (,)", ";" to "نقطه‌ویرگول (;)", "\t" to "Tab").forEach { (delim, label) ->
                            FilterChip(
                                selected = options.csvDelimiter == delim,
                                onClick = { onOptionsChange(options.copy(csvDelimiter = delim)) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            SmartOperationKind.VIEW_SPECS -> {
                FileSpecsDetailBox(inspectedItems)
            }

            else -> {
                Text(
                    text = "تنظیمات استاندارد و بهینه به‌صورت خودکار اعمال می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun ArchiveContentsPreviewBox(item: InspectedFileItem?) {
    val entries = item?.archiveEntries.orEmpty()
    val error = item?.archiveInspectErrorFa
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("archive_contents_preview_box"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!error.isNullOrBlank()) {
            FiloErrorCard(error = FiloErrorTranslator.fromRawMessage(error))
        } else if (entries.isEmpty()) {
            Text(
                text = "فهرست فایل‌ها خالی است یا قابل نمایش نیست.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                text = "تعداد کل موارد: ${PersianNumberFormatter.formatInteger(entries.size.toLong())}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            entries.take(50).forEach { entry ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            BidiLtrText(
                                text = entry.path,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                        if (!entry.isDirectory) {
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = PersianNumberFormatter.formatFileSize(entry.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (entries.size > 50) {
                Text(
                    text = "و ${PersianNumberFormatter.formatInteger((entries.size - 50).toLong())} مورد دیگر...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun FileSpecsDetailBox(items: List<InspectedFileItem>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("file_specs_detail_box"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEachIndexed { idx, item ->
            if (items.size > 1) {
                Text(
                    text = "فایل ${PersianNumberFormatter.formatInteger((idx + 1).toLong())}: ${item.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            FiloGlassCard(contentPadding = 12.dp) {
                item.specs.forEach { spec ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = spec.labelFa,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = spec.value,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QualitySliderSection(
    options: ConversionOptions,
    onOptionsChange: (ConversionOptions) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "کیفیت تصویر خروجی: ${PersianNumberFormatter.formatInteger(options.quality.toLong())}٪",
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = options.quality.toFloat(),
            onValueChange = { onOptionsChange(options.copy(quality = it.roundToInt().coerceIn(10, 100))) },
            valueRange = 10f..100f
        )
    }
}

@Composable
internal fun OptionSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

private fun iconForCategory(category: FormatCategory?) = when (category) {
    FormatCategory.IMAGE, FormatCategory.VECTOR -> Icons.Outlined.Image
    FormatCategory.DOCUMENT, FormatCategory.PRESENTATION, FormatCategory.MARKUP -> Icons.Outlined.PictureAsPdf
    FormatCategory.VIDEO -> Icons.Outlined.VideoFile
    FormatCategory.AUDIO -> Icons.Outlined.AudioFile
    FormatCategory.ARCHIVE, FormatCategory.PACKAGE_DISK -> Icons.Outlined.FolderZip
    else -> Icons.Outlined.Description
}

private fun iconForOperation(kind: SmartOperationKind) = when (kind) {
    SmartOperationKind.ARCHIVE_CREATE,
    SmartOperationKind.ARCHIVE_CONVERT -> Icons.Outlined.Archive
    SmartOperationKind.ARCHIVE_EXTRACT,
    SmartOperationKind.ARCHIVE_LIST_CONTENTS -> Icons.Outlined.FolderZip
    SmartOperationKind.VIEW_SPECS -> Icons.Outlined.Info
    SmartOperationKind.PDF_MERGE,
    SmartOperationKind.PDF_COMPRESS,
    SmartOperationKind.PDF_SPLIT,
    SmartOperationKind.PDF_ROTATE,
    SmartOperationKind.PDF_TO_IMAGES,
    SmartOperationKind.PDF_TO_TEXT -> Icons.Outlined.PictureAsPdf
    SmartOperationKind.VIDEO_CONVERT,
    SmartOperationKind.VIDEO_COMPRESS,
    SmartOperationKind.VIDEO_EXTRACT_AUDIO,
    SmartOperationKind.VIDEO_EXTRACT_FRAME -> Icons.Outlined.VideoFile
    SmartOperationKind.AUDIO_CONVERT -> Icons.Outlined.AudioFile
    else -> Icons.Outlined.Image
}
