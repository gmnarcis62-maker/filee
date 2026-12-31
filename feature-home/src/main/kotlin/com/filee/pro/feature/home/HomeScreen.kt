package com.filee.pro.feature.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.OfflineBolt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.filee.pro.core.common.calendar.JalaliCalendarService
import com.filee.pro.core.common.config.AppIdentityConfig
import com.filee.pro.core.common.text.PersianNumberFormatter
import com.filee.pro.core.domain.conversion.RecentFileEntry
import com.filee.pro.core.ui.components.BidiFormatChip
import com.filee.pro.core.ui.components.BidiLtrText
import com.filee.pro.core.ui.components.FiloBrandMark
import com.filee.pro.core.ui.components.FiloSectionHeader
import com.filee.pro.core.ui.components.FiloStatusPill
import com.filee.pro.core.ui.components.FiloStatusTone
import com.filee.pro.core.ui.components.FiloSurfaceCard
import com.filee.pro.core.ui.theme.FiloThemeTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    appVersionName: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    epochMillisProvider: () -> Long = { System.currentTimeMillis() },
    recentFiles: List<RecentFileEntry> = emptyList(),
    activeJobsCount: Int = 0,
    onFilesPicked: (List<Uri>) -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onSelectRecentFile: (RecentFileEntry) -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentEpochMillis by remember { mutableLongStateOf(epochMillisProvider()) }

    DisposableEffect(lifecycleOwner, epochMillisProvider) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                currentEpochMillis = epochMillisProvider()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(epochMillisProvider) {
        while (true) {
            delay(60_000L)
            currentEpochMillis = epochMillisProvider()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onFilesPicked(uris)
        }
    }

    val todayJalali = remember(currentEpochMillis) {
        JalaliCalendarService.formatDateFa(currentEpochMillis)
    }
    val persianVersion = remember(appVersionName) {
        PersianNumberFormatter.formatVersion(appVersionName)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FiloBrandMark(size = 34.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = AppIdentityConfig.APP_DISPLAY_NAME_FA,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            BidiFormatChip(
                                label = stringResource(R.string.home_version_chip, persianVersion),
                                accessibilityLabel = stringResource(
                                    R.string.home_version_accessibility,
                                    persianVersion
                                )
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.testTag("top_bar_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = stringResource(R.string.home_history_cd)
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("top_bar_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.home_settings_cd)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val maxContentWidth = if (maxWidth >= 600.dp) 620.dp else 560.dp

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("home_lazy_column"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item(key = "home_status_bar") {
                    Row(
                        modifier = Modifier
                            .widthIn(max = maxContentWidth)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.home_today_jalali, todayJalali),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("home_jalali_date")
                        )
                        FiloStatusPill(
                            label = stringResource(R.string.home_offline_privacy_badge),
                            tone = FiloStatusTone.COMPLETED,
                            iconOverride = Icons.Outlined.OfflineBolt
                        )
                    }
                }

                item(key = "home_primary_pick_hero") {
                    HomePrimaryPickCard(
                        onPickFiles = { pickerLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .widthIn(max = maxContentWidth)
                            .fillMaxWidth()
                    )
                }

                if (activeJobsCount > 0) {
                    item(key = "home_active_jobs_notice") {
                        FiloSurfaceCard(
                            onClick = onOpenQueue,
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                                .testTag("home_active_queue_banner"),
                            contentPadding = 14.dp
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.HourglassTop,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${PersianNumberFormatter.formatInteger(activeJobsCount.toLong())} عملیات در حال انجام است",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                FiloStatusPill(
                                    label = "مشاهده",
                                    tone = FiloStatusTone.PROCESSING
                                )
                            }
                        }
                    }
                }

                if (recentFiles.isNotEmpty()) {
                    item(key = "home_recent_files") {
                        Column(
                            modifier = Modifier
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                                .testTag("home_recent_files_section"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FiloSectionHeader(
                                title = "انتخاب‌های اخیر",
                                subtitle = "برای مشاهده دوباره قابلیت‌ها روی فایل بزنید"
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                lazyRowItems(recentFiles.take(6), key = { it.uriString }) { entry ->
                                    FiloSurfaceCard(
                                        onClick = { onSelectRecentFile(entry) },
                                        modifier = Modifier.widthIn(min = 152.dp, max = 200.dp),
                                        contentPadding = 12.dp
                                    ) {
                                        BidiFormatChip(label = entry.formatId)
                                        BidiLtrText(
                                            text = entry.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = PersianNumberFormatter.formatFileSize(entry.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun HomePrimaryPickCard(
    onPickFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = FiloThemeTokens.colors
    val gradientBrush = Brush.linearGradient(
        colors = listOf(
            tokens.heroGradientStart,
            tokens.heroGradientMiddle,
            tokens.heroGradientEnd
        )
    )

    Surface(
        modifier = modifier.testTag("home_hero_banner"),
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradientBrush)
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = size.minDimension * 0.45f,
                    center = Offset(size.width * 0.14f, size.height * 0.18f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f),
                    radius = size.minDimension * 0.34f,
                    center = Offset(size.width * 0.88f, size.height * 0.85f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
                ) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.home_hero_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = tokens.onHero,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.home_hero_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onHeroMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onPickFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("home_pick_file_button"),
                    shape = MaterialTheme.shapes.large,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = tokens.heroGradientStart
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.home_pick_file_cta),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "پشتیبانی از انتخاب تکی یا چند فایل (عکس، PDF، ویدیو، صدا، فایل فشرده و اسناد)",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
