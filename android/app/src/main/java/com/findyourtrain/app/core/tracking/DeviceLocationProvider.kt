package com.findyourtrain.app.core.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** One-shot on-device location lookup. GPS is preferred; NETWORK is a best-effort fallback. */
class DeviceLocationProvider(context: Context) {
    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(timeoutMs: Long = 10_000L): Location? =
        withContext(Dispatchers.Main.immediate) {
            val hasFine = ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val hasCoarse = ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasFine && !hasCoarse) return@withContext null

            suspendCancellableCoroutine { continuation ->
                val providers = buildList {
                    if (hasFine) add(LocationManager.GPS_PROVIDER)
                    if (hasCoarse) add(LocationManager.NETWORK_PROVIDER)
                }.filter { provider ->
                    runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
                }
                val cached = providers.mapNotNull { provider ->
                    runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
                }.maxByOrNull { it.time }
                    ?.takeIf { System.currentTimeMillis() - it.time <= 5 * 60_000L }

                val handler = Handler(Looper.getMainLooper())
                var cleanup: (() -> Unit)? = null
                fun complete(location: Location?) {
                    if (!continuation.isActive) return
                    cleanup?.invoke()
                    continuation.resume(location)
                }
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) = complete(location)
                    @Deprecated("Deprecated by Android")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                val timeout = Runnable { complete(cached) }
                cleanup = {
                    handler.removeCallbacks(timeout)
                    runCatching { locationManager.removeUpdates(listener) }
                }
                continuation.invokeOnCancellation { cleanup?.invoke() }

                if (providers.isEmpty()) {
                    complete(cached)
                    return@suspendCancellableCoroutine
                }
                try {
                    providers.forEach { provider ->
                        locationManager.requestLocationUpdates(
                            provider, 0L, 0f, listener, Looper.getMainLooper()
                        )
                    }
                    handler.postDelayed(timeout, timeoutMs)
                } catch (_: SecurityException) {
                    complete(cached)
                } catch (_: IllegalArgumentException) {
                    complete(cached)
                }
            }
        }
}
