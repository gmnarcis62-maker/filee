package com.filee.pro.feature.convert

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.filee.pro.core.conversion.ConversionCoordinator
import com.filee.pro.core.domain.conversion.ConversionHistoryEntry
import com.filee.pro.core.domain.conversion.ConversionJob
import com.filee.pro.core.domain.conversion.ConversionQueueRepository
import com.filee.pro.core.domain.conversion.HistoryRepository
import com.filee.pro.core.domain.conversion.JobStatus
import com.filee.pro.core.domain.conversion.RecentFileEntry
import com.filee.pro.core.domain.conversion.RecentFilesRepository
import com.filee.pro.core.engineapi.ConversionEngine
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.EngineDescriptor
import com.filee.pro.core.engineapi.EngineRegistry
import com.filee.pro.core.formats.FormatCategory
import com.filee.pro.core.formats.FormatDescriptor
import com.filee.pro.core.storage.SafFileManager
import com.filee.pro.core.ui.theme.FileeTheme
import com.filee.pro.core.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConvertScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildTestCoordinator(context: Context): Pair<SafFileManager, ConversionCoordinator> {
        val safFileManager = SafFileManager(context)
        val queueRepo = object : ConversionQueueRepository {
            private val state = MutableStateFlow<List<ConversionJob>>(emptyList())
            override val jobs: Flow<List<ConversionJob>> = state
            override suspend fun getJob(jobId: String): ConversionJob? = state.value.firstOrNull { it.id == jobId }
            override suspend fun enqueueJobs(jobs: List<ConversionJob>) { state.value = jobs }
            override suspend fun updateProgress(jobId: String, status: JobStatus, progressPercent: Int, stageFa: String, engineId: String?) {}
            override suspend fun markCompleted(jobId: String, outputUri: String?, outputFilePath: String?, outputName: String, outputMimeType: String, outputSizeBytes: Long, stageFa: String, engineId: String) {}
            override suspend fun markFailed(jobId: String, errorMessageFa: String) {}
            override suspend fun markCancelled(jobId: String) {}
            override suspend fun retryJob(jobId: String) {}
            override suspend fun removeJob(jobId: String) {}
            override suspend fun clearCompleted() {}
        }
        val historyRepo = object : HistoryRepository {
            override val history: Flow<List<ConversionHistoryEntry>> = MutableStateFlow(emptyList())
            override suspend fun record(entry: ConversionHistoryEntry) {}
            override suspend fun deleteEntry(id: String) {}
            override suspend fun clearAll() {}
        }
        val recentRepo = object : RecentFilesRepository {
            override val recentFiles: Flow<List<RecentFileEntry>> = MutableStateFlow(emptyList())
            override suspend fun recordRecent(entry: RecentFileEntry) {}
            override suspend fun clearRecent() {}
        }
        val emptyRegistry = object : EngineRegistry {
            override fun allDescriptors(): List<EngineDescriptor> = emptyList()
            override fun engineById(engineId: String): ConversionEngine? = null
            override fun findEngine(input: FormatDescriptor, target: FormatDescriptor, options: ConversionOptions): ConversionEngine? = null
        }
        val coordinator = ConversionCoordinator(
            safFileManager = safFileManager,
            engineRegistry = emptyRegistry,
            queueRepository = queueRepo,
            historyRepository = historyRepo,
            recentFilesRepository = recentRepo
        )
        return safFileManager to coordinator
    }

    @Test
    fun inspectsImageShowsOnlyImageOperationsAndContextualTargets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (safFileManager, coordinator) = buildTestCoordinator(context)
        val tempPng = File(context.cacheDir, "test_sample.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        }

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                ConvertScreen(
                    safFileManager = safFileManager,
                    coordinator = coordinator,
                    preselectedUris = listOf(Uri.fromFile(tempPng)),
                    initialCategory = FormatCategory.IMAGE
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("inspected_file_row_0").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("test_sample.png").assertIsDisplayed()
        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("smart_op_IMAGE_CONVERT"))
        composeRule.onAllNodesWithTag("smart_op_PDF_SPLIT").assertCountEquals(0)
        composeRule.onAllNodesWithTag("smart_op_ARCHIVE_EXTRACT").assertCountEquals(0)
        composeRule.onNodeWithTag("smart_op_IMAGE_CONVERT").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("target_format_chip_WEBP"))
        composeRule.onNodeWithTag("target_format_chip_WEBP").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("convert_output_estimate_card"))
        composeRule.onNodeWithTag("convert_output_estimate_card").assertIsDisplayed()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("start_conversion_button"))
        composeRule.onNodeWithTag("start_conversion_button").assertIsEnabled()
    }

    @Test
    fun validZipDisplaysInlineArchiveContentsPreviewAndExtractOption() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (safFileManager, coordinator) = buildTestCoordinator(context)
        val zipFile = File(context.cacheDir, "archive_preview_test.zip").apply {
            ZipOutputStream(outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("docs/readme.txt"))
                zos.write("hello filee pro".toByteArray())
                zos.closeEntry()
            }
        }

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                ConvertScreen(
                    safFileManager = safFileManager,
                    coordinator = coordinator,
                    preselectedUris = listOf(Uri.fromFile(zipFile))
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("inspected_file_row_0").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("smart_op_ARCHIVE_EXTRACT"))
        composeRule.onNodeWithTag("smart_op_ARCHIVE_EXTRACT").assertIsDisplayed()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("smart_op_ARCHIVE_LIST_CONTENTS"))
        composeRule.onNodeWithTag("smart_op_ARCHIVE_LIST_CONTENTS").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("archive_contents_preview_box"))
        composeRule.onNodeWithTag("archive_contents_preview_box").assertIsDisplayed()
        composeRule.onNodeWithText("docs/readme.txt").assertIsDisplayed()
    }

    @Test
    fun corruptZeroByteZipBlocksArchiveActionsAndShowsFriendlyErrorCard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (safFileManager, coordinator) = buildTestCoordinator(context)
        val zeroZip = File(context.cacheDir, "corrupt_zero.zip").apply {
            writeBytes(ByteArray(256))
        }

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                ConvertScreen(
                    safFileManager = safFileManager,
                    coordinator = coordinator,
                    preselectedUris = listOf(Uri.fromFile(zeroZip))
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("file_invalid_error_card_0").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("file_invalid_error_card_0").assertIsDisplayed()
        composeRule.onAllNodesWithTag("smart_op_ARCHIVE_EXTRACT").assertCountEquals(0)
        composeRule.onAllNodesWithTag("start_conversion_button").assertCountEquals(0)
        composeRule.onNodeWithTag("convert_lazy_column")
            .performScrollToNode(hasTestTag("convert_invalid_blocking_card"))
        composeRule.onNodeWithTag("convert_invalid_blocking_card").assertIsDisplayed()
    }
}
