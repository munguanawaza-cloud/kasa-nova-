package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerEntity
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.KasaReportType
import com.example.utils.KasaReportsGenerator
import com.example.utils.TimeUtils
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsCenterDialog(
    state: KasaUiState,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val strings = LocalKasaStrings.current
    var selectedCustomer by remember { mutableStateOf<CustomerEntity?>(state.customers.firstOrNull()) }
    var custExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.reportsCenterTitle,
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.customers.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = custExpanded,
                        onExpandedChange = { custExpanded = !custExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = selectedCustomer?.name ?: strings.selectCustomer,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(if (isArabic) "العميل (لكشف الحساب)" else "Client (Relevé Client)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = custExpanded) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                                .testTag("report_customer_selector")
                        )
                        ExposedDropdownMenu(
                            expanded = custExpanded,
                            onDismissRequest = { custExpanded = false }
                        ) {
                            state.customers.forEach { customer ->
                                DropdownMenuItem(
                                    text = { Text("${customer.name} (${customer.phone})") },
                                    onClick = {
                                        selectedCustomer = customer
                                        custExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(KasaReportType.entries, key = { it.id }) { reportType ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isArabic) reportType.titleAr else reportType.titleFr,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val pdf = KasaReportsGenerator.generateReportPdf(
                                                    context = context,
                                                    type = reportType,
                                                    state = state,
                                                    selectedCustomer = selectedCustomer,
                                                    isArabic = isArabic
                                                )
                                                KasaReportsGenerator.shareFile(
                                                    context = context,
                                                    file = pdf,
                                                    mimeType = "application/pdf",
                                                    title = if (isArabic) reportType.titleAr else reportType.titleFr
                                                )
                                            }.onFailure { err ->
                                                onMessage(err.localizedMessage ?: "PDF error")
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("report_pdf_${reportType.id}")
                                    ) {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = SovereignGold, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("PDF A4", color = SovereignGold, style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val csv = KasaReportsGenerator.generateReportCsvFile(
                                                    context = context,
                                                    type = reportType,
                                                    state = state,
                                                    selectedCustomer = selectedCustomer
                                                )
                                                KasaReportsGenerator.shareFile(
                                                    context = context,
                                                    file = csv,
                                                    mimeType = "text/csv",
                                                    title = "${reportType.titleFr} (CSV)"
                                                )
                                            }.onFailure { err ->
                                                onMessage(err.localizedMessage ?: "CSV error")
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("report_csv_${reportType.id}")
                                    ) {
                                        Icon(Icons.Filled.TableChart, contentDescription = null, tint = UsdEmerald, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("CSV", color = UsdEmerald, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@Composable
fun CurrencyExchangeDialog(
    state: KasaUiState,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (fromCurrency: String, fromAmount: Double, rate: Double, note: String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var fromCurrency by remember { mutableStateOf(CurrencyCode.USD) }
    var amountText by remember { mutableStateOf("") }
    var rateText by remember { mutableStateOf("2850") }
    var note by remember { mutableStateOf("") }

    val fromAmt = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val rate = rateText.replace(',', '.').toDoubleOrNull() ?: 0.0
    val toCurrency = if (fromCurrency == CurrencyCode.USD) CurrencyCode.CDF else CurrencyCode.USD
    val converted = if (fromAmt > 0.0 && rate > 0.0) {
        if (fromCurrency == CurrencyCode.USD) fromAmt * rate else fromAmt / rate
    } else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.CurrencyExchange, contentDescription = null, tint = SovereignGold)
                Text(strings.fxExchangeTitle, color = SovereignGold, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isArabic) {
                        "عملية صرف يدوية موثقة تفصل خصم المصدر وإيداع الوجهة بدقة."
                    } else {
                        "Conversion manuelle explicite enregistrée dans les deux livres USD & CDF."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(CurrencyCode.USD to "USD → CDF", CurrencyCode.CDF to "CDF → USD").forEach { (code, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { fromCurrency = code }
                                .padding(end = 6.dp)
                        ) {
                            RadioButton(selected = fromCurrency == code, onClick = { fromCurrency = code })
                            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(if (isArabic) "المبلغ المصروف ($fromCurrency)" else "Montant source ($fromCurrency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fx_from_amount_input")
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text(if (isArabic) "سعر الصرف (1 USD = ? CDF)" else "Taux manuel (1 USD = ? CDF)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fx_rate_input")
                )
                if (converted > 0.0) {
                    Text(
                        text = if (toCurrency == CurrencyCode.CDF) {
                            "→ ${String.format(Locale.US, "%,.0f CDF", converted)}"
                        } else {
                            "→ $${String.format(Locale.US, "%.2f USD", converted)}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (toCurrency == CurrencyCode.USD) UsdEmerald else CdfCobalt,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (isArabic) "ملاحظة (اختياري)" else "Note / Bureau de change") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.currencyExchanges.isNotEmpty()) {
                    Text(
                        text = if (isArabic) "آخر عمليات الصرف (${state.currencyExchanges.size})" else "Derniers changes (${state.currencyExchanges.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = SovereignGold,
                        fontWeight = FontWeight.Bold
                    )
                    state.currencyExchanges.take(3).forEach { fx ->
                        Text(
                            text = "${fx.fromAmount} ${fx.fromCurrency} → ${String.format(Locale.US, "%.2f", fx.toAmount)} ${fx.toCurrency} (@${fx.rate})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (fromAmt > 0.0 && rate > 0.0) {
                        onSubmit(fromCurrency, fromAmt, rate, note)
                    }
                },
                enabled = fromAmt > 0.0 && rate > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier.testTag("fx_confirm_button")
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
fun DiagnosticsLogsDialog(
    state: KasaUiState,
    isArabic: Boolean,
    onRefreshLogs: () -> Unit,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalKasaStrings.current
    val scroll = rememberScrollState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.BugReport, contentDescription = null, tint = SovereignGold)
                Text(strings.diagnosticsTitle, color = SovereignGold, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val roleText = when {
                    !state.isCloudSignedIn -> "LOCAL"
                    state.userClaims?.isOwner == true -> "OWNER"
                    state.userClaims?.isAgent == true -> "AGENT"
                    else -> "PENDING"
                }
                Text(
                    text = if (isArabic) {
                        "الحساب: $roleText | Firebase: ${if (state.isFirebaseAvailable) "متاح" else "غير متاح"} | غير متزامن: ${state.unsyncedCount}"
                    } else {
                        "Rôle: $roleText | Firebase: ${if (state.isFirebaseAvailable) "OK" else "N/A"} | Non-sync: ${state.unsyncedCount}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (state.lastSyncAtMillis > 0L) {
                    Text(
                        text = if (isArabic) {
                            "آخر مزامنة: ${TimeUtils.formatDateTime(state.lastSyncAtMillis)}"
                        } else {
                            "Dernière sync : ${TimeUtils.formatDateTime(state.lastSyncAtMillis)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = UsdEmerald
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefreshLogs) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "تحديث" else "Actualiser", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = onClearLogs) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = OverdueCrimson, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "مسح" else "Vider", color = OverdueCrimson, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .horizontalScroll(scroll)
                        .padding(8.dp)
                ) {
                    Text(
                        text = state.errorLogsPreview.ifBlank {
                            if (isArabic) "لا توجد أخطاء مسجلة حالياً." else "Aucune erreur journalisée."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
