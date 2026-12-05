package com.spitech.abbie

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import androidx.core.content.IntentCompat
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap

/**
 * Independent, persistent phone-awareness service. It deliberately does not depend on
 * NotificationListenerService being connected or notification access being granted.
 */
class AbbieLivePhoneService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var batteryRegistered = false
    private var deviceRegistered = false
    private var torchRegistered = false
    private var networkManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var cameraId: String? = null
    private var lastTorch: Boolean? = null
    private var lastBatteryPercent = -1
    private var lastPlugged: Boolean? = null
    private var lastBatteryHealth = -1
    private var fullChargeStartedAt = 0L
    private var wasOnline: Boolean? = null
    private var wasWifi: Boolean? = null
    private val lastEventAt = ConcurrentHashMap<String, Long>()

    private val fullChargeReminder = object : Runnable {
        override fun run() {
            val prefs = preferences()
            val started = prefs.getLong(KEY_FULL_STARTED, 0L)
            if (started <= 0L || lastPlugged != true || lastBatteryPercent < 100 ||
                prefs.getBoolean("battery_full_reminder_done_for_session", false)) {
                prefs.edit().remove(KEY_FULL_STARTED).apply()
                return
            }
            val remaining = 120_000L - (System.currentTimeMillis() - started)
            if (remaining > 0L) {
                handler.postDelayed(this, remaining)
                return
            }
            prefs.edit().putBoolean("battery_full_reminder_done_for_session", true)
                .remove(KEY_FULL_STARTED).apply()
            announce("battery_full", listOf(
                "I've been fully charged for two minutes. Please unplug the charger when you can.",
                "My battery is still full and connected to power. Please disconnect the cable now.",
                "A quick reminder: I'm fully charged. You can unplug me whenever you're ready."
            ))
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level < 0 || scale <= 0) return
            val percent = (level * 100 / scale).coerceIn(0, 100)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
            val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0
            val prefs = preferences()
            val first = lastBatteryPercent < 0
            val previousPlugged = lastPlugged
            val savedPlugged = if (prefs.contains(KEY_LAST_PLUGGED)) prefs.getBoolean(KEY_LAST_PLUGGED, plugged) else null
            val modeChangedWhileStopped = first && savedPlugged != null && savedPlugged != plugged
            val tickCount = AbbieBatteryTickPolicy.count(lastBatteryPercent, percent)
            if (prefs.getInt(KEY_MILESTONE_ORDER_VERSION, 1) < 2) {
                val migrated = AbbieBatteryMilestoneMigration.migrate(
                    prefs.getInt(KEY_DRAIN_INDEX, -1),
                    prefs.getInt(KEY_CHARGE_INDEX, -1)
                )
                val edit = prefs.edit().putInt(KEY_MILESTONE_ORDER_VERSION, 2)
                    .putBoolean(KEY_SKIP_DRAIN_60_ONCE, migrated.skipDrain60Once)
                    .putBoolean(KEY_SKIP_CHARGE_65_ONCE, migrated.skipCharge65Once)
                if (migrated.drainIndex >= 0) edit.putInt(KEY_DRAIN_INDEX, migrated.drainIndex)
                if (migrated.chargeIndex >= 0) edit.putInt(KEY_CHARGE_INDEX, migrated.chargeIndex)
                edit.apply()
            }
            if (!first && tickCount > 0 && prefs.getBoolean("spoken_notifications_enabled", true) &&
                prefs.getBoolean("battery_percent_tick_enabled", true) &&
                prefs.getInt("battery_tick_volume", 24) > 0) {
                AbbieSpeechCoordinator.enqueueBatteryTicks(this@AbbieLivePhoneService, plugged, tickCount)
            }

            if (first) {
                val savedDrainIndex = prefs.getInt(KEY_DRAIN_INDEX, -1)
                val savedChargeIndex = prefs.getInt(KEY_CHARGE_INDEX, -1)
                val drainIndex = if (modeChangedWhileStopped && !plugged) {
                    AbbieBatteryMilestones.initialDrainIndex(percent)
                } else if (savedDrainIndex >= 0) {
                    savedDrainIndex
                } else if (!plugged && percent == 100) {
                    if (prefs.getBoolean("battery_low_alerts_enabled", true)) announce("battery_drain:100", listOf(
                        "I'm at one hundred percent and now running on my own battery. Let's see how far we go.",
                        "Full battery, charger unplugged. I'm ready to take on the day with you.",
                        "I'm starting at one hundred percent. Plenty of energy for now!",
                        "One hundred percent and running free from the cable. Let's go!"
                    ))
                    1
                } else AbbieBatteryMilestones.initialDrainIndex(percent)
                val chargeIndex = if (modeChangedWhileStopped && plugged) {
                    AbbieBatteryMilestones.initialChargeIndex(percent)
                } else if (savedChargeIndex >= 0) savedChargeIndex
                    else AbbieBatteryMilestones.initialChargeIndex(percent)
                prefs.edit()
                    .putInt(KEY_DRAIN_INDEX, drainIndex)
                    .putInt(KEY_CHARGE_INDEX, chargeIndex)
                    .putBoolean(KEY_LAST_PLUGGED, plugged)
                    .apply()
                if (modeChangedWhileStopped) {
                    prefs.edit().putBoolean(KEY_SKIP_DRAIN_60_ONCE, false)
                        .putBoolean(KEY_SKIP_CHARGE_65_ONCE, false).apply()
                }
            } else if (previousPlugged != plugged) {
                if (plugged) {
                    if (prefs.getBoolean("battery_charging_alerts_enabled", true)) announce("charger_plugged", listOf(
                        "Oh, power! My charger is connected. I can feel my energy coming back.",
                        "You've plugged me in. That's exactly the energy boost I needed.",
                        "Charging started! Stay with me while I power back up.",
                        "A fresh connection and a little more energy. Thank you!"
                    ), playCue = tickCount == 0)
                    prefs.edit()
                        .putInt(KEY_CHARGE_INDEX, AbbieBatteryMilestones.initialChargeIndex(percent))
                        .putBoolean(KEY_SKIP_DRAIN_60_ONCE, false)
                        .putBoolean(KEY_SKIP_CHARGE_65_ONCE, false)
                        .putBoolean("battery_full_reminder_done_for_session", false)
                        .remove(KEY_FULL_STARTED).apply()
                    handler.removeCallbacks(fullChargeReminder)
                } else {
                    if (prefs.getBoolean("battery_charging_alerts_enabled", true)) announce("charger_unplugged", listOf(
                        "Charger disconnected. I'm switching back to my own battery now.",
                        "We're unplugged. I'll keep an eye on my energy from here.",
                        "Power cable is out. Let's make this charge last.",
                        "I'm back on battery power. I'll let you know if my energy gets low."
                    ), playCue = tickCount == 0)
                    val drainIndex = if (percent == 100) {
                        if (prefs.getBoolean("battery_low_alerts_enabled", true)) announce("battery_drain:100", listOf(
                            "I'm at one hundred percent and now running on my own battery. Let's see how far we go.",
                            "Full battery, charger unplugged. I'm ready to take on the day with you.",
                            "I'm starting at one hundred percent. Plenty of energy for now!",
                            "One hundred percent and running free from the cable. Let's go!"
                        ), playCue = false)
                        1
                    } else AbbieBatteryMilestones.initialDrainIndex(percent)
                    prefs.edit()
                        .putInt(KEY_DRAIN_INDEX, drainIndex)
                        .putBoolean(KEY_SKIP_DRAIN_60_ONCE, false)
                        .putBoolean(KEY_SKIP_CHARGE_65_ONCE, false)
                        .putBoolean("battery_full_reminder_done_for_session", false)
                        .remove(KEY_FULL_STARTED).apply()
                    handler.removeCallbacks(fullChargeReminder)
                }
            }

            if (!plugged) {
                val index = prefs.getInt(KEY_DRAIN_INDEX, AbbieBatteryMilestones.initialDrainIndex(lastBatteryPercent))
                val progress = AbbieBatteryMilestones.drainProgress(percent, index)
                val drainMilestones = if (prefs.getBoolean(KEY_SKIP_DRAIN_60_ONCE, false) &&
                    progress.reached.contains(60)) {
                    prefs.edit().putBoolean(KEY_SKIP_DRAIN_60_ONCE, false).apply()
                    progress.reached.filterNot { it == 60 }
                } else progress.reached
                if (prefs.getBoolean("battery_low_alerts_enabled", true)) {
                    drainMilestones.forEach { milestone ->
                        if (milestone <= 5) announce("battery_critical:$milestone", listOf(
                            "I'm down to $milestone percent. I'm getting worried; please connect my charger soon.",
                            "Only $milestone percent left. I really need some power now.",
                            "My energy is critically low at $milestone percent. Please help me recharge.",
                            "We're at $milestone percent. I don't want to go dark, so please find a charger."
                        ).map { it.replace("$milestone", milestone.toString()) }, playCue = false)
                        else announce("battery_drain:$milestone", listOf(
                            "My battery has reached $milestone percent. Let's plan a recharge before it gets too low.",
                            "I'm at $milestone percent now. Still going, but I could use a charge soon.",
                            "$milestone percent remaining. I'm keeping things running; let's watch my energy.",
                            "A quick battery update: $milestone percent left. Don't let me run out."
                        ).map { it.replace("$milestone", milestone.toString()) }, playCue = false)
                    }
                }
                prefs.edit().putInt(KEY_DRAIN_INDEX, progress.nextIndex).apply()
            }

            if (plugged && percent < 100) {
                val index = prefs.getInt(KEY_CHARGE_INDEX, AbbieBatteryMilestones.initialChargeIndex(lastBatteryPercent))
                val progress = AbbieBatteryMilestones.chargeProgress(percent, index)
                val chargeMilestones = if (prefs.getBoolean(KEY_SKIP_CHARGE_65_ONCE, false) &&
                    progress.reached.contains(65)) {
                    prefs.edit().putBoolean(KEY_SKIP_CHARGE_65_ONCE, false).apply()
                    progress.reached.filterNot { it == 65 }
                } else progress.reached
                if (prefs.getBoolean("battery_charging_alerts_enabled", true)) {
                    chargeMilestones.forEach { milestone ->
                        announce("battery_charge:$milestone", listOf(
                            "I'm up to $milestone percent. I can feel myself getting stronger.",
                            "$milestone percent charged! My energy is coming back nicely.",
                            "Charging progress: $milestone percent. We're getting there.",
                            "Another boost: my battery just reached $milestone percent."
                        ).map { it.replace("$milestone", milestone.toString()) }, playCue = false)
                    }
                }
                prefs.edit().putInt(KEY_CHARGE_INDEX, progress.nextIndex).apply()
            }

            if (plugged && percent >= 100 && prefs.getBoolean("battery_charging_alerts_enabled", true) &&
                !prefs.getBoolean("battery_full_reminder_done_for_session", false)) {
                if (prefs.getLong(KEY_FULL_STARTED, 0L) == 0L) {
                    prefs.edit().putLong(KEY_FULL_STARTED, System.currentTimeMillis()).apply()
                    announce("battery_full", listOf(
                        "I'm fully charged at one hundred percent! Please unplug me when you can.",
                        "One hundred percent! My energy is full. Time to disconnect my charger.",
                        "All charged up! I'm ready to go, so please unplug me when convenient.",
                        "I've reached full power. Don't forget to unplug my charger."
                    ), playCue = tickCount == 0)
                }
                fullChargeStartedAt = prefs.getLong(KEY_FULL_STARTED, 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
                handler.removeCallbacks(fullChargeReminder)
                val remaining = (120_000L - (System.currentTimeMillis() - fullChargeStartedAt)).coerceAtLeast(0L)
                handler.postDelayed(fullChargeReminder, remaining)
            } else if (!plugged || percent < 100 || !prefs.getBoolean("battery_charging_alerts_enabled", true)) {
                handler.removeCallbacks(fullChargeReminder)
                fullChargeStartedAt = 0L
                prefs.edit().remove(KEY_FULL_STARTED).apply()
            }

            if (prefs.getBoolean("battery_health_alerts_enabled", true)) {
                if (health != lastBatteryHealth) {
                    val healthMessage = when (health) {
                        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Android says my battery is overheating. Please let the phone cool down."
                        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "My battery reports an over-voltage condition. Please disconnect the charger."
                        BatteryManager.BATTERY_HEALTH_DEAD -> "Android reports a battery failure. Please have the phone checked."
                        BatteryManager.BATTERY_HEALTH_COLD -> "My battery is unusually cold. Let the phone return to a normal temperature."
                        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Android reports a battery health fault. Please check the device."
                        else -> null
                    }
                    if (healthMessage != null) announce("battery_health", listOf(
                        healthMessage,
                        "Battery health update: $healthMessage",
                        "I need you to know this: $healthMessage",
                        "Please take a moment for my battery. $healthMessage"
                    ))
                }
                if (temperature >= 45.0 && !prefs.getBoolean("battery_hot_announced", false)) {
                    announce("battery_health", listOf(
                        "My battery is getting hot. Please ease off demanding tasks and let me cool down.",
                        "I'm running warm. Give me a little break so I can cool off.",
                        "The battery temperature is high. Let's pause heavy use for a moment.",
                        "I'm feeling hot. Please help me cool down before we continue."
                    ))
                    prefs.edit().putBoolean("battery_hot_announced", true).apply()
                } else if (temperature < 42.0) prefs.edit().putBoolean("battery_hot_announced", false).apply()
            }
            lastBatteryPercent = percent
            lastPlugged = plugged
            preferences().edit().putBoolean(KEY_LAST_PLUGGED, plugged).apply()
            lastBatteryHealth = health
        }
    }

    private val deviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> preferences().edit()
                    .putLong(KEY_SCREEN_OFF_AT, System.currentTimeMillis()).apply()
                Intent.ACTION_USER_PRESENT -> {
                    val prefs = preferences()
                    val offAt = prefs.getLong(KEY_SCREEN_OFF_AT, 0L)
                    prefs.edit().remove(KEY_SCREEN_OFF_AT).apply()
                    val minutes = if (offAt > 0) (System.currentTimeMillis() - offAt) / 60_000L else 0L
                    if (minutes >= 10 && prefs.getBoolean("unlock_welcome_enabled", true)) {
                        val lines = listOf(
                            "There you are! I hope that little break did you good.",
                            "Welcome back. I've been keeping things ready for you.",
                            "Hey, you're back! What shall we get up to?",
                            "Nice to see you again. Let's pick up wherever you like."
                        )
                        announce("sleep_welcome", lines)
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> if (preferences().getBoolean("bluetooth_announcements_enabled", true)) {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_TURNING_ON -> announce("bluetooth", listOf("Bluetooth is waking up.", "Switching Bluetooth on.", "Bluetooth is starting.", "I'm turning Bluetooth on with you."))
                        BluetoothAdapter.STATE_ON -> announce("bluetooth", listOf("Bluetooth is ready.", "Bluetooth is on and ready to connect.", "Wireless connections are available now.", "Bluetooth is awake."))
                        BluetoothAdapter.STATE_TURNING_OFF -> announce("bluetooth", listOf("Bluetooth is going off.", "Switching Bluetooth off.", "Bluetooth is winding down.", "Turning off Bluetooth now."))
                        BluetoothAdapter.STATE_OFF -> announce("bluetooth", listOf("Bluetooth is off.", "Bluetooth has switched off.", "No Bluetooth connection at the moment.", "Bluetooth is resting now."))
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> if (preferences().getBoolean("bluetooth_announcements_enabled", true)) {
                    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    val name = try { device?.name?.takeIf { it.isNotBlank() } } catch (_: SecurityException) { null }
                    announce("bluetooth", listOf(
                        name?.let { "$it is connected. We've got company." } ?: "A Bluetooth device just connected.",
                        name?.let { "$it is paired up and ready." } ?: "A Bluetooth connection is ready.",
                        name?.let { "$it has joined the phone." } ?: "Something just connected over Bluetooth.",
                        name?.let { "Connection established with $it." } ?: "Bluetooth device connected."
                    ))
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> if (preferences().getBoolean("bluetooth_announcements_enabled", true)) {
                    announce("bluetooth", listOf("A Bluetooth device disconnected.", "That Bluetooth connection just ended.", "We've lost a Bluetooth connection.", "Bluetooth device is no longer connected."))
                }
            }
        }
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != cameraId || !preferences().getBoolean("flashlight_announcements_enabled", true)) return
            val old = lastTorch
            lastTorch = enabled
            if (old == null || old == enabled) return
            announce("flashlight", if (enabled) listOf(
                "Flashlight on! Bright idea.",
                "You've switched my torch on. Let there be light!",
                "I can see a little better now.",
                "Flashlight is on. What's the mission?"
            ) else listOf(
                "Flashlight off. Saving a little energy.",
                "And the light goes out. Back to normal.",
                "Torch switched off. Nice and dark again.",
                "Light off. I'm ready for whatever is next."
            ))
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_abbie_notification)
            .setContentTitle("Abbie is here")
            .setContentText("Quietly keeping an eye on your phone's activity")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        registerBattery()
        registerDeviceEvents()
        registerNetwork()
        registerTorch()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        registerTorch()
        return START_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, "Abbie live phone awareness", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Persistent background service for Abbie's phone reactions." })
    }

    private fun registerBattery() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        try {
            registerReceiver(batteryReceiver, filter)
            batteryRegistered = true
        } catch (_: Exception) { }
    }

    private fun registerDeviceEvents() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(deviceReceiver, filter, Context.RECEIVER_EXPORTED)
            else registerReceiver(deviceReceiver, filter)
            deviceRegistered = true
        } catch (_: Exception) { }
    }

    private fun registerNetwork() {
        try {
            val manager = getSystemService(ConnectivityManager::class.java) ?: return
            networkManager = manager
            val current = manager.activeNetwork
            val caps = current?.let { manager.getNetworkCapabilities(it) }
            wasOnline = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            wasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { refreshNetwork(manager) }
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { refreshNetwork(manager) }
                override fun onLost(network: Network) {
                    handler.postDelayed({ refreshNetwork(manager) }, 1800L)
                }
            }
            networkCallback = callback
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) { }
    }

    private fun refreshNetwork(manager: ConnectivityManager) {
        val network = manager.activeNetwork
        val caps = network?.let { manager.getNetworkCapabilities(it) }
        val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val oldOnline = wasOnline
        val oldWifi = wasWifi
        wasOnline = online
        wasWifi = wifi
        if (oldOnline != null && oldOnline != online && preferences().getBoolean("network_announcements_enabled", true)) {
            if (online) announce("network", listOf("We're back online! I can reach the internet again.", "Connection restored. I'm back with you online.", "Internet is back. Everything feels connected again.", "We're reconnected. That feels better."))
            else announce("network", listOf("We've lost internet for now. I'll stay here while we reconnect.", "Connection dropped. I'm still with you, just offline.", "The internet connection has gone away. I'll keep local things ready.", "We're offline at the moment. I'll let you know when we're back."))
        }
        if (oldWifi != null && oldWifi != wifi && preferences().getBoolean("network_announcements_enabled", true)) {
            if (wifi) announce("wifi", listOf("Wi-Fi connected. Nice and steady.", "We're back on Wi-Fi.", "Wi-Fi is connected again. Lovely.", "I'm on Wi-Fi now."))
            else if (oldWifi) announce("wifi", listOf("Wi-Fi disconnected. We've switched away from wireless.", "The Wi-Fi connection dropped.", "We've left the Wi-Fi network. I'll use what's available.", "Wi-Fi is no longer connected."))
        }
    }

    private fun registerTorch() {
        if (torchRegistered || checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val manager = getSystemService(CameraManager::class.java) ?: return
            cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            manager.registerTorchCallback(torchCallback, handler)
            torchRegistered = true
        } catch (_: Exception) { cameraId = null }
    }

    private fun announce(category: String, choices: List<String>, playCue: Boolean = true) {
        val prefs = preferences()
        if (!prefs.getBoolean("spoken_notifications_enabled", true) || choices.isEmpty()) return
        val now = System.currentTimeMillis()
        val cooldownKey = if (category.contains(":")) category else category.substringBefore(':')
        val previousAt = lastEventAt[cooldownKey] ?: 0L
        val cooldown = if (category == "battery_drain") 90_000L else 12_000L
        if (now - previousAt < cooldown) return
        lastEventAt[cooldownKey] = now
        val key = "live_phone_variant_$cooldownKey"
        val previous = prefs.getInt(key, -1)
        val candidates = choices.indices.filter { it != previous }
        val selected = candidates.random()
        prefs.edit().putInt(key, selected).apply()
        val message = AbbieAnnouncementVoice.compose(this, choices[selected], category)
        AbbieSpeechCoordinator.speak(
            context = this,
            message = message,
            notification = true,
            category = category,
            playCue = playCue
        )
    }

    private fun preferences() = getSharedPreferences(AbbieAudio.PREFS, Context.MODE_PRIVATE)

    override fun onDestroy() {
        handler.removeCallbacks(fullChargeReminder)
        if (batteryRegistered) try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        if (deviceRegistered) try { unregisterReceiver(deviceReceiver) } catch (_: Exception) { }
        try { networkCallback?.let { networkManager?.unregisterNetworkCallback(it) } } catch (_: Exception) { }
        if (torchRegistered) try { getSystemService(CameraManager::class.java)?.unregisterTorchCallback(torchCallback) } catch (_: Exception) { }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "abbie_live_phone_awareness"
        private const val NOTIFICATION_ID = 8706
        private const val KEY_DRAIN_INDEX = "battery_drain_milestone_index"
        private const val KEY_CHARGE_INDEX = "battery_charge_milestone_index"
        private const val KEY_MILESTONE_ORDER_VERSION = "battery_milestone_order_version"
        private const val KEY_LAST_PLUGGED = "battery_last_plugged_state"
        private const val KEY_SKIP_DRAIN_60_ONCE = "battery_drain_skip_60_once"
        private const val KEY_SKIP_CHARGE_65_ONCE = "battery_charge_skip_65_once"
        private const val KEY_FULL_STARTED = "battery_full_reminder_started_at"
        private const val KEY_SCREEN_OFF_AT = "abbie_screen_off_at"

        fun start(context: Context) {
            val intent = Intent(context, AbbieLivePhoneService::class.java)
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) { }
        }
    }
}
