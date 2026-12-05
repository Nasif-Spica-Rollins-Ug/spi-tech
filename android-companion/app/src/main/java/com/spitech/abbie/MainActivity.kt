package com.spitech.abbie

import com.spitech.abbie.ui.design.AbbieDesignSystem

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import androidx.core.content.IntentCompat
import android.content.BroadcastReceiver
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
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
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


private class PremiumPillSwitch(
    context: android.content.Context,
    initiallyChecked: Boolean,
    private val onChanged: (Boolean) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val trackPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var position = if (initiallyChecked) 1f else 0f
    var checked = initiallyChecked
        private set

    init {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        isClickable = true
        isFocusable = true
        contentDescription = if (checked) "On" else "Off"
        setOnClickListener {
            checked = !checked
            contentDescription = if (checked) "On" else "Off"
            onChanged(checked)
            android.animation.ValueAnimator.ofFloat(position, if (checked) 1f else 0f).apply {
                duration = 190L
                addUpdateListener {
                    position = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((52 * density).toInt(), (32 * density).toInt())
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h / 2f

        trackPaint.style = android.graphics.Paint.Style.FILL
        trackPaint.shader = if (position > 0.001f) android.graphics.LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF7C4DFF.toInt(), 0xFFB388FF.toInt()),
            null, android.graphics.Shader.TileMode.CLAMP
        ) else null
        trackPaint.color = 0xFF3A3A4A.toInt()
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, trackPaint)
        trackPaint.shader = null

        val thumbRadius = 11f * density
        val start = radius
        val end = w - radius
        val cx = start + (end - start) * position
        val cy = h / 2f
        thumbPaint.style = android.graphics.Paint.Style.FILL
        thumbPaint.color = if (checked) android.graphics.Color.WHITE else 0xFF777786.toInt()
        thumbPaint.setShadowLayer(3f * density, 0f, 2f * density, 0x99000000.toInt())
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)
        thumbPaint.clearShadowLayer()

        trackPaint.style = android.graphics.Paint.Style.STROKE
        trackPaint.strokeWidth = 0.7f * density
        trackPaint.color = 0x33FFFFFF
        canvas.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, radius, radius, trackPaint)
        trackPaint.style = android.graphics.Paint.Style.FILL
    }
}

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
    private var selectedTheme: String = "hybrid"
    private var lastRenderedTab: String = "home"
    private var renderedPage: ScrollView? = null
    private var renderedScrollTab: String? = null
    private var homePortrait: AbbieLivePortraitView? = null
    private var homeScene: AbbieCinematicSceneView? = null
    private var voiceAura: AuraOrbView? = null
    private var voiceWaveform: AudioWaveformView? = null
    private var speechOutput: TextToSpeech? = null
    private var findPhoneRingtone: RingtoneLoopPlayer? = null
    private var phoneVibrator: Vibrator? = null
    @Volatile private var voiceChatInProgress = false
    private val voiceConversationHistory = mutableListOf<Pair<String, String>>()
    @Volatile private var commandPollInProgress = false
    private val commandPoll = object : Runnable { override fun run() { pollForCommands(); mainHandler.postDelayed(this, 8000) } }
    @Volatile private var pairingInProgress = false
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var monitoringRefreshAction: (() -> Unit)? = null
    private var spiTechConnectionRefreshAction: (() -> Unit)? = null
    private val spiTechConnectionPoll = object : Runnable {
        override fun run() {
            spiTechConnectionRefreshAction?.invoke()
            mainHandler.postDelayed(this, 5_000L)
        }
    }
    private val monitoringPoll = object : Runnable {
        override fun run() {
            monitoringRefreshAction?.invoke()
            mainHandler.postDelayed(this, 30_000L)
        }
    }
    private val batteryGaugeSamples = mutableMapOf<String, ArrayDeque<Double>>()
    private fun averagedBatteryReading(key: String, sample: Double?): Double? {
        if (sample == null || !sample.isFinite()) return null
        val samples = batteryGaugeSamples.getOrPut(key) { ArrayDeque() }
        samples.addLast(sample)
        while (samples.size > 5) samples.removeFirst()
        return samples.average()
    }
    private fun batteryVoltageFullScaleMv(): Int =
        getPreferences(MODE_PRIVATE).getInt("battery_voltage_full_scale_mv", 4000).coerceIn(3500, 5000)
    private fun Double.formatTwo(): String = String.format(java.util.Locale.US, "%.2f", this)

    private var liveBatteryGauge: ArcGaugeView? = null
    private var liveTemperatureGauge: ArcGaugeView? = null
    private var liveChargingGauge: ArcGaugeView? = null
    private var liveVoltageGauge: ArcGaugeView? = null
    private var liveCurrentGauge: ArcGaugeView? = null
    private var liveCapacityGauge: ArcGaugeView? = null
    private var liveEnergyGauge: ArcGaugeView? = null
    private var liveBatteryGraph: BatteryHistoryGraphView? = null
    private val batteryHistorySamples = ArrayDeque<Int>()
    private var lastBatteryGraphSampleAt = 0L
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
        AbbieLivePhoneService.start(this)
        selectedTab = if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) "settings"
            else getPreferences(MODE_PRIVATE).getString("abbie_selected_tab", "home") ?: "home"
        val savedTheme = getPreferences(MODE_PRIVATE).getString("abbie_theme", "abbie-bright") ?: "abbie-bright"
        selectedTheme = if (savedTheme == "futuristic") "abbie-bright" else savedTheme
        if (selectedTheme != savedTheme) getPreferences(MODE_PRIVATE).edit().putString("abbie_theme", selectedTheme).apply()
        speechOutput = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                speechOutput?.language = Locale.getDefault()
                val installedVoices = speechOutput?.voices.orEmpty()
                val savedVoiceName = getSharedPreferences(MainActivity::class.java.simpleName, MODE_PRIVATE).getString("abbie_tts_voice_name", null)
                val selectedVoice = installedVoices.firstOrNull { it.name == savedVoiceName }
                    ?: installedVoices.firstOrNull { it.locale.language == Locale.getDefault().language &&
                        (it.name.contains("female", true) || it.name.contains("woman", true)) }
                    ?: installedVoices.firstOrNull { it.locale.language == Locale.getDefault().language }
                selectedVoice?.let { speechOutput?.voice = it }
                speechOutput?.setSpeechRate(0.98f)
                speechOutput?.setPitch(1.18f)
                speechOutput?.setAudioAttributes(AbbieAudio.attributes())
                if (!intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) &&
                    getPreferences(MODE_PRIVATE).getBoolean("greet_on_app_open", false)) {
                    mainHandler.postDelayed({
                        if (!isFinishing && speechOutput?.isSpeaking != true) {
                            AbbieAudio.playCue("app_open")
                            speak(AbbieAnnouncementVoice.compose(this, "Hey, I'm here. What would you like to do?", "app_open"))
                        }
                    }, 900L)
                }
            }
        }
        AbbieHourlyScheduler.scheduleNext(this)
        recordActivity("Abbie opened", "Your companion session started.", "session")
        render()
        if (intent.getBooleanExtra("com.spitech.abbie.START_VOICE", false)) {
            mainHandler.postDelayed({ if (!isFinishing) startVoiceInput() }, 700L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            setIntent(intent)
            selectedTab = "settings"
            getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
            render()
        }
        if (intent.getBooleanExtra("com.spitech.abbie.START_VOICE", false)) {
            setIntent(intent)
            selectedTab = "voice"
            getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
            render()
            mainHandler.postDelayed({ if (!isFinishing) startVoiceInput() }, 500L)
        }
    }

    override fun onResume() {
        super.onResume()
        AbbieLivePhoneService.start(this) // Re-check optional camera permission after returning from Settings.
        if (::status.isInitialized) render()
        mainHandler.removeCallbacks(liveMetricsPoll)
        mainHandler.removeCallbacks(monitoringPoll)
        mainHandler.removeCallbacks(spiTechConnectionPoll)
        mainHandler.post(monitoringPoll)
        mainHandler.post(spiTechConnectionPoll)
        lastTrafficRx = TrafficStats.getTotalRxBytes()
        lastTrafficTx = TrafficStats.getTotalTxBytes()
        lastTrafficSampleAt = System.currentTimeMillis()
        mainHandler.post(liveMetricsPoll)
        if (getPreferences(MODE_PRIVATE).getBoolean("remote_control_enabled", true) &&
            getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) startRemoteCommandService()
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
        mainHandler.removeCallbacks(monitoringPoll)
        mainHandler.removeCallbacks(spiTechConnectionPoll)
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(commandPoll)
        mainHandler.removeCallbacks(liveMetricsPoll)
        mainHandler.removeCallbacks(monitoringPoll)
        mainHandler.removeCallbacks(spiTechConnectionPoll)
        monitoringRefreshAction = null
        spiTechConnectionRefreshAction = null
        worker.shutdownNow()
        stopFindMyPhone()
        try { voiceRecognizer?.cancel(); voiceRecognizer?.destroy() } catch (_: Exception) { }
        voiceRecognizer = null
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }

    private fun render() {
        val previousScrollY = if (renderedScrollTab == selectedTab) renderedPage?.scrollY ?: 0 else 0
        val layoutPrefs = getPreferences(MODE_PRIVATE)
        val layoutScale = layoutPrefs.getFloat("abbie_layout_scale", 1.0f).coerceIn(0.80f, 1.20f)
        val fontScale = layoutPrefs.getInt("abbie_font_scale", 100).coerceIn(85, 120) / 100f
        val iconScale = layoutPrefs.getInt("abbie_icon_scale", 100).coerceIn(80, 130) / 100f
        val cardRadius = layoutPrefs.getInt("abbie_card_radius", 22).coerceIn(12, 32).toFloat()
        val cardSpacing = layoutPrefs.getInt("abbie_card_spacing", 14).coerceIn(6, 28)
        val cardPaddingScale = layoutPrefs.getInt("abbie_card_padding", 100).coerceIn(80, 120) / 100f
        fun dp(v: Int) = (v * resources.displayMetrics.density * layoutScale).toInt()
        val page = ScrollView(this).apply {
            background = AbbieDesignSystem.pageSurface(this@MainActivity, selectedTheme)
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
                val scaledPadding = (padding * cardPaddingScale).toInt()
                setPadding(dp(scaledPadding), dp(scaledPadding), dp(scaledPadding), dp(scaledPadding))
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, cardRadius)
                elevation = dp(5).toFloat()
            }
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(cardSpacing)
            parent.addView(view, params)
            return view
        }
        fun heading(parent: LinearLayout, value: String, subtitle: String? = null) {
            parent.addView(TextView(this).apply {
                text = value
                textSize = 18f * fontScale
                letterSpacing = .01f
                setTextColor(uiColor("text"))
                setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD), android.graphics.Typeface.BOLD)
            })
            if (subtitle != null) parent.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f * fontScale
                setTextColor(uiColor("muted"))
                setPadding(0, dp(4), 0, dp(10))
            })
        }
        fun note(parent: LinearLayout, value: String, size: Float = 13f): TextView {
            return TextView(this).apply {
                text = value
                textSize = size * fontScale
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
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 18f)
                setOnClickListener { action() }
            }
            view.addView(AbbieIconView(this@MainActivity, label), LinearLayout.LayoutParams(dp((30 * iconScale).toInt()), dp((30 * iconScale).toInt())).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(3)
            })
            view.addView(TextView(this).apply {
                text = label
                textSize = 12f * fontScale
                gravity = android.view.Gravity.CENTER
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(5), 0, dp(2))
            })
            view.addView(TextView(this).apply {
                text = detail
                textSize = 10f * fontScale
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
                setPadding(dp(2), dp(11), dp(2), dp(11))
                isFocusable = true
            }
            val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            copy.addView(TextView(this).apply {
                text = title
                textSize = 14f * fontScale
                setTextColor(uiColor("text"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            copy.addView(TextView(this).apply {
                text = description
                textSize = 11f * fontScale
                setTextColor(uiColor("muted"))
                setPadding(0, dp(3), dp(8), 0)
            })
            row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            val control = PremiumPillSwitch(this, checked, onToggle)
            row.addView(control, LinearLayout.LayoutParams(dp(52), dp(32)))
            row.setOnClickListener { control.performClick() }
            parent.addView(row)
            parent.addView(View(this).apply { setBackgroundColor(0x22FFFFFF) },
                LinearLayout.LayoutParams(-1, dp(1)))
            return control
        }

        fun settingSlider(parent: LinearLayout, title: String, description: String, preferenceKey: String, defaultValue: Int) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(12), 0, dp(12))
            }
            val label = TextView(this).apply {
                text = getString(R.string.abbie_slider_value, title, getPreferences(MODE_PRIVATE).getInt(preferenceKey, defaultValue).coerceIn(0, 150))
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
                max = 150
                progress = getPreferences(MODE_PRIVATE).getInt(preferenceKey, defaultValue).coerceIn(0, 150)
                progressTintList = android.content.res.ColorStateList.valueOf(0xFF9B7BFF.toInt())
                thumbTintList = android.content.res.ColorStateList.valueOf(0xFFF5F0FF.toInt())
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF343344.toInt())
                elevation = dp(4).toFloat()
                setPadding(dp(2), 0, dp(2), 0)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        label.text = getString(R.string.abbie_slider_value, title, value)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        val selected = (seekBar?.progress ?: defaultValue).coerceIn(0, 150)
                        getPreferences(MODE_PRIVATE).edit().putInt(preferenceKey, selected).apply()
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
            "battery" to "Dashboard",
            "apps" to "Apps",
            "network" to "Network",
            "phone" to "Phone",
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
            text = getString(R.string.abbie_brand_title, getString(R.string.abbie_ui_81f38cf2))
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
        header.addView(TextView(this).apply {
            text = "⋮"
            textSize = 25f
            gravity = android.view.Gravity.CENTER
            setTextColor(uiColor("text"))
            setPadding(dp(10), 0, dp(10), dp(2))
            contentDescription = "More options"
            isFocusable = true
            setOnClickListener {
                val menu = android.widget.PopupMenu(this@MainActivity, this)
                menu.menu.add("Appearance & layout").setOnMenuItemClickListener {
                    selectedTab = "settings"
                    getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).putString("abbie_settings_category", "appearance").apply()
                    render()
                    true
                }
                menu.menu.add("Settings").setOnMenuItemClickListener {
                    selectedTab = "settings"
                    getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
                    render()
                    true
                }
                menu.menu.add("About Abbie").setOnMenuItemClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("Abbie").setMessage("Your personal companion. Customize its appearance, layout and behaviour from Settings.").setPositiveButton("Close", null).show()
                    true
                }
                menu.show()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(44)))
        root.addView(header)

        val home = pages["home"]!!
        val homeWelcome = card(home, 16)
        val portraitStage = android.widget.FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFFE0ED.toInt(), 0xFFFFF7FB.toInt(), 0xFFEFE3FF.toInt())
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0xFFFFB8D3.toInt())
            }
            clipChildren = false
            clipToPadding = false
            elevation = dp(2).toFloat()
        }
        val livePortrait = AbbieLivePortraitView(this).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            contentDescription = "Abbie's live portrait. Gently animated with natural breathing and blinking."
        }
        homePortrait = livePortrait
        portraitStage.addView(livePortrait, android.widget.FrameLayout.LayoutParams(dp(176), dp(224), android.view.Gravity.CENTER).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        })
        fun floatingHeart(glyph: String, color: Int, gravity: Int, size: Int) {
            portraitStage.addView(TextView(this).apply {
                text = glyph
                textSize = size.toFloat()
                setTextColor(color)
                setShadowLayer(dp(8).toFloat(), 0f, 0f, 0x55D94D8A)
                this.gravity = android.view.Gravity.CENTER
                contentDescription = "Decorative heart"
            }, android.widget.FrameLayout.LayoutParams(dp(36), dp(36), gravity))
        }
        floatingHeart("♥", 0xFFE84D91.toInt(), android.view.Gravity.TOP or android.view.Gravity.END, 24)
        floatingHeart("♡", 0xFFD94D9A.toInt(), android.view.Gravity.TOP or android.view.Gravity.START, 28)
        floatingHeart("♥", 0xFFB56AE8.toInt(), android.view.Gravity.BOTTOM or android.view.Gravity.END, 20)
        homeWelcome.addView(portraitStage, LinearLayout.LayoutParams(-1, dp(244)).apply {
            bottomMargin = dp(14)
        })
        heading(homeWelcome, "Abbie", "Your companion, ready when you are")
        note(homeWelcome, "I'm right here. Tap below and let's talk.")
        home.addView(actionButton("START TALKING") { selectedTab = "voice"; getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply(); render(); startVoiceInput() }, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(12) })
        fun homeTileRow(parent: LinearLayout, items: List<Triple<String, String, String>>, actions: List<() -> Unit>) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            parent.addView(row)
            items.forEachIndexed { index, item ->
                val tint = when (item.second.lowercase()) {
                    "network" -> 0xFF2998FF.toInt()
                    "security" -> 0xFF32C987.toInt()
                    "phone" -> 0xFF8B63FF.toInt()
                    "battery" -> 0xFF35CDB4.toInt()
                    "spi_tech" -> 0xFFFFA34D.toInt()
                    else -> 0xFFB388FF.toInt()
                }
                val tileView = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    setPadding(dp(8), dp(13), dp(8), dp(13))
                    background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 18f)
                    elevation = dp(5).toFloat()
                    isFocusable = true
                    isClickable = true
                    setOnClickListener { actions[index]() }
                }
                val iconDisc = android.widget.FrameLayout(this).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(tint, (tint and 0x00FFFFFF) or 0xFF20243A.toInt())
                    ).apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(1), 0x55FFFFFF)
                    }
                    elevation = dp(7).toFloat()
                    addView(AbbieIconView(this@MainActivity, item.second),
                        android.widget.FrameLayout.LayoutParams(dp((30 * iconScale).toInt()), dp((30 * iconScale).toInt()), android.view.Gravity.CENTER))
                }
                tileView.addView(iconDisc, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(5)
                })
                tileView.addView(TextView(this).apply {
                    text = item.second
                    textSize = 12f * fontScale
                    gravity = android.view.Gravity.CENTER
                    setTextColor(uiColor("text"))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, dp(4), 0, dp(2))
                })
                tileView.addView(TextView(this).apply {
                    text = item.third
                    textSize = 10f * fontScale
                    gravity = android.view.Gravity.CENTER
                    setTextColor(uiColor("muted"))
                })
                row.addView(tileView, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(4), 0, dp(4), dp(4))
                })
            }
        }
        val homeShortcuts = card(home)
        heading(homeShortcuts, "Quick access", "Your phone and Abbie at a glance")
        homeTileRow(homeShortcuts, listOf(Triple("battery", "Battery", "Power & health"), Triple("network", "Network", "Connectivity")), listOf({ selectedTab = "battery"; render() }, { selectedTab = "network"; render() }))
        homeTileRow(homeShortcuts, listOf(Triple("phone", "Phone", "Phone tools"), Triple("security", "Security", "Lock screen")), listOf({ selectedTab = "phone"; render() }, { selectedTab = "security"; render() }))
        homeTileRow(homeShortcuts, listOf(Triple("spi_tech", "Spi_tech", "Cloud connection"), Triple("activity", "Activity", "Device events")), listOf({ selectedTab = "connection"; render() }, { selectedTab = "activity"; render() }))
        val homeStatus = card(home)
        heading(homeStatus, "Device overview")
        note(homeStatus, "Battery, network and phone status are available from the Dashboard and Tools tabs.")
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
        voiceCard.background = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply {
                setColor(0xCC1A1A2E.toInt())
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), 0x33FFFFFF)
            },
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x1AFFFFFF, 0x00000000)
            ).apply { cornerRadius = dp(20).toFloat() }
        ))
        voiceCard.elevation = dp(8).toFloat()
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
        note(voiceCard, "Voice activation, spoken alerts, greeting schedules and Android access permissions are managed centrally in Settings. This page is for speaking and conversation actions.")
        sectionButton(voiceCard, "Find my phone") {
            startFindMyPhone()
            voiceStatus.text = getString(R.string.abbie_ui_1094af25)
        }
        sectionButton(voiceCard, "Stop phone finder") {
            stopFindMyPhone()
            voiceStatus.text = getString(R.string.abbie_ui_702adcbc)
        }

        val batteryPage = pages["battery"]!!
        val batterySnapshot = PhoneControlManager.batterySnapshot(this)
        val batteryGauge = ArcGaugeView(this, "BATTERY LEVEL",
            if (batterySnapshot.percent >= 0) batterySnapshot.percent.toString() + "%" else "—",
            if (batterySnapshot.percent >= 0) batterySnapshot.percent / 100f else null,
            if (batterySnapshot.charging) "EXTERNAL POWER CONNECTED" else "RUNNING ON BATTERY",
            0xFF63D8C6.toInt(), batterySnapshot.charging)
        val temperatureGauge = ArcGaugeView(this, "CELL TEMPERATURE",
            batterySnapshot.temperatureC?.let { "%.1f°".format(it) } ?: "—",
            batterySnapshot.temperatureC?.let { (it / 60.0).toFloat().coerceIn(0f, 1f) },
            "BATTERY THERMAL", 0xFFFFB45C.toInt(), false, true, true)
        val voltageFullScaleMv = batteryVoltageFullScaleMv()
        val initialVoltageAverage = averagedBatteryReading("voltage", batterySnapshot.voltageMv?.toDouble())
        val voltageGauge = ArcGaugeView(this, "CELL VOLTAGE",
            initialVoltageAverage?.let { "%.2f V".format(it / 1000.0) } ?: "—",
            initialVoltageAverage?.let { ((it - 3000.0) / (voltageFullScaleMv - 3000.0)).toFloat().coerceIn(0f, 1f) },
            "DEVICE SCALE · " + (voltageFullScaleMv / 1000.0).formatTwo() + " V", 0xFF78BDF4.toInt(), false, true, true)
        val currentGauge = ArcGaugeView(this, "BATTERY CURRENT",
            batterySnapshot.currentMicroA?.let { "%.0f mA".format(it / 1000.0) } ?: "—",
            batterySnapshot.currentMicroA?.let { (kotlin.math.abs(it.toLong()) / 4_000_000f).coerceIn(0f, 1f) },
            "LIVE CURRENT · SIGNED", 0xFF78BDF4.toInt(), false, true)
        val chargingGauge = ArcGaugeView(this, "CHARGE POWER",
            batterySnapshot.chargingPowerW?.let { "%.1f W".format(it) } ?: "—",
            batterySnapshot.chargingPowerW?.let { (it / 30.0).toFloat().coerceIn(0f, 1f) },
            "BATTERY-SIDE ESTIMATE", 0xFF63D8C6.toInt(), batterySnapshot.charging, true)
        val capacityGauge = ArcGaugeView(this, "REMAINING CHARGE",
            batterySnapshot.chargeCounterMah?.let { "$it mAh" } ?: "—",
            batterySnapshot.chargeCounterMah?.let { (it / 6000f).coerceIn(0f, 1f) },
            "CHARGE COUNTER", 0xFF78BDF4.toInt())
        val energyGauge = ArcGaugeView(this, "ENERGY RESERVE",
            batterySnapshot.energyWh?.let { "%.1f Wh".format(it) } ?: "—",
            batterySnapshot.energyWh?.let { (it / 25.0).toFloat().coerceIn(0f, 1f) },
            "ENERGY COUNTER", 0xFF78BDF4.toInt())
        liveBatteryGauge = batteryGauge
        liveTemperatureGauge = temperatureGauge
        liveVoltageGauge = voltageGauge
        liveCurrentGauge = currentGauge
        liveCapacityGauge = capacityGauge
        liveEnergyGauge = energyGauge
        liveChargingGauge = chargingGauge
        val batteryPanel = accentPanel(batteryPage) {
            addView(batteryGauge, LinearLayout.LayoutParams(-1, dp(238)).apply {
                bottomMargin = dp(12)
            })
            fun instrumentSection(title: String, first: View, second: View) {
                val sectionLabel = TextView(this@MainActivity).apply {
                    text = title
                    textSize = 10f
                    letterSpacing = .13f
                    setTextColor(0xFF9EAFBE.toInt())
                    setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD))
                    setPadding(dp(4), dp(10), dp(4), dp(7))
                }
                addView(sectionLabel, LinearLayout.LayoutParams(-1, -2))
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER
                }
                row.addView(first, LinearLayout.LayoutParams(0, dp(174), 1f).apply { rightMargin = dp(6) })
                row.addView(second, LinearLayout.LayoutParams(0, dp(174), 1f).apply { leftMargin = dp(6) })
                addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            }
            instrumentSection("THERMAL  /  ELECTRICAL", temperatureGauge, voltageGauge)
            instrumentSection("LIVE POWER FLOW", currentGauge, chargingGauge)
            instrumentSection("CAPACITY  /  ENERGY RESERVE", capacityGauge, energyGauge)
            temperatureGauge.visibility = if (batterySnapshot.temperatureC != null) View.VISIBLE else View.GONE
            voltageGauge.visibility = if (batterySnapshot.voltageMv != null) View.VISIBLE else View.GONE
            currentGauge.visibility = if (batterySnapshot.currentMicroA != null) View.VISIBLE else View.GONE
            chargingGauge.visibility = if (batterySnapshot.chargingPowerW != null) View.VISIBLE else View.GONE
            capacityGauge.visibility = if (batterySnapshot.chargeCounterMah != null) View.VISIBLE else View.GONE
            energyGauge.visibility = if (batterySnapshot.energyWh != null) View.VISIBLE else View.GONE
            (temperatureGauge.parent as? View)?.visibility =
                if (temperatureGauge.visibility == View.VISIBLE || voltageGauge.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            (currentGauge.parent as? View)?.visibility =
                if (currentGauge.visibility == View.VISIBLE || chargingGauge.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            (capacityGauge.parent as? View)?.visibility =
                if (capacityGauge.visibility == View.VISIBLE || energyGauge.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        }
        val historyCard = card(batteryPage)
        heading(historyCard, "Live battery telemetry", "Session trend · samples collected while Abbie is open")
        val batteryGraph = BatteryHistoryGraphView(this)
        batteryHistorySamples.forEach { batteryGraph.addSample(it) }
        if (batteryHistorySamples.isEmpty()) batteryGraph.addSample(batterySnapshot.percent)
        liveBatteryGraph = batteryGraph
        historyCard.addView(batteryGraph, LinearLayout.LayoutParams(-1, dp(150)))
        note(historyCard, "The graph uses real battery percentage samples collected during this session. It does not invent historical readings.")
        val batteryInfo = card(batteryPage)
        heading(batteryInfo, "Battery diagnostics", "Live readings exposed by Android")
        val batteryDetails = note(batteryInfo, formatBatteryDetails(batterySnapshot), 13f)
        liveBatteryDetails = batteryDetails
        sectionButton(batteryInfo, "↻  Refresh battery instruments") {
            updateLiveMetrics()
        }
        val appPowerCard = card(batteryPage)
        heading(appPowerCard, "App-by-app power usage", "Android battery attribution · all installed apps")
        note(appPowerCard, "Android restricts direct per-app battery statistics for ordinary apps. Abbie opens the system's own battery-usage view so you can inspect app drain without displaying guessed or fabricated rankings.")
        sectionButton(appPowerCard, "Open Android app battery usage") {
            try { startActivity(Intent("android.intent.action.POWER_USAGE_SUMMARY")) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        sectionButton(appPowerCard, "Open Android app usage access") {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        val batteryTip = card(batteryPage)
        heading(batteryTip, "Power-analysis instruments")
        note(batteryTip, "Charging-only instruments appear when external power is connected. Unsupported measurements remain unavailable. Per-app battery attribution is provided by Android's system battery screen because the underlying statistics are protected on standard devices.")

        val network = pages["network"]!!
        heading(card(network), "Network & connections", "Live throughput, cellular radio type and nearby Bluetooth devices.")
        val speedCard = card(network)
        heading(speedCard, "Live internet speed", "One-second measurement from Android traffic counters")
        val speedText = note(speedCard, "Starting live download and upload monitoring…", 13f)
        liveSpeedText = speedText
        note(speedCard, "Updates automatically every second while Abbie is open. Device traffic-counter estimates may show 0 B/s when idle.")
        val wireless = card(network)
        heading(wireless, "Wireless status", "Live device connectivity is shown here. Change wireless preferences only from Settings.")
        val wifiManager = applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        val bluetoothAdapterForSwitch = getSystemService(BluetoothManager::class.java)?.adapter
        val mobileDataEnabled = try {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
                (getSystemService(TELEPHONY_SERVICE) as TelephonyManager).isDataEnabled
            else null
        } catch (_: Exception) { null }
        note(wireless, "Wi-Fi: " + if (wifiManager.isWifiEnabled) "On" else "Off")
        note(wireless, "Bluetooth: " + if (bluetoothAdapterForSwitch?.isEnabled == true) "On" else "Off")
        note(wireless, "Mobile data: " + (mobileDataEnabled?.let { if (it) "On" else "Off" } ?: "Status unavailable"))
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
                                        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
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
        note(lock, "Security preferences and credential management are available in Settings → Privacy & Security.")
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
        val spiTechLed = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFB74D.toInt()) }
            elevation = dp(7).toFloat()
            contentDescription = "Spi_tech connection indicator"
        }
        val spiTechLedLabel = TextView(this).apply { text = "PAIRING / CONNECTION"; textSize = 10f; setTextColor(uiColor("muted")) }
        var spiTechLedAnimator: android.animation.ValueAnimator? = null
        fun updateSpiTechLed(online: Boolean) {
            val prefs = getPreferences(MODE_PRIVATE)
            val paired = prefs.contains(PAIRED_DEVICE_ID)
            val color = if (paired && online) prefs.getInt("spitech_led_paired_color", 0xFF57E7C2.toInt())
                else prefs.getInt("spitech_led_pairing_color", 0xFFFFB74D.toInt())
            spiTechLed.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            spiTechLedLabel.text = when { !paired -> "PAIRING REQUIRED"; online -> "SPI_TECH CONNECTED"; else -> "SPI_TECH DISCONNECTED" }
            spiTechLedAnimator?.cancel()
            spiTechLed.alpha = 1f
            if (paired) {
                val interval = prefs.getInt("spitech_led_interval_ms", 1000).coerceIn(250, 5000)
                spiTechLedAnimator = android.animation.ValueAnimator.ofFloat(0.28f, 1f).apply {
                    duration = interval.toLong()
                    repeatCount = android.animation.ValueAnimator.INFINITE
                    repeatMode = android.animation.ValueAnimator.REVERSE
                    addUpdateListener { spiTechLed.alpha = it.animatedValue as Float }
                    start()
                }
            }
        }
        serverDashboard.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(spiTechLed, LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(10) })
            addView(spiTechLedLabel)
        }, LinearLayout.LayoutParams(-1, dp(34)))
        spiTechConnectionRefreshAction = {
            worker.execute {
                try {
                    val health = getJson("/health")
                    mainHandler.post { updateSpiTechLed(health.optString("whatsapp") == "connected") }
                } catch (_: Exception) {
                    mainHandler.post { updateSpiTechLed(false) }
                }
            }
        }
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
                    mainHandler.post {
                        serverHealth.text = message
                        val online = health.optString("whatsapp") == "connected"
                        val paired = getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)
                        updateSpiTechLed(online)
                    }
                } catch (error: Exception) {
                    mainHandler.post { serverHealth.text = getString(R.string.abbie_server_unavailable, error.message ?: getString(R.string.abbie_ui_22ce1fef)) }
                }
            }
        }
        sectionButton(serverDashboard, "Refresh server dashboard") { refreshServerDashboard() }
        refreshServerDashboard()

        val monitoringCard = card(connection)
        heading(monitoringCard, "Spi_tech Monitoring Centre", "LIVE OPERATIONS · Automatically synchronised · Metadata-only records")
        fun monitoringText(value: String): TextView = TextView(this).apply {
            text = value
            textSize = 12f
            setTextColor(uiColor("muted"))
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(5), 0, dp(10))
        }
        val monitoringStatus = monitoringText(getString(R.string.abbie_monitoring_syncing))
        val monitoringLiveBadge = TextView(this).apply {
            text = getString(R.string.abbie_monitoring_state_sync)
            textSize = 9f
            letterSpacing = .12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFD27A.toInt())
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(0x22FFD27A)
                setStroke(dp(1), 0x66FFD27A)
            }
        }
        fun setMonitoringBadge(labelRes: Int, color: Int) {
            monitoringLiveBadge.text = getString(labelRes)
            monitoringLiveBadge.setTextColor(color)
            monitoringLiveBadge.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor((color and 0x00FFFFFF) or 0x22000000)
                setStroke(dp(1), (color and 0x00FFFFFF) or 0x66000000)
            }
        }
        val monitoringVersions = monitoringText(getString(R.string.abbie_monitoring_initial_versions))
        val monitoringDetails = monitoringText(getString(R.string.abbie_monitoring_initial_summary))
        val monitoringEvents = monitoringText(getString(R.string.abbie_monitoring_initial_events))
        val liveMetricsGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val liveMetricValues = linkedMapOf<String, TextView>()
        fun addLiveMetricRow(first: Pair<String, String>, second: Pair<String, String>) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(first, second).forEach { (key, label) ->
                val metric = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(11), dp(8), dp(11))
                    background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 16f)
                }
                metric.addView(TextView(this).apply {
                    text = label.uppercase(Locale.ROOT)
                    textSize = 9f
                    letterSpacing = .08f
                    setTextColor(uiColor("muted"))
                })
                val value = TextView(this).apply {
                    text = "—"
                    textSize = 20f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(uiColor("text"))
                    setPadding(0, dp(4), 0, 0)
                }
                liveMetricValues[key] = value
                metric.addView(value)
                row.addView(metric, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            liveMetricsGrid.addView(row)
        }
        addLiveMetricRow("server_rss" to "SERVER RSS", "server_heap" to "JS HEAP")
        addLiveMetricRow("uptime" to "UPTIME", "cpu_load" to "CPU LOAD")
        addLiveMetricRow("received" to "RECEIVED · 24H", "processed" to "PROCESSED · 24H")
        addLiveMetricRow("sent" to "SENT · 24H", "failed" to "FAILED · 24H")
        addLiveMetricRow("delivered" to "DELIVERED · 24H", "read" to "READ · 24H")
        addLiveMetricRow("commands" to "COMMANDS DONE", "connection" to "WHATSAPP LINK")
        val monitoringGraph = SpiTechMonitoringGraphView(this).apply {
            setPoints(emptyList())
            contentDescription = "Live three-dimensional Spi_tech activity chart"
        }
        monitoringCard.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(View(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF57E7C2.toInt())
                }
                elevation = dp(5).toFloat()
            }, LinearLayout.LayoutParams(dp(9), dp(9)).apply { rightMargin = dp(8) })
            addView(monitoringStatus, LinearLayout.LayoutParams(0, -2, 1f))
            addView(monitoringLiveBadge)
        })
        val periodStats = linkedMapOf<String, TextView>()
        val periodStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }
        listOf("day" to "TODAY", "week" to "THIS WEEK", "month" to "THIS MONTH").forEach { (period, label) ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(13), dp(8), dp(13))
                background = AbbieDesignSystem.glassSurface(this@MainActivity, selectedTheme, 18f)
                elevation = dp(7).toFloat()
            }
            tile.addView(TextView(this).apply {
                text = label
                textSize = 9f
                letterSpacing = .08f
                setTextColor(uiColor("accent"))
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            val stats = TextView(this).apply {
                text = "—"
                textSize = 11f
                setTextColor(uiColor("text"))
                setPadding(0, dp(7), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
            periodStats[period] = stats
            tile.addView(stats)
            periodStrip.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(3), dp(5), dp(3), dp(8))
            })
        }
        monitoringCard.addView(periodStrip)
        heading(monitoringCard, "Live activity visualisation", "3D event volume · Received, sent and errors · Kampala time")
        monitoringCard.addView(monitoringGraph, LinearLayout.LayoutParams(-1, dp(210)).apply {
            bottomMargin = dp(10)
        })
        heading(monitoringCard, "Spi_tech live metrics", "Server process, WhatsApp activity and remote-command outcomes · 24-hour totals")
        monitoringCard.addView(liveMetricsGrid)
        heading(monitoringCard, "Operational detail")
        monitoringCard.addView(monitoringDetails)
        heading(monitoringCard, "Recent event stream", "Newest records first · Refreshes automatically")
        monitoringCard.addView(monitoringEvents)
        heading(monitoringCard, "Version identification")
        monitoringCard.addView(monitoringVersions)
        monitoringCard.addView(monitoringText(getString(R.string.abbie_monitoring_privacy_retention)))

        var monitoringRefreshInProgress = false
        fun refreshSpiTechMonitoring() {
            if (monitoringRefreshInProgress) return
            val deviceId = getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID, null)
            if (deviceId.isNullOrBlank()) {
                monitoringStatus.text = getString(R.string.abbie_monitoring_pair_required)
                setMonitoringBadge(R.string.abbie_monitoring_state_pair, 0xFFFFD27A.toInt())
                val installed = packageManager.getPackageInfo(packageName, 0)
                monitoringVersions.text = getString(
                    R.string.abbie_monitoring_abbie_unpaired,
                    installed.versionName.orEmpty(),
                    AbbieUpdateManager.versionCode(installed)
                )
                monitoringDetails.text = getString(R.string.abbie_monitoring_no_data_until_pairing)
                periodStats.values.forEach { it.text = getString(R.string.abbie_monitoring_pair_stream) }
                monitoringEvents.text = getString(R.string.abbie_monitoring_no_events)
                monitoringGraph.setPoints(emptyList())
                return
            }
            monitoringRefreshInProgress = true
            monitoringStatus.text = getString(R.string.abbie_monitoring_syncing)
            setMonitoringBadge(R.string.abbie_monitoring_state_sync, 0xFFFFD27A.toInt())
            worker.execute {
                try {
                    val versions = signedRequest("GET", "/api/device/spi-tech/monitoring/versions", null, deviceId)
                    val live = signedRequest("GET", "/api/device/spi-tech/monitoring/live", null, deviceId)
                    val summaries = listOf("day", "week", "month").associateWith { period ->
                        signedRequest("GET", "/api/device/spi-tech/monitoring/summary?period=$period", null, deviceId)
                    }
                    val monthlyReport = signedRequest("GET", "/api/device/spi-tech/monitoring/reports?period=month", null, deviceId)
                    val eventsResponse = signedRequest("GET", "/api/device/spi-tech/monitoring/events?limit=20", null, deviceId)
                    val installed = packageManager.getPackageInfo(packageName, 0)
                    val bot = versions.optJSONObject("spiTech") ?: JSONObject()
                    val dailyTotals = summaries["day"]?.optJSONObject("totals") ?: JSONObject()
                    val weeklyTotals = summaries["week"]?.optJSONObject("totals") ?: JSONObject()
                    val monthlyTotals = summaries["month"]?.optJSONObject("totals") ?: JSONObject()
                    val summaryByPeriod = mapOf("day" to dailyTotals, "week" to weeklyTotals, "month" to monthlyTotals)
                    val trend = monthlyReport.optJSONArray("dailyTrend") ?: JSONArray()
                    val graphPoints = (0 until trend.length()).mapNotNull { index ->
                        val item = trend.optJSONObject(index) ?: return@mapNotNull null
                        SpiTechMonitoringPoint(
                            item.optString("day").takeLast(2),
                            item.optInt("received"),
                            item.optInt("sent"),
                            item.optInt("errors")
                        )
                    }
                    val eventArray = eventsResponse.optJSONArray("events") ?: JSONArray()
                    val eventLines = (0 until eventArray.length()).mapNotNull { index ->
                        val item = eventArray.optJSONObject(index) ?: return@mapNotNull null
                        val type = item.optString("eventType").replace('_', ' ')
                        val scope = item.optString("scope")
                        val outcome = item.optString("outcome")
                        val component = item.optString("component")
                        val duration = item.optInt("durationMs", -1).takeIf { it >= 0 }?.let { " · ${it}ms" }.orEmpty()
                        val detail = item.optString("detail").takeIf { it.isNotBlank() && it != "null" }?.let { " · $it" }.orEmpty()
                        val time = item.optString("createdAt").replace('T', ' ').take(19)
                        getString(R.string.abbie_monitoring_event_line, time, type, scope, "$outcome · $component$duration$detail")
                    }
                    val versionText = getString(
                        R.string.abbie_monitoring_versions,
                        installed.versionName.orEmpty(),
                        AbbieUpdateManager.versionCode(installed),
                        bot.optString("version", "unknown"),
                        bot.optString("build", "unknown"),
                        versions.optString("monitoringApiVersion", "unknown"),
                        versions.optInt("schemaVersion", 0)
                    )
                    val runtime = live.optJSONObject("serverProcess") ?: JSONObject()
                    val whatsapp = live.optJSONObject("whatsapp") ?: JSONObject()
                    val commands = live.optJSONObject("commands") ?: JSONObject()
                    fun mb(bytes: Long): String = if (bytes <= 0L) "—" else String.format(Locale.getDefault(), "%.0f MB", bytes / 1048576.0)
                    val load = runtime.optJSONArray("loadAverage")
                    val uptimeSeconds = live.optLong("uptimeSeconds").coerceAtLeast(0L)
                    val liveValues = mapOf(
                        "server_rss" to mb(runtime.optLong("rssBytes")),
                        "server_heap" to (mb(runtime.optLong("heapUsedBytes")) + " / " + mb(runtime.optLong("heapTotalBytes"))),
                        "uptime" to String.format(Locale.getDefault(), "%dd %02dh", uptimeSeconds / 86400, (uptimeSeconds % 86400) / 3600),
                        "cpu_load" to if (load != null && load.length() > 0) String.format(Locale.getDefault(), "%.2f", load.optDouble(0)) else "—",
                        "received" to whatsapp.optInt("received24h").toString(),
                        "processed" to whatsapp.optInt("processed24h").toString(),
                        "sent" to whatsapp.optInt("sent24h").toString(),
                        "failed" to live.optInt("failures24h").toString(),
                        "delivered" to whatsapp.optInt("delivered24h").toString(),
                        "read" to whatsapp.optInt("read24h").toString(),
                        "commands" to commands.optInt("completed24h").toString(),
                        "connection" to live.optString("connection", "unknown").uppercase(Locale.ROOT)
                    )
                    val detailText = getString(
                        R.string.abbie_monitoring_detail,
                        monthlyTotals.optInt("received"),
                        monthlyTotals.optInt("processed"),
                        monthlyTotals.optInt("sent"),
                        monthlyTotals.optInt("errors"),
                        monthlyTotals.optInt("groupMessages"),
                        monthlyTotals.optInt("privateMessages"),
                        monthlyTotals.optInt("averageProcessingMs"),
                        monthlyTotals.optInt("connectionChanges")
                    )
                    val loadAverage = load?.takeIf { it.length() > 0 }?.optDouble(0)
                    val healthText = SpiTechHealthInsights.build(
                        connection = live.optString("connection", "unknown"),
                        uptimeSeconds = uptimeSeconds,
                        rssBytes = runtime.optLong("rssBytes"),
                        heapUsedBytes = runtime.optLong("heapUsedBytes"),
                        heapTotalBytes = runtime.optLong("heapTotalBytes"),
                        loadAverage = loadAverage,
                        cpuCores = runtime.optInt("cpuCores", 1).coerceAtLeast(1),
                        received = whatsapp.optInt("received24h"),
                        processed = whatsapp.optInt("processed24h"),
                        sent = whatsapp.optInt("sent24h"),
                        failed = live.optInt("failures24h"),
                        sendFailed = whatsapp.optInt("sendFailed24h"),
                        processingFailed = whatsapp.optInt("processingFailed24h"),
                        delivered = whatsapp.optInt("delivered24h"),
                        read = whatsapp.optInt("read24h"),
                        recentEvents = eventLines.filter { it.contains("failed", ignoreCase = true) || it.contains("error", ignoreCase = true) }
                    )
                    val eventText = if (eventLines.isEmpty()) getString(R.string.abbie_monitoring_no_events)
                        else eventLines.joinToString("\n")
                    mainHandler.post {
                        val updatedAt = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date())
                        monitoringStatus.text = getString(R.string.abbie_monitoring_live_updated, updatedAt)
                        setMonitoringBadge(R.string.abbie_monitoring_state_live, 0xFF57E7C2.toInt())
                        periodStats.forEach { (period, view) ->
                            val totals = summaryByPeriod[period] ?: JSONObject()
                            val received = totals.optInt("received")
                            val sent = totals.optInt("sent")
                            val errors = totals.optInt("errors")
                            view.text = getString(
                                R.string.abbie_monitoring_period_stats,
                                resources.getQuantityString(R.plurals.abbie_monitoring_received, received, received),
                                resources.getQuantityString(R.plurals.abbie_monitoring_sent, sent, sent),
                                resources.getQuantityString(R.plurals.abbie_monitoring_errors, errors, errors)
                            )
                        }
                        monitoringGraph.setPoints(graphPoints)
                        updateSpiTechLed(live.optString("connection") == "connected")
                        liveValues.forEach { (key, value) -> liveMetricValues[key]?.text = value }
                        monitoringDetails.text = detailText + "\n\nABBIE'S HEALTH ANALYSIS\n" + healthText
                        monitoringEvents.text = eventText
                        monitoringVersions.text = versionText
                        monitoringRefreshInProgress = false
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        monitoringStatus.text = getString(
                            R.string.abbie_monitoring_sync_failed,
                            error.message ?: getString(R.string.abbie_monitoring_service_unavailable)
                        )
                        setMonitoringBadge(R.string.abbie_monitoring_state_offline, 0xFFFF829B.toInt())
                        monitoringRefreshInProgress = false
                    }
                }
            }
        }
        monitoringRefreshAction = ::refreshSpiTechMonitoring
        refreshSpiTechMonitoring()

        val activity = pages["activity"]!!
        heading(card(activity), "Activity Centre", "A clear timeline of what Abbie and your phone have been doing.")
        val activityStatus = card(activity)
        heading(activityStatus, "Live status", "A quick, read-only overview of this session.")
        status = note(activityStatus, "Refreshing device status…", 12f)
        val pairedNow = getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)
        val listeningNow = getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)
        note(activityStatus, "Spi_tech link: " + if (pairedNow) "Paired" else "Not paired")
        note(activityStatus, "Hands-free listening: " + if (listeningNow) "Enabled" else "Not active")
        note(activityStatus, "Last opened: " + java.text.SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date()))
        val activitySummary = card(activity)
        heading(activitySummary, "Your activity today")
        val savedEvents = try { JSONArray(getPreferences(MODE_PRIVATE).getString("abbie_activity_events", "[]")) } catch (_: Exception) { JSONArray() }
        val todayKey = java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date())
        val todayCount = (0 until savedEvents.length()).count { index ->
            val eventAt = savedEvents.optJSONObject(index)?.optLong("at", 0L) ?: 0L
            eventAt > 0L && java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date(eventAt)) == todayKey
        }
        note(activitySummary, "$todayCount recorded events today · ${savedEvents.length()} recent events saved", 13f)
        val activityTimeline = card(activity)
        heading(activityTimeline, "Recent activity", "Important moments appear here as they happen.")
        if (savedEvents.length() == 0) {
            note(activityTimeline, "No activity has been recorded yet. Abbie will add entries as you use the app.", 12f)
        } else {
            for (index in 0 until minOf(savedEvents.length(), 20)) {
                val event = savedEvents.optJSONObject(index) ?: continue
                val eventRow = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(10), 0, dp(10))
                }
                val eventTitle = TextView(this).apply {
                    text = event.optString("title", "Activity")
                    textSize = 14f * fontScale
                    setTextColor(uiColor("text"))
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                eventRow.addView(eventTitle)
                eventRow.addView(TextView(this).apply {
                    text = event.optString("detail", "")
                    textSize = 12f * fontScale
                    setTextColor(uiColor("muted"))
                    setPadding(0, dp(3), 0, dp(3))
                })
                val eventAt = event.optLong("at", 0L)
                eventRow.addView(TextView(this).apply {
                    text = if (eventAt > 0L) java.text.SimpleDateFormat("EEE, d MMM · h:mm a", Locale.getDefault()).format(java.util.Date(eventAt)) else "Time unavailable"
                    textSize = 10f * fontScale
                    setTextColor(uiColor("accent"))
                })
                activityTimeline.addView(eventRow)
                if (index < minOf(savedEvents.length(), 20) - 1) {
                    activityTimeline.addView(View(this).apply { setBackgroundColor(uiColor("border")) }, LinearLayout.LayoutParams(-1, dp(1)))
                }
            }
        }
        sectionButton(activityTimeline, "Clear activity history") {
            AlertDialog.Builder(this)
                .setTitle("Clear activity history?")
                .setMessage("This removes Abbie's saved activity timeline. It does not delete conversations or change any settings.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear history") { _, _ ->
                    getPreferences(MODE_PRIVATE).edit().remove("abbie_activity_events").apply()
                    render()
                }
                .show()
        }
        val activityActions = card(activity)
        heading(activityActions, "Continue with Abbie")
        note(activityActions, "Jump straight back into a voice session. Your permissions and configuration remain in Settings.")
        sectionButton(activityActions, "Open Speaking") {
            selectedTab = "voice"
            getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab", selectedTab).apply()
            render()
        }

        val settings = pages["settings"]!!
        val settingsIntro = card(settings)
        heading(settingsIntro, "Settings", "Your control centre for Abbie")
        note(settingsIntro, "Choose a category to manage appearance, layout, Floating Aura, voice, notifications, connections and permissions.")
        val settingsGroupHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val settingsGroups = linkedMapOf<String, LinearLayout>()
        fun addSettingsGroup(key: String, title: String, description: String) {
            val group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val groupHeading = card(group); heading(groupHeading, title, description)
            settingsGroups[key] = group; settingsGroupHost.addView(group, LinearLayout.LayoutParams(-1, -2))
        }
        addSettingsGroup("appearance", "Appearance & Layout Studio", "Choose a professional preset, then fine-tune the interface.")
        addSettingsGroup("floating", "Floating Aura", "Manage the floating dashboard, its controls and position.")
        addSettingsGroup("voice", "Voice & Sound", "Control speech, listening and sound levels.")
        addSettingsGroup("notifications", "Notifications", "Choose which alerts Abbie announces and how notification events are handled.")
        addSettingsGroup("connections", "Connections", "Manage Spi_tech pairing and remote-control behaviour.")
        addSettingsGroup("system", "System & Maintenance", "Updates, device usage and app maintenance.")
        addSettingsGroup("privacy", "Permissions & Privacy", "Review and manage Android access.")
        val settingsCategoryBar = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(0, dp(4), 0, dp(10)) }
        val settingsCategoryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val categoryLabels = listOf("appearance" to "Appearance", "floating" to "Floating Aura", "voice" to "Voice", "notifications" to "Notifications", "connections" to "Connections", "system" to "System", "privacy" to "Privacy")
        val categoryButtons = linkedMapOf<String, TextView>()
        fun selectSettingsCategory(key: String) {
            settingsGroups.forEach { (groupKey, group) -> group.visibility = if (groupKey == key) View.VISIBLE else View.GONE }
            getPreferences(MODE_PRIVATE).edit().putString("abbie_settings_category", key).apply()
            categoryButtons.forEach { (buttonKey, button) -> val active = buttonKey == key; button.setTextColor(if (active) uiColor("accent") else uiColor("muted")); button.background = GradientDrawable().apply { setColor(if (active) (uiColor("accent") and 0x263FFFFF) else uiColor("tile")); cornerRadius = dp(18).toFloat(); setStroke(dp(1), if (active) uiColor("accent") else uiColor("border")) } }
        }
        categoryLabels.forEach { (key, label) -> val button = TextView(this).apply { text = label; textSize = 12f; gravity = android.view.Gravity.CENTER; setPadding(dp(14), dp(10), dp(14), dp(10)); isFocusable = true; setOnClickListener { selectSettingsCategory(key) } }; categoryButtons[key] = button; settingsCategoryRow.addView(button, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(7) }) }
        settingsCategoryBar.addView(settingsCategoryRow); settings.addView(settingsCategoryBar); settings.addView(settingsGroupHost)
        selectSettingsCategory(getPreferences(MODE_PRIVATE).getString("abbie_settings_category", "appearance") ?: "appearance")

        val auraPrefs = getSharedPreferences("floating_aura", MODE_PRIVATE)
        val overlayCard = card(settingsGroups["floating"]!!)
        heading(overlayCard, "Floating aura controls", "Show, hide or stop Abbie's live circular dashboard.")
        val overlayStatus = note(overlayCard, if (Settings.canDrawOverlays(this)) "Overlay permission: enabled" else "Overlay permission: off — Android must approve display over other apps.")
        sectionButton(overlayCard, "Allow display over other apps") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { overlayStatus.text = getString(R.string.abbie_ui_a5682881) }
        }
        sectionButton(overlayCard, "Show / restore floating aura") {
            if (!Settings.canDrawOverlays(this)) {
                overlayStatus.text = getString(R.string.abbie_ui_6e2f6e44)
                try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            } else {
                auraPrefs.edit().putBoolean(LiveMonitorOverlayService.KEY_ACTIVE, true)
                    .putBoolean(LiveMonitorOverlayService.KEY_HIDDEN, false).apply()
                startForegroundService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_SHOW))
                overlayStatus.text = getString(R.string.abbie_aura_visible_status)
            }
        }
        sectionButton(overlayCard, "Hide floating aura") {
            if (auraPrefs.getBoolean(LiveMonitorOverlayService.KEY_ACTIVE, false)) {
                startService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_HIDE))
                overlayStatus.text = getString(R.string.abbie_aura_hidden_status)
            } else overlayStatus.text = getString(R.string.abbie_aura_stopped_status)
        }
        sectionButton(overlayCard, "Stop floating aura") {
            startService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_STOP))
            overlayStatus.text = getString(R.string.abbie_aura_stopped)
        }

        val overlaySettings = card(settingsGroups["floating"]!!)
        heading(overlaySettings, "Device & floating panel", "Configure the aura dashboard and its persistent behaviour.")
        settingSwitch(overlaySettings, "Restore aura after phone restart", "Automatically restore the dashboard after reboot when Android's overlay permission is still enabled.",
            auraPrefs.getBoolean("launch_on_boot", false)) { enabled ->
            auraPrefs.edit().putBoolean("launch_on_boot", enabled).apply()
        }
        settingSwitch(overlaySettings, "Battery hand", "Gold hand · battery charge from 0 to 100 percent.", auraPrefs.getBoolean("show_battery_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_battery_hand", enabled).apply()
            refreshFloatingAura()
        }
        settingSwitch(overlaySettings, "Mobile-data hand", "Cyan hand · data transferred since boot; one full turn represents 1 GB.", auraPrefs.getBoolean("show_data_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_data_hand", enabled).apply()
            refreshFloatingAura()
        }
        settingSwitch(overlaySettings, "Cellular-signal hand", "Violet hand · signal strength from zero to four bars. Android may report unavailable on some devices.", auraPrefs.getBoolean("show_signal_hand", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_signal_hand", enabled).apply()
            refreshFloatingAura()
        }
        settingSwitch(overlaySettings, "Orbital ring", "Show or hide the static outer ring around the three metric hands.", auraPrefs.getBoolean("show_ring_aura", true)) { enabled ->
            auraPrefs.edit().putBoolean("show_ring_aura", enabled).apply()
            refreshFloatingAura()
        }
        val overlaySettingsStatus = note(overlaySettings, "The floating panel is draggable, snaps to screen edges and remembers its position. Choose one of the three fixed size presets.")
        sectionButton(overlaySettings, "Small · 120 dp") { setFloatingAuraSize(0, overlaySettingsStatus) }
        sectionButton(overlaySettings, "Medium · 144 dp") { setFloatingAuraSize(1, overlaySettingsStatus) }
        sectionButton(overlaySettings, "Large · 168 dp") { setFloatingAuraSize(2, overlaySettingsStatus) }

        sectionButton(overlaySettings, "Floating Aura shape · " + when (auraPrefs.getInt("shape_mode", 0)) {
            1 -> "Rounded square"
            2 -> "Hexagon"
            else -> "Circle"
        }) {
            val shapes = arrayOf("Circle", "Rounded square", "Hexagon")
            AlertDialog.Builder(this).setTitle("Floating Aura shape")
                .setSingleChoiceItems(shapes, auraPrefs.getInt("shape_mode", 0).coerceIn(0, 2)) { dialog, which ->
                    auraPrefs.edit().putInt("shape_mode", which).apply()
                    refreshFloatingAura()
                    overlaySettingsStatus.text = "Floating Aura shape updated."
                    dialog.dismiss()
                    render()
                }.setNegativeButton("Cancel", null).show()
        }
        fun addAuraColorPicker(title: String, preferenceKey: String, defaultColor: Int) {
            val names = arrayOf("Amber", "Cyan", "Violet", "Ice blue", "Emerald", "Rose", "White")
            val values = intArrayOf(
                android.graphics.Color.parseColor("#FFFFB45C"),
                android.graphics.Color.parseColor("#FF70D9C8"),
                android.graphics.Color.parseColor("#FFA78BFA"),
                android.graphics.Color.parseColor("#FF7DD3FC"),
                android.graphics.Color.parseColor("#FF4ADE80"),
                android.graphics.Color.parseColor("#FFFB7185"),
                android.graphics.Color.parseColor("#FFF5F5F5")
            )
            val current = auraPrefs.getInt(preferenceKey, defaultColor)
            val selected = values.indexOf(current).coerceAtLeast(0)
            sectionButton(overlaySettings, "$title color · " + names[selected]) {
                AlertDialog.Builder(this).setTitle("$title color")
                    .setSingleChoiceItems(names, selected) { dialog, which ->
                        auraPrefs.edit().putInt(preferenceKey, values[which]).apply()
                        refreshFloatingAura()
                        overlaySettingsStatus.text = "$title color updated."
                        dialog.dismiss()
                        render()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        addAuraColorPicker("Battery hand", "color_battery", android.graphics.Color.parseColor("#FFFFB45C"))
        addAuraColorPicker("Mobile-data hand", "color_data", android.graphics.Color.parseColor("#FF70D9C8"))
        addAuraColorPicker("Cellular-signal hand", "color_signal", android.graphics.Color.parseColor("#FFA9C0C9"))
        addAuraColorPicker("Outer ring", "color_ring", android.graphics.Color.parseColor("#FF70D9C8"))

        val voiceChoiceSettings = card(settingsGroups["voice"]!!)
        heading(voiceChoiceSettings, "Abbie's voice", "Choose a voice installed by your Android text-to-speech engine. Abbie's personality remains a warm, cheerful, thoughtful 16-year-old younger-sister-style AI companion.")
        val currentVoice = speechOutput?.voice
        val voiceDescription = note(voiceChoiceSettings,
            currentVoice?.let { it.name + " · " + it.locale.displayName + if (it.isNetworkConnectionRequired) " · Online" else " · On-device" }
                ?: "Android's default voice", 12f)
        sectionButton(voiceChoiceSettings, "Choose speaking voice") {
            val engine = speechOutput
            val voices = engine?.voices.orEmpty().sortedWith(
                compareByDescending<android.speech.tts.Voice> { it.locale.language == Locale.getDefault().language }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            if (engine == null || voices.isEmpty()) {
                voiceDescription.text = "No voices are available. Install one in Android Text-to-speech settings."
            } else {
                val labels = voices.map { voice ->
                    voice.name + " · " + voice.locale.displayName + if (voice.isNetworkConnectionRequired) " · Online" else " · On-device"
                }.toTypedArray()
                val selectedIndex = voices.indexOfFirst { it.name == engine.voice?.name }.coerceAtLeast(0)
                AlertDialog.Builder(this)
                    .setTitle("Abbie's speaking voice")
                    .setSingleChoiceItems(labels, selectedIndex) { dialog, which ->
                        val chosen = voices[which]
                        if (engine.setVoice(chosen) == TextToSpeech.SUCCESS) {
                            getPreferences(MODE_PRIVATE).edit().putString("abbie_tts_voice_name", chosen.name).apply()
                            voiceDescription.text = labels[which]
                            speak("Hey! It's Abbie. I'm right here with you.")
                        } else {
                            voiceDescription.text = "Android could not activate that voice. Please choose another."
                        }
                        dialog.dismiss()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        sectionButton(voiceChoiceSettings, "Open Android voice installation") {
            try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }

        val assistantSettings = card(settingsGroups["voice"]!!)
        heading(assistantSettings, "Phone assistant shortcut", "Set Abbie as the default digital assistant to use the A001SH assistant shortcut.")
        note(assistantSettings, "Android decides which key or gesture launches the default assistant. After Abbie is selected, use the shortcut configured by your phone.")
        sectionButton(assistantSettings, "Set Abbie as default assistant") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = getSystemService(android.app.role.RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                    if (roleManager.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                        speak("I'm already your phone's default assistant.")
                    } else {
                        try { startActivityForResult(roleManager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT), 4107) }
                        catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                    }
                } else startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } else startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
        sectionButton(assistantSettings, "Open Android default assistant settings") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }

        val voiceAccessSettings = card(settingsGroups["voice"]!!)
        heading(voiceAccessSettings, "Voice & notification access", "Manage the permissions required for background voice and notification announcements.")
        sectionButton(voiceAccessSettings, "Open notification access settings") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        sectionButton(voiceAccessSettings, "Allow Abbie to stay active in the background") {
            val power = getSystemService(POWER_SERVICE) as android.os.PowerManager
            if (power.isIgnoringBatteryOptimizations(packageName)) speak("Background battery optimisation is already disabled for Abbie.")
            else startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        sectionButton(voiceAccessSettings, "Allow saved-contact calls") {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
            else speak("Contacts permission is already enabled.")
        }
        sectionButton(voiceAccessSettings, "Allow flashlight control") {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            else speak("Camera permission is already enabled.")
        }

        val soundCard = card(settingsGroups["voice"]!!)
        heading(soundCard, "Voice & sound", "Personalise Abbie’s speech and event sound intensity. Android and speaker hardware remain the final output limits.")
        settingSlider(soundCard, "Abbie voice level", "0–150% speech gain. Other apps duck briefly while Abbie speaks; their volume is then restored.", AbbieAudio.VOICE_VOLUME, 100)
        settingSlider(soundCard, "Notification announcement level", "0–150% speech gain for spoken alerts. Other apps duck briefly and resume at their prior level.", AbbieAudio.NOTIFICATION_VOLUME, 100)
        sectionButton(soundCard, "Test Abbie's voice") {
            speak("Hello! This is Abbie. Can you hear me clearly?")
        }

        val policyManager = getSystemService(NotificationManager::class.java)
        val hasNotificationPolicyAccess = policyManager.isNotificationPolicyAccessGranted
        note(soundCard, if (hasNotificationPolicyAccess)
            "Do Not Disturb access: granted. Abbie can temporarily lift DND for announcements when enabled."
        else "Do Not Disturb access: not granted. Android requires you to approve this special access.")
        sectionButton(soundCard, "Open Do Not Disturb access settings") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {}
        }
        settingSwitch(soundCard, "Allow Abbie announcements through Do Not Disturb",
            "Temporarily lift DND for Abbie announcements, then restore the previous DND filter. Requires Android's notification policy access.",
            getPreferences(MODE_PRIVATE).getBoolean("abbie_dnd_priority_enabled", false) && hasNotificationPolicyAccess) { enabled ->
            if (enabled && !policyManager.isNotificationPolicyAccessGranted) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("abbie_dnd_priority_enabled", false).apply()
                try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (_: Exception) {}
            } else {
                getPreferences(MODE_PRIVATE).edit().putBoolean("abbie_dnd_priority_enabled", enabled).apply()
            }
        }

        val updateCard = card(settingsGroups["system"]!!)
        heading(updateCard, "Updates & maintenance", "Check GitHub for signed Abbie releases. The update is downloaded into temporary cache, verified, and removed after Android receives it. Android 10 may ask you to allow Abbie to install updates.")
        val updateStatus = note(updateCard, "Update status has not been checked yet.", 12f)
        var availableAbbieRelease: AbbieUpdateManager.Release? = null
        val installUpdate = actionButton("INSTALL UPDATE") {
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
            updateStatus.text = getString(R.string.abbie_update_checking_official_feed)
            installUpdate.visibility = View.GONE
            worker.execute {
                var connection: HttpURLConnection? = null
                try {
                    val apiUrl = URL("https://api.github.com/repos/Nasif-Spica-Rollins-Ug/spi-tech/releases/latest")
                    connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000
                        readTimeout = 20000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                        setRequestProperty("User-Agent", "Abbie-Android")
                    }
                    if (connection.responseCode !in 200..299) throw IllegalStateException("Release check failed (HTTP ${connection.responseCode}).")
                    val releaseInfo = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    val assets = releaseInfo.optJSONArray("assets") ?: JSONArray()
                    var manifestUrl: String? = null
                    for (index in 0 until assets.length()) {
                        val asset = assets.optJSONObject(index) ?: continue
                        if (asset.optString("name") == "abbie-update.json") {
                            manifestUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                    val safeManifestUrl = manifestUrl?.takeIf { it.startsWith("https://github.com/") }
                        ?: throw IllegalStateException("The latest release has no valid Abbie update manifest.")
                    val manifestConnection = (URL(safeManifestUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000
                        readTimeout = 20000
                        setRequestProperty("User-Agent", "Abbie-Android")
                    }
                    val manifest = try {
                        if (manifestConnection.responseCode !in 200..299)
                            throw IllegalStateException("Update manifest download failed (HTTP ${manifestConnection.responseCode}).")
                        JSONObject(manifestConnection.inputStream.bufferedReader().use { it.readText() })
                    } finally { manifestConnection.disconnect() }
                    val version = manifest.optString("version")
                    val versionCode = manifest.optLong("versionCode", 0L)
                    val downloadUrl = manifest.optString("downloadUrl")
                    val checksum = manifest.optString("sha256")
                    val installedInfo = packageManager.getPackageInfo(packageName, 0)
                    val currentCode = AbbieUpdateManager.versionCode(installedInfo)
                    val installedVersion = installedInfo.versionName.orEmpty()
                    check(version.isNotBlank() && versionCode > 0L) {
                        "The published update manifest has missing version information."
                    }
                    check(downloadUrl.startsWith("https://github.com/") &&
                        checksum.matches(Regex("[a-fA-F0-9]{64}"))) {
                        "The published update manifest has an invalid download URL or checksum."
                    }
                    val release = if (versionCode > currentCode) {
                        AbbieUpdateManager.Release(version, manifest.optString("notes"), downloadUrl, versionCode, checksum)
                    } else null
                    val message = when {
                        release != null -> getString(R.string.abbie_update_available, version, installedVersion)
                        versionCode < currentCode ->
                            getString(R.string.abbie_update_newer_than_latest, installedVersion, currentCode, version, versionCode)
                        else -> getString(R.string.abbie_update_up_to_date)
                    }
                    mainHandler.post {
                        availableAbbieRelease = release
                        updateStatus.text = release?.notes?.takeIf { it.isNotBlank() }
                            ?.let { getString(R.string.abbie_update_status_notes, message, it) } ?: message
                        installUpdate.visibility = if (release == null) View.GONE else View.VISIBLE
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        availableAbbieRelease = null
                        installUpdate.visibility = View.GONE
                        updateStatus.text = getString(R.string.abbie_update_failed,
                            error.message ?: getString(R.string.abbie_ui_64a2c62f))
                    }
                } finally { connection?.disconnect() }
            }
        }
        updateCard.addView(installUpdate, LinearLayout.LayoutParams(-1, dp(48)))
        note(updateCard, "Updates use the official public release feed and retain the installed signing certificate. No pairing is required. Android always controls the final installation confirmation.")

        val notificationSettings = card(settingsGroups["notifications"]!!)
        heading(notificationSettings, "Notifications & alerts", "Choose what Abbie announces and when.")
        settingSwitch(notificationSettings, "Spoken notifications", "Announce app names and alert types only; never read message previews.",
            getPreferences(MODE_PRIVATE).getBoolean("spoken_notifications_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("spoken_notifications_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Alarm alerts", "Announce alarm notifications. Incoming calls are handled separately by Abbie's call assistant.", getPreferences(MODE_PRIVATE).getBoolean("notify_calls_alarms", true)) {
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
        settingSwitch(notificationSettings, "Welcome after 10 minutes away", "Speak a welcome when the screen is unlocked after at least ten minutes away.", getPreferences(MODE_PRIVATE).getBoolean("unlock_welcome_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("unlock_welcome_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Low-battery warnings", "Announce low-battery milestones without repeating every percentage.", getPreferences(MODE_PRIVATE).getBoolean("battery_low_alerts_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("battery_low_alerts_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Charging announcements", "Announce charging, unplugging and charge milestones.", getPreferences(MODE_PRIVATE).getBoolean("battery_charging_alerts_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("battery_charging_alerts_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Battery health and temperature warnings", "Announce Android-reported overheating, temperature and battery-health warnings.", getPreferences(MODE_PRIVATE).getBoolean("battery_health_alerts_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("battery_health_alerts_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Internet connection announcements", "Announce confirmed loss and restoration of internet connectivity.", getPreferences(MODE_PRIVATE).getBoolean("network_announcements_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("network_announcements_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Bluetooth announcements", "Announce Bluetooth state changes, device connections and completed searches.", getPreferences(MODE_PRIVATE).getBoolean("bluetooth_announcements_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("bluetooth_announcements_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Flashlight announcements", "Announce when the flashlight is switched on or off.", getPreferences(MODE_PRIVATE).getBoolean("flashlight_announcements_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("flashlight_announcements_enabled", it).apply()
        }
        settingSwitch(notificationSettings, "Greeting when Abbie opens", "Speak a short greeting when you launch Abbie; opening Settings from the floating aura does not trigger it.",
            getPreferences(MODE_PRIVATE).getBoolean("greet_on_app_open", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("greet_on_app_open", it).apply()
        }
        settingSwitch(notificationSettings, "Hourly aura greetings", "A fresh greeting at the start of each hour.", getPreferences(MODE_PRIVATE).getBoolean("hourly_aura_enabled", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("hourly_aura_enabled", it).apply()
            if (it) AbbieHourlyScheduler.scheduleNext(this) else AbbieHourlyScheduler.cancel(this)
        }
        settingSwitch(notificationSettings, "Welcome after phone reboot", "Abbie greets you once after Android finishes booting.", getPreferences(MODE_PRIVATE).getBoolean(AbbieAudio.BOOT_WELCOME_ENABLED, true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean(AbbieAudio.BOOT_WELCOME_ENABLED, it).apply()
        }

        val backgroundSettings = card(settingsGroups["voice"]!!)
        heading(backgroundSettings, "Voice activation & interaction")
        settingSwitch(backgroundSettings, "Hands-free voice activation", "Keep listening for Abbie when enabled; uses microphone and battery.", getPreferences(MODE_PRIVATE).getBoolean("always_listening_enabled", false)) {
            setAlwaysListeningEnabled(it)
        }

        val appUsageCard = card(settingsGroups["system"]!!)
        heading(appUsageCard, "App data & battery usage", "Use Android's own per-app usage attribution.")
        note(appUsageCard, "Abbie does not request the protected PACKAGE_USAGE_STATS permission. Release lint flags it as a protected permission for third-party apps, and I will not suppress that finding. Android's system screens provide the authoritative per-app mobile-data and battery-usage views.")
        sectionButton(appUsageCard, "Open Android mobile data usage") {
            try { startActivity(Intent("android.settings.DATA_USAGE_SETTINGS")) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
        sectionButton(appUsageCard, "Open Android battery usage") {
            try { startActivity(Intent("android.intent.action.POWER_USAGE_SUMMARY")) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }

        val themeCard = card(settingsGroups["appearance"]!!)
        heading(themeCard, "Appearance & Layout Studio", "Select a professional preset, then adjust the overall interface scale.")
        listOf("hybrid" to "Graphite · teal · mist", "professional" to "Graphite · steel · teal", "dark" to "Graphite · silver · slate", "samsung" to "Graphite · ice blue · teal").forEach { choice ->
            val selected = selectedTheme == choice.first
            val themeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    setColor(if (selected) (uiColor("accent") and 0x22FFFFFF) else uiColor("surface"))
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
        note(themeCard, "Current preset: " + (layoutPrefs.getString("abbie_layout_preset", "balanced") ?: "balanced").replaceFirstChar { it.uppercase() })
        sectionButton(themeCard, "Compact preset") { layoutPrefs.edit().putString("abbie_layout_preset", "compact").putFloat("abbie_layout_scale", 0.90f).apply(); render() }
        sectionButton(themeCard, "Balanced preset") { layoutPrefs.edit().putString("abbie_layout_preset", "balanced").putFloat("abbie_layout_scale", 1.00f).apply(); render() }
        sectionButton(themeCard, "Spacious preset") { layoutPrefs.edit().putString("abbie_layout_preset", "spacious").putFloat("abbie_layout_scale", 1.10f).apply(); render() }
        val scaleLabel = TextView(this).apply { text = getString(R.string.abbie_interface_scale, (layoutPrefs.getFloat("abbie_layout_scale", 1.0f) * 100).toInt()); textSize = 14f; setTextColor(uiColor("text")); setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(12), 0, dp(4)) }
        themeCard.addView(scaleLabel)
        val scaleControl = SeekBar(this).apply { max = 40; progress = ((layoutPrefs.getFloat("abbie_layout_scale", 1.0f).coerceIn(0.80f, 1.20f) - 0.80f) * 100).toInt(); progressTintList = android.content.res.ColorStateList.valueOf(0xFF9B7BFF.toInt()); thumbTintList = android.content.res.ColorStateList.valueOf(0xFFF5F0FF.toInt()); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF343344.toInt()); elevation = dp(4).toFloat(); setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { scaleLabel.text = getString(R.string.abbie_interface_scale, 80 + value) }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) { val scale = (80 + (seekBar?.progress ?: 20)) / 100f; layoutPrefs.edit().putFloat("abbie_layout_scale", scale).putString("abbie_layout_preset", "custom").apply(); render() } }) }
        themeCard.addView(scaleControl, LinearLayout.LayoutParams(-1, dp(48)))
        fun addLayoutSlider(title: String, key: String, minimum: Int, maximum: Int, defaultValue: Int, suffix: String) {
            val current = layoutPrefs.getInt(key, defaultValue).coerceIn(minimum, maximum)
            val label = TextView(this).apply { text = getString(R.string.abbie_layout_slider_value, title, current, suffix); textSize = 13f * fontScale; setTextColor(uiColor("text")); setTypeface(null, android.graphics.Typeface.BOLD); setPadding(0, dp(10), 0, dp(3)) }
            themeCard.addView(label)
            themeCard.addView(SeekBar(this).apply {
                max = maximum - minimum; progress = current - minimum
                progressTintList = android.content.res.ColorStateList.valueOf(uiColor("accent")); thumbTintList = android.content.res.ColorStateList.valueOf(uiColor("accent"))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { label.text = getString(R.string.abbie_layout_slider_value, title, minimum + value, suffix) }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) { layoutPrefs.edit().putInt(key, minimum + (seekBar?.progress ?: current - minimum)).apply(); render() }
                })
            }, LinearLayout.LayoutParams(-1, dp(44)))
        }
        addLayoutSlider("Text size", "abbie_font_scale", 85, 120, 100, "%")
        addLayoutSlider("Icon size", "abbie_icon_scale", 80, 130, 100, "%")
        addLayoutSlider("Card corner radius", "abbie_card_radius", 12, 32, 22, " dp")
        addLayoutSlider("Card spacing", "abbie_card_spacing", 6, 28, 14, " dp")
        addLayoutSlider("Card padding", "abbie_card_padding", 80, 120, 100, "%")
        note(themeCard, "Scale applies to Abbie’s native layout dimensions. Individual component-level editing will build on this shared layout foundation.")
        sectionButton(themeCard, "Restore original Abbie layout") {
            AlertDialog.Builder(this).setTitle("Restore original layout?").setMessage("This restores Abbie’s original default appearance, interface scale, Floating Aura size and position. Pairing, voice, notification, privacy and other feature settings remain unchanged.").setNegativeButton("Cancel", null).setPositiveButton("Restore defaults") { _, _ ->
                val edit = layoutPrefs.edit().remove("abbie_theme").remove("abbie_layout_scale").remove("abbie_layout_preset").remove("abbie_settings_category").remove("abbie_font_scale").remove("abbie_icon_scale").remove("abbie_card_radius").remove("abbie_card_spacing").remove("abbie_card_padding")
                layoutPrefs.all.keys.filter { it.startsWith("abbie_aura_") }.forEach { edit.remove(it) }
                edit.putString("abbie_theme", "hybrid").putFloat("abbie_layout_scale", 1.0f).putString("abbie_layout_preset", "balanced").apply()
                val floating = getSharedPreferences("floating_aura", MODE_PRIVATE)
                val auraWasActive = floating.getBoolean(LiveMonitorOverlayService.KEY_ACTIVE, false)
                floating.edit().remove("x").remove("y").remove("size_mode").remove("show_battery_hand").remove("show_data_hand").remove("show_signal_hand").remove("show_ring_aura").remove("shape_mode").remove("color_battery").remove("color_data").remove("color_signal").remove("color_ring").apply()
                selectedTheme = "hybrid"
                if (auraWasActive) startService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_RESET_LAYOUT))
                render()
            }.show()
        }
        val phoneRoleSettings = card(settingsGroups["connections"]!!)
        heading(phoneRoleSettings, "Abbie call assistant", "Let Abbie announce incoming callers and handle your three choices.")
        val dialerRoleManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) getSystemService(android.app.role.RoleManager::class.java) else null
        val isAbbieDefaultPhone = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            dialerRoleManager?.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) == true
        } else {
            (getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage == packageName)
        }
        note(phoneRoleSettings, if (isAbbieDefaultPhone)
            "Abbie is your default phone app. Incoming-call controls are enabled."
        else
            "Android must approve Abbie as the default phone app before she can answer, reject, or silence calls directly.")
        sectionButton(phoneRoleSettings, if (isAbbieDefaultPhone) "Abbie is the default phone app" else "Make Abbie the default phone app") {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val manager = getSystemService(android.app.role.RoleManager::class.java)
                    if (manager != null && manager.isRoleAvailable(android.app.role.RoleManager.ROLE_DIALER)) {
                        startActivityForResult(manager.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER), 7410)
                    } else {
                        speak("Android does not offer the phone app role on this device.")
                    }
                } else {
                    startActivity(Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                        .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName))
                }
            } catch (_: Exception) {
                speak("Please open Android default apps settings and choose Abbie as the phone app.")
                try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) {}
            }
        }
        sectionButton(phoneRoleSettings, "Check call assistant setup") {
            val grantedMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            speak(if (isAbbieDefaultPhone && grantedMic)
                "Call assistant is ready. I'll announce the caller and listen for pick up, hang up, or mute."
            else if (!isAbbieDefaultPhone)
                "Choose Abbie as your default phone app first. Android requires your approval."
            else
                "Allow microphone access in Settings so I can hear your spoken call choice. The three on-screen buttons will still work.")
        }

        val ledSettings = card(settingsGroups["connections"]!!)
        heading(ledSettings, "Spi_tech pairing LED", "Configure the paired and pairing-required colours and automatic pulse interval.")
        val ledPrefs = getPreferences(MODE_PRIVATE)
        val ledPalette = arrayOf("Violet" to 0xFF9B7BFF.toInt(), "Cyan" to 0xFF45D7E8.toInt(), "Green" to 0xFF57E7C2.toInt(), "Amber" to 0xFFFFB74D.toInt(), "Red" to 0xFFFF667D.toInt(), "White" to 0xFFFFFFFF.toInt())
        fun chooseLedColor(title: String, key: String) {
            AlertDialog.Builder(this).setTitle(title).setItems(ledPalette.map { it.first }.toTypedArray()) { _, which ->
                ledPrefs.edit().putInt(key, ledPalette[which].second).apply()
                refreshServerDashboard()
            }.show()
        }
        sectionButton(ledSettings, "Paired colour") { chooseLedColor("Paired colour", "spitech_led_paired_color") }
        sectionButton(ledSettings, "Pairing / disconnected colour") { chooseLedColor("Pairing colour", "spitech_led_pairing_color") }
        sectionButton(ledSettings, "Blink interval") {
            val intervals = arrayOf("0.5 seconds", "1 second", "2 seconds", "3 seconds")
            val values = intArrayOf(500, 1000, 2000, 3000)
            AlertDialog.Builder(this).setTitle("LED pulse interval").setItems(intervals) { _, which ->
                ledPrefs.edit().putInt("spitech_led_interval_ms", values[which]).apply()
            }.show()
        }
        val remoteSettings = card(settingsGroups["connections"]!!)
        heading(remoteSettings, "Connections & remote control", "Control whether this paired phone receives authorized commands from your Spi_tech owner account.")
        settingSwitch(remoteSettings, "Allow remote commands", "Turn off to stop the phone's background command connection. Pairing details remain saved.",
            getPreferences(MODE_PRIVATE).getBoolean("remote_control_enabled", true)) { enabled ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("remote_control_enabled", enabled).apply()
            if (enabled && getPreferences(MODE_PRIVATE).contains(PAIRED_DEVICE_ID)) startRemoteCommandService()
            else stopService(Intent(this, RemoteCommandService::class.java))
        }

        val securitySettings = card(settingsGroups["privacy"]!!)
        heading(securitySettings, "Security & lock screen", "Manage Abbie's optional security features here.")
        note(securitySettings, "Accessibility access: " + if (LockCredentialStore.isAccessibilityEnabled(this)) "Enabled" else "Not enabled")
        sectionButton(securitySettings, "Open Android accessibility settings") {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        }
        sectionButton(securitySettings, "Set PIN / password securely") { showUnlockCredentialDialog(); refreshLock() }
        sectionButton(securitySettings, "Request normal Android unlock") {
            PhoneControlManager.requestUnlock(this) { message -> lockStatus.text = message; speak(message); refreshLock() }
        }
        sectionButton(securitySettings, "Clear saved unlock credential") {
            LockCredentialStore.clear(this); refreshLock()
        }

        val wirelessSettings = card(settingsGroups["connections"]!!)
        heading(wirelessSettings, "Phone connectivity controls", "Android owns these system switches. Abbie opens the relevant Android control screen.")
        note(wirelessSettings, "Wi-Fi: " + if (wifiManager.isWifiEnabled) "On" else "Off")
        sectionButton(wirelessSettings, "Open Wi-Fi settings") {
            try { PhoneControlManager.openWifiControls(this) } catch (_: Exception) {}
        }
        note(wirelessSettings, "Bluetooth: " + if (bluetoothAdapterForSwitch?.isEnabled == true) "On" else "Off")
        sectionButton(wirelessSettings, "Open Bluetooth settings") {
            try { PhoneControlManager.openBluetoothControls(this) } catch (_: Exception) {}
        }
        note(wirelessSettings, "Mobile data: " + (mobileDataEnabled?.let { if (it) "On" else "Off" } ?: "Status unavailable"))
        sectionButton(wirelessSettings, "Open mobile data settings") {
            try { PhoneControlManager.openMobileDataControls(this) } catch (_: Exception) {}
        }

        val permissions = card(settingsGroups["privacy"]!!)
        heading(permissions, "Permissions & privacy", "Abbie asks only when a feature needs access.")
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
        val about = card(activity)
        heading(about, "About Abbie")
        note(about, "Your personal assistant companion, connected to Spi_tech. Some controls depend on Android permissions and system restrictions. Abbie will be honest when a feature is not yet available.")

        val apps = pages["apps"]!!
        heading(card(apps), "Apps", "Your Abbie tools in one place.")
        val appsTools = card(apps)
        tileRow(appsTools,
            listOf(Triple("⌁", "Network", "Wi-Fi & Bluetooth"), Triple("▣", "Phone", "Calls & tools")),
            listOf({ selectedTab = "network"; render() }, { selectedTab = "phone"; render() }))
        tileRow(appsTools,
            listOf(Triple("◇", "Security", "Lock screen"), Triple("☁", "Spi_tech", "Cloud connection")),
            listOf({ selectedTab = "security"; render() }, { selectedTab = "connection"; render() }))
        tileRow(appsTools,
            listOf(Triple("◷", "Activity", "Access & status"), Triple("⊞", "More", "Additional features")),
            listOf({ selectedTab = "activity"; render() }, { selectedTab = "more"; render() }))

        val more = pages["more"]!!
        heading(card(more), "Explore Abbie", "Additional companion information and features.")
        val moreTools = card(more)
        tileRow(moreTools,
            listOf(Triple("⌁", "Network", "Wi-Fi & Bluetooth"), Triple("▣", "Phone", "Calls & tools")),
            listOf({ selectedTab = "network"; render() }, { selectedTab = "phone"; render() }))
        tileRow(moreTools,
            listOf(Triple("◇", "Security", "Lock screen"), Triple("☁", "Spi_tech", "Cloud connection")),
            listOf({ selectedTab = "security"; render() }, { selectedTab = "connection"; render() }))
        tileRow(moreTools,
            listOf(Triple("◷", "Activity", "Access & status")),
            listOf({ selectedTab = "activity"; render() }))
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
            background = AbbieDesignSystem.pageSurface(this@MainActivity, selectedTheme)
        }
        fun isMoreDestination(): Boolean = selectedTab in setOf(
            "apps", "more", "network", "phone", "security", "connection", "activity"
        )
        fun navigationItem(key: String, label: String, rail: Boolean): View {
            val selected = when (key) {
                "apps" -> selectedTab in setOf(
                    "apps", "more", "network", "phone", "security", "connection", "activity"
                )
                else -> selectedTab == key
            }
            return LinearLayout(this).apply {
                orientation = if (rail) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(if (rail) dp(12) else dp(3), dp(10), if (rail) dp(10) else dp(3), dp(10))
                background = GradientDrawable().apply {
                    setColor(if (selected) (uiColor("accent") and 0x33FFFFFF) else Color.TRANSPARENT)
                    cornerRadius = dp(15).toFloat()
                    if (selected) setStroke(dp(1), uiColor("accent"))
                }
                val iconKind = when (key) {
                    "connection" -> "spi_tech"
                    "battery" -> "dashboard"
                    "apps", "more" -> "apps"
                    else -> key
                }
                addView(AbbieIconView(this@MainActivity, iconKind).apply {
                    alpha = if (selected) 1f else 0.72f
                    contentDescription = label
                }, LinearLayout.LayoutParams(dp((34 * iconScale).toInt()), dp((34 * iconScale).toInt())))
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = (if (rail) 12f else 10f) * fontScale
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
                    setStroke(dp(1), uiColor("border"))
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
                Triple("voice", "Speaking", "◉"),
                Triple("battery", "Dashboard", "▦"),
                Triple("apps", "Apps", "⊞")
            ).forEach { item ->
                rail.addView(navigationItem(item.first, item.second, true),
                    LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })
            }
            shell.addView(rail, LinearLayout.LayoutParams(dp(178), -1))
            val mainColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = AbbieDesignSystem.pageSurface(this@MainActivity, selectedTheme)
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
                Triple("battery", "Dashboard", "▦"),
                Triple("apps", "Apps", "⊞")
            ).forEach { item ->
                topNav.addView(navigationItem(item.first, item.second, false),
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
                Triple("battery", "Dashboard", "▦"),
                Triple("apps", "Apps", "⊞")
            ).forEach { item ->
                nav.addView(navigationItem(item.first, item.second, false),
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
        renderedPage = page
        renderedScrollTab = selectedTab
        page.post { page.scrollTo(0, previousScrollY) }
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
        val auraPrefs = getSharedPreferences("floating_aura", MODE_PRIVATE)
        auraPrefs.edit().putInt("size_mode", mode.coerceIn(0, 2)).apply()
        if (auraPrefs.getBoolean(LiveMonitorOverlayService.KEY_ACTIVE, false)) {
            val command = Intent(this, LiveMonitorOverlayService::class.java)
                .setAction(LiveMonitorOverlayService.ACTION_SET_SIZE)
                .putExtra(LiveMonitorOverlayService.EXTRA_SIZE_MODE, mode)
            try {
                startService(command)
                statusView.text = getString(R.string.abbie_aura_size_updated)
            } catch (_: Exception) {
                statusView.text = getString(R.string.abbie_aura_size_failed)
            }
        } else {
            statusView.text = getString(R.string.abbie_aura_size_saved)
        }
    }

    private fun refreshFloatingAura() {
        val auraPrefs = getSharedPreferences("floating_aura", MODE_PRIVATE)
        if (auraPrefs.getBoolean(LiveMonitorOverlayService.KEY_ACTIVE, false)) {
            try {
                startService(Intent(this, LiveMonitorOverlayService::class.java).setAction(LiveMonitorOverlayService.ACTION_REFRESH))
            } catch (_: Exception) { }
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
        recordActivity("Voice session started", "Abbie began listening for a voice request.", "voice")
        homePortrait?.setMood("listening")
        voiceAura?.setState("listening")
        voiceWaveform?.setListening(true)
        voiceAura?.setAudioLevel(0f)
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
                    override fun onRmsChanged(rmsdB: Float) {
                        voiceWaveform?.setRmsLevel(rmsdB)
                        voiceAura?.setAudioLevel(((rmsdB + 2f) / 14f).coerceIn(0f, 1f))
                    }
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
        voiceAura?.setAudioLevel(0f)
        try { voiceRecognizer?.cancel(); voiceRecognizer?.destroy() } catch (_: Exception) { }
        voiceRecognizer = null
        if (resumeHandsFreeAfterVoice) {
            resumeHandsFreeAfterVoice = false
            mainHandler.postDelayed({ startAlwaysListeningService() }, 3500L)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7410) {
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) getSystemService(android.app.role.RoleManager::class.java) else null
            val held = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                manager?.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) == true
            } else {
                getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage == packageName
            }
            speak(if (held) "Thank you. I'm now your phone app. I'll help with incoming calls." else "That's okay. Your existing phone app remains in control. You can enable Abbie call handling later in Settings.")
            render()
            return
        }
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
                val reply = "I can call saved contacts through the dialer, open apps, use the flashlight and camera, set alarms and timers, check battery, tell the time and date, control media volume, find your phone, lock the screen, and open network settings."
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
            command.contains("open camera") || command == "camera" -> {
                val result = PhoneActionExecutor.execute(this, "open_camera")
                voiceStatus.text = result.second
                speak(result.second)
            }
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

    private fun startFindMyPhone() {
        try {
            if (findPhoneRingtone?.isPlaying != true) {
                val uri = Settings.System.DEFAULT_ALARM_ALERT_URI ?: Settings.System.DEFAULT_NOTIFICATION_URI
                findPhoneRingtone = RingtoneLoopPlayer(this).apply { play(uri) }
            }
            phoneVibrator = getSystemService(Vibrator::class.java)
            if (phoneVibrator?.hasVibrator() == true) {
                phoneVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 350), 0))
            }
        } catch (error: Exception) {
            voiceStatus.text = getString(R.string.abbie_phone_finder_error, error.message ?: getString(R.string.abbie_device_restriction))
        }
    }

    private fun stopFindMyPhone() {
        findPhoneRingtone?.stop()
        findPhoneRingtone = null
        try { phoneVibrator?.cancel() } catch (_: Exception) { }
    }

    private fun speak(message: String) {
        val engine = speechOutput ?: return
        var restoreDnd: (() -> Unit)? = null
        val speechFocus = AbbieAudio.requestDuckingFocus(this)
        try {
            homePortrait?.setMood("speaking")
            voiceAura?.setState("speaking")
            voiceWaveform?.setSpeaking(true)
            voiceAura?.setAudioLevel(0f)
            restoreDnd = AbbieAudio.temporarilyOverrideDoNotDisturb(this)
            mainHandler.postDelayed({ try { restoreDnd?.invoke() } catch (_: Exception) { } }, 60_000L)
            engine.setAudioAttributes(AbbieAudio.attributes())
            engine.setOnUtteranceProgressListener(object : AbbieUtteranceProgressListener() {
                private var synthesisAudioFormat = android.media.AudioFormat.ENCODING_PCM_16BIT

                private fun idle() {
                    try { restoreDnd?.invoke() } catch (_: Exception) { }
                    AbbieAudio.abandonDuckingFocus(speechFocus)
                    mainHandler.post {
                        homePortrait?.setMood("idle")
                        voiceAura?.setState("idle")
                        voiceAura?.setAudioLevel(0f)
                        voiceWaveform?.setSpeaking(false)
                    }
                }

                override fun onBeginSynthesis(
                    utteranceId: String?,
                    sampleRateInHz: Int,
                    audioFormat: Int,
                    channelCount: Int
                ) {
                    synthesisAudioFormat = audioFormat
                }

                override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                    if (audio == null || audio.isEmpty()) return
                    val level = calculateTtsAudioLevel(audio, synthesisAudioFormat)
                    mainHandler.post {
                        voiceWaveform?.setTtsAudioLevel(level)
                        voiceAura?.setAudioLevel(level)
                    }
                }

                override fun onStart(utteranceId: String?) {
                    mainHandler.post { voiceWaveform?.setSpeaking(true) }
                }
                override fun onDone(utteranceId: String?) { idle() }
                override fun onError(utteranceId: String?, errorCode: Int) { idle() }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { idle() }
            })
            val result = engine.speak(normalizeAbbieSpeech(message), TextToSpeech.QUEUE_FLUSH, AbbieAudio.volumeBundle(this), "abbie_voice_reply")
            if (result == TextToSpeech.ERROR) {
                voiceWaveform?.setSpeaking(false)
                voiceAura?.setAudioLevel(0f)
                restoreDnd?.invoke()
                AbbieAudio.abandonDuckingFocus(speechFocus)
            }
        } catch (_: Exception) {
            try { restoreDnd?.invoke() } catch (_: Exception) { }
            AbbieAudio.abandonDuckingFocus(speechFocus)
            voiceWaveform?.setSpeaking(false)
            voiceAura?.setAudioLevel(0f)
            homePortrait?.setMood("idle")
            voiceAura?.setState("idle")
        }
    }

    private fun calculateTtsAudioLevel(audio: ByteArray, encoding: Int): Float {
        if (audio.isEmpty()) return 0f
        var sumSquares = 0.0
        var samples = 0
        when (encoding) {
            android.media.AudioFormat.ENCODING_PCM_16BIT -> {
                var index = 0
                while (index + 1 < audio.size) {
                    val low = audio[index].toInt() and 0xFF
                    val high = audio[index + 1].toInt()
                    val sample = ((high shl 8) or low).toShort().toInt() / 32768.0
                    sumSquares += sample * sample
                    samples++
                    index += 2
                }
            }
            android.media.AudioFormat.ENCODING_PCM_8BIT -> {
                audio.forEach { byte ->
                    val sample = ((byte.toInt() and 0xFF) - 128) / 128.0
                    sumSquares += sample * sample
                    samples++
                }
            }
            android.media.AudioFormat.ENCODING_PCM_FLOAT -> {
                val buffer = java.nio.ByteBuffer.wrap(audio)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                while (buffer.hasRemaining()) {
                    val sample = buffer.get().toDouble().coerceIn(-1.0, 1.0)
                    sumSquares += sample * sample
                    samples++
                }
            }
            else -> return 0f
        }
        if (samples == 0) return 0f
        val rms = kotlin.math.sqrt(sumSquares / samples).toFloat()
        return (rms * 3.5f).coerceIn(0f, 1f)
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

    private fun recordActivity(title: String, detail: String, category: String = "general") {
        try {
            val prefs = getPreferences(MODE_PRIVATE)
            val existing = JSONArray(prefs.getString("abbie_activity_events", "[]"))
            val updated = JSONArray().put(JSONObject()
                .put("title", title)
                .put("detail", detail)
                .put("category", category)
                .put("at", System.currentTimeMillis()))
            for (index in 0 until minOf(existing.length(), 39)) {
                val event = existing.optJSONObject(index) ?: continue
                updated.put(event)
            }
            prefs.edit().putString("abbie_activity_events", updated.toString()).apply()
        } catch (_: Exception) {
            // Activity history is helpful context, never a blocker for core assistant features.
        }
    }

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
                            recordActivity("Phone paired with Spi_tech", "This phone completed secure pairing.", "connection")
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
        if (!getPreferences(MODE_PRIVATE).getBoolean("remote_control_enabled", true)) return
        val intent = Intent(this, RemoteCommandService::class.java).setAction(RemoteCommandService.ACTION_START)
        startForegroundService(intent)
        if (::deviceCommandStatus.isInitialized) deviceCommandStatus.text = getString(R.string.abbie_ui_82e33ef8)
    }

    private fun pollForCommands() {
        if (!getPreferences(MODE_PRIVATE).getBoolean("remote_control_enabled", true)) return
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

    private fun formatBatteryDetails(snapshot: PhoneControlManager.BatterySnapshot): String {
        val unavailable = getString(R.string.abbie_unavailable)
        val chargeCounter = snapshot.chargeCounterMah?.let { getString(R.string.abbie_charge_counter_value, it) } ?: unavailable
        val energyCounter = snapshot.energyWh?.let { getString(R.string.abbie_energy_counter_value, it) } ?: unavailable
        val temperature = snapshot.temperatureC?.let { getString(R.string.abbie_temperature_value, it) } ?: unavailable
        val voltage = snapshot.voltageMv?.let { getString(R.string.abbie_cell_voltage_value, it / 1000.0) } ?: unavailable
        val current = snapshot.currentMicroA?.let { getString(R.string.abbie_current_value, it / 1000.0) } ?: unavailable
        val chargePower = snapshot.chargingPowerW?.let { getString(R.string.abbie_charge_power_value, it) } ?: unavailable
        return getString(
            R.string.abbie_battery_details,
            snapshot.health, snapshot.status, snapshot.powerSource, snapshot.technology,
            chargeCounter, energyCounter, temperature, voltage, current, chargePower, snapshot.thermalStatus
        )
    }

    private fun updateLiveMetrics() {
        try {
            val battery = PhoneControlManager.batterySnapshot(this)
            liveBatteryGauge?.update(if (battery.percent >= 0) "${battery.percent}%" else "—",
                if (battery.percent >= 0) battery.percent / 100f else null,
                if (battery.charging) "⚡ CHARGING" else "ON BATTERY", battery.charging)
            val averagedTemperature = averagedBatteryReading("temperature", battery.temperatureC)
            val averagedVoltage = averagedBatteryReading("voltage", battery.voltageMv?.toDouble())
            val averagedCurrent = averagedBatteryReading("current", battery.currentMicroA?.toDouble())
            val averagedChargePower = averagedBatteryReading("charge_power", battery.chargingPowerW)
            liveTemperatureGauge?.update(averagedTemperature?.let { "%.1f°".format(it) } ?: "—",
                averagedTemperature?.let { (it / 60.0).toFloat().coerceIn(0f, 1f) }, "5-READING AVERAGE")
            liveTemperatureGauge?.visibility = if (battery.temperatureC != null) View.VISIBLE else View.GONE
            liveVoltageGauge?.visibility = if (battery.voltageMv != null) View.VISIBLE else View.GONE
            liveCurrentGauge?.visibility = if (battery.currentMicroA != null) View.VISIBLE else View.GONE
            liveChargingGauge?.update(averagedChargePower?.takeIf { battery.charging }?.let { "%.1f W".format(it) } ?: "—",
                averagedChargePower?.takeIf { battery.charging }?.let { (it / 30.0).toFloat().coerceIn(0f, 1f) }, "5-READING CHARGE AVERAGE", battery.charging)
            liveChargingGauge?.visibility = if (battery.charging && averagedChargePower != null) View.VISIBLE else View.GONE
            if (battery.status == "Full" && battery.voltageMv != null && battery.voltageMv >= 3500) {
                getPreferences(MODE_PRIVATE).edit().putInt("battery_voltage_full_scale_mv", battery.voltageMv).apply()
            }
            val voltageFullScale = batteryVoltageFullScaleMv()
            liveVoltageGauge?.update(averagedVoltage?.let { "%.2f V".format(it / 1000.0) } ?: "—",
                averagedVoltage?.let { ((it - 3000.0) / (voltageFullScale - 3000.0)).toFloat().coerceIn(0f, 1f) },
                "DEVICE SCALE · " + (voltageFullScale / 1000.0).formatTwo() + " V")
            liveCurrentGauge?.update(averagedCurrent?.let { "%.0f mA".format(it / 1000.0) } ?: "—",
                averagedCurrent?.let { (kotlin.math.abs(it) / 4_000_000.0).toFloat().coerceIn(0f, 1f) },
                "5-READING SIGNED AVERAGE")
            liveCapacityGauge?.update(battery.chargeCounterMah?.let { "$it mAh" } ?: "—",
                battery.chargeCounterMah?.let { (it / 6000f).coerceIn(0f, 1f) }, "CHARGE COUNTER")
            liveCapacityGauge?.visibility = if (battery.chargeCounterMah != null) View.VISIBLE else View.GONE
            liveEnergyGauge?.update(battery.energyWh?.let { "%.1f Wh".format(it) } ?: "—",
                battery.energyWh?.let { (it / 25.0).toFloat().coerceIn(0f, 1f) }, "ENERGY COUNTER")
            liveEnergyGauge?.visibility = if (battery.energyWh != null) View.VISIBLE else View.GONE
            liveTemperatureGauge?.parent?.let { (it as? View)?.visibility =
                if (liveTemperatureGauge?.visibility == View.VISIBLE || liveVoltageGauge?.visibility == View.VISIBLE) View.VISIBLE else View.GONE }
            liveCurrentGauge?.parent?.let { (it as? View)?.visibility =
                if (liveCurrentGauge?.visibility == View.VISIBLE || liveChargingGauge?.visibility == View.VISIBLE) View.VISIBLE else View.GONE }
            liveCapacityGauge?.parent?.let { (it as? View)?.visibility =
                if (liveCapacityGauge?.visibility == View.VISIBLE || liveEnergyGauge?.visibility == View.VISIBLE) View.VISIBLE else View.GONE }
            liveBatteryDetails?.text = formatBatteryDetails(battery)
            val now = System.currentTimeMillis()
            if (battery.percent >= 0 && (lastBatteryGraphSampleAt == 0L || now - lastBatteryGraphSampleAt >= 60_000L)) {
                if (batteryHistorySamples.lastOrNull() != battery.percent) {
                    batteryHistorySamples.addLast(battery.percent)
                    while (batteryHistorySamples.size > 60) batteryHistorySamples.removeFirst()
                }
                liveBatteryGraph?.addSample(battery.percent)
                lastBatteryGraphSampleAt = now
            }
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
        const val EXTRA_OPEN_SETTINGS = "com.spitech.abbie.extra.OPEN_SETTINGS"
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


class AbbieNotificationListener : android.service.notification.NotificationListenerService() {
    private val speechExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var fallbackTts: TextToSpeech? = null
    private var networkManager: android.net.ConnectivityManager? = null
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private var wasOnline: Boolean? = null
    private var lastBatteryPercent = -1
    private var lastPlugged: Boolean? = null
    private var lastBatteryHealth = -1
    private var batteryHot = false
    private var fullChargeStartedAt = 0L
    private val fullChargeHandler = Handler(Looper.getMainLooper())
    private val fullChargeReminder = object : Runnable {
        override fun run() {
            val preferences = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
            val startedAt = preferences.getLong("battery_full_reminder_started_at", 0L)
            if (startedAt <= 0L || lastPlugged != true || lastBatteryPercent < 100) {
                fullChargeStartedAt = 0L
                preferences.edit().remove("battery_full_reminder_started_at").apply()
                return
            }
            if (System.currentTimeMillis() - startedAt >= 120_000L) {
                fullChargeStartedAt = 0L
                preferences.edit().putBoolean("battery_full_reminder_done_for_session", true)
                    .remove("battery_full_reminder_started_at").apply()
                return
            }
            announce("I'm still fully charged and the cable is connected. Please unplug me when you're ready; I'm waiting here.", "battery_full")
            fullChargeHandler.postDelayed(this, 10_000L)
        }
    }
    private val lastMessageAnnouncements = LinkedHashMap<String, Long>()
    private var deviceEventsRegistered = false
    private var torchCameraId: String? = null
    private var lastTorchState: Boolean? = null
    private var torchCallbackRegistered = false
    private val torchCallback = object : android.hardware.camera2.CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != torchCameraId || !eventSettingEnabled("flashlight_announcements_enabled")) return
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
                    if (sleptMinutes >= 10 && eventSettingEnabled("unlock_welcome_enabled")) {
                        val lines = when (sleptMinutes) {
                            in 10..14 -> listOf("That was a little breather. I'm right here.", "Nice to have you back. What shall we do?")
                            in 15..19 -> listOf("Good to see you again. Ready when you are.", "There you are. I've kept things ready.")
                            in 20..29 -> listOf("Hope that break helped. Let's get going.", "Feeling refreshed? I'm here.")
                            in 30..59 -> listOf("You've been away for a while. I've kept things ready.", "That was a proper break. Good to see you.")
                            else -> listOf("It's been quite a rest. Abbie is here with you.", "Long rest! Let's ease back into things.")
                        }
                        val message = lines[Math.floorMod(System.nanoTime(), lines.size.toLong()).toInt()]
                        announceDeduplicated("sleep_welcome", message)
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> if (eventSettingEnabled("bluetooth_announcements_enabled")) {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_TURNING_ON -> announceDeduplicated("bluetooth_state", "Bluetooth is turning on.")
                        BluetoothAdapter.STATE_ON -> announceDeduplicated("bluetooth_state", "Bluetooth is now on.")
                        BluetoothAdapter.STATE_TURNING_OFF -> announceDeduplicated("bluetooth_state", "Bluetooth is turning off.")
                        BluetoothAdapter.STATE_OFF -> announceDeduplicated("bluetooth_state", "Bluetooth is now off.")
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> if (eventSettingEnabled("bluetooth_announcements_enabled")) {
                    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    val name = try { device?.name?.takeIf { it.isNotBlank() } } catch (_: SecurityException) { null }
                    announceDeduplicated("bluetooth_connected:" + (device?.address ?: "device"),
                        if (name != null) "Bluetooth connected to $name." else "A Bluetooth device connected.")
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> if (eventSettingEnabled("bluetooth_announcements_enabled")) {
                    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    val name = try { device?.name?.takeIf { it.isNotBlank() } } catch (_: SecurityException) { null }
                    announceDeduplicated("bluetooth_disconnected:" + (device?.address ?: "device"),
                        if (name != null) "$name disconnected from Bluetooth." else "A Bluetooth device disconnected.")
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> if (eventSettingEnabled("bluetooth_announcements_enabled"))
                    announceDeduplicated("bluetooth_search", "Searching for nearby Bluetooth devices.")
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> if (eventSettingEnabled("bluetooth_announcements_enabled"))
                    announceDeduplicated("bluetooth_search", "Bluetooth device search finished.")
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED || !spokenNotificationsEnabled()) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
            if (percent < 0) return
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0
            val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
            val preferences = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
            val lowAlertsEnabled = preferences.getBoolean("battery_low_alerts_enabled", true)
            val chargingAlertsEnabled = preferences.getBoolean("battery_charging_alerts_enabled", true)
            val healthAlertsEnabled = preferences.getBoolean("battery_health_alerts_enabled", true)
            val previousPercent = lastBatteryPercent
            val previousPlugged = lastPlugged
            val previousHealth = lastBatteryHealth
            val firstSample = previousPercent < 0

            if (firstSample) {
                preferences.edit()
                    .putInt("battery_drain_milestone_index", AbbieBatteryMilestones.initialDrainIndex(percent, includeCurrent = true))
                    .putInt("battery_charge_milestone_index", AbbieBatteryMilestones.initialChargeIndex(percent, includeCurrent = true))
                    .apply()
            } else if (previousPlugged != plugged) {
                if (plugged) {
                    announce("The charger is connected. I'm feeling that power flow already; let's build my energy back up.", "charger_plugged")
                    preferences.edit()
                        .putInt("battery_charge_milestone_index", AbbieBatteryMilestones.initialChargeIndex(percent, includeCurrent = true))
                        .putBoolean("battery_full_reminder_done_for_session", false)
                        .remove("battery_full_reminder_started_at")
                        .apply()
                    fullChargeStartedAt = 0L
                } else {
                    announce("The charger is disconnected. I'm back on my own power now; stay close if my energy gets low.", "charger_unplugged")
                    preferences.edit()
                        .putInt("battery_drain_milestone_index", AbbieBatteryMilestones.initialDrainIndex(percent, includeCurrent = true))
                        .putBoolean("battery_full_reminder_done_for_session", false)
                        .remove("battery_full_reminder_started_at")
                        .apply()
                    fullChargeHandler.removeCallbacks(fullChargeReminder)
                    fullChargeStartedAt = 0L
                }
            }

            if (!plugged && lowAlertsEnabled) {
                val startIndex = preferences.getInt(
                    "battery_drain_milestone_index",
                    AbbieBatteryMilestones.initialDrainIndex(previousPercent)
                )
                val progress = AbbieBatteryMilestones.drainProgress(percent, startIndex)
                progress.reached.forEach { milestone ->
                    val category = if (milestone <= 5) "battery_critical" else "battery_drain"
                    val message = if (milestone <= 5) {
                        "Only $milestone percent remains. I'm getting worried now; please connect my charger so I don't go dark."
                    } else {
                        "My battery is down to $milestone percent. I'm keeping everything running, but let's plan the next charge."
                    }
                    announce(message, category)
                }
                preferences.edit().putInt("battery_drain_milestone_index", progress.nextIndex).apply()
            }

            if (plugged && chargingAlertsEnabled && percent < 100) {
                val startIndex = preferences.getInt(
                    "battery_charge_milestone_index",
                    AbbieBatteryMilestones.initialChargeIndex(previousPercent)
                )
                val progress = AbbieBatteryMilestones.chargeProgress(percent, startIndex)
                progress.reached.forEach { milestone ->
                    announce("My charge has reached $milestone percent. I'm getting stronger with every step.", "battery_charge")
                }
                preferences.edit().putInt("battery_charge_milestone_index", progress.nextIndex).apply()
            }

            if (chargingAlertsEnabled && plugged && percent >= 100 &&
                !preferences.getBoolean("battery_full_reminder_done_for_session", false)) {
                if (fullChargeStartedAt == 0L) {
                    fullChargeStartedAt = preferences.getLong("battery_full_reminder_started_at", 0L)
                    if (fullChargeStartedAt == 0L) {
                        fullChargeStartedAt = System.currentTimeMillis()
                        preferences.edit().putLong("battery_full_reminder_started_at", fullChargeStartedAt).apply()
                    }
                    fullChargeHandler.removeCallbacks(fullChargeReminder)
                    fullChargeHandler.post(fullChargeReminder)
                }
            } else if (!plugged || percent < 100 || !chargingAlertsEnabled) {
                fullChargeHandler.removeCallbacks(fullChargeReminder)
                fullChargeStartedAt = 0L
                preferences.edit().remove("battery_full_reminder_started_at").apply()
            }

            if (healthAlertsEnabled && health != previousHealth) {
                when (health) {
                    BatteryManager.BATTERY_HEALTH_OVERHEAT -> if (!preferences.getBoolean("battery_hot_announced", false)) {
                        batteryHot = true
                        announce("Android reports that my battery is overheating. Please pause heavy use and let me cool down.", "battery_health")
                        preferences.edit().putBoolean("battery_hot_announced", true).apply()
                    }
                    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE ->
                        announce("My battery reports an over-voltage condition. Please unplug the charger and have the phone checked.", "battery_health")
                    BatteryManager.BATTERY_HEALTH_DEAD ->
                        announce("Android reports a battery failure. Please check the device and avoid relying on it until it is inspected.", "battery_health")
                    BatteryManager.BATTERY_HEALTH_COLD ->
                        announce("My battery is reporting an unusually low temperature. Let the phone return to a normal operating range.", "battery_health")
                    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE ->
                        announce("Android reports a battery health fault. Please check the device.", "battery_health")
                }
            }
            if (healthAlertsEnabled && temperature >= 45.0 && !batteryHot &&
                !preferences.getBoolean("battery_hot_announced", false)) {
                batteryHot = true
                announce("My battery temperature is high. Please stop demanding tasks and let the phone cool down.", "battery_health")
                preferences.edit().putBoolean("battery_hot_announced", true).apply()
            } else if (temperature < 42.0) {
                batteryHot = false
                preferences.edit().putBoolean("battery_hot_announced", false).apply()
            }

            lastBatteryPercent = percent
            lastPlugged = plugged
            lastBatteryHealth = health
        }
    }

    override fun onCreate() {
        super.onCreate()
        fallbackTts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                fallbackTts?.language = Locale.getDefault()
                val savedVoiceName = getSharedPreferences(MainActivity::class.java.simpleName, MODE_PRIVATE).getString("abbie_tts_voice_name", null)
                val fallbackVoices = fallbackTts?.voices.orEmpty()
                val preferredVoice = fallbackVoices.firstOrNull { it.name == savedVoiceName }
                    ?: fallbackVoices.firstOrNull { it.locale.language == Locale.getDefault().language &&
                        (it.name.contains("female", true) || it.name.contains("woman", true)) }
                    ?: fallbackVoices.firstOrNull { it.locale.language == Locale.getDefault().language }
                preferredVoice?.let { fallbackTts?.voice = it }
                fallbackTts?.setSpeechRate(0.98f)
                fallbackTts?.setPitch(1.18f)
            }
        }
        // Device awareness runs in AbbieLivePhoneService, independently of notification access.
    }

    private fun startDeviceEventMonitoring() {
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            filter.addAction(Intent.ACTION_POWER_CONNECTED)
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED)
            registerReceiver(batteryReceiver, filter)
        } catch (_: Exception) { }
        startNetworkMonitoring()
        registerTorchReactions()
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

    override fun onListenerConnected() {
        super.onListenerConnected()
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn != null) {
            val prefix = sbn.key + "|"
            lastMessageAnnouncements.keys.removeAll { it == sbn.key || it.startsWith(prefix) }
        }
        super.onNotificationRemoved(sbn)
    }

    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn == null || !spokenNotificationsEnabled()) return
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName) return
        val notification = sbn.notification ?: return
        if ((notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0) return
        // Ignore persistent media/foreground rows that update continuously (e.g. Phoenix Player).
        if (sbn.isOngoing ||
            (notification.flags and (android.app.Notification.FLAG_ONGOING_EVENT or android.app.Notification.FLAG_FOREGROUND_SERVICE)) != 0 ||
            notification.category == android.app.Notification.CATEGORY_TRANSPORT) return

        // Announce app and sender identity only. Never inspect notification body or message text.
        val appName = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
        val category = notification.category.orEmpty()
        if (category == android.app.Notification.CATEGORY_CALL &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            getSystemService(android.app.role.RoleManager::class.java)
                ?.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) == true) return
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
        val senderName = resolveSavedSenderName(notification)
        announceAppNotification(sbn, appName, type, senderName)
    }

    /**
     * Resolve sender metadata to an exact saved-contact name. Message bodies and previews
     * are never read. If Contacts permission is missing or no exact contact match exists,
     * the announcement uses "Unknown".
     */
    private fun resolveSavedSenderName(notification: android.app.Notification): String {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return "Unknown"
        }
        val extras = notification.extras
        val candidates = mutableListOf<Pair<String?, String?>>()
        // The title is the most common sender field. It is spoken only if it exactly matches
        // a saved contact, so generic titles such as "New message" resolve to Unknown.
        candidates += extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() to null
        // People metadata can represent a whole group, not necessarily the sender. Use it only
        // when Android exposes exactly one person, avoiding guesses about group participants.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                extras?.getStringArrayList(android.app.Notification.EXTRA_PEOPLE_LIST)
                    ?.singleOrNull()?.let { candidates += null to it }
            } catch (_: Exception) { }
        }
        candidates.forEach { (candidateName, candidateUri) ->
            candidateUri?.let { findSavedContactByUri(it) }?.takeIf { it.isNotBlank() }?.let { return it }
            candidateName?.trim()?.takeIf { it.isNotBlank() }
                ?.let { findSavedContactByName(it) }?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return "Unknown"
    }

    private fun findSavedContactByUri(rawUri: String): String? {
        return try {
            val uri = Uri.parse(rawUri)
            val lookupUri: Uri? = when (uri.scheme?.lowercase(Locale.ROOT)) {
                "content" -> android.provider.ContactsContract.Contacts.lookupContact(contentResolver, uri)
                "tel" -> android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI
                    .buildUpon().appendPath(uri.schemeSpecificPart).build()
                "mailto" -> android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI
                    .buildUpon().appendPath(uri.schemeSpecificPart).build()
                else -> null
            }
            lookupUri?.let { querySavedContactDisplayName(it) }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun querySavedContactDisplayName(uri: Uri): String? {
        return contentResolver.query(
            uri,
            arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }

    private fun findSavedContactByName(candidate: String): String? {
        return try {
            contentResolver.query(
                android.provider.ContactsContract.Contacts.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.Contacts.DISPLAY_NAME),
                "${android.provider.ContactsContract.Contacts.DISPLAY_NAME} = ? COLLATE NOCASE",
                arrayOf(candidate),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun announceAppNotification(
        sbn: android.service.notification.StatusBarNotification,
        appName: String,
        type: String,
        senderName: String
    ) {
        val now = System.currentTimeMillis()
        val eventKey = sbn.key + "|" + sbn.postTime
        val previousEvent = lastMessageAnnouncements[eventKey]
        if (previousEvent != null) return
        lastMessageAnnouncements[eventKey] = now

        // Only a genuinely new notification key is spoken; repeated updates to the same row are ignored.
        if (lastMessageAnnouncements.size > 160) {
            val iterator = lastMessageAnnouncements.entries.iterator()
            while (lastMessageAnnouncements.size > 110 && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        val speech = AbbieNotificationAnnouncement.compose(appName, senderName, type)
        val category = when {
            type.contains("call") -> "app_call"
            type.contains("alarm") -> "app_alarm"
            type.contains("message") -> "app_message"
            type.contains("email") -> "app_email"
            type.contains("event") -> "app_event"
            type.contains("social") -> "app_social"
            else -> "app_system"
        }
        announce(speech, category)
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
        val category = when {
            key.startsWith("battery") -> if (key.contains("health") || key.contains("hot")) "battery_health" else "battery_event"
            key.contains("bluetooth") -> "bluetooth"
            key.contains("flashlight") -> "flashlight"
            key.contains("network") -> "network"
            key.contains("sleep") -> "unlock_welcome"
            else -> "device_event"
        }
        announce(message, category)
    }

    private fun eventSettingEnabled(key: String): Boolean =
        getSharedPreferences("MainActivity_preferences", MODE_PRIVATE).getBoolean(key, true)

    private fun spokenNotificationsEnabled(): Boolean =
        getSharedPreferences("MainActivity_preferences", MODE_PRIVATE).getBoolean("spoken_notifications_enabled", true)

    private fun notificationCategoryEnabled(category: String): Boolean {
        val prefs = getSharedPreferences("MainActivity_preferences", MODE_PRIVATE)
        return when (category) {
            android.app.Notification.CATEGORY_CALL -> true
            android.app.Notification.CATEGORY_ALARM -> prefs.getBoolean("notify_calls_alarms", true)
            android.app.Notification.CATEGORY_MESSAGE, android.app.Notification.CATEGORY_SOCIAL ->
                prefs.getBoolean("notify_messages_social", true)
            android.app.Notification.CATEGORY_EMAIL, android.app.Notification.CATEGORY_EVENT ->
                prefs.getBoolean("notify_email_events", true)
            else -> prefs.getBoolean("notify_system_other", true)
        }
    }

    private fun announce(message: String, category: String = "general") {
        if (message.isBlank() || !spokenNotificationsEnabled()) return
        val spokenMessage = message.trim()
        speechExecutor.execute {
            var manager: android.media.AudioManager? = null
            var speechFocus: AbbieAudio.SpeechFocus? = null
            var restoreDnd: (() -> Unit)? = null
            val restored = java.util.concurrent.atomic.AtomicBoolean(false)
            val completed = java.util.concurrent.CountDownLatch(1)
            fun restorePriorityMode() {
                if (restored.compareAndSet(false, true)) {
                    try { restoreDnd?.invoke() } catch (_: Exception) { }
                    AbbieAudio.abandonDuckingFocus(speechFocus)
                    completed.countDown()
                }
            }
            try {
                manager = getSystemService(android.media.AudioManager::class.java)
                val attrs = AbbieAudio.attributes()
                speechFocus = AbbieAudio.requestDuckingFocus(this)
                if (speechFocus == null) return@execute
                val engine = fallbackTts ?: run {
                    AbbieAudio.abandonDuckingFocus(speechFocus)
                    return@execute
                }
                restoreDnd = AbbieAudio.temporarilyOverrideDoNotDisturb(this)
                AbbieAudio.playCue(category)
                engine.setAudioAttributes(attrs)
                engine.setSpeechRate(0.94f)
                engine.setPitch(1.12f)
                engine.setOnUtteranceProgressListener(object : AbbieUtteranceProgressListener() {
                    private fun release() { restorePriorityMode() }
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { release() }
                    
                    override fun onError(utteranceId: String?, errorCode: Int) { release() }
                    
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { release() }
                })
                val result = engine.speak(
                    normalizeAbbieSpeech(spokenMessage),
                    TextToSpeech.QUEUE_FLUSH,
                    AbbieAudio.volumeBundle(this, notification = true),
                    "abbie_event_" + System.currentTimeMillis()
                )
                if (result == TextToSpeech.ERROR) {
                    restorePriorityMode()
                } else if (!completed.await(60, java.util.concurrent.TimeUnit.SECONDS)) {
                    restorePriorityMode()
                }
            } catch (_: Throwable) {
                restorePriorityMode()
            }
        }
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
                    if (previous == false && spokenNotificationsEnabled() && eventSettingEnabled("network_announcements_enabled")) announce("We're back online! Connection restored. Abbie is connected again.", "network")
                }
                override fun onLost(network: android.net.Network) {
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        val online = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) != null } ?: false
                        val previous = wasOnline
                        wasOnline = online
                        if (!online && previous != false && spokenNotificationsEnabled() && eventSettingEnabled("network_announcements_enabled")) announce("Internet connection lost. I'll keep local features ready until we're connected again.", "network")
                    }, 2500L)
                }
            }
            networkCallback = callback
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) { }
    }

    override fun onListenerDisconnected() {
        // Keep device monitoring alive. This callback only means notification access
        // temporarily disconnected; it is not the service's destruction callback.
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
        fullChargeHandler.removeCallbacks(fullChargeReminder)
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
    private var charging: Boolean = false,
    private val riskHigh: Boolean = false,
    private val centerHealthy: Boolean = false
) : View(context) {
    constructor(context: android.content.Context) : this(context, "", "", null, "", android.graphics.Color.WHITE)
    constructor(context: android.content.Context, attrs: android.util.AttributeSet?) : this(context, "", "", null, "", android.graphics.Color.WHITE)
    constructor(context: android.content.Context, attrs: android.util.AttributeSet?, defStyleAttr: Int) : this(context, "", "", null, "", android.graphics.Color.WHITE)

    private var value = initialValue
    private var fraction = initialFraction
    private var subtitle = initialSubtitle
    private val density = resources.displayMetrics.density
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val bounds = android.graphics.RectF()
    private val glassBounds = android.graphics.RectF()
    private val outerGradientColors = intArrayOf(0xFF344657.toInt(), 0xFF172430.toInt(), 0xFF080F18.toInt())
    private val faceGradientColors = intArrayOf(0xFF253746.toInt(), 0xFF101B26.toInt(), 0xFF0A111A.toInt())
    private val hubGradientColors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF9DAFBC.toInt(), 0xFF273744.toInt())
    private val batteryZoneColors = intArrayOf(0xFFE94E55.toInt(), 0xFFFF9848.toInt(), 0xFFFFD15A.toInt(), 0xFF35C98A.toInt())
    private val riskZoneColors = intArrayOf(0xFF35C98A.toInt(), 0xFFB9CF55.toInt(), 0xFFFFB34D.toInt(), 0xFFE94E55.toInt())
    private val centerZoneColors = intArrayOf(0xFFE94E55.toInt(), 0xFFFF9848.toInt(), 0xFF35C98A.toInt(), 0xFFFF9848.toInt(), 0xFFE94E55.toInt())
    private var outerGradient: android.graphics.RadialGradient? = null
    private var faceGradient: android.graphics.RadialGradient? = null
    private var hubGradient: android.graphics.RadialGradient? = null

    init {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        contentDescription = "$heading instrument"
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val cx = w / 2f
        val cy = h * .57f
        val radius = minOf(w * .39f, h * .34f).coerceAtLeast(1f)
        outerGradient = android.graphics.RadialGradient(
            cx - radius * .22f, cy - radius * .32f, radius * 1.7f,
            outerGradientColors, null, android.graphics.Shader.TileMode.CLAMP
        )
        faceGradient = android.graphics.RadialGradient(
            cx - radius * .18f, cy - radius * .24f, radius * 1.15f,
            faceGradientColors, null, android.graphics.Shader.TileMode.CLAMP
        )
        hubGradient = android.graphics.RadialGradient(
            cx - 2f * density, cy - 2f * density, 10f * density,
            hubGradientColors, null, android.graphics.Shader.TileMode.CLAMP
        )
        glassBounds.set(cx - radius * .92f, cy - radius * .92f, cx + radius * .92f, cy + radius * .92f)
    }

    fun update(newValue: String, newFraction: Float?, newSubtitle: String, isCharging: Boolean = charging) {
        value = newValue
        fraction = newFraction?.coerceIn(0f, 1f)
        subtitle = newSubtitle
        charging = isCharging
        contentDescription = "$heading: $value. $subtitle"
        invalidate()
    }

    private fun zoneColor(position: Float): Int {
        val p = position.coerceIn(0f, 1f)
        val colors = when {
            centerHealthy -> centerZoneColors
            riskHigh -> riskZoneColors
            else -> batteryZoneColors
        }
        val scaled = p * (colors.size - 1)
        val index = scaled.toInt().coerceIn(0, colors.size - 2)
        val t = scaled - index
        fun channel(shift: Int): Int {
            val a = (colors[index] ushr shift) and 0xFF
            val b = (colors[index + 1] ushr shift) and 0xFF
            return (a + (b - a) * t).toInt().coerceIn(0, 255)
        }
        return android.graphics.Color.argb(255, channel(16), channel(8), channel(0))
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h * .57f
        val radius = minOf(w * .39f, h * .34f).coerceAtLeast(1f)
        val sweep = 270f
        val start = 135f
        bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)

        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = outerGradient
        paint.setShadowLayer(9f * density, 0f, 5f * density, 0xAA000000.toInt())
        canvas.drawCircle(cx, cy, radius * 1.12f, paint)
        paint.clearShadowLayer()
        paint.shader = null

        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 5f * density
        paint.color = if (charging) accent else 0xFF8496A5.toInt()
        canvas.drawCircle(cx, cy, radius * 1.07f, paint)
        paint.strokeWidth = 2f * density
        paint.color = 0xFF263B4A.toInt()
        canvas.drawCircle(cx, cy, radius * 1.01f, paint)

        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = faceGradient
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null

        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeCap = android.graphics.Paint.Cap.ROUND
        paint.strokeWidth = 9f * density
        val isBatteryLevel = heading == "BATTERY LEVEL"
        if (isBatteryLevel) {
            val zones = listOf(
                Triple(0f, .20f, 0xFFFF4D57.toInt()),
                Triple(.20f, .50f, 0xFFFFC247.toInt()),
                Triple(.50f, 1f, 0xFF35D18A.toInt())
            )
            // The complete scale remains visible as a quiet guide; only the
            // portion reached by the live pointer is illuminated.
            zones.forEach { (from, to, color) ->
                paint.color = (color and 0x00FFFFFF) or 0x44000000
                canvas.drawArc(bounds, start + sweep * from, sweep * (to - from) - 1.5f, false, paint)
            }
            val progress = (fraction ?: 0f).coerceIn(0f, 1f)
            zones.forEach { (from, to, color) ->
                val reached = (progress - from).coerceIn(0f, to - from)
                if (reached > 0f) {
                    paint.color = color
                    paint.setShadowLayer(10f * density, 0f, 0f, color)
                    canvas.drawArc(bounds, start + sweep * from, sweep * reached, false, paint)
                    paint.clearShadowLayer()
                }
            }
        } else {
            for (segment in 0 until 3) {
                paint.color = zoneColor((segment + .5f) / 3f)
                canvas.drawArc(bounds, start + segment * (sweep / 3f), sweep / 3f - 2f, false, paint)
            }
        }
        paint.strokeWidth = 1.2f * density
        paint.color = 0xFFCFD9E0.toInt()
        for (tick in 0..40) {
            val angle = Math.toRadians((start + sweep * tick / 40f).toDouble())
            val major = tick % 5 == 0
            val inner = radius * if (major) .78f else .83f
            val outer = radius * .91f
            val x1 = cx + kotlin.math.cos(angle).toFloat() * inner
            val y1 = cy + kotlin.math.sin(angle).toFloat() * inner
            val x2 = cx + kotlin.math.cos(angle).toFloat() * outer
            val y2 = cy + kotlin.math.sin(angle).toFloat() * outer
            paint.strokeWidth = if (major) 1.8f * density else .8f * density
            canvas.drawLine(x1, y1, x2, y2, paint)
        }

        paint.style = android.graphics.Paint.Style.FILL
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        paint.textSize = 9f * density
        paint.color = 0xFFCFDCE5.toInt()
        canvas.drawText(heading, cx, 15f * density, paint)

        val f = fraction
        if (f != null) {
            val angle = Math.toRadians((start + sweep * f).toDouble())
            val tipX = cx + kotlin.math.cos(angle).toFloat() * radius * .76f
            val tipY = cy + kotlin.math.sin(angle).toFloat() * radius * .76f
            paint.color = 0x99000000.toInt()
            paint.strokeWidth = 7f * density
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            canvas.drawLine(cx + 2f * density, cy + 3f * density, tipX + 2f * density, tipY + 3f * density, paint)
            val needleColor = if (heading == "BATTERY LEVEL") {
                when {
                    f <= .20f -> 0xFFFF626B.toInt()
                    f <= .50f -> 0xFFFFD166.toInt()
                    else -> 0xFF63E6A5.toInt()
                }
            } else zoneColor(f)
            paint.color = needleColor
            paint.strokeWidth = 4.2f * density
            paint.setShadowLayer(5f * density, 0f, 0f, needleColor)
            canvas.drawLine(cx, cy, tipX, tipY, paint)
            paint.clearShadowLayer()
            paint.color = 0xFFF8FCFF.toInt()
            paint.strokeWidth = 1.15f * density
            canvas.drawLine(cx, cy, tipX, tipY, paint)
            // Fine tapered pointer tip for a machined-instrument finish.
            val angleRad = Math.toRadians((start + sweep * f).toDouble())
            val sideX = kotlin.math.cos(angleRad + Math.PI / 2).toFloat() * 3.4f * density
            val sideY = kotlin.math.sin(angleRad + Math.PI / 2).toFloat() * 3.4f * density
            val pointer = android.graphics.Path().apply {
                moveTo(tipX, tipY)
                lineTo(tipX - sideX, tipY - sideY)
                lineTo(tipX - kotlin.math.cos(angleRad).toFloat() * 12f * density,
                    tipY - kotlin.math.sin(angleRad).toFloat() * 12f * density)
                lineTo(tipX + sideX, tipY + sideY)
                close()
            }
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = 0xFFEAF2F8.toInt()
            canvas.drawPath(pointer, paint)
            paint.style = android.graphics.Paint.Style.STROKE
        }

        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = hubGradient
        canvas.drawCircle(cx, cy, 7f * density, paint)
        paint.shader = null

        paint.color = 0xFFF3F7FA.toInt()
        paint.textSize = 21f * density
        paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        canvas.drawText(value, cx, cy + radius * .36f, paint)
        paint.color = 0xFF9FB2C0.toInt()
        paint.textSize = 7.5f * density
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        canvas.drawText(subtitle.uppercase(), cx, h - 5f * density, paint)

        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 1.2f * density
        paint.color = 0x55FFFFFF
        canvas.drawArc(glassBounds, 205f, 125f, false, paint)
    }
}
