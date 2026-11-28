package com.spitech.abbie

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.content.ActivityNotFoundException
import android.speech.RecognizerIntent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.text.InputFilter
import android.text.InputType
import android.widget.ScrollView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.MessageDigest
import java.util.UUID
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var pairingStatus: TextView
    private lateinit var pairButton: Button
    private lateinit var deviceCommandStatus: TextView
    private lateinit var voiceStatus: TextView
    private var selectedTab: String = "home"
    private var selectedTheme: String = "professional"
    private var speechOutput: TextToSpeech? = null
    private var findPhoneRingtone: Ringtone? = null
    private var phoneVibrator: Vibrator? = null
    @Volatile private var commandPollInProgress = false
    private val commandPoll = object : Runnable { override fun run() { pollForCommands(); mainHandler.postDelayed(this, 8000) } }
    @Volatile private var pairingInProgress = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedTab = getPreferences(MODE_PRIVATE).getString("abbie_selected_tab", "home") ?: "home"
        selectedTheme = getPreferences(MODE_PRIVATE).getString("abbie_theme", "professional") ?: "professional"
        speechOutput = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) speechOutput?.language = Locale.getDefault()
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) render()
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) mainHandler.post(commandPoll)
        if (::pairingStatus.isInitialized && !pairingInProgress) {
            val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
            pairingStatus.text = if (deviceId == null) {
                "Phone pairing: not paired"
            } else {
                "Phone pairing: paired ($deviceId)"
            }
            pairButton.isEnabled = deviceId == null
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(commandPoll)
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(commandPoll)
        worker.shutdownNow()
        stopFindMyPhone()
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    private fun render() {
        val page = ScrollView(this).apply { setBackgroundColor(Color.rgb(246, 247, 251)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 34, 28, 36)
        }
        page.addView(root)
        root.addView(TextView(this).apply {
            text = "Abbie"
            textSize = 32f
            setTextColor(uiColor("text"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Your personal phone assistant"
            textSize = 15f
            setTextColor(Color.rgb(100, 108, 126))
            setPadding(0, 2, 0, 22)
        })

        val voiceCard = sectionCard(root, "Voice assistant", "Talk naturally to Abbie. Wake-word activation is being rebuilt with a true on-device detector; the old repeated speech-recognition loop is not presented as ready.")
        voiceStatus = TextView(this).apply {
            text = "Voice status: no background listening is active."
            textSize = 14f
            setTextColor(Color.rgb(65, 73, 92))
            setPadding(0, 8, 0, 12)
        }
        voiceCard.addView(voiceStatus)
        voiceCard.addView(actionButton("Talk to Abbie") { startVoiceInput() })
        voiceCard.addView(actionButton("Find this phone") {
            startFindMyPhone()
            voiceStatus.text = "Phone finder is active. Use Stop alarm when you find your phone."
        })
        voiceCard.addView(actionButton("Stop alarm") {
            stopFindMyPhone()
            voiceStatus.text = "Phone finder stopped."
        })

        val systemCard = sectionCard(root, "System capabilities", "Abbie checks what this Android version supports. Grant access only for features you want to use.")
        CapabilityRegistry.snapshot(this).forEach { capability ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 12, 0, 12)
            }
            row.addView(TextView(this).apply {
                text = capability.title + "  ·  " + when (capability.state) {
                    CapabilityRegistry.State.GRANTED -> "Available"
                    CapabilityRegistry.State.NEEDS_PERMISSION -> "Permission needed"
                    CapabilityRegistry.State.SETTINGS_REQUIRED -> "Settings approval needed"
                    CapabilityRegistry.State.NOT_IMPLEMENTED -> "Not available yet"
                }
                textSize = 15f
                setTextColor(Color.rgb(35, 43, 62))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            row.addView(TextView(this).apply {
                text = capability.description
                textSize = 13f
                setTextColor(uiColor("muted"))
                setPadding(0, 4, 0, 6)
            })
            if (capability.state != CapabilityRegistry.State.GRANTED && capability.state != CapabilityRegistry.State.NOT_IMPLEMENTED) {
                row.addView(actionButton(capability.actionLabel) { openCapability(capability) })
            }
            systemCard.addView(row)
            systemCard.addView(TextView(this).apply {
                text = " "
                setBackgroundColor(Color.rgb(235, 237, 242))
                height = 1
            })
        }

        val controlsCard = sectionCard(root, "Phone controls", "Use Android-approved controls. Some switches require a system confirmation or Settings screen.")
        val unlockStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(65, 73, 92))
            setPadding(0, 8, 0, 8)
        }
        fun refreshUnlockStatus() {
            unlockStatus.text = buildString {
                append(if (LockCredentialStore.hasCredential(this@MainActivity)) "PIN/password: saved locally" else "PIN/password: not configured")
                append("\nAccessibility: ")
                append(if (LockCredentialStore.isAccessibilityEnabled(this@MainActivity)) "enabled" else "not enabled")
                append("\n").append(LockCredentialStore.lastResult(this@MainActivity))
            }
        }
        refreshUnlockStatus()
        controlsCard.addView(unlockStatus)
        controlsCard.addView(actionButton("Set automatic unlock PIN / password") { showUnlockCredentialDialog(); refreshUnlockStatus() })
        controlsCard.addView(actionButton("Enable Abbie lock-screen accessibility") {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (error: Exception) { voiceStatus.text = "Accessibility settings unavailable: ${error.message}" }
        })
        controlsCard.addView(actionButton("Clear saved unlock credential") {
            LockCredentialStore.clear(this)
            refreshUnlockStatus()
        })
        controlsCard.addView(actionButton("Unlock phone (normal Android prompt)") {
            PhoneControlManager.requestUnlock(this) { message ->
                voiceStatus.text = message
                speak(message)
                refreshUnlockStatus()
            }
        })
        controlsCard.addView(actionButton("Wi-Fi settings") {
            try { PhoneControlManager.openWifiControls(this) } catch (error: Exception) { voiceStatus.text = "Wi-Fi settings unavailable: ${error.message}" }
        })
        controlsCard.addView(actionButton("Mobile data settings") {
            try { PhoneControlManager.openMobileDataControls(this) } catch (error: Exception) { voiceStatus.text = "Mobile data settings unavailable: ${error.message}" }
        })
        controlsCard.addView(actionButton("Turn Bluetooth on") {
            if (!PhoneControlManager.requestBluetoothOn(this)) PhoneControlManager.openBluetoothControls(this)
        })
        controlsCard.addView(actionButton("Bluetooth settings / turn off") {
            try { PhoneControlManager.openBluetoothControls(this) } catch (error: Exception) { voiceStatus.text = "Bluetooth settings unavailable: ${error.message}" }
        })
        controlsCard.addView(actionButton("Play music") {
            try { PhoneControlManager.openMusic(this) } catch (_: Exception) {
                voiceStatus.text = "No compatible music app was found."
                speak("I couldn't find a music app.")
            }
        })
        controlsCard.addView(actionButton("Make a call") {
            try { PhoneControlManager.dial(this, null) } catch (error: Exception) { voiceStatus.text = "Dialer unavailable: ${error.message}" }
        })
        controlsCard.addView(actionButton("Hang up call") {
            voiceStatus.text = PhoneControlManager.hangUpLimitation()
            speak("Android does not currently allow me to hang up calls as a normal app.")
        })

        val monitorCard = sectionCard(root, "Battery, temperature and app activity", "Live battery and thermal readings, plus the apps used most in the last 24 hours. Per-app battery power attribution is restricted by Android and is not claimed here.")
        val batteryInfo = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(65, 73, 92))
            setPadding(0, 8, 0, 10)
        }
        monitorCard.addView(batteryInfo)
        fun refreshBatteryInfo() {
            val b = PhoneControlManager.batterySnapshot(this)
            batteryInfo.text = buildString {
                append("Battery: ").append(if (b.percent >= 0) "${b.percent}%" else "Unknown")
                append(if (b.charging) " · Charging" else if (b.pluggedIn) " · Plugged in" else " · Not charging")
                append("\nTemperature: ").append(b.temperatureC?.let { "\$it °C" } ?: "Unavailable")
                append("\nBattery health: ").append(b.health)
                append("\nThermal status: ").append(b.thermalStatus)
                append("\nVoltage: ").append(b.voltageMv?.let { "\$it mV" } ?: "Unavailable")
            }
        }
        refreshBatteryInfo()
        monitorCard.addView(actionButton("Refresh battery and temperature") { refreshBatteryInfo() })
        val appsInfo = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(65, 73, 92))
            setPadding(0, 12, 0, 8)
            text = if (PhoneControlManager.hasUsageAccess(this@MainActivity)) "Choose a period to inspect device totals and per-app network use." else "Allow Usage Access to inspect device totals and per-app network use."
        }
        monitorCard.addView(appsInfo)
        monitorCard.addView(actionButton("Allow app usage and data access") { PhoneControlManager.openUsageSettings(this) })
        fun refreshNetworkUsage(days: Int) {
            if (!PhoneControlManager.hasUsageAccess(this)) {
                appsInfo.text = "Usage Access is not enabled. Open settings above, enable Abbie, then return here."
                return
            }
            appsInfo.text = "Reading network accounting for the selected period…"
            worker.execute {
                val snapshot = try { PhoneControlManager.networkSnapshot(this, days, 40) } catch (_: Exception) { null }
                mainHandler.post {
                    if (snapshot == null) {
                        appsInfo.text = "Android could not return network statistics. Check Usage Access and try again."
                    } else {
                        appsInfo.text = buildString {
                            append(snapshot.periodLabel).append("\n")
                            append("Device mobile total: ").append(PhoneControlManager.formatBytes(snapshot.mobileTotalBytes)).append("\n")
                            append("Device Wi-Fi total: ").append(PhoneControlManager.formatBytes(snapshot.wifiTotalBytes)).append("\n\n")
                            append("Per-app usage (sent + received):\n")
                            if (snapshot.apps.isEmpty()) append("No app network activity was reported for this period.")
                            snapshot.apps.forEach { app ->
                                val mobileBackground = (app.mobileBytes - app.mobileForegroundBytes).coerceAtLeast(0L)
                                val wifiBackground = (app.wifiBytes - app.wifiForegroundBytes).coerceAtLeast(0L)
                                append("\n").append(app.label).append(" (").append(app.packageName).append(")\n")
                                append("Mobile: ").append(PhoneControlManager.formatBytes(app.mobileBytes))
                                    .append(" · background/other: ").append(PhoneControlManager.formatBytes(mobileBackground)).append("\n")
                                append("Wi-Fi: ").append(PhoneControlManager.formatBytes(app.wifiBytes))
                                    .append(" · background/other: ").append(PhoneControlManager.formatBytes(wifiBackground)).append("\n")
                                append("Foreground use: ").append(app.foregroundMinutes).append(" min\n")
                            }
                            append("\nAndroid supplies bucketed network totals, not packet-by-packet live capture. Background/other is the non-foreground bucket.")
                        }
                    }
                }
            }
        }
        monitorCard.addView(actionButton("Track last 24 hours") { refreshNetworkUsage(1) })
        monitorCard.addView(actionButton("Track last 7 days") { refreshNetworkUsage(7) })
        monitorCard.addView(actionButton("Track last 30 days") { refreshNetworkUsage(30) })

        val deviceCard = sectionCard(root, "Phone connection", "Connect Abbie to Spi_tech while keeping the phone's private signing key on this device.")
        pairingStatus = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(65, 73, 92))
            setPadding(0, 8, 0, 8)
        }
        deviceCard.addView(pairingStatus)
        pairButton = actionButton("Pair this phone") { beginPairing() }
        deviceCard.addView(pairButton)
        deviceCommandStatus = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(105, 112, 128))
            text = "Phone status requests: waiting for pairing"
            setPadding(0, 10, 0, 4)
        }
        deviceCard.addView(deviceCommandStatus)
        deviceCard.addView(actionButton("Check connection now") { pollForCommands() })

        val activityCard = sectionCard(root, "Recent activity", "A clear view of what Abbie has heard and what this version can do.")
        activityCard.addView(TextView(this).apply {
            text = "Voice input is currently on demand. Hands-free listening uses Android speech recognition and stays visible in the notification shade. Some requested actions still open Android settings rather than changing protected system switches directly."
            textSize = 14f
            setTextColor(uiColor("muted"))
            setPadding(0, 8, 0, 4)
        })

        root.addView(TextView(this).apply {
            text = "Abbie only uses capabilities you approve. Android may restrict background operation, and some system-level powers are unavailable to ordinary apps."
            textSize = 12f
            setTextColor(Color.rgb(115, 121, 136))
            setPadding(4, 18, 4, 0)
        })
        status = TextView(this).apply { textSize = 12f; setTextColor(Color.rgb(115, 121, 136)); setPadding(4, 0, 4, 16) }
        root.addView(status, 2)
        voiceCard.visibility = if (selectedTab == "home") ViewGroup.VISIBLE else ViewGroup.GONE
        systemCard.visibility = if (selectedTab == "settings") ViewGroup.VISIBLE else ViewGroup.GONE
        activityCard.visibility = if (selectedTab == "activity") ViewGroup.VISIBLE else ViewGroup.GONE
        val deviceVisible = selectedTab == "device"
        controlsCard.visibility = if (deviceVisible) ViewGroup.VISIBLE else ViewGroup.GONE
        monitorCard.visibility = if (deviceVisible) ViewGroup.VISIBLE else ViewGroup.GONE
        deviceCard.visibility = if (deviceVisible) ViewGroup.VISIBLE else ViewGroup.GONE
        val shell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(uiColor("background")) }
        shell.addView(page, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(8, 8, 8, 8); setBackgroundColor(uiColor("surface")) }
        listOf("home" to "⌂\nHome", "activity" to "◷\nActivity", "device" to "▣\nDevice", "settings" to "⚙\nSettings").forEach { (key, label) ->
            val item = TextView(this).apply { text = label; textSize = 12f; gravity = android.view.Gravity.CENTER; setPadding(4, 8, 4, 8); setTextColor(if (selectedTab == key) uiColor("accent") else uiColor("muted")); setTypeface(null, if (selectedTab == key) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL); setOnClickListener { selectedTab = key; getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", key).apply(); render() } }
            nav.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        shell.addView(nav)
        setContentView(shell)
        refreshStatus()
        val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
        pairingStatus.text = if (deviceId == null) "Phone pairing: not paired" else "Phone pairing: paired"
        pairButton.isEnabled = deviceId == null
    }

    private fun sectionCard(root: LinearLayout, title: String, description: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 20, 22, 20)
            background = GradientDrawable().apply {
                setColor(uiColor("surface"))
                cornerRadius = 22f
                setStroke(1, uiColor("border"))
            }
        }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = 18
        root.addView(card, params)
        card.addView(TextView(this).apply {
            text = title
            textSize = 19f
            setTextColor(Color.rgb(28, 35, 54))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = description
            textSize = 13f
            setTextColor(Color.rgb(105, 112, 128))
            setPadding(0, 6, 0, 4)
        })
        return card
    }

    private fun openCapability(capability: CapabilityRegistry.Capability) {
        val permission = capability.permission
        if (permission != null) {
            requestPermissions(arrayOf(permission), REQUEST_CAPABILITY_PERMISSION)
            return
        }
        val intent = capability.intent ?: return
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun startWakeListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_WAKE_MICROPHONE)
            voiceStatus.text = "Allow microphone access, then tap Start hands-free listening again."
            return
        }
        val intent = Intent(this, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        voiceStatus.text = "Hands-free listening requested. Look for Abbie's listening notification."
    }

    private fun stopWakeListening() {
        stopService(Intent(this, WakeWordService::class.java))
        voiceStatus.text = "Hands-free listening stopped."
    }

    private fun showUnlockCredentialDialog() {
        val input = EditText(this).apply {
            hint = "PIN or password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(64))
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Save unlock credential on this phone")
            .setMessage("Abbie encrypts this PIN/password with Android Keystore and keeps it only on this device. It is never sent to Spi_tech. Use a PIN or password, not a pattern. Enable Accessibility only if you accept its lock-screen access.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save securely") { _, _ ->
                val value = input.text?.toString().orEmpty()
                if (value.length !in 4..64) {
                    voiceStatus.text = "Enter a PIN/password between 4 and 64 characters."
                } else {
                    try {
                        LockCredentialStore.save(this, value)
                        voiceStatus.text = "Unlock credential encrypted and saved locally."
                        speak("Your unlock credential is saved securely on this phone.")
                    } catch (error: Exception) {
                        voiceStatus.text = "Could not save unlock credential: ${error.message ?: "Android Keystore error"}"
                    }
                }
            }
            .show()
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            voiceStatus.text = "Microphone permission is needed before Abbie can listen."
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Abbie")
        }
        try {
            voiceStatus.text = "Listening…"
            startActivityForResult(intent, REQUEST_VOICE_INPUT)
        } catch (_: ActivityNotFoundException) {
            voiceStatus.text = "Speech recognition is not installed on this phone."
            speak("Speech recognition is not available on this phone yet.")
        } catch (error: Exception) {
            voiceStatus.text = "Could not start voice input: ${error.message ?: "unknown error"}"
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VOICE_INPUT) return
        if (resultCode != RESULT_OK) {
            voiceStatus.text = "I didn't catch that. Tap Talk to Abbie and try again."
            return
        }
        val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (spoken.isBlank()) {
            voiceStatus.text = "No speech was recognized. Try again."
            return
        }
        voiceStatus.text = "You said: $spoken"
        handleVoiceCommand(spoken)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceInput()
        } else if (requestCode == REQUEST_MICROPHONE) {
            voiceStatus.text = "Microphone permission was not granted."
        } else if (requestCode == REQUEST_CAPABILITY_PERMISSION) {
            render()
        }
    }

    private fun handleVoiceCommand(spoken: String) {
        val command = spoken.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .removePrefix("abbie ").trim()
        when {
            command.contains("play music") || command == "music" -> {
                try {
                    PhoneControlManager.openMusic(this)
                    voiceStatus.text = "Opening your music player. Choose a track if nothing is already playing."
                    speak("Opening your music player.")
                } catch (error: Exception) {
                    voiceStatus.text = "I couldn't open a music player: ${error.message ?: "not available"}"
                    speak("I couldn't find a music player.")
                }
            }
            command.contains("turn on wifi") || command.contains("open wifi") || command == "wifi" -> {
                try {
                    PhoneControlManager.openWifiControls(this)
                    voiceStatus.text = "Opening Android's internet controls. You may need to confirm Wi-Fi there."
                    speak("Opening Wi-Fi controls.")
                } catch (_: Exception) { speak("I couldn't open Wi-Fi settings.") }
            }
            command.contains("turn on bluetooth") || command.contains("enable bluetooth") -> {
                if (PhoneControlManager.requestBluetoothOn(this)) {
                    voiceStatus.text = "Android is asking you to confirm Bluetooth."
                    speak("Please confirm Bluetooth.")
                } else {
                    PhoneControlManager.openBluetoothControls(this)
                    speak("Opening Bluetooth settings.")
                }
            }
            command.contains("turn off bluetooth") || command.contains("disable bluetooth") -> {
                PhoneControlManager.openBluetoothControls(this)
                voiceStatus.text = "Android's Bluetooth settings are open. Turn Bluetooth off there."
                speak("Opening Bluetooth settings.")
            }
            command.contains("mobile data") || command.contains("cellular data") -> {
                PhoneControlManager.openMobileDataControls(this)
                voiceStatus.text = "Opening mobile network settings. Android controls the data switch."
                speak("Opening mobile network settings.")
            }
            command.contains("where is my phone") || command.contains("find my phone") || command.contains("ring my phone") || command == "phone" -> {
                voiceStatus.text = "Phone finder is ringing this phone."
                speak("I'm right here. Your phone is ringing.")
                startFindMyPhone()
            }
            command == "stop" || command.contains("stop ringing") || command.contains("i found it") || command.contains("quiet") -> {
                stopFindMyPhone()
                voiceStatus.text = "Phone-finder alarm stopped."
                speak("Okay, I've stopped.")
            }
            command.contains("hello") || command.contains("hi abbie") -> {
                voiceStatus.text = "Abbie heard you: $spoken"
                speak("Hey! I'm here. What do you need?")
            }
            else -> {
                voiceStatus.text = "Heard: $spoken. This first voice version handles local phone commands; online conversation is a later stage."
                speak("I heard you. I can handle phone commands locally so far. More voice conversation is coming next.")
            }
        }
    }

    private fun startFindMyPhone() {
        try {
            if (findPhoneRingtone?.isPlaying != true) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                findPhoneRingtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    isLooping = true
                    play()
                }
            }
            phoneVibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (phoneVibrator?.hasVibrator() == true) {
                phoneVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 350), 0))
            }
        } catch (error: Exception) {
            voiceStatus.text = "Could not start the phone finder: ${error.message ?: "device restriction"}"
        }
    }

    private fun stopFindMyPhone() {
        try { findPhoneRingtone?.stop() } catch (_: Exception) { }
        findPhoneRingtone = null
        try { phoneVibrator?.cancel() } catch (_: Exception) { }
    }

    private fun speak(message: String) {
        speechOutput?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "abbie_voice_reply")
    }

    private fun actionButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            if (Build.VERSION.SDK_INT >= 21) backgroundTintList = android.content.res.ColorStateList.valueOf(uiColor("accent"))
            setPadding(16, 8, 16, 8)
            setOnClickListener { action() }
        }

    private fun uiColor(role: String): Int {
        val colors = when (selectedTheme) {
            "dark" -> mapOf("background" to 0xFF101827.toInt(), "surface" to 0xFF1B2638.toInt(), "text" to 0xFFF3F5FA.toInt(), "muted" to 0xFFB0B9C9.toInt(), "accent" to 0xFF8B5CF6.toInt(), "border" to 0xFF344155.toInt())
            "futuristic" -> mapOf("background" to 0xFF070B13.toInt(), "surface" to 0xFF111C2A.toInt(), "text" to 0xFFEAF7FF.toInt(), "muted" to 0xFF9DB6C8.toInt(), "accent" to 0xFF06B6D4.toInt(), "border" to 0xFF234052.toInt())
            "samsung" -> mapOf("background" to 0xFFF1F4FA.toInt(), "surface" to 0xFFFFFFFF.toInt(), "text" to 0xFF172033.toInt(), "muted" to 0xFF68758B.toInt(), "accent" to 0xFF4965D6.toInt(), "border" to 0xFFE1E6F0.toInt())
            else -> mapOf("background" to 0xFFF5F7FB.toInt(), "surface" to 0xFFFFFFFF.toInt(), "text" to 0xFF172033.toInt(), "muted" to 0xFF68758B.toInt(), "accent" to 0xFF2563EB.toInt(), "border" to 0xFFE2E8F0.toInt())
        }
        return colors[role] ?: Color.BLACK
    }

    private fun beginPairing() {
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) return
        pairingInProgress = true
        pairButton.isEnabled = false
        pairingStatus.text = "Preparing secure pairing…"
        worker.execute {
            try {
                val keyPair = getOrCreateDeviceKeyPair()
                val publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded)
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                val started = postJson(
                    "/api/device/pair/start",
                    JSONObject().put("publicKey", publicKey).put("deviceName", deviceName)
                )
                val requestId = started.getString("requestId")
                val code = started.getString("code")
                mainHandler.post {
                    pairingStatus.text = "Pairing code: $code\nSend this from your owner WhatsApp chat:\n!pair-device $code\nWaiting for confirmation…"
                }
                var paired = false
                var expired = false
                for (attempt in 0 until 60) {
                    Thread.sleep(5000)
                    val result = getJson("/api/device/pair/status?requestId=$requestId")
                    when (result.optString("status")) {
                        "paired" -> {
                            val deviceId = result.getString("deviceId")
                            getPreferences(MODE_PRIVATE).edit().putString(PAIRED_DEVICE_ID, deviceId).apply()
                            mainHandler.post {
                                pairingStatus.text = "Phone successfully paired. Device ID: $deviceId"
                                pairButton.isEnabled = false
                                mainHandler.post(commandPoll)
                            }
                            paired = true
                            pairingInProgress = false
                            break
                        }
                        "expired" -> {
                            expired = true
                            pairingInProgress = false
                            mainHandler.post {
                                pairingStatus.text = "Pairing code expired. Tap Pair this phone to generate a new code."
                                pairButton.isEnabled = true
                            }
                            break
                        }
                    }
                }
                if (!paired && !expired && !isFinishing) {
                    pairingInProgress = false
                    mainHandler.post {
                        if (!getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) {
                            pairingStatus.text = "Still waiting. Keep the app open and confirm the code in your owner WhatsApp chat."
                            pairButton.isEnabled = true
                        }
                    }
                }
            } catch (error: Exception) {
                pairingInProgress = false
                mainHandler.post {
                    pairingStatus.text = "Pairing failed: ${error.message ?: "network or security error"}"
                    pairButton.isEnabled = true
                }
            }
        }
    }

    private fun pollForCommands() {
        val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null) ?: return
        if (commandPollInProgress || isFinishing) return
        commandPollInProgress = true
        worker.execute {
            try {
                val response = signedRequest("GET", "/api/device/commands/next", null, deviceId)
                val command = response.optJSONObject("command")
                if (command != null && command.optString("command") == "phone_status") {
                    val commandId = command.getString("id")
                    val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                    val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
                    val batteryStatus = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    val charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING || batteryStatus == BatteryManager.BATTERY_STATUS_FULL
                    val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
                    val network = connectivity.activeNetwork
                    val caps = network?.let { connectivity.getNetworkCapabilities(it) }
                    val connected = caps != null
                    val networkType = when {
                        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
                        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "mobile"
                        connected -> "other"
                        else -> "none"
                    }
                    val body = JSONObject().put("commandId", commandId).put("batteryPercent", percent).put("charging", charging).put("connected", connected).put("networkType", networkType)
                    signedRequest("POST", "/api/device/commands/result", body, deviceId)
                    mainHandler.post { deviceCommandStatus.text = "Phone status sent securely to Spi_tech." }
                }
            } catch (error: Exception) {
                mainHandler.post { deviceCommandStatus.text = "Phone status connection: " + (error.message ?: "waiting") }
            } finally {
                commandPollInProgress = false
            }
        }
    }

    private fun signedRequest(method: String, path: String, body: JSONObject?, deviceId: String): JSONObject {
        val bodyText = body?.toString() ?: ""
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val bodyHash = MessageDigest.getInstance("SHA-256").digest(bodyText.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val canonical = listOf(deviceId, timestamp, nonce, method, path, bodyHash).joinToString("\n")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey = keyStore.getKey(DEVICE_KEY_ALIAS, null) as java.security.PrivateKey
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(canonical.toByteArray(Charsets.UTF_8))
        val signature = Base64.getEncoder().encodeToString(signer.sign())
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 12000; readTimeout = 12000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Device-Id", deviceId)
            setRequestProperty("X-Device-Timestamp", timestamp)
            setRequestProperty("X-Device-Nonce", nonce)
            setRequestProperty("X-Device-Signature", signature)
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json") }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(bodyText.toByteArray(Charsets.UTF_8)) }
            return readResponse(connection)
        } finally { connection.disconnect() }
    }
    private fun getOrCreateDeviceKeyPair(): KeyPair {
        val alias = DEVICE_KEY_ALIAS
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(alias)) {
            val certificate = keyStore.getCertificate(alias)
            val privateKey = keyStore.getKey(alias, null) as java.security.PrivateKey
            return KeyPair(certificate.publicKey, privateKey)
        }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        generator.initialize(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        )
        return generator.generateKeyPair()
    }

    private fun postJson(path: String, body: JSONObject): JSONObject {
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            return readResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun getJson(path: String): JSONObject {
        val connection = (URL("$GATEWAY_BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Accept", "application/json")
        }
        try {
            return readResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun readResponse(connection: HttpURLConnection): JSONObject {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val message = try { JSONObject(response).optString("error") } catch (_: Exception) { "" }
            throw IOException(message.ifBlank { "Server returned HTTP $code" })
        }
        return JSONObject(response)
    }

    private fun refreshStatus() {
        fun granted(permission: String) =
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        status.text = listOf(
            "Location: " + if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "granted" else "not granted",
            "Contacts: " + if (granted(Manifest.permission.READ_CONTACTS)) "granted" else "not granted",
            "Camera: " + if (granted(Manifest.permission.CAMERA)) "granted" else "not granted",
            "Microphone: " + if (granted(Manifest.permission.RECORD_AUDIO)) "granted" else "not granted",
            "Android version: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        ).joinToString("\n")
    }

    companion object {
        private const val GATEWAY_BASE_URL = "https://spi-tech-5c59.onrender.com"
        private const val DEVICE_KEY_ALIAS = "abbie_device_identity_v1"
        private const val PAIRED_DEVICE_ID = "paired_device_id"
        private const val REQUEST_LOCATION = 100
        private const val REQUEST_CONTACTS = 101
        private const val REQUEST_CAMERA = 102
        private const val REQUEST_MICROPHONE = 103
        private const val REQUEST_VOICE_INPUT = 104
        private const val REQUEST_WAKE_MICROPHONE = 105
        private const val REQUEST_CAPABILITY_PERMISSION = 106
    }
}
