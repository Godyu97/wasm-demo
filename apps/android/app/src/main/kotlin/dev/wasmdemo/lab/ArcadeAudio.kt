package dev.wasmdemo.lab

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.*
import kotlin.random.Random

private const val EVENT_DRIFT_BOOST = 131072

// Precomputed multi-layer PCM loops + decaying SFX voices (zero per-frame synthesis!).
// Covers engine RPM harmonics, filtered wind rush, seamless synthwave BGM (kick + hi-hat + bass/arp),
// countdown beeps, boost whoosh, drift-boost turbo cue, rising gate chime, weapon swing,
// metallic hit, crash boom, EMP pulse, and victory fanfare.
// Caches applied volume & playbackRate so redundant Binder IPC calls are skipped.
internal class ArcadeAudio(private val motor: Boolean) : AutoCloseable {
    private val rate = 24000
    private var engine: AudioTrack? = null
    private var wind: AudioTrack? = null
    private var bgm: AudioTrack? = null
    private var effect: AudioTrack? = null
    private var whoosh: AudioTrack? = null
    private var driftCue: AudioTrack? = null
    private var fanfare: AudioTrack? = null
    private var fanfarePlayed = false

    private var lastEngineVol = -1f
    private var lastEngineRate = -1
    private var lastWindVol = -1f
    private var lastWindRate = -1
    private var lastBgmVol = -1f
    private var lastBgmRate = -1
    private var lastDriftTimer = -1f

    private fun voice(samples: ShortArray, loop: Boolean, music: Boolean = false): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(if (music) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION)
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

    private fun setVolumeIfChanged(track: AudioTrack, target: Float, last: Float): Float {
        val clamped = target.coerceIn(0f, 1f)
        if (last < 0f || abs(clamped - last) > 0.015f || (clamped == 0f && last != 0f)) {
            track.setVolume(clamped)
            return clamped
        }
        return last
    }

