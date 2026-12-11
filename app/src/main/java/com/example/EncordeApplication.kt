package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseWaveDatabase
import com.example.diagnostics.AppDiagnosticsLog
import com.example.downloader.BuiltInDownloadEngine
import com.example.downloader.DownloadCaptureManager
import com.example.downloader.EngineAutoUpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/**
 * Application entry point for Encorde.
 *
 * [onCreate] intentionally performs NO heavy work on the main thread (no MediaStore scans,
 * no DB queries, no blocking file I/O, no artwork decoding). Singletons are initialized lazily
 * on first access and heavy engine setup runs asynchronously on [Dispatchers.IO].
 */
open class EncordeApplication : Application(), ImageLoaderFactory {

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: PulseWaveDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PulseWaveDatabase.getInstance(this)
    }

    val preferencesRepository: PreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PreferencesRepository(this)
    }

    val downloadCaptureManager: DownloadCaptureManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DownloadCaptureManager(this)
    }

    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLog.attach(this)
        BuiltInDownloadEngine.initAsync(this)
        appInitScope.launch {
            runCatching {
                BuiltInDownloadEngine.trimEngineCacheIfOverLimit(this@EncordeApplication)
            }
            val enabled = runCatching { preferencesRepository.getAutoUpdateEngineEnabled() }
                .getOrDefault(true)
            EngineAutoUpdateWorker.syncSchedule(this@EncordeApplication, enabled)
        }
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
