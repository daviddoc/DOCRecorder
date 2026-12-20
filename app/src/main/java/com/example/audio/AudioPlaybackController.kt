package com.example.audio

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackState(
    val activeRecordingId: Long? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val error: String? = null
)

class AudioPlaybackController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun togglePlay(recordingId: Long, filePath: String) {
        val current = _state.value
        if (current.activeRecordingId == recordingId && mediaPlayer != null) {
            if (current.isPlaying) {
                pause()
            } else {
                mediaPlayer?.start()
                _state.update { it.copy(isPlaying = true) }
                startPolling()
            }
            return
        }
        playFrom(recordingId, filePath, 0L)
    }

    fun playFrom(recordingId: Long, filePath: String, seekMs: Long) {
        stop()
        val file = File(filePath)
        if (!file.exists()) {
            _state.update { it.copy(error = "El archivo de audio no existe en disco.") }
            return
        }

        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                if (seekMs > 0L) {
                    seekTo(seekMs.toInt().coerceIn(0, duration))
                }
                setOnCompletionListener {
                    pollJob?.cancel()
                    _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                }
                start()
            }
            mediaPlayer = mp
            _state.value = PlaybackState(
                activeRecordingId = recordingId,
                isPlaying = true,
                positionMs = seekMs.coerceAtMost(mp.duration.toLong()),
                durationMs = mp.duration.toLong()
            )
            startPolling()
        }.onFailure { err ->
            _state.update { it.copy(error = "No se pudo reproducir el audio: ${err.message}") }
        }
    }

    fun seekTo(ms: Long) {
        val mp = mediaPlayer ?: return
        val clamped = ms.toInt().coerceIn(0, mp.duration)
        mp.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped.toLong()) }
    }

    fun pause() {
        mediaPlayer?.takeIf { it.isPlaying }?.pause()
        pollJob?.cancel()
        _state.update { it.copy(isPlaying = false) }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _state.value = PlaybackState()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                if (mp != null && mp.isPlaying) {
                    _state.update { it.copy(positionMs = mp.currentPosition.toLong()) }
                }
                delay(150)
            }
        }
    }
}
