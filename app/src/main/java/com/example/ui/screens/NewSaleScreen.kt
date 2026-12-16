package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleType
import com.example.scan.ProductRef
import com.example.scan.ScanReportScreen
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.SignatureInk
import com.example.ui.theme.SignaturePaper
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.BiometricHelper
import com.example.utils.PdfGenerator
import com.example.utils.TimeUtils
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

import com.example.domain.InstallmentEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSaleScreen(
    state: KasaUiState,
    onCreateSale: (
        customer: CustomerEntity,
        product: ProductEntity,
        quantity: Int,
        saleType: String,
        currency: String,
        paidAmountInput: Double,
        dueDaysAhead: Int,
        signaturePath: String,
        isGiveawayEntry: Boolean,
        installmentCount: Int,
        onSuccess: (SaleEntity) -> Unit,
        onError: (String) -> Unit,
        installmentIntervalDays: Int
    ) -> Unit,
    onCancelSale: (saleId: Long, reason: String) -> Unit = { _, _ -> },
    onNavigateScanReport: () -> Unit = {}
) {
    val strings = LocalKasaStrings.current
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isAgentLocked = state.isOwnerActionRestricted

    var selectedCustomerId by remember { mutableStateOf<Long?>(null) }
    var selectedProductId by remember { mutableStateOf<Long?>(null) }
    val selectedCustomer = remember(state.customers, selectedCustomerId) {
        state.customers.find { it.id == selectedCustomerId } ?: state.customers.firstOrNull()
    }
    val selectedProduct = remember(state.products, selectedProductId) {
        state.products.find { it.id == selectedProductId } ?: state.products.firstOrNull()
    }

    var quantity by remember { mutableIntStateOf(1) }
    var saleType by remember { mutableStateOf(SaleType.CASH) }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var paidInputText by remember { mutableStateOf("0") }
    var dueDaysText by remember { mutableStateOf("30") }
    var installmentCount by remember { mutableIntStateOf(3) }
    var intervalDays by remember { mutableIntStateOf(30) }
    var signaturePath by remember { mutableStateOf("") }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var showScanDialog by remember { mutableStateOf(false) }
    var isGiveawayEntry by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lastCreatedSale by remember { mutableStateOf(state.lastCreatedSale) }
    var createdSaleDialogData by remember { mutableStateOf<CreatedSaleDialogData?>(null) }
    var cancelingSale by remember { mutableStateOf<SaleEntity?>(null) }

    val isInstallment = saleType == SaleType.INSTALLMENT
    val unitPrice = selectedProduct?.unitPrice(currency, isInstallment = isInstallment) ?: 0.0
    val unitCost = selectedProduct?.unitCost(currency) ?: 0.0
    val total = unitPrice * quantity
    val profit = (unitPrice - unitCost) * quantity
    val paidAmount = if (saleType == SaleType.CASH) {
        total
    } else {
        (paidInputText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceIn(0.0, total)
    }
    val remaining = (total - paidAmount).coerceAtLeast(0.0)
    val stockInsufficient = selectedProduct != null && selectedProduct!!.stockQuantity < quantity
    val negativeProfit = selectedProduct != null && profit < 0.0
    val canSubmit = selectedCustomer != null && selectedProduct != null && !stockInsufficient && !negativeProfit

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = strings.newSaleTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = { showScanDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_scan_report_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DocumentScanner,
                        contentDescription = "تصوير تقرير"
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "تصوير تقرير" else "تصوير تقرير · Scan",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Customer Dropdown
        item {
            val customerOptions = remember(state.customers) {
                state.customers.map { "${it.name} (${it.source})" }
            }
            val selectedCustomerLabel = selectedCustomer?.let { "${it.name} (${it.source})" } ?: strings.selectCustomer
            CustomDropdown(
                label = strings.selectCustomer,
                options = customerOptions,
                selected = selectedCustomerLabel,
                onSelected = { chosen ->
                    val idx = customerOptions.indexOf(chosen)
                    if (idx >= 0) {
                        selectedCustomerId = state.customers[idx].id
                    }
                },
                anchorTestTag = "sale_customer_dropdown"
            )
        }

        // Product Dropdown
        item {
            val productOptions = remember(state.products) {
                state.products.map { "${it.name} · ${it.category} (Stock: ${it.stockQuantity})" }
            }
            val selectedProductLabel = selectedProduct?.let {
                "${it.name} · ${it.category} (Stock: ${it.stockQuantity})"
            } ?: strings.selectProduct
            CustomDropdown(
                label = strings.selectProduct,
                options = productOptions,
                selected = selectedProductLabel,
                onSelected = { chosen ->
                    val idx = productOptions.indexOf(chosen)
                    if (idx >= 0) {
                        selectedProductId = state.products[idx].id
                    }
                },
                anchorTestTag = "sale_product_dropdown"
            )
        }

        // Quantity Stepper & Currency Radio
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.quantity, style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (quantity > 1) quantity-- },
                                modifier = Modifier.testTag("qty_minus_button")
                            ) {
                                Icon(Icons.Filled.Remove, contentDescription = "Decrease quantity")
                            }
                            Text(
                                text = "$quantity",
                                style = MaterialTheme.typography.titleLarge,
                                color = SovereignGold,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            IconButton(
                                onClick = { quantity++ },
                                modifier = Modifier.testTag("qty_plus_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Increase quantity")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        listOf(CurrencyCode.USD, CurrencyCode.CDF).forEach { code ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { currency = code }
                                    .testTag("currency_radio_$code")
                            ) {
                                RadioButton(selected = currency == code, onClick = { currency = code })
                                CurrencyBadge(code)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { saleType = SaleType.CASH }
                                .testTag("sale_type_cash_radio")
                        ) {
                            RadioButton(selected = saleType == SaleType.CASH, onClick = { saleType = SaleType.CASH })
                            Text(strings.saleTypeCash, style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { saleType = SaleType.INSTALLMENT }
                                .testTag("sale_type_installment_radio")
                        ) {
                            RadioButton(
                                selected = saleType == SaleType.INSTALLMENT,
                                onClick = { saleType = SaleType.INSTALLMENT }
                            )
                            Text(strings.saleTypeInstallment, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    if (saleType == SaleType.INSTALLMENT) {
                        val cashRefTotal = (selectedProduct?.unitPrice(currency, isInstallment = false) ?: 0.0) * quantity
                        if (cashRefTotal > 0.0) {
                            Text(
                                text = if (isArabic) {
                                    "السعر النقدي المرجعي: ${formatCurrency(cashRefTotal, currency)}"
                                } else {
                                    "Prix Cash de référence : ${formatCurrency(cashRefTotal, currency)}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = UsdEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = paidInputText,
                                onValueChange = { paidInputText = it },
                                label = { Text("${strings.initialPaidAmount} ($currency)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("initial_paid_input")
                            )
                            OutlinedTextField(
                                value = dueDaysText,
                                onValueChange = { dueDaysText = it },
                                label = { Text(if (isArabic) "أول قسط (أيام)" else "1ère échéance (j)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("due_days_input")
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CustomDropdown(
                                label = if (isArabic) "عدد الأقساط" else "Nombre d'échéances",
                                options = (1..12).map { "$it" },
                                selected = "$installmentCount",
                                onSelected = { chosen ->
                                    installmentCount = chosen.toIntOrNull()?.coerceIn(1, 12) ?: 1
                                },
                                anchorTestTag = "installment_count_dropdown",
                                modifier = Modifier.weight(1f)
                            )
                            CustomDropdown(
                                label = if (isArabic) "الفاصل (أيام)" else "Intervalle",
                                options = listOf("7j (Hebdo)", "14j (Quinzaine)", "30j (Mensuel)"),
                                selected = when (intervalDays) {
                                    7 -> "7j (Hebdo)"
                                    14 -> "14j (Quinzaine)"
                                    else -> "30j (Mensuel)"
                                },
                                onSelected = { chosen ->
                                    intervalDays = when {
                                        chosen.startsWith("7") -> 7
                                        chosen.startsWith("14") -> 14
                                        else -> 30
                                    }
                                },
                                anchorTestTag = "installment_interval_dropdown",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (selectedCustomer != null && remaining > 0.01 && total > 0.0) {
                            val nowPreview = TimeUtils.nowMillis()
                            val firstDuePreview = TimeUtils.defaultDueDateMillis(
                                fromMillis = nowPreview,
                                daysAhead = (dueDaysText.toIntOrNull() ?: 30).coerceAtLeast(1)
                            )
                            val previewSchedules = remember(selectedCustomer.id, total, paidAmount, installmentCount, firstDuePreview, intervalDays, currency) {
                                runCatching {
                                    InstallmentEngine.generateSchedulesForInvoice(
                                        saleId = 0L,
                                        customerId = selectedCustomer.id.coerceAtLeast(1L),
                                        totalPrice = total,
                                        paidDownPayment = paidAmount,
                                        installmentCount = installmentCount,
                                        nowMillis = nowPreview,
                                        finalDueDateMillis = firstDuePreview + (installmentCount - 1L) * intervalDays * TimeUtils.MILLIS_PER_DAY,
                                        currency = currency,
                                        firstDueDateMillis = firstDuePreview,
                                        intervalDays = intervalDays
                                    )
                                }.getOrDefault(emptyList())
                            }
                            if (previewSchedules.isNotEmpty()) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("installment_preview_card")
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = if (isArabic) "معاينة جدول الأقساط (${previewSchedules.size})" else "Aperçu Échéancier Facture (${previewSchedules.size})",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = SovereignGold,
                                            fontWeight = FontWeight.Bold
                                        )
                                        previewSchedules.forEach { item ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "#${item.installmentNumber} · ${TimeUtils.formatDateOnly(item.dueDate)}",
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                                Text(
                                                    text = formatCurrency(item.amountDue, item.currency),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Auto-Calculated Summary & Guard Warnings
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.autoTotal)
                        Text(
                            text = formatCurrency(total, currency),
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.autoProfit)
                        Text(
                            text = formatCurrency(profit, currency),
                            color = if (negativeProfit) OverdueCrimson else UsdEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.remainingBalance)
                        Text(
                            text = formatCurrency(remaining, currency),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (negativeProfit) {
                        Text(
                            text = strings.errorNegativeProfit,
                            color = OverdueCrimson,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (stockInsufficient) {
                        Text(
                            text = strings.errorInsufficientStock,
                            color = OverdueCrimson,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Digital Signature Pad Button & V5 Giveaway Checkbox
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.signatureLabel, style = MaterialTheme.typography.titleMedium)
                            if (signaturePath.isNotBlank()) {
                                Text(
                                    text = strings.signatureSaved,
                                    color = UsdEmerald,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showSignatureDialog = true },
                            modifier = Modifier.testTag("open_signature_pad_button")
                        ) {
                            Icon(Icons.Filled.Draw, contentDescription = strings.openSignaturePad)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.openSignaturePad)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isGiveawayEntry = !isGiveawayEntry }
                            .testTag("giveaway_checkbox_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isGiveawayEntry,
                            onCheckedChange = { isGiveawayEntry = it },
                            modifier = Modifier.testTag("giveaway_checkbox")
                        )
                        Text(
                            text = strings.giveawayCheckbox,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SovereignGold
                        )
                    }
                }
            }
        }

        if (errorMessage != null) {
            item {
                Text(
                    text = errorMessage ?: "",
                    color = OverdueCrimson,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Submit Sale + Share PDF Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val cust = selectedCustomer
                        val prod = selectedProduct
                        if (cust == null || prod == null) {
                            errorMessage = strings.errorSelectCustomerProduct
                            return@Button
                        }
                        errorMessage = null
                        val dueDays = dueDaysText.toIntOrNull() ?: 30
                        onCreateSale(
                            cust,
                            prod,
                            quantity,
                            saleType,
                            currency,
                            paidAmount,
                            dueDays,
                            signaturePath,
                            isGiveawayEntry,
                            if (saleType == SaleType.INSTALLMENT) installmentCount else 1,
                            { created ->
                                lastCreatedSale = created
                                runCatching {
                                    val file = PdfGenerator.generateSaleInvoicePdfFile(context, created, cust)
                                    createdSaleDialogData = CreatedSaleDialogData(file, created, cust)
                                }
                            },
                            { err ->
                                errorMessage = err
                            },
                            intervalDays
                        )
                    },
                    enabled = canSubmit,
                    colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("confirm_sale_button")
                ) {
                    Text(strings.confirmSale, fontWeight = FontWeight.Bold)
                }

                if (lastCreatedSale != null) {
                    val sale = lastCreatedSale!!
                    val cust = state.customers.find { it.id == sale.customerId }
                    OutlinedButton(
                        onClick = {
                            val targetPhone = cust?.phone?.ifBlank { "+243 992 120 772" } ?: "+243 992 120 772"
                            val waText = PdfGenerator.formatInvoiceWhatsAppMessage(sale, cust)
                            openWhatsAppMessage(context, targetPhone, waText)
                        },
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("sale_wa_button")
                    ) {
                        Text("WA")
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    val file = PdfGenerator.generateSaleInvoicePdfFile(context, sale, cust)
                                    PdfGenerator.sharePdf(context, file, "Facture KASA NOVA #KN-${sale.id}")
                                }.onFailure { err ->
                                    errorMessage = err.localizedMessage ?: "PDF unavailable"
                                }
                            }
                        },
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("sale_pdf_button")
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = strings.generatePdf)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.generatePdf)
                    }
                }
            }
        }

        // Recent Sales & Documented Cancellation / Restock
        if (state.sales.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isArabic) "آخر المبيعات المسجلة" else "Ventes Récentes (Audit & Annulation)",
                    style = MaterialTheme.typography.titleMedium,
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
            }
            items(state.sales.take(8), key = { it.id }) { s ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recent_sale_card_${s.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "#KN-${s.id} · ${s.customerName}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${s.productName} × ${s.quantity} · ${formatCurrency(s.totalPrice, s.currency)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = TimeUtils.formatDateTime(s.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (s.isCancelled) {
                                Text(
                                    text = if (isArabic) "ملغاة: ${s.cancellationReason}" else "ANNULÉE : ${s.cancellationReason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OverdueCrimson,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (!s.isCancelled && !isAgentLocked) {
                            OutlinedButton(
                                onClick = { cancelingSale = s },
                                modifier = Modifier.testTag("cancel_sale_button_${s.id}")
                            ) {
                                Icon(Icons.Filled.Cancel, contentDescription = strings.cancelSaleRestock, tint = OverdueCrimson)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.cancelSaleRestock, color = OverdueCrimson, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    if (createdSaleDialogData != null) {
        val data = createdSaleDialogData!!
        AlertDialog(
            onDismissRequest = { createdSaleDialogData = null },
            title = {
                Text(
                    text = "Facture Créée · #KN-${data.sale.id}",
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Client: ${data.cust.name}", fontWeight = FontWeight.Bold)
                    Text("Article: ${data.sale.productName} (x${data.sale.quantity})")
                    Text("Total Facturé: ${formatCurrency(data.sale.totalPrice, data.sale.currency)}", color = SovereignGold, fontWeight = FontWeight.SemiBold)
                    Text("Montant Payé: ${formatCurrency(data.sale.paidAmount, data.sale.currency)}", color = UsdEmerald, fontWeight = FontWeight.SemiBold)
                    Text("Reste à Payer: ${formatCurrency(data.sale.remainingAmount, data.sale.currency)}", fontWeight = FontWeight.Bold)
                    Text("La facture officielle avec QR code de vérification a été générée.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val targetPhone = data.cust.phone.ifBlank { "+243 992 120 772" }
                            val waText = PdfGenerator.formatInvoiceWhatsAppMessage(data.sale, data.cust)
                            openWhatsAppMessage(context, targetPhone, waText)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald)
                    ) {
                        Text("WhatsApp Facture")
                    }
                    Button(
                        onClick = {
                            PdfGenerator.sharePdf(context, data.file, "Facture KASA NOVA #KN-${data.sale.id}")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
                    ) {
                        Text("Partager PDF")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { createdSaleDialogData = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    if (showSignatureDialog) {
        SignaturePadDialog(
            onDismiss = { showSignatureDialog = false },
            onSaveBitmap = { bitmap ->
                val sigDir = File(context.filesDir, "signatures").apply { mkdirs() }
                val sigFile = File(sigDir, "sig_${System.currentTimeMillis()}.png")
                FileOutputStream(sigFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                signaturePath = sigFile.absolutePath
                showSignatureDialog = false
            }
        )
    }

    if (showScanDialog) {
        val dbProducts = remember(state.products) {
            state.products.map { ProductRef(it.id, it.name) }
        }
        Dialog(
            onDismissRequest = { showScanDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                ScanReportScreen(
                    products = dbProducts,
                    onConfirm = { lines ->
                        val cust = selectedCustomer ?: state.customers.firstOrNull()
                        if (cust == null) {
                            errorMessage = strings.errorSelectCustomerProduct
                            showScanDialog = false
                            return@ScanReportScreen
                        }
                        errorMessage = null
                        val dueDays = dueDaysText.toIntOrNull() ?: 30
                        val failures = mutableListOf<String>()
                        lines.forEach { line ->
                            val prod = state.products.find { it.id == line.productId }
                            if (prod != null) {
                                val qtyInt = line.qty.roundToInt().coerceAtLeast(1)
                                val effectiveProd = if (line.price > 0.0) {
                                    if (currency == CurrencyCode.USD) prod.copy(priceUsd = line.price)
                                    else prod.copy(priceCdf = line.price)
                                } else {
                                    prod
                                }
                                val lineTotal = effectiveProd.unitPrice(currency) * qtyInt
                                val linePaid = if (saleType == SaleType.CASH) {
                                    lineTotal
                                } else {
                                    (paidInputText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, lineTotal)
                                }
                                onCreateSale(
                                    cust,
                                    effectiveProd,
                                    qtyInt,
                                    saleType,
                                    currency,
                                    linePaid,
                                    dueDays,
                                    signaturePath,
                                    isGiveawayEntry,
                                    if (saleType == SaleType.INSTALLMENT) installmentCount else 1,
                                    { created ->
                                        lastCreatedSale = created
                                    },
                                    { err ->
                                        failures += "${prod.name}: $err"
                                        errorMessage = failures.joinToString(" · ")
                                    },
                                    intervalDays
                                )
                            }
                        }
                        showScanDialog = false
                    },
                    onBack = { showScanDialog = false }
                )
            }
        }
    }

    if (cancelingSale != null) {
        val targetSale = cancelingSale!!
        var reasonText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { cancelingSale = null },
            title = {
                Text(
                    text = "${strings.cancelSaleRestock} #KN-${targetSale.id}",
                    color = OverdueCrimson,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isArabic) {
                            "سيتم إرجاع ${targetSale.quantity} قطعة للمخزون وتسجيل المصروف العكسي في السجل."
                        } else {
                            "Cette action va restaurer ${targetSale.quantity} unité(s) au stock et tracer le remboursement."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = reasonText,
                        onValueChange = { reasonText = it },
                        label = { Text(if (isArabic) "سبب الإلغاء (3 أحرف على الأقل)" else "Motif obligatoire (min 3 car.)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cancel_sale_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanReason = reasonText.trim()
                        if (cleanReason.length >= 3) {
                            if (activity != null) {
                                BiometricHelper.authenticate(
                                    activity = activity,
                                    title = strings.cancelSaleRestock,
                                    subtitle = "Confirmer annulation & restock #KN-${targetSale.id}",
                                    onSuccess = {
                                        onCancelSale(targetSale.id, cleanReason)
                                        cancelingSale = null
                                    },
                                    onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() }
                                )
                            } else {
                                onCancelSale(targetSale.id, cleanReason)
                                cancelingSale = null
                            }
                        }
                    },
                    enabled = reasonText.trim().length >= 3,
                    colors = ButtonDefaults.buttonColors(containerColor = OverdueCrimson),
                    modifier = Modifier.testTag("confirm_cancel_sale_button")
                ) {
                    Text(strings.cancelSaleRestock)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancelingSale = null }) { Text(strings.cancel) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomDropdown(
    label: String,
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    anchorTestTag: String? = null
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .let { if (anchorTestTag != null) it.testTag(anchorTestTag) else it }
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    },
                    modifier = if (anchorTestTag != null) {
                        Modifier.testTag("${anchorTestTag}_item_$index")
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

@Composable
fun SignaturePadDialog(
    onDismiss: () -> Unit,
    onSaveBitmap: (Bitmap) -> Unit
) {
    val strings = LocalKasaStrings.current
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize(600, 300)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.signatureLabel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignaturePaper)
                        .border(1.5.dp, SovereignGold, RoundedCornerShape(12.dp))
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    currentStroke = listOf(offset)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    currentStroke = currentStroke + change.position
                                },
                                onDragEnd = {
                                    if (currentStroke.isNotEmpty()) {
                                        strokes.add(currentStroke)
                                        currentStroke = emptyList()
                                    }
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val all = strokes + listOf(currentStroke)
                        all.forEach { pts ->
                            if (pts.size > 1) {
                                val path = Path().apply {
                                    moveTo(pts.first().x, pts.first().y)
                                    for (i in 1 until pts.size) {
                                        lineTo(pts[i].x, pts[i].y)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = SignatureInk,
                                    style = Stroke(
                                        width = 5f,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = canvasSize.width.coerceAtLeast(300)
                    val h = canvasSize.height.coerceAtLeast(180)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val androidCanvas = android.graphics.Canvas(bmp)
                    androidCanvas.drawColor(android.graphics.Color.WHITE)
                    val paint = AndroidPaint().apply {
                        color = android.graphics.Color.parseColor("#0B3D2E")
                        strokeWidth = 6f
                        style = AndroidPaint.Style.STROKE
                        strokeCap = AndroidPaint.Cap.ROUND
                        strokeJoin = AndroidPaint.Join.ROUND
                        isAntiAlias = true
                    }
                    strokes.forEach { pts ->
                        if (pts.size > 1) {
                            val p = AndroidPath().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) {
                                    lineTo(pts[i].x, pts[i].y)
                                }
                            }
                            androidCanvas.drawPath(p, paint)
                        }
                    }
                    onSaveBitmap(bmp)
                },
                modifier = Modifier.testTag("save_signature_button")
            ) {
                Text(strings.saveSignature)
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        strokes.clear()
                        currentStroke = emptyList()
                    }
                ) {
                    Text(strings.clearSignature)
                }
                TextButton(onClick = onDismiss) {
                    Text(strings.cancel)
                }
            }
        }
    )
}

private data class CreatedSaleDialogData(
    val file: java.io.File,
    val sale: SaleEntity,
    val cust: CustomerEntity
)
