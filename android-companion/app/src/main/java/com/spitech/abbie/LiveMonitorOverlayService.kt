package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.net.TrafficStats
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** Small opt-in floating panel with live battery and network throughput. */
class LiveMonitorOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var panel: TextView? = null
    private var lastRx = TrafficStats.getTotalRxBytes()
    private var lastTx = TrafficStats.getTotalTxBytes()
    private var lastAt = System.currentTimeMillis()
    private val refresh = object : Runnable {
        override fun run() {
            updatePanel()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Abbie floating monitor", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        if (panel == null) showPanel()
        handler.removeCallbacks(refresh)
        lastRx = TrafficStats.getTotalRxBytes()
        lastTx = TrafficStats.getTotalTxBytes()
        lastAt = System.currentTimeMillis()
        handler.post(refresh)
        return START_STICKY
    }

    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(0xEE171329.toInt())
                cornerRadius = 22f
                setStroke(2, 0xFF8B5CF6.toInt())
            }
            text = "ABBIE  ·  LIVE"
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) startActivity(launch)
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 12
            y = 110
        }
        try {
            windowManager?.addView(view, params)
            panel = view
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun updatePanel() {
        val battery = PhoneControlManager.batterySnapshot(this)
        val now = System.currentTimeMillis()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val elapsed = ((now - lastAt).coerceAtLeast(1L)) / 1000.0
        val down = if (rx >= 0 && lastRx >= 0) ((rx - lastRx).coerceAtLeast(0L) / elapsed).toLong() else -1L
        val up = if (tx >= 0 && lastTx >= 0) ((tx - lastTx).coerceAtLeast(0L) / elapsed).toLong() else -1L
        lastRx = rx
        lastTx = tx
        lastAt = now
        panel?.text = "ABBIE  ·  LIVE\n" +
            "🔋  " + (if (battery.percent >= 0) battery.percent.toString() + "%" else "—") +
            (if (battery.charging) "  ⚡" else "") + "\n" +
            "↓  " + (if (down >= 0) PhoneControlManager.formatSpeed(down) else "—") +
            "    ↑  " + (if (up >= 0) PhoneControlManager.formatSpeed(up) else "—")
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(this, 31,
            Intent(this, LiveMonitorOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Abbie live monitor is active")
            .setContentText("Battery and network speed update every second")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop monitor", stop)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { panel?.let { view -> windowManager?.removeView(view) } } catch (_: Exception) {}
        panel = null
        windowManager = null
        stopForeground(true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_LIVE_MONITOR"
        private const val CHANNEL = "abbie_live_monitor"
        private const val NOTIFICATION_ID = 2411
    }
}
