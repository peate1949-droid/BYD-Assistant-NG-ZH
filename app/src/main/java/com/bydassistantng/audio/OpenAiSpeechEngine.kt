package com.bydassistantng.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.bydassistantng.gemini.OpenAiClient
import com.bydassistantng.gemini.OpenAiResult
import com.bydassistantng.util.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "OpenAiSpeechEngine"
private const val SAMPLE_RATE = 24_000

/**
 * Plays an OpenAI-format `/audio/speech` reply, requested as raw PCM (`response_format: "pcm"`): 24 kHz, mono,
 * 16-bit little-endian — the same shape the Live API's audio arrives in. Used where the device's own text-to-speech
 * engine is missing (the car's head unit has none).
 */
@Singleton
class OpenAiSpeechEngine @Inject constructor(
    private val openAiClient: OpenAiClient,
    @ApplicationContext private val context: Context,
) {
    private val lock = Any()
    @Volatile private var currentTrack: AudioTrack? = null

    /** Downloads and plays [text]. Returns true once it has been played (or queued and waited out), false on any failure. */
    suspend fun speak(text: String, apiKey: String, baseUrl: String): Boolean {
        val result = openAiClient.speech(apiKey, baseUrl, text)
        val pcm = when (result) {
            is OpenAiResult.Success -> result.value
            is OpenAiResult.Failure -> {
                AppLogger.logError(TAG, "OpenAI speech failed: ${result.error} ${result.serverMessage ?: result.detail.orEmpty()}")
                return false
            }
        }
        return withContext(Dispatchers.IO) {
            val minBuffer = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    )
                    .setBufferSizeInBytes(maxOf(minBuffer * 2, 4_096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                AppLogger.logError(TAG, "Could not create the audio track", e)
                return@withContext false
            }
            synchronized(lock) {
                currentTrack?.let { old ->
                    runCatching { old.stop() }
                    runCatching { old.release() }
                }
                currentTrack = track
            }
            try {
                val durationMs = pcm.size.toLong() * 1000L / (SAMPLE_RATE * 2)
                val startedAt = SystemClock.elapsedRealtime()
                track.play()
                var offset = 0
                while (offset < pcm.size) {
                    val written = track.write(pcm, offset, minOf(4_096, pcm.size - offset))
                    if (written <= 0) break
                    offset += written
                }
                val remaining = durationMs - (SystemClock.elapsedRealtime() - startedAt)
                if (remaining > 0) delay(remaining)
                true
            } catch (e: Exception) {
                AppLogger.logError(TAG, "Playback failed", e)
                false
            } finally {
                synchronized(lock) { if (currentTrack === track) currentTrack = null }
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    fun stop() {
        val track = synchronized(lock) {
            currentTrack.also { currentTrack = null }
        } ?: return
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        runCatching { track.release() }
    }
}
