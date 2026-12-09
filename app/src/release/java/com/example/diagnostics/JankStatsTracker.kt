package com.example.diagnostics

import androidx.activity.ComponentActivity

/**
 * No-op release implementation so JankStats is never packaged or executed in release builds.
 */
class JankStatsTracker {
    fun attach(activity: ComponentActivity) = Unit
    fun setScreen(screenName: String) = Unit
    fun setTrackingEnabled(enabled: Boolean) = Unit
}
