package com.abdulasif.pdtstockscanner.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abdulasif.pdtstockscanner.data.CatalogParser
import com.abdulasif.pdtstockscanner.data.DataSubTab
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.ui.components.EmptyState
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DataScreen(state: FhlUiState, repo: FhlRepository) {
    val context = LocalContext.current
    val isStaffOrAdmin = state.user?.isStaffOrAdmin == true
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }

    var a4Name by remember { mutableStateOf("") }
    var a7Name by remember { mutableStateOf("") }

    // Export column selections
    var colBarcode by remember { mutableStateOf(true) }
    var colArt by remember { mutableStateOf(true) }
    var colDesc by remember { mutableStateOf(true) }
    var colQty by remember { mutableStateOf(false) }
    var colPrice by remember { mutableStateOf(true) }
    var colWac by remember { mutableStateOf(false) }
    var colLlc by remember { mutableStateOf(false) }
    var colParty by remember { mutableStateOf(false) }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
            } ?: "Imported.pdf"
            repo.importLocalPdf(uri, name)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DataSubTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.dataSubTab == tab,
                        onClick = { repo.setDataSubTab(tab) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }

        when (state.dataSubTab) {
            DataSubTab.A4 -> {
                if (isStaffOrAdmin) {
                    item {
                        FhlCard {
                            Text("A4 Label Queue (${state.a4Queue.size})", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text("Add items from Scan or Brands tab. Generates native 5-per-page A4 PDF with ZXing barcodes.", style = MaterialTheme.typography.bodySmall, color = MutedText)
                            if (state.a4Queue.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(a4Name, { a4Name = it }, label = { Text("Batch Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                state.a4Queue.forEachIndexed { idx, item ->
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.description, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                            Text(item.barcode, style = MaterialTheme.typography.bodySmall, color = MutedText)
                                        }
                                        OutlinedTextField(
                                            value = item.price,
                                            onValueChange = { repo.updateA4QueuePrice(idx, it) },
                                            label = { Text("Price") },
                                            singleLine = true,
                                            modifier = Modifier.width(96.dp)
                                        )
                                        IconButton(onClick = { repo.removeA4QueueItem(idx) }) {
                                            Icon(Icons.Default.Close, contentDescription = "Remove")
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { repo.clearA4Queue() }, modifier = Modifier.weight(1f)) { Text("Clear") }
                                    Button(onClick = { repo.saveAndOpenA4Pdf(a4Name); a4Name = "" }, modifier = Modifier.weight(1.4f)) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Generate PDF")
                                    }
                                }
                            }
                        }
                    }
                }
                item { Text("Saved A4 Sheets (${state.a4Excels.size})", style = MaterialTheme.typography.titleMedium, color = MutedText) }
                if (state.a4Excels.isEmpty()) {
                    item { EmptyState("No A4 sheets yet", "Create one from your queue above.") }
                } else {
                    items(state.a4Excels, key = { it.id }) { rec ->
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${rec.rows.size} label(s) • ${rec.pageCount} page(s) • ${rec.sender} • ${fmt.format(Date(rec.ts))}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                }
                                IconButton(onClick = {
                                    if (rec.base64Pdf.isNotBlank()) {
                                        ExportUtil.openPdfBase64InNativeViewer(context, rec.base64Pdf, rec.name)
                                    } else {
                                        val (f, _) = ExportUtil.generateA4LabelPdf(context, rec.name, rec.rows)
                                        ExportUtil.openPdfInNativeViewer(context, f, rec.name)
                                    }
                                }) { Icon(Icons.Default.PictureAsPdf, contentDescription = "Open PDF", tint = LocalFhlTheme.current.accentColor) }
                                if (isStaffOrAdmin) {
                                    IconButton(onClick = { repo.deleteA4Record(rec.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DataSubTab.A7 -> {
                if (isStaffOrAdmin) {
                    item {
                        FhlCard {
                            Text("A7 Batch Queue (${state.a7Queue.size})", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text("Add items from Scan or Brands tab. Saves to Supabase & exports CSV.", style = MaterialTheme.typography.bodySmall, color = MutedText)
                            if (state.a7Queue.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(a7Name, { a7Name = it }, label = { Text("Batch Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(6.dp))
                                state.a7Queue.forEachIndexed { idx, item ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${item.description} (${item.price.ifBlank { "-" }})", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        IconButton(onClick = { repo.removeA7QueueItem(idx) }) { Icon(Icons.Default.Close, contentDescription = "Remove") }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { repo.clearA7Queue() }, modifier = Modifier.weight(1f)) { Text("Clear") }
                                    Button(onClick = { repo.saveA7Batch(a7Name); a7Name = "" }, modifier = Modifier.weight(1.3f)) { Text("Save Batch") }
                                }
                            }
                        }
                    }
                }
                item { Text("Saved A7 Batches (${state.a7Excels.size})", style = MaterialTheme.typography.titleMedium, color = MutedText) }
                if (state.a7Excels.isEmpty()) {
                    item { EmptyState("No A7 batches yet", "Saved A7 label batches appear here.") }
                } else {
                    items(state.a7Excels, key = { it.id }) { rec ->
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.titleMedium)
                                    Text("${rec.rows.size} item(s) • ${rec.sender} • ${fmt.format(Date(rec.ts))}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                }
                                IconButton(onClick = {
                                    val sb = StringBuilder("Barcode,Description,Price\n")
                                    rec.rows.forEach {
                                        sb.append("${ExportUtil.csvEscape(it.barcode)},${ExportUtil.csvEscape(it.description)},${ExportUtil.csvEscape(it.price)}\n")
                                    }
                                    ExportUtil.shareCsv(context, "${rec.name}.csv", sb.toString())
                                }) { Icon(Icons.Default.Share, contentDescription = "Export CSV") }
                                if (isStaffOrAdmin) {
                                    IconButton(onClick = { repo.deleteA7Record(rec.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DataSubTab.PDFS -> {
                if (isStaffOrAdmin) {
                    item {
                        Button(
                            onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import PDF to Cloud")
                        }
                    }
                }
                if (state.pdfImports.isEmpty()) {
                    item { EmptyState("No PDF imports", "Imported PDFs open in the native offline PDF viewer.") }
                } else {
                    items(state.pdfImports, key = { it.id }) { rec ->
                        FhlCard(onClick = { repo.openPdfImport(rec) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = LocalFhlTheme.current.accentColor)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${rec.uploadedBy.ifBlank { "Staff" }} • ${rec.sizeBytes / 1024} KB", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                }
                                if (isStaffOrAdmin) {
                                    IconButton(onClick = { repo.deletePdfImport(rec.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            DataSubTab.REPORTS -> {
                if (state.loadedReportName != null) {
                    item {
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(state.loadedReportName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                IconButton(onClick = { repo.closeReportPreview() }) { Icon(Icons.Default.Close, contentDescription = "Close") }
                            }
                            if (state.loadingReport) {
                                CircularProgressIndicator(modifier = Modifier.padding(16.dp))
                            } else {
                                Text("${state.loadedReportRows.size} row(s) loaded", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                if (state.loadedReportRows.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedButton(onClick = {
                                        val headers = state.loadedReportRows.first().keys.toList()
                                        val sb = StringBuilder(headers.joinToString(",") { ExportUtil.csvEscape(it) } + "\n")
                                        state.loadedReportRows.forEach { row ->
                                            sb.append(headers.joinToString(",") { ExportUtil.csvEscape(row[it] ?: "") } + "\n")
                                        }
                                        ExportUtil.shareCsv(context, "${state.loadedReportName}.csv", sb.toString())
                                    }) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Export CSV")
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(state.loadedReportRows.take(200)) { _, rowMap ->
                        FhlCard {
                            rowMap.entries.take(6).forEach { (k, v) ->
                                Text("$k: $v", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else if (state.reports.isEmpty()) {
                    item { EmptyState("No reports found", "Synced reports from Supabase appear here.") }
                } else {
                    items(state.reports, key = { it.id }) { rep ->
                        FhlCard(onClick = { repo.loadReportRows(rep) }) {
                            Text(rep.name, style = MaterialTheme.typography.titleMedium)
                            Text("${rep.rowCount} rows • ${rep.createdBy}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                        }
                    }
                }
            }

            DataSubTab.EXPORT -> {
                item {
                    FhlCard {
                        Text("Custom CSV Export (${state.exportQueue.size} items)", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text("Tap 'CSV+' on any item in Brands tab to queue it.", style = MaterialTheme.typography.bodySmall, color = MutedText)
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            ColToggle("Barcode", colBarcode) { colBarcode = it }
                            ColToggle("Art", colArt) { colArt = it }
                            ColToggle("Desc", colDesc) { colDesc = it }
                            ColToggle("Qty", colQty) { colQty = it }
                            ColToggle("Price", colPrice) { colPrice = it }
                            ColToggle("WAC", colWac) { colWac = it }
                            ColToggle("LLC", colLlc) { colLlc = it }
                            ColToggle("Party", colParty) { colParty = it }
                        }
                        if (state.exportQueue.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            state.exportQueue.forEachIndexed { i, item ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.row.description, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconButton(onClick = { repo.removeFromExportQueue(i) }) { Icon(Icons.Default.Close, contentDescription = "Remove") }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { repo.clearExportQueue() }, modifier = Modifier.weight(1f)) { Text("Clear") }
                                Button(onClick = {
                                    val headers = buildList {
                                        if (colBarcode) add("Barcode")
                                        if (colArt) add("Art Code")
                                        if (colDesc) add("Description")
                                        if (colQty) add("Stock Qty")
                                        if (colPrice) add("Price")
                                        if (colWac) add("WAC")
                                        if (colLlc) add("LLC")
                                        if (colParty) add("Party")
                                    }
                                    val sb = StringBuilder(headers.joinToString(",") + "\n")
                                    state.exportQueue.forEach { e ->
                                        val vals = buildList {
                                            if (colBarcode) add(e.row.barcode)
                                            if (colArt) add(e.row.productCode)
                                            if (colDesc) add(e.row.description)
                                            if (colQty) add(CatalogParser.formatInt(e.qty))
                                            if (colPrice) add(e.price)
                                            if (colWac) add(e.row.wac)
                                            if (colLlc) add(e.row.llc)
                                            if (colParty) add(e.row.party)
                                        }
                                        sb.append(vals.joinToString(",") { ExportUtil.csvEscape(it) } + "\n")
                                    }
                                    ExportUtil.shareCsv(context, "FHL_Custom_Export.csv", sb.toString())
                                }, modifier = Modifier.weight(1.3f)) {
                                    Text("Export CSV")
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ColToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 6.dp)) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