    private fun setRateIfChanged(track: AudioTrack, target: Int, last: Int): Int {
        val clamped = target.coerceIn(4000, rate * 4)
        if (last < 0 || abs(clamped - last) > (last * 0.03f).toInt().coerceAtLeast(100)) {
            track.playbackRate = clamped
            return clamped
        }
        return last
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

    // Seamless 4-bar synthwave loop inspired by apps/web/src/game/audio.ts (kick + hi-hat + bass + arp).
    private fun buildSynthwaveBgm(): ShortArray {
        val steps = 64
        val stepSamples = (rate * 15 / 116) // ~116 BPM 16th-note pulse
        val total = steps * stepSamples
        val out = FloatArray(total)
        val rng = Random(707)
        val roots = doubleArrayOf(55.0, 41.203, 49.0, 36.708)
        val arpMult = doubleArrayOf(4.0, 6.0, 8.0, 12.0)

        var kickPhase = 0.0
        var bassPhase = 0.0
        var hpPrev = 0f
        var hpOut = 0f
        var bassLp = 0f

        for (step in 0 until steps) {
            val start = step * stepSamples
            val root = roots[(step / 16) % roots.size]
            val isKick = step % 4 == 0
            val isOffBeat = step % 2 == 1
            val hatAccent = if (step % 2 == 0) 0.085f else 0.04f
            val noteHz = if (isOffBeat) root * arpMult[(step shr 1) % 4] else root

            if (isKick) kickPhase = 0.0
            val renderLen = (stepSamples * 2).coerceAtMost(total - start)
            for (k in 0 until renderLen) {
                val p = start + k
                val t = k.toDouble() / rate
                var sample = 0f

                // Synth bass / arp voice
                if (k < stepSamples) {
                    val env = min(1.0, t / 0.008) * exp(-t * if (isOffBeat) 9.0 else 7.2)
                    bassPhase += noteHz / rate
                    val ph = bassPhase % 1.0
                    val raw = if (isOffBeat) {
                        // Crisp triangle arp
                        (if (ph < 0.5) ph * 4.0 - 1.0 else 3.0 - ph * 4.0).toFloat()
                    } else {
                        // Warm filtered sawtooth bass
                        val w = ph * 2.0 * PI
                        (0.62 * sin(w) + 0.34 * sin(2.0 * w) + 0.19 * sin(3.0 * w) + 0.10 * sin(4.0 * w)).toFloat()
                    }
                    val cutoff = if (isOffBeat) 0.35f else 0.18f
                    bassLp += (raw - bassLp) * cutoff
                    sample += bassLp * env.toFloat() * if (isOffBeat) 0.16f else 0.28f
                }

                // Kick drum on quarter-notes
                if (isKick && t < 0.22) {
                    val freq = 42.0 + 96.0 * exp(-t * 28.0)
                    kickPhase += freq / rate
                    val kEnv = exp(-t * 15.5)
                    sample += sin(kickPhase * 2.0 * PI).toFloat() * kEnv.toFloat() * 0.42f
                } else if (!isKick && t < 0.07) {
                    // High-passed noise hi-hat
                    val white = rng.nextFloat() * 2f - 1f
                    hpOut = 0.72f * (hpOut + white - hpPrev)
                    hpPrev = white
                    val hEnv = exp(-t * 48.0).toFloat()
                    sample += hpOut * hEnv * hatAccent
                }
                out[p] += sample
            }
        }
        // Short crossfade tail -> head for click-free loop boundary
        val fade = 128
        for (i in 0 until fade) {
            val a = i.toFloat() / fade
            val tailIdx = total - fade + i
            out[i] = out[i] * a + out[tailIdx] * (1f - a)
            out[tailIdx] = out[tailIdx] * (1f - a)
        }
        return ShortArray(total) { i ->
            (tanh(out[i].toDouble() * 1.15) * 21000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    // Distinct twin-oscillator turbo chirp + air burst for DRIFT_BOOST (event 131072).
    private fun buildDriftBoostCue(): ShortArray {
        val dur = 0.38f
        val n = (rate * dur).toInt()
        val rng = Random(131)
        var phase1 = 0.0
        var phase2 = 0.0
        var bp = 0f
        return ShortArray(n) { i ->
            val t = i.toFloat() / rate
            val norm = i.toFloat() / n
            val f1 = 290.0 + 960.0 * norm.toDouble().pow(1.4)
            val f2 = f1 * 1.498 // bright fifth harmonic
            phase1 += f1 / rate
            phase2 += f2 / rate
            val env = min(1f, t / 0.012f) * exp(-norm * 4.2f)
            val tone = (sin(phase1 * 2.0 * PI) * 0.65 + sin(phase2 * 2.0 * PI) * 0.35).toFloat() * env
            val white = rng.nextFloat() * 2f - 1f
            bp += (white - bp) * (0.12f + norm * 0.35f)
            val rush = bp * sin(norm * PI.toFloat()).pow(0.7f) * 0.38f
            ((tone * 0.72f + rush) * 22000f).toInt().coerceIn(-32767, 32767).toShort()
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

    fun update(hud: Hud, engineVol: Float = 0.8f, musicVol: Float = 0.45f, sfxVol: Float = 0.8f) {
        val eGain = engineVol.coerceIn(0f, 1f)
        val mGain = musicVol.coerceIn(0f, 1f)
        val sGain = sfxVol.coerceIn(0f, 1f)

        if (motor && engine == null) {
            // Rich harmonic engine waveform inspired by Web's Synth periodic wave
            engine = voice(ShortArray(rate / 5) {
                val phase = it * 2.0 * PI * 100.0 / rate
                val s = sin(phase) + 0.51 * sin(2 * phase) + 0.27 * sin(3 * phase) +
                    0.36 * sin(4 * phase) + 0.43 * sin(0.5 * phase) + 0.16 * sin(1.05 * phase)
                (s * 7600.0).toInt().coerceIn(-32767, 32767).toShort()
            }, true)
            wind = voice(buildNoiseWhoosh(1.2f, 520f, 820f, 0.55f), true)
            bgm = voice(buildSynthwaveBgm(), true, music = true)
        }
        engine?.let {
            val v = hud.speed / 3.6f
            val gear = min(6, 1 + (v / 13.7f).toInt())
            val rpm = min(1f, if (gear == 1) 0.105f + v * 0.062f else 0.51f + (v - (gear - 1) * 13.7f) * 0.458f / 13.7f)
            lastEngineRate = setRateIfChanged(it, ((37f + rpm * 126f) * rate / 100f).toInt(), lastEngineRate)
            val vol = (0.09f + rpm * 0.10f + if (hud.boost) 0.05f else 0f) * eGain
            lastEngineVol = setVolumeIfChanged(it, vol, lastEngineVol)
            if (eGain > 0.005f && it.playState != AudioTrack.PLAYSTATE_PLAYING) it.play()
        }
        wind?.let {
            val v = (hud.speed / 280f).coerceIn(0f, 1f)
            val vol = (v * v * 0.24f + (if (hud.boost) 0.19f else 0f) + hud.slip.coerceIn(0f, 1f) * 0.17f) * eGain
            lastWindVol = setVolumeIfChanged(it, vol, lastWindVol)
            lastWindRate = setRateIfChanged(it, (rate * (0.8f + v * 0.65f)).toInt(), lastWindRate)
            if (eGain > 0.005f && it.playState != AudioTrack.PLAYSTATE_PLAYING) it.play()
        }
        bgm?.let {
            val v = (hud.speed / 280f).coerceIn(0f, 1f)
            val targetVol = if (hud.ended) 0f else mGain * 0.58f
            lastBgmVol = setVolumeIfChanged(it, targetVol, lastBgmVol)
            val targetRate = (rate * (0.94f + v * 0.14f + if (hud.boost) 0.06f else 0f)).toInt()
            lastBgmRate = setRateIfChanged(it, targetRate, lastBgmRate)
            if (targetVol > 0.005f && it.playState != AudioTrack.PLAYSTATE_PLAYING) it.play()
        }
        if (hud.ended && motor && !fanfarePlayed) {
            fanfarePlayed = true
            fanfare?.release()
            fanfare = voice(buildFanfare(hud.endedWon), false).also {
                it.setVolume(0.52f * sGain)
                it.play()
            }
        } else if (!hud.ended) {
            fanfarePlayed = false
        }
        if (motor && sGain > 0.005f && hud.events and EVENT_DRIFT_BOOST != 0 && hud.timer != lastDriftTimer) {
            lastDriftTimer = hud.timer
            if (driftCue == null) driftCue = voice(buildDriftBoostCue(), false)
            driftCue?.let {
                it.stop()
                it.playbackHeadPosition = 0
                it.setVolume(0.68f * sGain)
                it.play()
            }
        }
        if (motor && sGain > 0.005f && hud.events and (512 or 256 or 2 or 4) != 0) {
            if (whoosh == null) whoosh = voice(buildNoiseWhoosh(0.32f, 2400f, 400f, 0.72f), false)
            whoosh?.let {
                it.stop()
                it.playbackHeadPosition = 0
                it.setVolume(0.75f * sGain)
                it.playbackRate = when {
                    hud.events and 512 != 0 -> (rate * 1.15f).toInt()
                    hud.events and 2 != 0 -> (rate * 0.55f).toInt()
                    else -> rate
                }
                it.play()
            }
        }
        if (hud.tone == 0 || sGain <= 0.005f) return
        if (effect == null) effect = voice(ShortArray(rate / 4) {
            val phase = it * 2.0 * PI * 480.0 / rate
            val envelope = min(1.0, it / 96.0) * exp(-it * 24.0 / rate)
            ((sin(phase) + 0.25 * sin(phase * 2)) * envelope * 9400.0).toInt().toShort()
        }, false)
        effect?.let {
            it.stop()
            it.playbackHeadPosition = 0
            it.setVolume(0.72f * sGain)
            it.playbackRate = (rate * hud.tone / 480).coerceIn(4000, rate * 4)
            it.play()
        }
    }

    override fun close() {
        engine?.release(); wind?.release(); bgm?.release(); effect?.release()
        whoosh?.release(); driftCue?.release(); fanfare?.release()
        engine = null; wind = null; bgm = null; effect = null
        whoosh = null; driftCue = null; fanfare = null
        lastEngineVol = -1f; lastEngineRate = -1
        lastWindVol = -1f; lastWindRate = -1
        lastBgmVol = -1f; lastBgmRate = -1
        lastDriftTimer = -1f
    }
}

@androidx.compose.runtime.Composable
internal fun GameAudio(
    playing: Boolean,
    motor: Boolean,
    hud: Hud,
    engineVol: Float = 0.8f,
    musicVol: Float = 0.45f,
    sfxVol: Float = 0.8f,
) {
    if (!playing) return
    val audio = androidx.compose.runtime.remember { ArcadeAudio(motor) }
    androidx.compose.runtime.DisposableEffect(audio) { onDispose { audio.close() } }
    androidx.compose.runtime.LaunchedEffect(hud, engineVol, musicVol, sfxVol) {
        try {
            audio.update(hud, engineVol, musicVol, sfxVol)
        } catch (e: RuntimeException) {
            Log.w("RustArcade", "Audio unavailable", e)
            audio.close()
        }
    }
}
