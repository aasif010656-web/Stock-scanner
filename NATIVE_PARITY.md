# FHL ELECTRONICS — Full Native Kotlin + Jetpack Compose Parity Checklist

Branch: `full-native` (branched from `main` at `bc1295a`)  
Package / `applicationId`: `com.abdulasif.pdtstockscanner`  
Display Name: `FHL ELECTRONICS`  
Version: `6.8.7` (`versionCode` `242`)  
Backend: **Supabase** (`https://vkzylvfwbzerodqirlgb.supabase.co`, public publishable key via `BuildConfig`, RPC layer over `public.fs_docs`)  
Signing Rule: Release APKs **must** be signed with the original keystore, alias `pdt_key`, via GitHub Actions secrets only. Debug APK is strictly for internal testing.

> **Audit source:** Canonical bundle `FHL_NATIVE_APP/app/src/main/assets/public/index.html` (15,337 lines), `js/supabase-firestore-compat.js`, existing native Java layer (`ScannerActivity.java`, `PdfViewerActivity.java`, `AndroidNativeBridge.java`, `UpdateBridge.java`), and `.github/workflows/release.yml`.  
> **Note:** `FHL_NATIVE_APP/app/src/main/assets/public/` is left untouched in the repository because Firebase Hosting (`firebase-hosting.yml`) and iOS Capacitor (`ios-release.yml`) still reference it. The Android module sets `sourceSets.main.assets.srcDirs = ['src/main/nativeAssets']`, so **zero** HTML/CSS/JS/WebView/Capacitor UI files are packaged into the Android APK (verified directly via ZIP inspection of `app-debug.apk`).

---

## Architecture & Backend Contract

- [x] **Zero WebView / HTML / JS UI:** Removed `MainActivity.java`, `ScannerActivity.java`, `AndroidNativeBridge.java`, `UpdateBridge.java`, `activity_main.xml`, `activity_scanner.xml`, `scanner_overlay.xml`, `res/xml/config.xml`, and `androidx.webkit:webkit`. Every screen is native Jetpack Compose + Material 3. Kept native `PdfViewerActivity.java` (uses Android `PdfRenderer`, no WebView).
- [x] **Supabase RPC Client (`fs_docs`):** Native Kotlin OkHttp client (`SupabaseClient.kt`) calling `fs_get`, `fs_get_if_changed`, `fs_set`, `fs_update`, `fs_delete`, `fs_list`. Public URL/key read at build time into `BuildConfig` from env/Gradle props or the repo's existing `supabase-firestore-compat.js` (no duplicate key committed, no service-role key).
- [x] **Document Paths Preserved (no DB/schema/RLS changes):**
  - `stockScannerApp/access`
  - `stockScannerApp/sharedData`
  - `stockScannerApp/brandsData` + `versions/<id>/chunks/snapshot-00000` (gzip+base64) + chunk fallback
  - `stockScannerApp/stockMovementData` + `versions/<id>/chunks/movements-*`
  - `stockScannerApp/excelData`
  - `stockScannerApp/pdfData` (+ chunked payloads)
  - `stockScannerApp/reportData` (+ chunked rows)
  - `appSettings/updateInfo`
- [x] **Built-in Offline Catalog:** Extracted 4,450-row `RAW_DATA` TSV into pure data asset `src/main/nativeAssets/catalog.tsv`.
- [x] **Local Persistence / Offline Continuity:** `LocalStore.kt` caches session, users/roles, stock overrides, custom products, field overrides, prices, scan log, tombstones, audit log, stock movements, notifications, theme, settings, device ID/name, and operator name locally.
- [x] **Live Sync Polling:** Background polling via `fs_get_if_changed` with configurable interval (`Live 5s`, `15s`, `30s`, `60s`, `Manual`) + manual refresh.

---

## Screens & Features Status

