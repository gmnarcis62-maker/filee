package com.filee.pro.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filee.pro.core.ui.theme.FiloThemeTokens

@Immutable
data class FiloFriendlyError(
    val title: String,
    val explanation: String,
    val likelyCause: String,
    val suggestedSolution: String,
    val isCancelled: Boolean = false
)

object FiloErrorTranslator {

    fun fromRawMessage(
        rawMessage: String?,
        isCancelled: Boolean = false
    ): FiloFriendlyError {
        val raw = rawMessage?.trim().orEmpty()
        val lower = raw.lowercase()

        if (isCancelled || lower.contains("لغو شد") || lower.contains("توسط کاربر لغو")) {
            return FiloFriendlyError(
                title = "پردازش توسط شما متوقف شد",
                explanation = "عملیات پیش از تکمیل متوقف شد و فایل خروجی نیمه‌کاره ذخیره نشد.",
                likelyCause = "درخواست لغو از طرف کاربر یا بسته‌شدن صف فعال.",
                suggestedSolution = "هر زمان مایل بودید می‌توانید با دکمه «تلاش مجدد» کار را دوباره اجرا کنید.",
                isCancelled = true
            )
        }

        if (lower.contains("password") ||
            lower.contains("encryption") ||
            raw.contains("رمزگذاری") ||
            raw.contains("رمز عبور")
        ) {
            return FiloFriendlyError(
                title = "فایل فشرده دارای رمز عبور است",
                explanation = "این بایگانی قفل است و در حالت آفلاین فعلی بدون رمز باز نمی‌شود.",
                likelyCause = "فایل هنگام ساخت با رمز محافظت شده است.",
                suggestedSolution = "ابتدا رمز فایل را با ابزار مبدأ بردارید و نسخه بدون رمز را انتخاب کنید."
            )
        }

        if (lower.contains("unexpected record signature") ||
            lower.contains("0x0") ||
            lower.contains("zipexception") ||
            lower.contains("premature eof") ||
            lower.contains("central directory") ||
            raw.contains("ناقص") ||
            raw.contains("آسیب") ||
            raw.contains("بایگانی ورودی") ||
            raw.contains("فایل فشرده معتبر نیست") ||
            raw.contains("مطابقت ندارد")
        ) {
            return FiloFriendlyError(
                title = "فایل فشرده سالم نیست یا پسوند اشتباه دارد",
                explanation = "برنامه نتوانست ساختار استاندارد فایل فشرده را داخل این فایل پیدا کند.",
                likelyCause = "احتمالاً فایل هنگام دانلود ناقص مانده، کاملاً صفر شده یا یک فایل غیرفشرده (مثل عکس یا صفحه وب) با پسوند ZIP نام‌گذاری شده است.",
                suggestedSolution = "فایل را دوباره دانلود کنید یا مطمئن شوید فایل واقعاً یک بایگانی سالم است."
            )
        }

        if (raw.contains("خالی است") ||
            raw.contains("صفر بایت") ||
            lower.contains("empty") ||
            lower.contains("0 bytes")
        ) {
            return FiloFriendlyError(
                title = "فایل انتخاب‌شده خالی است",
                explanation = "درون این فایل هیچ داده یا محتوای قابل پردازشی وجود ندارد.",
                likelyCause = "دانلود فایل ناتمام مانده یا فایل با حجم صفر روی حافظه ذخیره شده است.",
                suggestedSolution = "یک فایل سالم و غیرصفر از حافظه دستگاه انتخاب کنید."
            )
        }

        if (raw.contains("Zip-Slip", ignoreCase = true) || raw.contains("پیمایش مسیر")) {
            return FiloFriendlyError(
                title = "مسیر فایل داخل بایگانی ناامن تشخیص داده شد",
                explanation = "برای محافظت از حافظه دستگاه، استخراج فایل‌های دارای مسیر خارج از پوشه مسدود شد.",
                likelyCause = "فایل فشرده از منبع نامعتبر ساخته شده و ساختار مسیر مشکوک دارد.",
                suggestedSolution = "از فایل‌های مطمئن استفاده کنید یا آن را با ابزار بررسی امنیتی باز کنید."
            )
        }

        if (raw.contains("فضای آزاد") ||
            raw.contains("فضای کافی") ||
            lower.contains("enospc") ||
            lower.contains("no space")
        ) {
            return FiloFriendlyError(
                title = "فضای ذخیره‌سازی دستگاه کافی نیست",
                explanation = "برای کپی فایل ورودی و ساخت خروجی جدید، حافظه آزاد کافی در دسترس نبود.",
                likelyCause = "حافظه داخلی گوشی پر است یا فایل خروجی بسیار بزرگ است.",
                suggestedSolution = "چند فایل غیرضروری یا تاریخچه قدیمی را پاک کنید و دوباره امتحان کنید."
            )
        }

        if (raw.contains("دسترسی") ||
            raw.contains("منقضی") ||
            lower.contains("securityexception") ||
            lower.contains("permission")
        ) {
            return FiloFriendlyError(
                title = "امکان خواندن یا نوشتن فایل وجود ندارد",
                explanation = "اجازه دسترسی موقت اندروید به فایل انتخاب‌شده به پایان رسیده یا فایل جابه‌جا شده است.",
                likelyCause = "فایل از پوشه دیگری حذف شده یا پس از بستن برنامه مجوز موقت آن منقضی شده است.",
                suggestedSolution = "روی «انتخاب دوباره فایل» بزنید و فایل را از پوشه اصلی انتخاب کنید."
            )
        }

        if (lower.contains("outofmemory") || raw.contains("حافظه") || raw.contains("حد مجاز امنیتی")) {
            return FiloFriendlyError(
                title = "حجم فایل برای پردازش یک‌جا بیش از حد زیاد است",
                explanation = "اندازه یا تعداد فایل‌های داخلی از محدودیت ایمن حافظه موقت فراتر رفت.",
                likelyCause = "رزولوشن بسیار بالای تصویر/PDF یا وجود هزاران فایل در یک بایگانی.",
                suggestedSolution = "برای تصاویر ابعاد کوچک‌تر انتخاب کنید یا فایل را در چند بخش کوچک‌تر پردازش کنید."
            )
        }

        if (raw.contains("دسکتاپ") ||
            raw.contains("پشتیبانی نمی‌شود") ||
            raw.contains("تعریف نشده") ||
            raw.contains("RAR", ignoreCase = true)
        ) {
            return FiloFriendlyError(
                title = "این تبدیل به‌صورت آفلاین پشتیبانی نمی‌شود",
                explanation = if (isReadablePersian(raw)) raw else "فرمت فایل ورودی یا خروجی انتخاب‌شده با موتورهای آفلاین موبایل سازگار نیست.",
                likelyCause = "فرمت انحصاری (مانند RAR یا DWG) یا ترکیب ناسازگار ورودی و خروجی.",
                suggestedSolution = "یک فرمت خروجی سازگار دیگر انتخاب کنید یا راهنمای «فرمت‌ها» را ببینید."
            )
        }

        if (lower.contains("mediacodec") ||
            lower.contains("transformer") ||
            raw.contains("ویدیو") ||
            raw.contains("کدک")
        ) {
            return FiloFriendlyError(
                title = "خطا در پردازش ویدیو یا صدا",
                explanation = "کدک سخت‌افزاری دستگاه نتوانست این فایل رسانه‌ای را رمزگشایی یا تبدیل کند.",
                likelyCause = "فرمت کدگذاری غیرمتعارف یا پشتیبانی‌نشدن وضوح انتخاب‌شده توسط سخت‌افزار گوشی.",
                suggestedSolution = "وضوح پایین‌تر (مثلاً ۷۲۰p) را انتخاب کنید یا فرمت خروجی را روی MP4/M4A بگذارید."
            )
        }

        val cleanExplanation = if (isReadablePersian(raw) && !containsRawStackJargon(raw)) {
            raw
        } else {
            "در حین خواندن یا تبدیل فایل خطای غیرمنتظره‌ای رخ داد و عملیات کامل نشد."
        }

        return FiloFriendlyError(
            title = "عملیات با خطا متوقف شد",
            explanation = cleanExplanation,
            likelyCause = "فایل ورودی ممکن است خراب باشد، فرمت واقعی آن با پسوند متفاوت باشد یا تنظیمات خروجی با آن سازگار نباشد.",
            suggestedSolution = "فایل دیگری را امتحان کنید یا با تنظیمات پیش‌فرض دوباره تلاش کنید."
        )
    }

