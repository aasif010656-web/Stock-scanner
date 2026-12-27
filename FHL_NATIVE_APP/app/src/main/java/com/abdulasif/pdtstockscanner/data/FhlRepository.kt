package com.abdulasif.pdtstockscanner.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs

data class FhlUiState(
    val initialized: Boolean = false,
    val loadingCatalog: Boolean = true,
    val user: UserSession? = null,
    val activeTab: AppTab = AppTab.SCAN,
    val dataSubTab: DataSubTab = DataSubTab.A4,
    val logSubTab: LogSubTab = LogSubTab.SCANS,

    // Sync & connectivity
    val syncStatus: SyncStatus = SyncStatus.CONNECTING,
    val syncDetail: String = "Initializing…",
    val lastSyncedAt: Long = 0L,
    val syncInterval: SyncInterval = SyncInterval.LIVE,
    val isRefreshing: Boolean = false,
    val appLocked: Boolean = false,

    // Settings / Appearance
    val themeId: String = "frosted",
    val largeFont: Boolean = false,
    val beepOnScan: Boolean = true,
    val vibrateOnScan: Boolean = true,
    val continuousScan: Boolean = false,
    val wallpaperUri: String = "",
    val operatorName: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val contactAdminLink: String = "",
    val rememberedUsername: String = "",
    val rememberMe: Boolean = true,
    val notificationReadAt: Long = 0L,

    // Access / Admin
    val users: Map<String, String> = emptyMap(),
    val userRoles: Map<String, UserRoleInfo> = UserRoleInfo.DEFAULTS,
    val activeSessions: List<ActiveSession> = emptyList(),
    val pendingLoginRequests: List<LoginRequest> = emptyList(),
    val waitingApprovalId: String? = null,
    val waitingApprovalUsername: String? = null,
    val loginError: String? = null,
    val loginBusy: Boolean = false,
    val loginLockSeconds: Int = 0,

    // Inventory
    val allRows: List<ProductRow> = emptyList(),
    val customProducts: List<ProductRow> = emptyList(),
    val stockOverrides: Map<String, Double> = emptyMap(),
    val prices: Map<String, String> = emptyMap(),
    val fieldOverrides: Map<String, JSONObject> = emptyMap(),
    val stockMovements: List<StockMovement> = emptyList(),

    // Logs & Docs
    val scanLog: List<ScanLogEntry> = emptyList(),
    val auditLog: List<AuditLogEntry> = emptyList(),
    val priceNotifications: List<PriceNotification> = emptyList(),
    val appNotifications: List<AppNotification> = emptyList(),
    val pdfImports: List<PdfImportRecord> = emptyList(),
    val reports: List<ReportRecord> = emptyList(),
    val a4Excels: List<A4Record> = emptyList(),
    val a7Excels: List<A7Record> = emptyList(),

    // Scan tab transient state
    val manualInput: String = "",
    val matchedRow: ProductRow? = null,
    val multiMatches: List<ProductRow> = emptyList(),
    val notFoundCode: String? = null,
    val duplicateScan: ScanLogEntry? = null,
    val scannedQty: Int = 1,
    val lastUndo: UndoAction? = null,
    val scannerOpen: Boolean = false,

    // Brands / Aging filters
    val brandQuery: String = "",
    val brandSort: BrandSort = BrandSort.COUNT,
    val selectedBrand: String? = null,
    val selectedPartyFilter: String = "",
    val productQuery: String = "",
    val productSort: ProductSort = ProductSort.AZ,

    // Data tool queues
    val a4Queue: List<LabelItem> = emptyList(),
    val a7Queue: List<LabelItem> = emptyList(),
    val exportQueue: List<ExportRowItem> = emptyList(),
    val loadedReportRows: List<Map<String, String>> = emptyList(),
    val loadedReportName: String? = null,
    val loadingReport: Boolean = false,

    // Update info
    val updateInfo: UpdateInfo? = null,
    val updateStatusMessage: String? = null,

    // Transient UI toast / snackbar
    val toastMessage: String? = null,
    val toastIsError: Boolean = false,
    val toastSeq: Long = 0L
) {
    val activeTheme: AppThemeOption get() = AppThemeOption.byId(themeId)
    val unreadNotificationsCount: Int
        get() = visibleAppNotifications().count { it.ts > notificationReadAt }

    fun canViewProduct(row: ProductRow): Boolean {
        val u = user ?: return false
        if (u.isAdmin || u.isStaffOrAdmin) return true
        val pCodes = u.partyCodes.map { CatalogParser.normalizedPartyCode(it) }.filter { it.isNotEmpty() }
        val bCodes = u.brandCodes.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (pCodes.isEmpty() && bCodes.isEmpty()) return false
        val rowParty = CatalogParser.normalizedPartyCode(row.party)
        val rowBrand = row.displayBrand.trim().uppercase()
        return (rowParty.isNotEmpty() && pCodes.contains(rowParty)) ||
            (bCodes.isNotEmpty() && bCodes.any { rowBrand == it || rowBrand.contains(it) })
    }

    fun visibleRows(): List<ProductRow> = allRows.filter { canViewProduct(it) }

    fun visibleAppNotifications(): List<AppNotification> {
        val u = user ?: return emptyList()
        return appNotifications.filter { n ->
            when (n.audience.lowercase()) {
                "admin" -> u.isAdmin
                "parties" -> u.isAdmin || u.isStaffOrAdmin || n.partyCodes.any { pc ->
                    u.partyCodes.any { it.equals(pc, ignoreCase = true) }
                }
                else -> true
            }
        }.sortedByDescending { it.ts }
    }

    fun visiblePriceNotifications(): List<PriceNotification> {
        val u = user ?: return emptyList()
        return if (u.isAdmin || u.isStaffOrAdmin) {
            priceNotifications
        } else {
            val allowed = u.partyCodes.map { it.uppercase() }.toSet()
            priceNotifications.filter { allowed.contains(it.party.uppercase()) }
        }.sortedByDescending { it.ts }
    }

    fun effectiveQty(row: ProductRow): Double {
        val key = CatalogParser.normalizedOverrideKey(row.barcode)
        val ov = stockOverrides[key] ?: stockOverrides[row.barcode]
        val base = ov ?: (row.stockQty.trim().toDoubleOrNull() ?: 0.0)
        return base
    }

    fun priceFor(row: ProductRow): String {
        val k1 = CatalogParser.normalizedPriceKey(row.barcode)
        return prices[k1]?.takeIf { it.isNotBlank() }
            ?: prices[row.barcode]?.takeIf { it.isNotBlank() }
            ?: row.wac.takeIf { it.isNotBlank() }
            ?: ""
    }

    fun recentSaleQty(barcode: String, days: Int): Double {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val norm = CatalogParser.cleanBC(barcode)
        return stockMovements
            .filter { CatalogParser.cleanBC(it.barcode) == norm && it.type == "sale" && it.ts >= cutoff }
            .sumOf { abs(it.delta) }
    }
}

class FhlRepository(private val context: Context) {
    private val store = LocalStore(context)
    private val supabase = SupabaseClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var baseRows: List<ProductRow> = emptyList()
    private var scanTombstones: MutableMap<String, Long> = mutableMapOf()
    private var priceTombstones: MutableMap<String, Long> = mutableMapOf()

    private var accessRev: Long = -1L
    private var sharedRev: Long = -1L
    private var brandsRev: Long = -1L
    private var movementRev: Long = -1L
    private var excelRev: Long = -1L
    private var pdfRev: Long = -1L
    private var reportRev: Long = -1L
    private var sessionToken: String = ""
    private var sessionLoginTs: Long = 0L
    private var sessionLogoutSeq: Long? = null
    private var latestLogoutSeq: Long = 0L
    private var pollingJob: Job? = null
    private var approvalJob: Job? = null

    private val _state = MutableStateFlow(FhlUiState())
    val state: StateFlow<FhlUiState> = _state.asStateFlow()

    companion object {
        private const val DOC_ACCESS = "stockScannerApp/access"
        private const val DOC_SHARED = "stockScannerApp/sharedData"
        private const val DOC_BRANDS = "stockScannerApp/brandsData"
        private const val DOC_MOVEMENTS = "stockScannerApp/stockMovementData"
        private const val DOC_EXCEL = "stockScannerApp/excelData"
        private const val DOC_PDF = "stockScannerApp/pdfData"
        private const val DOC_REPORT = "stockScannerApp/reportData"
        private const val DOC_UPDATE = "appSettings/updateInfo"
        private const val SNAPSHOT_DOC_ID = "snapshot-00000"
        private const val APPROVAL_TTL_MS = 180_000L
        private const val MAX_CHUNK_ITEMS = 400
    }

    init {
        bootstrap()
    }

