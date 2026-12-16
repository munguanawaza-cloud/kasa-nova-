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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.sync.AccessRequestRecord
import com.example.data.sync.AccessRequestStatus
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.TimeUtils

private enum class WaitingListTab {
    PENDING,
    APPROVED,
    REJECTED,
    ALL
}

@Composable
fun WaitingListScreen(
    state: KasaUiState,
    onResolveRequest: (targetUid: String, decision: String, assignedRole: String, reason: String) -> Unit,
    onAssignRoleByUid: (targetUid: String, role: String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val strings = LocalKasaStrings.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isOwnerLocked = state.isOwnerActionRestricted
    val activeShopId = state.userClaims?.shopId?.takeIf { it.isNotBlank() } ?: state.defaultShopIdInput

    var selectedTab by remember { mutableStateOf(WaitingListTab.PENDING) }
    var showDirectAssignDialog by remember { mutableStateOf(false) }
    var pendingOwnerApprovalTarget by remember { mutableStateOf<AccessRequestRecord?>(null) }
    var rejectTarget by remember { mutableStateOf<AccessRequestRecord?>(null) }
    var rejectReason by remember { mutableStateOf("") }

    val pendingCount = remember(state.accessRequests) {
        state.accessRequests.count { it.status.equals(AccessRequestStatus.PENDING, ignoreCase = true) }
    }
    val approvedCount = remember(state.accessRequests) {
        state.accessRequests.count { it.status.equals(AccessRequestStatus.APPROVED, ignoreCase = true) }
    }
    val rejectedCount = remember(state.accessRequests) {
        state.accessRequests.count { it.status.equals(AccessRequestStatus.REJECTED, ignoreCase = true) }
    }

    val filteredRequests = remember(state.accessRequests, selectedTab) {
        when (selectedTab) {
            WaitingListTab.PENDING -> state.accessRequests.filter {
                it.status.equals(AccessRequestStatus.PENDING, ignoreCase = true)
            }
            WaitingListTab.APPROVED -> state.accessRequests.filter {
                it.status.equals(AccessRequestStatus.APPROVED, ignoreCase = true)
            }
            WaitingListTab.REJECTED -> state.accessRequests.filter {
                it.status.equals(AccessRequestStatus.REJECTED, ignoreCase = true)
            }
            WaitingListTab.ALL -> state.accessRequests
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("waiting_list_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isArabic) "قائمة الانتظار والموافقات" else "Liste d'attente & Accès Équipe",
                    style = MaterialTheme.typography.headlineSmall,
                    color = SovereignGold,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isArabic) {
                        "إدارة طلبات الانضمام وتوزيع صلاحيات المندوبين والمالك"
                    } else {
                        "Validez les agents et partenaires qui souhaitent rejoindre la boutique"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Shop ID share card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("shop_id_share_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "معرّف المتجر للمشاركة (Shop ID)" else "Identifiant Boutique à partager",
                            style = MaterialTheme.typography.labelMedium,
                            color = SovereignGold,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = activeShopId,
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(activeShopId))
                            Toast.makeText(
                                context,
                                if (isArabic) "تم نسخ معرّف المتجر" else "Shop ID copié",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier.testTag("copy_shop_id_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = if (isArabic) "نسخ معرف المتجر" else "Copier Shop ID",
                            tint = SovereignGold
                        )
                    }
                }
            }
        }

        if (isOwnerLocked) {
            item {
                Surface(
                    color = OverdueCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OverdueCrimson.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("waiting_list_owner_notice")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = strings.ownerOnlyActionNotice,
                            tint = OverdueCrimson
                        )
                        Text(
                            text = strings.ownerOnlyActionNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = OverdueCrimson,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Direct UID Grant Action
        item {
            OutlinedButton(
                onClick = { showDirectAssignDialog = true },
                enabled = !isOwnerLocked && !state.isResolvingAccessRequest,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("assign_uid_button")
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isArabic) {
                        "تعيين صلاحية مباشرة عبر UID"
                    } else {
                        "Accorder un rôle directement par UID"
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Filter Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTab == WaitingListTab.PENDING,
                    onClick = { selectedTab = WaitingListTab.PENDING },
                    label = {
                        Text(
                            if (isArabic) "قيد الانتظار ($pendingCount)" else "En attente ($pendingCount)"
                        )
                    },
                    modifier = Modifier.testTag("filter_tab_pending")
                )
                FilterChip(
                    selected = selectedTab == WaitingListTab.APPROVED,
                    onClick = { selectedTab = WaitingListTab.APPROVED },
                    label = {
                        Text(if (isArabic) "مقبول ($approvedCount)" else "Approuvés ($approvedCount)")
                    },
                    modifier = Modifier.testTag("filter_tab_approved")
                )
                FilterChip(
                    selected = selectedTab == WaitingListTab.REJECTED,
                    onClick = { selectedTab = WaitingListTab.REJECTED },
                    label = {
                        Text(if (isArabic) "مرفوض ($rejectedCount)" else "Refusés ($rejectedCount)")
                    },
                    modifier = Modifier.testTag("filter_tab_rejected")
                )
                FilterChip(
                    selected = selectedTab == WaitingListTab.ALL,
                    onClick = { selectedTab = WaitingListTab.ALL },
                    label = {
                        Text(
                            if (isArabic) "الكل (${state.accessRequests.size})" else "Tous (${state.accessRequests.size})"
                        )
                    },
                    modifier = Modifier.testTag("filter_tab_all")
                )
            }
        }

        if (filteredRequests.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("waiting_list_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HourglassEmpty,
                            contentDescription = null,
                            tint = SovereignGold,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isArabic) {
                                "لا توجد طلبات في هذا القسم حالياً"
                            } else {
                                "Aucune demande dans cette catégorie"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isArabic) {
                                "شارك معرّف المتجر ($activeShopId) مع فريقك ليظهر طلبهم هنا فور إرساله."
                            } else {
                                "Partagez l'identifiant ($activeShopId) avec vos collaborateurs pour recevoir leurs demandes ici."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredRequests, key = { it.uid }) { req ->
                AccessRequestCard(
                    request = req,
                    isArabic = isArabic,
                    actionsEnabled = !isOwnerLocked && !state.isResolvingAccessRequest,
                    onCopyUid = {
                        clipboard.setText(AnnotatedString(req.uid))
                        Toast.makeText(
                            context,
                            if (isArabic) "تم نسخ UID" else "UID copié",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onApproveAgent = {
                        onResolveRequest(req.uid, AccessRequestStatus.APPROVED, "agent", "")
                    },
                    onApproveOwner = {
                        pendingOwnerApprovalTarget = req
                    },
                    onReject = {
                        rejectReason = ""
                        rejectTarget = req
                    }
                )
            }
        }
    }

    if (showDirectAssignDialog) {
        DirectAssignUidDialog(
            isArabic = isArabic,
            onDismiss = { showDirectAssignDialog = false },
            onConfirm = { uid, role ->
                showDirectAssignDialog = false
                onAssignRoleByUid(uid, role)
            }
        )
    }

    pendingOwnerApprovalTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingOwnerApprovalTarget = null },
            title = {
                Text(
                    if (isArabic) "تأكيد منح صلاحية المالك" else "Confirmer rôle Propriétaire"
                )
            },
            text = {
                Text(
                    if (isArabic) {
                        "سيحصل ${target.fullName.ifBlank { target.uid }} على صلاحيات كاملة لإدارة المتجر والمالية والمنتجات."
                    } else {
                        "${target.fullName.ifBlank { target.uid }} recevra les droits complets de Propriétaire sur la boutique."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingOwnerApprovalTarget = null
                        onResolveRequest(target.uid, AccessRequestStatus.APPROVED, "owner", "")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                    modifier = Modifier.testTag("confirm_approve_owner_${target.uid}")
                ) {
                    Text(if (isArabic) "تأكيد المالك" else "Confirmer Propriétaire")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOwnerApprovalTarget = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    rejectTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = {
                Text(if (isArabic) "رفض طلب الانضمام" else "Refuser la demande")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = target.fullName.ifBlank { target.email.ifBlank { target.uid } },
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = rejectReason,
                        onValueChange = { rejectReason = it },
                        label = {
                            Text(if (isArabic) "سبب الرفض (اختياري)" else "Motif du refus (optionnel)")
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reject_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val reasonText = rejectReason.trim()
                        rejectTarget = null
                        onResolveRequest(
                            target.uid,
                            AccessRequestStatus.REJECTED,
                            target.requestedRole,
                            reasonText
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OverdueCrimson),
                    modifier = Modifier.testTag("confirm_reject_request")
                ) {
                    Text(if (isArabic) "تأكيد الرفض" else "Confirmer le refus")
                }
            },
            dismissButton = {
                TextButton(onClick = { rejectTarget = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}

@Composable
private fun AccessRequestCard(
    request: AccessRequestRecord,
    isArabic: Boolean,
    actionsEnabled: Boolean,
    onCopyUid: () -> Unit,
    onApproveAgent: () -> Unit,
    onApproveOwner: () -> Unit,
    onReject: () -> Unit
) {
    val isPending = request.status.equals(AccessRequestStatus.PENDING, ignoreCase = true)
    val statusColor = when (request.status.uppercase()) {
        AccessRequestStatus.APPROVED -> UsdEmerald
        AccessRequestStatus.REJECTED -> OverdueCrimson
        else -> PromiseAmber
    }
    val statusLabel = when (request.status.uppercase()) {
        AccessRequestStatus.APPROVED -> if (isArabic) "مقبول (${request.assignedRole})" else "APPROUVÉ (${request.assignedRole})"
        AccessRequestStatus.REJECTED -> if (isArabic) "مرفوض" else "REFUSÉ"
        else -> if (isArabic) "قيد الانتظار" else "EN ATTENTE"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("access_request_card_${request.uid}")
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
                        text = request.fullName.ifBlank { request.email.ifBlank { request.uid } },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (request.email.isNotBlank()) {
                        Text(
                            text = request.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "UID: ${request.uid}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                IconButton(
                    onClick = onCopyUid,
                    modifier = Modifier.testTag("copy_request_uid_${request.uid}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = if (isArabic) "نسخ UID" else "Copier UID",
                        tint = SovereignGold
                    )
                }
            }

            if (request.phone.isNotBlank()) {
                Text(
                    text = if (isArabic) "الهاتف: ${request.phone}" else "Tél : ${request.phone}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = if (isArabic) {
                    "الدور المطلوب: ${request.requestedRole}"
                } else {
                    "Rôle demandé : ${request.requestedRole}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = CdfCobalt,
                fontWeight = FontWeight.SemiBold
            )
            if (request.note.isNotBlank()) {
                Text(
                    text = if (isArabic) "ملاحظة: ${request.note}" else "Note : ${request.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (request.updatedAtMillis > 0L) {
                Text(
                    text = TimeUtils.formatDateTime(request.updatedAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (request.status.equals(AccessRequestStatus.REJECTED, ignoreCase = true) &&
                request.rejectionReason.isNotBlank()
            ) {
                Text(
                    text = if (isArabic) "السبب: ${request.rejectionReason}" else "Motif : ${request.rejectionReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = OverdueCrimson
                )
            }

            if (isPending) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onApproveAgent,
                        enabled = actionsEnabled,
                        colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("approve_agent_${request.uid}")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "موافقة مندوب" else "Agent", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onApproveOwner,
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("approve_owner_${request.uid}")
                    ) {
                        Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isArabic) "مالك" else "Owner")
                    }
                    OutlinedButton(
                        onClick = onReject,
                        enabled = actionsEnabled,
                        border = BorderStroke(1.dp, OverdueCrimson.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reject_request_${request.uid}")
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = if (isArabic) "رفض" else "Refuser",
                            tint = OverdueCrimson
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectAssignUidDialog(
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (uid: String, role: String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var uidInput by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf("agent") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isArabic) "منح صلاحية عبر UID" else "Attribuer un rôle par UID")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = uidInput,
                    onValueChange = { uidInput = it },
                    label = { Text("Firebase UID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assign_uid_dialog_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedRole == "agent",
                        onClick = { selectedRole = "agent" },
                        label = { Text(if (isArabic) "مندوب (Agent)" else "Agent") },
                        modifier = Modifier.testTag("assign_role_agent")
                    )
                    FilterChip(
                        selected = selectedRole == "owner",
                        onClick = { selectedRole = "owner" },
                        label = { Text(if (isArabic) "مالك (Owner)" else "Owner") },
                        modifier = Modifier.testTag("assign_role_owner")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(uidInput.trim(), selectedRole) },
                enabled = uidInput.trim().isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                modifier = Modifier.testTag("confirm_assign_uid_button")
            ) {
                Text(if (isArabic) "تفعيل الصلاحية" else "Activer l'accès")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
