package com.spitech.abbie

import com.spitech.abbie.ui.design.AbbieDesignSystem

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothDevice
import android.net.TrafficStats
import android.telephony.TelephonyManager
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
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.widget.Button
import android.app.NotificationManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.text.InputFilter
import android.text.InputType
import android.widget.ScrollView
import android.widget.SeekBar
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import org.json.JSONArray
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

internal fun normalizeAbbieSpeech(message: String): String =
    message.replace(Regex("(?i)spi[_\\s-]*tech"), "Spytech")

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var pairingStatus: TextView
    private lateinit var pairButton: Button
    private lateinit var deviceCommandStatus: TextView
    private lateinit var voiceStatus: TextView
    private lateinit var voiceTranscript: TextView
    private var voiceRecognizer: SpeechRecognizer? = null
    private var resumeHandsFreeAfterVoice = false
    private var selectedTab: String = "home"
    private var selectedTheme: String = "futuristic"
    private var lastRenderedTab: String = "home"
    private var homePortrait: AbbieLivePortraitView? = null
    private var voiceAura: AuraOrbView? = null
    private var voiceWaveform: AudioWaveformView? = null
    private var speechOutput: TextToSpeech? = null
    private var findPhoneRingtone: Ringtone? = null
    private var phoneVibrator: Vibrator? = null
    private var musicController: MediaController? = null
    private var musicResumeAttempted = false
    private var activeMusicSession: MediaController? = null
    @Volatile private var voiceChatInProgress = false
    private val voiceConversationHistory = mutableListOf<Pair<String, String>>()
    @Volatile private var commandPollInProgress = false
    private val commandPoll = object : Runnable { override fun run() { pollForCommands(); mainHandler.postDelayed(this, 8000) } }
    @Volatile private var pairingInProgress = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var liveBatteryGauge: ArcGaugeView? = null
    private var liveTemperatureGauge: ArcGaugeView? = null
    private var liveChargingGauge: ArcGaugeView? = null
    private var liveBatteryDetails: TextView? = null
    private var liveSpeedText: TextView? = null
    private var lastTrafficRx = TrafficStats.getTotalRxBytes()
    private var lastTrafficTx = TrafficStats.getTotalTxBytes()
    private var lastTrafficSampleAt = System.currentTimeMillis()
    private val liveMetricsPoll = object : Runnable {
        override fun run() { updateLiveMetrics(); mainHandler.postDelayed(this, 1000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedTab = getPreferences(MODE_PRIVATE).getString("abbie_selected_tab", "home") ?: "home"
        selectedTheme = getPreferences(MODE_PRIVATE).getString("abbie_theme", "futuristic") ?: "futuristic"
        speechOutput = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                speechOutput?.language = Locale.getDefault()
                speechOutput?.setAudioAttributes(AbbieAudio.attributes())
            }
        }
        AbbieHourlyScheduler.scheduleNext(this)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) render()
        mainHandler.removeCallbacks(liveMetricsPoll)
        lastTrafficRx = TrafficStats.getTotalRxBytes()
        lastTrafficTx = TrafficStats.getTotalTxBytes()
        lastTrafficSampleAt = System.currentTimeMillis()
        mainHandler.post(liveMetricsPoll)
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) startRemoteCommandService()
        if (getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)) startAlwaysListeningService()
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
        mainHandler.removeCallbacks(liveMetricsPoll)
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(commandPoll)
        mainHandler.removeCallbacks(liveMetricsPoll)
        worker.shutdownNow()
        stopFindMyPhone()
        try { voiceRecognizer?.cancel(); voiceRecognizer?.destroy() } catch (_: Exception) { }
        voiceRecognizer = null
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    private fun render() {
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        val page = ScrollView(this).apply {
            setBackgroundColor(uiColor("background"))
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
        }
        page.addView(root)

        fun card(parent: LinearLayout, padding: Int = 18): LinearLayout {
            val view = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 24f)
                elevation = dp(5).toFloat()
            }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(14)
            parent.addView(view, params)
            return view
        }
        fun heading(parent: LinearLayout, value: String, subtitle: String? = null) {
            parent.addView(TextView(this).apply {
                text = value
                textSize = 18f
                letterSpacing = .01f
                setTextColor(uiColor("text"))
                setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD), android.graphics.Typeface.BOLD)
            })
            if (subtitle != null) parent.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(uiColor("muted"))
                setPadding(0, dp(4), 0, dp(10))
            })
        }
        fun note(parent: LinearLayout, value: String, size: Float = 13f): TextView {
            return TextView(this).apply {
                text = value
                textSize = size
                setTextColor(uiColor("muted"))
                setLineSpacing(dp(3).toFloat(), 1f)
                parent.addView(this)
            }
        }
        fun tile(parent: LinearLayout, emoji: String, label: String, detail: String, action: () -> Unit) {
            val view = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(8), dp(13), dp(8), dp(13))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xD91A2340.toInt(), 0xC90D1428.toInt())
                ).apply {
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(1), uiColor("border"))
                }
                setOnClickListener { action() }
            }
            view.addView(AbbieIconView(this@MainActivity, label), LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(3)
            })
            view.addView(TextView(this).apply {
                text = label
                textSize = 12f
                gravity = android.view.Gravity.CENTER
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(5), 0, dp(2))
            })
            view.addView(TextView(this).apply {
                text = detail
                textSize = 10f
                gravity = android.view.Gravity.CENTER
                setTextColor(uiColor("muted"))
            })
            val params = LinearLayout.LayoutParams(0, -2, 1f)
            params.setMargins(dp(4), 0, dp(4), dp(4))
            parent.addView(view, params)
        }
        fun tileRow(parent: LinearLayout, items: List<Triple<String, String, String>>, actions: List<() -> Unit>) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            parent.addView(row)
            items.forEachIndexed { index, item ->
                tile(row, item.first, item.second, item.third, actions[index])
            }
        }
        fun sectionButton(parent: LinearLayout, label: String, action: () -> Unit) {
            parent.addView(actionButton(label, action), LinearLayout.LayoutParams(-1, dp(48)).apply {
                bottomMargin = dp(7)
            })
        }
        fun settingSwitch(parent: LinearLayout, title: String, description: String, checked: Boolean, onToggle: (Boolean) -> Unit): View {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(12), dp(2), dp(12))
                isFocusable = true
            }
            val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            copy.addView(TextView(this).apply {
                text = title
                textSize = 14f
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            copy.addView(TextView(this).apply {
                text = description
                textSize = 11f
                setTextColor(uiColor("muted"))
                setPadding(0, dp(3), dp(8), 0)
            })
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            var enabled = checked
            val control = TextView(this).apply {
                gravity = android.view.Gravity.CENTER
                textSize = 10f
                letterSpacing = .08f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(12), 0, dp(12), 0)
                minWidth = dp(62)
                minimumHeight = dp(36)
                isFocusable = true
                isClickable = true
                fun refreshState() {
                    text = if (enabled) getString(R.string.abbie_ui_88c2fffe) else getString(R.string.abbie_ui_122dd385)
                    setTextColor(if (enabled) 0xFFBDF5E2.toInt() else uiColor("muted"))
                    background = GradientDrawable().apply {
                        setColor(if (enabled) 0x332CA985 else uiColor("tile"))
                        cornerRadius = dp(18).toFloat()
                        setStroke(dp(1), if (enabled) 0xFF398F78.toInt() else uiColor("border"))
                    }
                    contentDescription = title + ", " + (if (enabled) "enabled" else "disabled") + ". Double tap to change."
                }
                refreshState()
                setOnClickListener {
                    enabled = !enabled
                    refreshState()
                    onToggle(enabled)
                }
            }
            row.addView(control, LinearLayout.LayoutParams(-2, dp(40)))
            row.setOnClickListener { control.performClick() }
            parent.addView(row)
            parent.addView(View(this).apply { setBackgroundColor(uiColor("border")) }, LinearLayout.LayoutParams(-1, dp(1)))
            return control
        }

        fun settingSlider(parent: LinearLayout, title: String, description: String, preferenceKey: String, defaultValue: Int) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(12), 0, dp(12))
            }
            val label = TextView(this).apply {
                text = getString(R.string.abbie_slider_value, title, getPreferences(MODE_PRIVATE).getInt(preferenceKey, defaultValue).coerceIn(0, 300))
                textSize = 14f
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            row.addView(label)
            row.addView(TextView(this).apply {
                text = description
                textSize = 11f
                setTextColor(uiColor("muted"))
                setPadding(0, dp(3), 0, dp(4))
            })
            val slider = SeekBar(this).apply {
                max = 300
                progress = getPreferences(MODE_PRIVATE).getInt(preferenceKey, defaultValue).coerceIn(0, 300)
                progressTintList = android.content.res.ColorStateList.valueOf(uiColor("accent"))
                thumbTintList = android.content.res.ColorStateList.valueOf(0xFFE8F8FF.toInt())
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF35415B.toInt())
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        label.text = getString(R.string.abbie_slider_value, title, value)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        val selected = (seekBar?.progress ?: defaultValue).coerceIn(0, 300)
                        getPreferences(MODE_PRIVATE).edit().putInt(preferenceKey, selected).apply()
                        AbbieAudio.applyMaximumSpeechStream(this@MainActivity)
                    }
                })
            }
            row.addView(slider, LinearLayout.LayoutParams(-1, dp(42)))
            parent.addView(row)
            parent.addView(View(this).apply { setBackgroundColor(uiColor("border")) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        fun accentPanel(parent: LinearLayout, content: LinearLayout.() -> Unit): LinearLayout {
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(20), dp(20), dp(20))
                background = AbbieDesignSystem.heroSurface(this@MainActivity, selectedTheme, 26f)
                elevation = dp(6).toFloat()
            }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(15)
            parent.addView(panel, params)
            panel.content()
            return panel
        }

        val tabs = linkedMapOf(
            "home" to "Home",
            "voice" to "Speaking",
            "music" to "Music",
            "battery" to "Dashboard",
            "data" to "Data",
            "network" to "Network",
            "phone" to "Phone",
            "files" to "Files",
            "security" to "Security",
            "connection" to "Spi_tech",
            "activity" to "Activity",
            "settings" to "Settings",
            "more" to "More"
        )
        if (!tabs.containsKey(selectedTab)) selectedTab = "home"
        val pages = linkedMapOf<String, LinearLayout>()
        tabs.keys.forEach { key ->
            pages[key] = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(15))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = getString(R.string.abbie_ui_81f38cf2)
            textSize = 29f
            setTextColor(uiColor("text"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        brand.addView(TextView(this).apply {
            text = getString(R.string.abbie_ui_a0b0678a)
            textSize = 9f
            letterSpacing = .18f
            setTextColor(uiColor("muted"))
        })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = getString(R.string.abbie_ui_f1017e0b)
            textSize = 9f
            letterSpacing = .10f
            setTextColor(uiColor("accent"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = AbbieDesignSystem.statusPill(this@MainActivity, selectedTheme)
        })
        root.addView(header)

        val home = pages["home"]!!
        val portraitScene = AbbieCinematicSceneView(this@MainActivity)
        val portrait = AbbieLivePortraitView(this@MainActivity)
        homePortrait = portrait
        portraitScene.addView(portrait, android.widget.FrameLayout.LayoutParams(dp(122), dp(152),
            android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(126)
        })
        home.addView(portraitScene, LinearLayout.LayoutParams(-1, dp(520)).apply {
            bottomMargin = dp(12)
        })
        home.addView(actionButton("🎙   TALK TO ABBIE") {
            selectedTab = "voice"
            getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
            render()
            startVoiceInput()
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(14) })

        val auraCard = card(home)
        heading(auraCard, "✧ Aura Controls", "These switches control the holograms in the Home scene.")
        val auraOptions = listOf(
            Triple("Left Hand", "Show the blue Earth hologram", "left-hand"),
            Triple("Right Hand", "Show the floating pink heart", "right-hand"),
            Triple("Heart Aura", "Show the small heart near her chest", "heart"),
            Triple("Ring Aura", "Show the animated neon energy rings", "rings"),
            Triple("Particles", "Show drifting light particles", "particles")
        )
        auraOptions.forEach { option ->
            val key = "abbie_aura_${option.third.replace('-', '_')}"
            val enabled = getPreferences(MODE_PRIVATE).getBoolean(key, true)
            portraitScene.setAuraEnabled(option.third, enabled)
            settingSwitch(auraCard, option.first, option.second, enabled) { value ->
                getPreferences(MODE_PRIVATE).edit().putBoolean(key, value).apply()
                portraitScene.setAuraEnabled(option.third, value)
            }
        }
        heading(card(home), "Your phone at a glance", "Live device tools and companion features.")
        val shortcuts = card(home)
        tileRow(shortcuts,
            listOf(Triple("🔋", "Battery", "Power & health"), Triple("📶", "Data", "Usage manager")),
            listOf({ selectedTab = "battery"; render() }, { selectedTab = "data"; render() }))
        tileRow(shortcuts,
            listOf(Triple("⌁", "Network", "Wi-Fi & Bluetooth"), Triple("📱", "Phone", "Phone tools")),
            listOf({ selectedTab = "network"; render() }, { selectedTab = "phone"; render() }))
        tileRow(shortcuts,
            listOf(Triple("🔐", "Security", "Lock screen"), Triple("☁", "Spi_tech", "Connection")),
            listOf({ selectedTab = "security"; render() }, { selectedTab = "connection"; render() }))
        tileRow(shortcuts,
            listOf(Triple("♫", "Music", "Now playing"), Triple("⚙", "Settings", "Personalise")),
            listOf({ selectedTab = "music"; render() }, { selectedTab = "settings"; render() }))
        tileRow(shortcuts,
            listOf(Triple("🎙", "Abbie", "Voice assistant"), Triple("▥", "Activity", "Phone status")),
            listOf({ selectedTab = "voice"; render() }, { selectedTab = "activity"; render() }))
        val homeAbout = card(home)
        heading(homeAbout, "Made to work with you")
        note(homeAbout, "Your voice-first companion for everyday help and phone controls, with a connection to Spi_tech. You stay in control of permissions and device access.")

        val voice = pages["voice"]!!
        val voiceHero = accentPanel(voice) {
            val orb = AuraOrbView(this@MainActivity)
            voiceAura = orb
            addView(orb, LinearLayout.LayoutParams(dp(132), dp(132)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            })
            val waveform = AudioWaveformView(this@MainActivity)
            voiceWaveform = waveform
            addView(waveform, LinearLayout.LayoutParams(-1, dp(42)).apply {
                topMargin = dp(2)
                bottomMargin = dp(8)
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_a9cbac3a)
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTextColor(0xFFEDE7FF.toInt())
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_489e4d65)
                textSize = 27f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(6))
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_81d69656)
                textSize = 12f
                setTextColor(0xFFF4EFFF.toInt())
            })
            addView(actionButton("🎙   START TALKING") { startVoiceInput() },
                LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
        }
        val voiceCard = card(voice)
        heading(voiceCard, "Conversation status")
        voiceStatus = note(voiceCard, "Ready when you are. Tap Start Talking and speak naturally.", 12f)
        heading(voiceCard, "What Abbie hears")
        voiceTranscript = TextView(this).apply {
            text = getString(R.string.abbie_ui_d15ec0f8)
            textSize = 16f
            setTextColor(uiColor("text"))
            setPadding(dp(14), dp(16), dp(14), dp(16))
            minHeight = dp(88)
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            background = GradientDrawable().apply {
                setColor(uiColor("tile"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), uiColor("border"))
            }
        }
        voiceCard.addView(voiceTranscript, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        settingSwitch(voiceCard, "Hands-free voice activation", "Keep Abbie listening for her name in the background. Uses Android speech recognition and may use battery; offline availability depends on the phone's speech service.", getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)) { enabled ->
            setAlwaysListeningEnabled(enabled)
        }
        settingSwitch(voiceCard, "Spoken notifications", "Abbie announces app names and notification types only. Message contents stay private.", getPreferences(MODE_PRIVATE).getBoolean("spoken_notifications_enabled", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("spoken_notifications_enabled", enabled).apply()
        }
        settingSwitch(voiceCard, "Calls and alarms", "Announce urgent call and alarm notifications immediately.", getPreferences(MODE_PRIVATE).getBoolean("notify_calls_alarms", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_calls_alarms", enabled).apply()
        }
        settingSwitch(voiceCard, "Messages and social apps", "Announce message and social notification types without reading previews.", getPreferences(MODE_PRIVATE).getBoolean("notify_messages_social", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_messages_social", enabled).apply()
        }
        settingSwitch(voiceCard, "Email and calendar", "Announce email and event reminder types.", getPreferences(MODE_PRIVATE).getBoolean("notify_email_events", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_email_events", enabled).apply()
        }
        settingSwitch(voiceCard, "System and other apps", "Announce system status, downloads, updates and other app notification types.", getPreferences(MODE_PRIVATE).getBoolean("notify_system_other", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_system_other", enabled).apply()
        }
        settingSwitch(voiceCard, "Hourly aura greetings", "Abbie speaks a fresh, personal greeting at the start of every hour.", getPreferences(MODE_PRIVATE).getBoolean("hourly_aura_enabled", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("hourly_aura_enabled", enabled).apply()
            if (enabled) AbbieHourlyScheduler.scheduleNext(this) else AbbieHourlyScheduler.cancel(this)
        }
        sectionButton(voiceCard, "Enable notification access") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        sectionButton(voiceCard, "Allow Abbie to stay active in the background") {
            val power = getSystemService(POWER_SERVICE) as android.os.PowerManager
            if (power.isIgnoringBatteryOptimizations(packageName)) speak("Background battery optimisation is already disabled for Abbie.")
            else startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        sectionButton(voiceCard, "Allow saved-contact calls") {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
            else speak("Contacts permission is already enabled.")
        }
        sectionButton(voiceCard, "Allow flashlight control") {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            else speak("Camera permission is already enabled.")
        }
        sectionButton(voiceCard, "Find my phone") {
            startFindMyPhone()
            voiceStatus.text = getString(R.string.abbie_ui_1094af25)
        }
        sectionButton(voiceCard, "Stop phone finder") {
            stopFindMyPhone()
            voiceStatus.text = getString(R.string.abbie_ui_702adcbc)
        }

        val music = pages["music"]!!
        accentPanel(music) {
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_fbcc4f05)
                textSize = 10f
                letterSpacing = .16f
                setTextColor(0xFFEDE7FF.toInt())
            })
            val artworkBackdrop = android.widget.ImageView(this@MainActivity).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                setImageResource(R.drawable.abbie_icon)
                alpha = 0.42f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRenderEffect(android.graphics.RenderEffect.createBlurEffect(24f, 24f, android.graphics.Shader.TileMode.CLAMP))
                }
            }
            val artwork = android.widget.ImageView(this@MainActivity).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                setImageResource(R.drawable.abbie_icon)
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setStroke(dp(1), 0x99D6EFFF.toInt())
                }
                clipToOutline = true
                elevation = dp(8).toFloat()
            }
            val artworkFrame = android.widget.FrameLayout(this@MainActivity).apply {
                background = GradientDrawable().apply { cornerRadius = dp(28).toFloat() }
                clipToOutline = true
                addView(artworkBackdrop, android.widget.FrameLayout.LayoutParams(-1, -1))
                addView(artwork, android.widget.FrameLayout.LayoutParams(dp(220), dp(220), android.view.Gravity.CENTER))
            }
            addView(artworkFrame, LinearLayout.LayoutParams(dp(260), dp(260)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
                bottomMargin = dp(12)
            })
            val title = TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_a0d11cdf)
                textSize = 22f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
            }
            addView(title)
            val artist = TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_647cf211)
                textSize = 13f
                setTextColor(0xFFEDE7FF.toInt())
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(5), 0, dp(12))
            }
            addView(artist)
            val seek = SeekBar(this@MainActivity).apply { max = 1; isEnabled = false }
            addView(seek, LinearLayout.LayoutParams(-1, dp(38)))
            val statusText = TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_e8740068)
                textSize = 11f
                setTextColor(0xFFEDE7FF.toInt())
                gravity = android.view.Gravity.CENTER
            }
            addView(statusText)
            val lyricsCard = card(music)
            heading(lyricsCard, "Lyrics")
            val lyrics = TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_cadfe506)
                textSize = 13f
                setTextColor(uiColor("muted"))
            }
            lyricsCard.addView(lyrics)
            fun refreshMusicSession() {
                try {
                    val manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
                    val sessions = manager.getActiveSessions(ComponentName(this@MainActivity, MusicSessionNotificationListener::class.java))
                    val controller = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
                    activeMusicSession = controller
                    if (controller == null) {
                        title.text = getString(R.string.abbie_ui_a0d11cdf)
                        artist.text = getString(R.string.abbie_ui_a3cd5759)
                        artwork.setImageResource(R.drawable.abbie_icon)
                        artworkBackdrop.setImageResource(R.drawable.abbie_icon)
                        statusText.text = getString(R.string.abbie_ui_c1d7013f)
                        seek.isEnabled = false
                        lyrics.text = getString(R.string.abbie_ui_41e3d2ca)
                        return
                    }
                    val metadata = controller.metadata
                    title.text = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: getString(R.string.abbie_ui_fb943d5a)
                    artist.text = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: getString(R.string.abbie_ui_4dee67f4)
                    val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                        ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    if (art != null) {
                        artwork.setImageBitmap(art)
                        artworkBackdrop.setImageBitmap(art)
                    } else {
                        artwork.setImageResource(R.drawable.abbie_icon)
                        artworkBackdrop.setImageResource(R.drawable.abbie_icon)
                    }
                    val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    seek.max = duration.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                    seek.progress = (controller.playbackState?.position ?: 0L).coerceIn(0L, seek.max.toLong()).toInt()
                    seek.isEnabled = duration > 0L
                    val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
                    statusText.text = if (playing) getString(R.string.abbie_ui_d5e1d215) else getString(R.string.abbie_ui_81ce496d)
                    lyrics.text = metadata?.getText(getString(R.string.abbie_ui_fc644cd1))?.toString()
                        ?.takeIf { it.isNotBlank() }?.take(4000) ?: "The current player has not supplied lyrics."
                } catch (_: SecurityException) {
                    activeMusicSession = null
                    statusText.text = getString(R.string.abbie_ui_f0ce2047)
                } catch (error: Exception) {
                    statusText.text = getString(R.string.abbie_music_session_error, error.message ?: getString(R.string.abbie_ui_e3e45123))
                }
            }
            val controls = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(12), 0, 0)
            }
            controls.addView(actionButton("⏮") {
                activeMusicSession?.transportControls?.skipToPrevious()
                statusText.text = getString(R.string.abbie_ui_3ead8dcf)
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(5) })
            controls.addView(actionButton("▶ / Ⅱ") {
                val controller = activeMusicSession
                if (controller == null) statusText.text = getString(R.string.abbie_ui_a037c919)
                else if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                    controller.transportControls.pause()
                    statusText.text = getString(R.string.abbie_ui_ef51f2a5)
                } else {
                    controller.transportControls.play()
                    statusText.text = getString(R.string.abbie_ui_54855783)
                }
                refreshMusicSession()
            }, LinearLayout.LayoutParams(0, dp(48), 1.4f).apply { leftMargin = dp(5); rightMargin = dp(5) })
            controls.addView(actionButton("⏭") {
                activeMusicSession?.transportControls?.skipToNext()
                statusText.text = getString(R.string.abbie_ui_7b48a50f)
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(5) })
            addView(controls)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    if (bar != null) activeMusicSession?.transportControls?.seekTo(bar.progress.toLong())
                }
            })
            sectionButton(music, "Refresh now playing") { refreshMusicSession() }
            sectionButton(music, "Open music app") {
                try { PhoneControlManager.openMusic(this@MainActivity) }
                catch (_: Exception) { statusText.text = getString(R.string.abbie_ui_84a31cad) }
            }
            sectionButton(music, "Enable music controls") {
                try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            sectionButton(lyricsCard, "Refresh lyrics") {
                val value = activeMusicSession?.metadata?.getText("android.media.metadata.LYRICS")?.toString()
                lyrics.text = value?.takeIf { it.isNotBlank() }?.take(4000) ?: getString(R.string.abbie_ui_cfbb0031)
            }
            refreshMusicSession()
        }

        val batteryPage = pages["battery"]!!
        val batterySnapshot = PhoneControlManager.batterySnapshot(this)
        val batteryGauge = ArcGaugeView(this, "BATTERY",
            if (batterySnapshot.percent >= 0) batterySnapshot.percent.toString() + "%" else "—",
            if (batterySnapshot.percent >= 0) batterySnapshot.percent / 100f else null,
            if (batterySnapshot.charging) "⚡ CHARGING" else "ON BATTERY", 0xFF72E7B4.toInt(), batterySnapshot.charging)
        val temperatureGauge = ArcGaugeView(this, "TEMPERATURE",
            batterySnapshot.temperatureC?.let { "%.1f°".format(it) } ?: "N/A",
            batterySnapshot.temperatureC?.let { (it / 60.0).toFloat().coerceIn(0f, 1f) },
            "BATTERY TEMP", 0xFFFFB45C.toInt())
        val chargingGauge = ArcGaugeView(this, "CHARGE POWER",
            batterySnapshot.chargingPowerW?.let { "%.1f W".format(it) } ?: "N/A",
            batterySnapshot.chargingPowerW?.let { (it / 30.0).toFloat().coerceIn(0f, 1f) },
            "BATTERY-SIDE EST.", 0xFF75C9FF.toInt(), batterySnapshot.charging)
        liveBatteryGauge = batteryGauge
        liveTemperatureGauge = temperatureGauge
        liveChargingGauge = chargingGauge
        val batteryPanel = accentPanel(batteryPage) {
            addView(batteryGauge, LinearLayout.LayoutParams(-1, dp(190)))
            val gauges = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            gauges.addView(temperatureGauge, LinearLayout.LayoutParams(0, dp(160), 1f))
            gauges.addView(chargingGauge, LinearLayout.LayoutParams(0, dp(160), 1f))
            addView(gauges)
        }
        val batteryInfo = card(batteryPage)
        heading(batteryInfo, "Battery details", "Live readings from Android")
        val batteryDetails = note(batteryInfo,
            "Temperature     " + (batterySnapshot.temperatureC?.toString() ?: "Unavailable") + " °C\n" +
            "Battery health   " + batterySnapshot.health + "\n" +
            "Charging state   " + (if (batterySnapshot.charging) "Charging" else "Not charging") + "\n" +
            "Voltage          " + (batterySnapshot.voltageMv?.let { it.toString() + " mV" } ?: "Unavailable") + "\n" +
            "Charge power     " + (batterySnapshot.chargingPowerW?.let { "%.2f W (battery-side estimate)".format(it) } ?: "Unavailable") + "\n" +
            "Thermal status   " + batterySnapshot.thermalStatus, 13f)
        liveBatteryDetails = batteryDetails
        sectionButton(batteryInfo, "↻  Refresh battery information") {
            val fresh = PhoneControlManager.batterySnapshot(this)
            batteryGauge.update(
                if (fresh.percent >= 0) fresh.percent.toString() + "%" else "—",
                if (fresh.percent >= 0) fresh.percent / 100f else null,
                if (fresh.charging) "⚡ CHARGING" else "ON BATTERY",
                fresh.charging)
            temperatureGauge.update(fresh.temperatureC?.let { "%.1f°".format(it) } ?: "N/A",
                fresh.temperatureC?.let { (it / 60.0).toFloat().coerceIn(0f, 1f) }, "BATTERY TEMP", false)
            chargingGauge.update(fresh.chargingPowerW?.let { "%.1f W".format(it) } ?: "N/A",
                fresh.chargingPowerW?.let { (it / 30.0).toFloat().coerceIn(0f, 1f) }, "BATTERY-SIDE EST.", fresh.charging)
            val percentLabel = if (fresh.percent >= 0) getString(R.string.abbie_percent_value, fresh.percent) else getString(R.string.abbie_battery_unknown)
            val temperatureLabel = fresh.temperatureC?.let { getString(R.string.abbie_temperature_value, it) } ?: getString(R.string.abbie_unavailable)
            val voltageLabel = fresh.voltageMv?.let { getString(R.string.abbie_voltage_value, it) } ?: getString(R.string.abbie_unavailable)
            val chargePowerLabel = fresh.chargingPowerW?.let { getString(R.string.abbie_charge_power_value, it) } ?: getString(R.string.abbie_unavailable)
            val chargingLabel = if (fresh.charging) getString(R.string.abbie_charging) else getString(R.string.abbie_not_charging)
            batteryDetails.text = getString(R.string.abbie_battery_details, percentLabel, temperatureLabel, fresh.health, chargingLabel, voltageLabel, chargePowerLabel, fresh.thermalStatus)
        }
        val batteryTip = card(batteryPage)
        heading(batteryTip, "Power information")
        note(batteryTip, "Battery health and temperature are reported by your phone. Android may limit which battery details third-party apps can read.")

        val dataPage = pages["data"]!!
        val dataIntro = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(12)) }
        dataPage.addView(dataIntro)
        dataIntro.addView(TextView(this).apply {
            text = getString(R.string.abbie_ui_4759b5f4)
            textSize = 28f
            setTextColor(uiColor("text"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        dataIntro.addView(TextView(this).apply {
            text = getString(R.string.abbie_ui_eeff2be3)
            textSize = 13f
            setTextColor(uiColor("muted"))
            setPadding(0, dp(4), 0, 0)
        })
        val dataHero = accentPanel(dataPage) {
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_4f68fb68)
                textSize = 11f
                letterSpacing = .12f
                setTextColor(0xFFEDE7FF.toInt())
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_64b2a9f)
                textSize = 25f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(8), 0, dp(2))
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.abbie_ui_428ade0a)
                textSize = 12f
                setTextColor(0xFFF4EFFF.toInt())
            })
        }
        val dataPeriod = card(dataPage)
        heading(dataPeriod, "Usage period", "Choose the period you want to inspect.")
        val periodRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dataPeriod.addView(periodRow)
        val usageResult = TextView(this).apply {
            text = if (PhoneControlManager.hasUsageAccess(this@MainActivity))
                "Select a period to load your data usage." else
                "Usage access is needed before Android can show mobile and Wi-Fi totals."
            textSize = 13f
            setTextColor(uiColor("muted"))
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        val usageCard = card(dataPage)
        heading(usageCard, "Usage overview", "Mobile data, Wi-Fi and app-by-app usage")
        usageCard.addView(usageResult)
        val monthlyCard = card(dataPage)
        heading(monthlyCard, "Monthly data usage", "Calendar-month totals · mobile vs Wi-Fi")
        val monthlyChart = MonthlyUsageChartView(this)
        monthlyCard.addView(monthlyChart, LinearLayout.LayoutParams(-1, dp(210)))
        val appUsageCard = card(dataPage)
        heading(appUsageCard, "App data usage", "Installed app icons and Android-reported network totals, including background traffic.")
        val appUsage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appUsage.addView(TextView(this).apply { text = getString(R.string.abbie_ui_6377aada); textSize = 12f; setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
        appUsageCard.addView(appUsage)
        fun showAppUsageMessage(message: String) {
            appUsage.removeAllViews()
            appUsage.addView(TextView(this).apply { text = message; textSize = 12f; setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))); setPadding(0, dp(8), 0, dp(8)) })
        }
        fun loadMonthlyUsage() {
            if (!PhoneControlManager.hasUsageAccess(this)) return
            worker.execute {
                val monthly = try { PhoneControlManager.monthlyNetworkUsage(this, 6) } catch (_: Exception) { emptyList() }
                mainHandler.post { monthlyChart.setData(monthly) }
            }
        }
        loadMonthlyUsage()
        fun loadUsage(days: Int) {
            if (!PhoneControlManager.hasUsageAccess(this)) {
                usageResult.text = getString(R.string.abbie_ui_841bba19)
                showAppUsageMessage("Waiting for Usage Access.")
                return
            }
            usageResult.text = getString(R.string.abbie_ui_64945ba8)
            showAppUsageMessage("Reading app usage…")
            worker.execute {
                val snapshot = try { PhoneControlManager.networkSnapshot(this, days, 40) } catch (_: Exception) { null }
                mainHandler.post {
                    if (snapshot == null) {
                        usageResult.text = getString(R.string.abbie_ui_5a7035b1)
                        showAppUsageMessage("No app usage data available.")
                    } else {
                        val mobile = PhoneControlManager.formatBytes(snapshot.mobileTotalBytes)
                        val wifi = PhoneControlManager.formatBytes(snapshot.wifiTotalBytes)
                        val total = PhoneControlManager.formatBytes((snapshot.mobileTotalBytes ?: 0L) + (snapshot.wifiTotalBytes ?: 0L))
                        usageResult.text = getString(R.string.abbie_usage_summary, snapshot.periodLabel, total, mobile, wifi)
                        val ranked = snapshot.apps.sortedByDescending { it.mobileBytes + it.wifiBytes }
                        appUsage.removeAllViews()
                        if (ranked.isEmpty()) showAppUsageMessage("No per-app usage was returned by Android.")
                        else ranked.forEachIndexed { index, app ->
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = android.view.Gravity.CENTER_VERTICAL
                                setPadding(0, dp(8), 0, dp(8))
                            }
                            val icon = android.widget.ImageView(this).apply {
                                setImageDrawable(try { packageManager.getApplicationIcon(app.packageName) } catch (_: Exception) { packageManager.defaultActivityIcon })
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            }
                            row.addView(icon, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) })
                            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                            details.addView(TextView(this).apply {
                                text = getString(R.string.abbie_app_rank, index + 1, app.label)
                                textSize = 14f
                                setTextColor(uiColor("text"))
                                setTypeface(null, android.graphics.Typeface.BOLD)
                            })
                            details.addView(TextView(this).apply {
                                text = getString(R.string.abbie_app_network_usage, PhoneControlManager.formatBytes(app.mobileBytes), PhoneControlManager.formatBytes(app.wifiBytes))
                                textSize = 11f
                                setTextColor(uiColor("muted"))
                            })
                            row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                            appUsage.addView(row)
                            if (index < ranked.lastIndex) appUsage.addView(View(this).apply { setBackgroundColor(uiColor("border")) }, LinearLayout.LayoutParams(-1, dp(1)))
                        }
                    }
                }
            }
        }
        var selectedPeriodDays = 30
        val periodChoices = mutableListOf<Pair<Int, TextView>>()
        fun stylePeriodChoices() {
            periodChoices.forEach { (days, chip) ->
                val selected = days == selectedPeriodDays
                chip.setTextColor(if (selected) uiColor("accent") else uiColor("muted"))
                chip.background = GradientDrawable().apply {
                    setColor(if (selected) uiColor("tile") else uiColor("surface"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), if (selected) uiColor("accent") else uiColor("border"))
                }
            }
        }
        listOf(1 to "24 hours", 7 to "7 days", 30 to "30 days").forEach { item ->
            val chip = TextView(this).apply {
                text = item.second
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(6), dp(10), dp(6), dp(10))
                setOnClickListener {
                    selectedPeriodDays = item.first
                    stylePeriodChoices()
                    loadUsage(item.first)
                }
            }
            periodChoices.add(item.first to chip)
            periodRow.addView(chip, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                setMargins(dp(3), dp(5), dp(3), dp(5))
            })
        }
        stylePeriodChoices()
        val accessCard = card(dataPage)
        heading(accessCard, "Data access")
        note(accessCard, "Android requires Usage Access permission to display network totals and per-app usage. The figures are system-reported and may be delayed.")
        settingSwitch(accessCard, "App and network usage access", "Required for monthly charts and per-app data totals",
            PhoneControlManager.hasUsageAccess(this)) { PhoneControlManager.openUsageSettings(this) }

        val network = pages["network"]!!
        heading(card(network), "Network & connections", "Live throughput, cellular radio type and nearby Bluetooth devices.")
        val speedCard = card(network)
        heading(speedCard, "Live internet speed", "One-second measurement from Android traffic counters")
        val speedText = note(speedCard, "Starting live download and upload monitoring…", 13f)
        liveSpeedText = speedText
        note(speedCard, "Updates automatically every second while Abbie is open. Device traffic-counter estimates may show 0 B/s when idle.")
        val wireless = card(network)
        heading(wireless, "Wireless controls", "Compact switches show the current device state. Android may ask you to confirm changes.")
        val wifiManager = applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        settingSwitch(wireless, "Wi-Fi", "Open Android controls to change Wi-Fi", wifiManager.isWifiEnabled) {
            try { PhoneControlManager.openWifiControls(this) } catch (_: Exception) {}
        }
        val bluetoothAdapterForSwitch = getSystemService(BluetoothManager::class.java)?.adapter
        settingSwitch(wireless, "Bluetooth", "Open Android controls to turn Bluetooth on or off", bluetoothAdapterForSwitch?.isEnabled == true) {
            if (it) {
                if (!PhoneControlManager.requestBluetoothOn(this)) PhoneControlManager.openBluetoothControls(this)
            } else PhoneControlManager.openBluetoothControls(this)
        }
        val mobileDataEnabled = try {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
                (getSystemService(TELEPHONY_SERVICE) as TelephonyManager).isDataEnabled
            else null
        } catch (_: Exception) { null }
        if (mobileDataEnabled != null) {
            settingSwitch(wireless, "Mobile data", "Android system controls the actual mobile-data switch", mobileDataEnabled) {
                try { PhoneControlManager.openMobileDataControls(this) } catch (_: Exception) {}
            }
        } else {
            note(wireless, "Mobile data status needs Phone permission. Use Android's mobile network settings to change it.")
            sectionButton(wireless, "Open mobile data settings") { try { PhoneControlManager.openMobileDataControls(this) } catch (_: Exception) {} }
        }
        val bluetoothCard = card(network)
        heading(bluetoothCard, "Bluetooth devices", "Paired devices are listed here. Android 10 often does not share accessory battery percentages.")
        val bluetoothList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        bluetoothCard.addView(bluetoothList)
        fun refreshBluetoothDevices() {
            bluetoothList.removeAllViews()
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) {
                bluetoothList.addView(TextView(this).apply { text = getString(R.string.abbie_ui_2f859992); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
            } else {
                val hasConnectPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                if (!hasConnectPermission) {
                    bluetoothList.addView(TextView(this).apply {
                        text = getString(R.string.abbie_ui_80422de8)
                        setTextColor(uiColor("muted"))
                    })
                    bluetoothList.addView(actionButton("Grant nearby devices access") {
                        requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH_CONNECT)
                    })
                    return
                }
                if (!adapter.isEnabled) {
                    bluetoothList.addView(TextView(this).apply { text = getString(R.string.abbie_ui_a90178d8); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
                    return
                }
                val paired = try { adapter.bondedDevices.orEmpty().toList().sortedBy { it.name ?: it.address } } catch (_: Exception) { emptyList() }
                if (paired.isEmpty()) bluetoothList.addView(TextView(this).apply { text = getString(R.string.abbie_ui_8fa82f20); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
                paired.forEach { device ->
                    bluetoothList.addView(TextView(this).apply {
                        text = getString(R.string.abbie_bluetooth_device, device.name ?: getString(R.string.abbie_ui_87f5d5eb), device.address)
                        textSize = 13f
                        setTextColor(uiColor("text"))
                        setPadding(0, dp(8), 0, dp(8))
                    })
                }
                listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP, BluetoothProfile.GATT).forEach { profile ->
                    try {
                        adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                            override fun onServiceConnected(profileType: Int, proxy: BluetoothProfile) {
                                try {
                                    proxy.connectedDevices.forEach { device ->
                                        bluetoothList.addView(TextView(this@MainActivity).apply {
                                            text = getString(R.string.abbie_bluetooth_profile,
                                                device.name ?: getString(R.string.abbie_ui_2611980d),
                                                device.address,
                                                when (profileType) {
                                                    BluetoothProfile.HEADSET -> getString(R.string.abbie_bluetooth_headset)
                                                    BluetoothProfile.A2DP -> getString(R.string.abbie_bluetooth_audio_streaming)
                                                    else -> getString(R.string.abbie_bluetooth_le_gatt)
                                                })
                                            textSize = 13f
                                            setTextColor(0xFF38A77D.toInt())
                                            setPadding(dp(4), dp(7), 0, dp(7))
                                        })
                                    }
                                } catch (_: SecurityException) { }
                                try { adapter.closeProfileProxy(profileType, proxy) } catch (_: Exception) { }
                            }
                            override fun onServiceDisconnected(profileType: Int) { }
                        }, profile)
                    } catch (_: Exception) { }
                }
            }
        }
        refreshBluetoothDevices()
        sectionButton(bluetoothCard, "Refresh paired devices") { refreshBluetoothDevices() }
        sectionButton(bluetoothCard, "Search nearby Bluetooth devices") {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter != null) {
                val requiredBluetoothPermissions = mutableListOf<String>()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                        requiredBluetoothPermissions.add(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                    if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                        requiredBluetoothPermissions.add(Manifest.permission.BLUETOOTH_SCAN)
                    }
                }
                if (requiredBluetoothPermissions.isNotEmpty()) {
                    bluetoothList.addView(TextView(this).apply {
                        text = getString(R.string.abbie_ui_d97777b2)
                        setTextColor(uiColor("muted"))
                    })
                    bluetoothList.addView(actionButton("Grant Bluetooth permissions") {
                        requestPermissions(requiredBluetoothPermissions.toTypedArray(), REQUEST_BLUETOOTH_SCAN)
                    })
                } else if (!adapter.isEnabled) {
                    bluetoothList.addView(TextView(this).apply { text = getString(R.string.abbie_ui_68fe1c83); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
                } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), REQUEST_LOCATION)
                } else {
                    try {
                        if (adapter.isDiscovering) adapter.cancelDiscovery()
                        lateinit var foundReceiver: BroadcastReceiver
                        foundReceiver = object : BroadcastReceiver() {
                            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                                when (intent?.action) {
                                    BluetoothDevice.ACTION_FOUND -> {
                                        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice ?: return
                                        val battery = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
                                        bluetoothList.addView(TextView(this@MainActivity).apply {
                                            text = getString(R.string.abbie_bluetooth_found_device,
                                                device.name ?: getString(R.string.abbie_ui_87f5d5eb),
                                                device.address,
                                                when (device.type) {
                                                    BluetoothDevice.DEVICE_TYPE_LE -> getString(R.string.abbie_bluetooth_le)
                                                    BluetoothDevice.DEVICE_TYPE_DUAL -> getString(R.string.abbie_bluetooth_dual)
                                                    BluetoothDevice.DEVICE_TYPE_CLASSIC -> getString(R.string.abbie_bluetooth_classic)
                                                    else -> getString(R.string.abbie_bluetooth_unknown)
                                                },
                                                when (device.bondState) {
                                                    BluetoothDevice.BOND_BONDED -> getString(R.string.abbie_bluetooth_paired)
                                                    BluetoothDevice.BOND_BONDING -> getString(R.string.abbie_bluetooth_pairing)
                                                    else -> getString(R.string.abbie_bluetooth_not_paired)
                                                },
                                                if (battery in 0..100) getString(R.string.abbie_percent_value, battery) else getString(R.string.abbie_bluetooth_battery_unknown))
                                            textSize = 12f
                                            setTextColor(uiColor("text"))
                                            setPadding(dp(4), dp(7), 0, dp(7))
                                        })
                                    }
                                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                                        bluetoothList.addView(TextView(this@MainActivity).apply { text = getString(R.string.abbie_ui_f636ed11); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
                                        try { unregisterReceiver(foundReceiver) } catch (_: Exception) { }
                                    }
                                }
                            }
                        }
                        val filter = android.content.IntentFilter().apply {
                            addAction(BluetoothDevice.ACTION_FOUND)
                            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                        }
                        registerReceiver(foundReceiver, filter)
                        val started = adapter.startDiscovery()
                        bluetoothList.addView(TextView(this).apply { text = if (started) getString(R.string.abbie_ui_8916b607) else getString(R.string.abbie_ui_acd6942); setTextColor(uiColor(getString(R.string.abbie_ui_13e3e9b7))) })
                    } catch (_: SecurityException) {
                        bluetoothList.addView(TextView(this).apply { text = getString(R.string.abbie_ui_3132f659); setTextColor(uiColor(getString(R.string.abbie_ui_1c6c9890))) })
                    }
                }
            }
        }
        val networkNote = card(network)
        heading(networkNote, "Android access limits")
        note(networkNote, "Live speed is based on device counters and can read zero when idle. Cellular type requires phone-state access. Bluetooth discovery requires location permission on Android 10; connected accessory battery levels are not universally exposed.")

        val files = pages["files"]!!
        heading(card(files), "Files & Music", "A dedicated file manager and music studio, separate from Phone tools.")
        val filesIntro = card(files)
        heading(filesIntro, "Your music, your way", "Browse selected folders, scan local songs, enjoy background playback, search lyrics and use genre sound profiles.")
        sectionButton(filesIntro, "♫  Open Files & Music") {
            startActivity(Intent(this, FileManagerActivity::class.java))
        }
        note(filesIntro, "Music playback runs in its own Android media service, so leaving this screen does not stop a playing track.")

        val phone = pages["phone"]!!
        heading(card(phone), "Phone tools", "Useful controls for your device.")
        val phoneTools = card(phone)
        tileRow(phoneTools,
            listOf(Triple("🔔", "Find phone", "Ring & vibrate"), Triple("☎", "Call", "Open dialer")),
            listOf(
                { startFindMyPhone(); voiceStatusOrStatus("Phone finder is ringing.") },
                { try { PhoneControlManager.dial(this, null) } catch (_: Exception) {} }
            ))
        sectionButton(phoneTools, "Stop ringing") { stopFindMyPhone(); voiceStatusOrStatus("Phone-finder alarm stopped.") }
        sectionButton(phoneTools, "Make a call") { try { PhoneControlManager.dial(this, null) } catch (_: Exception) {} }
        sectionButton(phoneTools, "Hang up call") {
            val message = PhoneControlManager.hangUpLimitation()
            voiceStatusOrStatus(message)
            speak("Android does not currently allow a normal app to hang up calls.")
        }
        val phoneNote = card(phone)
        heading(phoneNote, "Phone control limits")
        note(phoneNote, "Calling opens the Android dialer. Hanging up a call is restricted for ordinary apps unless Android grants a privileged phone role.")

        val security = pages["security"]!!
        heading(card(security), "Security & lock screen", "Your Android security stays in control.")
        val lock = card(security)
        val lockStatus = note(lock, "")
        fun refreshLock() {
            lockStatus.text = getString(
                R.string.abbie_lock_status,
                if (LockCredentialStore.hasCredential(this)) getString(R.string.abbie_ui_f86b4a85) else getString(R.string.abbie_ui_227cf099),
                if (LockCredentialStore.isAccessibilityEnabled(this)) getString(R.string.abbie_accessibility_enabled) else getString(R.string.abbie_accessibility_not_enabled),
                LockCredentialStore.lastResult(this)
            )
        }
        refreshLock()
        sectionButton(lock, "Set PIN / password securely") { showUnlockCredentialDialog(); refreshLock() }
        settingSwitch(lock, "Abbie accessibility", "Optional access for supported accessibility actions",
            LockCredentialStore.isAccessibilityEnabled(this)) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        }
        sectionButton(lock, "Request normal Android unlock") {
            PhoneControlManager.requestUnlock(this) { message -> lockStatus.text = message; speak(message); refreshLock() }
        }
        sectionButton(lock, "Clear saved unlock credential") { LockCredentialStore.clear(this); refreshLock() }
        val privacy = card(security)
        heading(privacy, "Privacy")
        note(privacy, "Your saved unlock credential is encrypted locally with Android Keystore. It is not sent to Spi_tech. Abbie cannot bypass your PIN, password or biometrics.")

        val connection = pages["connection"]!!
        heading(card(connection), "Spi_tech connection", "Connect this phone to your assistant network.")
        val pairing = card(connection)
        pairingStatus = note(pairing, "Checking pairing status…")
        pairButton = actionButton("Pair this phone") { beginPairing() }
        pairing.addView(pairButton, LinearLayout.LayoutParams(-1, dp(48)))
        deviceCommandStatus = note(pairing, "Phone status requests: waiting for pairing", 12f)
        sectionButton(pairing, "Check connection now") { pollForCommands() }
        val connectionInfo = card(connection)
        heading(connectionInfo, "Secure device link")
        note(connectionInfo, "Pairing creates a secure device identity. Spi_tech can request phone status and send supported remote controls while this phone is online. Sensitive actions remain owner-only.")
        val serverDashboard = card(connection)
        heading(serverDashboard, "Spi_tech live dashboard", "Server health and WhatsApp connection information.")
        val serverHealth = note(serverDashboard, "Waiting for server status…", 12f)
        fun refreshServerDashboard() {
            serverHealth.text = getString(R.string.abbie_ui_9e797fe)
            worker.execute {
                try {
                    val health = getJson("/health")
                    val uptime = health.optLong("uptimeSeconds", 0L).coerceAtLeast(0L)
                    val days = uptime / 86400L
                    val hours = (uptime % 86400L) / 3600L
                    val minutes = (uptime % 3600L) / 60L
                    val activityAt = health.optString("lastIncomingMessageAt").takeIf { it.isNotBlank() && it != "null" } ?: "No recent message recorded"
                    val message = "Server: " + health.optString("server", "unknown") +
                        "\nWhatsApp: " + health.optString("whatsapp", "unknown") +
                        "\nUptime: " + (if (days > 0) "${days}d " else "") + "${hours}h ${minutes}m" +
                        "\nRuntime errors: " + health.optInt("runtimeErrorCount", 0) +
                        "\nLast incoming activity: " + activityAt
                    mainHandler.post { serverHealth.text = message }
                } catch (error: Exception) {
                    mainHandler.post { serverHealth.text = getString(R.string.abbie_server_unavailable, error.message ?: getString(R.string.abbie_ui_22ce1fef)) }
                }
            }
        }
        sectionButton(serverDashboard, "Refresh server dashboard") { refreshServerDashboard() }
        refreshServerDashboard()

        val activity = pages["activity"]!!
        heading(card(activity), "Activity & permissions", "A transparent view of Abbie's current access.")
        val activityStatus = card(activity)
        heading(activityStatus, "Device and app status")
        status = note(activityStatus, "Refreshing device status…", 12f)
        val activityFeatures = card(activity)
        heading(activityFeatures, "Current capabilities")
        note(activityFeatures, "Offline “Hey Abbie” wake-word listening and local phone commands are available when enabled.\n\nSpoken notifications can announce WhatsApp, battery and network events when notification access is enabled.\n\nPhone finder can ring and vibrate this phone.\n\nNetwork and app data depend on Android Usage Access.\n\nSome phone controls open Android system settings for confirmation.")

        val settings = pages["settings"]!!
        val overlayCard = card(settings)
        heading(overlayCard, "Circular floating aura", "Compact circular dashboard: battery, mobile data since boot and cellular signal. Drag to move; long-press or choose a size below.")
        val overlayStatus = note(overlayCard, if (Settings.canDrawOverlays(this)) "Overlay permission: enabled" else "Overlay permission: off — Android requires you to enable it.")
        sectionButton(overlayCard, "Allow display over other apps") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { overlayStatus.text = getString(R.string.abbie_ui_a5682881) }
        }
        sectionButton(overlayCard, "Start three-hand aura dashboard") {
            if (!Settings.canDrawOverlays(this)) {
                overlayStatus.text = getString(R.string.abbie_ui_6e2f6e44)
                try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            } else {
                val intent = Intent(this, LiveMonitorOverlayService::class.java)
                startForegroundService(intent)
                overlayStatus.text = getString(R.string.abbie_ui_e2c0f47c)
            }
        }
        val auraPrefs = getSharedPreferences("floating_aura", MODE_PRIVATE)
        settingSwitch(overlayCard, "Battery indicator hand", "Show or hide the battery hand independently.", auraPrefs.getBoolean("show_battery_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_battery_hand", enabled).apply()
        }
        settingSwitch(overlayCard, "Mobile data indicator hand", "Show or hide the mobile-data hand independently.", auraPrefs.getBoolean("show_data_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_data_hand", enabled).apply()
        }
        settingSwitch(overlayCard, "Cellular signal indicator hand", "Show or hide the signal hand independently.", auraPrefs.getBoolean("show_signal_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_signal_hand", enabled).apply()
        }
        settingSwitch(overlayCard, "Holographic heart", "Show or hide the small neon heart accent.", auraPrefs.getBoolean("show_heart_aura", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_heart_aura", enabled).apply()
        }
        settingSwitch(overlayCard, "Orbit rings", "Show or hide the animated cyan and violet orbit.", auraPrefs.getBoolean("show_ring_aura", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_ring_aura", enabled).apply()
        }
        settingSwitch(overlayCard, "Floating particles", "Show or hide the subtle glowing particles.", auraPrefs.getBoolean("show_particles", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_particles", enabled).apply()
        }
        sectionButton(overlayCard, "Small · 92 dp") { setFloatingAuraSize(0, overlayStatus) }
        sectionButton(overlayCard, "Medium · 112 dp") { setFloatingAuraSize(1, overlayStatus) }
        sectionButton(overlayCard, "Large · 132 dp") { setFloatingAuraSize(2, overlayStatus) }
        sectionButton(overlayCard, "Stop aura dashboard") {
            startService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_STOP))
            overlayStatus.text = getString(R.string.abbie_ui_4d26f047)
        }
        val soundCard = card(settings)
        heading(soundCard, "Abbie's voice & loudness", "Boost target up to 300%. Actual loudness depends on the TTS engine and speaker hardware.")
        settingSlider(soundCard, "Abbie voice boost", "0–300% speech boost request for replies, hands-free responses and greetings.", AbbieAudio.VOICE_VOLUME, 200)
        settingSlider(soundCard, "Notification announcement boost", "0–300% speech boost request for spoken alerts.", AbbieAudio.NOTIFICATION_VOLUME, 200)
        sectionButton(soundCard, "Test Abbie's voice") {
            AbbieAudio.applyMaximumSpeechStream(this)
            speak("Hello! This is Abbie. Can you hear me clearly?")
        }

        val updateCard = card(settings)
        heading(updateCard, "Abbie app updates", "Check the authenticated Spi_tech release manifest. Downloads are verified by SHA-256 and this app's signing certificate; Android still asks you to confirm installation.")
        val updateStatus = note(updateCard, "Update status has not been checked yet.", 12f)
        var availableAbbieRelease: AbbieUpdateManager.Release? = null
        val installUpdate = actionButton("DOWNLOAD & INSTALL UPDATE") {
            val release = availableAbbieRelease
            if (release == null) updateStatus.text = getString(R.string.abbie_ui_10f49984)
            else {
                updateStatus.text = getString(R.string.abbie_update_downloading, release.version)
                AbbieUpdateManager.downloadAndInstall(this, release) { message ->
                    mainHandler.post { updateStatus.text = message }
                }
            }
        }.apply { visibility = View.GONE }
        sectionButton(updateCard, "Check for Abbie updates") {
            val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
                ?: getSharedPreferences("abbie_device_gateway", MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
            if (deviceId.isNullOrBlank()) {
                updateStatus.text = getString(R.string.abbie_ui_c3c85f72)
                installUpdate.visibility = View.GONE
            } else {
                updateStatus.text = getString(R.string.abbie_ui_dd96c994)
                worker.execute {
                    try {
                        val manifest = signedRequest("GET", "/api/device/app-update/latest", null, deviceId)
                        val version = manifest.optString("version")
                        val versionCode = manifest.optLong("versionCode", 0L)
                        val currentCode = AbbieUpdateManager.versionCode(packageManager.getPackageInfo(packageName, 0))
                        val release = if (versionCode > currentCode && manifest.optString("downloadUrl").startsWith("https://") &&
                            manifest.optString("sha256").matches(Regex("[a-fA-F0-9]{64}"))) {
                            AbbieUpdateManager.Release(version, manifest.optString("notes"), manifest.optString("downloadUrl"),
                                versionCode, manifest.optString("sha256"))
                        } else null
                        val installedVersion = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                        val message = if (release != null) getString(R.string.abbie_update_available, version, installedVersion)
                            else getString(R.string.abbie_update_up_to_date)
                        mainHandler.post {
                            availableAbbieRelease = release
                            updateStatus.text = release?.notes?.takeIf { it.isNotBlank() }?.let { getString(R.string.abbie_update_status_notes, message, it) } ?: message
                            installUpdate.visibility = if (release == null) View.GONE else View.VISIBLE
                        }
                    } catch (error: Exception) {
                        mainHandler.post {
                            availableAbbieRelease = null
                            installUpdate.visibility = View.GONE
                            updateStatus.text = getString(R.string.abbie_update_failed, error.message ?: getString(R.string.abbie_ui_64a2c62f))
                        }
                    }
                }
            }
        }
        updateCard.addView(installUpdate, LinearLayout.LayoutParams(-1, dp(48)))
        note(updateCard, "The owner must publish the APK URL, SHA-256, version and notes in the Spi_tech Render environment. APKs must use this app's signing key. Android requires your confirmation to install.")

        val notificationSettings = card(settings)
        heading(notificationSettings, "Notifications & greetings", "Choose what Abbie announces and when.")
        settingSwitch(notificationSettings, "Spoken notifications", "Announce app names and alert types only; never read message previews.",
            getPreferences(MODE_PRIVATE).getBoolean("spoken_notifications_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("spoken_notifications_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Calls and alarms", "Urgent call and alarm alerts.", getPreferences(MODE_PRIVATE).getBoolean("notify_calls_alarms", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_calls_alarms", it).apply()
        }
        settingSwitch(notificationSettings, "Messages and social apps", "Announce sender name when readable, plus notification type.", getPreferences(MODE_PRIVATE).getBoolean("notify_messages_social", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_messages_social", it).apply()
        }
        settingSwitch(notificationSettings, "Email and calendar", "Email and event reminder announcements.", getPreferences(MODE_PRIVATE).getBoolean("notify_email_events", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_email_events", it).apply()
        }
        settingSwitch(notificationSettings, "System and other apps", "System status, downloads and other app alerts.", getPreferences(MODE_PRIVATE).getBoolean("notify_system_other", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notify_system_other", it).apply()
        }
        settingSwitch(notificationSettings, "Hourly aura greetings", "A fresh greeting at the start of each hour.", getPreferences(MODE_PRIVATE).getBoolean("hourly_aura_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("hourly_aura_enabled", it).apply()
            if (it) AbbieHourlyScheduler.scheduleNext(this) else AbbieHourlyScheduler.cancel(this)
        }
        settingSwitch(notificationSettings, "Welcome after phone reboot", "Abbie greets you once after Android finishes booting.", getPreferences(MODE_PRIVATE).getBoolean(AbbieAudio.BOOT_WELCOME_ENABLED, true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean(AbbieAudio.BOOT_WELCOME_ENABLED, it).apply()
        }

        val backgroundSettings = card(settings)
        heading(backgroundSettings, "Background & hands-free")
        settingSwitch(backgroundSettings, "Hands-free voice activation", "Keep listening for Abbie when enabled; uses microphone and battery.", getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)) {
            setAlwaysListeningEnabled(it)
        }

        val themeCard = card(settings)
        heading(themeCard, "Personalise Abbie", "Choose the look you love.")
        listOf("futuristic" to "Electric cyan · violet", "professional" to "Aurora teal · cyan", "dark" to "Deep violet · blue", "samsung" to "Neon rose · purple").forEach { choice ->
            val selected = selectedTheme == choice.first
            val themeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    setColor(if (selected) uiColor("tile") else uiColor("surface"))
                    cornerRadius = dp(13).toFloat()
                    setStroke(dp(1), if (selected) uiColor("accent") else uiColor("border"))
                }
                setOnClickListener {
                    selectedTheme = choice.first
                    getPreferences(MODE_PRIVATE).edit().putString("abbie_theme", selectedTheme).apply()
                    render()
                }
            }
            themeRow.addView(TextView(this).apply {
                text = if (selected) getString(R.string.abbie_ui_4a35b7be) else getString(R.string.abbie_ui_4e35be0a)
                textSize = 18f
                setTextColor(uiColor("accent"))
                setPadding(0, 0, dp(12), 0)
            })
            themeRow.addView(TextView(this).apply {
                text = choice.second
                textSize = 13f
                setTextColor(uiColor("text"))
                setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            themeCard.addView(themeRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        val permissions = card(settings)
        heading(permissions, "Permissions & capabilities", "Abbie asks only when a feature needs access.")
        CapabilityRegistry.snapshot(this).forEach { capability ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            val state = when (capability.state) {
                CapabilityRegistry.State.GRANTED -> "Available"
                CapabilityRegistry.State.NEEDS_PERMISSION -> "Permission needed"
                CapabilityRegistry.State.SETTINGS_REQUIRED -> "Settings approval needed"
                CapabilityRegistry.State.NOT_IMPLEMENTED -> "Not available yet"
            }
            val capabilityHeader = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            capabilityHeader.addView(TextView(this).apply {
                text = getString(R.string.abbie_capability_header, capability.title, state)
                textSize = 14f
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(capabilityHeader)
            row.addView(TextView(this).apply {
                text = capability.description
                textSize = 12f
                setTextColor(uiColor("muted"))
                setPadding(0, dp(3), 0, dp(5))
            })
            if (capability.state != CapabilityRegistry.State.GRANTED && capability.state != CapabilityRegistry.State.NOT_IMPLEMENTED) {
                row.addView(actionButton(capability.actionLabel) { openCapability(capability) })
            }
            permissions.addView(row)
        }
        val about = card(settings)
        heading(about, "About Abbie")
        note(about, "Your personal assistant companion, connected to Spi_tech. Some controls depend on Android permissions and system restrictions. Abbie will be honest when a feature is not yet available.")

        val more = pages["more"]!!
        heading(card(more), "Explore Abbie", "All tools, settings and companion features in one place.")
        val moreTools = card(more)
        tileRow(moreTools,
            listOf(Triple("▥", "Data", "Usage & apps"), Triple("⌁", "Network", "Wi-Fi & Bluetooth")),
            listOf({ selectedTab = "data"; render() }, { selectedTab = "network"; render() }))
        tileRow(moreTools,
            listOf(Triple("▣", "Phone", "Calls & tools"), Triple("♫", "Files", "Music & storage")),
            listOf({ selectedTab = "phone"; render() }, { selectedTab = "files"; render() }))
        tileRow(moreTools,
            listOf(Triple("◇", "Security", "Lock screen"), Triple("◷", "Activity", "Access & status")),
            listOf({ selectedTab = "security"; render() }, { selectedTab = "activity"; render() }))
        tileRow(moreTools,
            listOf(Triple("⚙", "Settings", "Appearance & access"), Triple("☁", "Spi_tech", "Cloud connection")),
            listOf({ selectedTab = "settings"; render() }, { selectedTab = "connection"; render() }))
        note(card(more), "Some features require Android permissions or system approval. Features marked unavailable are not silently treated as working.")

        val tabOrder = tabs.keys.toList()
        val oldIndex = tabOrder.indexOf(lastRenderedTab).coerceAtLeast(0)
        val newIndex = tabOrder.indexOf(selectedTab).coerceAtLeast(0)
        val slideDirection = if (newIndex >= oldIndex) 1f else -1f
        root.addView(pages[selectedTab]!!)
        pages[selectedTab]!!.visibility = View.VISIBLE
        if (lastRenderedTab != selectedTab) {
            page.translationX = dp(28) * slideDirection
            page.alpha = 0.82f
            page.animate().translationX(0f).alpha(1f).setDuration(260L)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        lastRenderedTab = selectedTab
        val wideLayout = resources.configuration.screenWidthDp >= 600
        val shell = LinearLayout(this).apply {
            orientation = if (wideLayout) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(uiColor("background"))
        }
        fun isMoreDestination(): Boolean = selectedTab in setOf(
            "more", "data", "network", "phone", "files", "security", "activity", "battery", "voice"
        )
        fun navigationItem(key: String, label: String, glyph: String, rail: Boolean): View {
            val selected = when (key) {
                "more" -> if (rail) isMoreDestination() else selectedTab in setOf(
                    "more", "data", "network", "phone", "files", "security", "activity"
                )
                else -> selectedTab == key
            }
            return LinearLayout(this).apply {
                orientation = if (rail) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(if (rail) dp(12) else dp(3), dp(10), if (rail) dp(10) else dp(3), dp(10))
                background = GradientDrawable().apply {
                    setColor(if (selected) 0x332A8FB0 else Color.TRANSPARENT)
                    cornerRadius = dp(15).toFloat()
                    if (selected) setStroke(dp(1), uiColor("accent"))
                }
                addView(TextView(this@MainActivity).apply {
                    text = glyph
                    textSize = if (rail) 18f else 19f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(if (selected) uiColor("accent") else uiColor("muted"))
                }, if (rail) LinearLayout.LayoutParams(dp(28), dp(28)) else LinearLayout.LayoutParams(-2, -2))
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = if (rail) 12f else 10f
                    gravity = android.view.Gravity.CENTER
                    setPadding(if (rail) dp(10) else 0, if (rail) 0 else dp(3), 0, 0)
                    setTextColor(if (selected) uiColor("text") else uiColor("muted"))
                    setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                }, if (rail) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2))
                setOnClickListener {
                    selectedTab = key
                    getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
                    render()
                }
                contentDescription = label
                isFocusable = true
                isClickable = true
            }
        }
        if (wideLayout) {
            val rail = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(18), dp(10), dp(18))
                background = GradientDrawable().apply {
                    setColor(0xE90B1020.toInt())
                    setStroke(dp(1), 0x664C5C7D)
                }
            }
            rail.addView(TextView(this).apply {
                text = getString(R.string.abbie_ui_c40bf6cc)
                textSize = 24f
                gravity = android.view.Gravity.CENTER
                setTextColor(uiColor("accent"))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(8), 0, dp(24))
            }, LinearLayout.LayoutParams(-1, -2))
            listOf(
                Triple("home", "Home", "⌂"),
                Triple("music", "Music", "♫"),
                Triple("connection", "Spi_tech", "⌁"),
                Triple("settings", "Settings", "⚙"),
                Triple("more", "More", "⊞")
            ).forEach { item ->
                rail.addView(navigationItem(item.first, item.second, item.third, true),
                    LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })
            }
            shell.addView(rail, LinearLayout.LayoutParams(dp(178), -1))
            val mainColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(uiColor("background"))
            }
            val topNav = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 18f)
                elevation = dp(8).toFloat()
            }
            listOf(
                Triple("home", "Home", "⌂"),
                Triple("voice", "Speaking", "◉"),
                Triple("music", "Music", "♫"),
                Triple("battery", "Dashboard", "▦"),
                Triple("more", "Apps", "⊞")
            ).forEach { item ->
                topNav.addView(navigationItem(item.first, item.second, item.third, false),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            mainColumn.addView(topNav, LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(14)
                rightMargin = dp(14)
                topMargin = dp(10)
                bottomMargin = dp(4)
            })
            mainColumn.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            shell.addView(mainColumn, LinearLayout.LayoutParams(0, -1, 1f))
        } else {
            shell.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            val nav = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(6), dp(7), dp(6), dp(7))
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 22f)
                elevation = dp(12).toFloat()
            }
            listOf(
                Triple("home", "Home", "⌂"),
                Triple("voice", "Speaking", "◉"),
                Triple("music", "Music", "♫"),
                Triple("battery", "Dashboard", "▦"),
                Triple("more", "Apps", "⊞")
            ).forEach { item ->
                nav.addView(navigationItem(item.first, item.second, item.third, false),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
            shell.addView(nav, LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(10)
                rightMargin = dp(10)
                bottomMargin = dp(8)
                topMargin = dp(4)
            })
        }
        setContentView(shell)
        refreshStatus()
        val pairedId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
        pairingStatus.text = if (pairedId == null) getString(R.string.abbie_ui_ff7761cf) else getString(R.string.abbie_phone_paired, pairedId)
        pairButton.isEnabled = pairedId == null
    }

    private fun voiceStatusOrStatus(message: String) {
        if (::voiceStatus.isInitialized) voiceStatus.text = message
        if (::status.isInitialized && selectedTab == "activity") status.text = message
    }

    private fun sectionCard(root: LinearLayout, title: String, description: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val density = resources.displayMetrics.density
            setPadding((22 * density).toInt(), (20 * density).toInt(), (22 * density).toInt(), (20 * density).toInt())
            background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 22f)
            elevation = 5f * density
        }
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = 18
        root.addView(card, params)
        card.addView(TextView(this).apply {
            text = title
            textSize = 19f
            setTextColor(uiColor("text"))
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = description
            textSize = 13f
            setTextColor(uiColor("muted"))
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
                    voiceStatus.text = getString(R.string.abbie_ui_ab255dc6)
                } else {
                    try {
                        LockCredentialStore.save(this, value)
                        voiceStatus.text = getString(R.string.abbie_ui_ce5e2e92)
                        speak("Your unlock credential is saved securely on this phone.")
                    } catch (error: Exception) {
                        voiceStatus.text = getString(R.string.abbie_save_credential_error, error.message ?: getString(R.string.abbie_keystore_error))
                    }
                }
            }
            .show()
    }

    private fun setAlwaysListeningEnabled(enabled: Boolean) {
        val prefs = getPreferences(MODE_PRIVATE)
        if (!enabled) {
            prefs.edit().putBoolean("always_listening_enabled", false).apply()
            stopService(Intent(this, AlwaysListeningService::class.java))
            if (::voiceStatus.isInitialized) voiceStatus.text = getString(R.string.abbie_ui_e1b8ea5e)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_ALWAYS_LISTENING)
            if (::voiceStatus.isInitialized) voiceStatus.text = getString(R.string.abbie_ui_7480ad99)
            return
        }
        prefs.edit().putBoolean("always_listening_enabled", true).apply()
        startAlwaysListeningService()
    }

    private fun setFloatingAuraSize(mode: Int, statusView: TextView) {
        if (!Settings.canDrawOverlays(this)) {
            statusView.text = getString(R.string.abbie_ui_4611adc)
            return
        }
        val command = Intent(this, LiveMonitorOverlayService::class.java)
            .setAction(LiveMonitorOverlayService.ACTION_SET_SIZE)
            .putExtra(LiveMonitorOverlayService.EXTRA_SIZE_MODE, mode)
        try {
            startForegroundService(command)
            statusView.text = getString(R.string.abbie_ui_e1f1f56a)
        } catch (_: Exception) {
            statusView.text = getString(R.string.abbie_ui_b44b08ba)
        }
    }

    private fun startAlwaysListeningService() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val service = Intent(this, AlwaysListeningService::class.java).setAction(AlwaysListeningService.ACTION_START)
        try {
            startForegroundService(service)
            if (::voiceStatus.isInitialized) voiceStatus.text = getString(R.string.abbie_ui_2ac700b5)
        } catch (error: Exception) {
            if (::voiceStatus.isInitialized) voiceStatus.text = getString(R.string.abbie_voice_start_error, error.message ?: getString(R.string.abbie_system_restriction))
        }
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            voiceStatus.text = getString(R.string.abbie_ui_6cc574c4)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus.text = getString(R.string.abbie_ui_921cc194)
            voiceTranscript.text = getString(R.string.abbie_ui_f050127e)
            return
        }
        homePortrait?.setMood("listening")
        voiceAura?.setState("listening")
        voiceWaveform?.setListening(true)
        resumeHandsFreeAfterVoice = getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)
        if (resumeHandsFreeAfterVoice) stopService(Intent(this, AlwaysListeningService::class.java))
        try {
            voiceRecognizer?.cancel()
            voiceRecognizer?.destroy()
            voiceRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        voiceStatus.text = getString(R.string.abbie_ui_f788bff3)
                        voiceTranscript.text = getString(R.string.abbie_ui_1db985f9)
                    }
                    override fun onBeginningOfSpeech() {
                        voiceStatus.text = getString(R.string.abbie_ui_35de267d)
                        voiceTranscript.text = getString(R.string.abbie_ui_c7b03301)
                    }
                    override fun onRmsChanged(rmsdB: Float) { voiceWaveform?.setRmsLevel(rmsdB) }
                    override fun onBufferReceived(buffer: ByteArray?) { }
                    override fun onEndOfSpeech() {
                        voiceStatus.text = getString(R.string.abbie_ui_4f685e48)
                        homePortrait?.setMood("thinking")
                        voiceAura?.setState("thinking")
                    }
                    override fun onError(error: Int) {
                        val message = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I couldn't hear you clearly. Please try again."
                            SpeechRecognizer.ERROR_AUDIO -> "The microphone had a problem. Check that it isn't being used by another app."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed before I can listen."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition couldn't connect. Check your internet or try again."
                            else -> "Listening stopped unexpectedly. Tap Start Talking to try again."
                        }
                        voiceStatus.text = message
                        homePortrait?.setMood("idle")
                        voiceAura?.setState("idle")
                        if (voiceTranscript.text.toString().startsWith("Listening")) voiceTranscript.text = message
                        finishVoiceCapture()
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (spoken.isBlank()) {
                            voiceStatus.text = getString(R.string.abbie_ui_7eb3d4a6)
                            voiceTranscript.text = getString(R.string.abbie_ui_3ddad116)
                        } else {
                            voiceTranscript.text = spoken
                            voiceStatus.text = getString(R.string.abbie_ui_ea34ec81)
                            homePortrait?.setMood("thinking")
                            voiceAura?.setState("thinking")
                            handleVoiceCommand(spoken)
                        }
                        finishVoiceCapture()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (partial.isNotBlank()) {
                            voiceTranscript.text = partial
                            voiceStatus.text = getString(R.string.abbie_ui_35de267d)
                        }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) { }
                })
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }
            voiceStatus.text = getString(R.string.abbie_ui_f788bff3)
            voiceTranscript.text = getString(R.string.abbie_ui_ea869002)
            voiceRecognizer?.startListening(request)
        } catch (error: Exception) {
            voiceStatus.text = getString(R.string.abbie_voice_listen_error, error.message ?: getString(R.string.abbie_speech_service_error))
            voiceTranscript.text = getString(R.string.abbie_ui_937f09d8)
            finishVoiceCapture()
        }
    }

    private fun finishVoiceCapture() {
        voiceWaveform?.setListening(false)
        try { voiceRecognizer?.cancel(); voiceRecognizer?.destroy() } catch (_: Exception) { }
        voiceRecognizer = null
        if (resumeHandsFreeAfterVoice) {
            resumeHandsFreeAfterVoice = false
            mainHandler.postDelayed({ startAlwaysListeningService() }, 3500L)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VOICE_INPUT) return
        if (resultCode != RESULT_OK) {
            voiceStatus.text = getString(R.string.abbie_ui_75419252)
            return
        }
        val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (spoken.isBlank()) {
            voiceStatus.text = getString(R.string.abbie_ui_fe74b10c)
            return
        }
        voiceStatus.text = getString(R.string.abbie_you_said, spoken)
        handleVoiceCommand(spoken)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceInput()
        } else if (requestCode == REQUEST_MICROPHONE) {
            voiceStatus.text = getString(R.string.abbie_ui_af234a77)
        } else if (requestCode == REQUEST_ALWAYS_LISTENING) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("always_listening_enabled", true).apply()
                startAlwaysListeningService()
            } else {
                getPreferences(MODE_PRIVATE).edit().putBoolean("always_listening_enabled", false).apply()
                voiceStatus.text = getString(R.string.abbie_ui_20ef4805)
            }
            render()
        } else if (requestCode == REQUEST_CAPABILITY_PERMISSION ||
            requestCode == REQUEST_BLUETOOTH_CONNECT ||
            requestCode == REQUEST_BLUETOOTH_SCAN) {
            render()
        }
    }

    private fun handleVoiceCommand(spoken: String) {
        val command = spoken.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .removePrefix("abbie ").trim()
        when {
            command == "help" || command == "what can you do" -> {
                val reply = "I can call saved contacts through the dialer, open apps, use the flashlight and camera, set alarms and timers, check battery, tell the time and date, control music and volume, find your phone, lock the screen, and open network settings."
                voiceStatus.text = reply
                speak(reply)
            }
            command.startsWith("text ") || command.startsWith("sms ") -> {
                val originalRequest = spoken.trim().replace(Regex("(?i)^abbie\\s+"), "")
                val match = Regex("^(?:text|sms) (?:message )?to (.+?) saying (.+)$", RegexOption.IGNORE_CASE).find(originalRequest)
                if (match == null) {
                    val reply = "Say: text Nasif saying I'll be there soon."
                    voiceStatus.text = reply
                    speak(reply)
                } else if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
                    voiceStatus.text = getString(R.string.abbie_ui_4617e78)
                } else {
                    val result = PhoneActionExecutor.execute(this, "compose_sms", match.groupValues[1] + "||" + match.groupValues[2])
                    voiceStatus.text = result.second
                    speak(result.second)
                }
            }
            command.startsWith("call ") -> {
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
                    voiceStatus.text = getString(R.string.abbie_ui_98b5fa41)
                } else {
                    val result = PhoneActionExecutor.execute(this, "call_contact", command.removePrefix("call ").trim())
                    voiceStatus.text = result.second
                    speak(result.second)
                }
            }
            command.startsWith("open app ") -> {
                val result = PhoneActionExecutor.execute(this, "open_app", command.removePrefix("open app ").trim())
                voiceStatus.text = result.second
                speak(result.second)
            }
            command.startsWith("open ") && command.removePrefix("open ").isNotBlank() &&
                !command.contains("settings") && !command.contains("music") &&
                !command.contains("wifi") && !command.contains("bluetooth") && !command.contains("camera") -> {
                val result = PhoneActionExecutor.execute(this, "open_app", command.removePrefix("open ").trim())
                voiceStatus.text = result.second
                speak(result.second)
            }
            command.contains("flashlight on") || command.contains("torch on") || command == "turn on the light" ||
                command.contains("flashlight off") || command.contains("torch off") || command == "turn off the light" -> {
                if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
                    voiceStatus.text = getString(R.string.abbie_ui_e64b043d)
                } else {
                    val enabled = command.contains("on") || command.contains("turn on")
                    val result = PhoneActionExecutor.execute(this, if (enabled) "flashlight_on" else "flashlight_off")
                    voiceStatus.text = result.second
                    speak(result.second)
                }
            }
            command.startsWith("set alarm") || command.startsWith("alarm for") -> {
                val result = PhoneActionExecutor.execute(this, "set_alarm", command)
                voiceStatus.text = result.second
                speak(result.second)
            }
            command.startsWith("set timer") || command.startsWith("timer for") -> {
                val result = PhoneActionExecutor.execute(this, "set_timer", command)
                voiceStatus.text = result.second
                speak(result.second)
            }
            command.contains("battery status") || command == "battery" || command.contains("how much battery") -> {
                val battery = PhoneControlManager.batterySnapshot(this)
                val reply = if (battery.percent >= 0) "Battery is at " + battery.percent + " percent. " +
                    (if (battery.charging) "I'm charging." else "I'm running on battery.") else "I can't read the battery level right now."
                voiceStatus.text = reply
                speak(reply)
            }
            command == "what time is it" || command == "time" -> {
                val reply = "It's " + java.text.SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date()) + "."
                voiceStatus.text = reply
                speak(reply)
            }
            command == "what is the date" || command == "date" || command == "what day is it" -> {
                val reply = java.text.SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(java.util.Date())
                voiceStatus.text = reply
                speak(reply)
            }
            command.contains("lock phone") || command == "lock" || command.contains("lock my phone") -> {
                val ok = LockScreenAccessibilityService.lockNow()
                val reply = if (ok) "Phone locked." else "Please enable Abbie's Accessibility service to lock the screen."
                voiceStatus.text = reply
                speak(reply)
            }
            command.contains("unlock phone") || command == "unlock" -> {
                PhoneControlManager.requestUnlock(this) { reply -> voiceStatus.text = reply; speak(reply) }
            }
            command.contains("volume up") || command.contains("increase volume") || command.contains("turn it up") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                voiceStatus.text = getString(R.string.abbie_ui_28cc6d42)
                speak("Volume up.")
            }
            command.contains("volume down") || command.contains("decrease volume") || command.contains("turn it down") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                voiceStatus.text = getString(R.string.abbie_ui_41edb2b9)
                speak("Volume down.")
            }
            command == "mute" || command.contains("mute sound") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, android.media.AudioManager.FLAG_SHOW_UI)
                voiceStatus.text = getString(R.string.abbie_ui_968ec13a)
                speak("Muted.")
            }
            command == "unmute" || command.contains("restore sound") -> {
                val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, android.media.AudioManager.FLAG_SHOW_UI)
                voiceStatus.text = getString(R.string.abbie_ui_a4c8c858)
                speak("Sound restored.")
            }
            command.contains("open settings") || command == "settings" -> {
                startActivity(Intent(Settings.ACTION_SETTINGS))
                voiceStatus.text = getString(R.string.abbie_ui_cdabf1e2)
                speak("Opening settings.")
            }
            command.contains("open music") || command == "music" -> {
                try { PhoneControlManager.openMusic(this); voiceStatus.text = getString(R.string.abbie_ui_9ae353fe); speak(getString(R.string.abbie_ui_9ae353fe)) }
                catch (_: Exception) { speak("I couldn't find a music player.") }
            }
            command.contains("open camera") || command == "camera" -> {
                val result = PhoneActionExecutor.execute(this, "open_camera")
                voiceStatus.text = result.second
                speak(result.second)
            }
            command.contains("play music") || command == "music" || command == "play" -> controlMusic("play")
            command.contains("pause music") || command == "pause" -> controlMusic("pause")
            command.contains("next song") || command.contains("next track") || command == "next" -> controlMusic("next")
            command.contains("repeat") -> controlMusic("repeat")
            command.contains("preview") || command.contains("what is playing") || command.contains("current song") -> controlMusic("preview")
            command.contains("turn on wifi") || command.contains("open wifi") || command == "wifi" -> {
                try {
                    PhoneControlManager.openWifiControls(this)
                    voiceStatus.text = getString(R.string.abbie_ui_61cdd982)
                    speak("Opening Wi-Fi controls.")
                } catch (_: Exception) { speak("I couldn't open Wi-Fi settings.") }
            }
            command.contains("turn on bluetooth") || command.contains("enable bluetooth") -> {
                if (PhoneControlManager.requestBluetoothOn(this)) {
                    voiceStatus.text = getString(R.string.abbie_ui_80af82b3)
                    speak("Please confirm Bluetooth.")
                } else {
                    PhoneControlManager.openBluetoothControls(this)
                    speak("Opening Bluetooth settings.")
                }
            }
            command.contains("turn off bluetooth") || command.contains("disable bluetooth") -> {
                PhoneControlManager.openBluetoothControls(this)
                voiceStatus.text = getString(R.string.abbie_ui_5ab0976d)
                speak("Opening Bluetooth settings.")
            }
            command.contains("mobile data") || command.contains("cellular data") -> {
                PhoneControlManager.openMobileDataControls(this)
                voiceStatus.text = getString(R.string.abbie_ui_2805930e)
                speak("Opening mobile network settings.")
            }
            command.contains("where is my phone") || command.contains("find my phone") || command.contains("ring my phone") || command == "phone" -> {
                voiceStatus.text = getString(R.string.abbie_ui_e4b90b87)
                speak("I'm right here. Your phone is ringing.")
                startFindMyPhone()
            }
            command == "stop" || command.contains("stop ringing") || command.contains("i found it") || command.contains("quiet") -> {
                stopFindMyPhone()
                voiceStatus.text = getString(R.string.abbie_ui_702adcbc)
                speak("Okay, I've stopped.")
            }
            command.contains("hello") || command.contains("hi abbie") -> {
                voiceStatus.text = getString(R.string.abbie_abbie_heard, spoken)
                speak("Hey! I'm here. What do you need?")
            }
            else -> requestAssistantConversation(spoken)
        }
    }

    private fun requestAssistantConversation(spoken: String) {
        if (voiceChatInProgress) {
            voiceStatus.text = getString(R.string.abbie_ui_57f51930)
            speak("One moment, I'm still answering your last message.")
            return
        }
        val deviceId = getSharedPreferences("abbie_device_gateway", MODE_PRIVATE)
            .getString(PAIRED_DEVICE_ID, null)
            ?: getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
        if (deviceId.isNullOrBlank()) {
            val reply = "I can chat with you online after this phone is securely paired with Spi_tech. Local phone commands still work."
            voiceStatus.text = reply
            speak(reply)
            return
        }

        voiceChatInProgress = true
        voiceConversationHistory.add("user" to spoken.take(1200))
        while (voiceConversationHistory.size > 8) voiceConversationHistory.removeAt(0)
        val messages = JSONArray()
        voiceConversationHistory.forEach { (role, text) ->
            messages.put(JSONObject().put("role", role).put("text", text))
        }
        voiceStatus.text = getString(R.string.abbie_ui_fa41d121)
        voiceTranscript.text = spoken
        worker.execute {
            try {
                val response = signedRequest(
                    "POST",
                    "/api/device/assistant/chat",
                    JSONObject().put("messages", messages),
                    deviceId
                )
                val reply = response.optString("reply").trim()
                if (reply.isBlank()) throw IOException("Abbie returned an empty reply.")
                voiceConversationHistory.add("assistant" to reply.take(2000))
                while (voiceConversationHistory.size > 8) voiceConversationHistory.removeAt(0)
                mainHandler.post {
                    voiceChatInProgress = false
                    if (::voiceStatus.isInitialized) voiceStatus.text = reply
                    speak(reply)
                }
            } catch (error: Exception) {
                val message = when {
                    error.message?.contains("HTTP 401") == true -> "This phone's secure pairing needs to be renewed in Spi_tech."
                    error.message?.contains("HTTP 429") == true -> "One moment, let me finish processing the last message."
                    else -> "I couldn't reach my conversation service. Check the internet connection and try again."
                }
                mainHandler.post {
                    voiceChatInProgress = false
                    if (::voiceStatus.isInitialized) voiceStatus.text = message
                    speak(message)
                }
            }
        }
    }

    private fun controlMusic(command: String) {
        try {
            val manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val sessions = manager.getActiveSessions(ComponentName(this, MusicSessionNotificationListener::class.java))
            val controller = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull()
            if (controller == null) {
                if (command == "play" && !musicResumeAttempted) {
                    try {
                        musicResumeAttempted = true
                        PhoneControlManager.openMusic(this)
                        voiceStatus.text = getString(R.string.abbie_ui_43bad884)
                        mainHandler.postDelayed({
                            musicResumeAttempted = false
                            controlMusic("play")
                        }, 1400)
                        return
                    } catch (_: Exception) { musicResumeAttempted = false }
                }
                voiceStatus.text = getString(R.string.abbie_ui_a8235328)
                speak("I cannot see an active music player yet.")
                return
            }
            when (command) {
                "play" -> controller.transportControls.play()
                "pause" -> controller.transportControls.pause()
                "next" -> controller.transportControls.skipToNext()
                "repeat" -> controller.transportControls.sendCustomAction("android.media.action.SET_REPEAT_MODE",
                    android.os.Bundle().apply { putInt("android.media.extra.REPEAT_MODE", 2) })
                "preview" -> {
                    val title = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown track"
                    val artist = controller.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    voiceStatus.text = if (artist.isNullOrBlank()) title else getString(R.string.abbie_music_preview_artist, title, artist)
                    speak("Now playing " + title)
                    return
                }
            }
            voiceStatus.text = if (command == getString(R.string.abbie_ui_d99ba82a)) getString(R.string.abbie_ui_b206af3e) else getString(R.string.abbie_music_command_sent, command)
            speak(when (command) { "play" -> "Playing."; "pause" -> "Paused."; "next" -> "Next track."; else -> "I sent the repeat request. Your player may not support it." })
        } catch (_: SecurityException) {
            voiceStatus.text = getString(R.string.abbie_ui_b37aa858)
            speak("Please enable notification access for music controls.")
        } catch (e: Exception) {
            voiceStatus.text = getString(R.string.abbie_music_control_error, e.message ?: getString(R.string.abbie_ui_5c44460f))
            speak("That music command is not available in this player.")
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
            voiceStatus.text = getString(R.string.abbie_phone_finder_error, error.message ?: getString(R.string.abbie_device_restriction))
        }
    }

    private fun stopFindMyPhone() {
        try { findPhoneRingtone?.stop() } catch (_: Exception) { }
        findPhoneRingtone = null
        try { phoneVibrator?.cancel() } catch (_: Exception) { }
    }

    private fun speak(message: String) {
        val engine = speechOutput ?: return
        try {
            homePortrait?.setMood("speaking")
            voiceAura?.setState("speaking")
            AbbieAudio.applyMaximumSpeechStream(this)
            engine.setAudioAttributes(AbbieAudio.attributes())
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                private fun idle() { mainHandler.post { homePortrait?.setMood("idle"); voiceAura?.setState("idle") } }
                override fun onStart(utteranceId: String?) { }
                override fun onDone(utteranceId: String?) { idle() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { idle() }
                override fun onError(utteranceId: String?, errorCode: Int) { idle() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { idle() }
            })
            engine.speak(normalizeAbbieSpeech(message), TextToSpeech.QUEUE_FLUSH, AbbieAudio.volumeBundle(this), "abbie_voice_reply")
        } catch (_: Exception) { homePortrait?.setMood("idle"); voiceAura?.setState("idle") }
    }

    private fun actionButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            letterSpacing = .02f
            minHeight = (48 * resources.displayMetrics.density).toInt()
            setTextColor(Color.WHITE)
            backgroundTintList = null
            background = AbbieDesignSystem.actionSurface(this@MainActivity, selectedTheme)
            setPadding(18, 10, 18, 10)
            setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL), android.graphics.Typeface.NORMAL)
            setOnClickListener { action() }
        }

    private fun uiColor(role: String): Int = AbbieDesignSystem.color(role, selectedTheme)

    private fun beginPairing() {
        if (getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) return
        pairingInProgress = true
        pairButton.isEnabled = false
        pairingStatus.text = getString(R.string.abbie_ui_e490ee3e)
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
                    pairingStatus.text = getString(R.string.abbie_pairing_code, code)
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
                            getSharedPreferences("abbie_device_gateway", MODE_PRIVATE).edit().putString(PAIRED_DEVICE_ID, deviceId).apply()
                            mainHandler.post {
                                pairingStatus.text = getString(R.string.abbie_phone_paired_successfully, deviceId)
                                pairButton.isEnabled = false
                                startRemoteCommandService()
                            }
                            paired = true
                            pairingInProgress = false
                            break
                        }
                        "expired" -> {
                            expired = true
                            pairingInProgress = false
                            mainHandler.post {
                                pairingStatus.text = getString(R.string.abbie_ui_32f959e4)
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
                            pairingStatus.text = getString(R.string.abbie_ui_f25d6ee3)
                            pairButton.isEnabled = true
                        }
                    }
                }
            } catch (error: Exception) {
                pairingInProgress = false
                mainHandler.post {
                    pairingStatus.text = getString(R.string.abbie_pairing_failed, error.message ?: getString(R.string.abbie_network_security_error))
                    pairButton.isEnabled = true
                }
            }
        }
    }

    private fun startRemoteCommandService() {
        val intent = Intent(this, RemoteCommandService::class.java).setAction(RemoteCommandService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        if (::deviceCommandStatus.isInitialized) deviceCommandStatus.text = getString(R.string.abbie_ui_82e33ef8)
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
                    val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 300) else 0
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
                    mainHandler.post { deviceCommandStatus.text = getString(R.string.abbie_ui_6534d4ab) }
                }
            } catch (error: Exception) {
                mainHandler.post { deviceCommandStatus.text = getString(R.string.abbie_phone_status_connection, error.message ?: getString(R.string.abbie_ui_eeda06a8)) }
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

    private fun updateLiveMetrics() {
        try {
            val battery = PhoneControlManager.batterySnapshot(this)
            liveBatteryGauge?.update(if (battery.percent >= 0) "${battery.percent}%" else "—",
                if (battery.percent >= 0) battery.percent / 100f else null,
                if (battery.charging) "⚡ CHARGING" else "ON BATTERY", battery.charging)
            liveTemperatureGauge?.update(battery.temperatureC?.let { "%.1f°".format(it) } ?: "N/A",
                battery.temperatureC?.let { (it / 60.0).toFloat().coerceIn(0f, 1f) }, "BATTERY TEMP")
            liveChargingGauge?.update(battery.chargingPowerW?.let { "%.1f W".format(it) } ?: "N/A",
                battery.chargingPowerW?.let { (it / 30.0).toFloat().coerceIn(0f, 1f) }, "BATTERY-SIDE EST.", battery.charging)
            val percentLabel = if (battery.percent >= 0) getString(R.string.abbie_percent_value, battery.percent) else getString(R.string.abbie_battery_unknown)
            val temperatureLabel = battery.temperatureC?.let { getString(R.string.abbie_temperature_value, it) } ?: getString(R.string.abbie_unavailable)
            val voltageLabel = battery.voltageMv?.let { getString(R.string.abbie_voltage_value, it) } ?: getString(R.string.abbie_unavailable)
            val chargePowerLabel = battery.chargingPowerW?.let { getString(R.string.abbie_charge_power_value, it) } ?: getString(R.string.abbie_unavailable)
            val chargingLabel = if (battery.charging) getString(R.string.abbie_charging) else getString(R.string.abbie_not_charging)
            liveBatteryDetails?.text = getString(R.string.abbie_battery_details, percentLabel, temperatureLabel, battery.health, chargingLabel, voltageLabel, chargePowerLabel, battery.thermalStatus)
            val now = System.currentTimeMillis()
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val elapsed = ((now - lastTrafficSampleAt).coerceAtLeast(1L)) / 1000.0
            val down = if (rx >= 0L && lastTrafficRx >= 0L) ((rx - lastTrafficRx).coerceAtLeast(0L) / elapsed).toLong() else -1L
            val up = if (tx >= 0L && lastTrafficTx >= 0L) ((tx - lastTrafficTx).coerceAtLeast(0L) / elapsed).toLong() else -1L
            lastTrafficRx = rx
            lastTrafficTx = tx
            lastTrafficSampleAt = now
            liveSpeedText?.text = getString(
                R.string.abbie_live_network_status,
                PhoneControlManager.liveNetworkType(this),
                if (down >= 0) PhoneControlManager.formatSpeed(down) else getString(R.string.abbie_network_unknown),
                if (up >= 0) PhoneControlManager.formatSpeed(up) else getString(R.string.abbie_network_unknown)
            )
        } catch (_: Exception) { }
    }

    private fun refreshStatus() {
        fun granted(permission: String) =
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        val grantedLabel = getString(R.string.abbie_permission_granted)
        val deniedLabel = getString(R.string.abbie_permission_not_granted)
        status.text = listOf(
            getString(R.string.abbie_permission_status, getString(R.string.abbie_permission_location), if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) grantedLabel else deniedLabel),
            getString(R.string.abbie_permission_status, getString(R.string.abbie_permission_contacts), if (granted(Manifest.permission.READ_CONTACTS)) grantedLabel else deniedLabel),
            getString(R.string.abbie_permission_status, getString(R.string.abbie_permission_camera), if (granted(Manifest.permission.CAMERA)) grantedLabel else deniedLabel),
            getString(R.string.abbie_permission_status, getString(R.string.abbie_permission_microphone), if (granted(Manifest.permission.RECORD_AUDIO)) grantedLabel else deniedLabel),
            getString(R.string.abbie_android_version_status, Build.VERSION.RELEASE, Build.VERSION.SDK_INT)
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
        private const val REQUEST_CAPABILITY_PERMISSION = 106
        private const val REQUEST_ALWAYS_LISTENING = 107
        private const val REQUEST_BLUETOOTH_CONNECT = 108
        private const val REQUEST_BLUETOOTH_SCAN = 109
    }
}