    private fun isoNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    private fun bootstrap() {
        scope.launch {
            val savedSession = withContext(Dispatchers.IO) { store.loadSession() }
            val cachedUsers = withContext(Dispatchers.IO) { store.loadUsers() }
            val cachedRoles = withContext(Dispatchers.IO) { store.loadRoles() }
            val cachedOverrides = withContext(Dispatchers.IO) { store.loadStockOverrides() }
            val cachedPrices = withContext(Dispatchers.IO) { store.loadPrices() }
            val cachedCustom = withContext(Dispatchers.IO) { store.loadCustomProducts() }
            val cachedFields = withContext(Dispatchers.IO) { store.loadFieldOverrides() }
            val cachedScans = withContext(Dispatchers.IO) { store.loadScanLog() }
            val cachedAudit = withContext(Dispatchers.IO) { store.loadAuditLog() }
            val cachedMovs = withContext(Dispatchers.IO) { store.loadMovements() }
            val cachedPriceN = withContext(Dispatchers.IO) { store.loadPriceNotifs() }
            val cachedAppN = withContext(Dispatchers.IO) { store.loadAppNotifs() }
            scanTombstones = withContext(Dispatchers.IO) { store.loadScanLogTombstones().toMutableMap() }
            priceTombstones = withContext(Dispatchers.IO) { store.loadPriceTombstones().toMutableMap() }
            baseRows = withContext(Dispatchers.IO) { CatalogParser.loadBundledCatalog(context) }

            val mergedRoles = UserRoleInfo.DEFAULTS + cachedRoles
            val combined = buildAllRows(baseRows, cachedCustom, cachedFields)

            if (savedSession != null) {
                sessionToken = savedSession.token.ifBlank { makeSessionToken() }
                sessionLoginTs = savedSession.loginTs
                sessionLogoutSeq = savedSession.logoutSeq
            }

            _state.update {
                it.copy(
                    initialized = true,
                    loadingCatalog = false,
                    user = savedSession?.user,
                    themeId = store.themeId,
                    largeFont = store.largeFont,
                    beepOnScan = store.beepOnScan,
                    vibrateOnScan = store.vibrateOnScan,
                    continuousScan = store.continuousScan,
                    wallpaperUri = store.wallpaperUri,
                    syncInterval = SyncInterval.fromKey(store.syncIntervalKey),
                    operatorName = store.operatorName,
                    deviceId = store.deviceId,
                    deviceName = store.deviceName,
                    contactAdminLink = store.contactAdminLink,
                    rememberedUsername = store.rememberedUsername,
                    rememberMe = store.rememberMe,
                    notificationReadAt = store.notificationReadAt,
                    appLocked = store.appLocked,
                    users = cachedUsers,
                    userRoles = mergedRoles,
                    customProducts = cachedCustom,
                    stockOverrides = cachedOverrides,
                    prices = cachedPrices,
                    fieldOverrides = cachedFields,
                    allRows = combined,
                    scanLog = cachedScans,
                    auditLog = cachedAudit,
                    stockMovements = cachedMovs,
                    priceNotifications = cachedPriceN,
                    appNotifications = cachedAppN
                )
            }

            startSyncLoop()
            refreshAll(force = true, showFeedback = false)
        }
    }

    private fun makeSessionToken(): String =
        "sess_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    private fun toast(message: String, isError: Boolean = false) {
        _state.update {
            it.copy(
                toastMessage = message,
                toastIsError = isError,
                toastSeq = it.toastSeq + 1L
            )
        }
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    // ---- Row merging ----
    private fun buildAllRows(
        base: List<ProductRow>,
        custom: List<ProductRow>,
        fieldOverrides: Map<String, JSONObject>
    ): List<ProductRow> {
        val editedSls = custom
            .filter { it.sl.startsWith("EDIT-") }
            .map { it.sl.removePrefix("EDIT-") }
            .toSet()

        val baseMerged = base
            .filter { !editedSls.contains(it.sl) }
            .map { row ->
                val ov = fieldOverrides[row.sl] ?: fieldOverrides[CatalogParser.normalizedOverrideKey(row.barcode)]
                if (ov == null) row else row.copy(
                    description = ov.optString("Description", row.description).ifBlank { row.description },
                    brand = ov.optString("Brand", row.brand).ifBlank { row.brand },
                    productCode = ov.optString("Product", row.productCode).ifBlank { row.productCode },
                    wac = ov.optString("WAC", row.wac).ifBlank { row.wac },
                    llc = ov.optString("LLC", row.llc).ifBlank { row.llc },
                    saleDate = ov.optString("Sale Date", row.saleDate).ifBlank { row.saleDate },
                    grnDate = ov.optString("GRN Date", row.grnDate).ifBlank { row.grnDate },
                    grnNumber = ov.optString("GRN Number", row.grnNumber).ifBlank { row.grnNumber },
                    party = ov.optString("Party", row.party).ifBlank { row.party },
                    partyName = ov.optString("Party Name", row.partyName).ifBlank { row.partyName }
                )
            }
        return baseMerged + custom
    }

