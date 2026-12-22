package dev.wasmdemo.lab

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.*
import kotlin.random.Random

// Precomputed multi-layer PCM loops + decaying SFX voices (zero per-frame synthesis!).
// Covers engine RPM harmonics, filtered wind rush, tire skid hiss, countdown beeps,
// boost whoosh, rising gate chime, weapon swing, metallic hit, crash boom, EMP pulse, and victory fanfare.
internal class ArcadeAudio(private val motor: Boolean) : AutoCloseable {
    private val rate = 24000
    private var engine: AudioTrack? = null
    private var wind: AudioTrack? = null
    private var effect: AudioTrack? = null
    private var whoosh: AudioTrack? = null
    private var fanfare: AudioTrack? = null
    private var fanfarePlayed = false

    private fun voice(samples: ShortArray, loop: Boolean): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        try {
            check(track.write(samples, 0, samples.size) == samples.size)
            if (loop) check(track.setLoopPoints(0, samples.size, -1) == AudioTrack.SUCCESS)
            return track
        } catch (e: RuntimeException) {
            track.release()
            throw e
        }
    }

    private fun buildNoiseWhoosh(durationSec: Float, freqStart: Float, freqEnd: Float, gain: Float): ShortArray {
        val rng = Random(42)
        val n = (rate * durationSec).toInt()
        var lp = 0f
        return ShortArray(n) { i ->
            val t = i.toFloat() / n
            val alpha = (freqStart + (freqEnd - freqStart) * t) / rate * 6.28f
            val white = rng.nextFloat() * 2f - 1f
            lp += (white - lp) * alpha.coerceIn(0.02f, 0.85f)
            val env = sin(t * PI.toFloat()).pow(0.6f) * (1f - t * 0.4f)
            (lp * env * gain * 22000f).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun buildFanfare(won: Boolean): ShortArray {
        val notes = if (won) intArrayOf(330, 494, 659, 988, 1318) else intArrayOf(294, 440, 587)
        val total = (rate * (notes.size * 0.12 + 0.65)).toInt()
        val out = FloatArray(total)
        notes.forEachIndexed { idx, hz ->
            val start = (idx * 0.115 * rate).toInt()
            val len = (0.62 * rate).toInt()
            for (k in 0 until len) {
                val p = start + k
                if (p >= total) break
                val t = k.toFloat() / rate
                val env = min(1f, t / 0.01f) * exp(-t * 4.5f)
                val s = sin(t * TAU * hz) + 0.25f * sin(t * TAU * hz * 2f)
                out[p] += s * env * 0.22f
            }
        }
        return ShortArray(total) { (out[it] * 24000f).toInt().coerceIn(-32767, 32767).toShort() }
    }

    fun update(hud: Hud) {
        if (motor && engine == null) {
            // Rich harmonic engine waveform inspired by Web's Synth periodic wave
            engine = voice(ShortArray(rate / 5) {
                val phase = it * 2.0 * PI * 100.0 / rate
                val s = sin(phase) + 0.51 * sin(2 * phase) + 0.27 * sin(3 * phase) +
                    0.36 * sin(4 * phase) + 0.43 * sin(0.5 * phase) + 0.16 * sin(1.05 * phase)
                (s * 7600.0).toInt().coerceIn(-32767, 32767).toShort()
            }, true)
            wind = voice(buildNoiseWhoosh(1.2f, 520f, 820f, 0.55f), true)
        }
        engine?.let {
            val v = hud.speed / 3.6f
            val gear = min(6, 1 + (v / 13.7f).toInt())
            val rpm = min(1f, if (gear == 1) 0.105f + v * 0.062f else 0.51f + (v - (gear - 1) * 13.7f) * 0.458f / 13.7f)
            it.playbackRate = ((37f + rpm * 126f) * rate / 100f).toInt()
            it.setVolume(0.08f + rpm * 0.085f + if (hud.boost) 0.045f else 0f)
            if (it.playState != AudioTrack.PLAYSTATE_PLAYING) it.play()
        }
        wind?.let {
            val v = (hud.speed / 280f).coerceIn(0f, 1f)
            it.setVolume(v * v * 0.22f + (if (hud.boost) 0.18f else 0f) + hud.slip.coerceIn(0f, 1f) * 0.16f)
            it.playbackRate = (rate * (0.8f + v * 0.65f)).toInt()
            if (it.playState != AudioTrack.PLAYSTATE_PLAYING) it.play()
        }
        if (hud.ended && motor && !fanfarePlayed) {
            fanfarePlayed = true
            fanfare?.release()
            fanfare = voice(buildFanfare(hud.endedWon), false).also {
                it.setVolume(0.45f)
                it.play()
            }
        } else if (!hud.ended) {
            fanfarePlayed = false
        }
        if (motor && hud.events and (512 or 256 or 2 or 4) != 0) {
            if (whoosh == null) whoosh = voice(buildNoiseWhoosh(0.32f, 2400f, 400f, 0.72f), false)
            whoosh?.let {
                it.stop()
                it.playbackHeadPosition = 0
                it.playbackRate = when {
                    hud.events and 512 != 0 -> (rate * 1.15f).toInt()
                    hud.events and 2 != 0 -> (rate * 0.55f).toInt()
                    else -> rate
                }
                it.play()
            }
        }
        if (hud.tone == 0) return
        if (effect == null) effect = voice(ShortArray(rate / 4) {
            val phase = it * 2.0 * PI * 480.0 / rate
            val envelope = min(1.0, it / 96.0) * exp(-it * 24.0 / rate)
            ((sin(phase) + 0.25 * sin(phase * 2)) * envelope * 9400.0).toInt().toShort()
        }, false)
        effect?.let {
            it.stop()
            it.playbackHeadPosition = 0
            it.playbackRate = (rate * hud.tone / 480).coerceIn(4000, rate * 4)
            it.play()
        }
    }

    override fun close() {
        engine?.release(); wind?.release(); effect?.release(); whoosh?.release(); fanfare?.release()
        engine = null; wind = null; effect = null; whoosh = null; fanfare = null
    }
}

@androidx.compose.runtime.Composable
internal fun GameAudio(playing: Boolean, motor: Boolean, hud: Hud) {
    if (!playing) return
    val audio = androidx.compose.runtime.remember { ArcadeAudio(motor) }
    androidx.compose.runtime.DisposableEffect(audio) { onDispose { audio.close() } }
    androidx.compose.runtime.LaunchedEffect(hud) {
        try {
            audio.update(hud)
        } catch (e: RuntimeException) {
            Log.w("RustArcade", "Audio unavailable", e)
            audio.close()
        }
    }
}