class MusicSessionNotificationListener : android.service.notification.NotificationListenerService() {
    private val speechExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val dataAlertExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val dataAlertHandler = Handler(Looper.getMainLooper())
    private val dataAlertCheck = object : Runnable {
        override fun run() {
            dataAlertExecutor.execute { checkHighMobileDataUsage() }
            dataAlertHandler.postDelayed(this, 30L * 60L * 1000L)
        }
    }
    private var fallbackTts: TextToSpeech? = null
    private var networkManager: android.net.ConnectivityManager? = null
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private var wasOnline: Boolean? = null
    private var lastBatteryPercent = -1
    private var lastPlugged: Boolean? = null
    private var lastFull = false
    private var lastBatteryHealth = -1
    private var batteryHot = false
    private val lastMessageAnnouncements = LinkedHashMap<String, Long>()
    private var deviceEventsRegistered = false
    private var torchCameraId: String? = null
    private var lastTorchState: Boolean? = null
    private var torchCallbackRegistered = false
    private val torchCallback = object : android.hardware.camera2.CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != torchCameraId) return
            val previous = lastTorchState
            lastTorchState = enabled
            if (previous == null || previous == enabled) return
            announceDeduplicated(
                "flashlight_state",
                if (enabled) "Flashlight is on. I can see a little better now." else "Flashlight is off. Saving a little power."
            )
        }
    }

    private val deviceEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_SCREEN_OFF -> getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
                    .edit().putLong("abbie_screen_off_at", System.currentTimeMillis()).apply()
                Intent.ACTION_USER_PRESENT -> {
                    val prefs = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
                    val sleptAt = prefs.getLong("abbie_screen_off_at", 0L)
                    prefs.edit().remove("abbie_screen_off_at").apply()
                    val sleptMinutes = if (sleptAt > 0L) ((System.currentTimeMillis() - sleptAt) / 60_000L).toInt() else 0
                    if (sleptMinutes >= 10) {
                        val names = listOf("Nasif", "Spyca", "Rollins", "Master")
                        val name = names[(System.currentTimeMillis() / 60_000L % names.size).toInt()]
                        val lines = when (sleptMinutes) {
                            in 10..14 -> listOf("Welcome back, $name. That was a little breather. I'm right here.", "Hey $name, nice to have you back. What shall we do?")
                            in 15..19 -> listOf("Hey $name, good to see you again. Ready when you are.", "There you are, $name. I've been keeping things ready.")
                            in 20..29 -> listOf("There you are, $name. Hope that break helped. Let's get going.", "Welcome back, $name. Feeling refreshed? I'm here.")
                            in 30..59 -> listOf("Welcome back, $name. You've been away for a while. I've kept things ready.", "Hey $name, that was a proper break. Good to see you.")
                            else -> listOf("Master $name, welcome back. It's been quite a rest. Abbie is here with you.", "Welcome back, $name. Long rest! Let's ease back into things.")
                        }
                        val message = lines[Math.floorMod(System.nanoTime(), lines.size.toLong()).toInt()]
                        announceDeduplicated("sleep_welcome", message)
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_TURNING_ON -> announceDeduplicated("bluetooth_state", "Bluetooth is turning on.")
                        BluetoothAdapter.STATE_ON -> announceDeduplicated("bluetooth_state", "Bluetooth is now on.")
                        BluetoothAdapter.STATE_TURNING_OFF -> announceDeduplicated("bluetooth_state", "Bluetooth is turning off.")
                        BluetoothAdapter.STATE_OFF -> announceDeduplicated("bluetooth_state", "Bluetooth is now off.")
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    val name = try { device?.name?.takeIf { it.isNotBlank() } } catch (_: SecurityException) { null }
                    announceDeduplicated("bluetooth_connected:" + (device?.address ?: "device"),
                        if (name != null) "Bluetooth connected to $name." else "A Bluetooth device connected.")
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    val name = try { device?.name?.takeIf { it.isNotBlank() } } catch (_: SecurityException) { null }
                    announceDeduplicated("bluetooth_disconnected:" + (device?.address ?: "device"),
                        if (name != null) "$name disconnected from Bluetooth." else "A Bluetooth device disconnected.")
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED ->
                    announceDeduplicated("bluetooth_search", "Searching for nearby Bluetooth devices.")
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED ->
                    announceDeduplicated("bluetooth_search", "Bluetooth device search finished.")
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED || !spokenNotificationsEnabled()) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 300) else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0
            val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
            val full = status == BatteryManager.BATTERY_STATUS_FULL

            if (lastBatteryPercent < 0) {
                lastBatteryPercent = percent
                lastPlugged = plugged
                lastFull = full
                lastBatteryHealth = health
                val preferences = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
                if (percent > 25) preferences.edit().putBoolean("battery_low_announced", false).apply()
                if (temperature < 42.0) preferences.edit().putBoolean("battery_hot_announced", false).apply()
                if (percent in 0..20 && !preferences.getBoolean("battery_low_announced", false)) {
                    announce("Aura alert! Battery is at $percent percent. Please charge me before I run out of energy.")
                    preferences.edit().putBoolean("battery_low_announced", true).apply()
                }
                if ((temperature >= 45.0 || health == BatteryManager.BATTERY_HEALTH_OVERHEAT) &&
                    !preferences.getBoolean("battery_hot_announced", false)) {
                    batteryHot = true
                    announce("Heat alert! My battery is running hot. Please give your phone a cool break.")
                    preferences.edit().putBoolean("battery_hot_announced", true).apply()
                }
                return
            }
            val preferences = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
            // Battery drain reactions are milestone-based, not one announcement per percentage.
            val drainMilestones = listOf(30, 20, 15, 10, 5)
            drainMilestones.forEach { threshold ->
                val key = "battery_drain_$threshold"
                if (percent in 0..threshold && lastBatteryPercent > threshold && !preferences.getBoolean(key, false)) {
                    val message = when (threshold) {
                        30 -> "Energy check: thirty percent left. Let's keep an eye on the battery."
                        20 -> "Nasif, twenty percent energy remaining. A charger would help soon."
                        15 -> "Energy is getting low. Fifteen percent left; please plan a charge."
                        10 -> "Critical aura warning! Only ten percent battery remains."
                        else -> "Emergency energy! Five percent left. Please connect the charger now."
                    }
                    announce(message)
                    preferences.edit().putBoolean(key, true).apply()
                }
                if (percent > threshold + 5) preferences.edit().putBoolean(key, false).apply()
            }
            if (lastPlugged != null && plugged != lastPlugged) {
                if (plugged) {
                    val greeting = when (percent) {
                        in 0..3 -> "WOW! That was so close, Nasif! You nearly lost me!"
                        in 4..5 -> "Spyca! Just in time! I was running on my last bit of energy!"
                        in 6..10 -> "Ahhh, finally! I was getting worried about my energy."
                        in 11..15 -> "Rollins, excellent timing. Let's get some power back!"
                        in 16..20 -> "Master, power restoration has officially begun!"
                        in 21..30 -> "Yesss! A little energy boost. I'm feeling better already!"
                        in 31..40 -> "Nasif, we're recovering nicely. Keep that power coming!"
                        in 41..49 -> "Almost halfway! My aura is getting stronger."
                        50 -> "I'm becoming unstoppable! Fifty percent aura unlocked!"
                        in 51..60 -> "Spyca, look at that! My energy is climbing!"
                        in 61..70 -> "Seventy percent! I'm getting seriously powerful now!"
                        in 71..80 -> "Rollins, I'm feeling fully alive again!"
                        in 81..90 -> "Almost there! The full-power transformation is near!"
                        else -> "Master, I'm already highly charged. Let's finish this power-up!"
                    }
                    announce(greeting)
                    preferences.edit().putInt("battery_charge_milestone", (percent / 10) * 10).apply()
                } else {
                    val goodbye = when (percent) {
                        100 -> "Leaving the charger already? I'm fully powered anyway!"
                        in 80..99 -> "Power cable disconnected. I'm ready for action!"
                        in 50..79 -> "Okayyy, back on battery. Let's make this energy count!"
                        in 20..49 -> "We're going mobile again. I'll manage my energy."
                        else -> "Nasif, we're unplugging with low energy. Just keep an eye on me!"
                    }
                    announce(goodbye)
                    preferences.edit().putInt("battery_charge_milestone", -1).apply()
                }
            }
            if (plugged && percent >= 0) {
                val milestones = listOf(10, 25, 50, 75, 90, 100)
                val lastMilestone = preferences.getInt("battery_charge_milestone", (lastBatteryPercent / 10) * 10)
                val reached = milestones.filter { it > lastMilestone && it <= percent }.maxOrNull()
                if (reached != null) {
                    val message = when (reached) {
                        10 -> "Ten percent aura restored. We're climbing."
                        25 -> "Quarter power restored! My energy is building."
                        50 -> "Fifty percent! I'm becoming unstoppable."
                        75 -> "Seventy-five percent aura. Stronger every minute!"
                        90 -> "Ninety percent! Full power is almost here."
                        else -> "MASTER! One hundred percent! Full aura unlocked!"
                    }
                    announce(message)
                    preferences.edit().putInt("battery_charge_milestone", reached).apply()
                }
            }
            if (full && !lastFull) announce("MASTER! One hundred percent! Full aura unlocked.")
            if (health != lastBatteryHealth) {
                when (health) {
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> if (!preferences.getBoolean("battery_hot_announced", false)) {
                        batteryHot = true
                        announce("Heat alert! Android reports that my battery is overheating. Please let the phone cool down.")
                        preferences.edit().putBoolean("battery_hot_announced", true).apply()
                    }
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> announce("Power warning! The battery reports over-voltage. Please unplug the charger and check the phone.")
                    BatteryManager.BATTERY_HEALTH_DEAD -> announce("Battery health warning. Android reports a battery failure.")
                    BatteryManager.BATTERY_HEALTH_COLD -> announce("The battery is too cold. Let the phone return to a normal temperature.")
                    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> announce("Battery health warning. Android reports an unspecified battery problem.")
                }
            }
            if (temperature >= 45.0 && !batteryHot && !preferences.getBoolean("battery_hot_announced", false)) {
                batteryHot = true
                announce("Heat alert! My battery temperature is high. Please stop heavy tasks and let the phone cool down.")
                preferences.edit().putBoolean("battery_hot_announced", true).apply()
            } else if (temperature < 42.0) {
                batteryHot = false
                preferences.edit().putBoolean("battery_hot_announced", false).apply()
            }
            if (percent in 0..10 && lastBatteryPercent > 10) announce("Critical battery! Only $percent percent left. Please plug me in now.")
            lastBatteryPercent = percent
            lastPlugged = plugged
            lastFull = full
            lastBatteryHealth = health
        }
    }

    override fun onCreate() {
        super.onCreate()
        fallbackTts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) fallbackTts?.language = Locale.US
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            filter.addAction(Intent.ACTION_POWER_CONNECTED)
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED)
            registerReceiver(batteryReceiver, filter)
        } catch (_: Exception) { }
        startNetworkMonitoring()
        registerTorchReactions()
        dataAlertHandler.removeCallbacks(dataAlertCheck)
        dataAlertHandler.postDelayed(dataAlertCheck, 2L * 60L * 1000L)
        if (!deviceEventsRegistered) {
            val events = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            try {
                registerReceiver(deviceEventReceiver, events)
                deviceEventsRegistered = true
            } catch (_: Exception) { }
        }
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn == null || !spokenNotificationsEnabled()) return
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName) return
        val notification = sbn.notification ?: return
        if ((notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0) return

        // Read only the notification title as a possible sender name for message/social alerts.
        // Never inspect message body, MessagingStyle, inbox lines, or big-text fields.
        val appName = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
        val category = notification.category.orEmpty()
        val urgent = category == android.app.Notification.CATEGORY_CALL ||
            category == android.app.Notification.CATEGORY_ALARM
        if (!notificationCategoryEnabled(category)) return
        val type = when (category) {
            android.app.Notification.CATEGORY_CALL -> "incoming call alert"
            android.app.Notification.CATEGORY_ALARM -> "alarm alert"
            android.app.Notification.CATEGORY_MESSAGE -> "message notification"
            android.app.Notification.CATEGORY_EMAIL -> "email notification"
            android.app.Notification.CATEGORY_SOCIAL -> "social notification"
            android.app.Notification.CATEGORY_EVENT -> "event reminder"
            android.app.Notification.CATEGORY_ERROR -> "error alert"
            android.app.Notification.CATEGORY_PROGRESS -> "progress update"
            android.app.Notification.CATEGORY_SYSTEM -> "system notification"
            android.app.Notification.CATEGORY_SERVICE -> "service notification"
            android.app.Notification.CATEGORY_TRANSPORT -> "media notification"
            android.app.Notification.CATEGORY_STATUS -> "status update"
            else -> "notification"
        }
        val senderName = if (category == android.app.Notification.CATEGORY_MESSAGE || category == android.app.Notification.CATEGORY_SOCIAL) {
            sanitizeNotificationName(notification.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE))
        } else null
        announceAppNotification(sbn, appName, type, urgent, senderName)
    }

    private fun announceAppNotification(
        sbn: android.service.notification.StatusBarNotification,
        appName: String,
        type: String,
        urgent: Boolean,
        senderName: String?
    ) {
        val now = System.currentTimeMillis()
        val eventKey = sbn.key + "|" + sbn.postTime
        val previousEvent = lastMessageAnnouncements[eventKey]
        if (previousEvent != null && now - previousEvent < 60_000L) return
        lastMessageAnnouncements[eventKey] = now

        // Collapse bursts from one app. Calls and alarms are never delayed by this cooldown.
        val appKey = "app:" + sbn.packageName
        val previousApp = lastMessageAnnouncements[appKey] ?: 0L
        if (!urgent && now - previousApp < 8_000L) return
        lastMessageAnnouncements[appKey] = now
        if (lastMessageAnnouncements.size > 160) {
            val iterator = lastMessageAnnouncements.entries.iterator()
            while (lastMessageAnnouncements.size > 110 && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        val cleanAppName = sanitizeNotificationName(appName, sbn.packageName)
        val speech = if (senderName != null) "$cleanAppName. From $senderName: $type." else "$cleanAppName: $type."
        announce(speech)
    }

    private fun sanitizeNotificationName(value: CharSequence?, fallbackPackage: String? = null): String {
        fun readableWords(raw: String): String = raw
            .filter { it.isLetter() || it.isWhitespace() }
            .trim()
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val label = readableWords(value?.toString().orEmpty())
        if (label.isNotBlank()) return label
        val fallback = readableWords(fallbackPackage?.substringAfterLast('.')
            ?.replace('_', ' ')?.replace('-', ' ') ?: "")
        return fallback.ifBlank { "unknown" }
    }
    private fun announceDeduplicated(key: String, message: String) {
        val now = System.currentTimeMillis()
        val previous = lastMessageAnnouncements[key] ?: 0L
        if (now - previous < 1500L) return
        lastMessageAnnouncements[key] = now
        if (lastMessageAnnouncements.size > 100) {
            val iterator = lastMessageAnnouncements.entries.iterator()
            while (lastMessageAnnouncements.size > 70 && iterator.hasNext()) { iterator.next(); iterator.remove() }
        }
        announce(message)
    }

    private fun spokenNotificationsEnabled(): Boolean =
        getSharedPreferences("MainActivity_preferences", MODE_PRIVATE).getBoolean("spoken_notifications_enabled", true)

    private fun notificationCategoryEnabled(category: String): Boolean {
        val prefs = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
        return when (category) {
            android.app.Notification.CATEGORY_CALL, android.app.Notification.CATEGORY_ALARM ->
                prefs.getBoolean("notify_calls_alarms", true)
            android.app.Notification.CATEGORY_MESSAGE, android.app.Notification.CATEGORY_SOCIAL ->
                prefs.getBoolean("notify_messages_social", true)
            android.app.Notification.CATEGORY_EMAIL, android.app.Notification.CATEGORY_EVENT ->
                prefs.getBoolean("notify_email_events", true)
            else -> prefs.getBoolean("notify_system_other", true)
        }
    }

    private fun announce(message: String) {
        if (message.isBlank() || !spokenNotificationsEnabled()) return
        speechExecutor.execute {
            var manager: android.media.AudioManager? = null
            var request: android.media.AudioFocusRequest? = null
            try {
                manager = getSystemService(android.media.AudioManager::class.java)
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                AbbieAudio.applyMaximumSpeechStream(this)
                if (manager != null) {
                    request = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attrs)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener { }
                        .build()
                    if (manager.requestAudioFocus(request!!) != android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return@execute
                }
                val engine = fallbackTts ?: run {
                    request?.let { manager?.abandonAudioFocusRequest(it) }
                    return@execute
                }
                engine.setAudioAttributes(attrs)
                val focusManager = manager
                val focus = request
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    private fun releaseFocus() {
                        try { focus?.let { focusManager?.abandonAudioFocusRequest(it) } } catch (_: Exception) { }
                    }
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { releaseFocus() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { releaseFocus() }
                    override fun onError(utteranceId: String?, errorCode: Int) { releaseFocus() }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { releaseFocus() }
                })
                val result = engine.speak(normalizeAbbieSpeech(message), TextToSpeech.QUEUE_ADD, AbbieAudio.volumeBundle(this, notification = true), "abbie_event_" + System.currentTimeMillis())
                if (result == TextToSpeech.ERROR) request?.let { manager?.abandonAudioFocusRequest(it) }
            } catch (_: Throwable) {
                try { request?.let { manager?.abandonAudioFocusRequest(it) } } catch (_: Exception) { }
            }
        }
    }

    private fun checkHighMobileDataUsage() {
        if (!spokenNotificationsEnabled() || !PhoneControlManager.hasUsageAccess(this)) return
        try {
            val snapshot = PhoneControlManager.networkSnapshot(this, 1, 50)
            val prefs = getSharedPreferences(AbbieAudio.PREFS, MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val cooldown = 12L * 60L * 60L * 1000L
            val mb = 1024L * 1024L
            snapshot.apps.forEach { app ->
                val total = app.mobileBytes.coerceAtLeast(0L)
                val background = (app.mobileBytes - app.mobileForegroundBytes).coerceAtLeast(0L)
                val backgroundAlert = background >= 100L * mb
                val totalAlert = total >= 250L * mb
                if (!backgroundAlert && !totalAlert) return@forEach
                val key = "abbie_mobile_data_alert_" + app.packageName
                if (now - prefs.getLong(key, 0L) < cooldown) return@forEach
                val message = if (backgroundAlert) {
                    app.label + " has used " + PhoneControlManager.formatBytes(background) +
                        " of mobile data in the background over the last 24 hours. You may want to review its data access."
                } else {
                    app.label + " has used " + PhoneControlManager.formatBytes(total) +
                        " of mobile data in the last 24 hours. I thought you should know."
                }
                prefs.edit().putLong(key, now).apply()
                announce(message)
            }
        } catch (_: SecurityException) {
            // Android Usage Access is optional; never treat missing access as zero usage.
        } catch (_: Exception) { }
    }

    private fun registerTorchReactions() {
        if (torchCallbackRegistered || checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try {
            val manager = getSystemService(android.hardware.camera2.CameraManager::class.java)
            torchCameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            manager.registerTorchCallback(torchCallback, android.os.Handler(android.os.Looper.getMainLooper()))
            torchCallbackRegistered = true
            lastTorchState = null
        } catch (_: SecurityException) {
            torchCameraId = null
        } catch (_: Exception) {
            torchCameraId = null
        }
    }

    private fun unregisterTorchReactions() {
        if (!torchCallbackRegistered) return
        try {
            getSystemService(android.hardware.camera2.CameraManager::class.java).unregisterTorchCallback(torchCallback)
        } catch (_: Exception) { }
        torchCallbackRegistered = false
        torchCameraId = null
        lastTorchState = null
    }

    private fun startNetworkMonitoring() {
        try {
            networkManager = getSystemService(android.net.ConnectivityManager::class.java)
            val manager = networkManager ?: return
            wasOnline = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) != null } ?: false
            val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val previous = wasOnline
                    wasOnline = true
                    if (previous == false && spokenNotificationsEnabled()) announce("We're back online! Connection restored. Abbie is connected again.")
                }
                override fun onLost(network: android.net.Network) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        val online = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) != null } ?: false
                        val previous = wasOnline
                        wasOnline = online
                        if (!online && previous != false && spokenNotificationsEnabled()) announce("Internet connection lost. I'll keep local features ready until we're connected again.")
                    }, 2500L)
                }
            }
            networkCallback = callback
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) { }
    }

    override fun onListenerDisconnected() {
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        if (deviceEventsRegistered) {
            try { unregisterReceiver(deviceEventReceiver) } catch (_: Exception) { }
            deviceEventsRegistered = false
        }
        try { networkCallback?.let { networkManager?.unregisterNetworkCallback(it) } } catch (_: Exception) { }
        networkCallback = null
        unregisterTorchReactions()
        dataAlertHandler.removeCallbacks(dataAlertCheck)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) { }
        if (deviceEventsRegistered) {
            try { unregisterReceiver(deviceEventReceiver) } catch (_: Exception) { }
            deviceEventsRegistered = false
        }
        try { networkCallback?.let { networkManager?.unregisterNetworkCallback(it) } } catch (_: Exception) { }
        unregisterTorchReactions()
        dataAlertHandler.removeCallbacks(dataAlertCheck)
        dataAlertExecutor.shutdownNow()
        try { fallbackTts?.stop(); fallbackTts?.shutdown() } catch (_: Exception) { }
        fallbackTts = null
        speechExecutor.shutdown()
        super.onDestroy()
    }
}

