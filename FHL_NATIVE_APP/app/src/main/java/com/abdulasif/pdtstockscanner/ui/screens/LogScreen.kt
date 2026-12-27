package com.abdulasif.pdtstockscanner.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.abdulasif.pdtstockscanner.data.CatalogParser
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.data.LogSubTab
import com.abdulasif.pdtstockscanner.data.ScanLogEntry
import com.abdulasif.pdtstockscanner.ui.components.ConfirmDialog
import com.abdulasif.pdtstockscanner.ui.components.EmptyState
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockGreen
import com.abdulasif.pdtstockscanner.ui.theme.StockRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogScreen(state: FhlUiState, repo: FhlRepository) {
    val context = LocalContext.current
    val isStaffOrAdmin = state.user?.isStaffOrAdmin == true
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }

    var searchQuery by remember { mutableStateOf("") }
    var deviceFilter by remember { mutableStateOf("") }
    var pricePartyFilter by remember { mutableStateOf("") }
    var editEntry by remember { mutableStateOf<ScanLogEntry?>(null) }
    var confirmClearScans by remember { mutableStateOf(false) }
    var confirmClearPrices by remember { mutableStateOf(false) }

    LaunchedEffect(state.logSubTab) {
        if (state.logSubTab == LogSubTab.NOTIFICATIONS) repo.markNotificationsRead()
    }

    editEntry?.let { entry ->
        var qtyText by remember { mutableStateOf(entry.scannedQty.toString()) }
        AlertDialog(
            onDismissRequest = { editEntry = null },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Edit Scanned Qty") },
            text = {
                Column {
                    Text(entry.desc, style = MaterialTheme.typography.bodySmall, color = MutedText, maxLines = 2)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    qtyText.toIntOrNull()?.let { repo.updateScanLogQty(entry.id, it) }
                    editEntry = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editEntry = null }) { Text("Cancel") } }
        )
    }

    if (confirmClearScans) {
        ConfirmDialog(
            title = "Clear Scan Log",
            message = "Delete all scan log entries? They will be tombstoned across sync.",
            confirmText = "Clear All",
            isDestructive = true,
            onConfirm = { repo.clearScanLog() },
            onDismiss = { confirmClearScans = false }
        )
    }
    if (confirmClearPrices) {
        ConfirmDialog(
            title = "Clear Price Change Log",
            message = "Delete all price-change notifications?",
            confirmText = "Clear All",
            isDestructive = true,
            onConfirm = { repo.deleteAllPriceNotifications() },
            onDismiss = { confirmClearPrices = false }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogSubTab.entries.forEach { tab ->
                    val label = when (tab) {
                        LogSubTab.SCANS -> "Scans (${state.scanLog.size})"
                        LogSubTab.PRICES -> "Prices (${state.visiblePriceNotifications().size})"
                        LogSubTab.NOTIFICATIONS -> "Alerts (${state.visibleAppNotifications().size})"
                    }
                    FilterChip(
                        selected = state.logSubTab == tab,
                        onClick = { repo.setLogSubTab(tab) },
                        label = { Text(label) }
                    )
                }
            }
        }

        when (state.logSubTab) {
            LogSubTab.SCANS -> {
                val devices = state.scanLog.map { it.deviceName.ifBlank { it.deviceId } }.filter { it.isNotBlank() }.distinct()
                val q = CatalogParser.normalizeSearch(searchQuery)
                val filtered = state.scanLog.filter { e ->
                    (deviceFilter.isBlank() || e.deviceName.ifBlank { e.deviceId } == deviceFilter) &&
                        (q.isEmpty() || e.desc.lowercase().contains(q) || e.barcode.contains(q, ignoreCase = true) || e.brand.lowercase().contains(q))
                }
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search scan log…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Clear, contentDescription = "Clear") }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (devices.size > 1) {
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = deviceFilter.isBlank(), onClick = { deviceFilter = "" }, label = { Text("All Devices") })
                            devices.forEach { d ->
                                FilterChip(selected = deviceFilter == d, onClick = { deviceFilter = d }, label = { Text(d) })
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val sb = StringBuilder("Timestamp,Barcode,Art Code,Description,Brand,Party,Ref Qty,Scanned Qty,Device\n")
                                filtered.forEach { e ->
                                    sb.append(
                                        listOf(e.ts, e.barcode, e.code, e.desc, e.brand, e.party, e.refQty.toString(), e.scannedQty.toString(), e.deviceName)
                                            .joinToString(",") { ExportUtil.csvEscape(it) }
                                    ).append("\n")
                                }
                                ExportUtil.shareCsv(context, "FHL_Scan_Log.csv", sb.toString())
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export CSV")
                        }
                        if (isStaffOrAdmin && state.scanLog.isNotEmpty()) {
                            OutlinedButton(onClick = { confirmClearScans = true }) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = StockRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Clear", color = StockRed)
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item { EmptyState("No scans logged", "Saved barcode scans appear here and sync across devices.") }
                } else {
                    items(filtered, key = { it.id }) { e ->
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(e.desc.ifBlank { e.barcode }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${e.barcode} • ${e.brand} • ${e.deviceName.ifBlank { "Device" }}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                    Text(
                                        "Scanned: ${e.scannedQty}  (Ref: ${CatalogParser.formatInt(e.refQty)}) • ${e.ts.take(16).replace('T', ' ')}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LocalFhlTheme.current.accentColor,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(onClick = { editEntry = e }) { Icon(Icons.Default.Edit, contentDescription = "Edit qty") }
                                IconButton(onClick = { repo.deleteScanLogEntry(e.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed) }
                            }
                        }
                    }
                }
            }

            LogSubTab.PRICES -> {
                val list = state.visiblePriceNotifications()
                val parties = list.map { it.party.uppercase() }.filter { it.isNotEmpty() }.distinct().sorted()
                val filtered = list.filter { pricePartyFilter.isBlank() || it.party.equals(pricePartyFilter, ignoreCase = true) }
                item {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = pricePartyFilter.isBlank(), onClick = { pricePartyFilter = "" }, label = { Text("All Parties") })
                        parties.forEach { p ->
                            FilterChip(selected = pricePartyFilter == p, onClick = { pricePartyFilter = p }, label = { Text(p) })
                        }
                    }
                    if (isStaffOrAdmin && list.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { confirmClearPrices = true }) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = StockRed)
                            Spacer(Modifier.width(6.dp))
                            Text("Clear All Price Logs", color = StockRed)
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item { EmptyState("No price changes", "Price updates logged for your parties appear here.") }
                } else {
                    items(filtered, key = { it.id }) { p ->
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.description.ifBlank { p.barcode }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                    Text("${p.party} • ${p.barcode} • ${fmt.format(Date(p.ts))}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                    Text("${p.oldPrice.ifBlank { "—" }} → ${p.newPrice}", style = MaterialTheme.typography.bodyMedium, color = StockGreen, fontWeight = FontWeight.Bold)
                                }
                                if (isStaffOrAdmin) {
                                    IconButton(onClick = { repo.deletePriceNotification(p.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            LogSubTab.NOTIFICATIONS -> {
                val notifs = state.visibleAppNotifications()
                if (notifs.isEmpty()) {
                    item { EmptyState("No notifications", "Announcements and activity alerts show up here.") }
                } else {
                    items(notifs, key = { it.id }) { n ->
                        FhlCard {
                            Text(n.title, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(n.message, style = MaterialTheme.typography.bodyMedium, color = MutedText)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${n.sender.ifBlank { "System" }} • ${if (n.ts > 0) fmt.format(Date(n.ts)) else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalFhlTheme.current.accentColor
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
