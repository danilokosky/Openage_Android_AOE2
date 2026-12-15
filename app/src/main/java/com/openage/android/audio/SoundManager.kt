package com.openage.android.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.openage.android.engine.assets.WwisePackIndex
import com.openage.android.engine.gamestate.SoundEvent
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Native Android PCM audio engine using AudioTrack.
 * Integrates with [WwisePackIndex] to detect installed AoE2:DE Wwise `.pck` audio packs
 * while providing zero-crash native SFX feedback across all Android devices.
 */
class SoundManager {
    @Volatile
    var muted: Boolean = false

    @Volatile
    private var wwiseIndex: WwisePackIndex? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val sampleRate = 22050

    fun attachWwiseIndex(index: WwisePackIndex) {
        wwiseIndex = index
    }

    fun indexedWwisePacks(): Int = wwiseIndex?.summary?.packCount ?: 0

    fun play(event: SoundEvent) {
        if (muted) return
        executor.execute {
            runCatching {
                when (event) {
                    SoundEvent.SELECT -> playTone(520.0, 620.0, 0.06f, 0.16f)
                    SoundEvent.MOVE_ORDER -> playTone(380.0, 480.0, 0.08f, 0.18f)
                    SoundEvent.ATTACK_ORDER -> playChord(doubleArrayOf(260.0, 195.0), 0.13f, 0.22f)
                    SoundEvent.BOW_SHOT -> playTone(760.0, 280.0, 0.07f, 0.15f)
                    SoundEvent.SWORD_HIT -> playTone(220.0, 110.0, 0.08f, 0.18f)
                    SoundEvent.BUILD_COMPLETE -> playChord(doubleArrayOf(392.0, 493.88, 587.33), 0.22f, 0.18f)
                    SoundEvent.UNIT_READY -> playChord(doubleArrayOf(440.0, 554.37), 0.16f, 0.16f)
                    SoundEvent.DEPOSIT -> playTone(660.0, 880.0, 0.07f, 0.12f)
                    SoundEvent.VICTORY -> playChord(doubleArrayOf(392.0, 493.88, 587.33, 783.99), 0.45f, 0.22f)
                    SoundEvent.DEFEAT -> playChord(doubleArrayOf(293.66, 261.63, 220.0), 0.45f, 0.22f)
                }
            }
        }
    }

    private fun playTone(startFreq: Double, endFreq: Double, durationSec: Float, volume: Float) {
        val count = (sampleRate * durationSec).toInt().coerceAtLeast(256)
        val samples = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / count
            val freq = startFreq + (endFreq - startFreq) * t
            phase += 2.0 * PI * freq / sampleRate
            val env = exp(-t * 5.0) * (1.0 - t)
            val v = (sin(phase) * env * volume * Short.MAX_VALUE).toInt()
            samples[i] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writeBuffer(samples)
    }

    private fun playChord(freqs: DoubleArray, durationSec: Float, volume: Float) {
        val count = (sampleRate * durationSec).toInt().coerceAtLeast(512)
        val samples = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toFloat() / count
            val env = exp(-t * 3.5) * (1.0 - t * 0.6)
            var sum = 0.0
            for (f in freqs) {
                sum += sin(2.0 * PI * f * i / sampleRate)
            }
            val normalized = (sum / freqs.size) * env * volume * Short.MAX_VALUE
            samples[i] = normalized.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        writeBuffer(samples)
    }

    private fun writeBuffer(samples: ShortArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val byteLen = maxOf(minBuf, samples.size * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(byteLen)
            .build()

        track.write(samples, 0, samples.size)
        track.play()
        val sleepMs = ((samples.size.toDouble() / sampleRate) * 1000.0).toLong() + 30L
        Thread.sleep(sleepMs)
        track.stop()
        track.release()
    }

    fun release() {
        executor.shutdownNow()
    }
}
