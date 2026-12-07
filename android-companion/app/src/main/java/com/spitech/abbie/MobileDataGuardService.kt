package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local, on-device firewall. Apps on the allow-list are excluded from this VPN;
 * all other IPv4/IPv6 traffic is routed into a local sink and discarded.
 * No packet contents are stored or uploaded.
 */
class MobileDataGuardService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null
    private var packetThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        when (intent?.action) {
            ACTION_STOP -> {
                stopFirewall()
                stopSelfResult(startId)
            }
            ACTION_ENABLE -> establishFirewall()
            ACTION_RECONFIGURE -> {
                val liveTunnel = running.get() && tunnel != null
                if (MobileDataGuardPolicy.shouldEstablishForCommand(
                        explicitEnable = false,
                        reconfigure = true,
                        tunnelAlreadyRunning = liveTunnel
                    )
                ) establishFirewall()
                else {
                    stopFirewall()
                    stopSelfResult(startId)
                }
            }
            else -> {
                // START_NOT_STICKY is intentional. A null/unknown restart is fail-open.
                stopFirewall()
                stopSelfResult(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun establishFirewall() {
        stopTunnelOnly()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        prefs.edit().remove(KEY_ERROR).apply()

        val allowed = prefs.getStringSet(KEY_ALLOWED_PACKAGES, emptySet()).orEmpty().toSet()
        val builder = Builder()
            .setSession("Abbie Mobile Data Guard")
            .setMtu(1500)
            .addAddress("10.111.0.1", 32)
            .addRoute("0.0.0.0", 0)
            .addAddress("fd00:abb1::1", 128)
            .addRoute("::", 0)

        // Apps on the allow-list and Abbie itself use Android's ordinary network.
        // With no VPN DNS override Android retains the default network DNS servers.
        val stalePackages = mutableSetOf<String>()
        try {
            MobileDataGuardPolicy.excludedFromVpn(allowed, packageName).forEach { pkg ->
                try {
                    builder.addDisallowedApplication(pkg)
                } catch (_: PackageManager.NameNotFoundException) {
                    if (pkg in allowed) stalePackages.add(pkg)
                    else throw IllegalStateException("Abbie could not be excluded from its own VPN.")
                }
            }
        } catch (error: Exception) {
            failAndStop("Could not apply the app allow-list: ${error.message ?: error.javaClass.simpleName}")
            return
        }
        if (stalePackages.isNotEmpty()) {
            prefs.edit().putStringSet(KEY_ALLOWED_PACKAGES, allowed - stalePackages).apply()
        }

        val descriptor = try {
            builder.establish()
        } catch (error: Exception) {
            failAndStop("Android could not establish the VPN: ${error.message ?: error.javaClass.simpleName}")
            return
        }
        if (descriptor == null) {
            failAndStop("Android did not grant the VPN interface. Firewall remains OFF.")
            return
        }

        try {
            // The packet reader is intentionally blocking; closing the descriptor
            // from stopTunnelOnly() releases it during shutdown/reconfiguration.
            Os.setBlocking(descriptor.fileDescriptor, true)
        } catch (error: Exception) {
            try { descriptor.close() } catch (_: Exception) { }
            failAndStop("Could not prepare the VPN packet interface: ${error.message ?: error.javaClass.simpleName}")
            return
        }

        tunnel = descriptor
        running.set(true)
        prefs.edit().putBoolean(KEY_ENABLED, true).apply()
        val readerGeneration = generation.get()
        packetThread = Thread({
            var failure: String? = null
            try {
                FileInputStream(descriptor.fileDescriptor).use { input ->
                    val buffer = ByteArray(32767)
                    while (running.get() && generation.get() == readerGeneration) {
                        val count = input.read(buffer)
                        if (count < 0) throw IOException("VPN packet interface reached end-of-file")
                        // Intentionally discard packets from apps not on the allow-list.
                    }
                }
            } catch (error: Exception) {
                if (running.get() && generation.get() == readerGeneration) {
                    failure = "VPN packet processing stopped: ${error.message ?: error.javaClass.simpleName}"
                }
            } finally {
                // A reader failure must tear down the interface, not merely change a
                // preference while leaving the system-wide VPN route installed.
                if (running.get() && generation.get() == readerGeneration) {
                    val reason = failure ?: "VPN packet reader stopped unexpectedly."
                    mainHandler.post {
                        if (running.get() && generation.get() == readerGeneration) {
                            failAndStop(reason)
                        }
                    }
                }
            }
        }, "AbbieFirewallPacketSink").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopTunnelOnly() {
        generation.incrementAndGet()
        running.set(false)
        val oldThread = packetThread
        val oldTunnel = tunnel
        packetThread = null
        tunnel = null
        try { oldTunnel?.close() } catch (_: Exception) { }
        oldThread?.interrupt()
    }

    private fun failAndStop(reason: String) {
        stopFirewall()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_ERROR, reason)
            .putBoolean(KEY_ENABLED, false)
            .apply()
        stopSelf()
    }

    private fun stopFirewall() {
        stopTunnelOnly()
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, false)
            .apply()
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
        const val KEY_ERROR = "firewall_error"
        const val ACTION_STOP = "com.spitech.abbie.guard.STOP"
        const val ACTION_ENABLE = "com.spitech.abbie.guard.ENABLE"
        const val ACTION_RECONFIGURE = "com.spitech.abbie.guard.RECONFIGURE"
        private const val CHANNEL_ID = "abbie_mobile_data_guard"
        private const val NOTIFICATION_ID = 7314
    }
}
