package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.FleetTripStatus
import com.example.data.local.FleetVehicleStatus
import com.example.data.local.VisitOutcome
import com.example.location.FleetAnalytics
import com.example.location.FleetTrackingController
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.TimeUtils
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FleetTrackingScreen(
    state: KasaUiState,
    onSelectFleetDay: (String) -> Unit,
    onSaveVehicle: (name: String, plateNumber: String) -> Unit,
    onStartTrackedSession: (vehicleId: Long?, consentMillis: Long, lat: Double?, lng: Double?) -> Unit,
    onStopTrackedSession: () -> Unit,
    onCheckInVisit: (customer: CustomerEntity, lat: Double, lng: Double, note: String) -> Unit,
    onCheckOutVisit: (visitId: Long, lat: Double, lng: Double, outcome: String, note: String) -> Unit,
    onNavigateNewSale: () -> Unit = {},
    onNavigateCollections: () -> Unit = {}
) {
    val strings = LocalKasaStrings.current
    val context = LocalContext.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedTripIdForMap by remember { mutableStateOf<Long?>(null) }
    var selectedVehicleId by remember { mutableStateOf<Long?>(state.vehicles.firstOrNull()?.id) }
    var vehicleMenuExpanded by remember { mutableStateOf(false) }

    var showConsentDialog by remember { mutableStateOf(false) }
    var pendingConsentMillis by remember { mutableStateOf<Long?>(null) }
    var showAddVehicleDialog by remember { mutableStateOf(false) }

    var selectedCustomerId by remember { mutableStateOf<Long?>(state.customers.firstOrNull()?.id) }
    var customerMenuExpanded by remember { mutableStateOf(false) }
    var checkInNote by remember { mutableStateOf("") }

    var checkoutOutcome by remember { mutableStateOf(VisitOutcome.FOLLOW_UP) }
    var outcomeMenuExpanded by remember { mutableStateOf(false) }
    var checkoutNote by remember { mutableStateOf("") }

    var dayMenuExpanded by remember { mutableStateOf(false) }

    val activeTrip = remember(state.fleetTrips) {
        state.fleetTrips.firstOrNull { it.status == FleetTripStatus.ACTIVE }
    }
    val openVisit = remember(state.customerVisits) {
        state.customerVisits.firstOrNull { it.departureMillis == null }
    }
    val selectedVehicle = remember(state.vehicles, selectedVehicleId) {
        state.vehicles.find { it.id == selectedVehicleId } ?: state.vehicles.firstOrNull()
    }
    val selectedCustomer = remember(state.customers, selectedCustomerId) {
        state.customers.find { it.id == selectedCustomerId } ?: state.customers.firstOrNull()
    }

    val startTrackingWithLocation: (Long) -> Unit = { consentMillis ->
        scope.launch {
            val loc = FleetTrackingController.captureCurrentLocation(context)
            onStartTrackedSession(
                selectedVehicle?.id,
                consentMillis,
                loc?.latitude,
                loc?.longitude
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fineOrCoarse = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val consentTs = pendingConsentMillis
        pendingConsentMillis = null
        if (fineOrCoarse && consentTs != null && consentTs > 0L) {
            startTrackingWithLocation(consentTs)
        } else if (!fineOrCoarse) {
            Toast.makeText(
                context,
                if (isArabic) "يلزم إذن الموقع GPS لتسجيل المسار" else "Autorisation GPS requise pour enregistrer le trajet",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val dayOptions = remember(state.fleetTrips, state.customerVisits, state.selectedFleetDayKey) {
        (listOf(TimeUtils.todayKey(), state.selectedFleetDayKey) +
            state.fleetTrips.map { it.dayKey } +
            state.customerVisits.map { it.dayKey })
            .filter { it.isNotBlank() }
            .distinct()
            .sortedDescending()
    }
    val dailyReport = remember(state.selectedFleetDayKey, state.fleetTrips, state.customerVisits, state.sales, state.payments) {
        FleetAnalytics.computeDailyActivityReport(
            dayKey = state.selectedFleetDayKey,
            trips = state.fleetTrips,
            visits = state.customerVisits,
            sales = state.sales,
            payments = state.payments
        )
    }

    val mapTripId = selectedTripIdForMap ?: activeTrip?.id ?: state.fleetTrips.firstOrNull()?.id
    val mapRoutePoints = remember(state.gpsRoutePoints, mapTripId) {
        if (mapTripId == null) emptyList() else state.gpsRoutePoints.filter { it.tripId == mapTripId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("fleet_tracking_screen")
    ) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = {
                    Text(
                        text = if (isArabic) "الخريطة والأسطول" else "Carte & Flotte",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("fleet_tab_map")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = {
                    Text(
                        text = if (isArabic) "التتبع والزيارات" else "Session & Visites",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("fleet_tab_session")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = {
                    Text(
                        text = if (isArabic) "السجل والتقارير" else "Trajets & Rapports",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.testTag("fleet_tab_reports")
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                0 -> {
                    item {
                        val todayReport = FleetAnalytics.computeDailyActivityReport(
                            dayKey = TimeUtils.todayKey(),
                            trips = state.fleetTrips,
                            visits = state.customerVisits,
                            sales = state.sales,
                            payments = state.payments
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FleetKpiCard(
                                label = if (isArabic) "مركبات نشطة" else "Véhicules actifs",
                                value = "${state.vehicles.count { it.status == FleetVehicleStatus.ON_TRIP }}/${state.vehicles.size}",
                                accent = UsdEmerald,
                                modifier = Modifier.weight(1f)
                            )
                            FleetKpiCard(
                                label = if (isArabic) "رحلات نشطة" else "Trajets actifs",
                                value = "${state.fleetTrips.count { it.status == FleetTripStatus.ACTIVE }}",
                                accent = SovereignGold,
                                modifier = Modifier.weight(1f)
                            )
                            FleetKpiCard(
                                label = if (isArabic) "مسافة اليوم" else "Km aujourd'hui",
                                value = String.format(Locale.US, "%.1f", todayReport.totalDistanceKm),
                                accent = CdfCobalt,
                                modifier = Modifier.weight(1f)
                            )
                            FleetKpiCard(
                                label = if (isArabic) "زيارات اليوم" else "Visites",
                                value = "${todayReport.visitCount}",
                                accent = PromiseAmber,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        FleetLiveMapView(
                            vehicles = state.vehicles,
                            routePoints = mapRoutePoints,
                            customers = state.customers,
                            isArabic = isArabic
                        )
                    }

                    val activeTripsList = state.fleetTrips.filter { it.status == FleetTripStatus.ACTIVE }
                    if (activeTripsList.isNotEmpty()) {
                        item {
                            Text(
                                text = if (isArabic) "الجلسات والرحلات النشطة الآن" else "Sessions & Trajets Actifs",
                                style = MaterialTheme.typography.titleSmall,
                                color = UsdEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        items(activeTripsList, key = { "active_${it.id}_${it.remoteId}" }) { trip ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, UsdEmerald.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTripIdForMap = trip.id }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${trip.userName} · ${trip.vehicleName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${String.format(Locale.US, "%.2f", trip.totalDistanceKm)} km · ${trip.routePointCount} pts · ${trip.visitCount} visites",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SovereignGold
                                        )
                                        Text(
                                            text = TimeUtils.formatDateTime(trip.startMillis),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        color = UsdEmerald.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = FleetTripStatus.ACTIVE,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = UsdEmerald,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isArabic) "حالة المركبات والمندوبين" else "Statut des Véhicules & Agents",
                                style = MaterialTheme.typography.titleSmall,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                            if (!state.isOwnerActionRestricted) {
                                OutlinedButton(
                                    onClick = { showAddVehicleDialog = true },
                                    modifier = Modifier.testTag("fleet_add_vehicle_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (isArabic) "مركبة" else "Véhicule")
                                }
                            }
                        }
                    }

                    items(state.vehicles, key = { "veh_${it.id}_${it.remoteId}" }) { vehicle ->
                        val statusColor = when (vehicle.status) {
                            FleetVehicleStatus.ON_TRIP -> UsdEmerald
                            FleetVehicleStatus.IDLE -> PromiseAmber
                            else -> OverdueCrimson
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fleet_vehicle_card_${vehicle.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsCar,
                                    contentDescription = vehicle.name,
                                    tint = statusColor,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(vehicle.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = buildString {
                                            if (vehicle.plateNumber.isNotBlank()) append("${vehicle.plateNumber} · ")
                                            if (vehicle.driverName.isNotBlank()) append(vehicle.driverName)
                                            else append(if (isArabic) "بدون سائق حالي" else "Aucun agent assigné")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.4f, %.4f · %.0f km/h", vehicle.lastLat, vehicle.lastLng, vehicle.speedKmh),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SovereignGold
                                    )
                                }
                                Surface(color = statusColor.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        text = vehicle.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(
                                1.dp,
                                if (activeTrip != null) UsdEmerald.copy(alpha = 0.6f) else SovereignGold.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fleet_session_control_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isArabic) "تتبع جلسة العمل بـ GPS" else "Session de Travail & Suivi GPS",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Surface(
                                        color = if (activeTrip != null) UsdEmerald.copy(alpha = 0.18f) else PromiseAmber.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = if (activeTrip != null) {
                                                if (isArabic) "التتبع نشط" else "SUIVI ACTIF"
                                            } else {
                                                if (isArabic) "متوقف" else "INACTIF"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (activeTrip != null) UsdEmerald else PromiseAmber,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (activeTrip == null) {
                                    ExposedDropdownMenuBox(
                                        expanded = vehicleMenuExpanded,
                                        onExpandedChange = { vehicleMenuExpanded = !vehicleMenuExpanded },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = selectedVehicle?.let { "${it.name} (${it.plateNumber})" }
                                                ?: if (isArabic) "ميداني / بدون مركبة" else "À pied / Terrain",
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text(if (isArabic) "اختر المركبة" else "Véhicule assigné") },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vehicleMenuExpanded) },
                                            modifier = Modifier
                                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                                .fillMaxWidth()
                                                .testTag("fleet_vehicle_dropdown")
                                        )
                                        ExposedDropdownMenu(
                                            expanded = vehicleMenuExpanded,
                                            onDismissRequest = { vehicleMenuExpanded = false }
                                        ) {
                                            state.vehicles.forEach { vehicle ->
                                                DropdownMenuItem(
                                                    text = { Text("${vehicle.name} (${vehicle.plateNumber})") },
                                                    onClick = {
                                                        selectedVehicleId = vehicle.id
                                                        vehicleMenuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    Text(
                                        text = strings.fleetConsentDisclosure,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.NotificationsActive,
                                            contentDescription = null,
                                            tint = UsdEmerald,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "${activeTrip.vehicleName} · ${String.format(Locale.US, "%.2f km", activeTrip.totalDistanceKm)}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = if (isArabic) {
                                                    "بدأ: ${TimeUtils.formatDateTime(activeTrip.startMillis)} · نقاط المسار: ${activeTrip.routePointCount}"
                                                } else {
                                                    "Début : ${TimeUtils.formatDateTime(activeTrip.startMillis)} · Points : ${activeTrip.routePointCount}"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        if (activeTrip != null) {
                                            onStopTrackedSession()
                                        } else {
                                            showConsentDialog = true
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (activeTrip != null) OverdueCrimson else UsdEmerald
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("fleet_toggle_tracking_button")
                                ) {
                                    Icon(
                                        imageVector = if (activeTrip != null) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (activeTrip != null) {
                                            if (isArabic) "إنهاء الجلسة وإيقاف التتبع" else "Terminer Session & Arrêter GPS"
                                        } else {
                                            if (isArabic) "بدء جلسة العمل والتتبع المصرّح به" else "Démarrer Session & Suivi GPS Autorisé"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, CdfCobalt.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fleet_visit_checkin_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.Storefront, contentDescription = null, tint = CdfCobalt, modifier = Modifier.size(20.dp))
                                    Text(
                                        text = if (isArabic) "تسجيل حضور ومغادرة العميل" else "Visite Client (Check-In / Check-Out)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (openVisit != null) {
                                    val openVisitLink = remember(openVisit, state.sales, state.payments) {
                                        FleetAnalytics.linkVisitFinancials(openVisit, state.sales, state.payments)
                                    }
                                    val openDebtUsd = remember(openVisit, state.activeInstallments) {
                                        state.activeInstallments
                                            .filter { !it.isCancelled && it.currency == CurrencyCode.USD && (it.customerId == openVisit.customerId || it.customerName.equals(openVisit.customerName, ignoreCase = true)) }
                                            .sumOf { it.remainingAmount }
                                    }
                                    val openDebtCdf = remember(openVisit, state.activeInstallments) {
                                        state.activeInstallments
                                            .filter { !it.isCancelled && it.currency == CurrencyCode.CDF && (it.customerId == openVisit.customerId || it.customerName.equals(openVisit.customerName, ignoreCase = true)) }
                                            .sumOf { it.remainingAmount }
                                    }
                                    Surface(
                                        color = UsdEmerald.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = openVisit.customerName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = UsdEmerald
                                            )
                                            Text(
                                                text = if (isArabic) {
                                                    "وقت الوصول: ${TimeUtils.formatDateTime(openVisit.arrivalMillis)} · المسافة: ${openVisit.distanceFromCustomerMeters.toInt()} م"
                                                } else {
                                                    "Arrivée : ${TimeUtils.formatDateTime(openVisit.arrivalMillis)} · Distance : ${openVisit.distanceFromCustomerMeters.toInt()} m"
                                                },
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                            if (openDebtUsd > 0.0 || openDebtCdf > 0.0) {
                                                Text(
                                                    text = if (isArabic) {
                                                        "رصيد مستحق: ${String.format(Locale.US, "%.2f", openDebtUsd)} USD | ${openDebtCdf.toLong()} CDF"
                                                    } else {
                                                        "Solde dû : ${String.format(Locale.US, "%.2f", openDebtUsd)} USD | ${openDebtCdf.toLong()} CDF"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PromiseAmber,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            if (openVisitLink.hasAnyActivity) {
                                                Text(
                                                    text = if (isArabic) {
                                                        "اليوم: مبيعات ${String.format(Locale.US, "%.2f", openVisitLink.salesUsd)} USD / ${openVisitLink.salesCdf.toLong()} CDF · تحصيل ${String.format(Locale.US, "%.2f", openVisitLink.collectionsUsd)} USD / ${openVisitLink.collectionsCdf.toLong()} CDF"
                                                    } else {
                                                        "Aujourd'hui : Ventes ${String.format(Locale.US, "%.2f", openVisitLink.salesUsd)} USD / ${openVisitLink.salesCdf.toLong()} CDF · Recouvr. ${String.format(Locale.US, "%.2f", openVisitLink.collectionsUsd)} USD / ${openVisitLink.collectionsCdf.toLong()} CDF"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SovereignGold,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.testTag("fleet_open_visit_financials")
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 4.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = onNavigateNewSale,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("fleet_visit_quick_sale_button"),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        text = if (isArabic) "تسجيل بيع" else "Nouvelle Vente",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = onNavigateCollections,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("fleet_visit_quick_collection_button"),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        text = if (isArabic) "تحصيل قسط" else "Encaissement",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    ExposedDropdownMenuBox(
                                        expanded = outcomeMenuExpanded,
                                        onExpandedChange = { outcomeMenuExpanded = !outcomeMenuExpanded },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = checkoutOutcome,
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text(if (isArabic) "نتيجة الزيارة" else "Issue de la visite") },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = outcomeMenuExpanded) },
                                            modifier = Modifier
                                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                                .fillMaxWidth()
                                                .testTag("fleet_visit_outcome_dropdown")
                                        )
                                        ExposedDropdownMenu(
                                            expanded = outcomeMenuExpanded,
                                            onDismissRequest = { outcomeMenuExpanded = false }
                                        ) {
                                            VisitOutcome.COMPLETED_OPTIONS.forEach { opt ->
                                                DropdownMenuItem(
                                                    text = { Text(opt) },
                                                    onClick = {
                                                        checkoutOutcome = opt
                                                        outcomeMenuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = checkoutNote,
                                        onValueChange = { checkoutNote = it },
                                        label = { Text(if (isArabic) "تقرير / ملاحظة الزيارة" else "Compte-rendu visite") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("fleet_visit_note_input")
                                    )

                                    Button(
                                        onClick = {
                                            scope.launch {
                                                val loc = FleetTrackingController.captureCurrentLocation(context)
                                                val lat = loc?.latitude ?: openVisit.checkInLat
                                                val lng = loc?.longitude ?: openVisit.checkInLng
                                                onCheckOutVisit(openVisit.id, lat, lng, checkoutOutcome, checkoutNote)
                                                checkoutNote = ""
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("fleet_checkout_button")
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isArabic) "تسجيل المغادرة وإغلاق الزيارة" else "Check-Out (Départ)")
                                    }
                                } else {
                                    if (state.customers.isEmpty()) {
                                        Text(
                                            text = if (isArabic) "لا يوجد عملاء مسجلون بعد. أضف عميلاً من CRM أو حمّل بيانات كولويزي." else "Aucun client enregistré.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        ExposedDropdownMenuBox(
                                            expanded = customerMenuExpanded,
                                            onExpandedChange = { customerMenuExpanded = !customerMenuExpanded },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            OutlinedTextField(
                                                value = selectedCustomer?.let { "${it.name} (${it.zone.ifBlank { it.address }})" } ?: "",
                                                onValueChange = {},
                                                readOnly = true,
                                                label = { Text(strings.selectCustomer) },
                                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customerMenuExpanded) },
                                                modifier = Modifier
                                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                                    .fillMaxWidth()
                                                    .testTag("fleet_checkin_customer_dropdown")
                                            )
                                            ExposedDropdownMenu(
                                                expanded = customerMenuExpanded,
                                                onDismissRequest = { customerMenuExpanded = false }
                                            ) {
                                                state.customers.forEach { customer ->
                                                    DropdownMenuItem(
                                                        text = { Text("${customer.name} · ${customer.zone.ifBlank { customer.address }}") },
                                                        onClick = {
                                                            selectedCustomerId = customer.id
                                                            customerMenuExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        OutlinedTextField(
                                            value = checkInNote,
                                            onValueChange = { checkInNote = it },
                                            label = { Text(if (isArabic) "سبب الزيارة (اختياري)" else "Motif de la visite (optionnel)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("fleet_checkin_note_input")
                                        )

                                        Button(
                                            onClick = {
                                                val cust = selectedCustomer ?: return@Button
                                                scope.launch {
                                                    val loc = FleetTrackingController.captureCurrentLocation(context)
                                                    val lat = loc?.latitude
                                                        ?: cust.gpsLat.takeIf { FleetAnalytics.isValidCoordinate(it, cust.gpsLng) }
                                                        ?: TimeUtils.GOLF_ISTM_LAT
                                                    val lng = loc?.longitude
                                                        ?: cust.gpsLng.takeIf { FleetAnalytics.isValidCoordinate(cust.gpsLat, it) }
                                                        ?: TimeUtils.GOLF_ISTM_LNG
                                                    onCheckInVisit(cust, lat, lng, checkInNote)
                                                    checkInNote = ""
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = CdfCobalt),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("fleet_checkin_button")
                                        ) {
                                            Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isArabic) "تسجيل الوصول (Check-In)" else "Check-In Client (Arrivée)")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        ExposedDropdownMenuBox(
                            expanded = dayMenuExpanded,
                            onExpandedChange = { dayMenuExpanded = !dayMenuExpanded },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = state.selectedFleetDayKey,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(if (isArabic) "تاريخ التقرير" else "Date du rapport") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dayMenuExpanded) },
                                modifier = Modifier
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("fleet_day_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = dayMenuExpanded,
                                onDismissRequest = { dayMenuExpanded = false }
                            ) {
                                dayOptions.forEach { day ->
                                    DropdownMenuItem(
                                        text = { Text(day) },
                                        onClick = {
                                            onSelectFleetDay(day)
                                            dayMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fleet_daily_report_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isArabic) "تقرير النشاط اليومي (${dailyReport.dayKey})" else "Rapport d'Activité (${dailyReport.dayKey})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            val reportText = FleetAnalytics.formatDailyActivityReportText(
                                                report = dailyReport,
                                                visits = state.customerVisits,
                                                isArabic = isArabic,
                                                sales = state.sales,
                                                payments = state.payments
                                            )
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, reportText)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "KASA NOVA Fleet Report"))
                                        },
                                        modifier = Modifier.testTag("fleet_share_report_button")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (isArabic) "مشاركة" else "Partager")
                                    }
                                }
                                Text(
                                    text = if (isArabic) {
                                        "المسافة: ${String.format(Locale.US, "%.2f", dailyReport.totalDistanceKm)} كم · النشاط: ${dailyReport.totalActiveMinutes} د · الرحلات: ${dailyReport.tripCount} · الزيارات: ${dailyReport.visitCount}"
                                    } else {
                                        "Distance : ${String.format(Locale.US, "%.2f", dailyReport.totalDistanceKm)} km · Durée : ${dailyReport.totalActiveMinutes} min · Trajets : ${dailyReport.tripCount} · Visites : ${dailyReport.visitCount}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (dailyReport.linkedSalesUsd > 0.0 || dailyReport.linkedSalesCdf > 0.0 ||
                                    dailyReport.linkedCollectionsUsd > 0.0 || dailyReport.linkedCollectionsCdf > 0.0
                                ) {
                                    Text(
                                        text = if (isArabic) {
                                            "مبيعات الزيارات: ${String.format(Locale.US, "%.2f", dailyReport.linkedSalesUsd)} USD | ${dailyReport.linkedSalesCdf.toLong()} CDF · تحصيلات: ${String.format(Locale.US, "%.2f", dailyReport.linkedCollectionsUsd)} USD | ${dailyReport.linkedCollectionsCdf.toLong()} CDF"
                                        } else {
                                            "Ventes liées : ${String.format(Locale.US, "%.2f", dailyReport.linkedSalesUsd)} USD | ${dailyReport.linkedSalesCdf.toLong()} CDF · Encaiss. : ${String.format(Locale.US, "%.2f", dailyReport.linkedCollectionsUsd)} USD | ${dailyReport.linkedCollectionsCdf.toLong()} CDF"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = UsdEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("fleet_report_linked_financials")
                                    )
                                }
                                dailyReport.agentSummaries.forEach { agent ->
                                    Text(
                                        text = "• ${agent.userName}: ${String.format(Locale.US, "%.2f", agent.distanceKm)} km · ${agent.visitCount} visites · ${agent.activeMinutes} min",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    val dayTrips = state.fleetTrips.filter { it.dayKey == state.selectedFleetDayKey }
                    item {
                        Text(
                            text = if (isArabic) "سجل المسارات (${dayTrips.size})" else "Historique des Trajets (${dayTrips.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(dayTrips, key = { "hist_trip_${it.id}_${it.remoteId}" }) { trip ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${trip.userName} · ${trip.vehicleName}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    val endStr = trip.endMillis?.let { TimeUtils.formatDateTime(it) }
                                        ?: if (isArabic) "جارية" else "En cours"
                                    Text(
                                        text = "${TimeUtils.formatDateTime(trip.startMillis)} → $endStr",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${String.format(Locale.US, "%.2f", trip.totalDistanceKm)} km · ${trip.routePointCount} pts",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = UsdEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(
                                        imageVector = if (trip.isSynced) Icons.Filled.CloudDone else Icons.Filled.CloudUpload,
                                        contentDescription = if (trip.isSynced) "Synced" else "Offline Pending",
                                        tint = if (trip.isSynced) UsdEmerald else PromiseAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            selectedTripIdForMap = trip.id
                                            selectedTab = 0
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Filled.Route, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (isArabic) "الخريطة" else "Carte", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    val dayVisits = state.customerVisits.filter { it.dayKey == state.selectedFleetDayKey }
                    item {
                        Text(
                            text = if (isArabic) "سجل زيارات العملاء (${dayVisits.size})" else "Visites Clients (${dayVisits.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = CdfCobalt,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(dayVisits, key = { "hist_visit_${it.id}_${it.remoteId}" }) { visit ->
                        val link = remember(visit, state.sales, state.payments) {
                            FleetAnalytics.linkVisitFinancials(visit, state.sales, state.payments)
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${visit.customerName} (${visit.customerZone})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                    Text(visit.outcome, style = MaterialTheme.typography.labelSmall, color = SovereignGold, fontWeight = FontWeight.Bold)
                                }
                                val depStr = visit.departureMillis?.let { TimeUtils.formatDateTime(it) }
                                    ?: if (isArabic) "زيارة جارية" else "En cours"
                                Text(
                                    text = "${TimeUtils.formatDateTime(visit.arrivalMillis)} → $depStr · ${visit.distanceFromCustomerMeters.toInt()} m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (link.hasAnyActivity) {
                                    Text(
                                        text = if (isArabic) {
                                            "مرتبطة بـ: مبيعات (${link.salesCount}) ${String.format(Locale.US, "%.2f", link.salesUsd)} USD / ${link.salesCdf.toLong()} CDF · تحصيل (${link.collectionsCount}) ${String.format(Locale.US, "%.2f", link.collectionsUsd)} USD / ${link.collectionsCdf.toLong()} CDF"
                                        } else {
                                            "Lié à : Ventes (${link.salesCount}) ${String.format(Locale.US, "%.2f", link.salesUsd)} USD / ${link.salesCdf.toLong()} CDF · Recouvr. (${link.collectionsCount}) ${String.format(Locale.US, "%.2f", link.collectionsUsd)} USD / ${link.collectionsCdf.toLong()} CDF"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = UsdEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("fleet_visit_linked_badge_${visit.id}")
                                    )
                                }
                                if (visit.note.isNotBlank()) {
                                    Text(visit.note, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConsentDialog) {
        EmployeeConsentDialog(
            isArabic = isArabic,
            selectedVehicleName = selectedVehicle?.name ?: if (isArabic) "ميداني" else "À pied",
            onDismiss = { showConsentDialog = false },
            onConfirmConsent = { consentTs ->
                showConsentDialog = false
                if (FleetTrackingController.hasLocationPermission(context)) {
                    startTrackingWithLocation(consentTs)
                } else {
                    pendingConsentMillis = consentTs
                    val perms = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                }
            }
        )
    }

    if (showAddVehicleDialog) {
        AddVehicleDialog(
            isArabic = isArabic,
            onDismiss = { showAddVehicleDialog = false },
            onSave = { name, plate ->
                onSaveVehicle(name, plate)
                showAddVehicleDialog = false
            }
        )
    }
}

@Composable
private fun FleetKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
