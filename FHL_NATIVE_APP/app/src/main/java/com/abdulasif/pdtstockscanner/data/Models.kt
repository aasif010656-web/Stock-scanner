package com.abdulasif.pdtstockscanner.data

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

enum class AppTab(val label: String) {
    SCAN("Scan"),
    BRANDS("Brands"),
    AGING("Aging"),
    DATA("Data"),
    LOG("Log"),
    SETTINGS("Settings")
}

enum class DataSubTab(val label: String) {
    A4("A4 Labels"),
    A7("A7 Labels"),
    PDFS("PDF Imports"),
    REPORTS("Reports"),
    EXPORT("Custom Export")
}

enum class LogSubTab(val label: String) {
    SCANS("Scan Log"),
    PRICES("Price Changes"),
    NOTIFICATIONS("Notifications")
}

enum class BrandSort(val label: String) {
    COUNT("Count"),
    AZ("A-Z"),
    PARTY("Party"),
    RECENT("Recent")
}

enum class ProductSort(val label: String) {
    AZ("A-Z"),
    QTY_DESC("Qty High"),
    QTY_ASC("Qty Low")
}

enum class SyncInterval(val key: String, val label: String, val intervalMs: Long) {
    LIVE("live", "Live (5s)", 5_000L),
    S15("15s", "Every 15s", 15_000L),
    S30("30s", "Every 30s", 30_000L),
    S60("60s", "Every 60s", 60_000L),
    MANUAL("manual", "Manual only", 0L);

    companion object {
        fun fromKey(k: String?): SyncInterval = entries.firstOrNull { it.key == k } ?: LIVE
    }
}

enum class SyncStatus(val label: String) {
    CONNECTING("Connecting…"),
    SYNCING("Syncing…"),
    SYNCED("Synced"),
    OFFLINE("Offline"),
    ERROR("Sync error")
}

data class AppThemeOption(
    val id: String,
    val name: String,
    val bg: Long,
    val panel: Long,
    val border: Long,
    val border2: Long,
    val text: Long,
    val accent: Long
) {
    val bgColor get() = Color(bg)
    val panelColor get() = Color(panel)
    val borderColor get() = Color(border)
    val border2Color get() = Color(border2)
    val textColor get() = Color(text)
    val accentColor get() = Color(accent)

    companion object {
        val ALL = listOf(
            AppThemeOption("frosted", "Liquid Frosted Glass", 0xFF0B0D14, 0xFF1B1F2C, 0xFF2B3148, 0xFF3A4260, 0xFFF4F6FC, 0xFF7C8CFF),
            AppThemeOption("darkluxury", "Dark Luxury Gold", 0xFF0A0805, 0xFF1C160E, 0xFF2E2417, 0xFF4A3A22, 0xFFF5EDDD, 0xFFD4AF37),
            AppThemeOption("spatial", "Spatial UI", 0xFF080A14, 0xFF161A2A, 0xFF232A42, 0xFF2E3654, 0xFFEBEEFA, 0xFF7C8CFF),
            AppThemeOption("glassmorphism", "Glassmorphism", 0xFF0E1420, 0xFF1E2740, 0xFF2C3757, 0xFF3B4870, 0xFFF0F3FF, 0xFF59C7F7),
            AppThemeOption("aurora", "Aurora UI", 0xFF080614, 0xFF181430, 0xFF2A2450, 0xFF382E68, 0xFFF2EEFF, 0xFFB983FF),
            AppThemeOption("claymorphism", "Claymorphism", 0xFF241E33, 0xFF3A2F52, 0xFF4A3D68, 0xFF5B4C7E, 0xFFF5F0FF, 0xFFFF9A62),
            AppThemeOption("m3bento", "Material 3 + Bento Grid", 0xFF191A20, 0xFF26282F, 0xFF34363E, 0xFF42454E, 0xFFE5E7EC, 0xFF9AC7FF)
        )

        fun byId(id: String?): AppThemeOption = ALL.firstOrNull { it.id == id } ?: ALL.first()
    }
}