    private fun isReadablePersian(text: String): Boolean {
        if (text.isBlank()) return false
        return text.any { ch -> ch in '\u0600'..'\u06FF' }
    }

    private fun containsRawStackJargon(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("exception") ||
            lower.contains("nullpointer") ||
            lower.contains("0x0") ||
            lower.contains("stacktrace") ||
            lower.contains("java.") ||
            lower.contains("org.apache.")
    }
}

@Composable
fun FiloErrorCard(
    error: FiloFriendlyError,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    cardTestTag: String? = null,
    primaryActionTestTag: String? = null,
    secondaryActionTestTag: String? = null
) {
    val tokens = FiloThemeTokens.colors
    val containerColor = if (error.isCancelled) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
    }
    val contentColor = if (error.isCancelled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }
    val borderColor = if (error.isCancelled) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
    }
    val headerIcon = if (error.isCancelled) Icons.Outlined.Cancel else Icons.Outlined.ErrorOutline

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .let { if (cardTestTag != null) it.testTag(cardTestTag) else it },
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
            }

            Text(
                text = error.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor
            )

            if (!error.isCancelled) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "علت احتمالی: ${error.likelyCause}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lightbulb,
                                contentDescription = null,
                                tint = tokens.info,
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(top = 1.dp)
                            )
                            Text(
                                text = "راه‌حل پیشنهادی: ${error.suggestedSolution}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if ((primaryActionLabel != null && onPrimaryAction != null) ||
                (secondaryActionLabel != null && onSecondaryAction != null)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (primaryActionLabel != null && onPrimaryAction != null) {
                        Button(
                            onClick = onPrimaryAction,
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (error.isCancelled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                contentColor = if (error.isCancelled) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onError
                                }
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .let { if (primaryActionTestTag != null) it.testTag(primaryActionTestTag) else it }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = primaryActionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        OutlinedButton(
                            onClick = onSecondaryAction,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .let { if (secondaryActionTestTag != null) it.testTag(secondaryActionTestTag) else it }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = secondaryActionLabel,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
