package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerPreferences
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.PulseWaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsRowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `all Library rows share identical start padding and do not clip title or description`() {
        composeRule.setContent {
            PulseWaveTheme {
                SettingsScreen(
                    preferences = PlayerPreferences(),
                    discoveredFolders = listOf("Music", "Downloads"),
                    hiddenTracks = emptyList(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onCrossfadeChange = {},
                    onEvenOutVolumeChange = {},
                    onHideShortAudioChange = {},
                    onHideMessagingAudioChange = {},
                    onShowDuplicatesOnceChange = {},
                    onAddExcludedFolder = {},
                    onRemoveExcludedFolder = {},
                    onOpenRecentlyDeleted = {},
                    onRescanLibrary = {}
                )
            }
        }

        val libraryRows = listOf(
            "settings_show_duplicates_row" to "Show duplicates once",
            "settings_hide_short_audio_row" to "Hide short audio",
            "settings_hide_messaging_audio_row" to "Hide audio from messaging apps",
            "settings_excluded_folders_row" to "Excluded folders",
            "settings_hidden_songs_row" to "Hidden songs",
            "settings_recently_deleted_row" to "Recently deleted"
        )

        val rowLefts = mutableListOf<Pair<String, Float>>()
        val titleLefts = mutableListOf<Pair<String, Float>>()

        for ((rowTag, titleText) in libraryRows) {
            val rowNode = composeRule.onNodeWithTag(rowTag)
            rowNode.performScrollTo()
            rowNode.assertIsDisplayed()

            val rowUnclipped = rowNode.getUnclippedBoundsInRoot()
            val rowBounds = rowNode.fetchSemanticsNode().boundsInRoot
            assertTrue("Row $rowTag should have positive width", rowBounds.width > 0f)
            assertEquals(
                "Row $rowTag must not be horizontally clipped on left",
                rowUnclipped.left.value,
                rowBounds.left / composeRule.density.density,
                1.0f
            )
            rowLefts.add(rowTag to rowUnclipped.left.value)

            val titleNode = composeRule.onNodeWithText(titleText)
            titleNode.assertIsDisplayed()
            val titleUnclipped = titleNode.getUnclippedBoundsInRoot()
            val titleClipped = titleNode.fetchSemanticsNode().boundsInRoot
            val titleClippedLeftDp = titleClipped.left / composeRule.density.density

            assertTrue(
                "Title '$titleText' left ($titleClippedLeftDp dp) must not be clipped past row left (${rowUnclipped.left})",
                titleClippedLeftDp >= rowUnclipped.left.value - 0.5f
            )
            assertEquals(
                "Title '$titleText' must not be clipped horizontally on the start edge",
                titleUnclipped.left.value,
                titleClippedLeftDp,
                0.5f
            )
            titleLefts.add(titleText to titleUnclipped.left.value)
        }

        val referenceRowLeft = rowLefts.first().second
        rowLefts.forEach { (tag, leftDp) ->
            assertTrue(
                "All Library rows must share the same start padding: expected $referenceRowLeft dp, got $leftDp dp for $tag",
                abs(leftDp - referenceRowLeft) <= 0.5f
            )
        }

        val referenceTitleLeft = titleLefts.first().second
        titleLefts.forEach { (title, leftDp) ->
            assertTrue(
                "All Library row titles must align at the same start coordinate: expected $referenceTitleLeft dp, got $leftDp dp for '$title'",
                abs(leftDp - referenceTitleLeft) <= 0.5f
            )
        }
        assertTrue(
            "Library rows must have generous positive start inset from screen edge",
            referenceRowLeft >= 16.dp.value
        )
    }
}
