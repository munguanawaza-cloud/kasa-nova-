package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.InstallmentPaymentOutcome
import com.example.data.local.CurrencyCode
import com.example.data.local.SaleEntity
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.ui.theme.UsdEmeraldContainer
import com.example.utils.PdfGenerator
import com.example.utils.TimeUtils
import kotlinx.coroutines.launch

@Composable
fun CollectionsScreen(
    state: KasaUiState,
    onReceivePayment: (
        sale: SaleEntity,
        amount: Double,
        channel: com.example.data.local.PaymentChannel,
        onSuccess: (InstallmentPaymentOutcome) -> Unit,
        onError: (String) -> Unit
    ) -> Unit
) {
    val strings = LocalKasaStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var payingSale by remember { mutableStateOf<SaleEntity?>(null) }
    var selectedZone by remember { mutableStateOf<String?>(null) }

    val availableZones = remember(state.activeInstallments, state.customers) {
        state.activeInstallments
            .mapNotNull { sale ->
                val cust = state.customers.find { it.id == sale.customerId }
                cust?.address?.let { com.example.utils.OperationalAnalytics.extractCustomerZone(it) }
            }
            .distinct()
            .sorted()
    }

    val filteredInstallments = remember(state.activeInstallments, state.customers, selectedZone) {
        val base = if (selectedZone == null) {
            state.activeInstallments
        } else {
            state.activeInstallments.filter { sale ->
                val cust = state.customers.find { it.id == sale.customerId }
                val z = cust?.address?.let { com.example.utils.OperationalAnalytics.extractCustomerZone(it) } ?: "Autre"
                z == selectedZone
            }
        }
        base.sortedBy { sale ->
            val cust = state.customers.find { it.id == sale.customerId }
            cust?.address?.let { com.example.utils.OperationalAnalytics.extractCustomerZone(it) } ?: "ZZZ"
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = strings.collectionsTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
        }

        if (availableZones.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedZone == null,
                        onClick = { selectedZone = null },
                        label = { Text("Toutes (${state.activeInstallments.size})") },
                        modifier = Modifier.testTag("zone_chip_all")
                    )
                    availableZones.forEach { zone ->
                        val count = state.activeInstallments.count { sale ->
                            val cust = state.customers.find { it.id == sale.customerId }
                            val z = cust?.address?.let { com.example.utils.OperationalAnalytics.extractCustomerZone(it) } ?: "Autre"
                            z == zone
                        }
                        FilterChip(
                            selected = selectedZone == zone,
                            onClick = { selectedZone = if (selectedZone == zone) null else zone },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null
                                )
                            },
                            label = { Text("$zone ($count)") },
                            modifier = Modifier.testTag("zone_chip_$zone")
                        )
                    }
                }
            }
        }

        if (filteredInstallments.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text(
                        text = strings.noActiveInstallments,
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        } else {
            items(filteredInstallments, key = { it.id }) { sale ->
                val now = TimeUtils.nowMillis()
                val earlyBirdEligible = TimeUtils.isEarlyBirdEligible(now, sale.dueDate)
                val isOverdue = TimeUtils.isOverdue(sale.dueDate, now)
                val customer = state.customers.find { it.id == sale.customerId }
                val zoneLabel = customer?.address?.let {
                    com.example.utils.OperationalAnalytics.extractCustomerZone(it)
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("collection_card_${sale.id}")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sale.customerName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${sale.productName} × ${sale.quantity}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!zoneLabel.isNullOrBlank()) {
                                    Text(
                                        text = "Zone: $zoneLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SovereignGold,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            CurrencyBadge(sale.currency)
                        }

                        if (sale.dueDate > 0L) {
                            Text(
                                text = "Échéance / Due: ${TimeUtils.formatDateOnly(sale.dueDate)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isOverdue) OverdueCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (earlyBirdEligible) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(UsdEmeraldContainer)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = strings.earlyBirdDiscountBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = UsdEmerald,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Payé: ${formatCurrency(sale.paidAmount, sale.currency)}")
                            Text(
                                text = "Reste: ${formatCurrency(sale.remainingAmount, sale.currency)}",
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { payingSale = sale },
                                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("receive_payment_button_${sale.id}")
                            ) {
                                Icon(Icons.Filled.Payments, contentDescription = strings.receivePayment)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.receivePayment)
                            }

                            OutlinedButton(
                                onClick = {
                                    val targetPhone = customer?.phone?.ifBlank { "+243 992 120 772" }
                                        ?: "+243 992 120 772"
                                    val waMsg = PdfGenerator.formatInvoiceWhatsAppMessage(sale, customer)
                                    openWhatsAppMessage(context, targetPhone, waMsg)
                                },
                                modifier = Modifier.testTag("whatsapp_receipt_button_${sale.id}")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = strings.sendWhatsAppReceipt)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("WA")
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            val file = PdfGenerator.generateSaleInvoicePdfFile(context, sale, customer)
                                            PdfGenerator.sharePdf(context, file, "Facture KASA NOVA #KN-${sale.id}")
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("pdf_receipt_button_${sale.id}")
                            ) {
                                Icon(Icons.Filled.PictureAsPdf, contentDescription = strings.sharePdfInvoice)
                            }
                        }
                    }
                }
            }
        }
    }

    var confirmedReceiptDialog by remember { mutableStateOf<ReceiptDialogData?>(null) }

    if (payingSale != null) {
        val target = payingSale!!
        val customer = state.customers.find { it.id == target.customerId }
        ReceivePaymentDialog(
            sale = target,
            onDismiss = { payingSale = null },
            onConfirm = { amount, channel, methodLabel ->
                val balanceBefore = target.remainingAmount
                onReceivePayment(
                    target,
                    amount,
                    channel,
                    { outcome ->
                        payingSale = null
                        val payment = outcome.createdPayment ?: com.example.data.local.PaymentEntity(
                            saleId = target.id,
                            customerName = target.customerName,
                            amount = outcome.netCashPaid,
                            discountApplied = outcome.discountApplied,
                            currency = target.currency,
                            paymentDate = System.currentTimeMillis(),
                            dayKey = ""
                        )
                        runCatching {
                            val receiptFile = PdfGenerator.generatePaymentReceiptPdf(
                                context = context,
                                payment = payment,
                                sale = target,
                                customer = customer,
                                balanceBefore = balanceBefore,
                                balanceAfter = outcome.updatedSale.remainingAmount,
                                paymentMethod = methodLabel
                            )
                            val waText = PdfGenerator.formatPaymentReceiptWhatsAppMessage(
                                payment = payment,
                                sale = target,
                                customer = customer,
                                balanceBefore = balanceBefore,
                                balanceAfter = outcome.updatedSale.remainingAmount,
                                paymentMethod = methodLabel
                            )
                            confirmedReceiptDialog = ReceiptDialogData(
                                receiptFile = receiptFile,
                                whatsappMessage = waText,
                                customerPhone = customer?.phone?.ifBlank { "+243 992 120 772" } ?: "+243 992 120 772",
                                paymentId = payment.id,
                                amount = outcome.netCashPaid,
                                currency = target.currency,
                                remaining = outcome.updatedSale.remainingAmount
                            )
                        }
                    },
                    { /* error handled in viewmodel banner */ }
                )
            }
        )
    }

    if (confirmedReceiptDialog != null) {
        val data = confirmedReceiptDialog!!
        AlertDialog(
            onDismissRequest = { confirmedReceiptDialog = null },
            title = {
                Text(
                    text = "Encaissement Réussi · Reçu #REC-${data.paymentId}",
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Montant Encaissé: ${formatCurrency(data.amount, data.currency)}", fontWeight = FontWeight.Bold, color = UsdEmerald)
                    Text("Nouveau Reste à Payer: ${formatCurrency(data.remaining, data.currency)}", fontWeight = FontWeight.SemiBold)
                    Text("Le reçu PDF officiel a été généré avec QR code de vérification.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            openWhatsAppMessage(context, data.customerPhone, data.whatsappMessage)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald)
                    ) {
                        Text("WhatsApp Reçu")
                    }
                    Button(
                        onClick = {
                            PdfGenerator.sharePdf(context, data.receiptFile, "Reçu de Paiement KASA NOVA #REC-${data.paymentId}")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
                    ) {
                        Text("Partager PDF")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmedReceiptDialog = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

private data class ReceiptDialogData(
    val receiptFile: java.io.File,
    val whatsappMessage: String,
    val customerPhone: String,
    val paymentId: Long,
    val amount: Double,
    val currency: String,
    val remaining: Double
)

@Composable
private fun ReceivePaymentDialog(
    sale: SaleEntity,
    onDismiss: () -> Unit,
    onConfirm: (Double, com.example.data.local.PaymentChannel, String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var amountText by remember { mutableStateOf(sale.remainingAmount.toString()) }
    val requestedAmount = (amountText.toDoubleOrNull() ?: 0.0).coerceIn(0.0, sale.remainingAmount)
    val earlyBird = TimeUtils.isEarlyBirdEligible(TimeUtils.nowMillis(), sale.dueDate)
    val discount = if (earlyBird) requestedAmount * 0.05 else 0.0
    val netPayable = (requestedAmount - discount).coerceAtLeast(0.0)

    val methods = listOf(
        "Espèces / Cash" to (if (sale.currency == CurrencyCode.USD) com.example.data.local.PaymentChannel.CASH_USD else com.example.data.local.PaymentChannel.CASH_CDF),
        "M-Pesa" to com.example.data.local.PaymentChannel.MOBILE_MONEY,
        "Orange Money" to com.example.data.local.PaymentChannel.MOBILE_MONEY,
        "Airtel Money" to com.example.data.local.PaymentChannel.MOBILE_MONEY,
        "Banque / Virement" to com.example.data.local.PaymentChannel.BANK_TRANSFER
    )
    var selectedMethodIdx by remember { mutableStateOf(0) }

    // Funds distribution calculation for USD
    val isUsd = sale.currency == CurrencyCode.USD
    val fundsDistribution = remember(requestedAmount, isUsd) {
        if (!isUsd || requestedAmount <= 0.0) null
        else {
            val margin = requestedAmount * 0.35 // estimated gross margin proportion
            val repurchase = requestedAmount - margin
            mapOf(
                "Réachat Stock" to repurchase,
                "Opérations (40%)" to margin * 0.40,
                "Urgence (20%)" to margin * 0.20,
                "Marketing (20%)" to margin * 0.20,
                "Salaire Propriétaire (20%)" to margin * 0.20
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${strings.receivePayment} · ${sale.customerName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("${strings.paymentAmount} (${sale.currency})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("payment_amount_input")
                )

                Text("Mode de Paiement :", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    methods.forEachIndexed { idx, (label, _) ->
                        FilterChip(
                            selected = selectedMethodIdx == idx,
                            onClick = { selectedMethodIdx = idx },
                            label = { Text(label) }
                        )
                    }
                }

                if (earlyBird && requestedAmount > 0.0) {
                    Text(
                        text = "${strings.earlyBirdDiscountBadge}\n-${formatCurrency(discount, sale.currency)} → Net: ${formatCurrency(netPayable, sale.currency)}",
                        color = UsdEmerald,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (fundsDistribution != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Ventilation Prévisionnelle des Fonds (USD) :", style = MaterialTheme.typography.labelSmall, color = SovereignGold, fontWeight = FontWeight.Bold)
                            fundsDistribution.forEach { (category, amt) ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(category, style = MaterialTheme.typography.bodySmall)
                                    Text(formatUsd(amt), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (amt > 0.0) {
                        val (methodLabel, channel) = methods[selectedMethodIdx]
                        onConfirm(amt, channel, methodLabel)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier.testTag("confirm_payment_button")
            ) {
                Text(strings.confirmPayment)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