### 1. Authentication, Session & Role-Based Access
- [x] Native Login screen with FHL ELECTRONICS branding, logo, username/password, visibility toggle, remember me, error/loading states
- [x] Salted SHA-256 (`h1$<salt16hex>$<sha256(salt|plain)>`) + legacy plaintext verification (`PasswordUtil.kt`)
- [x] Brute-force lockout guard (`5` failed attempts → `60s` lock)
- [x] Admin check-in override (username + Asif's password)
- [x] Promoter login lock (`promoter.locked`) & remote force logout (`promoter.logoutSeq`)
- [x] Role-based access matching `DEFAULT_USER_ROLES` and `access` (`admin` / `staff` / `promoter` scoped by `partyCodes` / `brandCodes`)
- [x] Session persistence across restarts, session heartbeat, remote session revoke detection
- [x] Admin Login Approval dialog (`loginRequests` approve/deny for Asif)
- [x] Logout with confirmation
- [~] **PARTIAL — Non-admin Login Approval request submission:** Admin approve/deny dialog is implemented, and waiting/cancel UI is wired in `LoginScreen.kt`, but automatic submission of a `loginRequests` doc during non-admin login + `ntfy` push notification is not yet enabled (needs Asif's approval config/topic contract).

### 2. Navigation, Branding & Theming
- [x] Material 3 dark theme matching FHL ELECTRONICS branding (`#C50204` red accent + dark launch background)
- [x] All 7 selectable themes (`Liquid Frosted Glass`, `Dark Luxury Gold`, `Spatial UI`, `Glassmorphism`, `Aurora UI`, `Claymorphism`, `Material 3 + Bento Grid`)
- [x] 6-tab bottom navigation (`Scan`, `Brands`, `Aging`, `Data`, `Log`, `Settings`)
- [x] Top bar with tab title, user/role subtitle, live sync status chip, refresh, and notification badge
- [x] Back navigation (close scanner/dialogs/report/brand detail → Scan tab → double-back exit)
- [x] Large display font toggle & local wallpaper picker/clear
- [~] **PARTIAL — Wallpaper accent/luminance auto-text color:** Wallpaper displays with a dark scrim overlay for readability; automatic dominant-color extraction and custom glass blur intensity slider are not yet ported.

### 3. Scan Tab (Dashboard + Camera Scanner)
- [x] Dashboard bento summary tiles (visible items, healthy >20, low 5–20, critical <5, scanned on device)
- [x] Native CameraX + ML Kit barcode/QR scanner (`ScannerOverlayScreen.kt`): runtime permission handling + Settings link, torch toggle, reticle overlay, all formats, continuous mode toggle, beep & vibrate feedback
- [x] Manual barcode / art code / description lookup with clear button & live suggestions
- [x] Duplicate scan warning & multi-match picker
- [x] Matched product card (role-respecting Price/WAC/LLC, color-coded qty badge, extra barcodes, GRN/Sale/Age)
- [x] Quantity stepper + Save Scan (merges same device, preserves history) + Undo Last Save
- [x] View Barcode (ZXing dialog + share), Copy, Share, Edit Product (staff/admin), A4/A7 queue buttons
- [x] "Not Found" state + inline Add New Product form (writes to `customProducts`/`stockOverrides` & syncs `brandsData`)

### 4. Brands Tab (Product & Stock Lookup / Edit / Price)
- [x] Global search bar across brand, product, barcode, extra barcodes, art code
- [x] Brand cards sorted by Count / A–Z / Party / Recent + party filter chips
- [x] Brand drill-down sorted by A–Z / Qty High / Qty Low
- [x] Expandable product detail cards (full fields + 30d sold velocity)
- [x] Full Edit Product dialog (all fields + stock qty + extra barcodes; writes `stockMovements` & `auditLog` & syncs)
- [x] Price update dialog (updates `prices` map + optional party price-change notification)
- [x] Delete custom product (with confirmation), Copy, Share, Barcode dialog, A4/A7/CSV+ quick actions
- [~] **MISSING — Standalone Stock Movement History modal:** Recent 30-day sold velocity is shown on each product card and movements are synced/recorded, but the full monthly movement ledger modal from the web app is not yet built.

### 5. Aging Tab
- [x] Party-grouped aging breakdown with in-stock / 90+ / 180+ summary tiles
- [x] Expand/collapse parties, recent 30d sold velocity, Share party aging summary, Export Aging CSV

### 6. Data Tab (Labels, PDFs, Reports, Custom Export)
- [x] **A4 Labels:** Queue items with editable prices, generate native Android `PdfDocument` 5-per-page A4 PDF with ZXing barcodes, open in native `PdfViewerActivity`, sync to `excelData.a4Excels`, delete
- [x] **A7 Labels:** Queue items, save batches to `excelData.a7Excels`, export CSV, delete
- [x] **PDF Imports:** List cloud PDFs, import local PDF into Supabase chunked payloads, download & open in native `PdfViewerActivity`, delete
- [x] **Reports:** List cloud reports, load chunked rows from Supabase, preview rows, export CSV
- [x] **Custom Export:** Column picker checkboxes, item queue from Brands, export CSV
- [~] **PARTIAL — Binary `.xlsx` import/template styling:** Full `.xlsx` workbook import (`xlsx.full.min.js`, 862 KB) with diff preview/merge and exact binary `.xlsx` template cell styling (`DEFAULT_A7_TEMPLATE_B64` via `jszip`) are NOT ported yet (CSV export/import workflows work natively). Requires a pure-JVM XLSX library (or backend import helper) plus Asif's confirmation on APK size trade-off.
- [~] **PARTIAL — In-app Report Row Editor & PDF/Report delete cloud payload cleanup:** Report viewing & CSV export work; editing individual report cells inline and deleting orphan chunk docs on delete are not yet ported.

### 7. Log Tab
- [x] Sub-tabs: Scan Log, Price Changes, Alerts/Notifications
- [x] Scan Log: search, device filter chips, edit qty, delete (with tombstone), clear all, export CSV
- [x] Price Changes: party filter chips, delete single (with tombstone) or clear all (staff/admin)
- [x] Notifications: role/party-scoped alerts, mark read, header badge
- [~] **PARTIAL — Party-folder grouping & Scan Log history drill-down:** Flat searchable/filterable list is implemented; expandable party folders inside Scan Log and per-entry timestamp history modal are not yet ported.

### 8. Settings Tab & Admin Controls
- [x] Account/Role tiles, Operator/Device name editors
- [x] Theme picker (all 7), Wallpaper picker/clear, Large Display Font toggle
- [x] Beep, Vibrate, Continuous Scan toggles
- [x] Refresh Stock & Prices, Sync Status & Interval selector
- [x] **Admin (`Asif`):** Overview stats, User Management (add/edit/delete, roles, party/brand codes, hashed passwords), Active Sessions + Remote Revoke, Custom Notification composer, Audit Log viewer + clear, Lock/Unlock Promoter Login, Force Logout Promoters, Hash Legacy Passwords, Contact Admin URL editor, Clear Local Overrides, Full Local Reset (password-confirmed)
- [x] Contact Admin external button
- [x] App Update checker (`appSettings/updateInfo`) + DownloadManager APK download & installer launch
- [x] About section & Logout confirmation
- [~] **PARTIAL — Android OS background push notifications for price changes / login approvals:** Notification channel (`price_updates`) is created, and in-app badges/alerts work; background polling service / FCM push when the app is killed is not implemented.
- [~] **PARTIAL — Full JSON Backup/Restore file export:** Local overrides/cloud sync work; manual JSON backup/restore file export/import button is not yet wired.
- [~] **PARTIAL — Full Cloud Hard Reset:** Currently clears local cache & re-syncs from Supabase (intentionally safer than wiping live Supabase data).

---

## Keystore & CI Workflow Status

- GitHub Actions secrets present (names only, verified via `gh secret list` — **no values accessed or printed**):
  - `ANDROID_KEYSTORE_BASE64` — **present**
  - `ANDROID_KEYSTORE_PASSWORD` — **present**
  - `ANDROID_KEY_ALIAS` — **present** (workflow now asserts value equals `pdt_key`)
  - `ANDROID_KEY_PASSWORD` — **present**
  - `FIREBASE_SERVICE_ACCOUNT_JSON` — **present**
  - `SUPABASE_SERVICE_ROLE_KEY` — **present**
- `.github/workflows/release.yml` updated on `full-native`:
  - Removed legacy JS library vendor step & HTML/`sw.js` version injection
  - Enforces strict `ANDROID_KEY_ALIAS == pdt_key` guard before decoding/building
  - Verifies output APK with `apksigner verify` and rejects debug-signed output
  - **NOT triggered** (only triggers on push to `main` or manual `workflow_dispatch` after Asif's approval)
- `.github/workflows/admin-private-apk.yml` was left untouched on `full-native` (still uses legacy `prepare-admin-private-apk.mjs` for web assets — needs update separately if an Admin-edition native APK is wanted later).
