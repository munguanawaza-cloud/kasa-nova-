package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

object FleetTrackingController {

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(context: Context): Boolean =
        hasFineLocationPermission(context) || hasCoarseLocationPermission(context)

    fun hasGoogleMapsApiKey(): Boolean {
        val key = BuildConfig.MAPS_API_KEY.trim()
        return key.isNotEmpty() && !key.equals("YOUR_GOOGLE_MAPS_API_KEY", ignoreCase = true)
    }

    fun startTrackingService(context: Context, tripId: Long): Boolean {
        if (!hasLocationPermission(context)) return false
        val appContext = context.applicationContext
        val intent = Intent(appContext, FleetLocationService::class.java).apply {
            action = FleetLocationService.ACTION_START_TRACKING
            putExtra(FleetLocationService.EXTRA_TRIP_ID, tripId)
        }
        ContextCompat.startForegroundService(appContext, intent)
        return true
    }

    fun stopTrackingService(context: Context) {
        val appContext = context.applicationContext
        val intent = Intent(appContext, FleetLocationService::class.java).apply {
            action = FleetLocationService.ACTION_STOP_TRACKING
        }
        runCatching { appContext.startService(intent) }
            .onFailure { appContext.stopService(Intent(appContext, FleetLocationService::class.java)) }
    }

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val client = runCatching {
            LocationServices.getFusedLocationProviderClient(context.applicationContext)
        }.getOrNull() ?: return null

        val cts = CancellationTokenSource()
        val current = withTimeoutOrNull(4_500L) {
            runCatching {
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
            }.getOrNull()
        }
        if (current != null && FleetAnalytics.isValidCoordinate(current.latitude, current.longitude)) {
            return current
        }
        cts.cancel()
        val last = withTimeoutOrNull(1_500L) {
            runCatching { client.lastLocation.await() }.getOrNull()
        }
        return last?.takeIf { FleetAnalytics.isValidCoordinate(it.latitude, it.longitude) }
    }
}
