package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Dataset
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.data.local.CurrencyCode
import com.example.data.local.CustomerSource
import com.example.data.local.ExpenseCategory
import com.example.data.sync.CashDropRecord
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.UsdEmerald
import com.example.utils.BiometricHelper
import com.example.utils.KasaSqliteDbTarget

@Composable
fun OwnerDashboardScreen(
    state: KasaUiState,
    onSyncNow: () -> Unit,
    onSeedSampleData: () -> Unit,
    onAddExpense: (String, Double, String, String, String, String, String) -> Unit,
    onConfirmCashDropOtp: (CashDropRecord, String) -> Unit,
    onNavigateInventory: () -> Unit,
    onNavigateCrm: () -> Unit,
    onNavigateNewSale: () -> Unit,
    onNavigateCollections: () -> Unit,
    onNavigateCashVault: () -> Unit,
    onNavigateChat: () -> Unit,
    onNavigateAi: () -> Unit,
    onNavigateCashFlow: () -> Unit = {},
    onNavigateLeadFinder: () -> Unit = {},
    onNavigateAuth: () -> Unit = {},
    onNavigateScanReport: () -> Unit = {},
    onNavigateFleet: () -> Unit = {},
    onNavigateReminders: () -> Unit = {},
    onNavigateWaitingList: () -> Unit = {},
    onToggleWorkShift: () -> Unit = {},
    onRecordExchange: (String, Double, Double, String) -> Unit = { _, _, _, _ -> },
    onRefreshErrorLogs: () -> Unit = {},
    onClearErrorLogs: () -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    val strings = LocalKasaStrings.current
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isAgentLocked = state.isOwnerActionRestricted

    var showExpenseDialog by remember { mutableStateOf(false) }
    var showSqliteExportDialog by remember { mutableStateOf(false) }
    var showReportsDialog by remember { mutableStateOf(false) }
    var showFxDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    val otpInputs = remember { mutableStateMapOf<String, String>() }
    val pendingDrops = state.cashDrops.filter { it.status.equals("pending", ignoreCase = true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand Hero Banner
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_kolwezi_hero),
                        contentDescription = strings.brandTagline,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xEB0D1714),
                                        Color(0xC2111D19),
                                        Color(0x520D1714)
                                    )
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_kasa_nova_logo),
                            contentDescription = strings.appTitle,
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.5.dp, SovereignGold, RoundedCornerShape(14.dp))
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.dashboardTitle,
                                style = MaterialTheme.typography.headlineMedium,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = strings.brandTagline,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimaryDark
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = when {
                                    state.isSyncing -> "${strings.modeSyncing} · ${state.unsyncedCount} pending"
                                    state.isFirebaseAvailable && (state.isCloudSignedIn) && state.isOnline -> "${strings.modeCloudSynced} · ${state.unsyncedCount} pending"
                                    else -> "${strings.modeLocalOnly} · ${state.unsyncedCount} pending"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isFirebaseAvailable && state.isCloudSignedIn && state.isOnline) UsdEmerald else PromiseAmber
                            )
                        }
                    }
                }
            }
        }

        // Strict Currency Separation Notice
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = strings.strictCurrencyRule,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        // Dual Currency KPI Grid (2 rows x 2 cards)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DualCurrencyStatCard(
                    title = strings.statsSales,
                    usdValue = state.todaySalesUsd,
                    cdfValue = state.todaySalesCdf,
                    accentColor = SovereignGold,
                    modifier = Modifier.weight(1f)
                )
                DualCurrencyStatCard(
                    title = strings.statsCollections,
                    usdValue = state.todayCollectionsUsd,
                    cdfValue = state.todayCollectionsCdf,
                    accentColor = UsdEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DualCurrencyStatCard(
                    title = strings.statsOverdue,
                    usdValue = state.overdueUsd,
                    cdfValue = state.overdueCdf,
                    accentColor = OverdueCrimson,
                    modifier = Modifier.weight(1f)
                )
                DualCurrencyStatCard(
                    title = strings.statsProfit,
                    usdValue = state.netProfitUsd,
                    cdfValue = state.netProfitCdf,
                    accentColor = UsdEmerald,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Financial Management Accounting Summary Card (USD & CDF strictly separated)
        item {
            val fs = state.financialSummary
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.4f)),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.testTag("financial_accounting_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.AccountBalance, contentDescription = null, tint = SovereignGold, modifier = Modifier.size(18.dp))
                        Text(
                            text = strings.financialSummaryTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("USD ($)", style = MaterialTheme.typography.labelSmall, color = UsdEmerald, fontWeight = FontWeight.Bold)
                            Text("CA: ${formatUsd(fs.grossSalesUsd)} | Enc: ${formatUsd(fs.collectionsUsd)}", style = MaterialTheme.typography.labelSmall)
                            Text("COGS: ${formatUsd(fs.cogsUsd)} | Marge: ${formatUsd(fs.grossProfitUsd)}", style = MaterialTheme.typography.labelSmall)
                            Text("Dépenses: ${formatUsd(fs.totalExpensesUsd)}", style = MaterialTheme.typography.labelSmall)
                            Text("Net: ${formatUsd(fs.netProfitUsd)} | Caisse: ${formatUsd(fs.expectedCashUsd)}", style = MaterialTheme.typography.labelSmall, color = SovereignGold, fontWeight = FontWeight.Bold)
                            Text("Clients: ${formatUsd(fs.activeDebtsUsd)} | Fourn.: ${formatUsd(fs.supplierDebtsUsd)}", style = MaterialTheme.typography.labelSmall)
                            Text("Stock Coût: ${formatUsd(fs.stockCostValueUsd)} → ${formatUsd(fs.stockRetailValueUsd)}", style = MaterialTheme.typography.labelSmall)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("CDF (FC)", style = MaterialTheme.typography.labelSmall, color = CdfCobalt, fontWeight = FontWeight.Bold)
                            Text("CA: ${formatCdf(fs.grossSalesCdf)}", style = MaterialTheme.typography.labelSmall)
                            Text("Enc: ${formatCdf(fs.collectionsCdf)}", style = MaterialTheme.typography.labelSmall)
                            Text("COGS: ${formatCdf(fs.cogsCdf)} | Net: ${formatCdf(fs.netProfitCdf)}", style = MaterialTheme.typography.labelSmall, color = SovereignGold, fontWeight = FontWeight.Bold)
                            Text("Caisse: ${formatCdf(fs.expectedCashCdf)}", style = MaterialTheme.typography.labelSmall)
                            Text("Clients: ${formatCdf(fs.activeDebtsCdf)} | Fourn.: ${formatCdf(fs.supplierDebtsCdf)}", style = MaterialTheme.typography.labelSmall)
                            Text("Stock Coût: ${formatCdf(fs.stockCostValueCdf)}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 90-Day Master Financial Target: $5,000 Cash in Hand
        item {
            val actualUsdCash = if (state.financialSummary.expectedCashUsd != 0.0) {
                state.financialSummary.expectedCashUsd
            } else {
                state.todayCollectionsUsd
            }
            FinancialMasterTargetCard(
                currentCashUsd = actualUsdCash,
                currentCashCdf = state.financialSummary.expectedCashCdf,
                stockCostValueUsd = state.financialSummary.stockCostValueUsd,
                activeReceivablesUsd = state.financialSummary.activeDebtsUsd
            )
        }

        // $50 USD Daily Net Profit Target & AI Coach Progress Card
        item {
            val targetUsd = 50.0
            val progressFraction = (state.netProfitUsd / targetUsd).toFloat().coerceIn(0f, 1f)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    SovereignGold.copy(alpha = 0.4f)
                ),
                shape = MaterialTheme.shapes.medium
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
                            text = strings.dailyTargetTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${formatUsd(state.netProfitUsd)} / $50",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.netProfitUsd >= targetUsd) UsdEmerald else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (state.netProfitUsd >= targetUsd) UsdEmerald else SovereignGold,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onNavigateAi,
                            modifier = Modifier.testTag("dashboard_ai_coach_button")
                        ) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                contentDescription = strings.moduleAiAssistant,
                                modifier = Modifier.size(16.dp),
                                tint = SovereignGold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.aiModeDailyTarget, color = SovereignGold)
                        }
                    }
                }
            }
        }

        // Working Hours, Contribution Margin & Hourly Margin Card
        item {
            val metrics = remember(
                state.sales,
                state.expenses,
                state.todayWorkedHours
            ) {
                com.example.utils.OperationalAnalytics.computeContributionMetrics(
                    sales = state.sales,
                    expenses = state.expenses,
                    dayKey = com.example.utils.TimeUtils.todayKey(),
                    workedHours = state.todayWorkedHours
                )
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (state.isShiftActive) UsdEmerald.copy(alpha = 0.6f) else SovereignGold.copy(alpha = 0.35f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.testTag("shift_margin_card")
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = "Working Hours",
                                tint = if (state.isShiftActive) UsdEmerald else SovereignGold,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = if (isArabic) "ساعات العمل وهامش المساهمة" else "Heures & Marge de Contribution",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SovereignGold,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isArabic) {
                                        "ساعات اليوم: ${String.format(java.util.Locale.US, "%.2f", metrics.workedHours)} ساعة"
                                    } else {
                                        "Heures aujourd'hui : ${String.format(java.util.Locale.US, "%.2f", metrics.workedHours)} h"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = onToggleWorkShift,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isShiftActive) OverdueCrimson else UsdEmerald
                            ),
                            modifier = Modifier.testTag("toggle_work_shift_button")
                        ) {
                            Icon(
                                imageVector = if (state.isShiftActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (state.isShiftActive) {
                                    if (isArabic) "إنهاء الدوام" else "Sortie"
                                } else {
                                    if (isArabic) "بدء الدوام" else "Entrée"
                                },
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "USD ($)",
                                style = MaterialTheme.typography.labelSmall,
                                color = UsdEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isArabic) "هامش المساهمة: ${formatUsd(metrics.contributionMarginUsd)}" else "Contribution : ${formatUsd(metrics.contributionMarginUsd)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isArabic) "هامش الساعة: ${formatUsd(metrics.hourlyMarginUsd)}/س" else "Marge/h : ${formatUsd(metrics.hourlyMarginUsd)}/h",
                                style = MaterialTheme.typography.labelSmall,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "CDF (FC)",
                                style = MaterialTheme.typography.labelSmall,
                                color = CdfCobalt,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isArabic) "هامش المساهمة: ${formatCdf(metrics.contributionMarginCdf)}" else "Contribution : ${formatCdf(metrics.contributionMarginCdf)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isArabic) "هامش الساعة: ${formatCdf(metrics.hourlyMarginCdf)}/س" else "Marge/h : ${formatCdf(metrics.hourlyMarginCdf)}/h",
                                style = MaterialTheme.typography.labelSmall,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Quick Operational Actions Row (Cloud Sync, Expense, Sample Data)
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSyncNow,
                        enabled = !state.isSyncing,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_cloud_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = if (state.unsyncedCount == 0) Icons.Filled.CloudDone else Icons.Filled.CloudSync,
                                contentDescription = strings.syncNow,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.syncNow, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showExpenseDialog = true },
                        modifier = Modifier.testTag("add_expense_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = strings.addExpense,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.addExpense, maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showReportsDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_reports_center_button")
                    ) {
                        Icon(Icons.Filled.Assessment, contentDescription = strings.reportsCenterTitle, tint = SovereignGold, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "التقارير (9)" else "Rapports (9)", color = SovereignGold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showFxDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_fx_exchange_button")
                    ) {
                        Icon(Icons.Filled.CurrencyExchange, contentDescription = strings.fxExchangeTitle, tint = UsdEmerald, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "صرف العملة" else "Change FX", color = UsdEmerald, maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showSqliteExportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_sqlite_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Storage,
                            contentDescription = "Export SQLite DB",
                            tint = SovereignGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isArabic) "SQLite .db" else "SQLite (.db)",
                            color = SovereignGold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onRefreshErrorLogs()
                            showDiagnosticsDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_diagnostics_button")
                    ) {
                        Icon(Icons.Filled.BugReport, contentDescription = strings.diagnosticsTitle, tint = CdfCobalt, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "التشخيص" else "Logs / Sync", color = CdfCobalt, maxLines = 1)
                    }
                }
                if (state.products.isEmpty() && state.customers.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onSeedSampleData,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("load_sample_data_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Dataset,
                            contentDescription = strings.loadSampleData,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.loadSampleData)
                    }
                }
            }
        }

        // 8-Module Navigation Grid (Inventory, CRM, New Sale, Collections, Cash Vault, Map, Chat, AI)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = strings.moduleNewSale,
                        icon = Icons.Filled.AddShoppingCart,
                        accent = SovereignGold,
                        tag = "tile_new_sale",
                        onClick = onNavigateNewSale,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = strings.moduleInventory,
                        badge = if (state.lowStockCount > 0) "${state.lowStockCount}!" else null,
                        icon = Icons.Filled.Inventory2,
                        accent = if (state.lowStockCount > 0) OverdueCrimson else UsdEmerald,
                        tag = "tile_inventory",
                        onClick = onNavigateInventory,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = strings.moduleCollections,
                        badge = state.activeInstallments.size.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.Payments,
                        accent = PromiseAmber,
                        tag = "tile_collections",
                        onClick = onNavigateCollections,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = strings.moduleCrm,
                        badge = state.customers.size.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.People,
                        accent = CdfCobalt,
                        tag = "tile_crm",
                        onClick = onNavigateCrm,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = strings.moduleCashVault,
                        badge = pendingDrops.size.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.Lock,
                        accent = SovereignGold,
                        tag = "tile_cash_vault",
                        onClick = onNavigateCashVault,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = "Cash on Hand · السيولة (Room)",
                        icon = Icons.Filled.Payments,
                        accent = UsdEmerald,
                        tag = "tile_cash_flow",
                        onClick = onNavigateCashFlow,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = strings.moduleChat,
                        icon = Icons.AutoMirrored.Filled.Chat,
                        accent = CdfCobalt,
                        tag = "tile_chat",
                        onClick = onNavigateChat,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = strings.moduleAiAssistant,
                        icon = Icons.Filled.AutoAwesome,
                        accent = SovereignGold,
                        tag = "tile_ai",
                        onClick = onNavigateAi,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = "AI Lead Finder · البحث عن زبائن",
                        icon = Icons.Filled.PersonSearch,
                        accent = SovereignGold,
                        tag = "tile_lead_finder",
                        onClick = onNavigateLeadFinder,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = if (isArabic) "الحساب والمزامنة السحابية" else "Cloud Auth · Sync",
                        icon = Icons.Filled.VerifiedUser,
                        accent = UsdEmerald,
                        tag = "tile_auth",
                        onClick = onNavigateAuth,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = if (isArabic) {
                            "مسح فواتير المبيعات (AI Scan)"
                        } else {
                            "Scan Rapport Papier"
                        },
                        icon = Icons.Filled.DocumentScanner,
                        accent = SovereignGold,
                        tag = "tile_scan_report",
                        onClick = onNavigateScanReport,
                        modifier = Modifier.weight(1f)
                    )
                    val activeTripsCount = state.fleetTrips.count {
                        it.status == com.example.data.local.FleetTripStatus.ACTIVE
                    }
                    DashboardModuleTile(
                        title = strings.moduleFleetTracking,
                        badge = activeTripsCount.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.GpsFixed,
                        accent = if (activeTripsCount > 0) UsdEmerald else CdfCobalt,
                        tag = "tile_fleet_tracking",
                        onClick = onNavigateFleet,
                        modifier = Modifier.weight(1f)
                    )
                }
                val pendingRemindersCount = state.installmentReminders.count {
                    it.status == com.example.data.local.ReminderDispatchStatus.PENDING_MANUAL ||
                        it.status == com.example.data.local.ReminderDispatchStatus.FAILED
                }
                val pendingAccessCount = state.accessRequests.count {
                    it.status.equals(com.example.data.sync.AccessRequestStatus.PENDING, ignoreCase = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardModuleTile(
                        title = strings.moduleReminders,
                        badge = pendingRemindersCount.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.Schedule,
                        accent = if (pendingRemindersCount > 0) PromiseAmber else UsdEmerald,
                        tag = "tile_reminders",
                        onClick = onNavigateReminders,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardModuleTile(
                        title = strings.moduleWaitingList,
                        badge = pendingAccessCount.takeIf { it > 0 }?.toString(),
                        icon = Icons.Filled.HourglassTop,
                        accent = if (pendingAccessCount > 0) PromiseAmber else CdfCobalt,
                        tag = "tile_waiting_list",
                        onClick = onNavigateWaitingList,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Pending Cash Drops OTP Verification Section
        if (pendingDrops.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = strings.pendingCashDropsTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                        pendingDrops.forEach { drop ->
                            val enteredOtp = otpInputs[drop.id] ?: ""
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${drop.agentName} · ${formatCurrency(drop.amount, drop.currency)}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (drop.note.isNotBlank()) {
                                        Text(
                                            text = drop.note,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = enteredOtp,
                                        onValueChange = { if (it.length <= 6) otpInputs[drop.id] = it },
                                        label = { Text(strings.enterOtpPlaceholder) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        enabled = !isAgentLocked,
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("dashboard_otp_input_${drop.id}")
                                    )
                                    if (isAgentLocked) {
                                        Text(
                                            text = strings.ownerOnlyActionNotice,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OverdueCrimson
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        if (enteredOtp.length < 6) {
                                            Toast.makeText(context, strings.enterOtpPlaceholder, Toast.LENGTH_SHORT).show()
                                        } else if (activity != null) {
                                            BiometricHelper.authenticate(
                                                activity = activity,
                                                title = strings.confirmOtpButton,
                                                subtitle = "Vérification Propriétaire pour dépôt coffre",
                                                onSuccess = { onConfirmCashDropOtp(drop, enteredOtp) },
                                                onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() }
                                            )
                                        } else {
                                            onConfirmCashDropOtp(drop, enteredOtp)
                                        }
                                    },
                                    enabled = !isAgentLocked,
                                    modifier = Modifier.testTag("dashboard_otp_confirm_${drop.id}")
                                ) {
                                    Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.confirmOtpButton)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sales by Source Marketing Tracker Chart
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.salesBySourceTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = SovereignGold,
                        fontWeight = FontWeight.Bold
                    )
                    val totalSalesCount = state.salesBySource.values.sum().coerceAtLeast(1)
                    CustomerSource.ALL.forEach { src ->
                        val count = state.salesBySource[src] ?: 0
                        val fraction = count.toFloat() / totalSalesCount.toFloat()
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = src,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SovereignGold
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = when (src) {
                                    CustomerSource.FACEBOOK -> CdfCobalt
                                    CustomerSource.TIKTOK -> SovereignGold
                                    CustomerSource.WHATSAPP -> UsdEmerald
                                    else -> PromiseAmber
                                },
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExpenseDialog) {
        AddExpenseDialog(
            isArabic = isArabic,
            defaultResponsible = state.userClaims?.email?.substringBefore("@").orEmpty(),
            onDismiss = { showExpenseDialog = false },
            onSave = { title, amount, currency, category, responsible, note, receiptUri ->
                onAddExpense(title, amount, currency, category, responsible, note, receiptUri)
                showExpenseDialog = false
            }
        )
    }

    if (showSqliteExportDialog) {
        SqliteExportDialog(
            initialTarget = KasaSqliteDbTarget.MAIN_OFFLINE,
            isArabic = isArabic,
            onDismiss = { showSqliteExportDialog = false }
        )
    }

    if (showReportsDialog) {
        ReportsCenterDialog(
            state = state,
            isArabic = isArabic,
            onDismiss = { showReportsDialog = false },
            onMessage = onShowMessage
        )
    }

    if (showFxDialog) {
        CurrencyExchangeDialog(
            state = state,
            isArabic = isArabic,
            onDismiss = { showFxDialog = false },
            onSubmit = { fromCurr, amt, rate, note ->
                onRecordExchange(fromCurr, amt, rate, note)
                showFxDialog = false
            }
        )
    }

    if (showDiagnosticsDialog) {
        DiagnosticsLogsDialog(
            state = state,
            isArabic = isArabic,
            onRefreshLogs = onRefreshErrorLogs,
            onClearLogs = onClearErrorLogs,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }
}

@Composable
private fun DashboardModuleTile(
    title: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    badge: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(92.dp)
            .testTag(tag)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddExpenseDialog(
    isArabic: Boolean,
    defaultResponsible: String,
    onDismiss: () -> Unit,
    onSave: (String, Double, String, String, String, String, String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var title by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var category by remember { mutableStateOf(ExpenseCategory.FUEL) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var responsible by remember { mutableStateOf(defaultResponsible) }
    var note by remember { mutableStateOf("") }
    var receiptUri by remember { mutableStateOf("") }

    val receiptPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            receiptUri = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addExpense) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = !categoryExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(if (isArabic) "الفئة" else "Catégorie") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("expense_category_dropdown")
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        ExpenseCategory.ALL.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (isArabic) "الوصف" else "Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(if (isArabic) "المبلغ" else "Montant") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(CurrencyCode.USD, CurrencyCode.CDF).forEach { code ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { currency = code }
                        ) {
                            RadioButton(selected = currency == code, onClick = { currency = code })
                            Text(code)
                        }
                    }
                }
                OutlinedTextField(
                    value = responsible,
                    onValueChange = { responsible = it },
                    label = { Text(if (isArabic) "المسؤول" else "Responsable") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (isArabic) "ملاحظة (اختياري)" else "Note (Optionnel)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        receiptPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expense_receipt_picker_button")
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (receiptUri.isBlank()) {
                            if (isArabic) "إرفاق صورة الإيصال (اختياري)" else "Joindre Photo Reçu (Photo Picker)"
                        } else {
                            if (isArabic) "تم إرفاق صورة الإيصال ✓" else "Photo reçu jointe ✓"
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    if (title.isNotBlank() && amt > 0.0) {
                        onSave(title, amt, currency, category, responsible, note, receiptUri)
                    }
                }
            ) {
                Text(strings.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}
