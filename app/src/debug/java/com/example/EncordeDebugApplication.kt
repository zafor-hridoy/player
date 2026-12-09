package com.example

import android.os.StrictMode

/**
 * Debug-only Application subclass that enables StrictMode thread and VM checks
 * with log-only penalties. Never included in release or benchmark builds.
 */
class EncordeDebugApplication : EncordeApplication() {

    override fun onCreate() {
        super.onCreate()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .penaltyLog()
                .build()
        )
    }
}
