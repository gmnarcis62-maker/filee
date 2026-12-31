package com.filee.pro.feature.convert

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filee.pro.core.common.text.PersianNumberFormatter
import com.filee.pro.core.conversion.ConversionCoordinator
import com.filee.pro.core.conversion.OutputSizeEstimator
import com.filee.pro.core.domain.conversion.PresetDefinition
import com.filee.pro.core.domain.conversion.RecentFileEntry
import com.filee.pro.core.engineapi.ArchiveOperation
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.PdfOperation
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.storage.SafFileManager
import com.filee.pro.core.ui.components.BidiFormatChip
import com.filee.pro.core.ui.components.BidiLtrText
import com.filee.pro.core.ui.components.FiloEmptyState
import com.filee.pro.core.ui.components.FiloErrorCard
import com.filee.pro.core.ui.components.FiloErrorTranslator
import com.filee.pro.core.ui.components.FiloGlassCard
import com.filee.pro.core.ui.components.FiloLoadingState
import com.filee.pro.core.ui.components.FiloPrimaryButton
import com.filee.pro.core.ui.components.FiloSectionHeader
import com.filee.pro.core.ui.components.FiloStatusBanner
import com.filee.pro.core.ui.components.FiloStatusPill
import com.filee.pro.core.ui.components.FiloStatusTone
import com.filee.pro.core.ui.components.FiloSurfaceCard
import com.filee.pro.core.ui.components.FiloTopAppBar
import kotlinx.coroutines.launch

