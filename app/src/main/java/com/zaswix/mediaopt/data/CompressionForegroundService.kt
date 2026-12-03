package com.zaswix.mediaopt.data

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.zaswix.mediaopt.domain.model.JobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Foreground service (dataSync) keeping active compression batches alive when the app moves
 * to the background, showing live "Compressing X of Y" progress and a Cancel action.
 */
class CompressionForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    private data class NotificationProgress(
        val activeCount: Int,
        val currentItem: Int,
        val totalCount: Int,
        val progressPercent: Int
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CompressionQueueManager.init(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) {
            CompressionQueueManager.cancelAll()
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }

        // Enter foreground immediately on API 26+ to satisfy the 5-second startForeground contract.
        val initialTotal = CompressionQueueManager.batchJobIds.value.size
            .coerceAtLeast(CompressionQueueManager.queueFlow.value.count { it.status is JobStatus.Running })
            .coerceAtLeast(1)
        startForegroundCompat(
            buildNotification(
                currentItem = 1,
                totalCount = initialTotal,
                progressPercent = 0
            )
        )

        startMonitoringQueue()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startMonitoringQueue() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            combine(
                CompressionQueueManager.queueFlow,
                CompressionQueueManager.batchJobIds
            ) { queue, batchIds ->
                val runningCount = queue.count { it.status is JobStatus.Running }
                if (runningCount == 0) {
                    NotificationProgress(
                        activeCount = 0,
                        currentItem = 0,
                        totalCount = 0,
                        progressPercent = 100
                    )
                } else {
                    val tracked = if (batchIds.isNotEmpty()) {
                        queue.filter { it.id in batchIds }
                    } else {
                        queue
                    }.ifEmpty { queue }

                    val totalCount = tracked.size.coerceAtLeast(1)
                    val finishedCount = tracked.count {
                        it.status is JobStatus.Completed ||
                            it.status is JobStatus.Skipped ||
                            it.status is JobStatus.Failed ||
                            it.status is JobStatus.Cancelled
                    }
                    val currentItem = (finishedCount + 1).coerceAtMost(totalCount)
                    val progressSum = tracked.sumOf { job ->
                        when (val s = job.status) {
                            is JobStatus.Running -> s.progress.coerceIn(0f, 1f).toDouble()
                            is JobStatus.Completed,
                            is JobStatus.Skipped,
                            is JobStatus.Failed,
                            is JobStatus.Cancelled -> 1.0
                            is JobStatus.Pending -> 0.0
                        }
                    }
                    val progressPercent = ((progressSum / totalCount.toDouble()) * 100.0)
                        .toInt()
                        .coerceIn(0, 100)

                    NotificationProgress(
                        activeCount = runningCount,
                        currentItem = currentItem,
                        totalCount = totalCount,
                        progressPercent = progressPercent
                    )
                }
            }
                .distinctUntilChanged()
                .collect { state ->
                    if (state.activeCount == 0) {
                        CompressionQueueManager.clearBatchTracking()
                        stopForegroundAndSelf()
                        return@collect
                    }

                    val notification = buildNotification(
                        currentItem = state.currentItem,
                        totalCount = state.totalCount,
                        progressPercent = state.progressPercent
                    )
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIFICATION_ID, notification)
                }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun stopForegroundAndSelf() {
        monitorJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(
        currentItem: Int,
        totalCount: Int,
        progressPercent: Int
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, CompressionForegroundService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_compress)
            .setContentTitle(getString(R.string.notification_compressing_title, currentItem, totalCount))
            .setContentText("$progressPercent%")
            .setProgress(100, progressPercent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                getString(R.string.action_cancel_item),
                cancelPendingIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "mediaopt_compression"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_CANCEL_ALL = "com.zaswix.mediaopt.action.CANCEL_ALL"

        fun start(context: Context) {
            val intent = Intent(context, CompressionForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
