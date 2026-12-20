package com.echo.assistant.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.echo.assistant.nativecore.EchoRustBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lightweight, 100% on-device owner voice fingerprint engine.
 * Works on any Android phone (including budget hardware) without cloud APIs or heavy ML models.
 *
 * Captures 16 kHz mono PCM, computes a compact acoustic signature vector:
 *  - Energy-normalized spectral band ratios (8 bands via Goertzel-like windowed DFT bins)
 *  - Fundamental pitch proxy (autocorrelation peak)
 *  - Zero-crossing rate mean & variance
 *  - Voiced frame ratio
 * Verifies incoming wake utterances via cosine similarity against the owner's enrolled template.
 */
@Singleton
class OwnerVoiceProfileManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val profileFile: File
        get() = File(context.filesDir, "owner_voice_profile.txt")

    fun isEnrolled(): Boolean = profileFile.exists() && profileFile.length() > 8L

    fun clearProfile() {
        runCatching { profileFile.delete() }
    }

    /**
     * Records a short voice sample (~2.4s) from the microphone and extracts a feature vector.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordSampleSignature(durationMs: Long = 2400L): Result<FloatArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(sampleRate / 5)

                val totalSamples = ((sampleRate * durationMs) / 1000L).toInt()
                val pcm = ShortArray(totalSamples)

                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                    "Microphone could not be initialized."
                }

                try {
                    recorder.startRecording()
                    var readTotal = 0
                    val chunk = ShortArray(minBuf)
                    while (readTotal < totalSamples) {
                        val n = recorder.read(chunk, 0, minOf(chunk.size, totalSamples - readTotal))
                        if (n <= 0) break
                        chunk.copyInto(pcm, destinationOffset = readTotal, startIndex = 0, endIndex = n)
                        readTotal += n
                    }
                    extractSignature(pcm.copyOf(readTotal), sampleRate)
                } finally {
                    runCatching { recorder.stop() }
                    recorder.release()
                }
            }
        }

    /**
     * Averages multiple enrollment samples and persists the owner voiceprint locally.
     */
    fun saveEnrolledSamples(samples: List<FloatArray>): Boolean {
        if (samples.isEmpty()) return false
        val dim = samples.first().size
        val avg = FloatArray(dim)
        for (sample in samples) {
            if (sample.size != dim) continue
            for (i in 0 until dim) avg[i] += sample[i]
        }
        val norm = sqrt(avg.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        for (i in 0 until dim) avg[i] /= norm

        return runCatching {
            profileFile.writeText(avg.joinToString(","))
            true
        }.getOrDefault(false)
    }

    /**
     * Returns true if the spoken PCM buffer matches the enrolled owner voice above threshold.
     * If no owner voice is enrolled yet, returns true so the assistant still functions.
     */
    fun matchesOwner(pcm: ShortArray, sampleRate: Int = 16000, threshold: Float = 0.78f): Boolean {
        val enrolled = loadEnrolledVector() ?: return true
        if (pcm.size < sampleRate / 4) return false
        val candidate = extractSignature(pcm, sampleRate)
        return cosineSimilarity(enrolled, candidate) >= threshold
    }

    fun scoreMatch(candidate: FloatArray): Float {
        val enrolled = loadEnrolledVector() ?: return 1f
        return cosineSimilarity(enrolled, candidate)
    }

    private fun loadEnrolledVector(): FloatArray? {
        if (!profileFile.exists()) return null
        return runCatching {
            val parts = profileFile.readText().trim().split(",").mapNotNull { it.toFloatOrNull() }
            if (parts.isEmpty()) null else parts.toFloatArray()
        }.getOrNull()
    }

    private fun extractSignature(pcm: ShortArray, sampleRate: Int): FloatArray {
        EchoRustBridge.extractVoiceSignature(pcm, sampleRate)?.let {
            if (it.isNotEmpty()) return it
        }
        val frameSize = 512
        val hop = 256
        val targetFreqs = floatArrayOf(120f, 200f, 320f, 500f, 800f, 1300f, 2100f, 3200f)
        val bandEnergy = DoubleArray(targetFreqs.size)
        var zcrSum = 0.0
        var voicedFrames = 0
        var totalFrames = 0
        var pitchSum = 0.0

        var offset = 0
        while (offset + frameSize <= pcm.size) {
            var energy = 0.0
            var crossings = 0
            for (i in 0 until frameSize) {
                val s = pcm[offset + i].toDouble() / 32768.0
                energy += s * s
                if (i > 0) {
                    val prev = pcm[offset + i - 1].toInt()
                    val curr = pcm[offset + i].toInt()
                    if ((prev >= 0 && curr < 0) || (prev < 0 && curr >= 0)) crossings++
                }
            }
            val rms = sqrt(energy / frameSize)
            if (rms > 0.015) {
                voicedFrames++
                zcrSum += crossings.toDouble() / frameSize
                for (b in targetFreqs.indices) {
                    val freq = targetFreqs[b]
                    val k = (0.5 + (frameSize * freq) / sampleRate).toInt().coerceIn(1, frameSize / 2 - 1)
                    val omega = (2.0 * Math.PI * k) / frameSize
                    val coeff = 2.0 * kotlin.math.cos(omega)
                    var q1 = 0.0
                    var q2 = 0.0
                    for (i in 0 until frameSize) {
                        val s = pcm[offset + i].toDouble() / 32768.0
                        val q0 = coeff * q1 - q2 + s
                        q2 = q1
                        q1 = q0
                    }
                    val power = q1 * q1 + q2 * q2 - q1 * q2 * coeff
                    bandEnergy[b] += sqrt(abs(power))
                }
                // Simple zero-crossing pitch proxy
                val estHz = (crossings.toDouble() * sampleRate) / (2.0 * frameSize)
                pitchSum += estHz.coerceIn(60.0, 500.0) / 500.0
            }
            totalFrames++
            offset += hop
        }

        val vec = FloatArray(targetFreqs.size + 3)
        val bandSum = bandEnergy.sum().coerceAtLeast(1e-6)
        for (i in targetFreqs.indices) {
            vec[i] = (bandEnergy[i] / bandSum).toFloat()
        }
        val denom = voicedFrames.coerceAtLeast(1)
        vec[targetFreqs.size] = (zcrSum / denom).toFloat()
        vec[targetFreqs.size + 1] = (pitchSum / denom).toFloat()
        vec[targetFreqs.size + 2] = (voicedFrames.toFloat() / totalFrames.coerceAtLeast(1)).coerceIn(0f, 1f)

        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        EchoRustBridge.cosineSimilarity(a, b)?.let { return it }
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom < 1e-8) 0f else (dot / denom).toFloat().coerceIn(0f, 1f)
    }
}
