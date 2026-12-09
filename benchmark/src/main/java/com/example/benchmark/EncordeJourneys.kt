package com.example.benchmark

import android.os.Build
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

internal object EncordeJourneys {
    const val TARGET_PACKAGE = "com.aistudio.pulsewave.k7m9x2"
    private const val UI_TIMEOUT_MS = 5_000L

    fun grantAudioPermissions(scope: MacrobenchmarkScope) {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            "android.permission.READ_MEDIA_AUDIO"
        } else {
            "android.permission.READ_EXTERNAL_STORAGE"
        }
        scope.device.executeShellCommand("pm grant $TARGET_PACKAGE $permission")
    }

    fun waitForLibraryReady(scope: MacrobenchmarkScope) {
        scope.device.wait(Until.hasObject(By.res("open_drawer_button")), UI_TIMEOUT_MS)
        scope.device.waitForIdle()
    }

    fun scrollSongsList(scope: MacrobenchmarkScope) {
        val device = scope.device
        val songsList = device.wait(Until.findObject(By.res("songs_list")), UI_TIMEOUT_MS)
            ?: device.findObject(By.scrollable(true))
            ?: return
        songsList.setGestureMargin(device.displayWidth / 5)
        repeat(2) {
            songsList.fling(Direction.DOWN)
            device.waitForIdle()
        }
        repeat(2) {
            songsList.fling(Direction.UP)
            device.waitForIdle()
        }
    }

    fun ensureMiniPlayerVisible(scope: MacrobenchmarkScope) {
        val device = scope.device
        if (device.findObject(By.res("mini_player_bar")) != null) return

        // Start playback from Play all button or first song row if songs are available
        val playAll = device.findObject(By.res("songs_play_all"))
            ?: device.findObject(By.text("Play all"))
        if (playAll != null) {
            playAll.click()
            device.wait(Until.hasObject(By.res("mini_player_bar")), UI_TIMEOUT_MS)
            device.waitForIdle()
            return
        }

        val songsList = device.findObject(By.res("songs_list"))
        val clickableChild = songsList?.children?.firstOrNull { it.isClickable }
        if (clickableChild != null) {
            clickableChild.click()
            device.wait(Until.hasObject(By.res("mini_player_bar")), UI_TIMEOUT_MS)
            device.waitForIdle()
        }
    }

    fun openNowPlayingFromMiniPlayerAndBack(scope: MacrobenchmarkScope) {
        val device = scope.device
        val miniPlayer = device.wait(Until.findObject(By.res("mini_player_bar")), UI_TIMEOUT_MS)
            ?: return
        miniPlayer.click()
        val collapseButton = device.wait(
            Until.findObject(By.res("now_playing_collapse")),
            UI_TIMEOUT_MS
        )
        device.waitForIdle()
        if (collapseButton != null) {
            collapseButton.click()
        } else {
            device.pressBack()
        }
        device.wait(Until.hasObject(By.res("mini_player_bar")), UI_TIMEOUT_MS)
        device.waitForIdle()
    }

    fun openDrawerAndNavigateToHistory(scope: MacrobenchmarkScope) {
        val device = scope.device
        val drawerButton = device.wait(
            Until.findObject(By.res("open_drawer_button")),
            UI_TIMEOUT_MS
        ) ?: return
        drawerButton.click()

        val historyItem = device.wait(Until.findObject(By.res("drawer_history")), UI_TIMEOUT_MS)
            ?: device.wait(Until.findObject(By.text("History")), UI_TIMEOUT_MS)
            ?: return
        historyItem.click()

        device.wait(Until.hasObject(By.res("history_screen")), UI_TIMEOUT_MS)
        device.waitForIdle()

        val backButton = device.findObject(By.res("history_back_button"))
        if (backButton != null) {
            backButton.click()
        } else {
            device.pressBack()
        }
        device.wait(Until.hasObject(By.res("open_drawer_button")), UI_TIMEOUT_MS)
        device.waitForIdle()
    }

    fun typeInSearch(scope: MacrobenchmarkScope, query: String = "love") {
        val device = scope.device
        val searchToggle = device.wait(
            Until.findObject(By.res("search_toggle_button")),
            UI_TIMEOUT_MS
        ) ?: return
        searchToggle.click()

        val searchInput = device.wait(Until.findObject(By.res("search_input")), UI_TIMEOUT_MS)
            ?: return
        searchInput.text = query
        device.waitForIdle()

        // Dismiss keyboard and return to Library tab
        device.pressBack()
        device.waitForIdle()
        if (device.findObject(By.res("search_input")) != null) {
            device.pressBack()
            device.waitForIdle()
        }
    }
}
