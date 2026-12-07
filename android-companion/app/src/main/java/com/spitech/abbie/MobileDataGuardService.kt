package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local, on-device firewall. Apps on the allow-list are excluded from this VPN;
 * all other IPv4/IPv6 traffic is routed into a sink interface and discarded.
 * No packet contents are stored or uploaded.
 */
class MobileDataGuardService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null
    private var packetThread: Thread? = null
    private val running = AtomicBoolean(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        if (intent?.action == ACTION_STOP) {
            stopFirewall()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECONFIGURE || tunnel == null) establishFirewall()
        return START_STICKY
    }

    private fun establishFirewall() {
        stopTunnelOnly()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val allow = prefs.getStringSet(KEY_ALLOWED_PACKAGES, emptySet()).orEmpty()
        val builder = Builder()
            .setSession("Abbie Mobile Data Guard")
            .setMtu(1500)
            .addAddress("10.111.0.1", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("10.111.0.2")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.addAddress("fd00:abb1::1", 128)
            builder.addRoute("::", 0)
        }
        // Abbie itself must always retain direct access to its own controls.
        MobileDataGuardPolicy.excludedFromVpn(allow, packageName).forEach { pkg ->
            try { builder.addDisallowedApplication(pkg) } catch (_: Exception) { }
        }
        val descriptor = try { builder.establish() } catch (_: Exception) { null }
        if (descriptor == null) {
            prefs.edit().putBoolean(KEY_ENABLED, false).apply()
            stopFirewall()
            return
        }
        tunnel = descriptor
        running.set(true)
        prefs.edit().putBoolean(KEY_ENABLED, true).apply()
        packetThread = Thread({
            try {
                FileInputStream(descriptor.fileDescriptor).use { input ->
                    val buffer = ByteArray(32767)
                    while (running.get()) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        // Intentionally discard packets for apps not on the allow-list.
                    }
                }
            } catch (_: Exception) {
                // Closing/replacing the VPN descriptor ends this reader normally.
            } finally {
                if (running.get()) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean(KEY_ENABLED, false).apply()
                }
            }
        }, "AbbieFirewallPacketSink").apply { isDaemon = true; start() }
    }

    private fun stopTunnelOnly() {
        running.set(false)
        try { tunnel?.close() } catch (_: Exception) { }
        tunnel = null
        packetThread = null
    }

    private fun stopFirewall() {
        stopTunnelOnly()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, false).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onRevoke() {
        stopFirewall()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopFirewall()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Mobile Data Guard", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shows when Abbie's local firewall is active." })
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Abbie Mobile Data Guard")
            .setContentText("Firewall active · only approved apps can use mobile data")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val PREFS = "abbie_mobile_data_guard"
        const val KEY_ALLOWED_PACKAGES = "allowed_packages"
        const val KEY_ENABLED = "firewall_enabled"
        const val ACTION_STOP = "com.spitech.abbie.guard.STOP"
        const val ACTION_RECONFIGURE = "com.spitech.abbie.guard.RECONFIGURE"
        private const val CHANNEL_ID = "abbie_mobile_data_guard"
        private const val NOTIFICATION_ID = 7314
    }
}
