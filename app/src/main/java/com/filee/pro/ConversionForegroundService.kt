package com.filee.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.filee.pro.core.domain.conversion.ConversionJob
import com.filee.pro.core.domain.conversion.JobStatus
import com.filee.pro.di.FileeServiceContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * تا وقتی تبدیل فعالی وجود دارد پردازش برنامه را زنده نگه می‌دارد.
 * خود تبدیل همچنان توسط ConversionCoordinator انجام می‌شود.
 */
class ConversionForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "تبدیل فایل", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = buildNotification(null)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        if (started.isFailure) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "filee:conversion")
                .apply { acquire(WAKE_LOCK_TIMEOUT_MS) }
        }
        if (!observing) {
            observing = true
            val jobs = FileeServiceContainer.getInstance(applicationContext).queueRepository.jobs
            scope.launch {
                jobs.collect { list ->
                    val active = list.filter { it.status == JobStatus.PENDING || it.status == JobStatus.RUNNING }
                    if (active.isEmpty()) {
                        stopSelf()
                    } else {
                        manager.notify(NOTIFICATION_ID, buildNotification(active))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** اندروید ۱۵ زمان سرویس dataSync را محدود می‌کند. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    private fun buildNotification(active: List<ConversionJob>?): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val progress = active?.firstOrNull { it.status == JobStatus.RUNNING }?.progressPercent
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("فایلی در حال تبدیل است")
            .setContentText(if (active == null) "آماده‌سازی..." else "کارهای فعال: ${active.size}")
            .setProgress(100, progress ?: 0, progress == null)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "filee_conversion"
        private const val NOTIFICATION_ID = 41
        private const val WAKE_LOCK_TIMEOUT_MS = 60 * 60 * 1000L

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, ConversionForegroundService::class.java)) }
        }
    }
}