@Suppress("UNUSED_PARAMETER")
@Composable
fun ConvertScreen(
    safFileManager: SafFileManager,
    coordinator: ConversionCoordinator,
    recentFiles: List<RecentFileEntry> = emptyList(),
    preselectedPreset: PresetDefinition? = null,
    preselectedUris: List<Uri> = emptyList(),
    initialCategory: FormatCategory? = null,
    archiveEntryInspector: ArchiveEntryInspector? = null,
    savedOperationKindName: String? = null,
    savedTargetFormatId: String? = null,
    onSelectedUrisChange: ((List<Uri>) -> Unit)? = null,
    onOperationSelectionChanged: ((String?, String?) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onConversionStarted: () -> Unit = {},
    onSavePreset: suspend (PresetDefinition) -> Unit = {},
    onOpenFormatMatrix: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedItems by remember { mutableStateOf<List<InspectedFileItem>>(emptyList()) }
    var selectedOperationKindName by rememberSaveable { mutableStateOf(savedOperationKindName) }
    var selectedTargetFormatId by rememberSaveable { mutableStateOf(savedTargetFormatId) }
    var options by remember { mutableStateOf(ConversionOptions()) }

    var isInspecting by remember { mutableStateOf(false) }
    var isStarting by remember { mutableStateOf(false) }
    var accessErrorRaw by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(savedOperationKindName) {
        if (savedOperationKindName != null && savedOperationKindName != selectedOperationKindName) {
            selectedOperationKindName = savedOperationKindName
        }
    }

    LaunchedEffect(savedTargetFormatId) {
        if (savedTargetFormatId != null && savedTargetFormatId != selectedTargetFormatId) {
            selectedTargetFormatId = savedTargetFormatId
        }
    }

    suspend fun inspectAndAddUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val existingSet = selectedItems.mapTo(mutableSetOf()) { it.uri.toString() }
        val pendingUris = uris.filter { it.toString() !in existingSet }
        if (pendingUris.isEmpty()) return

        isInspecting = true
        accessErrorRaw = null
        val additions = mutableListOf<InspectedFileItem>()
        var firstError: String? = null

        try {
            for (uri in pendingUris) {
                safFileManager.takePersistableReadPermissionIfPossible(uri)
                val inspected = SmartFileInspector.inspectUri(
                    context = context,
                    safFileManager = safFileManager,
                    uri = uri,
                    archiveEntryInspector = archiveEntryInspector
                )
                inspected.fold(
                    onSuccess = { additions.add(it) },
                    onFailure = { err ->
                        if (firstError == null) {
                            firstError = err.message ?: "امکان خواندن فایل انتخاب‌شده وجود ندارد."
                        }
                    }
                )
            }
            if (additions.isNotEmpty()) {
                val updated = selectedItems + additions
                selectedItems = updated
                onSelectedUrisChange?.invoke(updated.map { it.uri })
            }
            if (firstError != null) {
                accessErrorRaw = firstError
            }
        } finally {
            isInspecting = false
        }
    }

    LaunchedEffect(preselectedUris) {
        if (preselectedUris.isEmpty()) {
            if (onSelectedUrisChange != null && selectedItems.isNotEmpty()) {
                selectedItems = emptyList()
                selectedOperationKindName = null
                selectedTargetFormatId = null
            }
        } else {
            inspectAndAddUris(preselectedUris)
        }
    }

    LaunchedEffect(preselectedPreset?.id) {
        if (preselectedPreset != null) {
            options = ConversionOptions.fromJsonString(preselectedPreset.optionsJson)
            if (selectedTargetFormatId == null) {
                selectedTargetFormatId = preselectedPreset.targetFormatId
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch { inspectAndAddUris(uris) }
        }
    }

    val capabilityPlan = remember(selectedItems) {
        SmartOperationResolver.resolve(selectedItems)
    }

    val selectedOperation = remember(capabilityPlan.operations, selectedOperationKindName) {
        capabilityPlan.operations.firstOrNull { it.kind.name == selectedOperationKindName }
    }

    // Clear stale operation choice only after inspection completes and capabilityPlan belongs to the same snapshot
    val currentInspecting = isInspecting
    val currentItems = selectedItems
    val currentPlan = capabilityPlan
    LaunchedEffect(currentPlan, currentInspecting, currentItems) {
        if (!currentInspecting &&
            currentItems.isNotEmpty() &&
            (currentPlan.validFiles.isNotEmpty() || currentPlan.invalidFiles.isNotEmpty()) &&
            selectedOperationKindName != null &&
            currentPlan.operations.none { it.kind.name == selectedOperationKindName }
        ) {
            selectedOperationKindName = null
            selectedTargetFormatId = null
            onOperationSelectionChanged?.invoke(null, null)
        }
    }

    val selectedTarget: FormatDescriptor? = remember(selectedOperation, selectedTargetFormatId) {
        if (selectedOperation == null) {
            null
        } else {
            selectedOperation.supportedTargets.firstOrNull { it.id == selectedTargetFormatId }
                ?: selectedOperation.supportedTargets.firstOrNull { it.id == selectedOperation.defaultTargetId }
                ?: selectedOperation.supportedTargets.firstOrNull()
        }
    }

    fun selectOperation(op: SmartOperationOption) {
        val targetId = if (selectedOperationKindName == op.kind.name &&
            op.supportedTargets.any { it.id == selectedTargetFormatId }
        ) {
            selectedTargetFormatId
        } else {
            op.defaultTargetId ?: op.supportedTargets.firstOrNull()?.id
        }
        selectedOperationKindName = op.kind.name
        selectedTargetFormatId = targetId
        onOperationSelectionChanged?.invoke(op.kind.name, targetId)
    }

    fun selectTarget(target: FormatDescriptor) {
        selectedTargetFormatId = target.id
        onOperationSelectionChanged?.invoke(selectedOperationKindName, target.id)
    }

    fun updateItems(newList: List<InspectedFileItem>) {
        selectedItems = newList
        onSelectedUrisChange?.invoke(newList.map { it.uri })
        if (newList.isEmpty()) {
            selectedOperationKindName = null
            selectedTargetFormatId = null
            accessErrorRaw = null
            onOperationSelectionChanged?.invoke(null, null)
        }
    }

    if (onBack != null) {
        BackHandler { onBack() }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            FiloTopAppBar(
                title = "پردازش هوشمند فایل",
                subtitle = if (selectedItems.isEmpty()) {
                    "فایل را انتخاب کنید تا قابلیت‌های قابل اجرا نمایش داده شود"
                } else {
                    "${PersianNumberFormatter.formatInteger(selectedItems.size.toLong())} فایل آماده بررسی"
                },
                onBack = onBack,
                backButtonTestTag = if (onBack != null) "convert_back_button" else null,
                actions = {
                    IconButton(
                        onClick = onOpenFormatMatrix,
                        modifier = Modifier.testTag("convert_open_matrix_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Apps,
                            contentDescription = "فهرست فرمت‌های پشتیبانی‌شده"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val maxContentWidth = if (maxWidth >= 600.dp) 740.dp else 600.dp

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("convert_lazy_column"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (selectedItems.isEmpty() && !isInspecting) {
                    item(key = "empty_pick_state") {
                        FiloEmptyState(
                            icon = Icons.Outlined.FileOpen,
                            title = "هنوز فایلی انتخاب نشده است",
                            subtitle = "یک یا چند فایل از حافظه دستگاه انتخاب کنید تا برنامه به‌صورت خودکار نوع آن را تشخیص دهد و قابلیت‌های قابل انجام را نمایش دهد.",
                            actionLabel = "انتخاب فایل از حافظه دستگاه",
                            actionIcon = Icons.Outlined.FileOpen,
                            actionTestTag = "convert_pick_files_button",
                            onAction = { filePickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        )
                    }

                    if (recentFiles.isNotEmpty()) {
                        item(key = "recent_quick_pick") {
                            FiloSurfaceCard(
                                modifier = Modifier
                                    .widthIn(max = maxContentWidth)
                                    .fillMaxWidth(),
                                contentPadding = 14.dp
                            ) {
                                Text(
                                    text = "فایل‌های اخیر:",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    recentFiles.take(6).forEach { recent ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                scope.launch { inspectAndAddUris(listOf(Uri.parse(recent.uriString))) }
                                            },
                                            leadingIcon = { BidiFormatChip(label = recent.formatId) },
                                            label = {
                                                BidiLtrText(
                                                    text = recent.displayName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    modifier = Modifier.widthIn(max = 150.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item(key = "inspected_files") {
                        InspectedFilesCard(
                            items = selectedItems,
                            onPickFiles = { filePickerLauncher.launch(arrayOf("*/*")) },
                            onAddMoreFiles = { filePickerLauncher.launch(arrayOf("*/*")) },
                            onRemoveAt = { idx ->
                                updateItems(selectedItems.filterIndexed { i, _ -> i != idx })
                            },
                            onRemoveInvalid = {
                                updateItems(selectedItems.filter { it.validation.isProcessable })
                            },
                            onClearAll = { updateItems(emptyList()) },
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        )
                    }
                }

                if (isInspecting) {
                    item(key = "inspecting_loading") {
                        FiloLoadingState(
                            message = "در حال بررسی ساختار، حجم و امضای واقعی فایل...",
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        )
                    }
                }

                if (!accessErrorRaw.isNullOrBlank()) {
                    item(key = "access_error_card") {
                        FiloErrorCard(
                            error = FiloErrorTranslator.fromRawMessage(accessErrorRaw),
                            primaryActionLabel = "انتخاب دوباره فایل",
                            onPrimaryAction = { filePickerLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth(),
                            cardTestTag = "convert_error_card"
                        )
                    }
                }

                if (selectedItems.isNotEmpty() && !isInspecting) {
                    if (capabilityPlan.multiFileHintsFa.isNotEmpty()) {
                        item(key = "multi_file_hints") {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = maxContentWidth)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                capabilityPlan.multiFileHintsFa.forEach { hint ->
                                    FiloStatusBanner(
                                        message = hint,
                                        tone = FiloStatusTone.INFO
                                    )
                                }
                            }
                        }
                    }

                    if (capabilityPlan.validFiles.isEmpty()) {
                        item(key = "no_valid_files_notice") {
                            FiloErrorCard(
                                error = FiloErrorTranslator.fromRawMessage(
                                    selectedItems.firstOrNull()?.validation?.diagnosticMessageFa
                                        ?: "هیچ فایل سالم و پشتیبانی‌شده‌ای برای اجرا وجود ندارد."
                                ),
                                primaryActionLabel = "انتخاب فایل دیگر",
                                onPrimaryAction = { filePickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .widthIn(max = maxContentWidth)
                                    .fillMaxWidth(),
                                cardTestTag = "convert_invalid_blocking_card"
                            )
                        }
                    }

                    item(key = "operations_section_header") {
                        FiloSectionHeader(
                            title = if (selectedItems.size == 1) {
                                "قابلیت‌های قابل انجام روی این فایل"
                            } else {
                                "قابلیت‌های قابل انجام روی فایل‌های انتخاب‌شده"
                            },
                            subtitle = "گزینه موردنظر را انتخاب کنید تا فقط تنظیمات همان عملیات نمایش داده شود",
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        )
                    }

                    items(
                        items = capabilityPlan.operations,
                        key = { it.kind.name }
                    ) { op ->
                        SmartOperationOptionCard(
                            option = op,
                            selected = selectedOperation?.kind == op.kind,
                            onClick = { selectOperation(op) },
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        )
                    }

                    if (selectedOperation != null) {
                        item(key = "contextual_settings_${selectedOperation.kind.name}") {
                            ContextualOperationSettingsCard(
                                operation = selectedOperation,
                                selectedTarget = selectedTarget,
                                onSelectTarget = { selectTarget(it) },
                                options = options,
                                onOptionsChange = { options = it },
                                inspectedItems = selectedItems,
                                modifier = Modifier
                                    .widthIn(max = maxContentWidth)
                                    .fillMaxWidth()
                            )
                        }

                        val isInlineInspectionOp =
                            selectedOperation.kind == SmartOperationKind.VIEW_SPECS ||
                                selectedOperation.kind == SmartOperationKind.ARCHIVE_LIST_CONTENTS

                        if (!isInlineInspectionOp && capabilityPlan.validFiles.isNotEmpty()) {
                            item(key = "execute_section") {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = maxContentWidth)
                                        .fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (capabilityPlan.invalidFiles.isNotEmpty()) {
                                        FiloStatusBanner(
                                            tone = FiloStatusTone.WARNING,
                                            message = "در میان فایل‌های انتخاب‌شده موارد نامعتبر یا خراب وجود دارد؛ ابتدا با دکمه «حذف فایل‌های نامعتبر از فهرست» آن‌ها را کنار بگذارید."
                                        )
                                    }

                                    val estimateTarget = selectedTarget
                                    if (estimateTarget != null &&
                                        selectedOperation.kind != SmartOperationKind.ARCHIVE_EXTRACT &&
                                        capabilityPlan.invalidFiles.isEmpty()
                                    ) {
                                        val sizeEstimate = remember(
                                            capabilityPlan.validFiles,
                                            estimateTarget,
                                            options,
                                            selectedOperation
                                        ) {
                                            OutputSizeEstimator.estimate(
                                                inputs = capabilityPlan.validFiles.map { it.effectiveFormat to it.sizeBytes },
                                                targetFormat = estimateTarget,
                                                options = options,
                                                combineIntoSingle = selectedOperation.combinesInputsIntoSingleOutput &&
                                                    capabilityPlan.validFiles.size > 1
                                            )
                                        }
                                        FiloGlassCard(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("convert_output_estimate_card"),
                                            contentPadding = 14.dp
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "برآورد حجم خروجی: ${
                                                        PersianNumberFormatter.formatFileSize(sizeEstimate.minBytes)
                                                    } تا ${
                                                        PersianNumberFormatter.formatFileSize(sizeEstimate.maxBytes)
                                                    }",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                FiloStatusPill(
                                                    label = "تقریبی",
                                                    tone = FiloStatusTone.INFO
                                                )
                                            }
                                            Text(
                                                text = sizeEstimate.noteFa,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    val canStart = capabilityPlan.validFiles.isNotEmpty() &&
                                        capabilityPlan.invalidFiles.isEmpty() &&
                                        selectedTarget != null &&
                                        !isStarting

                                    val countFa = PersianNumberFormatter.formatInteger(capabilityPlan.validFiles.size.toLong())
                                    val actionLabel = actionButtonLabel(selectedOperation.kind, countFa, selectedTarget)

                                    FiloPrimaryButton(
                                        text = actionLabel,
                                        icon = Icons.Outlined.PlayArrow,
                                        enabled = canStart,
                                        isLoading = isStarting,
                                        onClick = {
                                            val chosenTarget = selectedTarget ?: return@FiloPrimaryButton
                                            val validItems = capabilityPlan.validFiles
                                            if (validItems.isEmpty()) return@FiloPrimaryButton

                                            scope.launch {
                                                isStarting = true
                                                accessErrorRaw = null
                                                try {
                                                    val effectiveOptions = buildOptionsForOperation(
                                                        kind = selectedOperation.kind,
                                                        base = options
                                                    )
                                                    val overrideFormat = if (validItems.size == 1) {
                                                        validItems.first().effectiveFormat
                                                    } else {
                                                        null
                                                    }
                                                    val jobs = coordinator.enqueueAndStart(
                                                        uris = validItems.map { it.uri },
                                                        targetFormat = chosenTarget,
                                                        options = effectiveOptions,
                                                        overrideSourceFormat = overrideFormat,
                                                        combineMultipleInputsIntoSingleJob =
                                                            selectedOperation.combinesInputsIntoSingleOutput &&
                                                                validItems.size > 1
                                                    )
                                                    if (jobs.isNotEmpty()) {
                                                        onConversionStarted()
                                                    } else {
                                                        accessErrorRaw = "فایل معتبری برای شروع عملیات پیدا نشد."
                                                    }
                                                } catch (t: Throwable) {
                                                    accessErrorRaw = t.message ?: "خطا در اجرای عملیات درخواستی."
                                                } finally {
                                                    isStarting = false
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("start_conversion_button")
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

private fun buildOptionsForOperation(
    kind: SmartOperationKind,
    base: ConversionOptions
): ConversionOptions = when (kind) {
    SmartOperationKind.PDF_MERGE -> base.copy(pdfOperation = PdfOperation.MERGE)
    SmartOperationKind.PDF_COMPRESS -> base.copy(pdfOperation = PdfOperation.CONVERT_OR_COMPRESS)
    SmartOperationKind.PDF_SPLIT -> base.copy(pdfOperation = PdfOperation.SPLIT_PAGES)
    SmartOperationKind.PDF_ROTATE -> base.copy(pdfOperation = PdfOperation.ROTATE_90)
    SmartOperationKind.ARCHIVE_CREATE -> base.copy(archiveOperation = ArchiveOperation.CREATE_ARCHIVE)
    SmartOperationKind.ARCHIVE_EXTRACT -> base.copy(archiveOperation = ArchiveOperation.EXTRACT_ARCHIVE)
    SmartOperationKind.ARCHIVE_CONVERT -> base.copy(archiveOperation = ArchiveOperation.CONVERT_ARCHIVE)
    else -> base
}

private fun actionButtonLabel(
    kind: SmartOperationKind,
    countFa: String,
    target: FormatDescriptor?
): String = when (kind) {
    SmartOperationKind.ARCHIVE_EXTRACT -> "شروع استخراج مستقل فایل‌ها"
    SmartOperationKind.ARCHIVE_CREATE -> "شروع فشرده‌سازی (${countFa} فایل)"
    SmartOperationKind.PDF_MERGE -> "ادغام ${countFa} فایل PDF"
    SmartOperationKind.PDF_SPLIT -> "جداسازی صفحات PDF"
    SmartOperationKind.PDF_COMPRESS,
    SmartOperationKind.IMAGE_COMPRESS,
    SmartOperationKind.VIDEO_COMPRESS -> "شروع فشرده‌سازی (${countFa} فایل)"
    else -> if (target != null) "شروع عملیات ← ${target.id} (${countFa} فایل)" else "شروع عملیات (${countFa} فایل)"
}
