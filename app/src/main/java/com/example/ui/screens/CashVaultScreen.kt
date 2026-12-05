package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.CurrencyCode
import com.example.data.sync.CashDropRecord
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.PromiseAmberContainer
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.SovereignGoldContainer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.UsdEmerald
import com.example.ui.theme.UsdEmeraldContainer
import com.example.utils.BiometricHelper
import com.example.utils.OperationalAnalytics
import com.example.utils.ReconciliationStatus
import com.example.utils.TimeUtils

@Composable
fun CashVaultScreen(
    state: KasaUiState,
    onCreateCashDrop: (amount: Double, currency: String, agentName: String, note: String) -> Unit,
    onConfirmCashDropOtp: (drop: CashDropRecord, enteredOtp: String) -> Unit,
    onSubmitReconciliation: (actualUsd: Double, actualCdf: Double, note: String) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val strings = LocalKasaStrings.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isAgentLocked = state.isCloudSignedIn && state.userClaims?.isAgent == true
    var showReconciliationDialog by remember { mutableStateOf(false) }

    var amountText by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var agentName by remember { mutableStateOf("Agent Kolwezi") }
    var note by remember { mutableStateOf("") }
    val otpInputs = remember { mutableStateMapOf<String, String>() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = strings.cashVaultTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
        }

        // Cash Reconciliation Card (Expected vs Actual USD & CDF)
        item {
            val latestRec = state.reconciliations.firstOrNull()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, SovereignGold.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("cash_reconciliation_card")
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
                                imageVector = Icons.Filled.AccountBalance,
                                contentDescription = "Cash Reconciliation",
                                tint = SovereignGold
                            )
                            Text(
                                text = if (isArabic) "مطابقة الصندوق (USD / CDF)" else "Rapprochement Caisse",
                                style = MaterialTheme.typography.titleMedium,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (latestRec != null) {
                            val matched = latestRec.status == ReconciliationStatus.MATCHED
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (matched) UsdEmeraldContainer else MaterialTheme.colorScheme.errorContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (matched) {
                                        if (isArabic) "متطابق" else "MATCHED"
                                    } else {
                                        if (isArabic) "فارق" else "DISCREPANCY"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (matched) UsdEmerald else OverdueCrimson,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = if (isArabic) "المتوقع USD" else "Attendu USD",
                                style = MaterialTheme.typography.labelSmall,
                                color = UsdEmerald,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = formatCurrency(state.expectedCashUsd, CurrencyCode.USD),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = if (isArabic) "المتوقع CDF" else "Attendu CDF",
                                style = MaterialTheme.typography.labelSmall,
                                color = CdfCobalt,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = formatCurrency(state.expectedCashCdf, CurrencyCode.CDF),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (latestRec != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isArabic) {
                                    "آخر مطابقة (${latestRec.dateKey}): الفارق USD = ${formatCurrency(latestRec.differenceUsd, CurrencyCode.USD)} | CDF = ${formatCurrency(latestRec.differenceCdf, CurrencyCode.CDF)}"
                                } else {
                                    "Dernier (${latestRec.dateKey}): Écart USD = ${formatCurrency(latestRec.differenceUsd, CurrencyCode.USD)} | CDF = ${formatCurrency(latestRec.differenceCdf, CurrencyCode.CDF)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (latestRec.isLocked) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(SovereignGoldContainer)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = SovereignGold)
                                    Text(
                                        text = if (isArabic) "مقفول" else "VERROUILLÉE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showReconciliationDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_reconciliation_dialog_button")
                    ) {
                        Text(
                            text = if (isArabic) "إجراء مطابقة الصندوق الآن" else "Effectuer Rapprochement Caisse",
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Agent Cash Drop Form -> Requires BiometricPrompt before submission
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = agentName,
                        onValueChange = { agentName = it },
                        label = { Text(strings.agentNameLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("${strings.paymentAmount} ($currency)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cash_drop_amount_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        listOf(CurrencyCode.USD, CurrencyCode.CDF).forEach { code ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { currency = code }
                            ) {
                                RadioButton(selected = currency == code, onClick = { currency = code })
                                CurrencyBadge(code)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(strings.dropNoteLabel) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            val amt = amountText.toDoubleOrNull() ?: 0.0
                            if (amt > 0.0) {
                                if (activity != null) {
                                    BiometricHelper.authenticate(
                                        activity = activity,
                                        title = "Création du versement",
                                        subtitle = "Confirmez votre identité biométrique pour générer le dépôt",
                                        onSuccess = {
                                            onCreateCashDrop(amt, currency, agentName, note)
                                            amountText = ""
                                            note = ""
                                        },
                                        onError = { error ->
                                            Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                } else {
                                    onCreateCashDrop(amt, currency, agentName, note)
                                    amountText = ""
                                    note = ""
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("submit_cash_drop_button")
                    ) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = strings.submitCashDrop)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.submitCashDrop, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Generated Secret OTP Card (Temporarily shown to Agent from server function response)
        state.latestCashDropPlainOtp?.let { plainOtp ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SovereignGoldContainer),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = strings.generatedOtpLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = SovereignGold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = plainOtp,
                            style = MaterialTheme.typography.displayLarge,
                            color = SovereignGold,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Code secret temporaire à transmettre au propriétaire (Expire dans 5 min)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Firestore Cash Drops List (Pending OTP confirmation + Confirmed / Locked)
        items(state.cashDrops, key = { it.id }) { drop ->
            val status = drop.status.lowercase()
            val isPending = status == "pending"
            val isConfirmed = status == "confirmed" || status == "completed"
            val isLocked = status == "locked"
            val isExpired = status == "expired"
            val enteredOtp = otpInputs[drop.id] ?: ""

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cash_drop_card_${drop.id}")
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
                                text = "${drop.agentName} · ${formatCurrency(drop.amount, drop.currency)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = TimeUtils.formatDateTime(drop.createdAtMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val badgeColor = when {
                            isConfirmed -> UsdEmerald
                            isLocked || isExpired -> OverdueCrimson
                            else -> PromiseAmber
                        }
                        val badgeBg = when {
                            isConfirmed -> UsdEmeraldContainer
                            isLocked || isExpired -> MaterialTheme.colorScheme.errorContainer
                            else -> PromiseAmberContainer
                        }
                        val statusLabel = when {
                            isConfirmed -> strings.statusCompleted
                            isLocked -> "VERROUILLÉ (5 échecs)"
                            isExpired -> "EXPIRÉ"
                            else -> strings.statusPending
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(badgeBg)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (drop.note.isNotBlank()) {
                        Text(drop.note, style = MaterialTheme.typography.bodyMedium)
                    }

                    if (drop.attempts > 0 && isPending) {
                        Text(
                            text = "Tentatives : ${drop.attempts} / 5",
                            style = MaterialTheme.typography.labelSmall,
                            color = PromiseAmber
                        )
                    }

                    if (isPending) {
                        if (isAgentLocked) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, tint = SovereignGold)
                                Text(
                                    text = strings.ownerOnlyActionNotice,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SovereignGold,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = enteredOtp,
                                onValueChange = { if (it.length <= 6) otpInputs[drop.id] = it },
                                enabled = !isAgentLocked,
                                label = { Text(strings.enterOtpPlaceholder) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_otp_input_${drop.id}")
                            )
                            Button(
                                enabled = !isAgentLocked,
                                onClick = {
                                    if (enteredOtp.length == 6) {
                                        if (activity != null) {
                                            BiometricHelper.authenticate(
                                                activity = activity,
                                                title = "Confirmation du versement",
                                                subtitle = "Confirmez votre identité de propriétaire pour valider l'encaissement",
                                                onSuccess = {
                                                    onConfirmCashDropOtp(drop, enteredOtp)
                                                },
                                                onError = { error ->
                                                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        } else {
                                            onConfirmCashDropOtp(drop, enteredOtp)
                                        }
                                    } else {
                                        Toast.makeText(context, "Code à 6 chiffres requis", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                                modifier = Modifier.testTag("vault_otp_confirm_${drop.id}")
                            ) {
                                Icon(Icons.Filled.Fingerprint, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.confirmOtpButton)
                            }
                        }
                    } else if (isConfirmed) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = strings.statusCompleted,
                                tint = UsdEmerald
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.statusCompleted,
                                color = UsdEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (isLocked) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.LockReset,
                                contentDescription = "Verrouillé",
                                tint = OverdueCrimson
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Dépôt verrouillé par sécurité",
                                color = OverdueCrimson,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showReconciliationDialog) {
        var actualUsdText by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", state.expectedCashUsd)) }
        var actualCdfText by remember { mutableStateOf(String.format(java.util.Locale.US, "%.0f", state.expectedCashCdf)) }
        var recNote by remember { mutableStateOf("") }

        val actualUsd = actualUsdText.toDoubleOrNull() ?: 0.0
        val actualCdf = actualCdfText.toDoubleOrNull() ?: 0.0
        val eval = OperationalAnalytics.evaluateReconciliation(
            expectedUsd = state.expectedCashUsd,
            actualUsd = actualUsd,
            expectedCdf = state.expectedCashCdf,
            actualCdf = actualCdf
        )

        AlertDialog(
            onDismissRequest = { showReconciliationDialog = false },
            title = {
                Text(
                    text = if (isArabic) "مطابقة الصندوق اليومي" else "Rapprochement de Caisse",
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isArabic) {
                            "المتوقع: ${formatCurrency(state.expectedCashUsd, CurrencyCode.USD)} | ${formatCurrency(state.expectedCashCdf, CurrencyCode.CDF)}"
                        } else {
                            "Attendu : ${formatCurrency(state.expectedCashUsd, CurrencyCode.USD)} | ${formatCurrency(state.expectedCashCdf, CurrencyCode.CDF)}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = actualUsdText,
                        onValueChange = { actualUsdText = it },
                        label = { Text(if (isArabic) "الرصيد الفعلي (USD)" else "Montant Réel (USD)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reconcile_actual_usd_input")
                    )
                    OutlinedTextField(
                        value = actualCdfText,
                        onValueChange = { actualCdfText = it },
                        label = { Text(if (isArabic) "الرصيد الفعلي (CDF)" else "Montant Réel (CDF)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reconcile_actual_cdf_input")
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (eval.status == ReconciliationStatus.MATCHED) UsdEmeraldContainer
                                else MaterialTheme.colorScheme.errorContainer
                            )
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (eval.status == ReconciliationStatus.MATCHED) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                            contentDescription = null,
                            tint = if (eval.status == ReconciliationStatus.MATCHED) UsdEmerald else OverdueCrimson
                        )
                        Column {
                            Text(
                                text = if (eval.status == ReconciliationStatus.MATCHED) {
                                    if (isArabic) "الحالة: متطابق تماماً" else "Statut : CONFORME (MATCHED)"
                                } else {
                                    if (isArabic) "الحالة: يوجد فارق في الجرد" else "Statut : ÉCART DÉTECTÉ"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (eval.status == ReconciliationStatus.MATCHED) UsdEmerald else OverdueCrimson,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Δ USD: ${formatCurrency(eval.differenceUsd, CurrencyCode.USD)} | Δ CDF: ${formatCurrency(eval.differenceCdf, CurrencyCode.CDF)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    OutlinedTextField(
                        value = recNote,
                        onValueChange = { recNote = it },
                        label = { Text(if (isArabic) "ملاحظة (اختياري)" else "Justification / Note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSubmitReconciliation(actualUsd, actualCdf, recNote)
                        showReconciliationDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                    modifier = Modifier.testTag("confirm_reconciliation_button")
                ) {
                    Text(if (isArabic) "اعتماد المطابقة" else "Valider Clôture")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReconciliationDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}
