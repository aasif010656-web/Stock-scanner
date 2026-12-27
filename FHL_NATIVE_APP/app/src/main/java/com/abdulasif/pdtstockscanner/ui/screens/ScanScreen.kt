package com.abdulasif.pdtstockscanner.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abdulasif.pdtstockscanner.data.CatalogParser
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.data.ProductRow
import com.abdulasif.pdtstockscanner.ui.components.BarcodeDialog
import com.abdulasif.pdtstockscanner.ui.components.DetailLine
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.components.StatTile
import com.abdulasif.pdtstockscanner.ui.components.StockQtyBadge
import com.abdulasif.pdtstockscanner.ui.theme.FhlBrandRed
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockGreen
import com.abdulasif.pdtstockscanner.ui.theme.StockRed
import com.abdulasif.pdtstockscanner.ui.theme.StockYellow

@Composable
fun ScanScreen(
    state: FhlUiState,
    repo: FhlRepository,
    onRequestEditProduct: (ProductRow) -> Unit
) {
    val context = LocalContext.current
    val visibleRows = remember(state.allRows, state.user) { state.visibleRows() }
    val stats = remember(visibleRows, state.stockOverrides, state.scanLog) {
        var inStock = 0
        var lowStock = 0
        var outStock = 0
        visibleRows.forEach { r ->
            val q = state.effectiveQty(r)
            when {
                q > 20 -> inStock++
                q >= 5 -> lowStock++
                else -> outStock++
            }
        }
        val scanned = state.scanLog.count { it.deviceId == state.deviceId }
        listOf(visibleRows.size, inStock, lowStock, outStock, scanned)
    }

    var addProductOpen by remember { mutableStateOf(false) }
    var barcodeDialogTarget by remember { mutableStateOf<ProductRow?>(null) }

    val suggestions = remember(state.manualInput, visibleRows) {
        val q = CatalogParser.normalizeSearch(state.manualInput)
        if (q.length < 2) emptyList()
        else visibleRows.filter { r ->
            r.barcode.contains(q, ignoreCase = true) ||
                r.productCode.contains(q, ignoreCase = true) ||
                r.description.lowercase().contains(q) ||
                r.extraBarcodes.any { it.contains(q, ignoreCase = true) }
        }.take(8)
    }

    barcodeDialogTarget?.let { p ->
        BarcodeDialog(
            barcode = p.barcode,
            title = p.description.ifBlank { p.barcode },
            onDismiss = { barcodeDialogTarget = null }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Dashboard bento summary tiles
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Visible Items", CatalogParser.formatInt(stats[0].toDouble()), modifier = Modifier.weight(1f))
                StatTile("Healthy (>20)", CatalogParser.formatInt(stats[1].toDouble()), accent = StockGreen, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Low (5-20)", CatalogParser.formatInt(stats[2].toDouble()), accent = StockYellow, modifier = Modifier.weight(1f))
                StatTile("Critical (<5)", CatalogParser.formatInt(stats[3].toDouble()), accent = StockRed, modifier = Modifier.weight(1f))
                StatTile("Scanned", CatalogParser.formatInt(stats[4].toDouble()), accent = LocalFhlTheme.current.accentColor, modifier = Modifier.weight(1f))
            }
        }

        // Camera Scan CTA + Undo
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { repo.setScannerOpen(true) },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FhlBrandRed, contentColor = Color.White)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan Barcode / QR", fontWeight = FontWeight.Bold)
                }
                if (state.lastUndo != null) {
                    OutlinedButton(
                        onClick = { repo.undoLastScan() },
                        modifier = Modifier.height(54.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.Undo, contentDescription = "Undo")
                    }
                }
            }
        }

        // Manual lookup input
        item {
            OutlinedTextField(
                value = state.manualInput,
                onValueChange = { repo.setManualInput(it) },
                label = { Text("Barcode, Art Code or Description") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.manualInput.isNotEmpty()) {
                        IconButton(onClick = { repo.setManualInput(""); repo.cancelMatch() }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { repo.lookupBarcode(state.manualInput, fromCamera = false) }),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            if (state.manualInput.isNotBlank() && state.matchedRow == null && state.notFoundCode == null) {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { repo.lookupBarcode(state.manualInput, fromCamera = false) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Lookup \"${state.manualInput.take(24)}\"")
                }
            }
        }

        // Live suggestions
        if (suggestions.isNotEmpty() && state.matchedRow == null) {
            item {
                Text("Matching products — tap to select", style = MaterialTheme.typography.labelMedium, color = MutedText)
            }
            items(suggestions, key = { it.sl + it.barcode }) { row ->
                FhlCard(onClick = { repo.selectMatchedRow(row) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.description, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${row.displayBrand} • ${row.barcode}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                        }
                        Spacer(Modifier.width(8.dp))
                        StockQtyBadge(state.effectiveQty(row))
                    }
                }
            }
        }

        // Multiple matches picker
        if (state.multiMatches.isNotEmpty()) {
            item {
                Text("Multiple products matched — pick one", style = MaterialTheme.typography.titleMedium, color = StockYellow)
            }
            items(state.multiMatches, key = { "m_" + it.sl + it.barcode }) { row ->
                FhlCard(onClick = { repo.selectMatchedRow(row) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.description, fontWeight = FontWeight.SemiBold)
                            Text("${row.displayBrand} • ${row.party} • ${row.barcode}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                        }
                        StockQtyBadge(state.effectiveQty(row))
                    }
                }
            }
        }

        // Not found + Add product form
        if (state.notFoundCode != null) {
            item {
                FhlCard {
                    Text("Barcode not found: ${state.notFoundCode}", style = MaterialTheme.typography.titleMedium, color = StockRed)
                    Spacer(Modifier.height(6.dp))
                    Text("Check the code or add it as a new product.", style = MaterialTheme.typography.bodySmall, color = MutedText)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { repo.cancelMatch(); addProductOpen = false }, modifier = Modifier.weight(1f)) {
                            Text("Dismiss")
                        }
                        Button(
                            onClick = { addProductOpen = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Product")
                        }
                    }
                }
            }
            if (addProductOpen) {
                item {
                    AddProductInlineForm(
                        initialBarcode = state.notFoundCode,
                        onCancel = { addProductOpen = false },
                        onSave = { bc, desc, brand, art, qty, pCode, pName ->
                            repo.addProduct(bc, desc, brand, art, qty, pCode, pName)
                            addProductOpen = false
                        }
                    )
                }
            }
        }

        // Matched product card
        state.matchedRow?.let { row ->
            item {
                val qty = state.effectiveQty(row)
                val price = state.priceFor(row)
                val isStaffOrAdmin = state.user?.isStaffOrAdmin == true

                FhlCard {
                    if (state.duplicateScan != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = StockYellow.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, StockYellow.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        ) {
                            Text(
                                "Already scanned on this device (Qty: ${state.duplicateScan.scannedQty}). Saving will merge.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StockYellow,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.description, style = MaterialTheme.typography.titleLarge)
                            Text(row.displayBrand, style = MaterialTheme.typography.bodySmall, color = LocalFhlTheme.current.accentColor)
                        }
                        Spacer(Modifier.width(8.dp))
                        StockQtyBadge(qty)
                    }

                    Spacer(Modifier.height(10.dp))
                    DetailLine("Barcode(s)", row.allBarcodes.joinToString(", "))
                    DetailLine("Art Code", row.productCode)
                    if (price.isNotBlank()) DetailLine("Price", CatalogParser.formatMoney(price))
                    if (isStaffOrAdmin) {
                        if (row.wac.isNotBlank()) DetailLine("WAC", CatalogParser.formatMoney(row.wac))
                        if (row.llc.isNotBlank()) DetailLine("LLC", CatalogParser.formatMoney(row.llc))
                    }
                    DetailLine("Party", listOf(row.party, row.partyName).filter { it.isNotBlank() }.joinToString(" — "))
                    DetailLine("GRN", listOf(row.grnNumber, row.grnDate).filter { it.isNotBlank() }.joinToString(" • "))
                    DetailLine("Last Sale", row.saleDate)
                    if (row.ageDays.isNotBlank()) DetailLine("Age Days", row.ageDays)

                    Spacer(Modifier.height(14.dp))
                    Text("Scanned Quantity", style = MaterialTheme.typography.labelMedium, color = MutedText)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalIconButton(onClick = { repo.setScannedQty(state.scannedQty - 1) }) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease")
                        }
                        OutlinedTextField(
                            value = state.scannedQty.toString(),
                            onValueChange = { v -> v.toIntOrNull()?.let { repo.setScannedQty(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(onClick = { repo.setScannedQty(state.scannedQty + 1) }) {
                            Icon(Icons.Default.Add, contentDescription = "Increase")
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { repo.cancelMatch() }, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = { repo.saveCurrentScan() },
                            modifier = Modifier.weight(1.4f),
                            colors = ButtonDefaults.buttonColors(containerColor = StockGreen, contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Scan", fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { barcodeDialogTarget = row }) {
                            Icon(Icons.Default.QrCode2, contentDescription = "View barcode")
                        }
                        IconButton(onClick = {
                            val summary = "${row.description}\nBarcode: ${row.barcode}\nBrand: ${row.displayBrand}\nStock: ${CatalogParser.formatInt(qty)}" +
                                if (price.isNotBlank()) "\nPrice: ${CatalogParser.formatMoney(price)}" else ""
                            ExportUtil.copyToClipboard(context, "Product", summary)
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                        }
                        IconButton(onClick = {
                            val summary = "${row.description}\nBarcode: ${row.barcode}\nBrand: ${row.displayBrand}\nStock: ${CatalogParser.formatInt(qty)}" +
                                if (price.isNotBlank()) "\nPrice: ${CatalogParser.formatMoney(price)}" else ""
                            ExportUtil.shareText(context, summary, "Share product")
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                        if (isStaffOrAdmin) {
                            IconButton(onClick = { onRequestEditProduct(row) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit product")
                            }
                            TextButtonChip("A4") { repo.addToA4Queue(row) }
                            TextButtonChip("A7") { repo.addToA7Queue(row) }
                        }
                    }
                }
            }
        }

        // Quick tip / role notice
        item {
            Spacer(Modifier.height(6.dp))
            FhlCard {
                Text("Operator: ${state.operatorName.ifBlank { state.user?.username ?: "-" }}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Device: ${state.deviceName} • Role: ${state.user?.role?.replaceFirstChar { it.uppercase() } ?: "-"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedText
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TextButtonChip(label: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = LocalFhlTheme.current.accentColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, LocalFhlTheme.current.accentColor.copy(alpha = 0.45f)),
        modifier = Modifier.clickable { onClick() }.padding(vertical = 2.dp)
    ) {
        Text(
            label,
            color = LocalFhlTheme.current.accentColor,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun AddProductInlineForm(
    initialBarcode: String,
    onCancel: () -> Unit,
    onSave: (String, String, String, String, String, String, String) -> Unit
) {
    var bc by remember { mutableStateOf(initialBarcode) }
    var desc by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var art by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("0") }
    var party by remember { mutableStateOf("") }
    var partyName by remember { mutableStateOf("") }

    FhlCard {
        Text("Add New Product", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(bc, { bc = it }, label = { Text("Barcode *") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(desc, { desc = it }, label = { Text("Description *") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(brand, { brand = it }, label = { Text("Brand *") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(art, { art = it }, label = { Text("Art Code") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(qty, { qty = it }, label = { Text("Opening Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f), singleLine = true)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(party, { party = it }, label = { Text("Party Code") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(partyName, { partyName = it }, label = { Text("Party Name") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(onClick = { onSave(bc, desc, brand, art, qty, party, partyName) }, modifier = Modifier.weight(1f)) {
                Text("Save Product")
            }
        }
    }
}
