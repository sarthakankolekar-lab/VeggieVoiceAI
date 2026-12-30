package com.veggievoice.ai.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class SpeechToTextResult(
    val transcript: String,
    val detectedLanguageCode: String? = null
)

/**
 * Abstraction for speech-to-text transcription.
 */
interface SpeechToTextService {
    suspend fun transcribeAudio(audioFile: File): Result<SpeechToTextResult>
}

/**
 * Uploads recorded audio as multipart/form-data to the FastAPI backend,
 * which forwards it securely to Gnani Prisma v3.0.
 */
class FastApiGnaniSttService(
    private val baseUrl: String
) : SpeechToTextService {

    override suspend fun transcribeAudio(audioFile: File): Result<SpeechToTextResult> =
        withContext(Dispatchers.IO) {
            if (!audioFile.exists() || audioFile.length() == 0L) {
                return@withContext Result.failure(IllegalArgumentException("Recorded audio is empty."))
            }

            val boundary = "----VeggieVoiceBoundary${System.currentTimeMillis()}"
            val endpoint = "${baseUrl.trimEnd('/')}/api/stt/transcribe"
            var connection: HttpURLConnection? = null

            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doInput = true
                    doOutput = true
                    useCaches = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                }

                DataOutputStream(connection.outputStream).use { output ->
                    output.writeBytes("--$boundary\r\n")
                    output.writeBytes(
                        "Content-Disposition: form-data; name=\"audio_file\"; filename=\"${audioFile.name}\"\r\n"
                    )
                    output.writeBytes("Content-Type: audio/wav\r\n\r\n")
                    audioFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                    output.writeBytes("\r\n--$boundary--\r\n")
                    output.flush()
                }

                val statusCode = connection.responseCode
                val stream = if (statusCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

                if (statusCode in 200..299) {
                    val json = JSONObject(responseText)
                    val transcript = json.optString("transcript", "").trim()
                    if (transcript.isEmpty()) {
                        return@withContext Result.failure(
                            IllegalStateException("No speech detected. Please try speaking again.")
                        )
                    }
                    val detectedLang = json.optString("detected_language_code", "").takeIf { it.isNotBlank() }
                    Result.success(SpeechToTextResult(transcript = transcript, detectedLanguageCode = detectedLang))
                } else {
                    val detail = parseErrorDetail(responseText, statusCode)
                    Result.failure(IOException(detail))
                }
            } catch (e: IOException) {
                Result.failure(
                    IOException(
                        "Could not reach transcription server at $baseUrl. Make sure FastAPI is running.",
                        e
                    )
                )
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(e.message ?: "Transcription failed. Please try again.", e)
                )
            } finally {
                connection?.disconnect()
            }
        }

    private fun parseErrorDetail(responseText: String, statusCode: Int): String {
        return try {
            val json = JSONObject(responseText)
            json.optString("detail").takeIf { it.isNotBlank() }
                ?: "Transcription failed (HTTP $statusCode)."
        } catch (_: Exception) {
            "Transcription failed (HTTP $statusCode)."
        }
    }
}
