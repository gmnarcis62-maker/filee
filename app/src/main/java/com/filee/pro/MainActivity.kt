package com.filee.pro

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.filee.pro.core.domain.conversion.JobStatus
import com.filee.pro.di.FileeServiceContainer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    private var notificationPermissionAsked = false
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** با شروع هر تبدیل، سرویس پیش‌زمینه را روشن می‌کند تا با خروج از برنامه متوقف نشود. */
    private fun keepConversionsAlive() {
        val jobs = FileeServiceContainer.getInstance(applicationContext).queueRepository.jobs
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                jobs.map { list -> list.any { it.status == JobStatus.PENDING || it.status == JobStatus.RUNNING } }
                    .distinctUntilChanged()
                    .collect { active ->
                        if (!active) return@collect
                        askNotificationPermissionOnce()
                        ConversionForegroundService.start(this@MainActivity)
                    }
            }
        }
    }

    private fun askNotificationPermissionOnce() {
        if (notificationPermissionAsked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        notificationPermissionAsked = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val systemSplashScreen = installSplashScreen()
        var isFirstFrameDrawn by mutableStateOf(false)
        systemSplashScreen.setKeepOnScreenCondition { !isFirstFrameDrawn }

        super.onCreate(savedInstanceState)
        applySystemBars(useDarkBackground = true)

        keepConversionsAlive()

        setContent {
            SideEffect {
                if (!isFirstFrameDrawn) {
                    isFirstFrameDrawn = true
                }
            }

            val appearancePrefs by mainViewModel.appearancePreferences.collectAsStateWithLifecycle()

            FileeAppRoot(
                appVersionName = BuildConfig.VERSION_NAME,
                appearancePreferences = appearancePrefs,
                onThemeModeChange = mainViewModel::updateThemeMode,
                onDynamicColorChange = mainViewModel::updateUseDynamicColor,
                onSystemBarDarkThemeChanged = ::applySystemBars,
                onExitApp = { finish() }
            )
        }
    }

    private fun applySystemBars(useDarkBackground: Boolean) {
        val barStyle = if (useDarkBackground) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle
        )
    }
}
