package com.filee.pro.feature.convert

import com.filee.pro.core.engineapi.ArchiveOperation
import com.filee.pro.core.engineapi.PdfOperation
import com.filee.pro.core.formats.ConversionRoutePlanner
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.formats.FormatRegistry
import com.filee.pro.core.formats.RoutePlanResult

data class SmartCapabilityPlan(
    val validFiles: List<InspectedFileItem>,
    val invalidFiles: List<InspectedFileItem>,
    val operations: List<SmartOperationOption>,
    val multiFileHintsFa: List<String>
)

object SmartOperationResolver {

    private val writableRasterImages = setOf("JPG", "PNG", "WEBP", "BMP", "ICO")
    private val rasterImagesForPdf = setOf("JPG", "PNG", "WEBP", "BMP", "GIF")
    private val readableArchiveIds = setOf("ZIP", "TAR", "TAR_GZ", "GZ", "TAR_BZ2", "TAR_XZ", "JAR", "CBZ", "SEVEN_Z")
    private val creatableArchiveFormats: List<FormatDescriptor> by lazy {
        listOf("ZIP", "TAR_GZ", "TAR", "TAR_BZ2", "TAR_XZ", "GZ")
            .mapNotNull(FormatRegistry::findById)
    }

    fun resolve(items: List<InspectedFileItem>): SmartCapabilityPlan {
        if (items.isEmpty()) {
            return SmartCapabilityPlan(
                validFiles = emptyList(),
                invalidFiles = emptyList(),
                operations = emptyList(),
                multiFileHintsFa = emptyList()
            )
        }

        val validFiles = items.filter { it.validation.isProcessable && it.effectiveFormat != null }
        val invalidFiles = items.filterNot { it.validation.isProcessable && it.effectiveFormat != null }

        val operations = mutableListOf<SmartOperationOption>()
        val hints = mutableListOf<String>()

        if (validFiles.isEmpty()) {
            // Only file specs/diagnostic card can be inspected when no valid file is present
            operations.add(
                SmartOperationOption(
                    kind = SmartOperationKind.VIEW_SPECS,
                    titleFa = "مشاهده مشخصات و گزارش بررسی فایل",
                    descriptionFa = "نمایش علت نامعتبر بودن فایل، اندازه و امضای واقعی شناسایی‌شده",
                    supportedTargets = emptyList(),
                    requiresTargetChoice = false
                )
            )
            return SmartCapabilityPlan(validFiles, invalidFiles, operations, hints)
        }

        val formats = validFiles.mapNotNull { it.effectiveFormat }
        val isSingle = validFiles.size == 1
        val firstFmt = formats.first()

        // Intersection of genuinely executable targets via ConversionRoutePlanner
        val commonTargets = computeCommonCompatibleTargets(formats)
        val commonTargetIds = commonTargets.mapTo(mutableSetOf()) { it.id }

        val allImages = formats.all { it.category == FormatCategory.IMAGE || it.category == FormatCategory.VECTOR }
        val allRasterPdfCompatible = formats.all { it.id in rasterImagesForPdf }
        val allPdfs = formats.all { it.id == "PDF" }
        val allVideos = formats.all { it.category == FormatCategory.VIDEO }
        val allAudios = formats.all { it.category == FormatCategory.AUDIO }
        val allSubtitles = formats.all { it.category == FormatCategory.SUBTITLE }
        val allArchives = formats.all { it.id in readableArchiveIds }
        val allDocsOrMarkup = formats.all {
            it.category in setOf(FormatCategory.DOCUMENT, FormatCategory.MARKUP, FormatCategory.PRESENTATION) &&
                it.id != "PDF"
        }
        val allSpreadsheetsOrData = formats.all {
            it.category in setOf(FormatCategory.SPREADSHEET, FormatCategory.DATA, FormatCategory.GEOSPATIAL, FormatCategory.CODE_CONFIG)
        }
        val allEbooks = formats.all { it.category == FormatCategory.EBOOK }
        val allCad3dFonts = formats.all {
            it.category in setOf(FormatCategory.CAD, FormatCategory.MODEL_3D, FormatCategory.FONT)
        }

        // 1. IMAGE / VECTOR OPERATIONS
        if (allImages) {
            val imageConversionTargets = commonTargets.filter {
                it.category == FormatCategory.IMAGE || it.category == FormatCategory.VECTOR
            }
            if (imageConversionTargets.isNotEmpty()) {
                val differentTargets = imageConversionTargets.filter {
                    !(isSingle && it.id == firstFmt.id)
                }.ifEmpty { imageConversionTargets }
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.IMAGE_CONVERT,
                        titleFa = "تبدیل فرمت تصویر",
                        descriptionFa = "تغییر فرمت تصویر به JPG، PNG، WebP، BMP یا ICO",
                        supportedTargets = differentTargets,
                        defaultTargetId = preferredTarget(differentTargets, listOf("WEBP", "JPG", "PNG"))
                    )
                )
            }

