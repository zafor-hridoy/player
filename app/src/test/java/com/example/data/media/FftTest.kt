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

    @Test
    fun `440 Hz sine with n = 1024 peaks in the correct bin`() {
        val sampleRate = 44_100
        val freqHz = 440.0
        val n = 1024
        val frame = FloatArray(n) { i ->
            sin(2.0 * PI * freqHz * i.toDouble() / sampleRate.toDouble()).toFloat()
        }
        val magnitudes = FloatArray(n / 2 + 1)
        Radix2Fft.computeMagnitudes(inputFrame = frame, outMagnitudes = magnitudes, n = n)

        val expectedBin = ((freqHz * n.toDouble()) / sampleRate.toDouble()).toInt() // bin 10 (~430.66 Hz)
        val peakBin = magnitudes.indices.maxByOrNull { magnitudes[it] } ?: -1
        assertEquals(
            "Expected peak at bin $expectedBin for 440 Hz sine with n=1024, got $peakBin",
            expectedBin,
            peakBin
        )
        assertTrue("Peak magnitude at bin $peakBin must be strong", magnitudes[peakBin] > 0.35f)
    }

    @Test
    fun `signal with energy only in bass bands leaves the top bands near 0 and not boosted to 1`() {
        val sampleRate = 44_100
        val bassFreqHz = 80.0
        val totalSamples = sampleRate * 2
        val pcm = FloatArray(totalSamples) { i ->
            sin(2.0 * PI * bassFreqHz * i.toDouble() / sampleRate.toDouble()).toFloat()
        }

        val analysis = AudioFftSpectrumBeatAnalyzer.analyzeMonoPcm(
            monoSamples = pcm,
            sampleRateHz = sampleRate,
            songId = "bass_only_80hz"
        )

        val expectedBassBand = AudioFftSpectrumBeatAnalyzer.bandIndexForFrequency(bassFreqHz)
        val midFrame = analysis.spectrum.frameCount / 2
        assertEquals(1.0f, analysis.spectrum.bandAt(midFrame, expectedBassBand), 1e-4f)

        // Top bands (bands 12..15) have no signal energy and must stay near 0 (never boosted to 1)
        for (topBand in 12 until AudioFftSpectrumBeatAnalyzer.BAND_COUNT) {
            val topVal = analysis.spectrum.bandAt(midFrame, topBand)
            assertTrue(
                "Top band $topBand ($topVal) must stay near 0 (< 0.05) and not be boosted to 1",
                topVal < 0.05f
            )
        }
    }
}
