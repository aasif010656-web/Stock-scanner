package com.abdulasif.pdtstockscanner.data

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Offline persistence for session, settings, caches, and cloud-synced state.
 * Large JSON payloads are stored in context.filesDir; lightweight prefs in SharedPreferences.
 */
class LocalStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("fhl_native_prefs", Context.MODE_PRIVATE)
    private val cacheDir = File(context.filesDir, "fhl_cache").apply { mkdirs() }

    private fun readJson(name: String): String? = runCatching {
        val f = File(cacheDir, name)
        if (f.exists()) f.readText(Charsets.UTF_8) else null
    }.getOrNull()

    private fun writeJson(name: String, content: String) = runCatching {
        val tmp = File(cacheDir, "$name.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        tmp.renameTo(File(cacheDir, name))
    }

    // ---- Device & Account Prefs ----
    var deviceId: String
        get() {
            var id = prefs.getString("device_id", null)
            if (id.isNullOrBlank()) {
                id = "dev_" + UUID.randomUUID().toString().replace("-", "").take(12)
                prefs.edit().putString("device_id", id).apply()
            }
            return id
        }
        set(v) = prefs.edit().putString("device_id", v).apply()

    var deviceName: String
        get() = prefs.getString("device_name", null)?.ifBlank { null }
            ?: "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        set(v) = prefs.edit().putString("device_name", v.trim()).apply()

    var operatorName: String
        get() = prefs.getString("operator_name", "") ?: ""
        set(v) = prefs.edit().putString("operator_name", v).apply()

    var rememberedUsername: String
        get() = prefs.getString("remembered_username", "") ?: ""
        set(v) = prefs.edit().putString("remembered_username", v).apply()

    var rememberMe: Boolean
        get() = prefs.getBoolean("remember_me", true)
        set(v) = prefs.edit().putBoolean("remember_me", v).apply()

    var themeId: String
        get() = prefs.getString("theme_id", "frosted") ?: "frosted"
        set(v) = prefs.edit().putString("theme_id", v).apply()

    var largeFont: Boolean
        get() = prefs.getBoolean("large_font", false)
        set(v) = prefs.edit().putBoolean("large_font", v).apply()

    var beepOnScan: Boolean
        get() = prefs.getBoolean("beep_on_scan", true)
        set(v) = prefs.edit().putBoolean("beep_on_scan", v).apply()

    var vibrateOnScan: Boolean
        get() = prefs.getBoolean("vibrate_on_scan", true)
        set(v) = prefs.edit().putBoolean("vibrate_on_scan", v).apply()

    var continuousScan: Boolean
        get() = prefs.getBoolean("continuous_scan", false)
        set(v) = prefs.edit().putBoolean("continuous_scan", v).apply()

    var syncIntervalKey: String
        get() = prefs.getString("sync_interval", SyncInterval.LIVE.key) ?: SyncInterval.LIVE.key
        set(v) = prefs.edit().putString("sync_interval", v).apply()

    var wallpaperUri: String
        get() = prefs.getString("wallpaper_uri", "") ?: ""
        set(v) = prefs.edit().putString("wallpaper_uri", v).apply()

    var notificationReadAt: Long
        get() = prefs.getLong("notification_read_at", 0L)
        set(v) = prefs.edit().putLong("notification_read_at", v).apply()

    var appLocked: Boolean
        get() = prefs.getBoolean("app_locked", false)
        set(v) = prefs.edit().putBoolean("app_locked", v).apply()

    var contactAdminLink: String
        get() = prefs.getString("contact_admin_link", "") ?: ""
        set(v) = prefs.edit().putString("contact_admin_link", v).apply()

    var brandsActiveVersion: String
        get() = prefs.getString("brands_active_version", "") ?: ""
        set(v) = prefs.edit().putString("brands_active_version", v).apply()

    var stockCacheUpdatedAt: Long
        get() = prefs.getLong("stock_cache_updated_at", 0L)
        set(v) = prefs.edit().putLong("stock_cache_updated_at", v).apply()

    var movementsActiveVersion: String
        get() = prefs.getString("movements_active_version", "") ?: ""
        set(v) = prefs.edit().putString("movements_active_version", v).apply()

    // ---- Login Brute-Force Guard ----
    var loginFails: Int
        get() = prefs.getInt("login_fails", 0)
        set(v) = prefs.edit().putInt("login_fails", v).apply()

    var loginLockUntil: Long
        get() = prefs.getLong("login_lock_until", 0L)
        set(v) = prefs.edit().putLong("login_lock_until", v).apply()

    // ---- Session ----
    data class SavedSession(
        val user: UserSession,
        val token: String,
        val loginTs: Long,
        val logoutSeq: Long?
    )

    fun saveSession(user: UserSession, token: String, loginTs: Long, logoutSeq: Long?) {
        val obj = JSONObject()
            .put("user", user.toJson())
            .put("sessionToken", token)
            .put("loginTs", loginTs)
        if (logoutSeq != null) obj.put("logoutSeq", logoutSeq)
        prefs.edit().putString("saved_session", obj.toString()).apply()
    }

    fun loadSession(): SavedSession? = runCatching {
        val raw = prefs.getString("saved_session", null) ?: return null
        val obj = JSONObject(raw)
        val user = UserSession.fromJson(obj.getJSONObject("user"))
        if (user.username.isBlank()) return null
        SavedSession(
            user = user,
            token = obj.optString("sessionToken", ""),
            loginTs = obj.optLong("loginTs", System.currentTimeMillis()),
            logoutSeq = if (obj.has("logoutSeq")) obj.optLong("logoutSeq") else null
        )
    }.getOrNull()

    fun clearSession() {
        prefs.edit().remove("saved_session").apply()
    }

    // ---- Access / Users / Roles ----
    fun saveUsers(users: Map<String, String>) {
        val obj = JSONObject()
        users.forEach { (k, v) -> obj.put(k, v) }
        writeJson("users.json", obj.toString())
    }

    fun loadUsers(): Map<String, String> = runCatching {
        JSONObject(readJson("users.json") ?: return emptyMap()).toStringMap()
    }.getOrDefault(emptyMap())

    fun saveRoles(roles: Map<String, UserRoleInfo>) {
        val obj = JSONObject()
        roles.forEach { (k, v) -> obj.put(k, v.toJson()) }
        writeJson("roles.json", obj.toString())
    }

    fun loadRoles(): Map<String, UserRoleInfo> = runCatching {
        val obj = JSONObject(readJson("roles.json") ?: return emptyMap())
        buildMap {
            obj.keys().forEach { k -> put(k, UserRoleInfo.fromJson(obj.optJSONObject(k))) }
        }
    }.getOrDefault(emptyMap())

    // ---- Brands State ----
    fun saveStockOverrides(map: Map<String, Double>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeJson("stock_overrides.json", obj.toString())
    }

    fun loadStockOverrides(): Map<String, Double> = runCatching {
        JSONObject(readJson("stock_overrides.json") ?: return emptyMap()).toDoubleMap()
    }.getOrDefault(emptyMap())

    fun savePrices(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeJson("prices.json", obj.toString())
    }

    fun loadPrices(): Map<String, String> = runCatching {
        JSONObject(readJson("prices.json") ?: return emptyMap()).toStringMap()
    }.getOrDefault(emptyMap())

    fun saveCustomProducts(list: List<ProductRow>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeJson("custom_products.json", arr.toString())
    }

    fun loadCustomProducts(): List<ProductRow> = runCatching {
        val arr = JSONArray(readJson("custom_products.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(ProductRow.fromJson(it, true)) }
        }
    }.getOrDefault(emptyList())

    fun saveFieldOverrides(map: Map<String, JSONObject>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeJson("field_overrides.json", obj.toString())
    }

    fun loadFieldOverrides(): Map<String, JSONObject> = runCatching {
        val obj = JSONObject(readJson("field_overrides.json") ?: return emptyMap())
        buildMap {
            obj.keys().forEach { k -> obj.optJSONObject(k)?.let { put(k, it) } }
        }
    }.getOrDefault(emptyMap())

    // ---- Logs & Notifications ----
    fun saveScanLog(list: List<ScanLogEntry>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeJson("scan_log.json", arr.toString())
    }

    fun loadScanLog(): List<ScanLogEntry> = runCatching {
        val arr = JSONArray(readJson("scan_log.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(ScanLogEntry.fromJson(it)) }
        }
    }.getOrDefault(emptyList())

    fun saveScanLogTombstones(map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeJson("scan_tombstones.json", obj.toString())
    }

    fun loadScanLogTombstones(): Map<String, Long> = runCatching {
        val obj = JSONObject(readJson("scan_tombstones.json") ?: return emptyMap())
        buildMap { obj.keys().forEach { k -> put(k, obj.optLong(k, 0L)) } }
    }.getOrDefault(emptyMap())

    fun savePriceTombstones(map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        writeJson("price_tombstones.json", obj.toString())
    }

    fun loadPriceTombstones(): Map<String, Long> = runCatching {
        val obj = JSONObject(readJson("price_tombstones.json") ?: return emptyMap())
        buildMap { obj.keys().forEach { k -> put(k, obj.optLong(k, 0L)) } }
    }.getOrDefault(emptyMap())

    fun saveAuditLog(list: List<AuditLogEntry>) {
        val arr = JSONArray()
        list.take(1000).forEach { arr.put(it.toJson()) }
        writeJson("audit_log.json", arr.toString())
    }

    fun loadAuditLog(): List<AuditLogEntry> = runCatching {
        val arr = JSONArray(readJson("audit_log.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(AuditLogEntry.fromJson(it)) }
        }
    }.getOrDefault(emptyList())

    fun saveMovements(list: List<StockMovement>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeJson("stock_movements.json", arr.toString())
    }

    fun loadMovements(): List<StockMovement> = runCatching {
        val arr = JSONArray(readJson("stock_movements.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(StockMovement.fromJson(it)) }
        }
    }.getOrDefault(emptyList())

    fun savePriceNotifs(list: List<PriceNotification>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeJson("price_notifs.json", arr.toString())
    }

    fun loadPriceNotifs(): List<PriceNotification> = runCatching {
        val arr = JSONArray(readJson("price_notifs.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(PriceNotification.fromJson(it)) }
        }
    }.getOrDefault(emptyList())

    fun saveAppNotifs(list: List<AppNotification>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        writeJson("app_notifs.json", arr.toString())
    }

    fun loadAppNotifs(): List<AppNotification> = runCatching {
        val arr = JSONArray(readJson("app_notifs.json") ?: return emptyList())
        buildList {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(AppNotification.fromJson(it)) }
        }
    }.getOrDefault(emptyList())

    fun clearAllLocalData() {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        brandsActiveVersion = ""
        movementsActiveVersion = ""
        stockCacheUpdatedAt = 0L
    }
}