data class UserRoleInfo(
    val role: String = "staff",
    val partyCodes: List<String> = emptyList(),
    val brandCodes: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("role", role)
        put("partyCodes", JSONArray(partyCodes))
        if (brandCodes.isNotEmpty()) put("brandCodes", JSONArray(brandCodes))
    }

    companion object {
        val DEFAULTS: Map<String, UserRoleInfo> = mapOf(
            "Das" to UserRoleInfo("promoter", listOf("SAN029")),
            "Newton" to UserRoleInfo("promoter", listOf("E0012")),
            "Rao" to UserRoleInfo("promoter", listOf("E0012")),
            "Hussain" to UserRoleInfo("promoter", listOf("A0356")),
            "Abu" to UserRoleInfo("promoter", listOf("M0007", "M0080")),
            "Ameer" to UserRoleInfo("promoter", listOf("INF024")),
            "Liptu" to UserRoleInfo("promoter", listOf("J0005", "R0036")),
            "Ashmy" to UserRoleInfo("promoter", listOf("J0005", "R0036")),
            "Habeeb" to UserRoleInfo("promoter", listOf("F0027")),
            "Mukeeth" to UserRoleInfo("promoter", emptyList(), listOf("OPPO"))
        )

        fun fromJson(obj: JSONObject?): UserRoleInfo {
            if (obj == null) return UserRoleInfo()
            val role = obj.optString("role", "staff").ifBlank { "staff" }
            val parties = obj.optJSONArray("partyCodes")?.toStringList() ?: emptyList()
            val brands = obj.optJSONArray("brandCodes")?.toStringList() ?: emptyList()
            return UserRoleInfo(normalizeRole(role), parties.map { it.trim().uppercase() }.filter { it.isNotEmpty() }, brands.map { it.trim().uppercase() }.filter { it.isNotEmpty() })
        }
    }
}

fun normalizeRole(role: String?): String = when (role?.trim()?.lowercase()) {
    "admin", "administrator" -> "admin"
    "promoter" -> "promoter"
    else -> "staff"
}

data class UserSession(
    val username: String,
    val role: String,
    val partyCodes: List<String> = emptyList(),
    val brandCodes: List<String> = emptyList()
) {
    val isAdmin: Boolean get() = username == "Asif" && normalizeRole(role) == "admin"
    val isPromoter: Boolean get() = normalizeRole(role) == "promoter"
    val isStaffOrAdmin: Boolean get() = isAdmin || normalizeRole(role) == "staff"

    fun toJson(): JSONObject = JSONObject().apply {
        put("username", username)
        put("role", role)
        put("partyCodes", JSONArray(partyCodes))
        put("brandCodes", JSONArray(brandCodes))
    }

    companion object {
        fun fromJson(obj: JSONObject): UserSession {
            val u = obj.optString("username", "")
            val r = if (u == "Asif") "admin" else normalizeRole(obj.optString("role", "staff"))
            return UserSession(
                username = u,
                role = r,
                partyCodes = obj.optJSONArray("partyCodes")?.toStringList() ?: emptyList(),
                brandCodes = obj.optJSONArray("brandCodes")?.toStringList() ?: emptyList()
            )
        }
    }
}