            val compressibleTargets = commonTargets.filter { it.id in setOf("JPG", "WEBP", "PNG") }
            if (compressibleTargets.isNotEmpty()) {
                val defaultCompressId = if (firstFmt.id in setOf("JPG", "WEBP", "PNG")) firstFmt.id else "JPG"
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.IMAGE_COMPRESS,
                        titleFa = "فشرده‌سازی و تنظیم کیفیت تصویر",
                        descriptionFa = "کاهش حجم تصویر با تنظیم دقیق درصد کیفیت",
                        supportedTargets = compressibleTargets,
                        defaultTargetId = defaultCompressId
                    )
                )
            }

            val editableTargets = commonTargets.filter { it.id in writableRasterImages }
            if (editableTargets.isNotEmpty()) {
                val defaultEditId = if (firstFmt.id in writableRasterImages) firstFmt.id else "PNG"
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.IMAGE_RESIZE_CROP,
                        titleFa = "تغییر اندازه و برش تصویر",
                        descriptionFa = "تنظیم عرض تصویر (۸۰۰، ۱۰۸۰ یا ۱۹۲۰ پیکسل) یا برش کادر",
                        supportedTargets = editableTargets,
                        defaultTargetId = defaultEditId
                    )
                )
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.IMAGE_EDIT,
                        titleFa = "چرخش، سیاه‌وسفید و حذف پس‌زمینه",
                        descriptionFa = "چرخش تصویر، حذف رنگ پس‌زمینه یکدست و پاک‌سازی اطلاعات EXIF",
                        supportedTargets = editableTargets,
                        defaultTargetId = defaultEditId
                    )
                )
            }

            if (allRasterPdfCompatible && "PDF" in commonTargetIds) {
                FormatRegistry.findById("PDF")?.let { pdfFmt ->
                    operations.add(
                        SmartOperationOption(
                            kind = SmartOperationKind.IMAGE_TO_PDF,
                            titleFa = if (isSingle) "تبدیل تصویر به PDF" else "ساخت PDF از تصاویر انتخاب‌شده",
                            descriptionFa = if (isSingle) {
                                "ذخیره این تصویر در قالب یک سند PDF استاندارد"
                            } else {
                                "ترکیب همه تصاویر انتخاب‌شده در صفحات یک فایل PDF واحد"
                            },
                            supportedTargets = listOf(pdfFmt),
                            defaultTargetId = "PDF",
                            requiresTargetChoice = false,
                            combinesInputsIntoSingleOutput = !isSingle
                        )
                    )
                }
            }
        }

        // 2. PDF OPERATIONS
        if (allPdfs) {
            val pdfFmt = FormatRegistry.findById("PDF")!!
            if (!isSingle) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.PDF_MERGE,
                        titleFa = "ادغام فایل‌های PDF",
                        descriptionFa = "چسباندن همه فایل‌های PDF انتخاب‌شده در یک سند واحد",
                        supportedTargets = listOf(pdfFmt),
                        defaultTargetId = "PDF",
                        requiresTargetChoice = false,
                        combinesInputsIntoSingleOutput = true,
                        defaultPdfOperation = PdfOperation.MERGE
                    )
                )
            }
            operations.add(
                SmartOperationOption(
                    kind = SmartOperationKind.PDF_COMPRESS,
                    titleFa = "فشرده‌سازی و بهینه‌سازی PDF",
                    descriptionFa = "کاهش حجم فایل PDF با بهینه‌سازی تصاویر داخلی",
                    supportedTargets = listOf(pdfFmt),
                    defaultTargetId = "PDF",
                    requiresTargetChoice = false,
                    defaultPdfOperation = PdfOperation.CONVERT_OR_COMPRESS
                )
            )
            if (isSingle) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.PDF_SPLIT,
                        titleFa = "جداسازی و استخراج صفحات PDF",
                        descriptionFa = "جدا کردن شماره صفحات دلخواه (مثلاً ۱ تا ۳ یا ۵) به فایل مستقل",
                        supportedTargets = listOf(pdfFmt),
                        defaultTargetId = "PDF",
                        requiresTargetChoice = false,
                        defaultPdfOperation = PdfOperation.SPLIT_PAGES
                    )
                )
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.PDF_ROTATE,
                        titleFa = "چرخش ۹۰ درجه صفحات PDF",
                        descriptionFa = "چرخاندن همه صفحات یا صفحات انتخابی سند به میزان ۹۰ درجه",
                        supportedTargets = listOf(pdfFmt),
                        defaultTargetId = "PDF",
                        requiresTargetChoice = false,
                        defaultPdfOperation = PdfOperation.ROTATE_90
                    )
                )
                val pdfImgTargets = listOf("PNG", "JPG", "WEBP").mapNotNull { id ->
                    if (id in commonTargetIds) FormatRegistry.findById(id) else null
                }
                if (pdfImgTargets.isNotEmpty()) {
                    operations.add(
                        SmartOperationOption(
                            kind = SmartOperationKind.PDF_TO_IMAGES,
                            titleFa = "تبدیل صفحات PDF به تصویر",
                            descriptionFa = "خروجی گرفتن از صفحات PDF به صورت عکس JPG، PNG یا WebP",
                            supportedTargets = pdfImgTargets,
                            defaultTargetId = "JPG"
                        )
                    )
                }
                val pdfTextTargets = listOf("TXT", "MD", "HTML").mapNotNull { id ->
                    if (id in commonTargetIds) FormatRegistry.findById(id) else null
                }
                if (pdfTextTargets.isNotEmpty()) {
                    operations.add(
                        SmartOperationOption(
                            kind = SmartOperationKind.PDF_TO_TEXT,
                            titleFa = "استخراج متن از PDF",
                            descriptionFa = "استخراج نوشته‌های سند PDF در قالب فایل متنی TXT، Markdown یا HTML",
                            supportedTargets = pdfTextTargets,
                            defaultTargetId = "TXT"
                        )
                    )
                }
            }
        }

        // 3. VIDEO OPERATIONS
        if (allVideos) {
            val videoTargets = commonTargets.filter { it.category == FormatCategory.VIDEO }
            if (videoTargets.isNotEmpty()) {
                val convertTargets = videoTargets.filter { !(isSingle && it.id == firstFmt.id) }.ifEmpty { videoTargets }
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.VIDEO_CONVERT,
                        titleFa = "تبدیل فرمت ویدیو",
                        descriptionFa = "تبدیل ویدیو به فرمت‌های استاندارد MP4، WebM یا 3GP",
                        supportedTargets = convertTargets,
                        defaultTargetId = preferredTarget(convertTargets, listOf("MP4", "WEBM", "THREE_GP"))
                    )
                )
                val compressDefault = if (firstFmt.id in setOf("MP4", "WEBM", "THREE_GP")) firstFmt.id else "MP4"
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.VIDEO_COMPRESS,
                        titleFa = "کاهش حجم و تغییر وضوح ویدیو",
                        descriptionFa = "تغییر وضوح به ۴۸۰p، ۷۲۰p یا ۱۰۸۰p برای کاهش حجم فایل",
                        supportedTargets = videoTargets,
                        defaultTargetId = compressDefault
                    )
                )
            }
            val audioFromVideoTargets = commonTargets.filter { it.category == FormatCategory.AUDIO }
            if (audioFromVideoTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.VIDEO_EXTRACT_AUDIO,
                        titleFa = "استخراج صدا از ویدیو",
                        descriptionFa = "ذخیره صدای ویدیو در قالب فایل صوتی M4A یا WAV",
                        supportedTargets = audioFromVideoTargets,
                        defaultTargetId = preferredTarget(audioFromVideoTargets, listOf("M4A", "WAV"))
                    )
                )
            }
            val frameTargets = commonTargets.filter { it.category == FormatCategory.IMAGE }
            if (isSingle && frameTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.VIDEO_EXTRACT_FRAME,
                        titleFa = "استخراج عکس از فریم ویدیو",
                        descriptionFa = "ذخیره تصویر یک لحظه مشخص از ویدیو به صورت عکس",
                        supportedTargets = frameTargets,
                        defaultTargetId = preferredTarget(frameTargets, listOf("JPG", "PNG", "WEBP"))
                    )
                )
            }
        }

        // 4. AUDIO OPERATIONS
        if (allAudios) {
            val audioTargets = commonTargets.filter { it.category == FormatCategory.AUDIO }
            if (audioTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.AUDIO_CONVERT,
                        titleFa = "تبدیل فرمت و بهینه‌سازی صدا",
                        descriptionFa = "تبدیل صدا به فرمت فشرده و استاندارد M4A یا صدای بدون افت WAV",
                        supportedTargets = audioTargets,
                        defaultTargetId = preferredTarget(audioTargets, listOf("M4A", "WAV"))
                    )
                )
            }
        }

        // 5. ARCHIVE OPERATIONS (only when all selected valid files are valid readable archives)
        if (allArchives && isSingle) {
            val extractTarget = if (firstFmt.canWrite) firstFmt else (FormatRegistry.findById("ZIP") ?: firstFmt)
            operations.add(
                SmartOperationOption(
                    kind = SmartOperationKind.ARCHIVE_EXTRACT,
                    titleFa = "استخراج فایل‌های داخل بایگانی",
                    descriptionFa = "باز کردن بایگانی و ذخیره مستقل همه فایل‌های داخل آن",
                    supportedTargets = listOf(extractTarget),
                    defaultTargetId = extractTarget.id,
                    requiresTargetChoice = false,
                    defaultArchiveOperation = ArchiveOperation.EXTRACT_ARCHIVE
                )
            )
            operations.add(
                SmartOperationOption(
                    kind = SmartOperationKind.ARCHIVE_LIST_CONTENTS,
                    titleFa = "مشاهده فهرست فایل‌های داخل بایگانی",
                    descriptionFa = "بررسی نام و حجم فایل‌های داخل بایگانی قبل از استخراج",
                    supportedTargets = emptyList(),
                    requiresTargetChoice = false
                )
            )
            val archiveTargets = commonTargets.filter {
                (it.category == FormatCategory.ARCHIVE || it.id == "JAR") && it.id != firstFmt.id
            }
            if (archiveTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.ARCHIVE_CONVERT,
                        titleFa = "تبدیل فرمت بایگانی",
                        descriptionFa = "تبدیل بسته فشرده به فرمت دیگر مانند ZIP، TAR یا TAR.GZ",
                        supportedTargets = archiveTargets,
                        defaultTargetId = preferredTarget(archiveTargets, listOf("ZIP", "TAR_GZ", "TAR")),
                        defaultArchiveOperation = ArchiveOperation.CONVERT_ARCHIVE
                    )
                )
            }
        }

        // 6. DOCUMENTS & MARKUP
        if (allDocsOrMarkup) {
            if ("PDF" in commonTargetIds) {
                FormatRegistry.findById("PDF")?.let { pdfFmt ->
                    operations.add(
                        SmartOperationOption(
                            kind = SmartOperationKind.DOCUMENT_TO_PDF,
                            titleFa = "تبدیل سند به PDF",
                            descriptionFa = "خروجی گرفتن از متن یا سند در قالب فایل استاندارد PDF",
                            supportedTargets = listOf(pdfFmt),
                            defaultTargetId = "PDF",
                            requiresTargetChoice = false
                        )
                    )
                }
            }
            val docTargets = commonTargets.filter {
                it.id in setOf("TXT", "MD", "HTML", "RTF", "DOCX") &&
                    !(isSingle && it.id == firstFmt.id)
            }
            if (docTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.DOCUMENT_CONVERT,
                        titleFa = "تبدیل فرمت سند و متن",
                        descriptionFa = "تبدیل بین TXT، Markdown، HTML، RTF و Word",
                        supportedTargets = docTargets,
                        defaultTargetId = preferredTarget(docTargets, listOf("DOCX", "HTML", "MD", "TXT"))
                    )
                )
            } else if ("TXT" in commonTargetIds && !(isSingle && firstFmt.id == "TXT")) {
                FormatRegistry.findById("TXT")?.let { txtFmt ->
                    operations.add(
                        SmartOperationOption(
                            kind = SmartOperationKind.TEXT_EXTRACT,
                            titleFa = "استخراج متن ساده (TXT)",
                            descriptionFa = "ذخیره محتوای متنی فایل به‌صورت متن ساده",
                            supportedTargets = listOf(txtFmt),
                            defaultTargetId = "TXT",
                            requiresTargetChoice = false
                        )
                    )
                }
            }
        }

        // 7. SPREADSHEETS, STRUCTURED DATA & GEOSPATIAL
        if (allSpreadsheetsOrData) {
            val dataTargets = commonTargets.filter { !(isSingle && it.id == firstFmt.id) }.ifEmpty { commonTargets }
            if (dataTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.SPREADSHEET_DATA_CONVERT,
                        titleFa = "تبدیل فرمت جدول یا داده",
                        descriptionFa = "تبدیل ساختاری بین اکسل، CSV، TSV، JSON، YAML، XML و داده‌های نقشه",
                        supportedTargets = dataTargets,
                        defaultTargetId = preferredTarget(dataTargets, listOf("CSV", "XLSX", "JSON", "YAML", "PDF"))
                    )
                )
            }
        }

        // 8. EBOOKS
        if (allEbooks) {
            val ebookTargets = commonTargets.filter { !(isSingle && it.id == firstFmt.id) }
            if (ebookTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.EBOOK_CONVERT,
                        titleFa = "تبدیل کتاب الکترونیک",
                        descriptionFa = "تبدیل کتاب یا کمیک‌بوک به PDF، EPUB، FB2، HTML یا متن",
                        supportedTargets = ebookTargets,
                        defaultTargetId = preferredTarget(ebookTargets, listOf("PDF", "EPUB", "TXT", "JPG"))
                    )
                )
            }
        }

        // 9. SUBTITLES
        if (allSubtitles) {
            val subTargets = commonTargets.filter { !(isSingle && it.id == firstFmt.id) }
            if (subTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.SUBTITLE_CONVERT,
                        titleFa = "تبدیل فرمت زیرنویس",
                        descriptionFa = "تبدیل زیرنویس بین SRT، WebVTT، ASS/SSA، LRC و متن ساده",
                        supportedTargets = subTargets,
                        defaultTargetId = preferredTarget(subTargets, listOf("SRT", "VTT", "TXT"))
                    )
                )
            }
        }

        // 10. CAD / 3D / FONTS
        if (allCad3dFonts) {
            val specializedTargets = commonTargets.filter { !(isSingle && it.id == firstFmt.id) }
            if (specializedTargets.isNotEmpty()) {
                operations.add(
                    SmartOperationOption(
                        kind = SmartOperationKind.CAD_3D_FONT_CONVERT,
                        titleFa = "تبدیل فایل مهندسی، سه‌بعدی یا فونت",
                        descriptionFa = "تبدیل به فرمت‌های سازگار آفلاین برای این نوع فایل",
                        supportedTargets = specializedTargets,
                        defaultTargetId = specializedTargets.first().id
                    )
                )
            }
        }

        // 11. MIXED-TYPE BATCH COMPATIBILITY HINTS & ARCHIVE CREATION
        if (!isSingle) {
            val categoriesCount = formats.map { it.category }.toSet().size
            if (categoriesCount > 1 || (!allImages && formats.any { it.category == FormatCategory.IMAGE }) ||
                (!allPdfs && formats.any { it.id == "PDF" })
            ) {
                val hasCommonConversion = operations.isNotEmpty()
                if (!hasCommonConversion) {
                    hints.add("فایل‌های انتخاب‌شده هم‌نوع نیستند؛ بنابراین عملیات مشترک تبدیل فرمت برای همه آن‌ها فعال نیست، اما می‌توانید همه را در یک فایل فشرده بسته‌بندی کنید.")
                }
                if (formats.any { it.id == "PDF" } && !allPdfs) {
                    hints.add("عملیات «ادغام PDF» فقط زمانی فعال می‌شود که تمام فایل‌های انتخاب‌شده PDF باشند.")
                }
                if (formats.any { it.id in rasterImagesForPdf } && !allRasterPdfCompatible) {
                    hints.add("عملیات «تبدیل تصویر به PDF» فقط زمانی فعال می‌شود که همه فایل‌های انتخاب‌شده تصویر باشند.")
                }
            } else if (commonTargets.isEmpty() && operations.isEmpty()) {
                hints.add("برای این مجموعه فایل‌ها مقصد تبدیلی مشترک یافت نشد، اما می‌توانید همه را در یک بایگانی فشرده کنید.")
            }
        }

        // Archive creation is ALWAYS available for >= 1 valid file(s), including mixed formats!
        // Skip GZ when multiple files are selected (GZ only compresses a single file).
        val archivePackTargets = if (isSingle) {
            creatableArchiveFormats
        } else {
            creatableArchiveFormats.filter { it.id != "GZ" }
        }
        operations.add(
            SmartOperationOption(
                kind = SmartOperationKind.ARCHIVE_CREATE,
                titleFa = if (isSingle) "فشرده‌سازی و ساخت فایل بایگانی" else "فشرده‌سازی همه فایل‌ها در یک بسته",
                descriptionFa = if (isSingle) {
                    "قرار دادن فایل در یک بسته فشرده ZIP یا TAR برای کاهش حجم و اشتراک‌گذاری"
                } else {
                    "بسته‌بندی تمام فایل‌های انتخاب‌شده (حتی با فرمت‌های متفاوت) در یک فایل ZIP یا TAR"
                },
                supportedTargets = archivePackTargets,
                defaultTargetId = "ZIP",
                combinesInputsIntoSingleOutput = !isSingle,
                defaultArchiveOperation = ArchiveOperation.CREATE_ARCHIVE
            )
        )

        // Universal inspection op at the end
        operations.add(
            SmartOperationOption(
                kind = SmartOperationKind.VIEW_SPECS,
                titleFa = "مشاهده مشخصات کامل فایل",
                descriptionFa = "نمایش نوع واقعی، امضای فایل، ابعاد/مدت/صفحات و جزئیات فنی",
                supportedTargets = emptyList(),
                requiresTargetChoice = false
            )
        )

        return SmartCapabilityPlan(
            validFiles = validFiles,
            invalidFiles = invalidFiles,
            operations = operations,
            multiFileHintsFa = hints
        )
    }

    private fun computeCommonCompatibleTargets(formats: List<FormatDescriptor>): List<FormatDescriptor> {
        if (formats.isEmpty()) return emptyList()
        var intersection = ConversionRoutePlanner.compatibleTargetsFor(formats.first())
            .filter { target ->
                target.canWrite && ConversionRoutePlanner.planRoute(formats.first(), target) is RoutePlanResult.Supported
            }
        for (fmt in formats.drop(1)) {
            val allowedIds = ConversionRoutePlanner.compatibleTargetsFor(fmt)
                .filter { target ->
                    target.canWrite && ConversionRoutePlanner.planRoute(fmt, target) is RoutePlanResult.Supported
                }
                .mapTo(mutableSetOf()) { it.id }
            intersection = intersection.filter { it.id in allowedIds }
        }
        return intersection
    }

    private fun preferredTarget(targets: List<FormatDescriptor>, preferenceOrder: List<String>): String? {
        for (id in preferenceOrder) {
            if (targets.any { it.id == id }) return id
        }
        return targets.firstOrNull()?.id
    }
}
