package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CustomerEntity
import com.example.data.local.FleetVehicleEntity
import com.example.data.local.FleetVehicleStatus
import com.example.data.local.GpsRoutePointEntity
import com.example.location.FleetAnalytics
import com.example.location.FleetTrackingController
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.TimeUtils
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import java.util.Locale
import kotlin.math.max

@Composable
fun FleetLiveMapView(
    vehicles: List<FleetVehicleEntity>,
    routePoints: List<GpsRoutePointEntity>,
    customers: List<CustomerEntity>,
    isArabic: Boolean,
    modifier: Modifier = Modifier
) {
    val hasMapsKey = remember { FleetTrackingController.hasGoogleMapsApiKey() }
    val validVehicles = remember(vehicles) {
        vehicles.filter { FleetAnalytics.isValidCoordinate(it.lastLat, it.lastLng) }
    }
    val validRoute = remember(routePoints) {
        routePoints.filter { FleetAnalytics.isValidCoordinate(it.lat, it.lng) }
            .sortedBy { it.recordedAtMillis }
    }
    val validCustomers = remember(customers) {
        customers.filter { FleetAnalytics.isValidCoordinate(it.gpsLat, it.gpsLng) }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.4f)),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag("fleet_live_map_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GpsFixed,
                        contentDescription = null,
                        tint = SovereignGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isArabic) "خريطة الأسطول المباشرة · كولويزي" else "Carte Live Flotte · Kolwezi",
                        style = MaterialTheme.typography.titleSmall,
                        color = SovereignGold,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    color = if (hasMapsKey) UsdEmerald.copy(alpha = 0.16f) else PromiseAmber.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (hasMapsKey) "Google Maps" else "Radar Kolwezi",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasMapsKey) UsdEmerald else PromiseAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (hasMapsKey) {
                val centerTarget = remember(validVehicles, validRoute) {
                    val v = validVehicles.firstOrNull { it.status == FleetVehicleStatus.ON_TRIP }
                        ?: validVehicles.firstOrNull()
                    when {
                        validRoute.isNotEmpty() -> LatLng(validRoute.last().lat, validRoute.last().lng)
                        v != null -> LatLng(v.lastLat, v.lastLng)
                        else -> LatLng(TimeUtils.GOLF_ISTM_LAT, TimeUtils.GOLF_ISTM_LNG)
                    }
                }
                val cameraState = rememberCameraPositionState {
                    position = CameraPosition.fromLatLngZoom(centerTarget, 13f)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = cameraState
                    ) {
                        if (validRoute.size >= 2) {
                            Polyline(
                                points = validRoute.map { LatLng(it.lat, it.lng) },
                                color = SovereignGold,
                                width = 10f
                            )
                        }
                        validVehicles.forEach { vehicle ->
                            val hue = when (vehicle.status) {
                                FleetVehicleStatus.ON_TRIP -> BitmapDescriptorFactory.HUE_GREEN
                                FleetVehicleStatus.IDLE -> BitmapDescriptorFactory.HUE_ORANGE
                                else -> BitmapDescriptorFactory.HUE_ROSE
                            }
                            Marker(
                                state = rememberUpdatedMarkerState(
                                    position = LatLng(vehicle.lastLat, vehicle.lastLng)
                                ),
                                title = vehicle.name,
                                snippet = "${vehicle.status} · ${vehicle.driverName.ifBlank { vehicle.plateNumber }}",
                                icon = BitmapDescriptorFactory.defaultMarker(hue)
                            )
                        }
                        validCustomers.take(25).forEach { customer ->
                            Marker(
                                state = rememberUpdatedMarkerState(
                                    position = LatLng(customer.gpsLat, customer.gpsLng)
                                ),
                                title = customer.name,
                                snippet = customer.zone.ifBlank { customer.address },
                                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                            )
                        }
                    }
                }
            } else {
                KolweziFleetRadarCanvas(
                    vehicles = validVehicles,
                    routePoints = validRoute,
                    customers = validCustomers,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("fleet_radar_canvas")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = PromiseAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.fleet_maps_key_notice),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MapLegendDot(
                    color = UsdEmerald,
                    label = if (isArabic) "في مهمة (${vehicles.count { it.status == FleetVehicleStatus.ON_TRIP }})" else "En trajet (${vehicles.count { it.status == FleetVehicleStatus.ON_TRIP }})"
                )
                MapLegendDot(
                    color = PromiseAmber,
                    label = if (isArabic) "متوقف (${vehicles.count { it.status == FleetVehicleStatus.IDLE }})" else "Disponible (${vehicles.count { it.status == FleetVehicleStatus.IDLE }})"
                )
                MapLegendDot(
                    color = CdfCobalt,
                    label = if (isArabic) "العملاء (${validCustomers.size})" else "Clients (${validCustomers.size})"
                )
            }
        }
    }
}

