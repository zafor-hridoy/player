package com.example.data.media

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlin.math.sin

class BeatDetectionTest {

    @Test
    fun `synthetic 120 BPM click track (60s) yields 120 plus or minus 2 bass beats within 30ms and respects minimum spacing`() {
        val sampleRate = 44_100
        val durationSec = 60
        val totalSamples = sampleRate * durationSec
        val pcm = FloatArray(totalSamples)

        // 120 BPM = 2 beats per second = 1 click every 500ms (120 clicks at 0ms, 500ms, ..., 59500ms)
        val clickIntervalMs = 500L
        val clickCount = 120
        val trueClickTimesMs = LongArray(clickCount) { k -> k * clickIntervalMs }

        // Each click is a short damped bass-rich impulse (90 Hz + 120 Hz + transient click) lasting ~18ms
        val clickDurationSamples = (sampleRate * 0.018).toInt()
        for (clickTimeMs in trueClickTimesMs) {
            val startSample = ((clickTimeMs.toDouble() * sampleRate.toDouble()) / 1000.0).toInt()
            for (i in 0 until clickDurationSamples) {
                val idx = startSample + i
                if (idx >= totalSamples) break
                val tSec = i.toDouble() / sampleRate.toDouble()
                val env = exp(-tSec / 0.0045)
                val wave = 0.65 * sin(2.0 * PI * 90.0 * tSec) +
                    0.35 * sin(2.0 * PI * 130.0 * tSec)
                pcm[idx] = (env * wave).toFloat().coerceIn(-1f, 1f)
            }
        }

        val analysis = AudioFftSpectrumBeatAnalyzer.analyzeMonoPcm(
            monoSamples = pcm,
            sampleRateHz = sampleRate,
            songId = "click_120bpm_60s"
        )

        val bassBeats = analysis.bassBeats
        assertTrue(
            "Expected 120 ± 2 bass beats (118..122), but got ${bassBeats.size}",
            bassBeats.size in 118..122
        )

        // Verify every detected bass beat is within ±30ms of the nearest true click
        for (beat in bassBeats) {
            val nearestClickIndex = ((beat.timeMs.toDouble() / clickIntervalMs.toDouble()).roundToLong())
                .toInt()
                .coerceIn(0, clickCount - 1)
            val trueClickMs = trueClickTimesMs[nearestClickIndex]
            val errorMs = abs(beat.timeMs - trueClickMs)
            assertTrue(
                "Bass beat at ${beat.timeMs}ms is ${errorMs}ms away from true click at ${trueClickMs}ms (limit ±30ms)",
                errorMs <= 30L
            )
            assertTrue("Beat strength must be in 0..1, got ${beat.strength}", beat.strength in 0f..1f)
        }

        // Verify minimum spacing is strictly respected (180ms for bass, 120ms for mid and high)
        for (i in 1 until bassBeats.size) {
            val dt = bassBeats[i].timeMs - bassBeats[i - 1].timeMs
            assertTrue(
                "Bass beat spacing ${dt}ms violates 180ms minimum between ${bassBeats[i - 1].timeMs} and ${bassBeats[i].timeMs}",
                dt >= AudioFftSpectrumBeatAnalyzer.BASS_MIN_SPACING_MS
            )
        }
        for (i in 1 until analysis.midBeats.size) {
            val dt = analysis.midBeats[i].timeMs - analysis.midBeats[i - 1].timeMs
            assertTrue(
                "Mid beat spacing ${dt}ms violates 120ms minimum",
                dt >= AudioFftSpectrumBeatAnalyzer.MID_MIN_SPACING_MS
            )
        }
        for (i in 1 until analysis.highBeats.size) {
            val dt = analysis.highBeats[i].timeMs - analysis.highBeats[i - 1].timeMs
            assertTrue(
                "High beat spacing ${dt}ms violates 120ms minimum",
                dt >= AudioFftSpectrumBeatAnalyzer.HIGH_MIN_SPACING_MS
            )
        }
    }
}
