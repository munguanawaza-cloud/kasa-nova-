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
import com.example.data.local.ProductCategory
import com.example.data.local.ProductEntity
import com.example.data.local.StockMovementEntity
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
    onAdjustStock: (ProductEntity, Int) -> Unit
) {
    val strings = LocalKasaStrings.current
    val isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isAgentLocked = state.isCloudSignedIn && state.userClaims?.isAgent == true
    var selectedFilter by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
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

    Scaffold(
        floatingActionButton = {
            if (!isAgentLocked) {
                FloatingActionButton(
                    onClick = {
                        editingProduct = null
                        showAddDialog = true
                    },
                    containerColor = SovereignGold,
                    modifier = Modifier.testTag("add_product_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = strings.addProduct)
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
                    ProductCategory.MAISON to strings.categoryMaison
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
