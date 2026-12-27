package com.abdulasif.pdtstockscanner.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.abdulasif.pdtstockscanner.BuildConfig
import com.abdulasif.pdtstockscanner.data.AppNotification
import com.abdulasif.pdtstockscanner.data.AppThemeOption
import com.abdulasif.pdtstockscanner.data.ExportUtil
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.FhlUiState
import com.abdulasif.pdtstockscanner.data.SyncInterval
import com.abdulasif.pdtstockscanner.ui.components.ConfirmDialog
import com.abdulasif.pdtstockscanner.ui.components.DetailLine
import com.abdulasif.pdtstockscanner.ui.components.FhlCard
import com.abdulasif.pdtstockscanner.ui.components.StatTile
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockGreen
import com.abdulasif.pdtstockscanner.ui.theme.StockRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(state: FhlUiState, repo: FhlRepository) {
    val context = LocalContext.current
    val isAdmin = state.user?.isAdmin == true
    val fmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.US) }

    var operatorInput by remember(state.operatorName) { mutableStateOf(state.operatorName) }
    var deviceInput by remember(state.deviceName) { mutableStateOf(state.deviceName) }
    var contactInput by remember(state.contactAdminLink) { mutableStateOf(state.contactAdminLink) }

    var showThemeDialog by remember { mutableStateOf(false) }
    var showUsersDialog by remember { mutableStateOf(false) }
    var showSessionsDialog by remember { mutableStateOf(false) }
    var showAuditDialog by remember { mutableStateOf(false) }
    var showNotifyComposer by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showClearOverridesConfirm by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            repo.setWallpaperUri(uri.toString())
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Choose App Theme") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeOption.ALL.forEach { opt ->
                        FhlCard(onClick = { repo.setTheme(opt.id); showThemeDialog = false }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(opt.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                if (state.themeId == opt.id) Text("Active", color = opt.accentColor, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Close") } }
        )
    }

    if (showUsersDialog && isAdmin) {
        UserManagementDialog(state = state, repo = repo, onDismiss = { showUsersDialog = false })
    }

    if (showSessionsDialog && isAdmin) {
        AlertDialog(
            onDismissRequest = { showSessionsDialog = false },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Active Sessions (${state.activeSessions.count { !it.isRevoked }})") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.activeSessions.filter { !it.isRevoked }.forEach { s ->
                        FhlCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${s.username} (${s.role})", fontWeight = FontWeight.Bold)
                                    Text("${s.deviceName} • ${fmt.format(Date(s.lastSeen))}", style = MaterialTheme.typography.bodySmall, color = MutedText)
                                }
                                TextButton(onClick = { repo.revokeSession(s.id) }) {
                                    Text("Revoke", color = StockRed)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSessionsDialog = false }) { Text("Close") } }
        )
    }

    if (showAuditDialog && isAdmin) {
        AlertDialog(
            onDismissRequest = { showAuditDialog = false },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Audit Log (${state.auditLog.size})") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.auditLog.take(80).forEach { a ->
                        FhlCard {
                            Text("${a.action} — ${a.user}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(a.detail, style = MaterialTheme.typography.bodySmall, color = MutedText)
                            Text(a.ts.take(19).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = LocalFhlTheme.current.accentColor)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAuditDialog = false }) { Text("Close") } },
            dismissButton = {
                TextButton(onClick = { repo.clearAuditLog() }) { Text("Clear", color = StockRed) }
            }
        )
    }

    if (showNotifyComposer && isAdmin) {
        var title by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var audience by remember { mutableStateOf("all") }
        var parties by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNotifyComposer = false },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Send Custom Notification") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(msg, { msg = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("all", "admin", "parties").forEach { aud ->
                            FilterChip(selected = audience == aud, onClick = { audience = aud }, label = { Text(aud.replaceFirstChar { it.uppercase() }) })
                        }
                    }
                    if (audience == "parties") {
                        OutlinedTextField(parties, { parties = it }, label = { Text("Party codes (comma)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (msg.isNotBlank()) {
                        repo.pushAppNotification(
                            AppNotification(
                                id = "cust_${System.currentTimeMillis()}",
                                title = title.ifBlank { "Announcement" },
                                message = msg.trim(),
                                audience = audience,
                                partyCodes = parties.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() },
                                ts = System.currentTimeMillis(),
                                sender = state.user?.username ?: "Asif"
                            )
                        )
                        showNotifyComposer = false
                    }
                }) { Text("Send") }
            },
            dismissButton = { TextButton(onClick = { showNotifyComposer = false }) { Text("Cancel") } }
        )
    }

    if (showResetDialog && isAdmin) {
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = LocalFhlTheme.current.panelColor,
            title = { Text("Full Local Reset") },
            text = {
                Column {
                    Text("Clears local caches and re-syncs from Supabase. Enter Asif's password to confirm.", style = MaterialTheme.typography.bodySmall, color = MutedText)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it },
                        label = { Text("Admin password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StockRed, contentColor = Color.White),
                    onClick = { if (repo.fullLocalReset(pw)) showResetDialog = false }
                ) { Text("Reset Cache") }
            },
            dismissButton = { TextButton(onClick = { showResetDialog = false }) { Text("Cancel") } }
        )
    }

    if (showClearOverridesConfirm) {
        ConfirmDialog(
            title = "Clear Local Overrides",
            message = "Clears stock/price/custom overrides on this device.",
            confirmText = "Clear",
            isDestructive = true,
            onConfirm = { repo.clearLocalOverrides() },
            onDismiss = { showClearOverridesConfirm = false }
        )
    }

    if (showLogoutConfirm) {
        ConfirmDialog(
            title = "Log Out",
            message = "Sign out ${state.user?.username.orEmpty()} from this device?",
            confirmText = "Log Out",
            isDestructive = true,
            onConfirm = { repo.logout() },
            onDismiss = { showLogoutConfirm = false }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Account & Device Bento
        item {
            SectionTitle("Account & Device")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile("Logged in as", state.user?.username ?: "-", modifier = Modifier.weight(1f))
                StatTile("Role", state.user?.role?.replaceFirstChar { it.uppercase() } ?: "-", accent = LocalFhlTheme.current.accentColor, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            FhlCard {
                OutlinedTextField(operatorInput, { operatorInput = it }, label = { Text("Operator Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(deviceInput, { deviceInput = it }, label = { Text("Device Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(onClick = { repo.setOperatorName(operatorInput); repo.setDeviceName(deviceInput) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Save Names")
                }
            }
        }

        // Appearance
        item {
            SectionTitle("Appearance & Display")
            FhlCard {
                SettingActionRow("App Theme", state.activeTheme.name, Icons.Default.Palette) { showThemeDialog = true }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { wallpaperPicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) {
                        Text("Pick Wallpaper")
                    }
                    if (state.wallpaperUri.isNotBlank()) {
                        OutlinedButton(onClick = { repo.setWallpaperUri("") }) { Text("Clear") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                ToggleRow("Large Display Font", state.largeFont) { repo.setLargeFont(it) }
            }
        }

        // Scanning prefs
        item {
            SectionTitle("Scanning Preferences")
            FhlCard {
                ToggleRow("Beep on Scan", state.beepOnScan) { repo.setBeepOnScan(it) }
                ToggleRow("Vibrate on Scan", state.vibrateOnScan) { repo.setVibrateOnScan(it) }
                ToggleRow("Continuous Scan Mode", state.continuousScan) { repo.setContinuousScan(it) }
            }
        }

        // Sync
        item {
            SectionTitle("Stock & Cloud Sync")
            FhlCard {
                DetailLine("Backend", "Supabase (fs_docs RPC)")
                DetailLine("Status", "${state.syncStatus.label} — ${state.syncDetail}")
                if (state.lastSyncedAt > 0) DetailLine("Last Sync", fmt.format(Date(state.lastSyncedAt)))
                Spacer(Modifier.height(8.dp))
                Button(onClick = { repo.refreshAll(force = true, showFeedback = true) }, enabled = !state.isRefreshing, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isRefreshing) "Syncing…" else "Refresh Stock & Prices")
                }
                Spacer(Modifier.height(8.dp))
                Text("Sync Interval", style = MaterialTheme.typography.labelMedium, color = MutedText)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SyncInterval.entries.forEach { si ->
                        FilterChip(selected = state.syncInterval == si, onClick = { repo.setSyncInterval(si) }, label = { Text(si.label) })
                    }
                }
            }
        }

        // Admin-only section
        if (isAdmin) {
            item {
                SectionTitle("Admin Controls (Asif)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile("Users", state.users.size.toString(), modifier = Modifier.weight(1f))
                    StatTile("Sessions", state.activeSessions.count { !it.isRevoked }.toString(), modifier = Modifier.weight(1f))
                    StatTile("Audit", state.auditLog.size.toString(), modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                FhlCard {
                    SettingActionRow("User Management", "Roles, passwords & party access", Icons.Default.AdminPanelSettings) { showUsersDialog = true }
                    SettingActionRow("Active Sessions", "View & remotely revoke", Icons.Default.Security) { showSessionsDialog = true }
                    SettingActionRow("Custom Notification", "Broadcast to staff/parties", Icons.Default.Notifications) { showNotifyComposer = true }
                    SettingActionRow("Audit Log", "${state.auditLog.size} recorded event(s)", Icons.Default.Lock) { showAuditDialog = true }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow("Lock Promoter Login", state.appLocked) { repo.setPromoterLock(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { repo.forceLogoutAllPromoters() }, modifier = Modifier.weight(1f)) { Text("Force Logout Promoters") }
                        OutlinedButton(onClick = { repo.secureAllLegacyPasswords() }, modifier = Modifier.weight(1f)) { Text("Hash Passwords") }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(contactInput, { contactInput = it }, label = { Text("Contact Admin URL (HTTPS)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { repo.saveContactAdminLink(contactInput) }, modifier = Modifier.fillMaxWidth()) { Text("Save Contact Link") }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showClearOverridesConfirm = true }, modifier = Modifier.weight(1f)) { Text("Clear Overrides", color = StockRed) }
                        OutlinedButton(onClick = { showResetDialog = true }, modifier = Modifier.weight(1f)) { Text("Full Reset", color = StockRed) }
                    }
                }
            }
        }

        // Support & Update
        item {
            SectionTitle("Help, Updates & About")
            FhlCard {
                if (state.contactAdminLink.isNotBlank()) {
                    SettingActionRow("Contact Admin", state.contactAdminLink, Icons.Default.SupportAgent) {
                        ExportUtil.openExternalUrl(context, state.contactAdminLink)
                    }
                }
                SettingActionRow("Check for Updates", state.updateStatusMessage ?: "Read appSettings/updateInfo", Icons.Default.SystemUpdate) {
                    repo.checkForUpdates(BuildConfig.VERSION_NAME)
                }
                if (state.updateInfo != null && state.updateInfo.downloadUrl.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { repo.downloadUpdate() }, modifier = Modifier.weight(1f)) { Text("Download APK") }
                        OutlinedButton(onClick = { repo.installDownloadedUpdate() }, modifier = Modifier.weight(1f)) { Text("Install") }
                    }
                }
                Spacer(Modifier.height(10.dp))
                DetailLine("App Name", "FHL ELECTRONICS")
                DetailLine("Version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
                DetailLine("Package ID", BuildConfig.APPLICATION_ID)
                DetailLine("Edition", "Full Native Kotlin + Jetpack Compose")
                DetailLine("Repository", BuildConfig.GITHUB_REPO)
            }
        }

        // Logout
        item {
            Button(
                onClick = { showLogoutConfirm = true },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StockRed, contentColor = Color.White)
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Log Out", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MutedText,
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp, top = 4.dp)
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingActionRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = LocalFhlTheme.current.accentColor)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MutedText)
        }
        Text("›", color = MutedText)
    }
}

@Composable
private fun UserManagementDialog(state: FhlUiState, repo: FhlRepository, onDismiss: () -> Unit) {
    var uName by remember { mutableStateOf("") }
    var uPass by remember { mutableStateOf("") }
    var uRole by remember { mutableStateOf("promoter") }
    var uParties by remember { mutableStateOf("") }
    var uBrands by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalFhlTheme.current.panelColor,
        title = { Text("User Management") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(uName, { uName = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(uPass, { uPass = it }, label = { Text("Password (blank to keep)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("promoter", "staff", "admin").forEach { r ->
                        FilterChip(selected = uRole == r, onClick = { uRole = r }, label = { Text(r.replaceFirstChar { it.uppercase() }) })
                    }
                }
                OutlinedTextField(uParties, { uParties = it }, label = { Text("Party Codes (comma)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(uBrands, { uBrands = it }, label = { Text("Brand Codes (comma)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    repo.saveUserAccount(uName, uPass.ifBlank { null }, uRole, uParties, uBrands)
                    uName = ""; uPass = ""; uParties = ""; uBrands = ""
                }, modifier = Modifier.fillMaxWidth()) { Text("Save User") }
                Spacer(Modifier.height(6.dp))
                Text("Existing Users (${state.users.size})", style = MaterialTheme.typography.labelMedium, color = MutedText)
                state.users.keys.sorted().forEach { name ->
                    val roleInfo = state.userRoles[name]
                    FhlCard(onClick = {
                        uName = name
                        uPass = ""
                        uRole = if (name == "Asif") "admin" else (roleInfo?.role ?: "staff")
                        uParties = roleInfo?.partyCodes?.joinToString(",") ?: ""
                        uBrands = roleInfo?.brandCodes?.joinToString(",") ?: ""
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, fontWeight = FontWeight.Bold)
                                Text(
                                    "${if (name == "Asif") "admin" else roleInfo?.role ?: "staff"} • ${roleInfo?.partyCodes?.joinToString(",").orEmpty()} ${roleInfo?.brandCodes?.joinToString(",").orEmpty()}",
                                    style = MaterialTheme.typography.bodySmall, color = MutedText
                                )
                            }
                            if (name != "Asif") {
                                IconButton(onClick = { repo.deleteUserAccount(name) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StockRed)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
