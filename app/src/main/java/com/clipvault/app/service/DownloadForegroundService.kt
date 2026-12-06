package com.clipvault.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.MainActivity
import com.clipvault.app.R
import com.clipvault.app.data.DownloadEntity
import com.clipvault.app.domain.FilenameUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private var lastNotifyMs = 0L

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannels(this)

        val initial = buildProgressNotification(
            ActiveQueueSummary(
                activeCount = 1,
                primaryTitle = "ClipVault",
                primaryDetail = "Preparando descarga…",
                isIndeterminate = true
            )
        )
        if (!startForegroundCompat(initial)) {
            stopSelf()
            return
        }

        val app = application as ClipVaultApp
        scope.launch {
            app.queueManager.queueSummary.collect { summary ->
                if (!summary.hasWork) {
                    delay(600L)
                    if (!app.queueManager.queueSummary.value.hasWork) {
                        ServiceCompat.stopForeground(
                            this@DownloadForegroundService,
                            ServiceCompat.STOP_FOREGROUND_REMOVE
                        )
                        stopSelf()
                    }
                    return@collect
                }
                val now = System.currentTimeMillis()
                if (now - lastNotifyMs >= 350L || summary.primaryProgress >= 99) {
                    lastNotifyMs = now
                    runCatching {
                        notificationManager.notify(NOTIF_PROGRESS_ID, buildProgressNotification(summary))
                    }
                }
            }
        }

        scope.launch {
            app.queueManager.events.collect { event ->
                when (event) {
                    is DownloadEvent.Completed -> showCompletedNotification(event.entity)
                    is DownloadEvent.Failed -> showFailedNotification(event.entity)
                    is DownloadEvent.Notice -> Unit
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_PROGRESS_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_PROGRESS_ID, notification)
            }
            true
        }.getOrDefault(false)
    }

    private fun buildProgressNotification(summary: ActiveQueueSummary): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getBroadcast(
            this,
            (summary.primaryJobId ?: 0L).toInt(),
            Intent(this, DownloadActionReceiver::class.java).apply {
                action = if (summary.primaryJobId != null && summary.activeCount == 1 && summary.queuedCount == 0) {
                    DownloadActionReceiver.ACTION_CANCEL_DOWNLOAD
                } else {
                    DownloadActionReceiver.ACTION_CANCEL_ALL
                }
                summary.primaryJobId?.let { putExtra(DownloadActionReceiver.EXTRA_JOB_ID, it) }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelLabel = if (summary.activeCount <= 1 && summary.queuedCount == 0) {
            "Cancelar"
        } else {
            "Cancelar todo"
        }

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle(summary.primaryTitle.ifBlank { "Descargando…" })
            .setContentText(summary.primaryDetail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, summary.primaryProgress, summary.isIndeterminate)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, cancelLabel, cancelIntent)
            .build()
    }

    private fun showCompletedNotification(entity: DownloadEntity) {
        val uri = entity.contentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val mime = entity.mimeType ?: "*/*"
        val sizeText = FilenameUtils.formatBytes(entity.fileSizeBytes)
        val subtitle = listOfNotNull(
            entity.qualityLabel.takeIf { it.isNotBlank() },
            sizeText.takeIf { it.isNotBlank() },
            entity.relativeFolder
        ).joinToString(" · ")

        val builder = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle(entity.title)
            .setContentText(subtitle.ifBlank { "Descarga completada" })
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (uri != null) {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val viewPending = PendingIntent.getActivity(
                this,
                (entity.id * 10 + 1).toInt(),
                viewIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setContentIntent(viewPending)
            builder.addAction(0, "Abrir", viewPending)

            val shareIntent = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                "Compartir archivo"
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val sharePending = PendingIntent.getActivity(
                this,
                (entity.id * 10 + 2).toInt(),
                shareIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Compartir", sharePending)
        }

        runCatching {
            notificationManager.notify(NOTIF_DONE_BASE + (entity.id % 5000).toInt(), builder.build())
        }
    }

    private fun showFailedNotification(entity: DownloadEntity) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            (entity.id * 10 + 3).toInt(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("Error: ${entity.title}")
            .setContentText(entity.errorMessage ?: "No se pudo completar la descarga.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(entity.errorMessage ?: "No se pudo completar la descarga.")
            )
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        runCatching {
            notificationManager.notify(NOTIF_DONE_BASE + (entity.id % 5000).toInt(), notif)
        }
    }

    companion object {
        const val CHANNEL_PROGRESS = "clipvault_progress"
        const val CHANNEL_DONE = "clipvault_done"
        private const val NOTIF_PROGRESS_ID = 1001
        private const val NOTIF_DONE_BASE = 2000

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                context.getString(R.string.channel_progress_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_progress_desc)
                setShowBadge(false)
            }
            val doneChannel = NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.channel_done_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_done_desc)
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(doneChannel)
        }

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, DownloadForegroundService::class.java)
                )
            }
        }
    }
}
