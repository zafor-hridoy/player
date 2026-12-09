package com.example.diagnostics

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import java.util.Locale

/**
 * Debug-only JankStats wrapper attached to [com.example.MainActivity].
 * Logs janky frames under tag "EncordeJank" along with the current screen name.
 * Replaced by a no-op implementation in release and benchmark builds.
 */
class JankStatsTracker {

    private var jankStats: JankStats? = null
    private var metricsStateHolder: PerformanceMetricsState.Holder? = null

    @Volatile
    private var currentScreen: String = "Launch"

    fun attach(activity: ComponentActivity) {
        if (jankStats != null) return
        runCatching {
            val decorView = activity.window?.decorView ?: return
            val holder = PerformanceMetricsState.getHolderForHierarchy(decorView)
            holder.state?.putState(STATE_KEY_SCREEN, currentScreen)
            metricsStateHolder = holder
            jankStats = JankStats.createAndTrack(activity.window) { frameData ->
                if (frameData.isJank) {
                    val screen = frameData.states
                        .firstOrNull { it.key == STATE_KEY_SCREEN }
                        ?.value
                        ?: currentScreen
                    val uiDurationMs = frameData.frameDurationUiNanos / 1_000_000.0
                    Log.w(
                        TAG,
                        String.format(
                            Locale.US,
                            "Jank on screen=%s durationMs=%.2f states=%s",
                            screen,
                            uiDurationMs,
                            frameData.states.joinToString { "${it.key}=${it.value}" }
                        )
                    )
                }
            }
        }
    }

    fun setScreen(screenName: String) {
        currentScreen = screenName
        metricsStateHolder?.state?.putState(STATE_KEY_SCREEN, screenName)
    }

    fun setTrackingEnabled(enabled: Boolean) {
        jankStats?.isTrackingEnabled = enabled
    }

    companion object {
        const val TAG = "EncordeJank"
        private const val STATE_KEY_SCREEN = "screen"
    }
}
