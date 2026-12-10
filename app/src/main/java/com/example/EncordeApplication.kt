package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.diagnostics.AppDiagnosticsLog
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Application entry point for Encorde.
 *
 * [onCreate] intentionally performs NO heavy work (no MediaStore scans, no DB queries,
 * no file I/O, no artwork decoding). Singletons are initialized lazily on first access
 * and off the main thread wherever possible.
 */
open class EncordeApplication : Application(), ImageLoaderFactory {

    val database: PulseWaveDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PulseWaveDatabase.getInstance(this)
    }

    val preferencesRepository: PreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PreferencesRepository(this)
    }

    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLog.attach(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(250L * 1024L * 1024L)
                    .cleanupDispatcher(Dispatchers.IO)
                    .build()
            }
            .allowHardware(true)
            .crossfade(120)
            .dispatcher(Dispatchers.IO)
            .respectCacheHeaders(false)
            .build()
    }
}
