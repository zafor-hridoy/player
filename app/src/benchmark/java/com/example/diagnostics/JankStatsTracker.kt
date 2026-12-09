package com.example.diagnostics

import androidx.activity.ComponentActivity

/**
 * No-op benchmark implementation so JankStats does not skew benchmark runs.
 */
class JankStatsTracker {
    fun attach(activity: ComponentActivity) = Unit
    fun setScreen(screenName: String) = Unit
    fun setTrackingEnabled(enabled: Boolean) = Unit
}