data class ProductRow(
    val sl: String,
    val barcode: String,
    val productCode: String = "",
    val su: String = "",
    val description: String = "",
    val brand: String = "OTHERS / UNBRANDED",
    val stockQty: String = "0",
    val stockValue: String = "",
    val wac: String = "",
    val llc: String = "",
    val party: String = "",
    val partyName: String = "",
    val grnNumber: String = "",
    val grnDate: String = "",
    val saleDate: String = "",
    val ageDays: String = "",
    val extraBarcodes: List<String> = emptyList(),
    val isCustom: Boolean = false
) {
    val displayBrand: String get() = brand.trim().ifEmpty { "OTHERS / UNBRANDED" }
    val allBarcodes: List<String> get() = (listOf(barcode) + extraBarcodes).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val ageInt: Int get() = ageDays.trim().toDoubleOrNull()?.toInt() ?: 0

    fun toJson(): JSONObject = JSONObject().apply {
        put("SL", sl)
        put("Barcode", barcode)
        put("Product", productCode)
        put("SU", su)
        put("Description", description)
        put("Brand", brand)
        put("Stock Qty", stockQty)
        put("Stock Value", stockValue)
        put("WAC", wac)
        put("LLC", llc)
        put("Party", party)
        put("Party Name", partyName)
        put("GRN Number", grnNumber)
        put("GRN Date", grnDate)
        put("Sale Date", saleDate)
        put("Age Days", ageDays)
        if (extraBarcodes.isNotEmpty()) put("_extraBarcodes", JSONArray(extraBarcodes))
    }

    companion object {
        fun fromJson(obj: JSONObject, isCustom: Boolean = true): ProductRow {
            val extras = obj.optJSONArray("_extraBarcodes")?.toStringList() ?: emptyList()
            return ProductRow(
                sl = obj.optString("SL", ""),
                barcode = obj.optString("Barcode", ""),
                productCode = obj.optString("Product", ""),
                su = obj.optString("SU", ""),
                description = obj.optString("Description", ""),
                brand = obj.optString("Brand", "OTHERS / UNBRANDED").ifBlank { "OTHERS / UNBRANDED" },
                stockQty = obj.optString("Stock Qty", "0"),
                stockValue = obj.optString("Stock Value", ""),
                wac = obj.optString("WAC", ""),
                llc = obj.optString("LLC", ""),
                party = obj.optString("Party", ""),
                partyName = obj.optString("Party Name", ""),
                grnNumber = obj.optString("GRN Number", ""),
                grnDate = obj.optString("GRN Date", ""),
                saleDate = obj.optString("Sale Date", ""),
                ageDays = obj.optString("Age Days", ""),
                extraBarcodes = extras.filter { it.isNotBlank() },
                isCustom = isCustom
            )
        }
    }
}

data class ScanHistoryPoint(val ts: String, val qty: Int)

data class ScanLogEntry(
    val id: String,
    val ts: String,
    val barcode: String,
    val code: String = "",
    val desc: String = "",
    val brand: String = "",
    val party: String = "",
    val partyName: String = "",
    val refQty: Double = 0.0,
    val scannedQty: Int = 0,
    val lastAddQty: Int = 0,
    val deviceId: String = "",
    val deviceName: String = "",
    val history: List<ScanHistoryPoint> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("ts", ts)
        put("barcode", barcode)
        put("code", code)
        put("desc", desc)
        put("brand", brand)
        put("party", party)
        put("partyName", partyName)
        put("refQty", refQty)
        put("scannedQty", scannedQty)
        put("lastAddQty", lastAddQty)
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("history", JSONArray().apply {
            history.forEach { put(JSONObject().put("ts", it.ts).put("qty", it.qty)) }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): ScanLogEntry {
            val hist = mutableListOf<ScanHistoryPoint>()
            val arr = obj.optJSONArray("history")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val h = arr.optJSONObject(i) ?: continue
                    hist.add(ScanHistoryPoint(h.optString("ts", ""), h.optInt("qty", 0)))
                }
            }
            return ScanLogEntry(
                id = obj.optString("id", ""),
                ts = obj.optString("ts", ""),
                barcode = obj.optString("barcode", ""),
                code = obj.optString("code", ""),
                desc = obj.optString("desc", ""),
                brand = obj.optString("brand", ""),
                party = obj.optString("party", ""),
                partyName = obj.optString("partyName", ""),
                refQty = obj.optDouble("refQty", 0.0),
                scannedQty = obj.optInt("scannedQty", 0),
                lastAddQty = obj.optInt("lastAddQty", 0),
                deviceId = obj.optString("deviceId", ""),
                deviceName = obj.optString("deviceName", ""),
                history = hist
            )
        }
    }
}

data class StockMovement(
    val id: String,
    val barcode: String,
    val delta: Double,
    val type: String, // sale | restock | ambiguous | adjustment
    val ts: Long,
    val note: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("barcode", barcode)
        put("delta", delta)
        put("type", type)
        put("ts", ts)
        if (note.isNotEmpty()) put("note", note)
    }

    companion object {
        fun fromJson(obj: JSONObject): StockMovement = StockMovement(
            id = obj.optString("id", ""),
            barcode = obj.optString("barcode", ""),
            delta = obj.optDouble("delta", 0.0),
            type = obj.optString("type", "ambiguous"),
            ts = obj.optLong("ts", 0L),
            note = obj.optString("note", "")
        )
    }
}

