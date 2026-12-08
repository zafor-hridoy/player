package com.example.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class FftTest {

    @Test
    fun `440 Hz sine produces its peak in the correct log-spaced band`() {
        val sampleRate = 44_100
        val freqHz = 440.0
        val durationSec = 2
        val totalSamples = sampleRate * durationSec

        val pcm = FloatArray(totalSamples) { n ->
            sin(2.0 * PI * freqHz * n.toDouble() / sampleRate.toDouble()).toFloat()
        }

        val analysis = AudioFftSpectrumBeatAnalyzer.analyzeMonoPcm(
            monoSamples = pcm,
            sampleRateHz = sampleRate,
            songId = "sine_440"
        )

        val expectedBand = AudioFftSpectrumBeatAnalyzer.bandIndexForFrequency(freqHz)
        // Band 6 covers ~378.3 Hz .. 550.1 Hz
        assertEquals(6, expectedBand)
        assertTrue(analysis.spectrum.frameCount > 0)

        // Check mid-track frame and average across all frames
        val midFrame = analysis.spectrum.frameCount / 2
        val bandValues = FloatArray(AudioFftSpectrumBeatAnalyzer.BAND_COUNT) { b ->
            analysis.spectrum.bandAt(midFrame, b)
        }

        val peakBand = bandValues.indices.maxByOrNull { bandValues[it] } ?: -1
        assertEquals(
            "Expected peak in band $expectedBand for 440 Hz sine, got $peakBand (${bandValues.toList()})",
            expectedBand,
            peakBand
        )
        assertEquals(255, analysis.spectrum.byteAt(midFrame, expectedBand))
        assertEquals(1.0f, bandValues[expectedBand], 1e-4f)

        for (b in 0 until AudioFftSpectrumBeatAnalyzer.BAND_COUNT) {
            if (b != expectedBand) {
                assertTrue(
                    "Expected band $expectedBand (${bandValues[expectedBand]}) > band $b (${bandValues[b]})",
                    bandValues[expectedBand] > bandValues[b]
                )
            }
        }
    }

    @Test
    fun `silence gives all-zero bands across all frames`() {
        val sampleRate = 44_100
        val silencePcm = FloatArray(sampleRate * 2) { 0f }

        val analysis = AudioFftSpectrumBeatAnalyzer.analyzeMonoPcm(
            monoSamples = silencePcm,
            sampleRateHz = sampleRate,
            songId = "silence"
        )

        assertTrue(analysis.spectrum.frameCount > 0)
        for (f in 0 until analysis.spectrum.frameCount) {
            for (b in 0 until AudioFftSpectrumBeatAnalyzer.BAND_COUNT) {
                assertEquals(
                    "Expected 0 byte at frame=$f band=$b",
                    0,
                    analysis.spectrum.byteAt(f, b)
                )
                assertEquals(
                    "Expected 0f band value at frame=$f band=$b",
                    0f,
                    analysis.spectrum.bandAt(f, b),
                    0f
                )
            }
        }
        assertTrue("Expected no beats on silence", analysis.beats.isEmpty())
    }
}
