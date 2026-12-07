package com.example.playback

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.annotation.RequiresApi

private const val CAR_CONNECTION_AUTHORITY = "androidx.car.app.connection"

/**
 * Wraps [Context] for Media3 [androidx.media3.session.MediaSession.Builder] so that when Android
 * Auto's connection provider (`androidx.car.app.connection`) is absent on a device/emulator,
 * Media3's background `AndroidAutoConnectionStateObserver` receives `null` cleanly instead of
 * triggering `ActivityThread: Failed to find provider info for androidx.car.app.connection`.
 *
 * When Android Auto IS installed (`resolveContentProvider != null`), returns `this` unchanged.
 */
internal fun Context.wrapForSafeCarConnectionLookup(): Context {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    if (isCarConnectionProviderAvailable(this)) return this
    return SafeMediaSessionContextWrapper(this)
}

private fun isCarConnectionProviderAvailable(context: Context): Boolean {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.resolveContentProvider(
                CAR_CONNECTION_AUTHORITY,
                PackageManager.ComponentInfoFlags.of(0L)
            ) != null
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.resolveContentProvider(CAR_CONNECTION_AUTHORITY, 0) != null
        }
    }.getOrDefault(false)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class SafeMediaSessionContextWrapper(base: Context) : ContextWrapper(base) {
    private val safeAppContext: Context by lazy(LazyThreadSafetyMode.PUBLICATION) {
        SafeAppContextWrapper(base.applicationContext ?: base)
    }

    override fun getApplicationContext(): Context = safeAppContext
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class SafeAppContextWrapper(baseApp: Context) : ContextWrapper(baseApp) {
    private val safeContentResolver: ContentResolver by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val provider = SafeDelegatingContentProvider(baseApp, baseApp.contentResolver)
        val info = ProviderInfo().apply {
            authority = "$CAR_CONNECTION_AUTHORITY;settings"
            packageName = baseApp.packageName
            exported = false
        }
        provider.attachInfo(baseApp, info)
        ContentResolver.wrap(provider)
    }

    override fun getApplicationContext(): Context = this

    override fun getContentResolver(): ContentResolver = safeContentResolver
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class SafeDelegatingContentProvider(
    private val appContext: Context,
    private val realResolver: ContentResolver
) : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (shouldShortCircuitCarConnection(uri)) return null
        return realResolver.query(uri, projection, selection, selectionArgs, sortOrder)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
        cancellationSignal: CancellationSignal?
    ): Cursor? {
        if (shouldShortCircuitCarConnection(uri)) return null
        return realResolver.query(uri, projection, selection, selectionArgs, sortOrder, cancellationSignal)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        queryArgs: Bundle?,
        cancellationSignal: CancellationSignal?
    ): Cursor? {
        if (shouldShortCircuitCarConnection(uri)) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            realResolver.query(uri, projection, queryArgs, cancellationSignal)
        } else {
            realResolver.query(uri, projection, null, null, null, cancellationSignal)
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun call(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? {
        if (authority == CAR_CONNECTION_AUTHORITY && !isCarConnectionProviderAvailable(appContext)) {
            return null
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            realResolver.call(authority, method, arg, extras)
        } else {
            realResolver.call(
                Uri.Builder().scheme("content").authority(authority).build(),
                method,
                arg,
                extras
            )
        }
    }

    override fun getType(uri: Uri): String? {
        if (shouldShortCircuitCarConnection(uri)) return null
        return realResolver.getType(uri)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = realResolver.insert(uri, values)

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        realResolver.delete(uri, selection, selectionArgs)

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = realResolver.update(uri, values, selection, selectionArgs)

    private fun shouldShortCircuitCarConnection(uri: Uri): Boolean {
        return uri.authority == CAR_CONNECTION_AUTHORITY &&
            !isCarConnectionProviderAvailable(appContext)
    }
}