class ArcGaugeView(
    context: android.content.Context,
    private val heading: String,
    initialValue: String,
    initialFraction: Float?,
    initialSubtitle: String,
    private val accent: Int,
    private var charging: Boolean = false
) : View(context) {
    constructor(context: android.content.Context) : this(context, "", "", null, "", android.graphics.Color.WHITE)
    constructor(context: android.content.Context, attrs: android.util.AttributeSet?) : this(context, "", "", null, "", android.graphics.Color.WHITE)
    constructor(context: android.content.Context, attrs: android.util.AttributeSet?, defStyleAttr: Int) : this(context, "", "", null, "", android.graphics.Color.WHITE)

    private var value = initialValue
    private var fraction = initialFraction
    private var subtitle = initialSubtitle
    private val density = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val arcBounds = android.graphics.RectF()
    fun update(newValue: String, newFraction: Float?, newSubtitle: String, isCharging: Boolean = charging) {
        value = newValue
        fraction = newFraction
        subtitle = newSubtitle
        charging = isCharging
        invalidate()
    }
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height * .58f
        val radius = minOf(width * .34f, height * .36f)
        arcBounds.set(cx-radius, cy-radius, cx+radius, cy+radius)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 12f * density
        paint.strokeCap = android.graphics.Paint.Cap.ROUND
        paint.color = 0x44FFFFFF
        canvas.drawArc(arcBounds, 135f, 270f, false, paint)
        if (fraction != null) {
            paint.color = if (charging) 0xFF72E7B4.toInt() else accent
            canvas.drawArc(arcBounds, 135f, 270f * fraction!!.coerceIn(0f,1f), false, paint)
        }
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = 0xFFEDE7FF.toInt()
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        paint.textSize = 10f * density
        canvas.drawText(heading, cx, 18f*density, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 24f*density
        canvas.drawText(value, cx, cy+8f*density, paint)
        paint.color = 0xFFEDE7FF.toInt()
        paint.textSize = 9f*density
        paint.typeface = android.graphics.Typeface.DEFAULT
        canvas.drawText(subtitle, cx, height-7f*density, paint)
    }
}

