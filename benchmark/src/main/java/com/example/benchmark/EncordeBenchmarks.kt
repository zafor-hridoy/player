package com.example.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Macrobenchmark suite measuring Encorde's 5 core journeys:
 * 1. Cold startup
 * 2. Scroll the Songs list
 * 3. Open Now Playing from the mini player and back
 * 4. Open the drawer and navigate to History
 * 5. Type in search
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class EncordeBenchmarks {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = EncordeJourneys.TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.COLD,
        setupBlock = {
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
        }
    ) {
        startActivityAndWait()
        EncordeJourneys.waitForLibraryReady(this)
    }

    @Test
    fun scrollSongsList() = benchmarkRule.measureRepeated(
        packageName = EncordeJourneys.TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
            startActivityAndWait()
            EncordeJourneys.waitForLibraryReady(this)
        }
    ) {
        EncordeJourneys.scrollSongsList(this)
    }

    @Test
    fun openNowPlayingFromMiniPlayerAndBack() = benchmarkRule.measureRepeated(
        packageName = EncordeJourneys.TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
            startActivityAndWait()
            EncordeJourneys.waitForLibraryReady(this)
            EncordeJourneys.ensureMiniPlayerVisible(this)
        }
    ) {
        EncordeJourneys.openNowPlayingFromMiniPlayerAndBack(this)
    }

    @Test
    fun openDrawerAndNavigateToHistory() = benchmarkRule.measureRepeated(
        packageName = EncordeJourneys.TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
            startActivityAndWait()
            EncordeJourneys.waitForLibraryReady(this)
        }
    ) {
        EncordeJourneys.openDrawerAndNavigateToHistory(this)
    }

    @Test
    fun typeInSearch() = benchmarkRule.measureRepeated(
        packageName = EncordeJourneys.TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
            startActivityAndWait()
            EncordeJourneys.waitForLibraryReady(this)
        }
    ) {
        EncordeJourneys.typeInSearch(this)
    }
}
