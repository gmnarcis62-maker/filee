package com.filee.pro.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.filee.pro.core.ui.components.FiloConfirmDialog
import com.filee.pro.core.ui.components.FiloErrorCard
import com.filee.pro.core.ui.components.FiloErrorTranslator
import com.filee.pro.core.ui.components.FiloHelperTip
import com.filee.pro.core.ui.components.FiloModeSelectorCard
import com.filee.pro.core.ui.components.FiloStepBadgeHeader
import com.filee.pro.core.ui.theme.FileeTheme
import com.filee.pro.core.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FiloComponentsPhaseBTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun errorTranslatorTurnsRaw0x0SignatureIntoBeginnerFriendlyPersianGuidance() {
        val translated = FiloErrorTranslator.fromRawMessage("Unexpected record signature: 0x0")

        assertFalse(translated.isCancelled)
        assertFalse(translated.title.contains("0x0"))
        assertFalse(translated.explanation.contains("Unexpected record signature"))
        assertTrue(translated.title.contains("فایل فشرده"))
        assertTrue(translated.likelyCause.isNotBlank())
        assertTrue(translated.suggestedSolution.isNotBlank())
    }

    @Test
    fun errorTranslatorHandlesPasswordStorageAndCancelledCasesCleanly() {
        val passwordErr = FiloErrorTranslator.fromRawMessage("PasswordRequiredException")
        assertTrue(passwordErr.title.contains("رمز"))

        val diskErr = FiloErrorTranslator.fromRawMessage("No space left on device (ENOSPC)")
        assertTrue(diskErr.title.contains("حافظه") || diskErr.title.contains("فضای"))

        val cancelled = FiloErrorTranslator.fromRawMessage("تبدیل توسط کاربر لغو شد.", isCancelled = true)
        assertTrue(cancelled.isCancelled)
        assertTrue(cancelled.title.contains("متوقف"))
    }

    @Test
    fun errorCardDisplaysDiagnosticSectionsAndFiresRetryAction() {
        var retried = false
        val friendly = FiloErrorTranslator.fromRawMessage("Unexpected record signature: 0x0")

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                FiloErrorCard(
                    error = friendly,
                    primaryActionLabel = "تلاش مجدد",
                    onPrimaryAction = { retried = true },
                    cardTestTag = "test_error_card",
                    primaryActionTestTag = "test_error_retry"
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_error_card").assertIsDisplayed()
        composeRule.onNodeWithText(friendly.title).assertIsDisplayed()
        composeRule.onNodeWithTag("test_error_retry").performClick()
        assertEquals(true, retried)
    }

    @Test
    fun confirmDialogRendersAndTriggersConfirmCallback() {
        var confirmed = false

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.DARK, dynamicColor = false) {
                FiloConfirmDialog(
                    title = "حذف مورد",
                    message = "آیا مطمئن هستید؟",
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                    confirmTestTag = "test_confirm_btn"
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_confirm_btn").assertIsDisplayed().performClick()
        assertTrue(confirmed)
    }

    @Test
    fun guidedStepComponentsAndModeSelectorRenderAndTriggerClick() {
        var modeClicked = false

        composeRule.setContent {
            FileeTheme(themePreference = ThemePreference.LIGHT, dynamicColor = false) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FiloStepBadgeHeader(
                        stepNumber = "۱",
                        title = "انتخاب فایل",
                        subtitle = "فایل مورد نظر را انتخاب کنید"
                    )
                    FiloHelperTip(
                        title = "راهنما",
                        message = "برای مبتدی‌ها تنظیمات پیش‌فرض بهترین کیفیت را دارد."
                    )
                    FiloModeSelectorCard(
                        title = "فشرده‌سازی فایل",
                        subtitle = "ساخت فایل ZIP یا TAR در یک مرحله",
                        icon = Icons.Outlined.Archive,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = { modeClicked = true }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("انتخاب فایل").assertIsDisplayed()
        composeRule.onNodeWithText("فشرده‌سازی فایل").assertIsDisplayed().performClick()
        assertTrue(modeClicked)
    }
}
