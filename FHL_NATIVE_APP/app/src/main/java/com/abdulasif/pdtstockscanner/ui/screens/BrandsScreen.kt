package com.abdulasif.pdtstockscanner.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abdulasif.pdtstockscanner.data.BrandSort
import com.abdulasif.pdtstockscanner.data.CatalogParser
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.data.ProductRow
import com.abdulasif.pdtstockscanner.data.ProductSort
import com.abdulasif.pdtstockscanner.ui.components.BarcodeDialog
import com.abdulasif.pdtstockscanner.ui.components.ConfirmDialog
import com.abdulasif.pdtstockscanner.ui.components.DetailLine
import com.abdulasif.pdtstockscanner.ui.components.EmptyState
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.components.StockQtyBadge
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockRed

@Composable
fun BrandsScreen(
    state: FhlUiState,
    repo: FhlRepository,
    onRequestEditProduct: (ProductRow) -> Unit
) {
    val context = LocalContext.current
    val visibleRows = remember(state.allRows, state.user) { state.visibleRows() }
    val isStaffOrAdmin = state.user?.isStaffOrAdmin == true

    var expandedSl by remember { mutableStateOf<String?>(null) }
    var barcodeTarget by remember { mutableStateOf<ProductRow?>(null) }
    var priceTarget by remember { mutableStateOf<ProductRow?>(null) }
    var deleteTarget by remember { mutableStateOf<ProductRow?>(null) }

    barcodeTarget?.let { p ->
        BarcodeDialog(barcode = p.barcode, title = p.description, onDismiss = { barcodeTarget = null })
    }

    priceTarget?.let { p ->
        PriceUpdateDialog(
            row = p,
            currentPrice = state.priceFor(p),
            onDismiss = { priceTarget = null },
            onSave = { newPrice, notify ->
                repo.updatePrice(p, newPrice, notify)
                priceTarget = null
            }
        )
    }

    deleteTarget?.let { p ->
        ConfirmDialog(
            title = "Delete Product",
            message = "Remove \"${p.description}\" from custom catalog?",
            confirmText = "Delete",
            isDestructive = true,
            onConfirm = { repo.deleteProduct(p) },
            onDismiss = { deleteTarget = null }
        )
    }

    if (state.selectedBrand == null) {
        val partyOptions = remember(visibleRows) {
            visibleRows.map { it.party.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().sorted()
        }
        val filteredRows = remember(visibleRows, state.selectedPartyFilter) {
            if (state.selectedPartyFilter.isBlank()) visibleRows
            else visibleRows.filter { it.party.equals(state.selectedPartyFilter, ignoreCase = true) }
        }
        val brands = remember(filteredRows, state.brandQuery, state.brandSort) {
            val q = CatalogParser.normalizeSearch(state.brandQuery)
            val grouped = filteredRows.groupBy { it.displayBrand }
            grouped.entries
                .map { (name, items) -> Triple(name, items.size, items.sumOf { state.effectiveQty(it) }) }
                .filter { (name, _, _) -> q.isEmpty() || name.lowercase().contains(q) }
                .let { list ->
                    when (state.brandSort) {
                        BrandSort.COUNT -> list.sortedByDescending { it.second }
                        BrandSort.AZ -> list.sortedBy { it.first.lowercase() }
                        BrandSort.PARTY -> list.sortedBy { grouped[it.first]?.firstOrNull()?.party ?: "" }
                        BrandSort.RECENT -> list.sortedByDescending { grouped[it.first]?.firstOrNull()?.saleDate ?: "" }
                    }
                }
        }
        val globalSearchResults = remember(state.brandQuery, filteredRows) {
            val q = CatalogParser.normalizeSearch(state.brandQuery)
            if (q.length < 2) emptyList()
            else filteredRows.filter { r ->
                r.description.lowercase().contains(q) ||
                    r.barcode.contains(q, ignoreCase = true) ||
                    r.productCode.contains(q, ignoreCase = true) ||
                    r.extraBarcodes.any { it.contains(q, ignoreCase = true) }
            }.take(30)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            item {
                OutlinedTextField(
                    value = state.brandQuery,
                    onValueChange = { repo.setBrandQuery(it) },
                    label = { Text("Search brand, product, barcode…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.brandQuery.isNotEmpty()) {
                            IconButton(onClick = { repo.setBrandQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear") }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrandSort.entries.forEach { sort ->
                        FilterChip(
                            selected = state.brandSort == sort,
                            onClick = { repo.setBrandSort(sort) },
                            label = { Text(sort.label) }
                        )
                    }
                }
            }
            if (partyOptions.size > 1) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.selectedPartyFilter.isBlank(),
                            onClick = { repo.setPartyFilter("") },
                            label = { Text("All Parties") }
                        )
                        partyOptions.take(20).forEach { party ->
                            FilterChip(
                                selected = state.selectedPartyFilter == party,
                                onClick = { repo.setPartyFilter(party) },
                                label = { Text(party) }
                            )
                        }
                    }
                }
            }

            if (globalSearchResults.isNotEmpty()) {
                item {
                    Text("Matching products (${globalSearchResults.size})", style = MaterialTheme.typography.titleMedium, color = LocalFhlTheme.current.accentColor)
                }
                items(globalSearchResults, key = { "gs_${it.sl}_${it.barcode}" }) { row ->
                    BrandProductCard(
                        row = row,
                        state = state,
                        expanded = expandedSl == row.sl,
                        isStaffOrAdmin = isStaffOrAdmin,
                        onToggle = { expandedSl = if (expandedSl == row.sl) null else row.sl },
                        onShowBarcode = { barcodeTarget = row },
                        onEdit = { onRequestEditProduct(row) },
                        onEditPrice = { priceTarget = row },
                        onDelete = { deleteTarget = row },
                        onAddA4 = { repo.addToA4Queue(row) },
                        onAddA7 = { repo.addToA7Queue(row) },
                        onAddExport = { repo.addToExportQueue(row) },
                        onCopy = {
                            ExportUtil.copyToClipboard(context, "Product", "${row.description}\t${row.barcode}\t${CatalogParser.formatInt(state.effectiveQty(row))}\t${state.priceFor(row)}")
                        },
                        onShare = {
                            ExportUtil.shareText(context, "${row.description}\nBarcode: ${row.barcode}\nStock: ${CatalogParser.formatInt(state.effectiveQty(row))}")
                        }
                    )
                }
            }

            item {
                Text("Brands (${brands.size})", style = MaterialTheme.typography.titleMedium, color = MutedText)
            }
            if (brands.isEmpty()) {
                item { EmptyState("No brands found", "Try clearing your search or party filter.") }
            } else {
                items(brands, key = { it.first }) { (name, count, totalQty) ->
                    FhlCard(onClick = { repo.selectBrand(name) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("$count item(s) • Total qty: ${CatalogParser.formatInt(totalQty)}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                            }
                            Text("View ›", color = LocalFhlTheme.current.accentColor, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    } else {
        // Brand drill-down
        val brandName = state.selectedBrand
        val itemsInBrand = remember(visibleRows, brandName, state.productQuery, state.productSort) {
            val q = CatalogParser.normalizeSearch(state.productQuery)
            visibleRows
                .filter { it.displayBrand == brandName }
                .filter { r ->
                    q.isEmpty() || r.description.lowercase().contains(q) ||
                        r.barcode.contains(q, ignoreCase = true) ||
                        r.productCode.contains(q, ignoreCase = true)
                }
                .let { list ->
                    when (state.productSort) {
                        ProductSort.AZ -> list.sortedBy { it.description.lowercase() }
                        ProductSort.QTY_DESC -> list.sortedByDescending { state.effectiveQty(it) }
                        ProductSort.QTY_ASC -> list.sortedBy { state.effectiveQty(it) }
                    }
                }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    IconButton(onClick = { repo.selectBrand(null) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(brandName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${itemsInBrand.size} product(s)", style = MaterialTheme.typography.bodySmall, color = MutedText)
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = state.productQuery,
                    onValueChange = { repo.setProductQuery(it) },
                    label = { Text("Filter in $brandName…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProductSort.entries.forEach { s ->
                        FilterChip(
                            selected = state.productSort == s,
                            onClick = { repo.setProductSort(s) },
                            label = { Text(s.label) }
                        )
                    }
                }
            }
            items(itemsInBrand, key = { "${it.sl}_${it.barcode}" }) { row ->
                BrandProductCard(
                    row = row,
                    state = state,
                    expanded = expandedSl == row.sl,
                    isStaffOrAdmin = isStaffOrAdmin,
                    onToggle = { expandedSl = if (expandedSl == row.sl) null else row.sl },
                    onShowBarcode = { barcodeTarget = row },
                    onEdit = { onRequestEditProduct(row) },
                    onEditPrice = { priceTarget = row },
                    onDelete = { deleteTarget = row },
                    onAddA4 = { repo.addToA4Queue(row) },
                    onAddA7 = { repo.addToA7Queue(row) },
                    onAddExport = { repo.addToExportQueue(row) },
                    onCopy = {
                        ExportUtil.copyToClipboard(context, "Product", "${row.description}\t${row.barcode}\t${CatalogParser.formatInt(state.effectiveQty(row))}\t${state.priceFor(row)}")
                    },
                    onShare = {
                        ExportUtil.shareText(context, "${row.description}\nBarcode: ${row.barcode}\nStock: ${CatalogParser.formatInt(state.effectiveQty(row))}")
                    }
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun BrandProductCard(
    row: ProductRow,
    state: FhlUiState,
    expanded: Boolean,
    isStaffOrAdmin: Boolean,
    onToggle: () -> Unit,
    onShowBarcode: () -> Unit,
    onEdit: () -> Unit,
    onEditPrice: () -> Unit,
    onDelete: () -> Unit,
    onAddA4: () -> Unit,
    onAddA7: () -> Unit,
    onAddExport: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val qty = state.effectiveQty(row)
    val price = state.priceFor(row)
    FhlCard(onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(row.description, style = MaterialTheme.typography.titleMedium, maxLines = if (expanded) 4 else 2, overflow = TextOverflow.Ellipsis)
                Text("${row.barcode} • ${row.party.ifBlank { "No party" }}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                if (price.isNotBlank()) {
                    Text("Price: ${CatalogParser.formatMoney(price)}", style = MaterialTheme.typography.bodySmall, color = LocalFhlTheme.current.accentColor)
                }
            }
            Spacer(Modifier.width(8.dp))
            StockQtyBadge(qty)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MutedText)
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            DetailLine("SL", row.sl)
            DetailLine("Brand", row.displayBrand)
            DetailLine("Art Code", row.productCode)
            DetailLine("All Barcodes", row.allBarcodes.joinToString(", "))
            if (isStaffOrAdmin) {
                DetailLine("WAC", CatalogParser.formatMoney(row.wac))
                DetailLine("LLC", CatalogParser.formatMoney(row.llc))
            }
            DetailLine("Party Name", row.partyName)
            DetailLine("GRN", listOf(row.grnNumber, row.grnDate).filter { it.isNotBlank() }.joinToString(" • "))
            DetailLine("Sale Date", row.saleDate)
            DetailLine("Age Days", row.ageDays)
            val recentSold = state.recentSaleQty(row.barcode, 30)
            if (recentSold > 0) DetailLine("Sold (30d)", CatalogParser.formatInt(recentSold))

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onShowBarcode) { Icon(Icons.Default.QrCode2, contentDescription = "Barcode") }
                IconButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, contentDescription = "Copy") }
                IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Share") }
                if (isStaffOrAdmin) {
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, contentDescription = "Edit") }
                    IconButton(onClick = onEditPrice) { Icon(Icons.Default.PriceChange, contentDescription = "Price") }
                    TextButton(onClick = onAddA4) { Text("A4") }
                    TextButton(onClick = onAddA7) { Text("A7") }
                    TextButton(onClick = onAddExport) { Text("CSV+") }
                    if (row.isCustom) {
                        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceUpdateDialog(
    row: ProductRow,
    currentPrice: String,
    onDismiss: () -> Unit,
    onSave: (String, Boolean) -> Unit
) {
    var price by remember { mutableStateOf(currentPrice) }
    var notify by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalFhlTheme.current.panelColor,
        title = { Text("Update Price") },
        text = {
            Column {
                Text(row.description, style = MaterialTheme.typography.bodySmall, color = MutedText, maxLines = 2)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it },
                    label = { Text("Price") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = notify, onCheckedChange = { notify = it })
                    Text("Log party price-change notification", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(price, notify) }) { Text("Save Price") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun EditProductDialog(
    row: ProductRow,
    currentQty: Double,
    onDismiss: () -> Unit,
    onSave: (
        barcode: String, extras: String, desc: String, brand: String, art: String,
        qty: String, wac: String, llc: String, party: String, partyName: String,
        grnNo: String, grnDate: String, saleDate: String
    ) -> Unit
) {
    var bc by remember { mutableStateOf(row.barcode) }
    var extras by remember { mutableStateOf(row.extraBarcodes.joinToString(", ")) }
    var desc by remember { mutableStateOf(row.description) }
    var brand by remember { mutableStateOf(row.brand) }
    var art by remember { mutableStateOf(row.productCode) }
    var qty by remember { mutableStateOf(if (currentQty % 1.0 == 0.0) currentQty.toInt().toString() else currentQty.toString()) }
    var wac by remember { mutableStateOf(row.wac) }
    var llc by remember { mutableStateOf(row.llc) }
    var party by remember { mutableStateOf(row.party) }
    var partyName by remember { mutableStateOf(row.partyName) }
    var grnNo by remember { mutableStateOf(row.grnNumber) }
    var grnDate by remember { mutableStateOf(row.grnDate) }
    var saleDate by remember { mutableStateOf(row.saleDate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalFhlTheme.current.panelColor,
        title = { Text("Edit Product") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(bc, { bc = it }, label = { Text("Barcode *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(extras, { extras = it }, label = { Text("Extra Barcodes (comma)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("Description *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(brand, { brand = it }, label = { Text("Brand *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(art, { art = it }, label = { Text("Art Code") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(qty, { qty = it }, label = { Text("Stock Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(wac, { wac = it }, label = { Text("WAC") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(llc, { llc = it }, label = { Text("LLC") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(party, { party = it }, label = { Text("Party Code") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(partyName, { partyName = it }, label = { Text("Party Name") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(grnNo, { grnNo = it }, label = { Text("GRN No") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(grnDate, { grnDate = it }, label = { Text("GRN Date") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(saleDate, { saleDate = it }, label = { Text("Sale Date") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onSave(bc, extras, desc, brand, art, qty, wac, llc, party, partyName, grnNo, grnDate, saleDate) }) {
                Text("Save Changes")
            }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
