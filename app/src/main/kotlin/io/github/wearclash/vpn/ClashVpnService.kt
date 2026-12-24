package io.github.wearclash.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import io.github.wearclash.R
import io.github.wearclash.WearClashApp
import io.github.wearclash.core.Core
import io.github.wearclash.profile.ProfileStore
import io.github.wearclash.tile.ClashTileService
import io.github.wearclash.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 用 VpnService 建一个 tun 接口，把 fd 交给 mihomo。
 *
 * 本应用自己被排除在 VPN 之外（addDisallowedApplication），所以 mihomo 连代理服务器、
 * 下载订阅的流量直接走手表的真实网络，不会绕回 tun 形成回环。
 */
class ClashVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopCore()
            else -> startCore()
        }
        return START_NOT_STICKY
    }

    private fun startCore() {
        if (CoreState.isOn) return
        CoreState.set(Phase.Starting)
        val fg = runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFY_ID, notification("正在连接…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFY_ID, notification("正在连接…"))
            }
        }
        if (fg.isFailure) {
            CoreState.set(Phase.Stopped, "前台服务启动失败：${fg.exceptionOrNull()}")
            stopSelf()
            return
        }
        ClashTileService.refresh(this)
        scope.launch {
            val err = runCatching { doStart() }.getOrElse { it.message ?: it.toString() }
            if (err.isEmpty()) {
                CoreState.set(Phase.Running)
                updateNotification("代理已开启")
            } else {
                CoreState.set(Phase.Stopped, err)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ClashTileService.refresh(this@ClashVpnService)
        }
    }

    /** 返回空串表示成功。 */
    private fun doStart(): String {
        val config = ProfileStore.readConfig(this) ?: return "还没有导入配置"
        val builder = Builder()
            .setSession("WearClash")
            .setMtu(Core.TunMTU.toInt())
            .addAddress(Core.TunAddress, Core.TunPrefix.toInt())
            .addRoute("0.0.0.0", 0)
            .addDnsServer(Core.TunDNS)
            .addDisallowedApplication(packageName)
            .setMetered(false)
            .setConfigureIntent(openAppIntent())
        val pfd = builder.establish() ?: return "没有 VPN 权限，请先在应用里打开一次"
        // fd 的所有权交给 mihomo，停止时由它关闭。
        val fd = pfd.detachFd()
        val err = Core.start(config, fd.toLong())
        if (err.isNotEmpty()) {
            runCatching { ParcelFileDescriptor.adoptFd(fd).close() }
        }
        return err
    }

    private fun stopCore() {
        if (CoreState.phase.value == Phase.Stopped && !Core.isRunning()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        CoreState.set(Phase.Stopping)
        ClashTileService.refresh(this)
        scope.launch {
            runCatching { Core.stop() }
            CoreState.set(Phase.Stopped)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            ClashTileService.refresh(this@ClashVpnService)
        }
    }

    override fun onRevoke() {
        // 用户在系统设置里断开，或者别的 VPN 抢走了
        stopCore()
    }

    override fun onDestroy() {
        if (Core.isRunning()) runCatching { Core.stop() }
        if (CoreState.phase.value != Phase.Stopped) CoreState.set(Phase.Stopped)
        scope.cancel()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ClashVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, WearClashApp.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle("WearClash")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(android.app.NotificationManager::class.java).notify(NOTIFY_ID, notification(text))
    }

    companion object {
        private const val NOTIFY_ID = 1
        const val ACTION_START = "io.github.wearclash.START"
        const val ACTION_STOP = "io.github.wearclash.STOP"

        /** 调用前要先确认 VpnService.prepare() 返回 null。 */
        fun start(ctx: Context) {
            runCatching {
                ctx.startForegroundService(Intent(ctx, ClashVpnService::class.java).setAction(ACTION_START))
            }.onFailure { CoreState.reportError("代理服务启动失败：$it") }
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ClashVpnService::class.java).setAction(ACTION_STOP))
        }
    }
}
