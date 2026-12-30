package com.veggievoice.ai.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Records 16 kHz, 16-bit mono PCM audio into a temporary WAV file for Gnani Prisma v3.0 STT.
 */
class WavAudioRecorder(private val context: Context) {

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val pcmBuffer = ByteArrayOutputStream()
    private val scope = CoroutineScope(Dispatchers.IO)

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        stopAndReleaseOnly()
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
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        audioRecord = recorder
        recorder.startRecording()

        recordingJob = scope.launch {
            val chunk = ByteArray(bufferSize)
            while (isActive) {
                val bytesRead = recorder.read(chunk, 0, chunk.size)
                if (bytesRead > 0) {
                    synchronized(pcmBuffer) {
                        pcmBuffer.write(chunk, 0, bytesRead)
                    }
                }
            }
        }
        return true
    }

    suspend fun stopRecording(): File? = withContext(Dispatchers.IO) {
        val job = recordingJob
        recordingJob = null
        job?.cancel()
        stopAndReleaseOnly()

        val pcmBytes = synchronized(pcmBuffer) {
            pcmBuffer.toByteArray()
        }
        pcmBuffer.reset()

        if (pcmBytes.isEmpty()) {
            return@withContext null
        }

        val outputFile = File(context.cacheDir, "veggievoice_recording_${System.currentTimeMillis()}.wav")
        FileOutputStream(outputFile).use { fos ->
            fos.write(createWavHeader(pcmBytes.size))
            fos.write(pcmBytes)
        }
        outputFile
    }

    fun cancelRecording() {
        recordingJob?.cancel()
        recordingJob = null
        stopAndReleaseOnly()
        synchronized(pcmBuffer) {
            pcmBuffer.reset()
        }
    }

    private fun stopAndReleaseOnly() {
        val recorder = audioRecord ?: return
        audioRecord = null
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: IllegalStateException) {
            // Ignore if already stopped
        } finally {
            recorder.release()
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
        header.putInt(16) // Subchunk1Size for PCM
        header.putShort(1) // AudioFormat = 1 (PCM)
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
