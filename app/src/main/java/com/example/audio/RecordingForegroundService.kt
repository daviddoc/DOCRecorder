package com.example.audio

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
import androidx.core.app.NotificationCompat
import com.example.DocRecorderApp
import com.example.MainActivity
import com.example.R
import com.example.data.repository.DocRecorderRepository
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioSourceProfile
import com.example.domain.DspConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android 14/15 compliant foreground service (foregroundServiceType="microphone") keeping audio
 * recording safe when screen is off, with persistent notification controls (Pause/Resume/Stop).
 */
class RecordingForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var notificationJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DocRecorderApp
        val engine = app.container.recorderEngine
        val prefsRepo = app.container.preferencesRepository

        ensureChannel()

        when (intent?.action) {
            ACTION_START -> {
                acquireWakeLock()
                startAsForeground(buildNotification(paused = false, elapsedMs = 0L, device = ""))
                serviceScope.launch {
                    val prefs = prefsRepo.preferencesFlow.first()
                    engine.startRecording(
                        formatProfile = prefs.formatProfile,
                        sourceProfile = prefs.audioSourceProfile,
                        dspConfig = prefs.dspConfig
                    )
                    observeStateForNotification(engine)
                }
            }
            ACTION_PAUSE -> {
                engine.pauseRecording()
            }
            ACTION_RESUME -> {
                engine.resumeRecording()
            }
            ACTION_STOP -> {
                engine.stopRecording {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun observeStateForNotification(engine: AudioRecorderEngine) {
        notificationJob?.cancel()
        notificationJob = serviceScope.launch {
            var lastSecond = -1L
            var lastPhase: RecordingPhase? = null
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            engine.state.collect { state ->
                when (state.phase) {
                    RecordingPhase.IDLE -> {
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    RecordingPhase.RECORDING, RecordingPhase.PAUSED -> {
                        val sec = state.elapsedMs / 1000L
                        if (sec != lastSecond || state.phase != lastPhase) {
                            lastSecond = sec
                            lastPhase = state.phase
                            nm.notify(
                                NOTIFICATION_ID,
                                buildNotification(
                                    paused = state.phase == RecordingPhase.PAUSED,
                                    elapsedMs = state.elapsedMs,
                                    device = state.activeDeviceName
                                )
                            )
                        }
                    }
                    RecordingPhase.FINALIZING -> {
                        nm.notify(
                            NOTIFICATION_ID,
                            buildNotification(
                                paused = true,
                                elapsedMs = state.elapsedMs,
                                device = "Guardando archivo de audio…"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(paused: Boolean, elapsedMs: Long, device: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (paused) getString(R.string.notif_action_resume) else getString(R.string.notif_action_pause)
        val togglePending = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingForegroundService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (paused) {
            getString(R.string.notif_recording_paused_title)
        } else {
            getString(R.string.notif_recording_title)
        }
        val duration = DocRecorderRepository.formatDurationMs(elapsedMs)
        val content = if (device.isNotBlank()) "$duration · $device" else duration

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, toggleLabel, togglePending)
            .addAction(0, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notif_channel_recording),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = getString(R.string.notif_channel_recording_desc)
                    }
                )
            }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DOCRecorder::RecordingWakeLock")
            .apply { acquire(4 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        notificationJob?.cancel()
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "docrecorder_recording"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.example.action.RECORD_START"
        const val ACTION_PAUSE = "com.example.action.RECORD_PAUSE"
        const val ACTION_RESUME = "com.example.action.RECORD_RESUME"
        const val ACTION_STOP = "com.example.action.RECORD_STOP"

        fun start(context: Context) {
            val intent = Intent(context, RecordingForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun pause(context: Context) {
            context.startService(Intent(context, RecordingForegroundService::class.java).setAction(ACTION_PAUSE))
        }

        fun resume(context: Context) {
            context.startService(Intent(context, RecordingForegroundService::class.java).setAction(ACTION_RESUME))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecordingForegroundService::class.java).setAction(ACTION_STOP))
        }
    }
}
