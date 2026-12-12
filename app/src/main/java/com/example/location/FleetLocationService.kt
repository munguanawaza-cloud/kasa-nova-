package com.example.location

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.CrashReporter
import com.example.data.local.FleetTripStatus
import com.example.data.local.FleetVehicleStatus
import com.example.data.local.GpsRoutePointEntity
import com.example.data.local.KasaDatabase
import com.example.data.sync.KasaSyncScheduler
import com.example.utils.TimeUtils
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID

class FleetLocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var localDb: KasaDatabase
    private var activeTripId: Long = 0L
    private var locationCallback: LocationCallback? = null
    private var pointsRecordedInService: Int = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private val locationMutex = Mutex()

    override fun onCreate() {
        super.onCreate()
        localDb = KasaDatabase.getInstance(applicationContext)
        fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_TRACKING -> {
                stopActiveTrackingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START_TRACKING, null -> {
                if (!FleetTrackingController.hasLocationPermission(this)) {
                    CrashReporter.logBreadcrumb(TAG, "Missing location permission; refusing FGS start")
                    _isTrackingRunning.value = false
                    stopSelf()
                    return START_NOT_STICKY
                }
                val requestedTripId = intent?.getLongExtra(EXTRA_TRIP_ID, 0L) ?: 0L
                startForegroundWithNotification(
                    distanceKm = 0.0,
                    pointCount = 0
                )
                serviceScope.launch {
                    val activeTrip = if (requestedTripId > 0L) {
                        localDb.fleetTripDao().getById(requestedTripId)
                    } else {
                        localDb.fleetTripDao().getActiveTrip()
                    }
                    if (activeTrip == null ||
                        activeTrip.status != FleetTripStatus.ACTIVE ||
                        activeTrip.consentAcceptedAtMillis <= 0L
                    ) {
                        CrashReporter.logBreadcrumb(TAG, "No explicitly consented active trip found; stopping FGS")
                        stopTrackingForegroundOnly()
                        return@launch
                    }
                    activeTripId = activeTrip.id
                    _isTrackingRunning.value = true
                    updateNotification(activeTrip.totalDistanceKm, activeTrip.routePointCount)
                    startLocationUpdates()
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun acquireTrackingWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(MAX_WAKELOCK_MS)
            }
        }
    }

    private fun releaseTrackingWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun startForegroundWithNotification(distanceKm: Double, pointCount: Int) {
        acquireTrackingWakeLock()
        val notification = buildTrackingNotification(distanceKm, pointCount)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (!FleetTrackingController.hasLocationPermission(this)) {
            stopTrackingForegroundOnly()
            return
        }
        if (locationCallback != null) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(FASTEST_INTERVAL_MS)
            .setMinUpdateDistanceMeters(MIN_DISTANCE_METERS)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                serviceScope.launch {
                    handleLocationSample(loc)
                }
            }
        }
        locationCallback = callback
        runCatching {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }.onFailure { err ->
            CrashReporter.recordNonFatal(TAG, "Failed requesting FusedLocation updates", err)
            stopTrackingForegroundOnly()
        }
    }

    private suspend fun handleLocationSample(location: Location) {
        locationMutex.withLock {
            val trip = localDb.fleetTripDao().getById(activeTripId)
                ?: localDb.fleetTripDao().getActiveTrip()
            if (trip == null ||
                trip.status != FleetTripStatus.ACTIVE ||
                trip.consentAcceptedAtMillis <= 0L
            ) {
                stopTrackingForegroundOnly()
                return@withLock
            }

            val previousPoint = localDb.gpsRoutePointDao().getLastPointForTrip(trip.id)
            val accuracy = if (location.hasAccuracy()) location.accuracy else 15f
            val now = location.time.takeIf { it > 0L } ?: TimeUtils.nowMillis()

            if (!FleetAnalytics.shouldAcceptGpsPoint(
                    previous = previousPoint,
                    lat = location.latitude,
                    lng = location.longitude,
                    accuracyMeters = accuracy,
                    timestampMillis = now
                )
            ) {
                return@withLock
            }

        val speedMps = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else 0f
        val bearing = if (location.hasBearing()) location.bearing else 0f
        val remoteId = "pt_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val point = GpsRoutePointEntity(
            remoteId = remoteId,
            tripId = trip.id,
            tripRemoteId = trip.remoteId,
            userId = trip.userId,
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = accuracy,
            speedMps = speedMps,
            bearing = bearing,
            recordedAtMillis = now,
            dayKey = trip.dayKey.ifBlank { TimeUtils.todayKey(now) },
            isSynced = false
        )

        localDb.gpsRoutePointDao().insertRoutePointAndUpdateTrip(
            point = point,
            speedKmh = speedMps * 3.6,
            tripDao = localDb.fleetTripDao(),
            vehicleDao = localDb.vehicleDao()
        )
        pointsRecordedInService++

        val updatedTrip = localDb.fleetTripDao().getById(trip.id)
        if (updatedTrip != null) {
            updateNotification(updatedTrip.totalDistanceKm, updatedTrip.routePointCount)
        }
            if (pointsRecordedInService % 5 == 0) {
                KasaSyncScheduler.enqueueImmediateSync(applicationContext)
            }
        }
    }

    private fun stopActiveTrackingAndSelf() {
        serviceScope.launch {
            runCatching {
                val trip = localDb.fleetTripDao().getById(activeTripId)
                    ?: localDb.fleetTripDao().getActiveTrip()
                if (trip != null && trip.status == FleetTripStatus.ACTIVE) {
                    val now = TimeUtils.nowMillis()
                    localDb.fleetTripDao().update(
                        trip.copy(
                            status = FleetTripStatus.COMPLETED,
                            endMillis = now.coerceAtLeast(trip.startMillis),
                            updatedAt = now,
                            isSynced = false
                        )
                    )
                    if (trip.vehicleId > 0L) {
                        localDb.vehicleDao().getById(trip.vehicleId)?.let { v ->
                            localDb.vehicleDao().update(
                                v.copy(
                                    status = FleetVehicleStatus.IDLE,
                                    speedKmh = 0.0,
                                    lastUpdatedMillis = now,
                                    updatedAt = now,
                                    isSynced = false
                                )
                            )
                        }
                    }
                    KasaSyncScheduler.enqueueImmediateSync(applicationContext)
                }
            }
            stopTrackingForegroundOnly()
        }
    }

    private fun stopTrackingForegroundOnly() {
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        releaseTrackingWakeLock()
        _isTrackingRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Suivi Flotte GPS KASA NOVA",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Affiche le suivi GPS actif pendant une session de travail autorisée."
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(distanceKm: Double, pointCount: Int) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(NOTIFICATION_ID, buildTrackingNotification(distanceKm, pointCount))
    }

    private fun buildTrackingNotification(distanceKm: Double, pointCount: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FleetLocationService::class.java).apply {
            action = ACTION_STOP_TRACKING
        }
        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val kmStr = String.format(Locale.US, "%.2f km", distanceKm)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("KASA NOVA · Suivi GPS actif / تتبع GPS نشط")
            .setContentText("$kmStr · $pointCount points GPS")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop / إيقاف", stopPending)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        releaseTrackingWakeLock()
        _isTrackingRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "FleetLocationService"
        private const val CHANNEL_ID = "kasa_fleet_tracking"
        private const val NOTIFICATION_ID = 4209
        const val ACTION_START_TRACKING = "com.example.location.ACTION_START_TRACKING"
        const val ACTION_STOP_TRACKING = "com.example.location.ACTION_STOP_TRACKING"
        const val EXTRA_TRIP_ID = "extra_trip_id"

        private const val UPDATE_INTERVAL_MS = 10_000L
        private const val FASTEST_INTERVAL_MS = 5_000L
        private const val MIN_DISTANCE_METERS = 15f
        private const val WAKE_LOCK_TAG = "kasanova:fleet_gps_wakelock"
        private const val MAX_WAKELOCK_MS = 8 * 60 * 60 * 1000L

        private val _isTrackingRunning = MutableStateFlow(false)
        val isTrackingRunning: StateFlow<Boolean> = _isTrackingRunning.asStateFlow()
    }
}
