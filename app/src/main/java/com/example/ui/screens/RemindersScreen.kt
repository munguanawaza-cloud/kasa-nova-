package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.ReminderDispatchStatus
import com.example.data.local.ReminderTriggerType
import com.example.domain.WhatsAppApiStatus
import com.example.ui.KasaUiState
import com.example.utils.TimeUtils
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald

private enum class ReminderFilterTab {
    ALL,
    PENDING,
    D_MINUS_3,
    D_MINUS_1,
    DUE_TODAY,
    OVERDUE,
    RECEIPTS
}

@Composable
fun RemindersScreen(
    state: KasaUiState,
    onRefreshWhatsAppStatus: () -> Unit,
    onRunScanNow: () -> Unit,
    onMarkSentManual: (Long) -> Unit,
    onRetryApi: (Long) -> Unit
) {
    val context = LocalContext.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    var selectedTab by remember { mutableStateOf(ReminderFilterTab.ALL) }

    val filtered = remember(state.installmentReminders, selectedTab) {
        when (selectedTab) {
            ReminderFilterTab.ALL -> state.installmentReminders
            ReminderFilterTab.PENDING -> state.installmentReminders.filter {
                it.status == ReminderDispatchStatus.PENDING_MANUAL || it.status == ReminderDispatchStatus.FAILED
            }
            ReminderFilterTab.D_MINUS_3 -> state.installmentReminders.filter { it.triggerType == ReminderTriggerType.D_MINUS_3 }
            ReminderFilterTab.D_MINUS_1 -> state.installmentReminders.filter { it.triggerType == ReminderTriggerType.D_MINUS_1 }
            ReminderFilterTab.DUE_TODAY -> state.installmentReminders.filter { it.triggerType == ReminderTriggerType.D_0 }
            ReminderFilterTab.OVERDUE -> state.installmentReminders.filter { it.triggerType == ReminderTriggerType.OVERDUE_FOLLOWUP }
            ReminderFilterTab.RECEIPTS -> state.installmentReminders.filter { it.triggerType == ReminderTriggerType.PAYMENT_RECEIPT }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isArabic) "تذكيرات الأقساط وواتساب" else "Rappels Échéances & WhatsApp",
                        style = MaterialTheme.typography.headlineSmall,
                        color = SovereignGold,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isArabic) {
                            "فحص تلقائي J-3 / J-1 / J-0 / متأخر مع منع التكرار"
                        } else {
                            "Moteur automatique J-3 · J-1 · J-0 · Retard (zéro doublon)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Button(
                onClick = onRunScanNow,
                enabled = !state.isScanningReminders,
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("scan_reminders_now_button")
            ) {
                if (state.isScanningReminders) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = "Scanner les échéances")
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (isArabic) "فحص الأقساط المستحقة الآن" else "Vérifier les échéances maintenant",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        item {
            WhatsAppApiHonestStatusCard(
                status = state.whatsAppApiStatus,
                isArabic = isArabic,
                onRefresh = onRefreshWhatsAppStatus
            )
        }

        state.lastReminderScanSummary?.let { summary ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Dernier scan : ${TimeUtils.formatDateTime(summary.scannedAtMillis)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${summary.evaluatedSchedules} échéances actives · +${summary.newlyCreatedCount} généré(s) · API=${summary.sentViaApiCount} · Manuel=${summary.pendingManualCount} · Doublons évités=${summary.skippedDuplicateCount}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    ReminderFilterTab.ALL to "Tous (${state.installmentReminders.size})",
                    ReminderFilterTab.PENDING to "À envoyer",
                    ReminderFilterTab.D_MINUS_3 to "J-3",
                    ReminderFilterTab.D_MINUS_1 to "J-1",
                    ReminderFilterTab.DUE_TODAY to "J-0",
                    ReminderFilterTab.OVERDUE to "Retard",
                    ReminderFilterTab.RECEIPTS to "Reçus"
                ).forEach { (tab, label) ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(label) },
                        modifier = Modifier.testTag("reminder_filter_${tab.name.lowercase()}")
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isArabic) "لا توجد تذكيرات مطابقة حالياً." else "Aucun rappel enregistré pour ce filtre. Lancez une vérification ou créez une facture à tempérament.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { rem ->
                val statusAccent = when (rem.status) {
                    ReminderDispatchStatus.SENT_API,
                    ReminderDispatchStatus.SENT_MANUAL -> UsdEmerald
                    ReminderDispatchStatus.FAILED -> OverdueCrimson
                    ReminderDispatchStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> PromiseAmber
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_card_${rem.id}")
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
                                    text = "${rem.invoiceNumber} · ${rem.customerName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${rem.customerPhone.ifBlank { "Téléphone manquant" }} · Tranche #${rem.installmentNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                color = statusAccent.copy(alpha = 0.16f),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = "${rem.triggerType} · ${rem.status}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Tranche: ${formatCurrency(rem.installmentAmount, rem.currency)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SovereignGold,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Échéance: ${TimeUtils.formatDateOnly(rem.dueDate)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = rem.messageFr,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        if (rem.providerMessageId.isNotBlank()) {
                            Text(
                                text = "ID Meta Graph API : ${rem.providerMessageId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = UsdEmerald
                            )
                        }
                        if (rem.failureReason.isNotBlank()) {
                            Text(
                                text = "Erreur API : ${rem.failureReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OverdueCrimson
                            )
                        }

                        if (rem.status != ReminderDispatchStatus.CANCELLED) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        openWhatsAppMessage(context, rem.customerPhone, rem.messageFr)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("wa_manual_send_${rem.id}")
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = "Ouvrir WhatsApp")
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("WhatsApp", maxLines = 1)
                                }

                                OutlinedButton(
                                    onClick = {
                                        copyTextToClipboard(context, "KASA NOVA WhatsApp", rem.messageFr)
                                        Toast.makeText(context, "Message français copié", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("wa_copy_${rem.id}")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copier le message")
                                }

                                if (rem.status == ReminderDispatchStatus.PENDING_MANUAL ||
                                    rem.status == ReminderDispatchStatus.FAILED
                                ) {
                                    OutlinedButton(
                                        onClick = { onMarkSentManual(rem.id) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("wa_mark_sent_${rem.id}")
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = "Marquer envoyé", tint = SovereignGold)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Envoyé", color = SovereignGold, maxLines = 1)
                                    }
                                }
                            }

                            if (rem.status != ReminderDispatchStatus.SENT_API) {
                                OutlinedButton(
                                    onClick = { onRetryApi(rem.id) },
                                    enabled = state.whatsAppApiStatus.isReadyForAutoSend,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("wa_api_send_${rem.id}")
                                ) {
                                    Icon(Icons.Filled.Send, contentDescription = "Envoyer via Meta API")
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (state.whatsAppApiStatus.isReadyForAutoSend) {
                                            "Envoyer automatiquement via Meta Graph API"
                                        } else {
                                            "Envoi API verrouillé (API non connectée)"
                                        }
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

@Composable
private fun WhatsAppApiHonestStatusCard(
    status: WhatsAppApiStatus,
    isArabic: Boolean,
    onRefresh: () -> Unit
) {
    val isReady = status.isReadyForAutoSend
    val accent: Color = if (isReady) UsdEmerald else PromiseAmber

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("whatsapp_api_status_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isReady) Icons.Filled.CheckCircle else Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = accent
                    )
                    Text(
                        text = if (isReady) {
                            "WhatsApp Business API : CONNECTÉ"
                        } else {
                            "WhatsApp Business API : NON CONNECTÉ (Mode Manuel)"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("refresh_whatsapp_status_button")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Tester la connexion API")
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isArabic) "فحص" else "Tester")
                }
            }

            Text(
                text = status.statusDetail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            CheckItemRow("1. Compte WhatsApp Business connecté", status.accountConnected)
            CheckItemRow("2. Session authentifiée", status.authenticated)
            CheckItemRow("3. Numéro Business Phone ID vérifié", status.phoneNumberVerified)
            CheckItemRow("4. Permission d'envoi active", status.messagingPermissionActive)
            CheckItemRow("5. Modèles français approuvés (Meta)", status.approvedTemplatesVerified)
            CheckItemRow("6. Livraison réelle confirmée (wamid)", status.lastDeliveryVerified)
        }
    }
}

@Composable
private fun CheckItemRow(label: String, passed: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                imageVector = if (passed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = if (passed) UsdEmerald else CdfCobalt
            )
            Text(
                text = if (passed) "OK" else "Manquant",
                style = MaterialTheme.typography.labelSmall,
                color = if (passed) UsdEmerald else OverdueCrimson,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