data class PriceNotification(
    val id: String,
    val party: String,
    val barcode: String,
    val description: String,
    val oldPrice: String,
    val newPrice: String,
    val ts: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("party", party)
        put("barcode", barcode)
        put("description", description)
        put("oldPrice", oldPrice)
        put("newPrice", newPrice)
        put("ts", ts)
    }

    companion object {
        fun fromJson(obj: JSONObject): PriceNotification = PriceNotification(
            id = obj.optString("id", ""),
            party = obj.optString("party", ""),
            barcode = obj.optString("barcode", ""),
            description = obj.optString("description", ""),
            oldPrice = obj.optString("oldPrice", ""),
            newPrice = obj.optString("newPrice", ""),
            ts = obj.optLong("ts", 0L)
        )
    }
}

data class AppNotification(
    val id: String,
    val title: String,
    val message: String,
    val audience: String = "all", // all | admin | parties
    val partyCodes: List<String> = emptyList(),
    val ts: Long = System.currentTimeMillis(),
    val sender: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("message", message)
        put("audience", audience)
        if (partyCodes.isNotEmpty()) put("partyCodes", JSONArray(partyCodes))
        put("ts", ts)
        if (sender.isNotEmpty()) put("sender", sender)
    }

    companion object {
        fun fromJson(obj: JSONObject): AppNotification = AppNotification(
            id = obj.optString("id", ""),
            title = obj.optString("title", "Notification"),
            message = obj.optString("message", ""),
            audience = obj.optString("audience", "all"),
            partyCodes = obj.optJSONArray("partyCodes")?.toStringList() ?: emptyList(),
            ts = obj.optLong("ts", 0L),
            sender = obj.optString("sender", "")
        )
    }
}

data class AuditLogEntry(
    val ts: String,
    val user: String,
    val action: String,
    val detail: String,
    val device: String = ""
) {
    val key: String get() = "$ts|$user|$action|$detail"

    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", ts)
        put("user", user)
        put("action", action)
        put("detail", detail)
        if (device.isNotEmpty()) put("device", device)
    }

    companion object {
        fun fromJson(obj: JSONObject): AuditLogEntry = AuditLogEntry(
            ts = obj.optString("ts", ""),
            user = obj.optString("user", ""),
            action = obj.optString("action", ""),
            detail = obj.optString("detail", ""),
            device = obj.optString("device", "")
        )
    }
}

data class ActiveSession(
    val id: String,
    val username: String,
    val role: String,
    val deviceId: String,
    val deviceName: String,
    val loginTs: Long,
    val lastSeen: Long,
    val revokedAt: Long = 0L
) {
    val isRevoked: Boolean get() = revokedAt > 0L

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("username", username)
        put("role", role)
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("loginTs", loginTs)
        put("lastSeen", lastSeen)
        if (revokedAt > 0L) put("revokedAt", revokedAt)
    }

    companion object {
        fun fromJson(idKey: String, obj: JSONObject): ActiveSession = ActiveSession(
            id = obj.optString("id", idKey).ifBlank { idKey },
            username = obj.optString("username", ""),
            role = obj.optString("role", "staff"),
            deviceId = obj.optString("deviceId", ""),
            deviceName = obj.optString("deviceName", ""),
            loginTs = obj.optLong("loginTs", 0L),
            lastSeen = obj.optLong("lastSeen", 0L),
            revokedAt = obj.optLong("revokedAt", 0L)
        )
    }
}

data class LoginRequest(
    val id: String,
    val username: String,
    val deviceId: String,
    val deviceName: String,
    val ts: Long,
    val status: String
)

data class PdfImportRecord(
    val id: String,
    val name: String,
    val uploadedBy: String = "",
    val ts: Long = 0L,
    val sizeBytes: Long = 0L,
    val payloadStored: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("uploadedBy", uploadedBy)
        put("ts", ts)
        put("size", sizeBytes)
        put("payloadStored", payloadStored)
    }

    companion object {
        fun fromJson(obj: JSONObject): PdfImportRecord = PdfImportRecord(
            id = obj.optString("id", ""),
            name = obj.optString("name", obj.optString("fileName", "Document.pdf")),
            uploadedBy = obj.optString("uploadedBy", obj.optString("sender", "")),
            ts = obj.optLong("ts", obj.optLong("uploadedAt", 0L)),
            sizeBytes = obj.optLong("size", obj.optLong("sizeBytes", 0L)),
            payloadStored = obj.optBoolean("payloadStored", false)
        )
    }
}

