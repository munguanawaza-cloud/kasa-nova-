package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

object FleetVehicleStatus {
    const val IDLE = "IDLE"
    const val ON_TRIP = "ON_TRIP"
    const val OFFLINE = "OFFLINE"

    val ALL = listOf(IDLE, ON_TRIP, OFFLINE)
}

object FleetTripStatus {
    const val ACTIVE = "ACTIVE"
    const val COMPLETED = "COMPLETED"
}

object VisitOutcome {
    const val IN_PROGRESS = "IN_PROGRESS"
    const val SALE = "SALE"
    const val COLLECTION = "COLLECTION"
    const val FOLLOW_UP = "FOLLOW_UP"
    const val NO_ANSWER = "NO_ANSWER"

    val COMPLETED_OPTIONS = listOf(SALE, COLLECTION, FOLLOW_UP, NO_ANSWER)
}

@Entity(tableName = "vehicles")
data class FleetVehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    val name: String,
    @ColumnInfo(name = "plate_number") val plateNumber: String = "",
    @ColumnInfo(name = "driver_uid") val driverUid: String = "",
    @ColumnInfo(name = "driver_name") val driverName: String = "",
    val status: String = FleetVehicleStatus.IDLE,
    @ColumnInfo(name = "last_lat") val lastLat: Double = -10.7167,
    @ColumnInfo(name = "last_lng") val lastLng: Double = 25.4667,
    @ColumnInfo(name = "speed_kmh") val speedKmh: Double = 0.0,
    @ColumnInfo(name = "last_updated_millis") val lastUpdatedMillis: Long = 0L,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "fleet_trips")
data class FleetTripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "user_id") val userId: String = "",
    @ColumnInfo(name = "user_name") val userName: String = "",
    @ColumnInfo(name = "vehicle_id") val vehicleId: Long = 0L,
    @ColumnInfo(name = "vehicle_name") val vehicleName: String = "",
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "start_millis") val startMillis: Long,
    @ColumnInfo(name = "end_millis") val endMillis: Long? = null,
    val status: String = FleetTripStatus.ACTIVE,
    @ColumnInfo(name = "total_distance_km") val totalDistanceKm: Double = 0.0,
    @ColumnInfo(name = "route_point_count") val routePointCount: Int = 0,
    @ColumnInfo(name = "visit_count") val visitCount: Int = 0,
    @ColumnInfo(name = "consent_accepted_at_millis") val consentAcceptedAtMillis: Long = 0L,
    @ColumnInfo(name = "start_lat") val startLat: Double = 0.0,
    @ColumnInfo(name = "start_lng") val startLng: Double = 0.0,
    @ColumnInfo(name = "last_lat") val lastLat: Double = 0.0,
    @ColumnInfo(name = "last_lng") val lastLng: Double = 0.0,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "gps_route_points")
data class GpsRoutePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "trip_id") val tripId: Long,
    @ColumnInfo(name = "trip_remote_id") val tripRemoteId: String = "",
    @ColumnInfo(name = "user_id") val userId: String = "",
    val lat: Double,
    val lng: Double,
    @ColumnInfo(name = "accuracy_meters") val accuracyMeters: Float = 0f,
    @ColumnInfo(name = "speed_mps") val speedMps: Float = 0f,
    val bearing: Float = 0f,
    @ColumnInfo(name = "segment_distance_km") val segmentDistanceKm: Double = 0.0,
    @ColumnInfo(name = "recorded_at_millis") val recordedAtMillis: Long,
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false
)

@Entity(tableName = "customer_visits")
data class CustomerVisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "remote_id") val remoteId: String = "",
    @ColumnInfo(name = "trip_id") val tripId: Long = 0L,
    @ColumnInfo(name = "user_id") val userId: String = "",
    @ColumnInfo(name = "user_name") val userName: String = "",
    @ColumnInfo(name = "customer_id") val customerId: Long,
    @ColumnInfo(name = "customer_remote_id") val customerRemoteId: String = "",
    @ColumnInfo(name = "customer_name") val customerName: String,
    @ColumnInfo(name = "customer_zone") val customerZone: String = "",
    @ColumnInfo(name = "check_in_lat") val checkInLat: Double,
    @ColumnInfo(name = "check_in_lng") val checkInLng: Double,
    @ColumnInfo(name = "check_out_lat") val checkOutLat: Double? = null,
    @ColumnInfo(name = "check_out_lng") val checkOutLng: Double? = null,
    @ColumnInfo(name = "arrival_millis") val arrivalMillis: Long,
    @ColumnInfo(name = "departure_millis") val departureMillis: Long? = null,
    @ColumnInfo(name = "distance_from_customer_meters") val distanceFromCustomerMeters: Double = 0.0,
    val outcome: String = VisitOutcome.IN_PROGRESS,
    val note: String = "",
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "is_synced") val isSynced: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)
