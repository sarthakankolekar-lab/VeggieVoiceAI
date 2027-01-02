package com.veggievoice.ai.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileInputStream

/**
 * Plays local audio files (such as synthesized TTS speech) using Android's [MediaPlayer].
 *
 * Designed to avoid overlapping playback and resource leaks by releasing any active
 * [MediaPlayer] instance before starting new playback or when playback finishes/fails.
 */
class VoiceAudioPlayer {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var isPreparing: Boolean = false

    /**
     * Starts playing the given local [audioFile].
     *
     * Any ongoing or preparing playback is stopped and released first so audio never overlaps.
     *
     * @return `true` if playback setup started, or `false` if the file was invalid or setup failed.
     */
    fun play(
        audioFile: File,
        onStart: (() -> Unit)? = null,
        onCompletion: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        // Stop and release any previous player on every new request, even if the new file is invalid.
        stop()

        if (!audioFile.exists() || !audioFile.isFile || audioFile.length() == 0L) {
            dispatchCallback { onError?.invoke("Audio file is missing or empty.") }
            return false
        }

        val player = MediaPlayer()
        synchronized(lock) {
            mediaPlayer = player
            isPreparing = true
        }

        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )

            player.setOnPreparedListener { preparedPlayer ->
                var started = false
                var startError: String? = null

                synchronized(lock) {
                    if (mediaPlayer === preparedPlayer) {
                        isPreparing = false
                        try {
                            preparedPlayer.start()
                            started = true
                        } catch (e: IllegalStateException) {
                            mediaPlayer = null
                            startError = e.message ?: "Unable to start audio playback."
                        }
                    }
                }

                val errorMessage = startError
                if (started) {
                    dispatchCallback { onStart?.invoke() }
                } else if (errorMessage != null) {
                    releasePlayerSafely(preparedPlayer)
                    dispatchCallback { onError?.invoke(errorMessage) }
                }
            }

            player.setOnCompletionListener { completedPlayer ->
                val wasCurrent = releaseIfCurrent(completedPlayer)
                if (wasCurrent) {
                    dispatchCallback { onCompletion?.invoke() }
                }
            }

            player.setOnErrorListener { erroredPlayer, what, extra ->
                val wasCurrent = releaseIfCurrent(erroredPlayer)
                if (wasCurrent) {
                    dispatchCallback {
                        onError?.invoke("Audio playback failed (error $what/$extra).")
                    }
                }
                // Returning true prevents OnCompletionListener from firing after an error.
                true
            }

            FileInputStream(audioFile).use { inputStream ->
                player.setDataSource(inputStream.fd)
            }
            player.prepareAsync()
            true
        } catch (e: Exception) {
            if (releaseIfCurrent(player)) {
                dispatchCallback {
                    onError?.invoke(e.message ?: "Could not prepare audio playback.")
                }
            }
            false
        }
    }

    /**
     * Stops any active or preparing playback and releases [MediaPlayer] resources.
     */
    fun stop() {
        val playerToRelease: MediaPlayer?
        synchronized(lock) {
            playerToRelease = mediaPlayer
            mediaPlayer = null
            isPreparing = false
        }
        releasePlayerSafely(playerToRelease)
    }

    /**
     * Releases all player resources. Call this when the owning screen or ViewModel is cleared.
     */
    fun release() {
        stop()
    }

    /**
     * Returns `true` if audio is currently playing.
     */
    fun isPlaying(): Boolean {
        val current = synchronized(lock) { mediaPlayer } ?: return false
        return try {
            current.isPlaying
        } catch (_: IllegalStateException) {
            false
        }
    }

    /**
     * Returns `true` if playback is currently playing or preparing to start.
     */
    fun isActive(): Boolean {
        val current: MediaPlayer?
        val preparing: Boolean
        synchronized(lock) {
            current = mediaPlayer
            preparing = isPreparing
        }
        if (preparing) return true
        return try {
            current?.isPlaying == true
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun releaseIfCurrent(target: MediaPlayer): Boolean {
        val isCurrent: Boolean
        synchronized(lock) {
            isCurrent = mediaPlayer === target
            if (isCurrent) {
                mediaPlayer = null
                isPreparing = false
            }
        }
        if (isCurrent) {
            releasePlayerSafely(target)
        }
        return isCurrent
    }

    private fun releasePlayerSafely(player: MediaPlayer?) {
        if (player == null) return
        try {
            player.setOnPreparedListener(null)
            player.setOnCompletionListener(null)
            player.setOnErrorListener(null)
            if (player.isPlaying) {
                player.stop()
            }
        } catch (_: IllegalStateException) {
            // Player may already be stopped or not yet prepared.
        } finally {
            try {
                player.release()
            } catch (_: Exception) {
                // Ignore release errors during cleanup.
            }
        }
    }

    private fun dispatchCallback(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }
}
