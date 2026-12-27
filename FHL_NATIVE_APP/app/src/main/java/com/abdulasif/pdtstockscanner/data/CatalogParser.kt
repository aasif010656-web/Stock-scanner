package com.abdulasif.pdtstockscanner.data

import android.content.Context
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Codec for single-document Brands snapshots (encoding: "gzip-base64-v1").
 */
object GzipCodec {
    fun encode(jsonString: String): String {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(jsonString.toByteArray(Charsets.UTF_8)) }
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    fun decode(base64Payload: String): String {
        val compressed = Base64.decode(base64Payload, Base64.DEFAULT)
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gis ->
            return gis.bufferedReader(Charsets.UTF_8).readText()
        }
    }
}

/**
 * Parses the bundled pure-data catalog.tsv (extracted from RAW_DATA) and provides
 * barcode normalization helpers matching the existing web app.
 */
object CatalogParser {
    fun loadBundledCatalog(context: Context): List<ProductRow> {
        return try {
            context.assets.open("catalog.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                val iter = lines.iterator()
                if (!iter.hasNext()) return emptyList()
                val headers = iter.next().split('\t')
                val idx = headers.withIndex().associate { it.value.trim() to it.index }
                val rows = mutableListOf<ProductRow>()
                while (iter.hasNext()) {
                    val line = iter.next()
                    if (line.isBlank()) continue
                    val cells = line.split('\t')
                    fun col(name: String): String {
                        val i = idx[name] ?: return ""
                        return if (i < cells.size) cells[i] else ""
                    }
                    rows.add(
                        ProductRow(
                            sl = col("SL"),
                            barcode = col("Barcode"),
                            productCode = col("Product"),
                            su = col("SU"),
                            description = col("Description"),
                            brand = col("Brand").ifBlank { "OTHERS / UNBRANDED" },
                            stockQty = col("Stock Qty").ifBlank { "0" },
                            stockValue = col("Stock Value"),
                            wac = col("WAC"),
                            llc = col("LLC"),
                            party = col("Party"),
                            partyName = col("Party Name"),
                            grnNumber = col("GRN Number"),
                            grnDate = col("GRN Date"),
                            saleDate = col("Sale Date"),
                            ageDays = col("Age Days"),
                            isCustom = false
                        )
                    )
                }
                rows
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun cleanBC(raw: String?): String {
        val s = (raw ?: "").trim().replace(Regex("[^0-9A-Za-z]"), "")
        if (s.all { it.isDigit() }) {
            val stripped = s.trimStart('0')
            return stripped.ifEmpty { if (s.isNotEmpty()) "0" else "" }
        }
        return s.uppercase()
    }

    fun normalizeBarcode13(raw: String?): String {
        val s = (raw ?: "").trim()
        val digits = s.filter { it.isDigit() }
        if (digits.isNotEmpty() && digits.length == s.length) {
            val stripped = digits.trimStart('0').ifEmpty { "0" }
            return if (stripped.length == 13) stripped else digits.trim()
        }
        return s
    }

    fun normalizedOverrideKey(barcode: String?): String = cleanBC(normalizeBarcode13(barcode))

    fun normalizedPriceKey(barcode: String?): String = cleanBC(normalizeBarcode13(barcode))

    fun normalizedPartyCode(code: String?): String = (code ?: "").trim().uppercase()

    fun normalizeSearch(s: String?): String =
        (s ?: "").lowercase().replace(Regex("\\s+"), " ").trim()

    fun formatMoney(raw: String?): String {
        val n = raw?.trim()?.toDoubleOrNull() ?: return "0.00"
        return String.format("%,.2f", n)
    }

    fun formatMoney(value: Double): String = String.format("%,.2f", value)

    fun formatInt(value: Double): String = String.format("%,.0f", value)
}
