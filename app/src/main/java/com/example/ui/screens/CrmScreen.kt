package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.CustomerSource
import com.example.data.local.CustomerStatus
import com.example.data.local.PaymentEntity
import com.example.data.local.SaleEntity
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.SovereignGoldContainer
import com.example.ui.theme.UsdEmerald
import com.example.utils.PdfGenerator
import com.example.utils.TimeUtils

@Composable
fun CrmScreen(
    state: KasaUiState,
    onSaveCustomer: (
        id: Long,
        name: String,
        phone: String,
        address: String,
        gpsLat: Double,
        gpsLng: Double,
        source: String,
        loyaltyPoints: Int,
        zone: String,
        notes: String,
        createdAt: Long
    ) -> Unit
) {
    val strings = LocalKasaStrings.current
    val context = LocalContext.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showOnlyPotential by remember { mutableStateOf(false) }
    var selectedProfile by remember { mutableStateOf<CustomerEntity?>(null) }
    var editingCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var showCustomerEditorDialog by remember { mutableStateOf(false) }
    var showCsvExportDialog by remember { mutableStateOf(false) }

    val potentialCount = remember(state.customers) {
        state.customers.count { it.status == CustomerStatus.POTENTIAL }
    }

    val filtered = remember(state.customers, searchQuery, showOnlyPotential) {
        val q = searchQuery.trim().lowercase()
        state.customers.filter { customer ->
            val matchesStatus = !showOnlyPotential || customer.status == CustomerStatus.POTENTIAL
            val matchesQuery = q.isEmpty() ||
                customer.name.lowercase().contains(q) ||
                customer.address.lowercase().contains(q) ||
                customer.phone.lowercase().contains(q) ||
                customer.source.lowercase().contains(q) ||
                customer.zone.lowercase().contains(q) ||
                customer.notes.lowercase().contains(q)
            matchesStatus && matchesQuery
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingCustomer = null
                    showCustomerEditorDialog = true
                },
                containerColor = SovereignGold,
                modifier = Modifier.testTag("add_customer_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = strings.addCustomer)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = strings.crmTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(strings.searchCustomers) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = strings.searchCustomers) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("crm_search_input")
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !showOnlyPotential,
                    onClick = { showOnlyPotential = false },
                    label = {
                        Text(if (isArabic) "الكل (${state.customers.size})" else "Tous (${state.customers.size})")
                    },
                    modifier = Modifier.testTag("crm_filter_all")
                )
                FilterChip(
                    selected = showOnlyPotential,
                    onClick = { showOnlyPotential = true },
                    label = { Text("POTENTIAL ($potentialCount)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PromiseAmber.copy(alpha = 0.22f),
                        selectedLabelColor = PromiseAmber
                    ),
                    modifier = Modifier.testTag("crm_filter_potential")
                )
                OutlinedButton(
                    onClick = { showCsvExportDialog = true },
                    modifier = Modifier.testTag("crm_export_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.TableChart,
                        contentDescription = "Export Potential Leads CSV",
                        tint = SovereignGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isArabic) "تصدير CSV ($potentialCount)" else "CSV Leads ($potentialCount)",
                        color = SovereignGold
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.isOperationBusy && filtered.isEmpty()) {
                    item {
                        com.example.ui.components.KasaSkeletonList(itemCount = 4)
                    }
                }
                items(filtered, key = { it.id }) { customer ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedProfile = customer }
                            .testTag("customer_card_${customer.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = customer.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${customer.address} · ${customer.phone}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (customer.zone.isNotBlank() || customer.createdAt > 0L) {
                                    val datePart = if (customer.createdAt > 0L) " · ${TimeUtils.formatDateOnly(customer.createdAt)}" else ""
                                    val zonePart = if (customer.zone.isNotBlank()) "Zone: ${customer.zone}" else ""
                                    Text(
                                        text = "$zonePart$datePart".trim(' ', '·'),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SovereignGold
                                    )
                                }
                                if (customer.notes.isNotBlank()) {
                                    Text(
                                        text = customer.notes,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = customer.source,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (customer.status == CustomerStatus.POTENTIAL) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(PromiseAmber.copy(alpha = 0.18f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = CustomerStatus.POTENTIAL,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = PromiseAmber,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(SovereignGoldContainer)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Filled.Star,
                                            contentDescription = strings.loyaltyPointsLabel,
                                            tint = SovereignGold,
                                            modifier = Modifier.height(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${customer.loyaltyPoints} pts",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SovereignGold,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = {
                                        val latestSale = state.sales
                                            .filter { it.customerId == customer.id }
                                            .maxByOrNull { it.createdAt }
                                        runCatching {
                                            val pdfFile = PdfGenerator.generateInvoicePdf(
                                                context = context,
                                                clientName = customer.name,
                                                productName = latestSale?.productName ?: "Article / Service KASA NOVA",
                                                totalAmount = latestSale?.totalPrice ?: 0.0,
                                                paidAmount = latestSale?.paidAmount ?: 0.0,
                                                currency = latestSale?.currency ?: CurrencyCode.CDF
                                            )
                                            PdfGenerator.sharePdf(context, pdfFile)
                                        }.onFailure { err ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    err.localizedMessage ?: if (isArabic) "تعذر إصدار الفاتورة" else "Erreur PDF"
                                                )
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("invoice_customer_${customer.id}")
                                ) {
                                    Icon(
                                        Icons.Filled.PictureAsPdf,
                                        contentDescription = if (isArabic) "إصدار فاتورة" else "Facture PDF",
                                        tint = SovereignGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isArabic) "إصدار فاتورة" else "Facture",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SovereignGold
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingCustomer = customer
                                        showCustomerEditorDialog = true
                                    },
                                    modifier = Modifier.testTag("edit_customer_${customer.id}")
                                ) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = strings.editCustomer,
                                        tint = SovereignGold
                                    )
                                }
                                IconButton(
                                    onClick = { openDialer(context, customer.phone) },
                                    modifier = Modifier.testTag("call_customer_${customer.id}")
                                ) {
                                    Icon(
                                        Icons.Filled.Call,
                                        contentDescription = strings.callCustomer,
                                        tint = UsdEmerald
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (selectedProfile != null) {
        val cust = selectedProfile!!
        val customerSales = remember(state.sales, cust.id) {
            state.sales.filter { it.customerId == cust.id }
        }
        val customerPayments = remember(state.payments, customerSales, cust.name) {
            state.payments.filter { p ->
                customerSales.any { s -> s.id == p.saleId } || p.customerName.equals(cust.name, ignoreCase = true)
            }
        }
        CustomerAccountDialog(
            customer = cust,
            sales = customerSales,
            payments = customerPayments,
            isArabic = isArabic,
            onDismiss = { selectedProfile = null },
            onShareInvoicePdf = { sale ->
                runCatching {
                    val file = PdfGenerator.generateSaleInvoicePdfFile(context, sale, cust)
                    PdfGenerator.sharePdf(context, file, "Facture KASA NOVA #KN-${sale.id}")
                }.onFailure { err ->
                    scope.launch { snackbarHostState.showSnackbar(err.localizedMessage ?: "Erreur PDF") }
                }
            },
            onShareInvoiceWhatsApp = { sale ->
                val waMsg = PdfGenerator.formatInvoiceWhatsAppMessage(sale, cust)
                openWhatsAppMessage(context, cust.phone, waMsg)
            },
            onShareReceiptPdf = { payment ->
                val relatedSale = customerSales.find { it.id == payment.saleId }
                runCatching {
                    val file = PdfGenerator.generatePaymentReceiptPdf(
                        context = context,
                        payment = payment,
                        sale = relatedSale,
                        customer = cust,
                        balanceBefore = (relatedSale?.remainingAmount ?: 0.0) + payment.amount,
                        balanceAfter = relatedSale?.remainingAmount ?: 0.0,
                        paymentMethod = "Espèces / Cash"
                    )
                    PdfGenerator.sharePdf(context, file, "Reçu de Paiement KASA NOVA #REC-${payment.id}")
                }.onFailure { err ->
                    scope.launch { snackbarHostState.showSnackbar(err.localizedMessage ?: "Erreur PDF") }
                }
            },
            onShareReceiptWhatsApp = { payment ->
                val relatedSale = customerSales.find { it.id == payment.saleId }
                val waMsg = PdfGenerator.formatPaymentReceiptWhatsAppMessage(
                    payment = payment,
                    sale = relatedSale,
                    customer = cust,
                    balanceBefore = (relatedSale?.remainingAmount ?: 0.0) + payment.amount,
                    balanceAfter = relatedSale?.remainingAmount ?: 0.0,
                    paymentMethod = "Espèces / Cash"
                )
                openWhatsAppMessage(context, cust.phone, waMsg)
            },
            onShareStatementPdf = {
                runCatching {
                    val file = PdfGenerator.generateCustomerStatementPdf(context, cust, customerSales, customerPayments)
                    PdfGenerator.sharePdf(context, file, "Relevé de Compte Client KASA NOVA")
                }.onFailure { err ->
                    scope.launch { snackbarHostState.showSnackbar(err.localizedMessage ?: "Erreur PDF") }
                }
            },
            onShareStatementWhatsApp = {
                val waMsg = PdfGenerator.formatStatementWhatsAppMessage(cust, customerSales, customerPayments)
                openWhatsAppMessage(context, cust.phone, waMsg)
            },
            onCall = { openDialer(context, cust.phone) },
            onEdit = {
                selectedProfile = null
                editingCustomer = cust
                showCustomerEditorDialog = true
            }
        )
    }

    if (showCustomerEditorDialog) {
        CustomerEditorDialog(
            initial = editingCustomer,
            isArabic = isArabic,
            onDismiss = { showCustomerEditorDialog = false },
            onSave = { id, name, phone, address, lat, lng, source, loyalty, zone, notes, createdAt ->
                onSaveCustomer(id, name, phone, address, lat, lng, source, loyalty, zone, notes, createdAt)
                showCustomerEditorDialog = false
            }
        )
    }

    if (showCsvExportDialog) {
        PotentialLeadsCsvExportDialog(
            potentialCount = potentialCount,
            isArabic = isArabic,
            onDismiss = { showCsvExportDialog = false },
            onExported = { message ->
                scope.launch { snackbarHostState.showSnackbar(message) }
            }
        )
    }
}

@Composable
private fun CustomerEditorDialog(
    initial: CustomerEntity?,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, String, Double, Double, String, Int, String, String, Long) -> Unit
) {
    val strings = LocalKasaStrings.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "+243 ") }
    var address by remember { mutableStateOf(initial?.address ?: "Kolwezi") }
    var zone by remember { mutableStateOf(initial?.zone ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var latText by remember { mutableStateOf((initial?.gpsLat ?: TimeUtils.GOLF_ISTM_LAT).toString()) }
    var lngText by remember { mutableStateOf((initial?.gpsLng ?: TimeUtils.GOLF_ISTM_LNG).toString()) }
    var loyaltyText by remember { mutableStateOf((initial?.loyaltyPoints ?: 0).toString()) }
    var source by remember { mutableStateOf(initial?.source ?: CustomerSource.WHATSAPP) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) strings.addCustomer else strings.editCustomer) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.customerName) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text(strings.phone) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(strings.address) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = zone,
                        onValueChange = { zone = it },
                        label = { Text(if (isArabic) "المنطقة / خط السير" else "Zone / Quartier") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text(if (isArabic) "ملاحظات العميل" else "Notes client") },
                        singleLine = false,
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Text(strings.customerSourceLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CustomerSource.ALL.forEach { src ->
                            FilterChip(
                                selected = source == src,
                                onClick = { source = src },
                                label = { Text(src) }
                            )
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = latText,
                            onValueChange = { latText = it },
                            label = { Text("GPS Lat") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lngText,
                            onValueChange = { lngText = it },
                            label = { Text("GPS Lng") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (initial != null) {
                    item {
                        OutlinedTextField(
                            value = loyaltyText,
                            onValueChange = { loyaltyText = it },
                            label = { Text(strings.loyaltyPointsLabel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            initial?.id ?: 0L,
                            name,
                            phone,
                            address,
                            latText.toDoubleOrNull() ?: TimeUtils.GOLF_ISTM_LAT,
                            lngText.toDoubleOrNull() ?: TimeUtils.GOLF_ISTM_LNG,
                            source,
                            (loyaltyText.toIntOrNull() ?: initial?.loyaltyPoints ?: 0).coerceAtLeast(0),
                            zone,
                            notes,
                            initial?.createdAt ?: 0L
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
            ) {
                Text(strings.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
private fun CustomerAccountDialog(
    customer: CustomerEntity,
    sales: List<SaleEntity>,
    payments: List<PaymentEntity>,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onShareInvoicePdf: (SaleEntity) -> Unit,
    onShareInvoiceWhatsApp: (SaleEntity) -> Unit,
    onShareReceiptPdf: (PaymentEntity) -> Unit,
    onShareReceiptWhatsApp: (PaymentEntity) -> Unit,
    onShareStatementPdf: () -> Unit,
    onShareStatementWhatsApp: () -> Unit,
    onCall: () -> Unit,
    onEdit: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val usdSales = remember(sales) { sales.filter { it.currency == CurrencyCode.USD } }
    val cdfSales = remember(sales) { sales.filter { it.currency == CurrencyCode.CDF } }
    val totalPurchasesUsd = usdSales.sumOf { it.totalPrice }
    val totalPaidUsd = usdSales.sumOf { it.paidAmount }
    val remainingUsd = usdSales.sumOf { it.remainingAmount }

    val totalPurchasesCdf = cdfSales.sumOf { it.totalPrice }
    val totalPaidCdf = cdfSales.sumOf { it.paidAmount }
    val remainingCdf = cdfSales.sumOf { it.remainingAmount }

    val overdueCount = remember(sales) {
        sales.count { it.dueDate > 0L && TimeUtils.isOverdue(it.dueDate, TimeUtils.nowMillis()) && it.remainingAmount > 0.0 }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = customer.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = SovereignGold
                    )
                    Text(
                        text = "${customer.address} · ${customer.phone}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (customer.zone.isNotBlank() || customer.createdAt > 0L) {
                        val dateText = if (customer.createdAt > 0L) TimeUtils.formatDateOnly(customer.createdAt) else ""
                        val zoneText = if (customer.zone.isNotBlank()) customer.zone else ""
                        Text(
                            text = listOf(zoneText, dateText).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = SovereignGold
                        )
                    }
                    if (customer.notes.isNotBlank()) {
                        Text(
                            text = customer.notes,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onEdit, modifier = Modifier.testTag("account_dialog_edit_button")) {
                        Icon(Icons.Filled.Edit, contentDescription = "Modifier", tint = SovereignGold)
                    }
                    IconButton(onClick = onCall, modifier = Modifier.testTag("account_dialog_call_button")) {
                        Icon(Icons.Filled.Call, contentDescription = "Appeler", tint = UsdEmerald)
                    }
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(480.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Financial Status Summary Cards (Separated USD and CDF)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (isArabic) "ملخص الحساب المالي (فصل كامل USD و CDF)" else "Situation Financière (USD & CDF Isolés)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = SovereignGold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // USD Box
                                Card(
                                    modifier = Modifier.weight(1f),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("USD ($)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = UsdEmerald)
                                        Text("Achats: ${formatUsd(totalPurchasesUsd)}", style = MaterialTheme.typography.bodySmall)
                                        Text("Payé: ${formatUsd(totalPaidUsd)}", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = "Reste: ${formatUsd(remainingUsd)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (remainingUsd > 0.0) SovereignGold else UsdEmerald
                                        )
                                    }
                                }

                                // CDF Box
                                Card(
                                    modifier = Modifier.weight(1f),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("CDF (FC)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("Achats: ${formatCdf(totalPurchasesCdf)}", style = MaterialTheme.typography.bodySmall)
                                        Text("Payé: ${formatCdf(totalPaidCdf)}", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = "Reste: ${formatCdf(remainingCdf)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (remainingCdf > 0.0) SovereignGold else UsdEmerald
                                        )
                                    }
                                }
                            }

                            if (overdueCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(com.example.ui.theme.OverdueCrimsonContainer)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (isArabic) "تنبيه: يوجد $overdueCount أقساط متأخرة عن موعد الاستحقاق" else "Attention : $overdueCount échéance(s) en retard de paiement",
                                        color = com.example.ui.theme.OverdueCrimson,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Statement Export Actions
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onShareStatementPdf,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("account_statement_pdf_btn")
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = SovereignGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isArabic) "كشف PDF" else "Relevé PDF", style = MaterialTheme.typography.labelSmall, color = SovereignGold)
                        }
                        OutlinedButton(
                            onClick = onShareStatementWhatsApp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("account_statement_wa_btn")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, tint = UsdEmerald, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isArabic) "كشف واتساب" else "Relevé WA", style = MaterialTheme.typography.labelSmall, color = UsdEmerald)
                        }
                    }
                }

                // Navigation Tabs
                item {
                    TabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text(if (isArabic) "الفواتير (${sales.size})" else "Factures (${sales.size})") }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text(if (isArabic) "الإيصالات (${payments.size})" else "Reçus (${payments.size})") }
                        )
                    }
                }

                if (selectedTab == 0) {
                    if (sales.isEmpty()) {
                        item {
                            Text(
                                text = if (isArabic) "لا توجد مبيعات مسجلة لهذا العميل." else "Aucune facture enregistrée pour ce client.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(sales, key = { it.id }) { sale ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("#KN-${sale.id} · ${TimeUtils.formatDateOnly(sale.createdAt)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        CurrencyBadge(sale.currency)
                                    }
                                    Text("${sale.productName} (x${sale.quantity})", style = MaterialTheme.typography.bodySmall)
                                    Text("Total: ${formatCurrency(sale.totalPrice, sale.currency)} | Reste: ${formatCurrency(sale.remainingAmount, sale.currency)}", style = MaterialTheme.typography.bodySmall, color = SovereignGold, fontWeight = FontWeight.SemiBold)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = { onShareInvoiceWhatsApp(sale) }) {
                                            Text("WhatsApp", color = UsdEmerald, style = MaterialTheme.typography.labelSmall)
                                        }
                                        TextButton(onClick = { onShareInvoicePdf(sale) }) {
                                            Text("PDF", color = SovereignGold, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (payments.isEmpty()) {
                        item {
                            Text(
                                text = if (isArabic) "لا توجد إيصالات تحصيل لهذا العميل." else "Aucun reçu de paiement enregistré.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(payments, key = { it.id }) { payment ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("#REC-${payment.id} · ${TimeUtils.formatDateOnly(payment.paymentDate)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        CurrencyBadge(payment.currency)
                                    }
                                    Text("Montant: ${formatCurrency(payment.amount, payment.currency)}", style = MaterialTheme.typography.bodySmall, color = UsdEmerald, fontWeight = FontWeight.Bold)
                                    if (payment.discountApplied > 0.0) {
                                        Text("Remise: ${formatCurrency(payment.discountApplied, payment.currency)}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = { onShareReceiptWhatsApp(payment) }) {
                                            Text("WhatsApp", color = UsdEmerald, style = MaterialTheme.typography.labelSmall)
                                        }
                                        TextButton(onClick = { onShareReceiptPdf(payment) }) {
                                            Text("PDF", color = SovereignGold, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier.testTag("close_account_dialog_button")
            ) {
                Text(if (isArabic) "إغلاق" else "Fermer")
            }
        }
    )
}