@Composable
private fun MapLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Canvas(modifier = Modifier.size(9.dp)) {
            drawCircle(color = color)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun KolweziFleetRadarCanvas(
    vehicles: List<FleetVehicleEntity>,
    routePoints: List<GpsRoutePointEntity>,
    customers: List<CustomerEntity>,
    modifier: Modifier = Modifier
) {
    val allLats = buildList {
        add(TimeUtils.GOLF_ISTM_LAT)
        vehicles.forEach { add(it.lastLat) }
        routePoints.forEach { add(it.lat) }
        customers.forEach { add(it.gpsLat) }
    }
    val allLngs = buildList {
        add(TimeUtils.GOLF_ISTM_LNG)
        vehicles.forEach { add(it.lastLng) }
        routePoints.forEach { add(it.lng) }
        customers.forEach { add(it.gpsLng) }
    }
    val minLat = allLats.minOrNull() ?: (TimeUtils.GOLF_ISTM_LAT - 0.03)
    val maxLat = allLats.maxOrNull() ?: (TimeUtils.GOLF_ISTM_LAT + 0.03)
    val minLng = allLngs.minOrNull() ?: (TimeUtils.GOLF_ISTM_LNG - 0.03)
    val maxLng = allLngs.maxOrNull() ?: (TimeUtils.GOLF_ISTM_LNG + 0.03)
    val latSpan = max(maxLat - minLat, 0.025)
    val lngSpan = max(maxLng - minLng, 0.025)

    Canvas(
        modifier = modifier.background(Color(0xFF0A1412))
    ) {
        val pad = 28f
        val usableW = (size.width - pad * 2f).coerceAtLeast(10f)
        val usableH = (size.height - pad * 2f).coerceAtLeast(10f)

        fun toOffset(lat: Double, lng: Double): Offset {
            val nx = ((lng - minLng) / lngSpan).toFloat().coerceIn(0f, 1f)
            val ny = (1f - ((lat - minLat) / latSpan).toFloat()).coerceIn(0f, 1f)
            return Offset(pad + nx * usableW, pad + ny * usableH)
        }

        // Tactical radar grid & concentric distance rings
        val gridColor = Color(0x2834D399)
        for (i in 1..4) {
            val y = size.height * i / 5f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            val x = size.width * i / 5f
            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        }
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(gridColor, radius = size.minDimension * 0.24f, center = center, style = Stroke(width = 1.5f))
        drawCircle(gridColor, radius = size.minDimension * 0.42f, center = center, style = Stroke(width = 1.5f))

        // Route Polyline
        if (routePoints.size >= 2) {
            val path = Path()
            routePoints.forEachIndexed { index, pt ->
                val p = toOffset(pt.lat, pt.lng)
                if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(
                path = path,
                color = SovereignGold,
                style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        // Customer pins
        customers.take(30).forEach { c ->
            val p = toOffset(c.gpsLat, c.gpsLng)
            drawCircle(color = CdfCobalt.copy(alpha = 0.25f), radius = 11f, center = p)
            drawCircle(color = CdfCobalt, radius = 5.5f, center = p)
        }

        // Vehicle pins
        vehicles.forEach { v ->
            val p = toOffset(v.lastLat, v.lastLng)
            val pinColor = when (v.status) {
                FleetVehicleStatus.ON_TRIP -> UsdEmerald
                FleetVehicleStatus.IDLE -> PromiseAmber
                else -> Color.Gray
            }
            drawCircle(color = pinColor.copy(alpha = 0.28f), radius = 18f, center = p)
            drawCircle(color = pinColor, radius = 9f, center = p)
            drawCircle(color = Color.White, radius = 3.5f, center = p)
        }
    }
}

@Composable
fun EmployeeConsentDialog(
    isArabic: Boolean,
    selectedVehicleName: String,
    onDismiss: () -> Unit,
    onConfirmConsent: (consentTimestampMillis: Long) -> Unit
) {
    val strings = LocalKasaStrings.current
    var checked by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = SovereignGold
            )
        },
        title = {
            Text(
                text = if (isArabic) "تفويض الموظف لتتبع GPS أثناء العمل" else "Autorisation Employé · Suivi GPS",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.fleetConsentDisclosure,
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val bullets = if (isArabic) {
                            listOf(
                                "• المركبة المحددة: $selectedVehicleName",
                                "• يظهر إشعار مستمر في شريط الهاتف طوال مدة التتبع.",
                                "• يمكنك إيقاف التتبع فوراً من الشاشة أو من زر الإيقاف في الإشعار.",
                                "• لا يتم تتبع الموقع خارج جلسات العمل المفعّلة."
                            )
                        } else {
                            listOf(
                                "• Véhicule : $selectedVehicleName",
                                "• Une notification persistante reste visible pendant le suivi.",
                                "• Arrêt immédiat à tout moment depuis l'app ou la notification.",
                                "• Aucun suivi en arrière-plan hors session de travail."
                            )
                        }
                        bullets.forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { checked = !checked }
                        .padding(vertical = 4.dp)
                        .testTag("fleet_consent_checkbox_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { checked = it },
                        modifier = Modifier.testTag("fleet_consent_checkbox")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isArabic) {
                            "أفهم وأوافق على بدء تتبع GPS لهذه الجلسة"
                        } else {
                            "J'ai compris et j'autorise le suivi GPS pour cette session"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmConsent(TimeUtils.nowMillis()) },
                enabled = checked,
                colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald),
                modifier = Modifier.testTag("fleet_consent_confirm_button")
            ) {
                Text(if (isArabic) "موافقة وبدء الجلسة" else "Autoriser & Démarrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

@Composable
fun AddVehicleDialog(
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, plateNumber: String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var name by remember { mutableStateOf("") }
    var plate by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Filled.DirectionsCar, contentDescription = null, tint = SovereignGold)
        },
        title = {
            Text(
                text = if (isArabic) "إضافة مركبة للأسطول" else "Ajouter un Véhicule",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (isArabic) "اسم المركبة (مثال: دراجة #3)" else "Nom du véhicule (ex: Moto #3)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fleet_vehicle_name_input")
                )
                OutlinedTextField(
                    value = plate,
                    onValueChange = { plate = it },
                    label = { Text(if (isArabic) "رقم اللوحة" else "Plaque / Immatriculation") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fleet_vehicle_plate_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(name.trim(), plate.trim())
                    }
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier.testTag("fleet_add_vehicle_confirm")
            ) {
                Text(strings.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
