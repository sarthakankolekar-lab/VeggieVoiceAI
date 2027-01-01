package com.veggievoice.ai.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe 16 kHz, 16-bit mono PCM audio recorder for Gnani Prisma v3.0 STT.
 * Ensures only one active recording session exists at a time and prevents reads on released hardware.
 */
class WavAudioRecorder(private val context: Context) {

    private val lock = Any()
    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val pcmBuffer = ByteArrayOutputStream()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRecordingFlag = AtomicBoolean(false)
    private val isStoppingFlag = AtomicBoolean(false)

    val isRecording: Boolean
        get() = isRecordingFlag.get()

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        synchronized(lock) {
            if (isRecordingFlag.get() || isStoppingFlag.get()) {
                return false
            }
            stopAndReleaseLocked()
            pcmBuffer.reset()

            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
                return false
            }

            val bufferSize = maxOf(minBufferSize * 2, 4096)
            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (_: Exception) {
                return false
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                try {
                    recorder.release()
                } catch (_: Exception) {
                    // Ignore cleanup errors
                }
                return false
            }

            try {
                recorder.startRecording()
            } catch (_: IllegalStateException) {
                try {
                    recorder.release()
                } catch (_: Exception) {
                    // Ignore cleanup errors
                }
                return false
            }

            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                try {
                    recorder.release()
                } catch (_: Exception) {
                    // Ignore cleanup errors
                }
                return false
            }

            audioRecord = recorder
            isRecordingFlag.set(true)

            recordingJob = scope.launch {
                val chunk = ByteArray(bufferSize)
                try {
                    while (isActive && isRecordingFlag.get()) {
                        val bytesRead = try {
                            recorder.read(chunk, 0, chunk.size)
                        } catch (_: Exception) {
                            break
                        }
                        if (bytesRead > 0) {
                            synchronized(pcmBuffer) {
                                pcmBuffer.write(chunk, 0, bytesRead)
                            }
                        } else if (bytesRead == AudioRecord.ERROR_INVALID_OPERATION || bytesRead == AudioRecord.ERROR_BAD_VALUE) {
                            break
                        }
                    }
                } finally {
                    isRecordingFlag.set(false)
                }
            }
            return true
        }
    }

    suspend fun stopRecording(): File? = withContext(Dispatchers.IO) {
        if (!isStoppingFlag.compareAndSet(false, true)) {
            return@withContext null
        }
        try {
            val job: Job?
            synchronized(lock) {
                isRecordingFlag.set(false)
                job = recordingJob
                recordingJob = null
            }
            // Wait for reader coroutine to exit before releasing AudioRecord hardware.
            job?.cancel()
            job?.join()

            val pcmBytes: ByteArray
            synchronized(lock) {
                stopAndReleaseLocked()
                pcmBytes = synchronized(pcmBuffer) {
                    val data = pcmBuffer.toByteArray()
                    pcmBuffer.reset()
                    data
                }
            }

            if (pcmBytes.isEmpty()) {
                return@withContext null
            }

            val outputFile = File(context.cacheDir, "veggievoice_recording_${System.currentTimeMillis()}.wav")
            FileOutputStream(outputFile).use { fos ->
                fos.write(createWavHeader(pcmBytes.size))
                fos.write(pcmBytes)
            }
            outputFile
        } finally {
            isStoppingFlag.set(false)
        }
    }

    fun cancelRecording() {
        synchronized(lock) {
            isRecordingFlag.set(false)
            recordingJob?.cancel()
            recordingJob = null
            stopAndReleaseLocked()
            synchronized(pcmBuffer) {
                pcmBuffer.reset()
            }
        }
    }

    private fun stopAndReleaseLocked() {
        val recorder = audioRecord ?: return
        audioRecord = null
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: IllegalStateException) {
            // Ignore if already stopped
        } finally {
            try {
                recorder.release()
            } catch (_: Exception) {
                // Ignore release errors
            }
        }
    }

    private fun createWavHeader(pcmDataSize: Int): ByteArray {
        val totalDataLen = pcmDataSize + 36
        val byteRate = SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(CHANNELS.toShort())
        header.putInt(SAMPLE_RATE)
        header.putInt(byteRate)
        header.putShort((CHANNELS * BITS_PER_SAMPLE / 8).toShort())
        header.putShort(BITS_PER_SAMPLE.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmDataSize)

        return header.array()
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
    }
}
