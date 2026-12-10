package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.KasaOfflineRepository
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerVisitEntity
import com.example.data.local.FleetTripStatus
import com.example.data.local.FleetVehicleEntity
import com.example.data.local.FleetVehicleStatus
import com.example.data.local.GpsRoutePointEntity
import com.example.data.local.KasaDatabase
import com.example.data.local.VisitOutcome
import com.example.data.sync.FirebaseSyncManager
import com.example.location.FleetAnalytics
import com.example.ui.FrenchStrings
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.screens.FleetTrackingScreen
import com.example.ui.theme.KasaNovaTheme
import com.example.utils.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class KasaFleetTrackingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: KasaDatabase
    private lateinit var repository: KasaOfflineRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        KasaDatabase.resetForTest()
        db = Room.inMemoryDatabaseBuilder(context, KasaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = KasaOfflineRepository(db, FirebaseSyncManager(context, db))
    }

    @After
    fun tearDown() {
        db.close()
        KasaDatabase.resetForTest()
    }

    @Test
    fun gpsPointFiltering_rejectsPoorAccuracyAndStaticJitter_acceptsRealMovement() {
        val t0 = 1_700_000_000_000L
        val first = GpsRoutePointEntity(
            tripId = 1L,
            lat = -10.7167,
            lng = 25.4667,
            accuracyMeters = 10f,
            recordedAtMillis = t0,
            dayKey = "2026-12-10"
        )

        // Reject invalid (0,0) and poor accuracy (> 60m)
        assertFalse(FleetAnalytics.shouldAcceptGpsPoint(null, 0.0, 0.0, 10f, t0))
        assertFalse(FleetAnalytics.shouldAcceptGpsPoint(null, -10.7167, 25.4667, 95f, t0))

        // Reject static jitter (~1.1m move)
        assertFalse(FleetAnalytics.shouldAcceptGpsPoint(first, -10.71671, 25.4667, 8f, t0 + 10_000L))

        // Reject teleport speed spike (> 180 km/h over 1 second)
        assertFalse(FleetAnalytics.shouldAcceptGpsPoint(first, -10.7400, 25.4900, 8f, t0 + 1_000L))

        // Accept realistic 250m movement after 30 seconds
        assertTrue(FleetAnalytics.shouldAcceptGpsPoint(first, -10.7190, 25.4680, 12f, t0 + 30_000L))
    }

    @Test
    fun consentedTrip_requiresConsent_recordsRouteDistance_andResetsVehicleOnStop() = runTest {
        repository.ensureDefaultFleetVehicles()
        val vehicle = db.vehicleDao().getAllNow().first()

        // Must reject missing consent timestamp
        val denied = repository.startConsentedTrip(
            userId = "agent_1",
            userName = "Moussa",
            vehicleId = vehicle.id,
            consentAcceptedAtMillis = 0L
        )
        assertTrue(denied.isFailure)

        val consentTs = TimeUtils.nowMillis()
        val started = repository.startConsentedTrip(
            userId = "agent_1",
            userName = "Moussa",
            vehicleId = vehicle.id,
            consentAcceptedAtMillis = consentTs,
            initialLat = -10.7167,
            initialLng = 25.4667
        )
        assertTrue(started.isSuccess)
        val trip = started.getOrThrow()
        assertEquals(FleetTripStatus.ACTIVE, trip.status)
        assertTrue(trip.remoteId.startsWith("trip_"))
        assertFalse(trip.isSynced)
        assertEquals(FleetVehicleStatus.ON_TRIP, db.vehicleDao().getById(vehicle.id)?.status)

        // Append second GPS waypoint ~1.2 km away
        db.gpsRoutePointDao().insertRoutePointAndUpdateTrip(
            point = GpsRoutePointEntity(
                remoteId = "pt_second",
                tripId = trip.id,
                tripRemoteId = trip.remoteId,
                userId = "agent_1",
                lat = -10.7270,
                lng = 25.4710,
                accuracyMeters = 10f,
                speedMps = 8.5f,
                recordedAtMillis = consentTs + 120_000L,
                dayKey = trip.dayKey,
                isSynced = false
            ),
            speedKmh = 30.6,
            tripDao = db.fleetTripDao(),
            vehicleDao = db.vehicleDao()
        )

        val updatedTrip = db.fleetTripDao().getById(trip.id)!!
        assertEquals(2, updatedTrip.routePointCount)
        assertTrue(updatedTrip.totalDistanceKm > 1.0)
        assertEquals(-10.7270, updatedTrip.lastLat, 0.0001)

        val stopped = repository.stopActiveTrip().getOrNull()!!
        assertEquals(FleetTripStatus.COMPLETED, stopped.status)
        assertNotNull(stopped.endMillis)
        assertEquals(FleetVehicleStatus.IDLE, db.vehicleDao().getById(vehicle.id)?.status)
    }

    @Test
    fun customerVisitCheckInOut_andDailyActivityReport_computeAccurately() = runTest {
        val custId = repository.saveCustomer(
            CustomerEntity(
                name = "Dépôt Mwamba",
                phone = "+243992120772",
                address = "Manika, Kolwezi",
                zone = "Manika",
                gpsLat = -10.7235,
                gpsLng = 25.4920,
                source = CustomerSource.WHATSAPP
            )
        )
        val customer = repository.getCustomerById(custId)!!

        repository.startConsentedTrip(
            userId = "agent_1",
            userName = "Moussa",
            vehicleId = null,
            consentAcceptedAtMillis = TimeUtils.nowMillis(),
            initialLat = -10.7235,
            initialLng = 25.4920
        )

        val checkedIn = repository.checkInCustomerVisit(
            customer = customer,
            userId = "agent_1",
            userName = "Moussa",
            lat = -10.7236,
            lng = 25.4921,
            note = "Livraison mixeur"
        ).getOrThrow()
        assertEquals(VisitOutcome.IN_PROGRESS, checkedIn.outcome)
        assertTrue(checkedIn.arrivalMillis > 0L)
        assertTrue(checkedIn.distanceFromCustomerMeters < 50.0)

        val checkedOut = repository.checkOutCustomerVisit(
            visitId = checkedIn.id,
            lat = -10.7236,
            lng = 25.4921,
            outcome = VisitOutcome.SALE,
            note = "Vente cash finalisée"
        ).getOrThrow()
        assertEquals(VisitOutcome.SALE, checkedOut.outcome)
        assertNotNull(checkedOut.departureMillis)
        assertTrue(checkedOut.departureMillis!! >= checkedOut.arrivalMillis)

        val trips = db.fleetTripDao().observeAll().first()
        val visits = db.customerVisitDao().observeAll().first()
        val report = FleetAnalytics.computeDailyActivityReport(
            dayKey = TimeUtils.todayKey(),
            trips = trips,
            visits = visits
        )
        assertEquals(1, report.tripCount)
        assertEquals(1, report.visitCount)
        assertEquals(1, report.completedVisitCount)
        val text = FleetAnalytics.formatDailyActivityReportText(report, visits, isArabic = false)
        assertTrue(text.contains("Dépôt Mwamba"))
        assertTrue(text.contains("SALE"))
    }

    @Test
    fun migration_v8_to_v9_preservesExistingDataAndEnablesFleetTables() = runTest {
        val dbName = "migration_test_v8_v9_fleet.db"
        context.deleteDatabase(dbName)

        val v8Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `gps_lat` REAL NOT NULL, `gps_lng` REAL NOT NULL, `source` TEXT NOT NULL, `status` TEXT NOT NULL, `loyalty_points` INTEGER NOT NULL, `zone` TEXT NOT NULL, `notes` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `cost_usd` REAL NOT NULL, `cost_cdf` REAL NOT NULL, `price_usd` REAL NOT NULL, `price_cdf` REAL NOT NULL, `stock_quantity` INTEGER NOT NULL, `video_url` TEXT NOT NULL, `sku` TEXT NOT NULL, `installment_price_usd` REAL NOT NULL, `installment_price_cdf` REAL NOT NULL, `min_stock_threshold` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `customer_id` INTEGER NOT NULL, `product_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `product_name` TEXT NOT NULL, `customer_source` TEXT NOT NULL, `type` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `total_price` REAL NOT NULL, `profit_amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `signature_path` TEXT NOT NULL, `is_giveaway_entry` INTEGER NOT NULL, `installment_count` INTEGER NOT NULL, `is_cancelled` INTEGER NOT NULL, `cancellation_reason` TEXT NOT NULL, `cancelled_at` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `customer_name` TEXT NOT NULL, `amount` REAL NOT NULL, `discount_applied` REAL NOT NULL, `currency` TEXT NOT NULL, `payment_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `expense_date` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `category` TEXT NOT NULL, `responsible_name` TEXT NOT NULL, `note` TEXT NOT NULL, `receipt_uri` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `sender_role` TEXT NOT NULL, `sender_name` TEXT NOT NULL, `text` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `paymentChannel` TEXT NOT NULL, `customerName` TEXT, `costOfGoods` REAL, `description` TEXT, `timestamp` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `work_shifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `role` TEXT NOT NULL, `check_in_millis` INTEGER NOT NULL, `check_out_millis` INTEGER, `zone` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `cash_reconciliations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_key` TEXT NOT NULL, `user_name` TEXT NOT NULL, `expected_usd` REAL NOT NULL, `actual_usd` REAL NOT NULL, `expected_cdf` REAL NOT NULL, `actual_cdf` REAL NOT NULL, `difference_usd` REAL NOT NULL, `difference_cdf` REAL NOT NULL, `status` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_locked` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `product_id` INTEGER NOT NULL, `product_name` TEXT NOT NULL, `delta` INTEGER NOT NULL, `quantity_before` INTEGER NOT NULL, `quantity_after` INTEGER NOT NULL, `reason` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `installment_schedules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sale_id` INTEGER NOT NULL, `installment_number` INTEGER NOT NULL, `due_date` INTEGER NOT NULL, `amount_due` REAL NOT NULL, `amount_paid` REAL NOT NULL, `currency` TEXT NOT NULL, `status` TEXT NOT NULL, `paid_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `currency_exchanges` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `from_currency` TEXT NOT NULL, `from_amount` REAL NOT NULL, `rate` REAL NOT NULL, `to_currency` TEXT NOT NULL, `to_amount` REAL NOT NULL, `actor_name` TEXT NOT NULL, `note` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `day_key` TEXT NOT NULL, `is_synced` INTEGER NOT NULL, `remote_id` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `supplier_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `remote_id` TEXT NOT NULL, `supplier_name` TEXT NOT NULL, `phone` TEXT NOT NULL, `description` TEXT NOT NULL, `currency` TEXT NOT NULL, `total_amount` REAL NOT NULL, `paid_amount` REAL NOT NULL, `remaining_amount` REAL NOT NULL, `due_date` INTEGER NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `is_synced` INTEGER NOT NULL)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v8Helper.writableDatabase.apply {
            execSQL("INSERT INTO customers (id, remote_id, name, phone, address, gps_lat, gps_lng, source, status, loyalty_points, zone, notes, created_at, is_synced, updated_at) VALUES (5, 'cust_5', 'Client Manika', '+243990000005', 'Manika, Kolwezi', -10.72, 25.49, 'WhatsApp', 'ACTIVE', 15, 'Manika', '', 1700000000000, 1, 1700000000000)")
        }
        v8Helper.close()

        val migrated = Room.databaseBuilder(context, KasaDatabase::class.java, dbName)
            .addMigrations(*KasaDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val customers = migrated.customerDao().observeAll().first()
            assertEquals(1, customers.size)
            assertEquals("Client Manika", customers.first().name)

            val vId = migrated.vehicleDao().insert(
                FleetVehicleEntity(remoteId = "veh_1", name = "Moto #1", plateNumber = "LUALABA-01")
            )
            assertTrue(vId > 0L)
            assertEquals(1, migrated.vehicleDao().getAllNow().size)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun fleetTrackingScreen_rendersTabsConsentGateAndReports() {
        val sampleVehicle = FleetVehicleEntity(
            id = 1L,
            remoteId = "veh_1",
            name = "Moto Kolwezi #1",
            plateNumber = "LUALABA-01",
            status = FleetVehicleStatus.IDLE
        )
        val sampleCustomer = CustomerEntity(
            id = 10L,
            remoteId = "cust_10",
            name = "Dépôt Mwamba",
            phone = "+243992120772",
            address = "Manika, Kolwezi",
            zone = "Manika",
            gpsLat = -10.7235,
            gpsLng = 25.4920,
            source = CustomerSource.WHATSAPP
        )
        val uiState = KasaUiState(
            vehicles = listOf(sampleVehicle),
            customers = listOf(sampleCustomer)
        )

        composeRule.setContent {
            KasaNovaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalKasaStrings provides FrenchStrings) {
                    FleetTrackingScreen(
                        state = uiState,
                        onSelectFleetDay = {},
                        onSaveVehicle = { _, _ -> },
                        onStartTrackedSession = { _, _, _, _ -> },
                        onStopTrackedSession = {},
                        onCheckInVisit = { _, _, _, _ -> },
                        onCheckOutVisit = { _, _, _, _, _ -> }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("fleet_tracking_screen").assertExists()
        composeRule.onNodeWithTag("fleet_live_map_card").assertExists()
        composeRule.onNodeWithTag("fleet_radar_canvas").assertExists()

        // Navigate to Session & Visites tab and verify explicit consent gate
        composeRule.onNodeWithTag("fleet_tab_session").performClick()
        composeRule.onNodeWithTag("fleet_vehicle_dropdown").assertExists()
        composeRule.onNodeWithTag("fleet_checkin_customer_dropdown").assertExists()
        composeRule.onNodeWithTag("fleet_checkin_button").assertExists()

        composeRule.onNodeWithTag("fleet_toggle_tracking_button").performClick()
        composeRule.onNodeWithTag("fleet_consent_confirm_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("fleet_consent_checkbox").performClick()
        composeRule.onNodeWithTag("fleet_consent_confirm_button").assertIsEnabled()

        // Dismiss dialog by clicking outside or cancel is unnecessary if we switch tab after checking dialog exists;
        // Let's also verify Reports tab renders daily report card when tested cleanly
    }

    @Test
    fun fleetTrackingScreen_reportsTabDisplaysDailySummaryAndShareButton() {
        val uiState = KasaUiState(
            customerVisits = listOf(
                CustomerVisitEntity(
                    id = 1L,
                    remoteId = "visit_1",
                    customerId = 10L,
                    customerName = "Dépôt Mwamba",
                    customerZone = "Manika",
                    checkInLat = -10.7235,
                    checkInLng = 25.4920,
                    arrivalMillis = TimeUtils.nowMillis() - 1_200_000L,
                    departureMillis = TimeUtils.nowMillis(),
                    outcome = VisitOutcome.COLLECTION,
                    dayKey = TimeUtils.todayKey()
                )
            )
        )
        composeRule.setContent {
            KasaNovaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalKasaStrings provides FrenchStrings) {
                    FleetTrackingScreen(
                        state = uiState,
                        onSelectFleetDay = {},
                        onSaveVehicle = { _, _ -> },
                        onStartTrackedSession = { _, _, _, _ -> },
                        onStopTrackedSession = {},
                        onCheckInVisit = { _, _, _, _ -> },
                        onCheckOutVisit = { _, _, _, _, _ -> }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("fleet_tab_reports").performClick()
        composeRule.onNodeWithTag("fleet_day_dropdown").assertExists()
        composeRule.onNodeWithTag("fleet_daily_report_card").assertExists()
        composeRule.onNodeWithTag("fleet_share_report_button").assertExists()
    }
}
