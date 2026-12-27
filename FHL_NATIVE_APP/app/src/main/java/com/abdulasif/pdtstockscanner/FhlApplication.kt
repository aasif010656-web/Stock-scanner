package com.abdulasif.pdtstockscanner

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.abdulasif.pdtstockscanner.data.FhlRepository

class FhlApplication : Application() {
    lateinit var repository: FhlRepository
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        repository = FhlRepository(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                "price_updates",
                "Price & Admin Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "FHL ELECTRONICS price updates and admin notifications"
            }
            nm.createNotificationChannel(channel)
        }
    }
}