class MonthlyUsageChartView(context: android.content.Context) : View(context) {
    private var rows: List<PhoneControlManager.MonthlyUsage> = emptyList()
    private val density = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    fun setData(data: List<PhoneControlManager.MonthlyUsage>) { rows = data; invalidate() }
    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val left = 18f*density
        val right = width - 18f*density
        val top = 24f*density
        val bottom = height - 34f*density
        paint.style = android.graphics.Paint.Style.FILL
        paint.textSize = 10f*density
        paint.textAlign = android.graphics.Paint.Align.LEFT
        paint.color = 0xFF9AA2B4.toInt()
        canvas.drawText("Mobile", left, 13f*density, paint)
        paint.color = 0xFF58C7B5.toInt()
        canvas.drawRect(left+42f*density, 5f*density, left+52f*density, 14f*density, paint)
        paint.color = 0xFF9AA2B4.toInt()
        canvas.drawText("Wi-Fi", left+64f*density, 13f*density, paint)
        paint.color = 0xFF8B79E8.toInt()
        canvas.drawRect(left+97f*density, 5f*density, left+107f*density, 14f*density, paint)
        if (rows.isEmpty()) {
            paint.color = 0xFF9AA2B4.toInt()
            paint.textAlign = android.graphics.Paint.Align.CENTER
            canvas.drawText("Monthly history appears with Usage Access", width/2f, height/2f, paint)
            return
        }
        val maxValue = rows.maxOf { (it.mobileBytes ?: 0L) + (it.wifiBytes ?: 0L) }.coerceAtLeast(1L).toFloat()
        val slot = (right-left) / rows.size
        val barWidth = minOf(14f*density, slot*.28f)
        rows.forEachIndexed { index, item ->
            val x = left + slot*index + slot/2f
            val mobile = (item.mobileBytes ?: 0L).toFloat()/maxValue*(bottom-top)
            val wifi = (item.wifiBytes ?: 0L).toFloat()/maxValue*(bottom-top)
            paint.color = 0xFF58C7B5.toInt()
            canvas.drawRoundRect(x-barWidth-2f*density, bottom-mobile, x-2f*density, bottom, 4f*density, 4f*density, paint)
            paint.color = 0xFF8B79E8.toInt()
            canvas.drawRoundRect(x+2f*density, bottom-wifi, x+barWidth+2f*density, bottom, 4f*density, 4f*density, paint)
            paint.color = 0xFF9AA2B4.toInt()
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.textSize = 9f*density
            canvas.drawText(item.label, x, height-9f*density, paint)
        }
    }
}
