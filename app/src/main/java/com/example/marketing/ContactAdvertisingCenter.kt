package com.example.marketing

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ProductEntity
import com.example.ui.KasaUiState
import com.example.ui.theme.SovereignGold
import kotlinx.coroutines.launch
import java.net.URLEncoder

@Composable
fun ContactAdvertisingCenter(state: KasaUiState, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ContactAdvertisingStore(context) }
    val scope = rememberCoroutineScope()
    val contact by store.contact.collectAsState(initial = null)
    val advertisers by store.advertisers.collectAsState(initial = emptyList())
    val campaigns by store.campaigns.collectAsState(initial = emptyList())
    val ads by store.ads.collectAsState(initial = emptyList())
    val subscriptions by store.subscriptions.collectAsState(initial = emptyList())
    val products: List<ProductEntity> = state.products
    val isArabic = state.language.name == "AR"
    val isOwner = !state.isCloudSignedIn || state.userClaims?.isOwner == true
    var tab by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var whatsapp by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var facebook by remember { mutableStateOf("") }
    var instagram by remember { mutableStateOf("") }
    var tiktok by remember { mutableStateOf("") }
    var businessName by remember { mutableStateOf("") }
    var advertiserName by remember { mutableStateOf("") }
    var advertiserContact by remember { mutableStateOf("") }
    var advertiserEmail by remember { mutableStateOf("") }
    var adTitle by remember { mutableStateOf("") }
    var adDescription by remember { mutableStateOf("") }
    var adPriceUsd by remember { mutableStateOf("") }
    var adPriceCdf by remember { mutableStateOf("") }
    var selectedMedia by remember { mutableStateOf<Pair<String, String>>("" to "") }
    var campaignTitle by remember { mutableStateOf("") }
    var campaignBudget by remember { mutableStateOf("") }
    var campaignCurrency by remember { mutableStateOf("USD") }
    var subscriptionAmount by remember { mutableStateOf("") }
    var subscriptionPackage by remember { mutableStateOf("") }
    var subscriptionCurrency by remember { mutableStateOf("USD") }
    var chosenAdvertiserId by remember { mutableStateOf(0L) }
    var chosenProductId by remember { mutableStateOf<Long?>(null) }
    var showCampaignDialog by remember { mutableStateOf(false) }
    var showSubscriptionDialog by remember { mutableStateOf(false) }

    LaunchedEffect(contact) {
        contact?.let {
            businessName = it.businessName; phone = it.phone; whatsapp = it.whatsapp
            email = it.email; website = it.website; facebook = it.facebook
            instagram = it.instagram; tiktok = it.tiktok
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedMedia = uri.toString() to (context.contentResolver.getType(uri) ?: "application/octet-stream")
        }
    }

    fun openTarget(raw: String, kind: String) {
        val value = raw.trim()
        if (value.isBlank()) { message = if (isArabic) "أدخل بيانات الاتصال من لوحة المالك أولاً" else "Owner has not configured this contact yet"; return }
        val uri = when (kind) {
            "tel" -> Uri.fromParts("tel", value, null)
            "mailto" -> Uri.fromParts("mailto", value, null)
            "whatsapp" -> Uri.parse("https://wa.me/${value.filter { it.isDigit() }}")
            else -> Uri.parse(if (value.startsWith("https://") || value.startsWith("http://")) value else "https://$value")
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { message = if (it is ActivityNotFoundException) "No compatible app found" else (it.localizedMessage ?: "Could not open link") }
    }

    fun runAction(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onSuccess { message = if (isArabic) "تم الحفظ" else "Saved" }
                .onFailure { message = it.localizedMessage ?: "Operation failed" }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(if (isArabic) "التواصل والإعلانات" else "Contact & Advertising") }, navigationIcon = { TextButton(onClick = onClose) { Text(if (isArabic) "رجوع" else "Back") } }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Contact", "Discover", "Manage").forEachIndexed { index, label ->
                        OutlinedButton(onClick = { tab = index }, enabled = tab != index, modifier = Modifier.weight(1f)) { Text(if (isArabic) listOf("التواصل", "اكتشف", "الإدارة")[index] else label) }
                    }
                }
            }
            if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("marketing_status")) }
            when (tab) {
                0 -> {
                    item { Text(if (isArabic) "تواصل مع النشاط" else (businessName.ifBlank { "Contact the business" }), style = MaterialTheme.typography.headlineSmall) }
                    item { ContactButton("WhatsApp", whatsapp) { openTarget(whatsapp, "whatsapp") } }
                    item { ContactButton("Facebook", facebook) { openTarget(facebook, "web") } }
                    item { ContactButton("Instagram", instagram) { openTarget(instagram, "web") } }
                    item { ContactButton("TikTok", tiktok) { openTarget(tiktok, "web") } }
                    item { ContactButton(if (isArabic) "اتصال هاتفي" else "Call", phone) { openTarget(phone, "tel") } }
                    item { ContactButton("Email", email) { openTarget(email, "mailto") } }
                    item { ContactButton(if (isArabic) "الموقع الإلكتروني" else "Website", website) { openTarget(website, "web") } }
                    if (isOwner) item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (isArabic) "إعدادات التواصل — المالك" else "Owner contact settings", style = MaterialTheme.typography.titleMedium)
                                ContactField("Business name", businessName) { businessName = it }
                                ContactField("Phone (international format)", phone) { phone = it }
                                ContactField("WhatsApp (international format)", whatsapp) { whatsapp = it }
                                ContactField("Email", email) { email = it }
                                ContactField("Website URL (HTTPS)", website) { website = it }
                                ContactField("Facebook URL (HTTPS)", facebook) { facebook = it }
                                ContactField("Instagram URL (HTTPS)", instagram) { instagram = it }
                                ContactField("TikTok URL (HTTPS)", tiktok) { tiktok = it }
                                Button(onClick = { runAction { store.saveContact(ContactProfile(businessName = businessName, phone = phone, whatsapp = whatsapp, email = email, website = website, facebook = facebook, instagram = instagram, tiktok = tiktok)) } }, modifier = Modifier.testTag("save_contact_settings")) { Text(if (isArabic) "حفظ الروابط" else "Save contact links") }
                                Text(if (isArabic) "لا توجد روابط افتراضية أو حسابات مخترعة." else "No accounts or links are prefilled; only owner-entered destinations are opened.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                1 -> {
                    item { Text(if (isArabic) "اكتشاف المنتجات والخدمات" else "Discover products & services", style = MaterialTheme.typography.headlineSmall) }
                    item { Text(if (isArabic) "المشاهدات والنقرات هنا تقيس الاستخدام داخل هذا التطبيق فقط؛ لا تمثل وصولاً خارجياً." else "Views and clicks below count only in-app interactions, not external network reach.", style = MaterialTheme.typography.bodySmall) }
                    if (ads.isEmpty()) item { Text(if (isArabic) "لا توجد إعلانات معتمدة بعد." else "No approved ads yet.") }
                    items(ads.filter { it.status == "APPROVED" }, key = { it.id }) { ad ->
                        LaunchedEffect(ad.id) { store.viewed(ad.id) }
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(ad.title, style = MaterialTheme.typography.titleMedium)
                                if (ad.description.isNotBlank()) Text(ad.description)
                                if (ad.mediaUri.isNotBlank()) Text(if (isArabic) "وسائط مرفقة" else "Media attached: ${ad.mediaMimeType}", style = MaterialTheme.typography.labelSmall)
                                if (ad.priceUsd > 0) Text("${ad.priceUsd} USD")
                                if (ad.priceCdf > 0) Text("${ad.priceCdf} CDF")
                                Text("${if (isArabic) "مشاهدات" else "In-app views"}: ${ad.impressions} · ${if (isArabic) "نقرات" else "Clicks"}: ${ad.clicks}", style = MaterialTheme.typography.labelSmall)
                                Button(onClick = { runAction { store.clicked(ad.id) }; shareAd(context, ad, selectedMedia.second) }) { Text(if (isArabic) "مشاركة الإعلان" else "Share ad") }
                            }
                        }
                    }
                    item { Text(if (isArabic) "منتجات المخزون المسجلة" else "Existing inventory", style = MaterialTheme.typography.titleMedium) }
                    items(products, key = { "product-${it.id}" }) { product ->
                        Card { Column(Modifier.padding(12.dp)) { Text(product.name); Text("${product.stockQuantity} units · ${product.priceUsd} USD · ${product.priceCdf} CDF") } }
                    }
                }
                else -> {
                    if (!isOwner) {
                        item { Text(if (isArabic) "هذه الإدارة للمالك فقط." else "Advertising management is restricted to the verified owner.") }
                    } else {
                        item { Text(if (isArabic) "مركز إدارة الإعلانات" else "Advertising management", style = MaterialTheme.typography.headlineSmall) }
                        item {
                            Card { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Advertisers", style = MaterialTheme.typography.titleMedium)
                                ContactField("Advertiser / trader name", advertiserName) { advertiserName = it }
                                ContactField("Contact", advertiserContact) { advertiserContact = it }
                                ContactField("Email", advertiserEmail) { advertiserEmail = it }
                                Button(onClick = { runAction { store.addAdvertiser(advertiserName, advertiserContact, advertiserEmail).also { advertiserName = ""; advertiserContact = ""; advertiserEmail = "" } } }, modifier = Modifier.testTag("add_advertiser")) { Text("Add advertiser") }
                            } }
                        }
                        items(advertisers, key = { "advertiser-${it.id}" }) { Text("${it.name} · ${it.contact} · ${it.email}") }
                        item { Button(onClick = { showCampaignDialog = true }, modifier = Modifier.testTag("create_campaign")) { Text("Create campaign") } }
                        items(campaigns, key = { "campaign-${it.id}" }) { campaign ->
                            Card { Column(Modifier.padding(12.dp)) { Text(campaign.title); Text("Budget: ${campaign.budget} ${campaign.currency} · ${campaign.status}"); Row { listOf("ACTIVE", "PAUSED", "COMPLETED").forEach { status -> TextButton(onClick = { runAction { store.setCampaignStatus(campaign.id, status) } }) { Text(status) } } } } }
                        }
                        item {
                            Card { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("New product / service ad", style = MaterialTheme.typography.titleMedium)
                                ContactField("Title", adTitle) { adTitle = it }
                                ContactField("Description", adDescription) { adDescription = it }
                                ContactField("Price USD (optional)", adPriceUsd) { adPriceUsd = it }
                                ContactField("Price CDF (optional)", adPriceCdf) { adPriceCdf = it }
                                OutlinedButton(onClick = { mediaPicker.launch(arrayOf("image/*", "video/*")) }) { Text(if (selectedMedia.first.isBlank()) "Choose image or video" else "Media selected (${selectedMedia.second})") }
                                Text("Media is referenced from this device. Cloud upload is not configured in this build.", style = MaterialTheme.typography.bodySmall)
                                Button(onClick = { runAction { store.createAd(null, null, chosenProductId, adTitle, adDescription, selectedMedia.first, selectedMedia.second, adPriceUsd.toDoubleOrNull() ?: 0.0, adPriceCdf.toDoubleOrNull() ?: 0.0, requestReview = true).also { adTitle = ""; adDescription = ""; adPriceUsd = ""; adPriceCdf = "" } } }, modifier = Modifier.testTag("submit_ad_review")) { Text("Submit for review") }
                                Text("Existing products: ${products.size}; create ad after selecting item in Inventory. Product IDs can be linked by the form in a later increment.", style = MaterialTheme.typography.bodySmall)
                            } }
                        }
                        items(ads, key = { "ad-${it.id}" }) { ad ->
                            Card { Column(Modifier.padding(12.dp)) {
                                Text("${ad.title} · ${ad.status}")
                                Text("Views ${ad.impressions} · clicks ${ad.clicks} · CTR ${if (ad.impressions > 0) "${(ad.clicks * 100.0 / ad.impressions).formatOne()}%" else "—"}")
                                if (ad.status == "PENDING_REVIEW") Row { TextButton(onClick = { runAction { store.reviewAd(ad.id, true) } }) { Text("Approve") }; TextButton(onClick = { runAction { store.reviewAd(ad.id, false) } }) { Text("Reject") } }
                            } }
                        }
                        item { Button(onClick = { showSubscriptionDialog = true }, modifier = Modifier.testTag("create_subscription")) { Text("Create advertiser subscription") } }
                        items(subscriptions, key = { "subscription-${it.id}" }) { sub ->
                            Card { Column(Modifier.padding(12.dp)) { Text("${sub.packageName} · ${sub.amount} ${sub.currency} · ${sub.status}"); if (sub.status != "PAID") TextButton(onClick = { runAction { store.recordSubscriptionPayment(sub, sub.amount).getOrThrow() } }) { Text("Confirm full payment received & post to ledger") } else Text("Ledger: ${sub.ledgerReference}") } }
                        }
                        item { Text("Revenue comes only from confirmed subscription payments and is posted as COLLECTION with an AD_SUBSCRIPTION reference; it remains separate from SALE totals. Campaign views/clicks are in-app only. No external API posting is claimed.", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }

    if (showCampaignDialog) AlertDialog(
        onDismissRequest = { showCampaignDialog = false },
        title = { Text("New campaign") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Select an advertiser by entering its ID: ${advertisers.joinToString { "${it.id}=${it.name}" }}")
            ContactField("Advertiser ID", chosenAdvertiserId.toString()) { chosenAdvertiserId = it.toLongOrNull() ?: 0L }
            ContactField("Campaign title", campaignTitle) { campaignTitle = it }
            ContactField("Budget", campaignBudget) { campaignBudget = it }
            ContactField("Currency USD/CDF", campaignCurrency) { campaignCurrency = it.uppercase() }
        } },
        confirmButton = { TextButton(onClick = { runAction { store.addCampaign(chosenAdvertiserId, campaignTitle, "", campaignBudget.toDoubleOrNull() ?: 0.0, campaignCurrency).also { showCampaignDialog = false; campaignTitle = ""; campaignBudget = "" } } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showCampaignDialog = false }) { Text("Cancel") } }
    )

    if (showSubscriptionDialog) AlertDialog(
        onDismissRequest = { showSubscriptionDialog = false },
        title = { Text("New subscription / package") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Advertiser ID: ${advertisers.joinToString { "${it.id}=${it.name}" }}")
            ContactField("Advertiser ID", chosenAdvertiserId.toString()) { chosenAdvertiserId = it.toLongOrNull() ?: 0L }
            ContactField("Package", subscriptionPackage) { subscriptionPackage = it }
            ContactField("Price", subscriptionAmount) { subscriptionAmount = it }
            ContactField("Currency USD/CDF", subscriptionCurrency) { subscriptionCurrency = it.uppercase() }
        } },
        confirmButton = { TextButton(onClick = { runAction { store.createSubscription(chosenAdvertiserId, subscriptionPackage, subscriptionAmount.toDoubleOrNull() ?: 0.0, subscriptionCurrency, System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L).also { showSubscriptionDialog = false; subscriptionPackage = ""; subscriptionAmount = "" } } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showSubscriptionDialog = false }) { Text("Cancel") } }
    )
}

@Composable
private fun ContactButton(label: String, value: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("contact_${label.lowercase().replace(' ', '_')}")) {
        Text(if (value.isBlank()) "$label · not configured" else label)
    }
}

@Composable
private fun ContactField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

private fun shareAd(context: android.content.Context, ad: MarketingAd, ignoredMime: String) {
    val text = "${ad.title}\n${ad.description}\n${if (ad.priceUsd > 0) "${ad.priceUsd} USD" else ""} ${if (ad.priceCdf > 0) "${ad.priceCdf} CDF" else ""}".trim()
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, "Share ad")) }
}

private fun Double.formatOne(): String = String.format(java.util.Locale.US, "%.1f", this)
