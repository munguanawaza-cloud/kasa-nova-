package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.auth.UserClaims
import com.example.data.sync.AccessRequestRecord
import com.example.data.sync.AccessRequestStatus
import com.example.ui.theme.CopperGold
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald

@Composable
fun WaitingForApprovalScreen(
    claims: UserClaims,
    onRefreshClaims: () -> Unit,
    onSignOut: () -> Unit,
    isRefreshing: Boolean = false,
    myAccessRequest: AccessRequestRecord? = null,
    defaultShopId: String = "kasa_kolwezi_main",
    isSubmittingRequest: Boolean = false,
    onSubmitAccessRequest: (
        shopId: String,
        fullName: String,
        phone: String,
        requestedRole: String,
        note: String
    ) -> Unit = { _, _, _, _, _ -> },
    onRefreshRequestStatus: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl

    var shopIdInput by rememberSaveable(defaultShopId, myAccessRequest?.shopId) {
        mutableStateOf(
            myAccessRequest?.shopId?.takeIf { it.isNotBlank() }
                ?: defaultShopId.ifBlank { "kasa_kolwezi_main" }
        )
    }
    var fullNameInput by rememberSaveable(claims.email, myAccessRequest?.fullName) {
        mutableStateOf(
            myAccessRequest?.fullName?.takeIf { it.isNotBlank() }
                ?: claims.email.substringBefore("@").replace(".", " ").trim()
        )
    }
    var phoneInput by rememberSaveable(myAccessRequest?.phone) {
        mutableStateOf(myAccessRequest?.phone.orEmpty())
    }
    var requestedRole by rememberSaveable(myAccessRequest?.requestedRole) {
        mutableStateOf(if (myAccessRequest?.requestedRole == "owner") "owner" else "agent")
    }
    var noteInput by rememberSaveable(myAccessRequest?.note) {
        mutableStateOf(myAccessRequest?.note.orEmpty())
    }

    LaunchedEffect(myAccessRequest) {
        if (myAccessRequest != null) {
            if (myAccessRequest.shopId.isNotBlank()) shopIdInput = myAccessRequest.shopId
            if (myAccessRequest.fullName.isNotBlank()) fullNameInput = myAccessRequest.fullName
            if (myAccessRequest.phone.isNotBlank()) phoneInput = myAccessRequest.phone
            requestedRole = if (myAccessRequest.requestedRole == "owner") "owner" else "agent"
            if (myAccessRequest.note.isNotBlank()) noteInput = myAccessRequest.note
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("waiting_for_approval_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            Surface(
                color = PromiseAmber.copy(alpha = 0.16f),
                shape = CircleShape,
                modifier = Modifier.size(76.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.HourglassTop,
                        contentDescription = if (isArabic) "في انتظار الموافقة" else "En attente de validation",
                        tint = PromiseAmber,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isArabic) "قائمة الانتظار والموافقة" else "Liste d'attente · Accès Boutique",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (isArabic) "في انتظار موافقة مالك متجر كولويزي" else "En attente de validation par le Propriétaire",
                    style = MaterialTheme.typography.titleSmall,
                    color = CopperGold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Status Banner for Current Request
            if (myAccessRequest != null) {
                val (badgeColor, statusTitle, statusIcon) = when (myAccessRequest.status.uppercase()) {
                    AccessRequestStatus.APPROVED -> Triple(
                        UsdEmerald,
                        if (isArabic) {
                            "تمت الموافقة (${myAccessRequest.assignedRole}) · اضغط تحقق مجدداً"
                        } else {
                            "Demande approuvée (${myAccessRequest.assignedRole}) · Actualisez vos droits"
                        },
                        Icons.Default.CheckCircle
                    )
                    AccessRequestStatus.REJECTED -> Triple(
                        OverdueCrimson,
                        if (isArabic) "تم رفض الطلب" else "Demande refusée",
                        Icons.Default.ErrorOutline
                    )
                    else -> Triple(
                        PromiseAmber,
                        if (isArabic) {
                            "طلبك مسجّل في قائمة الانتظار (${myAccessRequest.shopId})"
                        } else {
                            "Votre demande est en file d'attente (${myAccessRequest.shopId})"
                        },
                        Icons.Default.HourglassTop
                    )
                }

                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("my_access_request_status_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = statusTitle,
                            tint = badgeColor
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                            if (myAccessRequest.status.equals(AccessRequestStatus.REJECTED, ignoreCase = true) &&
                                myAccessRequest.rejectionReason.isNotBlank()
                            ) {
                                Text(
                                    text = if (isArabic) {
                                        "السبب: ${myAccessRequest.rejectionReason}"
                                    } else {
                                        "Motif : ${myAccessRequest.rejectionReason}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Profile Identity Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isArabic) "بيانات حسابك الموثّق" else "Informations de votre profil",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = SovereignGold
                    )
                    Text(
                        text = "Email : ${claims.email.ifBlank { "N/A" }}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "UID :",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = claims.uid,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(claims.uid))
                                Toast.makeText(
                                    context,
                                    if (isArabic) "تم نسخ UID" else "UID copié",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.testTag("copy_uid_button")
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = if (isArabic) "نسخ المعرف" else "Copier UID",
                                tint = CopperGold
                            )
                        }
                    }
                }
            }

            // Join Waiting List Form Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        SovereignGold.copy(alpha = 0.35f),
                        RoundedCornerShape(16.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = SovereignGold
                        )
                        Text(
                            text = if (isArabic) {
                                "إرسال طلب الانضمام للمتجر"
                            } else {
                                "Rejoindre la liste d'attente"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = SovereignGold
                        )
                    }

                    OutlinedTextField(
                        value = shopIdInput,
                        onValueChange = { shopIdInput = it },
                        label = {
                            Text(
                                if (isArabic) "معرّف المتجر (Shop ID)" else "Identifiant Boutique (Shop ID)"
                            )
                        },
                        placeholder = { Text("kasa_kolwezi_main") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("target_shop_id_input")
                    )

                    OutlinedTextField(
                        value = fullNameInput,
                        onValueChange = { fullNameInput = it },
                        label = { Text(if (isArabic) "الاسم الكامل" else "Nom complet") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_fullname_input")
                    )

                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = {
                            Text(if (isArabic) "رقم الهاتف / واتساب" else "Téléphone / WhatsApp")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_phone_input")
                    )

                    Text(
                        text = if (isArabic) "الدور المطلوب" else "Rôle demandé",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = requestedRole == "agent",
                            onClick = { requestedRole = "agent" },
                            label = { Text(if (isArabic) "مندوب مبيعات (Agent)" else "Agent terrain") },
                            modifier = Modifier.testTag("role_chip_agent")
                        )
                        FilterChip(
                            selected = requestedRole == "owner",
                            onClick = { requestedRole = "owner" },
                            label = { Text(if (isArabic) "مالك / شريك (Owner)" else "Propriétaire") },
                            modifier = Modifier.testTag("role_chip_owner")
                        )
                    }

                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = {
                            Text(if (isArabic) "المنطقة أو ملاحظة (اختياري)" else "Secteur / Note (optionnel)")
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_note_input")
                    )

                    Button(
                        onClick = {
                            onSubmitAccessRequest(
                                shopIdInput,
                                fullNameInput,
                                phoneInput,
                                requestedRole,
                                noteInput
                            )
                        },
                        enabled = !isSubmittingRequest,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("submit_access_request_button")
                    ) {
                        if (isSubmittingRequest) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = when {
                                isSubmittingRequest && isArabic -> "جارٍ الإرسال..."
                                isSubmittingRequest -> "Envoi en cours..."
                                myAccessRequest != null && isArabic -> "تحديث طلبي في القائمة"
                                myAccessRequest != null -> "Mettre à jour ma demande"
                                isArabic -> "إرسال إلى قائمة الانتظار"
                                else -> "Envoyer ma demande d'accès"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onRefreshRequestStatus(shopIdInput)
                    onRefreshClaims()
                },
                enabled = !isRefreshing,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("refresh_claims_button")
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(if (isArabic) "جارٍ التحقق..." else "Vérification en cours...")
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (isArabic) "التحقق من الموافقة مجدداً" else "Vérifier à nouveau / التحقق مجدداً"
                    )
                }
            }

            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sign_out_approval_button")
            ) {
                Text(if (isArabic) "تسجيل الخروج" else "Se déconnecter")
            }
        }
    }
}
