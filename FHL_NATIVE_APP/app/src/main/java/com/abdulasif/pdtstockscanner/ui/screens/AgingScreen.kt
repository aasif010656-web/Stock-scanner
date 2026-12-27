package com.abdulasif.pdtstockscanner.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.ui.components.EmptyState
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.components.StatTile
import com.abdulasif.pdtstockscanner.ui.components.StockQtyBadge
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockRed
import com.abdulasif.pdtstockscanner.ui.theme.StockYellow

@Composable
fun AgingScreen(state: FhlUiState) {
    val context = LocalContext.current
    val visibleRows = remember(state.allRows, state.user, state.stockOverrides) {
        state.visibleRows().filter { state.effectiveQty(it) > 0 }
    }
    var expandedParty by remember { mutableStateOf<String?>(null) }

    val grouped = remember(visibleRows) {
        visibleRows.groupBy { row ->
            val code = row.party.ifBlank { "UNASSIGNED" }
            val name = row.partyName.ifBlank { code }
            "$code|$name"
        }.entries.sortedByDescending { entry -> entry.value.maxOfOrNull { it.ageInt } ?: 0 }
    }

    val aged90 = remember(visibleRows) { visibleRows.count { it.ageInt >= 90 } }
    val aged180 = remember(visibleRows) { visibleRows.count { it.ageInt >= 180 } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("In-Stock SKUs", CatalogParser.formatInt(visibleRows.size.toDouble()), modifier = Modifier.weight(1f))
                StatTile("90+ Days", CatalogParser.formatInt(aged90.toDouble()), accent = StockYellow, modifier = Modifier.weight(1f))
                StatTile("180+ Days", CatalogParser.formatInt(aged180.toDouble()), accent = StockRed, modifier = Modifier.weight(1f))
            }
        }
        item {
            Button(
                onClick = {
                    val sb = StringBuilder("Party,Party Name,Barcode,Description,Brand,Qty,Age Days,Last Sale,Sold 30d\n")
                    visibleRows.sortedByDescending { it.ageInt }.forEach { r ->
                        sb.append(
                            listOf(
                                r.party, r.partyName, r.barcode, r.description, r.displayBrand,
                                CatalogParser.formatInt(state.effectiveQty(r)),
                                r.ageDays, r.saleDate,
                                CatalogParser.formatInt(state.recentSaleQty(r.barcode, 30))
                            ).joinToString(",") { ExportUtil.csvEscape(it) }
                        ).append("\n")
                    }
                    ExportUtil.shareCsv(context, "FHL_Aging_Report.csv", sb.toString())
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export Aging CSV")
            }
        }

        if (grouped.isEmpty()) {
            item { EmptyState("No aging stock", "No positive-stock items are visible for your role.") }
        } else {
            items(grouped, key = { it.key }) { (key, rows) ->
                val parts = key.split('|', limit = 2)
                val pCode = parts[0]
                val pName = parts.getOrElse(1) { pCode }
                val expanded = expandedParty == key
                val totalQty = rows.sumOf { state.effectiveQty(it) }
                val oldest = rows.maxOfOrNull { it.ageInt } ?: 0

                FhlCard(onClick = { expandedParty = if (expanded) null else key }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("$pCode — $pName", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${rows.size} SKU(s) • Qty ${CatalogParser.formatInt(totalQty)} • Oldest ${oldest}d",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (oldest >= 180) StockRed else if (oldest >= 90) StockYellow else MutedText
                            )
                        }
                        IconButton(onClick = {
                            val text = buildString {
                                appendLine("FHL Aging — $pCode ($pName)")
                                rows.sortedByDescending { it.ageInt }.take(25).forEach { r ->
                                    appendLine("• ${r.description} | Qty ${CatalogParser.formatInt(state.effectiveQty(r))} | Age ${r.ageDays}d")
                                }
                            }
                            ExportUtil.shareText(context, text, "Share aging for $pCode")
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share party aging")
                        }
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MutedText)
                    }
                    if (expanded) {
                        Spacer(Modifier.height(8.dp))
                        rows.sortedByDescending { it.ageInt }.forEach { r ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(r.description, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val sold30 = state.recentSaleQty(r.barcode, 30)
                                    Text(
                                        "${r.barcode} • Age ${r.ageDays.ifBlank { "0" }}d • Sale: ${r.saleDate.ifBlank { "-" }}" +
                                            if (sold30 > 0) " • Sold 30d: ${CatalogParser.formatInt(sold30)}" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LocalFhlTheme.current.accentColor
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                StockQtyBadge(state.effectiveQty(r))
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}
