package com.abdulasif.pdtstockscanner.data

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

object UpdateHelper {
    @Volatile
    private var lastDownloadedApk: File? = null

    fun compareVersions(a: String, b: String): Int {
        val pa = a.removePrefix("v").split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun startDownload(
        context: Context,
        updateUrl: String,
        onStatus: (String) -> Unit
    ) {
        if (!updateUrl.lowercase().startsWith("https://")) {
            onStatus("Refused non-HTTPS update URL.")
            return
        }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: run {
            onStatus("Download service unavailable.")
            return
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.externalCacheDir ?: context.cacheDir
        val dest = File(dir, "FHL_ELECTRONICS_update.apk")
        runCatching { dest.delete() }

        val req = DownloadManager.Request(Uri.parse(updateUrl))
            .setTitle("FHL ELECTRONICS Update")
            .setDescription("Downloading release APK…")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationUri(Uri.fromFile(dest))
            .setAllowedOverMetered(true)

        val expectedId = dm.enqueue(req)
        onStatus("Downloading update APK…")

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != expectedId) return
                runCatching { context.unregisterReceiver(this) }
                val q = DownloadManager.Query().setFilterById(id)
                dm.query(q)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1
                        if (status == DownloadManager.STATUS_SUCCESSFUL && dest.exists() && dest.length() > 0) {
                            lastDownloadedApk = dest
                            onStatus("Download complete. Opening installer…")
                            launchInstaller(context, dest, onStatus)
                        } else {
                            onStatus("Download failed. Please retry.")
                        }
                    }
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    fun installLastDownloaded(context: Context, onStatus: (String) -> Unit) {
        val file = lastDownloadedApk ?: File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir,
            "FHL_ELECTRONICS_update.apk"
        )
        if (file.exists() && file.length() > 0) {
            launchInstaller(context, file, onStatus)
        } else {
            onStatus("Download the update first.")
        }
    }

    private fun launchInstaller(context: Context, file: File, onStatus: (String) -> Unit) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                onStatus("Allow 'Install unknown apps' then tap Install again.")
                return
            }
            val uri = FileProvider.getUriForFile(context, ExportUtil.FILE_PROVIDER_AUTHORITY, file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                clipData = ClipData.newRawUri("FHL_ELECTRONICS_APK", uri)
            }
            context.startActivity(intent)
        }.onFailure {
            onStatus("Could not launch installer. Open the APK from Downloads.")
        }
    }
}
