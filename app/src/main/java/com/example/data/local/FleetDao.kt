package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY CASE WHEN status = 'ON_TRIP' THEN 0 WHEN status = 'IDLE' THEN 1 ELSE 2 END, name ASC")
    fun observeAll(): Flow<List<FleetVehicleEntity>>

    @Query("SELECT * FROM vehicles ORDER BY id ASC")
    suspend fun getAllNow(): List<FleetVehicleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FleetVehicleEntity?

    @Query("SELECT * FROM vehicles WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): FleetVehicleEntity?

    @Query("SELECT * FROM vehicles WHERE is_synced = 0")
    suspend fun getUnsynced(): List<FleetVehicleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(vehicle: FleetVehicleEntity): Long

    @Update
    suspend fun update(vehicle: FleetVehicleEntity)

    @Query("UPDATE vehicles SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface FleetTripDao {
    @Query("SELECT * FROM fleet_trips ORDER BY start_millis DESC")
    fun observeAll(): Flow<List<FleetTripEntity>>

    @Query("SELECT * FROM fleet_trips WHERE status = 'ACTIVE' ORDER BY start_millis DESC LIMIT 1")
    suspend fun getActiveTrip(): FleetTripEntity?

    @Query("SELECT * FROM fleet_trips WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FleetTripEntity?

    @Query("SELECT * FROM fleet_trips WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): FleetTripEntity?

    @Query("SELECT * FROM fleet_trips WHERE day_key = :dayKey ORDER BY start_millis DESC")
    suspend fun getByDay(dayKey: String): List<FleetTripEntity>

    @Query("SELECT * FROM fleet_trips ORDER BY id ASC")
    suspend fun getAllNow(): List<FleetTripEntity>

    @Query("SELECT * FROM fleet_trips WHERE is_synced = 0")
    suspend fun getUnsynced(): List<FleetTripEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trip: FleetTripEntity): Long

    @Update
    suspend fun update(trip: FleetTripEntity)

    @Query("UPDATE fleet_trips SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}

@Dao
interface GpsRoutePointDao {
    @Query("SELECT * FROM gps_route_points ORDER BY recorded_at_millis ASC")
    fun observeAll(): Flow<List<GpsRoutePointEntity>>

    @Query("SELECT * FROM gps_route_points WHERE trip_id = :tripId ORDER BY recorded_at_millis ASC")
    fun observeForTrip(tripId: Long): Flow<List<GpsRoutePointEntity>>

    @Query("SELECT * FROM gps_route_points WHERE trip_id = :tripId ORDER BY recorded_at_millis DESC LIMIT 1")
    suspend fun getLastPointForTrip(tripId: Long): GpsRoutePointEntity?

    @Query("SELECT * FROM gps_route_points WHERE trip_id = :tripId ORDER BY recorded_at_millis ASC")
    suspend fun getForTripNow(tripId: Long): List<GpsRoutePointEntity>

    @Query("SELECT * FROM gps_route_points WHERE day_key = :dayKey ORDER BY recorded_at_millis ASC")
    suspend fun getByDay(dayKey: String): List<GpsRoutePointEntity>

    @Query("SELECT * FROM gps_route_points WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): GpsRoutePointEntity?

    @Query("SELECT * FROM gps_route_points WHERE is_synced = 0 ORDER BY recorded_at_millis ASC")
    suspend fun getUnsynced(): List<GpsRoutePointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(point: GpsRoutePointEntity): Long

    @Query("UPDATE gps_route_points SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)

    @Transaction
    suspend fun insertRoutePointAndUpdateTrip(
        point: GpsRoutePointEntity,
        speedKmh: Double,
        tripDao: FleetTripDao,
        vehicleDao: VehicleDao
    ): Long {
        if (point.remoteId.isNotBlank()) {
            findByRemoteId(point.remoteId)?.let { return it.id }
        }
        val trip = tripDao.getById(point.tripId) ?: return insert(point)
        val prev = getLastPointForTrip(point.tripId)
        val segmentKm = if (prev != null) {
            TimeUtils.distanceKm(prev.lat, prev.lng, point.lat, point.lng).coerceAtLeast(0.0)
        } else {
            0.0
        }
        val finalPoint = point.copy(
            segmentDistanceKm = segmentKm,
            tripRemoteId = point.tripRemoteId.ifBlank { trip.remoteId }
        )
        val insertedId = insert(finalPoint)
        val updatedTrip = trip.copy(
            totalDistanceKm = trip.totalDistanceKm + segmentKm,
            routePointCount = trip.routePointCount + 1,
            startLat = if (trip.routePointCount == 0 && trip.startLat == 0.0) finalPoint.lat else trip.startLat,
            startLng = if (trip.routePointCount == 0 && trip.startLng == 0.0) finalPoint.lng else trip.startLng,
            lastLat = finalPoint.lat,
            lastLng = finalPoint.lng,
            updatedAt = finalPoint.recordedAtMillis,
            isSynced = false
        )
        tripDao.update(updatedTrip)
        if (trip.vehicleId > 0L) {
            vehicleDao.getById(trip.vehicleId)?.let { vehicle ->
                vehicleDao.update(
                    vehicle.copy(
                        driverUid = trip.userId.ifBlank { vehicle.driverUid },
                        driverName = trip.userName.ifBlank { vehicle.driverName },
                        status = if (trip.status == FleetTripStatus.ACTIVE) FleetVehicleStatus.ON_TRIP else FleetVehicleStatus.IDLE,
                        lastLat = finalPoint.lat,
                        lastLng = finalPoint.lng,
                        speedKmh = speedKmh.coerceAtLeast(0.0),
                        lastUpdatedMillis = finalPoint.recordedAtMillis,
                        updatedAt = finalPoint.recordedAtMillis,
                        isSynced = false
                    )
                )
            }
        }
        return insertedId
    }
}

@Dao
interface CustomerVisitDao {
    @Query("SELECT * FROM customer_visits ORDER BY arrival_millis DESC")
    fun observeAll(): Flow<List<CustomerVisitEntity>>

    @Query("SELECT * FROM customer_visits WHERE departure_millis IS NULL ORDER BY arrival_millis DESC LIMIT 1")
    suspend fun getActiveVisit(): CustomerVisitEntity?

    @Query("SELECT * FROM customer_visits WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomerVisitEntity?

    @Query("SELECT * FROM customer_visits WHERE remote_id = :remoteId LIMIT 1")
    suspend fun findByRemoteId(remoteId: String): CustomerVisitEntity?

    @Query("SELECT * FROM customer_visits WHERE day_key = :dayKey ORDER BY arrival_millis DESC")
    suspend fun getByDay(dayKey: String): List<CustomerVisitEntity>

    @Query("SELECT * FROM customer_visits WHERE is_synced = 0")
    suspend fun getUnsynced(): List<CustomerVisitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(visit: CustomerVisitEntity): Long

    @Update
    suspend fun update(visit: CustomerVisitEntity)

    @Query("UPDATE customer_visits SET is_synced = 1, remote_id = :remoteId WHERE id = :id")
    suspend fun markSyncedWithRemoteId(id: Long, remoteId: String)
}
