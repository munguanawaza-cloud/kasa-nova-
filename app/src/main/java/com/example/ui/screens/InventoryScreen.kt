package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.CurrencyCode
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.StockMovementEntity
import com.example.data.local.SupplierDebtEntity
import com.example.data.local.SupplierDebtStatus
import com.example.ui.KasaUiState
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.OverdueCrimsonContainer
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald
import com.example.utils.TimeUtils

@Composable
fun InventoryScreen(
    state: KasaUiState,
    onSaveProduct: (
        id: Long,
        name: String,
        category: String,
        costUsd: Double,
        costCdf: Double,
        priceUsd: Double,
        priceCdf: Double,
        stockQuantity: Int,
        videoUrl: String,
        sku: String,
        installmentPriceUsd: Double,
        installmentPriceCdf: Double,
        minStockThreshold: Int
    ) -> Unit,
    onAdjustStock: (ProductEntity, Int) -> Unit,
    onSaveSupplierDebt: (String, String, String, String, Double, Int) -> Unit = { _, _, _, _, _, _ -> },
    onPaySupplierDebt: (Long, Double, String) -> Unit = { _, _, _ -> }
) {
    val strings = LocalKasaStrings.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isAgentLocked = state.isOwnerActionRestricted
    var selectedFilter by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showAddSupplierDebtDialog by remember { mutableStateOf(false) }
    var payingSupplierDebt by remember { mutableStateOf<SupplierDebtEntity?>(null) }
    var movementsProduct by remember { mutableStateOf<ProductEntity?>(null) }

    val filteredProducts = remember(state.products, selectedFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        state.products.filter { product ->
            val matchesCat = selectedFilter == "ALL" || product.category == selectedFilter
            val matchesQuery = q.isEmpty() ||
                product.name.lowercase().contains(q) ||
                product.sku.lowercase().contains(q)
            matchesCat && matchesQuery
        }
    }

    val filteredSupplierDebts = remember(state.supplierDebts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) state.supplierDebts
        else state.supplierDebts.filter {
            it.supplierName.lowercase().contains(q) || it.description.lowercase().contains(q)
        }
    }

    Scaffold(
        floatingActionButton = {
            if (!isAgentLocked) {
                FloatingActionButton(
                    onClick = {
                        if (selectedFilter == "SUPPLIERS") {
                            showAddSupplierDebtDialog = true
                        } else {
                            editingProduct = null
                            showAddDialog = true
                        }
                    },
                    containerColor = SovereignGold,
                    modifier = Modifier.testTag("add_product_fab")
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = if (selectedFilter == "SUPPLIERS") strings.addSupplierDebt else strings.addProduct
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = strings.inventoryTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
            if (isAgentLocked) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = SovereignGold)
                    Text(
                        text = strings.ownerOnlyActionNotice,
                        style = MaterialTheme.typography.labelMedium,
                        color = SovereignGold,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(if (isArabic) "بحث بالاسم أو SKU..." else "Rechercher produit ou SKU...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("inventory_search_input")
            )
            Spacer(modifier = Modifier.height(10.dp))

            // V6.0 Category Filter Chips: All, Cuisine, Beauté, Maison
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val chips = listOf(
                    "ALL" to strings.categoryAll,
                    ProductCategory.CUISINE to strings.categoryCuisine,
                    ProductCategory.BEAUTE to strings.categoryBeaute,
                    ProductCategory.MAISON to strings.categoryMaison,
                    "SUPPLIERS" to strings.supplierDebtsTitle
                )
                chips.forEach { (key, label) ->
                    FilterChip(
                        selected = selectedFilter == key,
                        onClick = { selectedFilter = key },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SovereignGold,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("category_chip_$key")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.isOperationBusy && state.products.isEmpty()) {
                    item {
                        com.example.ui.components.KasaSkeletonList(itemCount = 4)
                    }
                }
                if (selectedFilter == "SUPPLIERS") {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, SovereignGold.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = strings.supplierDebtsTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SovereignGold,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "USD: ${formatUsd(state.supplierDebtsUsd)} · CDF: ${formatCdf(state.supplierDebtsCdf)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!isAgentLocked) {
                                    Button(
                                        onClick = { showAddSupplierDebtDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = SovereignGold),
                                        modifier = Modifier.testTag("add_supplier_debt_button")
                                    ) {
                                        Text(strings.addSupplierDebt)
                                    }
                                }
                            }
                        }
                    }
                    items(filteredSupplierDebts, key = { "sup_${it.id}" }) { debt ->
                        val isPaid = debt.status == SupplierDebtStatus.PAID || debt.remainingAmount <= 0.0
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, if (isPaid) UsdEmerald.copy(alpha = 0.4f) else OverdueCrimson.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("supplier_debt_card_${debt.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = debt.supplierName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (isPaid) "PAID" else debt.currency,
                                        color = if (isPaid) UsdEmerald else SovereignGold,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (debt.description.isNotBlank()) {
                                    Text(debt.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val remLabel = if (debt.currency == CurrencyCode.USD) formatUsd(debt.remainingAmount) else formatCdf(debt.remainingAmount)
                                val totLabel = if (debt.currency == CurrencyCode.USD) formatUsd(debt.totalAmount) else formatCdf(debt.totalAmount)
                                Text(
                                    text = if (isArabic) "المتبقي: $remLabel / الإجمالي: $totLabel" else "Reste : $remLabel / Total : $totLabel",
                                    color = if (isPaid) UsdEmerald else OverdueCrimson,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (!isPaid && !isAgentLocked) {
                                    OutlinedButton(
                                        onClick = { payingSupplierDebt = debt },
                                        modifier = Modifier.testTag("pay_supplier_debt_${debt.id}")
                                    ) {
                                        Text(strings.paySupplierDebt)
                                    }
                                }
                            }
                        }
                    }
                } else {
                items(filteredProducts, key = { it.id }) { product ->
                    val lowStock = product.isLowStock
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (lowStock) OverdueCrimsonContainer else MaterialTheme.colorScheme.surface
                        ),
                        border = if (lowStock) BorderStroke(1.dp, OverdueCrimson) else null,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("product_card_${product.id}")
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = product.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(SovereignGold.copy(alpha = 0.18f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = localizedCategoryLabel(product.category, strings),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SovereignGold
                                            )
                                        }
                                        if (product.sku.isNotBlank()) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "SKU: ${product.sku}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                Row {
                                    IconButton(
                                        onClick = { movementsProduct = product },
                                        modifier = Modifier.testTag("product_movements_${product.id}")
                                    ) {
                                        Icon(Icons.Filled.History, contentDescription = strings.stockMovementsTitle, tint = UsdEmerald)
                                    }
                                    if (!isAgentLocked) {
                                        IconButton(
                                            onClick = {
                                                editingProduct = product
                                                showAddDialog = true
                                            },
                                            modifier = Modifier.testTag("edit_product_${product.id}")
                                        ) {
                                            Icon(Icons.Filled.Edit, contentDescription = strings.editProduct, tint = SovereignGold)
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            val costLabel = if (isArabic) "التكلفة" else "Coût"
                            val instLabel = if (isArabic) "تقسيط" else "Crédit"
                            Text(
                                text = "USD: ${formatUsd(product.priceUsd)} ($costLabel ${formatUsd(product.costUsd)})" +
                                    if (product.installmentPriceUsd > 0.0) " · $instLabel ${formatUsd(product.installmentPriceUsd)}" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = UsdEmerald
                            )
                            Text(
                                text = "CDF: ${formatCdf(product.priceCdf)} ($costLabel ${formatCdf(product.costCdf)})" +
                                    if (product.installmentPriceCdf > 0.0) " · $instLabel ${formatCdf(product.installmentPriceCdf)}" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (lowStock) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Filled.Warning,
                                            contentDescription = strings.lowStockAlert,
                                            tint = OverdueCrimson
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "${strings.lowStockAlert} (<${product.minStockThreshold}): ${product.stockQuantity}",
                                            color = OverdueCrimson,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "${strings.stockQuantity}: ${product.stockQuantity} (Min ${product.minStockThreshold})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = UsdEmerald
                                    )
                                }

                                if (!isAgentLocked) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { onAdjustStock(product, -1) },
                                            modifier = Modifier.testTag("stock_minus_${product.id}")
                                        ) {
                                            Icon(Icons.Filled.Remove, contentDescription = "Decrease stock")
                                        }
                                        IconButton(
                                            onClick = { onAdjustStock(product, 1) },
                                            modifier = Modifier.testTag("stock_plus_${product.id}")
                                        ) {
                                            Icon(Icons.Filled.Add, contentDescription = "Increase stock")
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
    }

    if (showAddDialog) {
        ProductEditorDialog(
            initial = editingProduct,
            isArabic = isArabic,
            onDismiss = { showAddDialog = false },
            onSave = { id, name, category, costUsd, costCdf, priceUsd, priceCdf, stockQty, videoUrl, sku, instUsd, instCdf, minThresh ->
                onSaveProduct(id, name, category, costUsd, costCdf, priceUsd, priceCdf, stockQty, videoUrl, sku, instUsd, instCdf, minThresh)
                showAddDialog = false
            }
        )
    }

    if (showAddSupplierDebtDialog) {
        SupplierDebtEditorDialog(
            isArabic = isArabic,
            onDismiss = { showAddSupplierDebtDialog = false },
            onSave = { supplierName, phone, description, currency, amount, dueDays ->
                onSaveSupplierDebt(supplierName, phone, description, currency, amount, dueDays)
                showAddSupplierDebtDialog = false
            }
        )
    }

    payingSupplierDebt?.let { targetDebt ->
        SupplierDebtPaymentDialog(
            debt = targetDebt,
            isArabic = isArabic,
            onDismiss = { payingSupplierDebt = null },
            onConfirm = { amount, note ->
                onPaySupplierDebt(targetDebt.id, amount, note)
                payingSupplierDebt = null
            }
        )
    }

    movementsProduct?.let { target ->
        val items = remember(state.stockMovements, target.id) {
            state.stockMovements.filter { it.productId == target.id }
        }
        StockMovementsDialog(
            product = target,
            movements = items,
            isArabic = isArabic,
            onDismiss = { movementsProduct = null }
        )
    }
}

private fun localizedCategoryLabel(category: String, strings: com.example.ui.KasaStrings): String {
    return when (category) {
        ProductCategory.CUISINE -> "${ProductCategory.CUISINE} (${strings.categoryCuisine})"
        ProductCategory.BEAUTE -> "${ProductCategory.BEAUTE} (${strings.categoryBeaute})"
        ProductCategory.MAISON -> "${ProductCategory.MAISON} (${strings.categoryMaison})"
        else -> category
    }
}

@Composable
private fun StockMovementsDialog(
    product: ProductEntity,
    movements: List<StockMovementEntity>,
    isArabic: Boolean,
    onDismiss: () -> Unit
) {
    val strings = LocalKasaStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${strings.stockMovementsTitle} · ${product.name}",
                color = SovereignGold,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (movements.isEmpty()) {
                Text(
                    text = if (isArabic) "لا توجد حركات مخزون مسجلة بعد." else "Aucun mouvement de stock enregistré.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(movements, key = { it.id }) { mv ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${mv.reason} (${if (mv.delta >= 0) "+${mv.delta}" else mv.delta})",
                                        fontWeight = FontWeight.Bold,
                                        color = if (mv.delta >= 0) UsdEmerald else OverdueCrimson,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = "${mv.quantityBefore} → ${mv.quantityAfter}",
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                if (mv.note.isNotBlank()) {
                                    Text(mv.note, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    text = TimeUtils.formatDateTime(mv.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
private fun ProductEditorDialog(
    initial: ProductEntity?,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, Double, Double, Double, Double, Int, String, String, Double, Double, Int) -> Unit
) {
    val strings = LocalKasaStrings.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var sku by remember { mutableStateOf(initial?.sku ?: "") }
    var category by remember { mutableStateOf(initial?.category ?: ProductCategory.CUISINE) }
    var costUsd by remember { mutableStateOf(initial?.costUsd?.toString() ?: "") }
    var costCdf by remember { mutableStateOf(initial?.costCdf?.toString() ?: "") }
    var priceUsd by remember { mutableStateOf(initial?.priceUsd?.toString() ?: "") }
    var priceCdf by remember { mutableStateOf(initial?.priceCdf?.toString() ?: "") }
    var instUsd by remember { mutableStateOf(initial?.installmentPriceUsd?.takeIf { it > 0.0 }?.toString() ?: "") }
    var instCdf by remember { mutableStateOf(initial?.installmentPriceCdf?.takeIf { it > 0.0 }?.toString() ?: "") }
    var stockQty by remember { mutableStateOf(initial?.stockQuantity?.toString() ?: "10") }
    var minThresh by remember { mutableStateOf((initial?.minStockThreshold ?: 5).toString()) }
    var videoUrl by remember { mutableStateOf(initial?.videoUrl ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) strings.addProduct else strings.editProduct) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.productName) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = sku,
                        onValueChange = { sku = it },
                        label = { Text(if (isArabic) "رمز SKU (اختياري)" else "Code SKU (Optionnel)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Text(strings.productCategoryLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProductCategory.ALL.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = costUsd,
                            onValueChange = { costUsd = it },
                            label = { Text(strings.costUsd) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = priceUsd,
                            onValueChange = { priceUsd = it },
                            label = { Text(strings.priceUsd) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = costCdf,
                            onValueChange = { costCdf = it },
                            label = { Text(strings.costCdf) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = priceCdf,
                            onValueChange = { priceCdf = it },
                            label = { Text(strings.priceCdf) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = instUsd,
                            onValueChange = { instUsd = it },
                            label = { Text(if (isArabic) "سعر التقسيط USD" else "Prix Crédit USD") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = instCdf,
                            onValueChange = { instCdf = it },
                            label = { Text(if (isArabic) "سعر التقسيط CDF" else "Prix Crédit CDF") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = stockQty,
                            onValueChange = { stockQty = it },
                            label = { Text(strings.stockQuantity) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = minThresh,
                            onValueChange = { minThresh = it },
                            label = { Text(if (isArabic) "حد التنبيه" else "Seuil Alerte") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = videoUrl,
                        onValueChange = { videoUrl = it },
                        label = { Text(strings.videoUrl) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            initial?.id ?: 0L,
                            name,
                            category,
                            costUsd.toDoubleOrNull() ?: 0.0,
                            costCdf.toDoubleOrNull() ?: 0.0,
                            priceUsd.toDoubleOrNull() ?: 0.0,
                            priceCdf.toDoubleOrNull() ?: 0.0,
                            stockQty.toIntOrNull() ?: 0,
                            videoUrl,
                            sku,
                            instUsd.toDoubleOrNull() ?: 0.0,
                            instCdf.toDoubleOrNull() ?: 0.0,
                            (minThresh.toIntOrNull() ?: 5).coerceAtLeast(1)
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
            ) {
                Text(strings.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SupplierDebtEditorDialog(
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onSave: (supplierName: String, phone: String, description: String, currency: String, amount: Double, dueDays: Int) -> Unit
) {
    val strings = LocalKasaStrings.current
    var supplierName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(CurrencyCode.USD) }
    var currencyExpanded by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    var dueDaysText by remember { mutableStateOf("30") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addSupplierDebt) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = supplierName,
                    onValueChange = { supplierName = it },
                    label = { Text(strings.supplierNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(strings.phone) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(if (isArabic) "الوصف / البضاعة" else "Description / Facture") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(
                    expanded = currencyExpanded,
                    onExpandedChange = { currencyExpanded = !currencyExpanded }
                ) {
                    OutlinedTextField(
                        value = currency,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(if (isArabic) "العملة" else "Devise") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = currencyExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = currencyExpanded,
                        onDismissRequest = { currencyExpanded = false }
                    ) {
                        listOf(CurrencyCode.USD, CurrencyCode.CDF).forEach { code ->
                            DropdownMenuItem(
                                text = { Text(code) },
                                onClick = {
                                    currency = code
                                    currencyExpanded = false
                                }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text(if (isArabic) "المبلغ" else "Montant") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dueDaysText,
                        onValueChange = { dueDaysText = it },
                        label = { Text(if (isArabic) "أيام الاستحقاق" else "Échéance (j)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    val days = (dueDaysText.toIntOrNull() ?: 30).coerceAtLeast(1)
                    if (supplierName.isNotBlank() && amount > 0.0) {
                        onSave(supplierName, phone, description, currency, amount, days)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SovereignGold)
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
private fun SupplierDebtPaymentDialog(
    debt: SupplierDebtEntity,
    isArabic: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (amount: Double, note: String) -> Unit
) {
    val strings = LocalKasaStrings.current
    var amountText by remember { mutableStateOf(debt.remainingAmount.toString()) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${strings.paySupplierDebt} · ${debt.supplierName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isArabic) {
                        "المتبقي للسداد: ${debt.remainingAmount} ${debt.currency}"
                    } else {
                        "Reste à payer : ${debt.remainingAmount} ${debt.currency}"
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = SovereignGold
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("${strings.paymentAmount} (${debt.currency})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    if (amt > 0.0) {
                        onConfirm(amt, note)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = UsdEmerald)
            ) {
                Text(strings.confirmPayment)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