data class ReportRecord(
    val id: String,
    val name: String,
    val rowCount: Int = 0,
    val ts: Long = 0L,
    val createdBy: String = "",
    val payloadStored: Boolean = false,
    val rawJson: JSONObject = JSONObject()
) {
    companion object {
        fun fromJson(obj: JSONObject): ReportRecord = ReportRecord(
            id = obj.optString("id", ""),
            name = obj.optString("name", obj.optString("title", "Report")),
            rowCount = obj.optInt("rowCount", obj.optJSONArray("data")?.length() ?: 0),
            ts = obj.optLong("ts", 0L),
            createdBy = obj.optString("createdBy", obj.optString("sender", "")),
            payloadStored = obj.optBoolean("payloadStored", false),
            rawJson = obj
        )
    }
}

data class LabelItem(
    val barcode: String,
    val description: String,
    val price: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("barcode", barcode)
        put("description", description)
        put("price", price)
    }

    companion object {
        fun fromJson(obj: JSONObject): LabelItem = LabelItem(
            barcode = obj.optString("barcode", ""),
            description = obj.optString("description", ""),
            price = obj.optString("price", "")
        )
    }
}

data class A4Record(
    val id: String,
    val name: String,
    val sender: String = "",
    val senderRole: String = "",
    val ts: Long = 0L,
    val pageCount: Int = 1,
    val rows: List<LabelItem> = emptyList(),
    val base64Pdf: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("sender", sender)
        put("senderRole", senderRole)
        put("ts", ts)
        put("pageCount", pageCount)
        put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } })
        if (base64Pdf.isNotEmpty()) put("base64", base64Pdf)
    }

    companion object {
        fun fromJson(obj: JSONObject): A4Record {
            val items = mutableListOf<LabelItem>()
            obj.optJSONArray("rows")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(LabelItem.fromJson(it)) }
            }
            return A4Record(
                id = obj.optString("id", ""),
                name = obj.optString("name", "A4 Labels"),
                sender = obj.optString("sender", ""),
                senderRole = obj.optString("senderRole", ""),
                ts = obj.optLong("ts", 0L),
                pageCount = obj.optInt("pageCount", 1),
                rows = items,
                base64Pdf = obj.optString("base64", "")
            )
        }
    }
}

data class A7Record(
    val id: String,
    val name: String,
    val sender: String = "",
    val senderRole: String = "",
    val ts: Long = 0L,
    val rows: List<LabelItem> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("sender", sender)
        put("senderRole", senderRole)
        put("ts", ts)
        put("rows", JSONArray().apply { rows.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject): A7Record {
            val items = mutableListOf<LabelItem>()
            obj.optJSONArray("rows")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(LabelItem.fromJson(it)) }
            }
            return A7Record(
                id = obj.optString("id", ""),
                name = obj.optString("name", "A7 Labels"),
                sender = obj.optString("sender", ""),
                senderRole = obj.optString("senderRole", ""),
                ts = obj.optLong("ts", 0L),
                rows = items
            )
        }
    }
}

data class UpdateInfo(
    val version: String,
    val releaseTag: String = "",
    val downloadUrl: String = "",
    val releaseName: String = "",
    val releasedAt: String = ""
)

data class ExportRowItem(
    val row: ProductRow,
    val qty: Double,
    val price: String,
    val customQty: Int = 1
)

data class UndoAction(
    val type: String, // new | merge
    val entryId: String,
    val addQty: Int
)

fun JSONArray.toStringList(): List<String> = buildList {
    for (i in 0 until length()) {
        val v = optString(i, "")
        if (v.isNotEmpty()) add(v)
    }
}

fun JSONObject.toStringMap(): Map<String, String> = buildMap {
    keys().forEach { k -> put(k, optString(k, "")) }
}

fun JSONObject.toDoubleMap(): Map<String, Double> = buildMap {
    keys().forEach { k ->
        val raw = opt(k)
        val d = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
        if (d != null && !d.isNaN()) put(k, d)
    }
}
