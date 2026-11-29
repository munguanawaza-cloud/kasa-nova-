package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.TransactionEntity
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.LedgerCsvExporter
import kotlinx.coroutines.launch

@Composable
fun LedgerCsvExportDialog(
    transactions: List<TransactionEntity>,
    cashBalanceUsd: Double,
    cashBalanceCdf: Double,
    totalSalesUsd: Double,
    totalExpensesUsd: Double,
    totalSalesCdf: Double,
    totalExpensesCdf: Double,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onExported: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val csvContent = remember(
        transactions,
        cashBalanceUsd,
        cashBalanceCdf,
        totalSalesUsd,
        totalExpensesUsd,
        totalSalesCdf,
        totalExpensesCdf
    ) {
        LedgerCsvExporter.buildLedgerCsvContent(
            transactions = transactions,
            cashBalanceUsd = cashBalanceUsd,
            cashBalanceCdf = cashBalanceCdf,
            totalSalesUsd = totalSalesUsd,
            totalExpensesUsd = totalExpensesUsd,
            totalSalesCdf = totalSalesCdf,
            totalExpensesCdf = totalExpensesCdf
        )
    }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isWorking = true
        errorMessage = null
        scope.launch {
            val result = LedgerCsvExporter.exportLedgerToUri(context, uri, csvContent)
            isWorking = false
            result.fold(
                onSuccess = {
                    val msg = if (isArabic) {
                        "تم حفظ تقرير دفتر الحسابات (${transactions.size} عملية) في ذاكرة الجهاز"
                    } else {
                        "Rapport comptable CSV enregistré (${transactions.size} opérations)"
                    }
                    onExported(msg)
                    onDismiss()
                },
                onFailure = { err ->
                    errorMessage = err.localizedMessage ?: "CSV export error"
                }
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.TableChart, contentDescription = null, tint = SovereignGold)
                Text(
                    text = if (isArabic) {
                        "تصدير دفتر الحسابات (CSV)"
                    } else {
                        "Exporter le Grand Livre (CSV)"
                    },
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isArabic) {
                        "تقرير محاسبي لمجموعة حمادة (USD & CDF منفصلان) · عدد المعاملات: ${transactions.size}"
                    } else {
                        "Rapport comptable Hamada Group (USD & CDF séparés) · Opérations : ${transactions.size}"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage ?: "",
                        color = OverdueCrimson,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (isWorking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(if (isArabic) "جاري تصدير ملف CSV..." else "Exportation CSV en cours...")
                    }
                }

                Button(
                    onClick = { saveCsvLauncher.launch(LedgerCsvExporter.suggestedFileName()) },
                    enabled = !isWorking,
                    colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_csv_save_device_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (isArabic) {
                            "حفظ ملف .csv في ذاكرة الجهاز"
                        } else {
                            "Enregistrer (.csv) sur l'appareil"
                        }
                    )
                }

                OutlinedButton(
                    onClick = {
                        isWorking = true
                        errorMessage = null
                        scope.launch {
                            val res = LedgerCsvExporter.prepareShareLedgerCsvUri(context, csvContent)
                            isWorking = false
                            res.fold(
                                onSuccess = { uri ->
                                    val shareIntent = Intent.createChooser(
                                        LedgerCsvExporter.buildShareCsvIntent(uri),
                                        "Export Hamada Group Ledger CSV"
                                    )
                                    runCatching { context.startActivity(shareIntent) }
                                    val msg = if (isArabic) {
                                        "تم تجهيز تقرير CSV المحاسبي (${transactions.size} عملية)"
                                    } else {
                                        "Rapport CSV prêt (${transactions.size} opérations)"
                                    }
                                    onExported(msg)
                                    onDismiss()
                                },
                                onFailure = { err ->
                                    errorMessage = err.localizedMessage ?: "Share error"
                                }
                            )
                        }
                    },
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_csv_share_button")
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, tint = UsdEmerald, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isArabic) {
                            "مشاركة .csv (Excel / Drive / بريد)"
                        } else {
                            "Partager (.csv) via Excel / Drive / Email"
                        },
                        color = UsdEmerald
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("ledger_csv_close_button")
            ) {
                Text(if (isArabic) "إغلاق" else "Fermer")
            }
        }
    )
}
