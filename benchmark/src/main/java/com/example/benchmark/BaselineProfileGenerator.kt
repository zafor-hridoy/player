package com.example.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates a Baseline Profile covering Encorde's 5 critical user journeys:
 * 1. Cold startup
 * 2. Scroll the Songs list
 * 3. Open Now Playing from the mini player and back
 * 4. Open the drawer and navigate to History
 * 5. Type in search
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generateBaselineProfile() {
        baselineProfileRule.collect(
            packageName = EncordeJourneys.TARGET_PACKAGE,
            includeInStartupProfile = true
        ) {
            // 1. Cold startup
            EncordeJourneys.grantAudioPermissions(this)
            pressHome()
            startActivityAndWait()
            EncordeJourneys.waitForLibraryReady(this)

            // 2. Scroll the Songs list
            EncordeJourneys.scrollSongsList(this)

            // 3. Open Now Playing from the mini player and back
            EncordeJourneys.ensureMiniPlayerVisible(this)
            EncordeJourneys.openNowPlayingFromMiniPlayerAndBack(this)

            // 4. Open the drawer and navigate to History
            EncordeJourneys.openDrawerAndNavigateToHistory(this)

            // 5. Type in search
            EncordeJourneys.typeInSearch(this)
        }
    }
}
