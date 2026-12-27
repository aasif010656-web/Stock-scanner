package com.abdulasif.pdtstockscanner

import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abdulasif.pdtstockscanner.data.AppTab
import com.abdulasif.pdtstockscanner.data.FhlRepository
import com.abdulasif.pdtstockscanner.data.LogSubTab
import com.abdulasif.pdtstockscanner.data.ProductRow
import com.abdulasif.pdtstockscanner.ui.components.SyncBadge
import com.abdulasif.pdtstockscanner.ui.screens.AgingScreen
import com.abdulasif.pdtstockscanner.ui.screens.BrandsScreen
import com.abdulasif.pdtstockscanner.ui.screens.DataScreen
import com.abdulasif.pdtstockscanner.ui.screens.EditProductDialog
import com.abdulasif.pdtstockscanner.ui.screens.LogScreen
import com.abdulasif.pdtstockscanner.ui.screens.LoginScreen
import com.abdulasif.pdtstockscanner.ui.screens.ScanScreen
import com.abdulasif.pdtstockscanner.ui.screens.ScannerOverlayScreen
import com.abdulasif.pdtstockscanner.ui.screens.SettingsScreen
import com.abdulasif.pdtstockscanner.ui.theme.FhlBrandRed
import com.abdulasif.pdtstockscanner.ui.theme.FhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.LocalFhlTheme
import com.abdulasif.pdtstockscanner.ui.theme.MutedText
import com.abdulasif.pdtstockscanner.ui.theme.StockRed

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.rgb(11, 13, 20)),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.rgb(11, 13, 20))
        )
        val repo = (application as FhlApplication).repository
        setContent {
            FhlNativeRoot(repo = repo, onExit = { finish() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FhlNativeRoot(repo: FhlRepository, onExit: () -> Unit) {
    val state by repo.state.collectAsState()
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }
    var editingProduct by remember { mutableStateOf<ProductRow?>(null) }
    var lastBackPressAt by remember { mutableLongStateOf(0L) }

    val wallpaperBitmap = remember(state.wallpaperUri) {
        if (state.wallpaperUri.isBlank()) null
        else runCatching {
            context.contentResolver.openInputStream(Uri.parse(state.wallpaperUri))?.use {
                BitmapFactory.decodeStream(it)
            }
        }.getOrNull()
    }

    LaunchedEffect(state.toastSeq) {
        val msg = state.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHost.showSnackbar(msg)
            repo.clearToast()
        }
    }

    // Proper Android back navigation: close overlays -> brand detail -> Scan tab -> double-back exit
    BackHandler {
        when {
            state.scannerOpen -> repo.setScannerOpen(false)
            editingProduct != null -> editingProduct = null
            state.loadedReportName != null -> repo.closeReportPreview()
            state.activeTab == AppTab.BRANDS && state.selectedBrand != null -> repo.selectBrand(null)
            state.user != null && state.activeTab != AppTab.SCAN -> repo.setTab(AppTab.SCAN)
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressAt <= 2000L) {
                    onExit()
                } else {
                    lastBackPressAt = now
                    Toast.makeText(context, "Press Back again to exit", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    FhlTheme(themeOption = state.activeTheme, largeFont = state.largeFont) {
        val t = LocalFhlTheme.current

        Box(modifier = Modifier.fillMaxSize().background(t.bgColor)) {
            if (wallpaperBitmap != null) {
                Image(
                    bitmap = wallpaperBitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            }

            if (!state.initialized) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = FhlBrandRed)
                    Spacer(Modifier.height(12.dp))
                    Text("Loading FHL ELECTRONICS…", color = Color.White)
                }
            } else if (state.user == null) {
                LoginScreen(
                    state = state,
                    onLogin = { u, p, r -> repo.login(u, p, r) },
                    onCancelApproval = { repo.cancelApprovalWait() },
                    onRetrySync = { repo.refreshAll(force = true, showFeedback = true) }
                )
            } else if (state.scannerOpen) {
                ScannerOverlayScreen(
                    continuousMode = state.continuousScan,
                    onToggleContinuous = { repo.setContinuousScan(it) },
                    onBarcodeScanned = { code -> repo.lookupBarcode(code, fromCamera = true) },
                    onClose = { repo.setScannerOpen(false) }
                )
            } else {
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = {
                        SnackbarHost(snackbarHost) { data ->
                            Snackbar(
                                snackbarData = data,
                                containerColor = if (state.toastIsError) StockRed else t.panelColor,
                                contentColor = Color.White
                            )
                        }
                    },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = t.bgColor.copy(alpha = 0.92f),
                                titleContentColor = t.textColor
                            ),
                            title = {
                                Column {
                                    Text(
                                        text = when (state.activeTab) {
                                            AppTab.SCAN -> "FHL ELECTRONICS"
                                            else -> state.activeTab.label
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${state.user?.username} (${state.user?.role})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MutedText
                                    )
                                }
                            },
                            actions = {
                                SyncBadge(status = state.syncStatus) {
                                    repo.refreshAll(force = true, showFeedback = true)
                                }
                                Spacer(Modifier.width(4.dp))
                                IconButton(onClick = { repo.refreshAll(force = true, showFeedback = true) }) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                                }
                                IconButton(onClick = {
                                    repo.setLogSubTab(LogSubTab.NOTIFICATIONS)
                                    repo.setTab(AppTab.LOG)
                                }) {
                                    BadgedBox(
                                        badge = {
                                            if (state.unreadNotificationsCount > 0) {
                                                Badge(containerColor = FhlBrandRed) {
                                                    Text(state.unreadNotificationsCount.coerceAtMost(99).toString())
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Notifications, contentDescription = "Notifications")
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = t.bgColor.copy(alpha = 0.96f)) {
                            AppTab.entries.forEach { tab ->
                                val icon = when (tab) {
                                    AppTab.SCAN -> Icons.Default.QrCodeScanner
                                    AppTab.BRANDS -> Icons.Default.LocalOffer
                                    AppTab.AGING -> Icons.Default.Schedule
                                    AppTab.DATA -> Icons.Default.Description
                                    AppTab.LOG -> Icons.Default.ReceiptLong
                                    AppTab.SETTINGS -> Icons.Default.Settings
                                }
                                NavigationBarItem(
                                    selected = state.activeTab == tab,
                                    onClick = { repo.setTab(tab) },
                                    icon = { Icon(icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                                    label = { Text(tab.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        when (state.activeTab) {
                            AppTab.SCAN -> ScanScreen(
                                state = state,
                                repo = repo,
                                onRequestEditProduct = { editingProduct = it }
                            )
                            AppTab.BRANDS -> BrandsScreen(
                                state = state,
                                repo = repo,
                                onRequestEditProduct = { editingProduct = it }
                            )
                            AppTab.AGING -> AgingScreen(state = state)
                            AppTab.DATA -> DataScreen(state = state, repo = repo)
                            AppTab.LOG -> LogScreen(state = state, repo = repo)
                            AppTab.SETTINGS -> SettingsScreen(state = state, repo = repo)
                        }
                    }
                }
            }

            // Edit product modal dialog
            editingProduct?.let { target ->
                EditProductDialog(
                    row = target,
                    currentQty = state.effectiveQty(target),
                    onDismiss = { editingProduct = null },
                    onSave = { bc, extras, desc, brand, art, qty, wac, llc, party, partyName, grnNo, grnDate, saleDate ->
                        repo.editProduct(target, bc, extras, desc, brand, art, qty, wac, llc, party, partyName, grnNo, grnDate, saleDate)
                        editingProduct = null
                    }
                )
            }

            // Admin Login Approval overlay
            if (state.user?.isAdmin == true && state.pendingLoginRequests.isNotEmpty()) {
                val req = state.pendingLoginRequests.first()
                AlertDialog(
                    onDismissRequest = {},
                    containerColor = t.panelColor,
                    title = { Text("Login Approval Request", fontWeight = FontWeight.Bold) },
                    text = {
                        Text("${req.username} is requesting login from ${req.deviceName.ifBlank { req.deviceId }}.")
                    },
                    confirmButton = {
                        Button(onClick = { repo.decideLoginRequest(req, true) }) { Text("Approve") }
                    },
                    dismissButton = {
                        OutlinedButton(onClick = { repo.decideLoginRequest(req, false) }) { Text("Deny") }
                    }
                )
            }
        }
    }
}
