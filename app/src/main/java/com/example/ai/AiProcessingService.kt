package com.example.ai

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
import com.example.DocRecorderApp
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * ForegroundService (type: dataSync) keeping local ASR/LLM/M4A jobs alive while screen is off
 * and displaying configurable real-time progress + cancel action in the Android notification shade.
 */
class AiProcessingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DocRecorderApp
        val orchestrator = app.container.inferenceOrchestrator
        val prefsRepo = app.container.preferencesRepository
        ensureChannel()

        when (intent?.action) {
            ACTION_CANCEL -> {
                orchestrator.cancelActiveTask()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                startAsForeground(buildProgressNotification("Procesamiento local", "Preparando…", 0, 0f))
                observeJob?.cancel()
                observeJob = serviceScope.launch {
                    val showNotifs = prefsRepo.preferencesFlow.first().showProgressNotifications
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                    orchestrator.progress.collect { state ->
                        if (state.isRunning) {
                            if (showNotifs) {
                                nm.notify(
                                    NOTIFICATION_ID,
                                    buildProgressNotification(
                                        title = state.title.ifBlank { "DOCRecorder IA" },
                                        stage = state.stage,
                                        percent = state.percent,
                                        tps = state.tokensPerSec
                                    )
                                )
                            }
                        } else {
                            if (showNotifs && !state.completionNotice.isNullOrBlank()) {
                                nm.notify(
                                    COMPLETION_NOTIFICATION_ID,
                                    buildDoneNotification(state.completionNotice)
                                )
                            }
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildProgressNotification(
        title: String,
        stage: String,
        percent: Int,
        tps: Float
    ): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancelPending = PendingIntent.getService(
            this,
            11,
            Intent(this, AiProcessingService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val tpsSuffix = if (tps > 0.1f) String.format(Locale.US, " · %.1f tok/s", tps) else ""
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("$stage ($percent%)$tpsSuffix")
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, "Cancelar", cancelPending)
            .build()
    }

    private fun buildDoneNotification(message: String): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            12,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("DOCRecorder · Completado")
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notif_channel_ai),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = getString(R.string.notif_channel_ai_desc)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "docrecorder_ai_progress"
        const val NOTIFICATION_ID = 1002
        const val COMPLETION_NOTIFICATION_ID = 1003
        const val ACTION_START = "com.example.action.AI_START"
        const val ACTION_STOP = "com.example.action.AI_STOP"
        const val ACTION_CANCEL = "com.example.action.AI_CANCEL"

        fun start(context: Context) {
            val intent = Intent(context, AiProcessingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, AiProcessingService::class.java).setAction(ACTION_STOP))
        }
    }
}
