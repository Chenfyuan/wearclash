package io.github.wearclash

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import io.github.wearclash.core.Core
import java.io.File

class WearClashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Core.setCrashFile(CrashLog.goFile(this).absolutePath)
        Core.setHome(File(filesDir, "mihomo").absolutePath)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_VPN, "代理状态", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    companion object {
        const val CHANNEL_VPN = "vpn"
    }
}
