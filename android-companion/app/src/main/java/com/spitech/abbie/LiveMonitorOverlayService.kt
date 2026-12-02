package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager

/** User-controlled floating dashboard for battery, mobile data and cellular signal. */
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
    private val prefs by lazy { getSharedPreferences("floating_aura", MODE_PRIVATE) }

    private val refresh = object : Runnable {
        override fun run() {
            updatePanel()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Abbie floating aura", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_RESET_LAYOUT) {
            prefs.edit().putInt("x", 16).putInt("y", 140).putInt("size_mode", 1).apply()
        }
        if (action == ACTION_STOP) {
            prefs.edit().putBoolean(KEY_ACTIVE, false).putBoolean(KEY_HIDDEN, false).apply()
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_SET_SIZE) {
            val requested = intent.getIntExtra(EXTRA_SIZE_MODE, prefs.getInt("size_mode", 1)).coerceIn(0, 2)
            prefs.edit().putInt("size_mode", requested).apply()
            if (!prefs.getBoolean(KEY_ACTIVE, false)) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }

        if (action == ACTION_REFRESH && !prefs.getBoolean(KEY_ACTIVE, false)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (action == ACTION_HIDE && !prefs.getBoolean(KEY_ACTIVE, false)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            prefs.edit().putBoolean(KEY_ACTIVE, false).apply()
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_SHOW) {
            prefs.edit().putBoolean(KEY_ACTIVE, true).putBoolean(KEY_HIDDEN, false).apply()
        } else if (action == null && !prefs.getBoolean(KEY_ACTIVE, false)) {
            stopSelf(startId)
            return START_NOT_STICKY
        } else if (action != ACTION_REFRESH && action != ACTION_SET_SIZE && action != ACTION_HIDE) {
            prefs.edit().putBoolean(KEY_ACTIVE, true).apply()
        }

        startForeground(NOTIFICATION_ID, buildNotification())
        when (action) {
            ACTION_HIDE -> {
                prefs.edit().putBoolean(KEY_HIDDEN, true).apply()
                removePanel()
            }
            ACTION_REFRESH -> {
                panel?.invalidate()
                updatePanel()
            }
            else -> {
                if (!prefs.getBoolean(KEY_HIDDEN, false) && panel == null) showPanel()
                val mode = prefs.getInt("size_mode", 1).coerceIn(0, 2)
                panel?.setSizeMode(mode)
                layoutParams?.let { params ->
                    if (action == ACTION_RESET_LAYOUT) {
                        params.x = prefs.getInt("x", 16)
                        params.y = prefs.getInt("y", 140)
                    }
                    panel?.let { view -> try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {} }
                }
                updatePanel()
            }
        }
        refreshNotification()
        handler.removeCallbacks(refresh)
        if (!prefs.getBoolean(KEY_HIDDEN, false)) handler.post(refresh)
        return START_STICKY
    }

    private fun showPanel() {
        if (panel != null || !Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = FloatingAuraClockView(this).apply {
            setSizeMode(prefs.getInt("size_mode", 1).coerceIn(0, 2))
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 16)
            y = prefs.getInt("y", 140)
        }
        view.setOnClickListener {
            val launch = Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(launch)
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (kotlin.math.abs(dx) > TOUCH_SLOP_PX || kotlin.math.abs(dy) > TOUCH_SLOP_PX) dragged = true
                    if (dragged) {
                        params.x = (startX + dx).coerceIn(0, maxX(view))
                        params.y = (startY + dy).coerceIn(0, maxY(view))
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) {
                        snapToNearestEdge(params, view)
                        prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    } else {
                        view.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragged) {
                        snapToNearestEdge(params, view)
                        prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    }
                    true
                }
                else -> true
            }
        }
        try {
            windowManager?.addView(view, params)
            panel = view
            layoutParams = params
            view.post {
                if (panel === view) {
                    params.x = params.x.coerceIn(0, maxX(view))
                    params.y = params.y.coerceIn(0, maxY(view))
                    snapToNearestEdge(params, view)
                    prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                    try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) { }
                }
            }
        } catch (_: Exception) {
            panel = null
            layoutParams = null
            stopSelf()
        }
    }

    private fun maxX(view: FloatingAuraClockView): Int =
        (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)

    private fun maxY(view: FloatingAuraClockView): Int =
        (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)

    private fun snapToNearestEdge(params: WindowManager.LayoutParams, view: FloatingAuraClockView) {
        val screenWidth = resources.displayMetrics.widthPixels
        params.x = if (params.x + view.width / 2 < screenWidth / 2) EDGE_MARGIN_PX
            else (screenWidth - view.width - EDGE_MARGIN_PX).coerceAtLeast(0)
        params.y = params.y.coerceIn(0, maxY(view))
    }

    private fun removePanel() {
        try { panel?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        panel = null
        layoutParams = null
        handler.removeCallbacks(refresh)
    }

    private fun updatePanel() {
        val battery = PhoneControlManager.batterySnapshot(this)
        val mobileRx = android.net.TrafficStats.getMobileRxBytes()
        val mobileTx = android.net.TrafficStats.getMobileTxBytes()
        val mobileTotal = if (mobileRx >= 0 && mobileTx >= 0) mobileRx + mobileTx else -1L
        val signalLevel = try {
            val telephony = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) telephony.signalStrength?.level ?: -1 else -1
        } catch (_: SecurityException) { -1 } catch (_: Exception) { -1 }
        panel?.update(battery.percent, mobileTotal, signalLevel)
    }

    private fun buildNotification(): Notification {
        val openSettings = PendingIntent.getActivity(this, 32,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val toggleAction = if (prefs.getBoolean(KEY_HIDDEN, false)) ACTION_SHOW else ACTION_HIDE
        val toggleLabel = if (toggleAction == ACTION_SHOW) "Show dashboard" else "Hide dashboard"
        val toggle = PendingIntent.getService(this, 33,
            Intent(this, LiveMonitorOverlayService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 31,
            Intent(this, LiveMonitorOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_abbie_notification)
            .setContentTitle(if (prefs.getBoolean(KEY_HIDDEN, false)) "Abbie aura is hidden" else "Abbie aura dashboard is active")
            .setContentText("Battery · mobile data since boot · cellular signal")
            .setContentIntent(openSettings)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_view), toggleLabel, toggle).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop", stop).build())
            .build()
    }

    private fun refreshNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panel?.let { view ->
            layoutParams?.let { params ->
                params.x = params.x.coerceIn(0, maxX(view))
                params.y = params.y.coerceIn(0, maxY(view))
                snapToNearestEdge(params, view)
                try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removePanel()
        windowManager = null
        stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.spitech.abbie.action.STOP_LIVE_MONITOR"
        const val ACTION_SET_SIZE = "com.spitech.abbie.action.SET_LIVE_MONITOR_SIZE"
        const val ACTION_HIDE = "com.spitech.abbie.action.HIDE_LIVE_MONITOR"
        const val ACTION_SHOW = "com.spitech.abbie.action.SHOW_LIVE_MONITOR"
        const val ACTION_REFRESH = "com.spitech.abbie.action.REFRESH_LIVE_MONITOR"
        const val ACTION_RESET_LAYOUT = "com.spitech.abbie.action.RESET_LIVE_MONITOR_LAYOUT"
        const val EXTRA_SIZE_MODE = "size_mode"
        const val KEY_ACTIVE = "active"
        const val KEY_HIDDEN = "hidden"
        private const val CHANNEL = "abbie_live_monitor"
        private const val NOTIFICATION_ID = 2411
        private const val REFRESH_INTERVAL_MS = 1000L
        private const val TOUCH_SLOP_PX = 8
        private const val EDGE_MARGIN_PX = 8
    }
}