    // ---- Sync Loop ----
    private fun startSyncLoop() {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive) {
                val interval = _state.value.syncInterval.intervalMs
                if (interval <= 0L) {
                    delay(5_000L)
                    continue
                }
                delay(interval)
                pollChanges()
                if (_state.value.user != null) {
                    sendSessionHeartbeat()
                }
            }
        }
    }

    fun refreshAll(force: Boolean = true, showFeedback: Boolean = true) {
        if (!supabase.isConfigured) {
            _state.update { it.copy(syncStatus = SyncStatus.OFFLINE, syncDetail = "Missing Supabase config") }
            return
        }
        scope.launch {
            _state.update { it.copy(isRefreshing = true, syncStatus = SyncStatus.SYNCING, syncDetail = "Syncing with Supabase…") }
            try {
                fetchAccess(force)
                fetchShared(force)
                fetchBrands(force)
                fetchMovements(force)
                fetchExcelDocs(force)
                fetchPdfMeta(force)
                fetchReportMeta(force)
                _state.update {
                    it.copy(
                        isRefreshing = false,
                        syncStatus = SyncStatus.SYNCED,
                        syncDetail = "Supabase connected",
                        lastSyncedAt = System.currentTimeMillis()
                    )
                }
                if (showFeedback) toast("Stock & data synced")
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isRefreshing = false,
                        syncStatus = SyncStatus.ERROR,
                        syncDetail = e.message?.take(60) ?: "Network error"
                    )
                }
                if (showFeedback) toast("Sync failed — using offline cache", true)
            }
        }
    }

    private suspend fun pollChanges() {
        if (!supabase.isConfigured) return
        runCatching {
            fetchAccess(false)
            fetchShared(false)
            fetchBrands(false)
            fetchExcelDocs(false)
            fetchPdfMeta(false)
            fetchReportMeta(false)
            _state.update {
                if (it.syncStatus != SyncStatus.SYNCED) {
                    it.copy(syncStatus = SyncStatus.SYNCED, syncDetail = "Supabase connected", lastSyncedAt = System.currentTimeMillis())
                } else it.copy(lastSyncedAt = System.currentTimeMillis())
            }
        }.onFailure {
            _state.update { st -> st.copy(syncStatus = SyncStatus.OFFLINE, syncDetail = "Offline — cached mode") }
        }
    }

    private suspend fun fetchAccess(force: Boolean) {
        val snap = if (force || accessRev < 0) supabase.getDoc(DOC_ACCESS) else supabase.getIfChanged(DOC_ACCESS, accessRev)
        if (snap.unchanged || !snap.exists) return
        accessRev = snap.rev
        val data = snap.data ?: return

        val usersObj = data.optJSONObject("users")
        val usersMap = mutableMapOf<String, String>()
        val rolesMap = UserRoleInfo.DEFAULTS.toMutableMap()
        if (usersObj != null) {
            usersObj.keys().forEach { username ->
                val raw = usersObj.opt(username)
                when (raw) {
                    is JSONObject -> {
                        val pw = raw.optString("password", raw.optString("pass", raw.optString("hash", "")))
                        if (pw.isNotBlank()) usersMap[username] = pw
                        val role = raw.optString("role", "")
                        if (role.isNotBlank() || raw.has("partyCodes") || raw.has("brandCodes")) {
                            rolesMap[username] = UserRoleInfo.fromJson(raw)
                        }
                    }
                    is String -> if (raw.isNotBlank()) usersMap[username] = raw
                }
            }
        }
        val sessionsList = mutableListOf<ActiveSession>()
        data.optJSONObject("sessions")?.let { sObj ->
            sObj.keys().forEach { id ->
                sObj.optJSONObject(id)?.let { sessionsList.add(ActiveSession.fromJson(id, it)) }
            }
        }
        val promoterObj = data.optJSONObject("promoter")
        val locked = if (promoterObj != null && promoterObj.has("locked")) promoterObj.optBoolean("locked", false) else _state.value.appLocked
        val logoutSeq = promoterObj?.optLong("logoutSeq", 0L) ?: 0L
        latestLogoutSeq = logoutSeq

        withContext(Dispatchers.IO) {
            if (usersMap.isNotEmpty()) store.saveUsers(usersMap)
            store.saveRoles(rolesMap)
            store.appLocked = locked
        }

        _state.update { st ->
            st.copy(
                users = if (usersMap.isNotEmpty()) usersMap else st.users,
                userRoles = rolesMap,
                activeSessions = sessionsList.sortedByDescending { it.lastSeen },
                appLocked = locked
            )
        }
        enforceActiveSession(sessionsList, locked, logoutSeq)
    }

    private fun enforceActiveSession(sessions: List<ActiveSession>, locked: Boolean, logoutSeq: Long) {
        val current = _state.value.user ?: return
        if (current.isAdmin) return
        val me = sessions.firstOrNull { it.id == sessionToken }
        if (me != null && me.isRevoked) {
            forceSignOut("Your session was logged out by admin.")
            return
        }
        if (current.isPromoter && locked) {
            forceSignOut("Promoter access is currently locked by admin.")
            return
        }
        if (current.isPromoter && sessionLogoutSeq != null && logoutSeq > sessionLogoutSeq!!) {
            forceSignOut("Admin logged out all promoters. Please log in again.")
        }
    }

    private suspend fun fetchShared(force: Boolean) {
        val snap = if (force || sharedRev < 0) supabase.getDoc(DOC_SHARED) else supabase.getIfChanged(DOC_SHARED, sharedRev)
        if (snap.unchanged || !snap.exists) return
        sharedRev = snap.rev
        val data = snap.data ?: return

        // Legacy users fallback if access doc didn't have them
        val legacyUsers = data.optJSONObject("appUsers")?.toStringMap() ?: emptyMap()
        val legacyRoles = mutableMapOf<String, UserRoleInfo>()
        data.optJSONObject("userRoles")?.let { rObj ->
            rObj.keys().forEach { k -> legacyRoles[k] = UserRoleInfo.fromJson(rObj.optJSONObject(k)) }
        }

        // Tombstones
        data.optJSONObject("scanLogTombstones")?.let { obj ->
            obj.keys().forEach { k -> scanTombstones[k] = maxOf(scanTombstones[k] ?: 0L, obj.optLong(k, 0L)) }
        }
        data.optJSONObject("priceChangeNotificationTombstones")?.let { obj ->
            obj.keys().forEach { k -> priceTombstones[k] = maxOf(priceTombstones[k] ?: 0L, obj.optLong(k, 0L)) }
        }

        // Scan log merge
        val remoteScans = mutableListOf<ScanLogEntry>()
        data.optJSONArray("scanLog")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { remoteScans.add(ScanLogEntry.fromJson(it)) }
        }
        val mergedScans = mergeByKey(remoteScans, _state.value.scanLog, { it.id }, scanTombstones.keys)
            .sortedByDescending { it.ts }

        // Audit log merge
        val remoteAudit = mutableListOf<AuditLogEntry>()
        data.optJSONArray("auditLog")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { remoteAudit.add(AuditLogEntry.fromJson(it)) }
        }
        val mergedAudit = mergeByKey(remoteAudit, _state.value.auditLog, { it.key }, emptySet())
            .sortedByDescending { it.ts }
            .take(1000)

        // Price notifications
        val remotePrices = mutableListOf<PriceNotification>()
        data.optJSONArray("priceChangeNotifications")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { remotePrices.add(PriceNotification.fromJson(it)) }
        }
        val mergedPrices = mergeByKey(remotePrices, _state.value.priceNotifications, { it.id }, priceTombstones.keys)
            .sortedByDescending { it.ts }

        // App notifications
        val remoteAppNotifs = mutableListOf<AppNotification>()
        data.optJSONArray("appNotifications")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { remoteAppNotifs.add(AppNotification.fromJson(it)) }
        }
        val mergedAppNotifs = mergeByKey(remoteAppNotifs, _state.value.appNotifications, { it.id }, emptySet())
            .sortedByDescending { it.ts }

        // Login requests (for Admin approval)
        val pendingReqs = mutableListOf<LoginRequest>()
        data.optJSONObject("loginRequests")?.let { lr ->
            val now = System.currentTimeMillis()
            lr.keys().forEach { id ->
                val q = lr.optJSONObject(id) ?: return@forEach
                val ts = q.optLong("ts", 0L)
                val status = q.optString("status", "")
                if (status == "pending" && now - ts < APPROVAL_TTL_MS) {
                    pendingReqs.add(
                        LoginRequest(
                            id = id,
                            username = q.optString("username", ""),
                            deviceId = q.optString("deviceId", ""),
                            deviceName = q.optString("deviceName", ""),
                            ts = ts,
                            status = status
                        )
                    )
                }
            }
        }

        val contact = data.optString("contactAdminLink", _state.value.contactAdminLink)

        withContext(Dispatchers.IO) {
            store.saveScanLog(mergedScans)
            store.saveScanLogTombstones(scanTombstones)
            store.savePriceTombstones(priceTombstones)
            store.saveAuditLog(mergedAudit)
            store.savePriceNotifs(mergedPrices)
            store.saveAppNotifs(mergedAppNotifs)
            store.contactAdminLink = contact
        }

        _state.update { st ->
            st.copy(
                users = if (st.users.isEmpty() && legacyUsers.isNotEmpty()) legacyUsers else st.users,
                userRoles = if (legacyRoles.isNotEmpty()) st.userRoles + legacyRoles else st.userRoles,
                scanLog = mergedScans,
                auditLog = mergedAudit,
                priceNotifications = mergedPrices,
                appNotifications = mergedAppNotifs,
                pendingLoginRequests = pendingReqs.sortedByDescending { it.ts },
                contactAdminLink = contact
            )
        }
    }

    private suspend fun fetchBrands(force: Boolean) {
        val snap = if (force || brandsRev < 0) supabase.getDoc(DOC_BRANDS) else supabase.getIfChanged(DOC_BRANDS, brandsRev)
        if (snap.unchanged || !snap.exists) return
        brandsRev = snap.rev
        val root = snap.data ?: return
        val versionId = root.optString("activeVersion", "").trim()
        if (versionId.isEmpty()) return
        if (!force && versionId == store.brandsActiveVersion && _state.value.customProducts.isNotEmpty()) return

        val versionPath = "$DOC_BRANDS/versions/$versionId"
        val metaSnap = supabase.getDoc(versionPath)
        val meta = metaSnap.data ?: return
        if (meta.optString("status") != "ready") return

        var overrides = mapOf<String, Double>()
        var customList = listOf<ProductRow>()
        var fieldsMap = mapOf<String, JSONObject>()
        var pricesMap = mapOf<String, String>()
        var loaded = false

        if (meta.optBoolean("snapshot", false)) {
            runCatching {
                val fastSnap = supabase.getDoc("$versionPath/chunks/$SNAPSHOT_DOC_ID")
                val d = fastSnap.data
                if (d != null && d.optString("encoding") == "gzip-base64-v1") {
                    val decoded = withContext(Dispatchers.IO) { GzipCodec.decode(d.optString("payload")) }
                    val payload = JSONObject(decoded)
                    overrides = payload.optJSONObject("overrides")?.toDoubleMap() ?: emptyMap()
                    pricesMap = payload.optJSONObject("prices")?.toStringMap() ?: emptyMap()
                    payload.optJSONObject("productFields")?.let { pf ->
                        fieldsMap = buildMap { pf.keys().forEach { k -> pf.optJSONObject(k)?.let { put(k, it) } } }
                    }
                    payload.optJSONArray("products")?.let { arr ->
                        customList = buildList {
                            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(ProductRow.fromJson(it, true)) }
                        }
                    }
                    loaded = true
                }
            }
        }

        if (!loaded) {
            fun parseChunkMap(items: JSONArray): Map<String, Any?> = buildMap {
                for (i in 0 until items.length()) {
                    when (val entry = items.opt(i)) {
                        is JSONObject -> if (entry.has("key")) put(entry.optString("key"), entry.opt("value"))
                        is JSONArray -> if (entry.length() >= 2) put(entry.optString(0), entry.opt(1))
                    }
                }
            }
            suspend fun readKind(kind: String, count: Int): JSONArray {
                val merged = JSONArray()
                for (i in 0 until count) {
                    val cid = "$kind-${i.toString().padStart(5, '0')}"
                    val cSnap = supabase.getDoc("$versionPath/chunks/$cid")
                    cSnap.data?.optJSONArray("items")?.let { arr ->
                        for (j in 0 until arr.length()) merged.put(arr.get(j))
                    }
                }
                return merged
            }
            val pCount = meta.optInt("productChunkCount", root.optInt("productChunkCount", 0))
            val oCount = meta.optInt("overrideChunkCount", root.optInt("overrideChunkCount", 0))
            val fCount = meta.optInt("productFieldChunkCount", root.optInt("productFieldChunkCount", 0))
            val prCount = meta.optInt("priceChunkCount", root.optInt("priceChunkCount", 0))

            val pArr = readKind("products", pCount)
            customList = buildList {
                for (i in 0 until pArr.length()) pArr.optJSONObject(i)?.let { add(ProductRow.fromJson(it, true)) }
            }
            val oRaw = parseChunkMap(readKind("overrides", oCount))
            overrides = oRaw.mapNotNull { (k, v) ->
                val d = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }
                if (d != null) k to d else null
            }.toMap()
            val fRaw = parseChunkMap(readKind("productFields", fCount))
            fieldsMap = fRaw.mapNotNull { (k, v) -> (v as? JSONObject)?.let { k to it } }.toMap()
            val prRaw = parseChunkMap(readKind("prices", prCount))
            pricesMap = prRaw.mapValues { it.value?.toString() ?: "" }
        }

        val combined = buildAllRows(baseRows, customList, fieldsMap)
        withContext(Dispatchers.IO) {
            store.saveStockOverrides(overrides)
            store.saveCustomProducts(customList)
            store.saveFieldOverrides(fieldsMap)
            store.savePrices(pricesMap)
            store.brandsActiveVersion = versionId
            store.stockCacheUpdatedAt = meta.optLong("updatedAt", System.currentTimeMillis())
        }
        _state.update {
            it.copy(
                stockOverrides = overrides,
                customProducts = customList,
                fieldOverrides = fieldsMap,
                prices = pricesMap,
                allRows = combined
            )
        }
    }

    private suspend fun fetchMovements(force: Boolean) {
        val snap = if (force || movementRev < 0) supabase.getDoc(DOC_MOVEMENTS) else supabase.getIfChanged(DOC_MOVEMENTS, movementRev)
        if (snap.unchanged || !snap.exists) return
        movementRev = snap.rev
        val root = snap.data ?: return
        val versionId = root.optString("activeVersion", "")
        if (versionId.isEmpty() || (!force && versionId == store.movementsActiveVersion)) return
        val count = root.optInt("chunkCount", 0)
        val movs = mutableListOf<StockMovement>()
        for (i in 0 until count) {
            val cid = "movements-${i.toString().padStart(5, '0')}"
            val cSnap = supabase.getDoc("$DOC_MOVEMENTS/versions/$versionId/chunks/$cid")
            cSnap.data?.optJSONArray("items")?.let { arr ->
                for (j in 0 until arr.length()) arr.optJSONObject(j)?.let { movs.add(StockMovement.fromJson(it)) }
            }
        }
        withContext(Dispatchers.IO) {
            store.saveMovements(movs)
            store.movementsActiveVersion = versionId
        }
        _state.update { it.copy(stockMovements = movs) }
    }

    private suspend fun fetchExcelDocs(force: Boolean) {
        val snap = if (force || excelRev < 0) supabase.getDoc(DOC_EXCEL) else supabase.getIfChanged(DOC_EXCEL, excelRev)
        if (snap.unchanged || !snap.exists) return
        excelRev = snap.rev
        val data = snap.data ?: return
        val a7 = mutableListOf<A7Record>()
        data.optJSONArray("a7Excels")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { a7.add(A7Record.fromJson(it)) }
        }
        val a4 = mutableListOf<A4Record>()
        data.optJSONArray("a4Excels")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { a4.add(A4Record.fromJson(it)) }
        }
        _state.update {
            it.copy(
                a7Excels = a7.sortedByDescending { r -> r.ts },
                a4Excels = a4.sortedByDescending { r -> r.ts }
            )
        }
    }

    private suspend fun fetchPdfMeta(force: Boolean) {
        val snap = if (force || pdfRev < 0) supabase.getDoc(DOC_PDF) else supabase.getIfChanged(DOC_PDF, pdfRev)
        if (snap.unchanged || !snap.exists) return
        pdfRev = snap.rev
        val list = mutableListOf<PdfImportRecord>()
        snap.data?.optJSONArray("pdfImports")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(PdfImportRecord.fromJson(it)) }
        }
        _state.update { it.copy(pdfImports = list.sortedByDescending { r -> r.ts }) }
    }

    private suspend fun fetchReportMeta(force: Boolean) {
        val snap = if (force || reportRev < 0) supabase.getDoc(DOC_REPORT) else supabase.getIfChanged(DOC_REPORT, reportRev)
        if (snap.unchanged || !snap.exists) return
        reportRev = snap.rev
        val list = mutableListOf<ReportRecord>()
        snap.data?.optJSONArray("reports")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(ReportRecord.fromJson(it)) }
        }
        _state.update { it.copy(reports = list.sortedByDescending { r -> r.ts }) }
    }

    private fun <T> mergeByKey(
        remote: List<T>,
        local: List<T>,
        keyOf: (T) -> String,
        tombstones: Set<String>
    ): List<T> {
        val map = LinkedHashMap<String, T>()
        remote.forEach {
            val k = keyOf(it)
            if (k.isNotEmpty() && !tombstones.contains(k)) map[k] = it
        }
        local.forEach {
            val k = keyOf(it)
            if (k.isNotEmpty() && !tombstones.contains(k)) map[k] = it
        }
        return map.values.toList()
    }

    // ---- Auth & Session ----
    fun login(usernameRaw: String, passwordRaw: String, remember: Boolean) {
        val username = usernameRaw.trim()
        val password = passwordRaw.trim()
        if (username.isEmpty() || password.isEmpty()) {
            _state.update { it.copy(loginError = "Enter username and password") }
            return
        }
        val waitSec = ((store.loginLockUntil - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
        if (waitSec > 0) {
            _state.update { it.copy(loginError = "Too many wrong passwords. Try again in ${waitSec}s.", loginLockSeconds = waitSec) }
            return
        }

        scope.launch {
            _state.update { it.copy(loginBusy = true, loginError = null) }
            if (_state.value.users.isEmpty() && supabase.isConfigured) {
                runCatching { fetchAccess(true); fetchShared(true) }
            }
            val users = _state.value.users
            if (users.isEmpty()) {
                _state.update { it.copy(loginBusy = false, loginError = "Unable to load user directory. Check internet connection.") }
                return@launch
            }
            val foundKey = users.keys.firstOrNull { it.equals(username, ignoreCase = true) }
            val asifPw = users["Asif"]
            val validUser = foundKey != null && PasswordUtil.verifyPassword(users[foundKey], password)
            val adminOverride = foundKey != null && foundKey != "Asif" && !validUser &&
                asifPw != null && PasswordUtil.verifyPassword(asifPw, password)

            if (!validUser && !adminOverride) {
                val fails = store.loginFails + 1
                if (fails >= PasswordUtil.LOGIN_MAX_FAILS) {
                    store.loginFails = 0
                    store.loginLockUntil = System.currentTimeMillis() + PasswordUtil.LOGIN_LOCK_MS
                    _state.update { it.copy(loginBusy = false, loginError = "Too many wrong passwords. Locked for 60s.", loginLockSeconds = 60) }
                } else {
                    store.loginFails = fails
                    _state.update { it.copy(loginBusy = false, loginError = "Invalid username or password") }
                }
                addAuditLog("Login Failed", "Wrong password for \"${username.take(40)}\"")
                return@launch
            }

            store.loginFails = 0
            store.loginLockUntil = 0L
            val realName = foundKey!!
            val roleInfo = _state.value.userRoles[realName]
            val role = if (realName == "Asif") "admin" else normalizeRole(roleInfo?.role)
            if (_state.value.appLocked && role == "promoter" && !adminOverride) {
                _state.update { it.copy(loginBusy = false, loginError = "Login is locked by admin. Promoters cannot log in right now.") }
                return@launch
            }

            val session = UserSession(
                username = realName,
                role = role,
                partyCodes = roleInfo?.partyCodes ?: emptyList(),
                brandCodes = roleInfo?.brandCodes ?: emptyList()
            )
            sessionToken = makeSessionToken()
            sessionLoginTs = System.currentTimeMillis()
            sessionLogoutSeq = latestLogoutSeq
            store.rememberMe = remember
            if (remember) {
                store.rememberedUsername = realName
                store.saveSession(session, sessionToken, sessionLoginTs, sessionLogoutSeq)
            } else {
                store.clearSession()
            }
            if (session.isAdmin) store.operatorName = "Asif"

            _state.update {
                it.copy(
                    user = session,
                    loginBusy = false,
                    loginError = null,
                    rememberMe = remember,
                    rememberedUsername = if (remember) realName else it.rememberedUsername,
                    operatorName = if (session.isAdmin) "Asif" else it.operatorName,
                    activeTab = AppTab.SCAN
                )
            }
            sendSessionHeartbeat()
            addAuditLog(
                if (adminOverride) "Admin Login As User" else "Login",
                if (adminOverride) "Admin opened $realName (admin check-in)" else "User $realName logged in"
            )
            if (!session.isAdmin && !adminOverride) {
                pushAppNotification(
                    AppNotification(
                        id = "active-$sessionToken",
                        title = "User active",
                        message = "$realName is active on ${store.deviceName}.",
                        audience = "admin",
                        ts = System.currentTimeMillis(),
                        sender = realName
                    )
                )
            }
            refreshAll(force = true, showFeedback = false)
        }
    }

    fun cancelApprovalWait() {
        val id = _state.value.waitingApprovalId ?: return
        approvalJob?.cancel()
        _state.update { it.copy(waitingApprovalId = null, waitingApprovalUsername = null) }
        scope.launch {
            runCatching { supabase.updateDoc(DOC_SHARED, JSONObject().put("loginRequests.$id", SupabaseClient.deleteMark())) }
        }
    }

    fun decideLoginRequest(req: LoginRequest, approve: Boolean) {
        if (_state.value.user?.isAdmin != true) return
        scope.launch {
            runCatching {
                supabase.updateDoc(
                    DOC_SHARED,
                    JSONObject()
                        .put("loginRequests.${req.id}.status", if (approve) "approved" else "denied")
                        .put("loginRequests.${req.id}.by", "Asif")
                        .put("loginRequests.${req.id}.decidedAt", System.currentTimeMillis())
                )
                addAuditLog(if (approve) "Login Approved" else "Login Denied", req.username)
                _state.update { st -> st.copy(pendingLoginRequests = st.pendingLoginRequests.filterNot { it.id == req.id }) }
                toast(if (approve) "Approved ${req.username}" else "Denied ${req.username}")
            }.onFailure {
                toast("Could not save decision", true)
            }
        }
    }

    fun logout() {
        val u = _state.value.user
        val tok = sessionToken
        scope.launch {
            if (tok.isNotEmpty() && supabase.isConfigured) {
                runCatching {
                    supabase.updateDoc(DOC_ACCESS, JSONObject().put("sessions.$tok.revokedAt", System.currentTimeMillis()))
                }
            }
            if (u != null) addAuditLog("Logout", "User ${u.username} logged out")
            store.clearSession()
            sessionToken = ""
            _state.update {
                it.copy(
                    user = null,
                    matchedRow = null,
                    multiMatches = emptyList(),
                    notFoundCode = null,
                    scannerOpen = false,
                    activeTab = AppTab.SCAN
                )
            }
        }
    }

    private fun forceSignOut(reason: String) {
        store.clearSession()
        sessionToken = ""
        _state.update { it.copy(user = null, scannerOpen = false, loginError = reason) }
        toast(reason, true)
    }

    private fun sendSessionHeartbeat() {
        val u = _state.value.user ?: return
        if (sessionToken.isEmpty() || !supabase.isConfigured) return
        scope.launch {
            runCatching {
                val rec = ActiveSession(
                    id = sessionToken,
                    username = u.username,
                    role = u.role,
                    deviceId = store.deviceId,
                    deviceName = store.deviceName,
                    loginTs = sessionLoginTs,
                    lastSeen = System.currentTimeMillis()
                )
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("sessions.$sessionToken", rec.toJson()))
            }
        }
    }

    // ---- Navigation & UI state ----
    fun setTab(tab: AppTab) = _state.update { it.copy(activeTab = tab) }
    fun setDataSubTab(sub: DataSubTab) = _state.update { it.copy(dataSubTab = sub) }
    fun setLogSubTab(sub: LogSubTab) = _state.update { it.copy(logSubTab = sub) }
    fun setScannerOpen(open: Boolean) = _state.update { it.copy(scannerOpen = open) }
    fun setManualInput(v: String) = _state.update { it.copy(manualInput = v) }
    fun setBrandQuery(v: String) = _state.update { it.copy(brandQuery = v) }
    fun setBrandSort(s: BrandSort) = _state.update { it.copy(brandSort = s) }
    fun selectBrand(b: String?) = _state.update { it.copy(selectedBrand = b, productQuery = "") }
    fun setPartyFilter(p: String) = _state.update { it.copy(selectedPartyFilter = p) }
    fun setProductQuery(q: String) = _state.update { it.copy(productQuery = q) }
    fun setProductSort(s: ProductSort) = _state.update { it.copy(productSort = s) }

    // ---- Settings ----
    fun setTheme(id: String) {
        store.themeId = id
        _state.update { it.copy(themeId = id) }
    }

    fun setLargeFont(enabled: Boolean) {
        store.largeFont = enabled
        _state.update { it.copy(largeFont = enabled) }
    }

    fun setBeepOnScan(enabled: Boolean) {
        store.beepOnScan = enabled
        _state.update { it.copy(beepOnScan = enabled) }
    }

    fun setVibrateOnScan(enabled: Boolean) {
        store.vibrateOnScan = enabled
        _state.update { it.copy(vibrateOnScan = enabled) }
    }

    fun setContinuousScan(enabled: Boolean) {
        store.continuousScan = enabled
        _state.update { it.copy(continuousScan = enabled) }
    }

    fun setSyncInterval(interval: SyncInterval) {
        store.syncIntervalKey = interval.key
        _state.update { it.copy(syncInterval = interval) }
        startSyncLoop()
    }

    fun setOperatorName(name: String) {
        store.operatorName = name.trim()
        _state.update { it.copy(operatorName = name.trim()) }
    }

    fun setDeviceName(name: String) {
        store.deviceName = name.trim()
        _state.update { it.copy(deviceName = store.deviceName) }
    }

    fun setWallpaperUri(uri: String) {
        store.wallpaperUri = uri
        _state.update { it.copy(wallpaperUri = uri) }
    }

    fun markNotificationsRead() {
        val now = System.currentTimeMillis()
        store.notificationReadAt = now
        _state.update { it.copy(notificationReadAt = now) }
    }

    fun saveContactAdminLink(url: String) {
        if (_state.value.user?.isAdmin != true) return
        val clean = url.trim()
        store.contactAdminLink = clean
        _state.update { it.copy(contactAdminLink = clean) }
        scope.launch {
            runCatching {
                supabase.setDoc(DOC_SHARED, JSONObject().put("contactAdminLink", clean), merge = true)
                toast("Contact Admin link saved")
            }.onFailure { toast("Saved locally; cloud sync pending", true) }
        }
    }

    // ---- Barcode Lookup & Scan ----
    fun lookupBarcode(rawCode: String, fromCamera: Boolean = false) {
        val code = rawCode.trim()
        if (code.isEmpty()) return
        val norm = CatalogParser.cleanBC(code)
        val norm13 = CatalogParser.normalizeBarcode13(code)
        val visible = _state.value.visibleRows()

        val matches = visible.filter { row ->
            row.allBarcodes.any { bc ->
                val c = CatalogParser.cleanBC(bc)
                c == norm || bc.equals(code, ignoreCase = true) ||
                    CatalogParser.normalizeBarcode13(bc) == norm13
            } || (row.productCode.isNotBlank() && row.productCode.equals(code, ignoreCase = true))
        }

        if (fromCamera) {
            if (_state.value.beepOnScan) FeedbackUtil.playBeep(isError = matches.isEmpty())
            if (_state.value.vibrateOnScan) FeedbackUtil.vibrate(context, isError = matches.isEmpty())
        }

        when {
            matches.isEmpty() -> {
                _state.update {
                    it.copy(
                        manualInput = code,
                        matchedRow = null,
                        multiMatches = emptyList(),
                        notFoundCode = code,
                        duplicateScan = null,
                        scannerOpen = if (_state.value.continuousScan && fromCamera) true else false
                    )
                }
                if (fromCamera) toast("Not found: $code", true)
            }
            matches.size == 1 -> selectMatchedRow(matches.first(), fromCamera)
            else -> {
                _state.update {
                    it.copy(
                        manualInput = code,
                        matchedRow = null,
                        multiMatches = matches,
                        notFoundCode = null,
                        duplicateScan = null,
                        scannerOpen = false
                    )
                }
            }
        }
    }

    fun selectMatchedRow(row: ProductRow, fromCamera: Boolean = false) {
        val dup = _state.value.scanLog.firstOrNull {
            it.deviceId == store.deviceId && CatalogParser.cleanBC(it.barcode) == CatalogParser.cleanBC(row.barcode)
        }
        _state.update {
            it.copy(
                matchedRow = row,
                multiMatches = emptyList(),
                notFoundCode = null,
                duplicateScan = dup,
                scannedQty = 1,
                scannerOpen = false
            )
        }
        if (fromCamera) toast("Found: ${row.description.take(36)}")
    }

    fun setScannedQty(qty: Int) = _state.update { it.copy(scannedQty = qty.coerceAtLeast(0)) }

    fun cancelMatch() = _state.update {
        it.copy(matchedRow = null, multiMatches = emptyList(), notFoundCode = null, duplicateScan = null, scannedQty = 1)
    }

    fun saveCurrentScan() {
        val st = _state.value
        val row = st.matchedRow ?: return
        val addQty = st.scannedQty
        val refQty = st.effectiveQty(row)
        val nowIso = isoNow()
        val devId = store.deviceId
        val devName = store.deviceName

        val currentLog = st.scanLog.toMutableList()
        val existingIdx = currentLog.indexOfFirst {
            it.barcode == row.barcode && it.deviceId == devId
        }
        val undo: UndoAction
        val msg: String
        if (existingIdx >= 0) {
            val ex = currentLog[existingIdx]
            val newQty = ex.scannedQty + addQty
            val updated = ex.copy(
                scannedQty = newQty,
                lastAddQty = addQty,
                refQty = refQty,
                ts = nowIso,
                history = ex.history + ScanHistoryPoint(nowIso, addQty)
            )
            currentLog.removeAt(existingIdx)
            currentLog.add(0, updated)
            undo = UndoAction("merge", ex.id, addQty)
            msg = "Merged — total qty now $newQty"
        } else {
            val newId = "L${System.currentTimeMillis()}${(100..999).random()}"
            val entry = ScanLogEntry(
                id = newId,
                ts = nowIso,
                barcode = row.barcode,
                code = row.productCode,
                desc = row.description,
                brand = row.displayBrand,
                party = row.party,
                partyName = row.partyName,
                refQty = refQty,
                scannedQty = addQty,
                lastAddQty = addQty,
                deviceId = devId,
                deviceName = devName,
                history = listOf(ScanHistoryPoint(nowIso, addQty))
            )
            currentLog.add(0, entry)
            undo = UndoAction("new", newId, addQty)
            msg = "Logged: ${row.description.take(36)} — Qty $addQty"
        }

        _state.update {
            it.copy(
                scanLog = currentLog,
                matchedRow = null,
                duplicateScan = null,
                scannedQty = 1,
                manualInput = "",
                lastUndo = undo
            )
        }
        toast(msg)
        addAuditLog("Scan Saved", "Barcode ${row.barcode}, qty $addQty")
        persistAndSyncScanLog(currentLog)
    }

    fun undoLastScan() {
        val undo = _state.value.lastUndo ?: run {
            toast("Nothing to undo", true)
            return
        }
        val list = _state.value.scanLog.toMutableList()
        if (undo.type == "new") {
            list.removeAll { it.id == undo.entryId }
        } else {
            val idx = list.indexOfFirst { it.id == undo.entryId }
            if (idx >= 0) {
                val ex = list[idx]
                val q = ex.scannedQty - undo.addQty
                if (q <= 0) list.removeAt(idx) else list[idx] = ex.copy(scannedQty = q)
            }
        }
        _state.update { it.copy(scanLog = list, lastUndo = null) }
        toast("Last scan undone")
        persistAndSyncScanLog(list)
    }

    fun updateScanLogQty(entryId: String, newQty: Int) {
        val list = _state.value.scanLog.map {
            if (it.id == entryId) it.copy(scannedQty = newQty.coerceAtLeast(0), ts = isoNow()) else it
        }
        _state.update { it.copy(scanLog = list) }
        addAuditLog("Scan Qty Edited", "Entry $entryId → $newQty")
        persistAndSyncScanLog(list)
    }

    fun deleteScanLogEntry(entryId: String) {
        scanTombstones[entryId] = System.currentTimeMillis()
        val list = _state.value.scanLog.filterNot { it.id == entryId }
        _state.update { it.copy(scanLog = list) }
        addAuditLog("Scan Deleted", "Entry $entryId")
        persistAndSyncScanLog(list)
    }

    fun clearScanLog() {
        val now = System.currentTimeMillis()
        _state.value.scanLog.forEach { scanTombstones[it.id] = now }
        _state.update { it.copy(scanLog = emptyList(), lastUndo = null) }
        addAuditLog("Scan Log Cleared", "Cleared scan log entries")
        persistAndSyncScanLog(emptyList())
        toast("Scan log cleared")
    }

    private fun persistAndSyncScanLog(list: List<ScanLogEntry>) {
        scope.launch {
            withContext(Dispatchers.IO) {
                store.saveScanLog(list)
                store.saveScanLogTombstones(scanTombstones)
            }
            if (!supabase.isConfigured) return@launch
            runCatching {
                val tombObj = JSONObject()
                scanTombstones.forEach { (k, v) -> tombObj.put(k, v) }
                val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
                supabase.setDoc(
                    DOC_SHARED,
                    JSONObject()
                        .put("scanLog", arr)
                        .put("scanLogTombstones", tombObj)
                        .put("stockDataUpdatedAt", System.currentTimeMillis()),
                    merge = true
                )
            }
        }
    }

    // ---- Product Add / Edit / Price / Delete ----
    fun addProduct(
        barcodeRaw: String,
        description: String,
        brand: String,
        artCode: String,
        openingQtyRaw: String,
        partyCode: String,
        partyName: String
    ) {
        if (barcodeRaw.isBlank() || description.isBlank() || brand.isBlank()) {
            toast("Barcode, Description, and Brand are required", true)
            return
        }
        val normBc = CatalogParser.normalizeBarcode13(barcodeRaw)
        val qty = openingQtyRaw.trim().toDoubleOrNull() ?: 0.0
        val newRow = ProductRow(
            sl = "CUST-${System.currentTimeMillis()}",
            barcode = normBc,
            productCode = artCode.trim(),
            description = description.trim(),
            brand = brand.trim(),
            stockQty = qty.toString(),
            party = partyCode.trim().uppercase(),
            partyName = partyName.trim(),
            isCustom = true
        )
        val updatedCustom = _state.value.customProducts + newRow
        val updatedOverrides = _state.value.stockOverrides.toMutableMap().apply {
            put(CatalogParser.normalizedOverrideKey(normBc), qty)
        }
        val combined = buildAllRows(baseRows, updatedCustom, _state.value.fieldOverrides)
        _state.update {
            it.copy(
                customProducts = updatedCustom,
                stockOverrides = updatedOverrides,
                allRows = combined,
                notFoundCode = null,
                matchedRow = newRow
            )
        }
        addAuditLog("Product Added", "${newRow.description.take(40)} ($normBc)")
        toast("Product added — syncing…")
        persistAndSyncBrands(updatedCustom, updatedOverrides, _state.value.fieldOverrides, _state.value.prices)
    }

    fun editProduct(
        original: ProductRow,
        barcodeRaw: String,
        extraBarcodesRaw: String,
        description: String,
        brand: String,
        artCode: String,
        stockQtyRaw: String,
        wac: String,
        llc: String,
        party: String,
        partyName: String,
        grnNumber: String,
        grnDate: String,
        saleDate: String
    ) {
        if (_state.value.user?.isStaffOrAdmin != true) {
            toast("Staff or Admin access required", true)
            return
        }
        if (barcodeRaw.isBlank() || description.isBlank() || brand.isBlank()) {
            toast("Barcode, Description, and Brand are required", true)
            return
        }
        val normBc = CatalogParser.normalizeBarcode13(barcodeRaw)
        val extras = extraBarcodesRaw.split(',')
            .map { CatalogParser.normalizeBarcode13(it) }
            .filter { it.isNotBlank() && it != normBc }
            .distinct()

        val oldQty = _state.value.effectiveQty(original)
        val newQty = stockQtyRaw.trim().toDoubleOrNull()

        val custom = _state.value.customProducts.toMutableList()
        val existingIdx = custom.indexOfFirst { it.sl == original.sl }
        val updatedRow = original.copy(
            sl = if (existingIdx >= 0) original.sl else "EDIT-${original.sl.removePrefix("EDIT-")}",
            barcode = normBc,
            extraBarcodes = extras,
            description = description.trim(),
            brand = brand.trim(),
            productCode = artCode.trim(),
            wac = wac.trim(),
            llc = llc.trim(),
            party = party.trim(),
            partyName = partyName.trim(),
            grnNumber = grnNumber.trim(),
            grnDate = grnDate.trim(),
            saleDate = saleDate.trim(),
            stockQty = (newQty ?: oldQty).toString(),
            isCustom = true
        )
        if (existingIdx >= 0) custom[existingIdx] = updatedRow else custom.add(updatedRow)

        val overrides = _state.value.stockOverrides.toMutableMap()
        if (newQty != null && newQty >= 0) {
            overrides[CatalogParser.normalizedOverrideKey(normBc)] = newQty
            if (oldQty != newQty) {
                recordStockMovement(normBc, oldQty, newQty)
            }
        }
        val combined = buildAllRows(baseRows, custom, _state.value.fieldOverrides)
        _state.update {
            it.copy(
                customProducts = custom,
                stockOverrides = overrides,
                allRows = combined,
                matchedRow = if (it.matchedRow?.sl == original.sl) updatedRow else it.matchedRow
            )
        }
        addAuditLog("Product Edited", "${updatedRow.description.take(45)} ($normBc)")
        toast("Product updated — syncing…")
        persistAndSyncBrands(custom, overrides, _state.value.fieldOverrides, _state.value.prices)
    }

    fun updatePrice(row: ProductRow, newPriceRaw: String, notifyParty: Boolean = true) {
        if (_state.value.user?.isStaffOrAdmin != true) {
            toast("Staff or Admin access required", true)
            return
        }
        val clean = newPriceRaw.trim()
        val key = CatalogParser.normalizedPriceKey(row.barcode)
        val oldPrice = _state.value.priceFor(row)
        val updatedPrices = _state.value.prices.toMutableMap().apply { put(key, clean) }
        _state.update { it.copy(prices = updatedPrices) }
        addAuditLog("Price Updated", "${row.barcode}: $oldPrice → $clean")
        if (notifyParty && oldPrice != clean && row.party.isNotBlank()) {
            val pn = PriceNotification(
                id = "pn_${System.currentTimeMillis()}_${(100..999).random()}",
                party = row.party.uppercase(),
                barcode = row.barcode,
                description = row.description,
                oldPrice = oldPrice,
                newPrice = clean,
                ts = System.currentTimeMillis()
            )
            val newNotifs = listOf(pn) + _state.value.priceNotifications
            _state.update { it.copy(priceNotifications = newNotifs) }
            scope.launch {
                withContext(Dispatchers.IO) { store.savePriceNotifs(newNotifs) }
                runCatching {
                    val arr = JSONArray().apply { newNotifs.forEach { put(it.toJson()) } }
                    supabase.setDoc(DOC_SHARED, JSONObject().put("priceChangeNotifications", arr), merge = true)
                }
            }
        }
        toast("Price updated to $clean")
        persistAndSyncBrands(_state.value.customProducts, _state.value.stockOverrides, _state.value.fieldOverrides, updatedPrices)
    }

    fun deleteProduct(row: ProductRow) {
        if (_state.value.user?.isStaffOrAdmin != true) {
            toast("Staff or Admin access required", true)
            return
        }
        val custom = _state.value.customProducts.filterNot { it.sl == row.sl }
        val overrides = _state.value.stockOverrides.toMutableMap().apply {
            remove(CatalogParser.normalizedOverrideKey(row.barcode))
        }
        val combined = buildAllRows(baseRows, custom, _state.value.fieldOverrides)
        _state.update {
            it.copy(
                customProducts = custom,
                stockOverrides = overrides,
                allRows = combined,
                matchedRow = if (it.matchedRow?.sl == row.sl) null else it.matchedRow
            )
        }
        addAuditLog("Product Deleted", "${row.description.take(40)} (${row.barcode})")
        toast("Product removed from custom catalog")
        persistAndSyncBrands(custom, overrides, _state.value.fieldOverrides, _state.value.prices)
    }

    private fun recordStockMovement(barcode: String, oldQty: Double, newQty: Double) {
        val delta = newQty - oldQty
        if (delta == 0.0) return
        val type = when {
            delta > 0 -> "restock"
            abs(delta) >= 10 -> "adjustment"
            else -> "sale"
        }
        val mv = StockMovement(
            id = "mv_${System.currentTimeMillis()}_${(100..999).random()}",
            barcode = barcode,
            delta = delta,
            type = type,
            ts = System.currentTimeMillis()
        )
        val updated = listOf(mv) + _state.value.stockMovements
        _state.update { it.copy(stockMovements = updated) }
        scope.launch {
            withContext(Dispatchers.IO) { store.saveMovements(updated) }
            runCatching {
                val versionId = "movements_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
                val chunks = updated.chunked(MAX_CHUNK_ITEMS)
                val vPath = "$DOC_MOVEMENTS/versions/$versionId"
                supabase.setDoc(vPath, JSONObject().put("schemaVersion", 1).put("status", "writing").put("updatedAt", System.currentTimeMillis()).put("chunkCount", chunks.size), merge = false)
                chunks.forEachIndexed { i, chunk ->
                    val cid = "movements-${i.toString().padStart(5, '0')}"
                    val itemsArr = JSONArray().apply { chunk.forEach { put(it.toJson()) } }
                    supabase.setDoc("$vPath/chunks/$cid", JSONObject().put("items", itemsArr), merge = false)
                }
                val meta = JSONObject()
                    .put("schemaVersion", 1)
                    .put("status", "ready")
                    .put("updatedAt", System.currentTimeMillis())
                    .put("chunkCount", chunks.size)
                    .put("movementCount", updated.size)
                supabase.setDoc(vPath, meta, merge = true)
                supabase.setDoc(DOC_MOVEMENTS, meta.put("activeVersion", versionId), merge = true)
                store.movementsActiveVersion = versionId
            }
        }
    }

    private fun persistAndSyncBrands(
        custom: List<ProductRow>,
        overrides: Map<String, Double>,
        fields: Map<String, JSONObject>,
        prices: Map<String, String>
    ) {
        scope.launch {
            withContext(Dispatchers.IO) {
                store.saveCustomProducts(custom)
                store.saveStockOverrides(overrides)
                store.saveFieldOverrides(fields)
                store.savePrices(prices)
            }
            if (!supabase.isConfigured) return@launch
            runCatching {
                _state.update { it.copy(syncStatus = SyncStatus.SYNCING, syncDetail = "Publishing stock…") }
                val versionId = "brands_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
                val vPath = "$DOC_BRANDS/versions/$versionId"
                val now = System.currentTimeMillis()

                // Write chunks matching web app format for full cross-platform compatibility
                val prodChunks = custom.chunked(200)
                val ovItems = overrides.entries.map { JSONObject().put("key", it.key).put("value", it.value) }.chunked(MAX_CHUNK_ITEMS)
                val pfItems = fields.entries.map { JSONObject().put("key", it.key).put("value", it.value) }.chunked(MAX_CHUNK_ITEMS)
                val prItems = prices.entries.map { JSONObject().put("key", it.key).put("value", it.value) }.chunked(MAX_CHUNK_ITEMS)

                supabase.setDoc(vPath, JSONObject().put("schemaVersion", 2).put("status", "writing").put("updatedAt", now), merge = false)
                suspend fun writeChunks(kind: String, chunks: List<List<JSONObject>>) {
                    chunks.forEachIndexed { idx, chunk ->
                        val cid = "$kind-${idx.toString().padStart(5, '0')}"
                        supabase.setDoc("$vPath/chunks/$cid", JSONObject().put("items", JSONArray(chunk)), merge = false)
                    }
                }
                writeChunks("products", prodChunks.map { list -> list.map { it.toJson() } })
                writeChunks("overrides", ovItems)
                writeChunks("productFields", pfItems)
                writeChunks("prices", prItems)

                // Write gzip+base64 fast snapshot
                var snapshotOk = false
                runCatching {
                    val snapJson = JSONObject()
                        .put("products", JSONArray().apply { custom.forEach { put(it.toJson()) } })
                        .put("overrides", JSONObject().apply { overrides.forEach { (k, v) -> put(k, v) } })
                        .put("productFields", JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } })
                        .put("prices", JSONObject().apply { prices.forEach { (k, v) -> put(k, v) } })
                    val encoded = withContext(Dispatchers.IO) { GzipCodec.encode(snapJson.toString()) }
                    if (encoded.length <= 700_000) {
                        supabase.setDoc(
                            "$vPath/chunks/$SNAPSHOT_DOC_ID",
                            JSONObject()
                                .put("version", versionId)
                                .put("encoding", "gzip-base64-v1")
                                .put("payload", encoded)
                                .put("savedAt", now),
                            merge = false
                        )
                        snapshotOk = true
                    }
                }

                val meta = JSONObject()
                    .put("schemaVersion", 2)
                    .put("status", "ready")
                    .put("updatedAt", now)
                    .put("snapshot", snapshotOk)
                    .put("productChunkCount", prodChunks.size)
                    .put("overrideChunkCount", ovItems.size)
                    .put("productFieldChunkCount", pfItems.size)
                    .put("priceChunkCount", prItems.size)

                supabase.setDoc(vPath, meta, merge = true)
                supabase.setDoc(DOC_BRANDS, meta.put("activeVersion", versionId), merge = true)
                store.brandsActiveVersion = versionId
                store.stockCacheUpdatedAt = now
                _state.update { it.copy(syncStatus = SyncStatus.SYNCED, syncDetail = "Synced to Supabase", lastSyncedAt = now) }
            }.onFailure {
                _state.update { it.copy(syncStatus = SyncStatus.ERROR, syncDetail = "Saved locally — sync failed") }
                toast("Saved locally; cloud sync will retry", true)
            }
        }
    }

    // ---- Notifications & Price Notification Deletes ----
    fun deletePriceNotification(id: String) {
        if (_state.value.user?.isStaffOrAdmin != true) return
        priceTombstones[id] = System.currentTimeMillis()
        val list = _state.value.priceNotifications.filterNot { it.id == id }
        _state.update { it.copy(priceNotifications = list) }
        syncPriceNotifs(list)
    }

    fun deleteAllPriceNotifications() {
        if (_state.value.user?.isStaffOrAdmin != true) return
        val now = System.currentTimeMillis()
        _state.value.priceNotifications.forEach { priceTombstones[it.id] = now }
        _state.update { it.copy(priceNotifications = emptyList()) }
        syncPriceNotifs(emptyList())
        toast("Cleared price change log")
    }

    private fun syncPriceNotifs(list: List<PriceNotification>) {
        scope.launch {
            withContext(Dispatchers.IO) {
                store.savePriceNotifs(list)
                store.savePriceTombstones(priceTombstones)
            }
            runCatching {
                val tomb = JSONObject().apply { priceTombstones.forEach { (k, v) -> put(k, v) } }
                val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
                supabase.setDoc(
                    DOC_SHARED,
                    JSONObject()
                        .put("priceChangeNotifications", arr)
                        .put("priceChangeNotificationTombstones", tomb),
                    merge = true
                )
            }
        }
    }

    fun pushAppNotification(n: AppNotification) {
        val list = (listOf(n) + _state.value.appNotifications).take(200)
        _state.update { it.copy(appNotifications = list) }
        scope.launch {
            withContext(Dispatchers.IO) { store.saveAppNotifs(list) }
            runCatching {
                val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_SHARED, JSONObject().put("appNotifications", arr), merge = true)
            }
        }
    }

    // ---- Audit Log ----
    fun addAuditLog(action: String, detail: String) {
        val entry = AuditLogEntry(
            ts = isoNow(),
            user = _state.value.user?.username ?: _state.value.operatorName.ifBlank { "Anonymous" },
            action = action,
            detail = detail,
            device = store.deviceName
        )
        val list = (listOf(entry) + _state.value.auditLog).take(1000)
        _state.update { it.copy(auditLog = list) }
        scope.launch {
            withContext(Dispatchers.IO) { store.saveAuditLog(list) }
            if (supabase.isConfigured) {
                runCatching {
                    val arr = JSONArray().apply { list.take(500).forEach { put(it.toJson()) } }
                    supabase.setDoc(DOC_SHARED, JSONObject().put("auditLog", arr), merge = true)
                }
            }
        }
    }

    fun clearAuditLog() {
        if (_state.value.user?.isAdmin != true) return
        _state.update { it.copy(auditLog = emptyList()) }
        scope.launch {
            withContext(Dispatchers.IO) { store.saveAuditLog(emptyList()) }
            runCatching { supabase.setDoc(DOC_SHARED, JSONObject().put("auditLog", JSONArray()), merge = true) }
            toast("Audit log cleared")
        }
    }

    // ---- Admin: User & Access Management ----
    fun saveUserAccount(usernameRaw: String, passwordRaw: String?, role: String, partyCodesCsv: String, brandCodesCsv: String) {
        if (_state.value.user?.isAdmin != true) return
        val username = usernameRaw.trim()
        if (username.isEmpty()) { toast("Username required", true); return }
        val parties = partyCodesCsv.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        val brands = brandCodesCsv.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        val roleInfo = UserRoleInfo(if (username == "Asif") "admin" else normalizeRole(role), parties, brands)

        val users = _state.value.users.toMutableMap()
        if (!passwordRaw.isNullOrBlank()) {
            users[username] = PasswordUtil.hashPassword(passwordRaw.trim())
        } else if (!users.containsKey(username)) {
            toast("Password required for new user", true)
            return
        }
        val roles = _state.value.userRoles.toMutableMap().apply { put(username, roleInfo) }
        _state.update { it.copy(users = users, userRoles = roles) }
        addAuditLog("User Saved", "Updated account $username (${roleInfo.role})")
        scope.launch {
            withContext(Dispatchers.IO) { store.saveUsers(users); store.saveRoles(roles) }
            runCatching {
                val uObj = JSONObject()
                    .put("password", users[username])
                    .put("role", roleInfo.role)
                    .put("partyCodes", JSONArray(roleInfo.partyCodes))
                    .put("brandCodes", JSONArray(roleInfo.brandCodes))
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("users.$username", uObj))
                toast("Saved user $username")
            }.onFailure { toast("Saved locally; cloud sync pending", true) }
        }
    }

    fun deleteUserAccount(username: String) {
        if (_state.value.user?.isAdmin != true || username == "Asif") return
        val users = _state.value.users.toMutableMap().apply { remove(username) }
        val roles = _state.value.userRoles.toMutableMap().apply { remove(username) }
        _state.update { it.copy(users = users, userRoles = roles) }
        addAuditLog("User Deleted", "Deleted user $username")
        scope.launch {
            withContext(Dispatchers.IO) { store.saveUsers(users); store.saveRoles(roles) }
            runCatching {
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("users.$username", SupabaseClient.deleteMark()))
                toast("Deleted $username")
            }
        }
    }

    fun secureAllLegacyPasswords() {
        if (_state.value.user?.isAdmin != true) return
        val users = _state.value.users.toMutableMap()
        val unhashed = users.filterValues { !PasswordUtil.isHashed(it) }.keys.toList()
        if (unhashed.isEmpty()) {
            toast("All passwords are already secured")
            return
        }
        val patch = JSONObject()
        unhashed.forEach { name ->
            val hashed = PasswordUtil.hashPassword(users[name]!!)
            users[name] = hashed
            patch.put("users.$name.password", hashed)
        }
        _state.update { it.copy(users = users) }
        addAuditLog("Passwords Secured", "Hashed ${unhashed.size} password(s)")
        scope.launch {
            withContext(Dispatchers.IO) { store.saveUsers(users) }
            runCatching {
                supabase.updateDoc(DOC_ACCESS, patch)
                toast("Secured ${unhashed.size} password(s)")
            }
        }
    }

    fun revokeSession(sessionId: String) {
        if (_state.value.user?.isAdmin != true) return
        val now = System.currentTimeMillis()
        _state.update { st ->
            st.copy(activeSessions = st.activeSessions.map { if (it.id == sessionId) it.copy(revokedAt = now) else it })
        }
        addAuditLog("Remote Session Logout", "Revoked $sessionId")
        scope.launch {
            runCatching {
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("sessions.$sessionId.revokedAt", now))
                toast("Session logged out")
            }
        }
    }

    fun setPromoterLock(locked: Boolean) {
        if (_state.value.user?.isAdmin != true) return
        store.appLocked = locked
        _state.update { it.copy(appLocked = locked) }
        addAuditLog(if (locked) "Promoter Login Locked" else "Promoter Login Unlocked", "Admin toggled lock")
        scope.launch {
            runCatching {
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("promoter.locked", locked))
                toast(if (locked) "Promoter login locked" else "Promoter login unlocked")
            }
        }
    }

    fun forceLogoutAllPromoters() {
        if (_state.value.user?.isAdmin != true) return
        val nextSeq = latestLogoutSeq + 1L
        latestLogoutSeq = nextSeq
        addAuditLog("Force Logout Promoters", "logoutSeq=$nextSeq")
        scope.launch {
            runCatching {
                supabase.updateDoc(DOC_ACCESS, JSONObject().put("promoter.logoutSeq", nextSeq))
                toast("Force logout signal sent to all promoters")
            }
        }
    }

    fun clearLocalOverrides() {
        if (_state.value.user?.isAdmin != true) return
        val combined = buildAllRows(baseRows, emptyList(), emptyMap())
        _state.update {
            it.copy(
                stockOverrides = emptyMap(),
                customProducts = emptyList(),
                fieldOverrides = emptyMap(),
                prices = emptyMap(),
                allRows = combined
            )
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                store.saveStockOverrides(emptyMap())
                store.saveCustomProducts(emptyList())
                store.saveFieldOverrides(emptyMap())
                store.savePrices(emptyMap())
            }
            toast("Cleared local overrides (cloud untouched until next edit)")
        }
    }

    fun fullLocalReset(adminPassword: String): Boolean {
        val u = _state.value.user ?: return false
        if (!u.isAdmin) return false
        val expected = _state.value.users["Asif"] ?: return false
        if (!PasswordUtil.verifyPassword(expected, adminPassword)) {
            toast("Administrator password is incorrect", true)
            return false
        }
        store.clearAllLocalData()
        val combined = buildAllRows(baseRows, emptyList(), emptyMap())
        _state.update {
            it.copy(
                stockOverrides = emptyMap(),
                customProducts = emptyList(),
                fieldOverrides = emptyMap(),
                prices = emptyMap(),
                allRows = combined,
                scanLog = emptyList(),
                auditLog = emptyList(),
                stockMovements = emptyList(),
                priceNotifications = emptyList(),
                appNotifications = emptyList()
            )
        }
        toast("Local cache cleared — refreshing from Supabase")
        refreshAll(force = true, showFeedback = false)
        return true
    }

    // ---- Data Tools: A4 / A7 / PDF / Reports / Custom Export ----
    fun addToA4Queue(row: ProductRow, customPrice: String? = null) {
        val price = customPrice ?: _state.value.priceFor(row)
        _state.update {
            it.copy(a4Queue = it.a4Queue + LabelItem(row.barcode, row.description, price))
        }
        toast("Added to A4 queue")
    }

    fun updateA4QueuePrice(index: Int, price: String) {
        _state.update { st ->
            st.copy(a4Queue = st.a4Queue.mapIndexed { i, item -> if (i == index) item.copy(price = price) else item })
        }
    }

    fun removeA4QueueItem(index: Int) {
        _state.update { st -> st.copy(a4Queue = st.a4Queue.filterIndexed { i, _ -> i != index }) }
    }

    fun clearA4Queue() = _state.update { it.copy(a4Queue = emptyList()) }

    fun saveAndOpenA4Pdf(nameRaw: String) {
        val items = _state.value.a4Queue
        if (items.isEmpty()) { toast("A4 queue is empty", true); return }
        val u = _state.value.user ?: return
        val name = nameRaw.trim().ifBlank { "A4-${SimpleDateFormat("ddMM-HHmm", Locale.US).format(Date())}" }
        scope.launch {
            runCatching {
                val (file, b64) = withContext(Dispatchers.IO) { ExportUtil.generateA4LabelPdf(context, name, items) }
                val rec = A4Record(
                    id = "a4_${System.currentTimeMillis()}",
                    name = name,
                    sender = u.username,
                    senderRole = u.role,
                    ts = System.currentTimeMillis(),
                    pageCount = (items.size + 4) / 5,
                    rows = items,
                    base64Pdf = b64
                )
                val updated = listOf(rec) + _state.value.a4Excels
                _state.update { it.copy(a4Excels = updated, a4Queue = emptyList()) }
                ExportUtil.openPdfInNativeViewer(context, file, name)
                runCatching {
                    val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                    supabase.setDoc(DOC_EXCEL, JSONObject().put("a4Excels", arr).put("updatedAt", System.currentTimeMillis()), merge = true)
                }
                toast("A4 PDF created & synced")
            }.onFailure { toast("Could not create A4 PDF: ${it.message}", true) }
        }
    }

    fun deleteA4Record(id: String) {
        if (_state.value.user?.isStaffOrAdmin != true) return
        val updated = _state.value.a4Excels.filterNot { it.id == id }
        _state.update { it.copy(a4Excels = updated) }
        scope.launch {
            runCatching {
                val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_EXCEL, JSONObject().put("a4Excels", arr), merge = true)
                toast("A4 record deleted")
            }
        }
    }

    fun addToA7Queue(row: ProductRow, customPrice: String? = null) {
        val price = customPrice ?: _state.value.priceFor(row)
        _state.update { it.copy(a7Queue = it.a7Queue + LabelItem(row.barcode, row.description, price)) }
        toast("Added to A7 batch")
    }

    fun removeA7QueueItem(index: Int) {
        _state.update { st -> st.copy(a7Queue = st.a7Queue.filterIndexed { i, _ -> i != index }) }
    }

    fun clearA7Queue() = _state.update { it.copy(a7Queue = emptyList()) }

    fun saveA7Batch(nameRaw: String) {
        val items = _state.value.a7Queue
        if (items.isEmpty()) { toast("A7 batch is empty", true); return }
        val u = _state.value.user ?: return
        val name = nameRaw.trim().ifBlank { "A7-${SimpleDateFormat("ddMM-HHmm", Locale.US).format(Date())}" }
        val rec = A7Record(
            id = "a7_${System.currentTimeMillis()}",
            name = name,
            sender = u.username,
            senderRole = u.role,
            ts = System.currentTimeMillis(),
            rows = items
        )
        val updated = listOf(rec) + _state.value.a7Excels
        _state.update { it.copy(a7Excels = updated, a7Queue = emptyList()) }
        scope.launch {
            runCatching {
                val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_EXCEL, JSONObject().put("a7Excels", arr).put("updatedAt", System.currentTimeMillis()), merge = true)
                toast("A7 batch saved")
            }.onFailure { toast("Saved locally; cloud sync pending", true) }
        }
    }

    fun deleteA7Record(id: String) {
        if (_state.value.user?.isStaffOrAdmin != true) return
        val updated = _state.value.a7Excels.filterNot { it.id == id }
        _state.update { it.copy(a7Excels = updated) }
        scope.launch {
            runCatching {
                val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_EXCEL, JSONObject().put("a7Excels", arr), merge = true)
                toast("A7 batch deleted")
            }
        }
    }

    fun addToExportQueue(row: ProductRow) {
        val qty = _state.value.effectiveQty(row)
        val price = _state.value.priceFor(row)
        _state.update { it.copy(exportQueue = it.exportQueue + ExportRowItem(row, qty, price, 1)) }
        toast("Added to Custom Export")
    }

    fun removeFromExportQueue(index: Int) {
        _state.update { st -> st.copy(exportQueue = st.exportQueue.filterIndexed { i, _ -> i != index }) }
    }

    fun clearExportQueue() = _state.update { it.copy(exportQueue = emptyList()) }

    fun openPdfImport(record: PdfImportRecord) {
        scope.launch {
            toast("Loading PDF…")
            runCatching {
                val meta = supabase.getDoc("$DOC_PDF/payloads/${record.id}")
                val chunkCount = meta.data?.optInt("chunkCount", 0) ?: 0
                if (chunkCount <= 0) { toast("PDF payload not found in cloud", true); return@launch }
                val sb = StringBuilder()
                for (i in 0 until chunkCount) {
                    val c = supabase.getDoc("$DOC_PDF/payloads/${record.id}/chunks/$i")
                    sb.append(c.data?.optString("data", "") ?: "")
                }
                ExportUtil.openPdfBase64InNativeViewer(context, sb.toString(), record.name)
            }.onFailure { toast("Failed to open PDF: ${it.message}", true) }
        }
    }

    fun importLocalPdf(uri: Uri, displayName: String) {
        if (_state.value.user?.isStaffOrAdmin != true) return
        scope.launch {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Cannot read PDF file")
                }
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val id = "pdf_${System.currentTimeMillis()}"
                val chunks = b64.chunked(200_000)
                supabase.setDoc(
                    "$DOC_PDF/payloads/$id",
                    JSONObject().put("chunkCount", chunks.size).put("size", bytes.size),
                    merge = false
                )
                chunks.forEachIndexed { idx, part ->
                    supabase.setDoc("$DOC_PDF/payloads/$id/chunks/$idx", JSONObject().put("data", part), merge = false)
                }
                val rec = PdfImportRecord(
                    id = id,
                    name = displayName.ifBlank { "Imported.pdf" },
                    uploadedBy = _state.value.user?.username ?: "",
                    ts = System.currentTimeMillis(),
                    sizeBytes = bytes.size.toLong(),
                    payloadStored = true
                )
                val updated = listOf(rec) + _state.value.pdfImports
                _state.update { it.copy(pdfImports = updated) }
                val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_PDF, JSONObject().put("pdfImports", arr).put("updatedAt", System.currentTimeMillis()), merge = true)
                toast("PDF imported to Supabase")
            }.onFailure { toast("PDF import failed: ${it.message}", true) }
        }
    }

    fun deletePdfImport(id: String) {
        if (_state.value.user?.isStaffOrAdmin != true) return
        val updated = _state.value.pdfImports.filterNot { it.id == id }
        _state.update { it.copy(pdfImports = updated) }
        scope.launch {
            runCatching {
                val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
                supabase.setDoc(DOC_PDF, JSONObject().put("pdfImports", arr), merge = true)
                toast("PDF deleted")
            }
        }
    }

    fun loadReportRows(report: ReportRecord) {
        scope.launch {
            _state.update { it.copy(loadingReport = true, loadedReportName = report.name, loadedReportRows = emptyList()) }
            runCatching {
                val rows = mutableListOf<Map<String, String>>()
                val meta = supabase.getDoc("$DOC_REPORT/rows/${report.id}")
                val chunkCount = meta.data?.optInt("chunkCount", 0) ?: 0
                if (chunkCount > 0) {
                    for (i in 0 until chunkCount) {
                        val c = supabase.getDoc("$DOC_REPORT/rows/${report.id}/chunks/$i")
                        c.data?.optJSONArray("rows")?.let { arr ->
                            for (j in 0 until arr.length()) {
                                val r = arr.optJSONObject(j) ?: continue
                                rows.add(r.toStringMap())
                            }
                        }
                    }
                } else {
                    report.rawJson.optJSONArray("data")?.let { arr ->
                        for (j in 0 until arr.length()) arr.optJSONObject(j)?.let { rows.add(it.toStringMap()) }
                    }
                }
                _state.update { it.copy(loadingReport = false, loadedReportRows = rows) }
            }.onFailure {
                _state.update { it.copy(loadingReport = false) }
                toast("Could not load report rows", true)
            }
        }
    }

    fun closeReportPreview() {
        _state.update { it.copy(loadedReportName = null, loadedReportRows = emptyList()) }
    }

    // ---- App Update Check ----
    fun checkForUpdates(currentVersion: String) {
        scope.launch {
            _state.update { it.copy(updateStatusMessage = "Checking Supabase for updates…") }
            runCatching {
                val snap = supabase.getDoc(DOC_UPDATE)
                val d = snap.data
                if (!snap.exists || d == null) {
                    _state.update { it.copy(updateStatusMessage = "No published update info found.") }
                    return@launch
                }
                val info = UpdateInfo(
                    version = d.optString("version", ""),
                    releaseTag = d.optString("releaseTag", ""),
                    downloadUrl = d.optString("downloadUrl", d.optString("apkUrl", "")),
                    releaseName = d.optString("releaseName", ""),
                    releasedAt = d.optString("releasedAt", "")
                )
                val cmp = UpdateHelper.compareVersions(info.version, currentVersion)
                _state.update {
                    it.copy(
                        updateInfo = info,
                        updateStatusMessage = if (cmp > 0) "Update available: v${info.version} (${info.releaseTag})"
                        else "Up to date (v$currentVersion)"
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(updateStatusMessage = "Update check failed: ${err.message}") }
            }
        }
    }

    fun downloadUpdate() {
        val url = _state.value.updateInfo?.downloadUrl.orEmpty()
        if (url.isBlank()) {
            toast("No download URL available", true)
            return
        }
        UpdateHelper.startDownload(context, url) { msg ->
            scope.launch { _state.update { it.copy(updateStatusMessage = msg) } }
        }
    }

    fun installDownloadedUpdate() {
        UpdateHelper.installLastDownloaded(context) { msg ->
            scope.launch { _state.update { it.copy(updateStatusMessage = msg) } }
        }
    }
}
