package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/** Draggable three-hand aura dashboard: battery, mobile data and signal. */
class LiveMonitorOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var panel: FloatingAuraClockView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragged = false
    private var downAt = 0L
    private var lastMobileBytes = -1L
    private val prefs by lazy { getSharedPreferences("floating_aura", MODE_PRIVATE) }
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
                NotificationChannel(CHANNEL, "Abbie floating aura", NotificationManager.IMPORTANCE_LOW)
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
        if (intent?.action == ACTION_SET_SIZE) {
            val requested = intent.getIntExtra(EXTRA_SIZE_MODE, prefs.getInt("size_mode", 0)).coerceIn(0, 2)
            prefs.edit().putInt("size_mode", requested).apply()
            panel?.setSizeMode(requested)
            panel?.let { view ->
                try { layoutParams?.let { windowManager?.updateViewLayout(view, it) } } catch (_: Exception) { }
            }
        }
        if (panel == null) showPanel()
        handler.removeCallbacks(refresh)
        handler.post(refresh)
        return START_STICKY
    }

    private fun showPanel() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = FloatingAuraClockView(this)
        val savedSize = prefs.getInt("size_mode", 0).coerceIn(0, 2)
        view.setSizeMode(savedSize)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 24)
            y = prefs.getInt("y", 140)
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    downAt = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (kotlin.math.abs(dx) > 5 || kotlin.math.abs(dy) > 5) dragged = true
                    if (dragged) {
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val held = System.currentTimeMillis() - downAt
                    if (!dragged && held >= 550L) {
                        val next = (view.sizeMode() + 1) % 3
                        view.setSizeMode(next)
                        params.width = WindowManager.LayoutParams.WRAP_CONTENT
                        params.height = WindowManager.LayoutParams.WRAP_CONTENT
                        prefs.edit().putInt("size_mode", next).apply()
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    } else if (!dragged) {
                        val launch = packageManager.getLaunchIntentForPackage(packageName)
                        launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (launch != null) startActivity(launch)
                    }
                    if (dragged) {
                        val screenWidth = resources.displayMetrics.widthPixels
                        val panelWidth = view.width
                        params.x = if (params.x + panelWidth / 2 < screenWidth / 2) 8 else (screenWidth - panelWidth - 8).coerceAtLeast(0)
                    }
                    prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                    try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    true
                }
                else -> true
            }
        }
        try {
            windowManager?.addView(view, params)
            panel = view
            layoutParams = params
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun updatePanel() {
        val battery = PhoneControlManager.batterySnapshot(this)
        val mobileRx = android.net.TrafficStats.getMobileRxBytes()
        val mobileTx = android.net.TrafficStats.getMobileTxBytes()
        val mobileTotal = if (mobileRx >= 0 && mobileTx >= 0) mobileRx + mobileTx else -1L
        lastMobileBytes = mobileTotal
        val signalLevel = try {
            val telephony = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) telephony.signalStrength?.level ?: -1 else -1
        } catch (_: SecurityException) { -1 } catch (_: Exception) { -1 }
        panel?.update(battery.percent, lastMobileBytes, signalLevel)
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(this, 31,
            Intent(this, LiveMonitorOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 32,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Abbie aura dashboard is active")
            .setContentText("Battery · mobile data · cellular signal")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "X  Close dashboard", stop)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { panel?.let { view -> windowManager?.removeView(view) } } catch (_: Exception) {}
        panel = null
        layoutParams = null
        windowManager = null
        stopForeground(true)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_LIVE_MONITOR"
        const val ACTION_SET_SIZE = "com.spitech.abbie.action.SET_LIVE_MONITOR_SIZE"
        const val EXTRA_SIZE_MODE = "size_mode"
        private const val CHANNEL = "abbie_live_monitor"
        private const val NOTIFICATION_ID = 2411
    }
}
