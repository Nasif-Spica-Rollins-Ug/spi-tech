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
import android.view.View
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
        fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
        val page=ScrollView(this).apply { setBackgroundColor(uiColor("background")); isFillViewport=true }
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(22),dp(20),dp(24)) }; page.addView(root)
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
        val brand=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply { text="Abbie ❤️"; textSize=29f; setTextColor(uiColor("text")); setTypeface(null,android.graphics.Typeface.BOLD) })
        brand.addView(TextView(this).apply { text="YOUR SMART ASSISTANT  ·  TALK  •  CONTROL  •  EXPLORE"; textSize=9f; letterSpacing=.08f; setTextColor(uiColor("muted")) })
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(TextView(this).apply { text="☰"; textSize=25f; setTextColor(uiColor("text")); setOnClickListener { selectedTab="settings"; render() } })
        root.addView(header)
        root.addView(TextView(this).apply { text="●  YOUR ASSISTANT IS READY"; textSize=10f; setTextColor(0xFF16A879.toInt()); setPadding(0,dp(12),0,dp(12)) })
        fun card(parent:LinearLayout,pad:Int=18):LinearLayout { val c=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(pad),dp(pad),dp(pad),dp(pad)); background=GradientDrawable().apply { setColor(uiColor("surface")); cornerRadius=dp(23).toFloat(); setStroke(dp(1),uiColor("border")) } }; val lp=LinearLayout.LayoutParams(-1,-2); lp.bottomMargin=dp(15); parent.addView(c,lp); return c }
        fun title(parent:LinearLayout,t:String,s:String?=null) { parent.addView(TextView(this).apply { text=t; textSize=18f; setTextColor(uiColor("text")); setTypeface(null,android.graphics.Typeface.BOLD) }); if(s!=null) parent.addView(TextView(this).apply { text=s; textSize=12f; setTextColor(uiColor("muted")); setPadding(0,dp(4),0,dp(10)) }) }
        fun tile(parent:LinearLayout,ico:String,t:String,sub:String,act:()->Unit) { val v=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=android.view.Gravity.CENTER; setPadding(dp(5),dp(12),dp(5),dp(12)); background=GradientDrawable().apply { setColor(uiColor("tile")); cornerRadius=dp(17).toFloat(); setStroke(dp(1),uiColor("border")) }; setOnClickListener { act() } }; v.addView(TextView(this).apply { text=ico; textSize=24f; gravity=android.view.Gravity.CENTER }); v.addView(TextView(this).apply { text=t; textSize=11f; gravity=android.view.Gravity.CENTER; setTextColor(uiColor("text")); setTypeface(null,android.graphics.Typeface.BOLD) }); v.addView(TextView(this).apply { text=sub; textSize=9f; gravity=android.view.Gravity.CENTER; setTextColor(uiColor("muted")) }); val lp=LinearLayout.LayoutParams(0,-2,1f); lp.setMargins(dp(3),0,dp(3),0); parent.addView(v,lp) }
        val home=LinearLayout(this).apply { orientation=1 }; val activity=LinearLayout(this).apply { orientation=1 }; val device=LinearLayout(this).apply { orientation=1 }; val settings=LinearLayout(this).apply { orientation=1 }; listOf(home,activity,device,settings).forEach { root.addView(it) }

        val hero=card(home,20); hero.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xFF5930D0.toInt(),0xFF9149E9.toInt(),0xFF20BFE0.toInt())).apply { cornerRadius=dp(28).toFloat() }
        val top=LinearLayout(this).apply { orientation=0; gravity=android.view.Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply { text="🦋"; textSize=43f; gravity=android.view.Gravity.CENTER; background=GradientDrawable().apply { shape=GradientDrawable.OVAL; setColor(0x55FFFFFF); setStroke(dp(2),0x99FFFFFF.toInt()) } },LinearLayout.LayoutParams(dp(76),dp(76)))
        val hello=LinearLayout(this).apply { orientation=1; setPadding(dp(13),0,0,0) }
        hello.addView(TextView(this).apply { text="Hey there! 👋"; textSize=21f; setTextColor(-1); setTypeface(null,android.graphics.Typeface.BOLD) })
        hello.addView(TextView(this).apply { text="I'm Abbie, always here with you."; textSize=12f; setTextColor(0xFFF2EFFF.toInt()) }); top.addView(hello,LinearLayout.LayoutParams(0,-2,1f)); hero.addView(top)
        hero.addView(TextView(this).apply { text="What can I help you with today?"; textSize=15f; setTextColor(-1); setPadding(0,dp(18),0,dp(12)) })
        hero.addView(Button(this).apply { text="🎙   TALK TO ABBIE"; isAllCaps=false; textSize=16f; setTextColor(0xFF5426B8.toInt()); backgroundTintList=android.content.res.ColorStateList.valueOf(-1); setOnClickListener { startVoiceInput() } },LinearLayout.LayoutParams(-1,dp(54)))
        voiceStatus=TextView(this).apply { text="Voice input is on demand. Tap to speak; hands-free wake-word support is still being developed."; textSize=11f; setTextColor(0xFFF4EDFF.toInt()); setPadding(0,dp(10),0,0) }; hero.addView(voiceStatus)
        val quick=card(home); title(quick,"Quick actions","Just say what you need — or tap a shortcut."); val qrow=LinearLayout(this).apply { orientation=0 }; quick.addView(qrow)
        tile(qrow,"♫","Play music","Phoenix") { try { PhoneControlManager.openMusic(this) } catch (_:Exception) { voiceStatus.text="No compatible music player was found." } }
        tile(qrow,"⌁","Wi-Fi","Connection") { try { PhoneControlManager.openWifiControls(this) } catch (_:Exception) {} }
        tile(qrow,"▥","Check data","Usage stats") { selectedTab="device"; render() }
        tile(qrow,"⌑","Find phone","Ring device") { startFindMyPhone(); voiceStatus.text="Phone finder is ringing." }
        val aboutHome=card(home); title(aboutHome,"A little about Abbie")
        aboutHome.addView(TextView(this).apply { text="Your voice-first companion for everyday help, phone controls and staying connected with Spi_tech. You stay in control of permissions and device access."; textSize=13f; setTextColor(uiColor("muted")) })

        val act=card(activity); title(act,"Your activity","A clear picture of what Abbie can do right now.")
        act.addView(TextView(this).apply { text="🎙 Voice input\nTap Talk to Abbie and speak a supported phone command. Always-listening wake-word detection is not yet ready.\n\n🔔 Phone finder\nAbbie can ring and vibrate this phone until you stop the alarm.\n\n🔐 Privacy\nYour unlock credential is encrypted locally with Android Keystore and is not sent to Spi_tech."; textSize=13f; setTextColor(uiColor("muted")) })
        val actStatus=card(activity); title(actStatus,"Device & app status"); status=TextView(this).apply { textSize=12f; setTextColor(uiColor("muted")) }; actStatus.addView(status)

        val connection=card(device); title(connection,"Connected phone","Secure connection to Spi_tech")
        pairingStatus=TextView(this).apply { textSize=13f; setTextColor(uiColor("muted")) }; connection.addView(pairingStatus)
        pairButton=actionButton("Pair this phone") { beginPairing() }; connection.addView(pairButton)
        deviceCommandStatus=TextView(this).apply { text="Phone status requests: waiting for pairing"; textSize=12f; setTextColor(uiColor("muted")) }; connection.addView(deviceCommandStatus)
        connection.addView(actionButton("Check connection now") { pollForCommands() })
        val controls=card(device); title(controls,"Phone controls","Android may ask you to confirm some actions.")
        val cr=LinearLayout(this).apply { orientation=0 }; controls.addView(cr)
        tile(cr,"⌁","Wi-Fi","Controls") { try { PhoneControlManager.openWifiControls(this) } catch (_:Exception) {} }
        tile(cr,"ᛒ","Bluetooth","Controls") { try { PhoneControlManager.openBluetoothControls(this) } catch (_:Exception) {} }
        tile(cr,"♫","Music","Phoenix") { try { PhoneControlManager.openMusic(this) } catch (_:Exception) {} }
        controls.addView(actionButton("Mobile data settings") { try { PhoneControlManager.openMobileDataControls(this) } catch (_:Exception) {} })
        controls.addView(actionButton("Turn Bluetooth on") { if(!PhoneControlManager.requestBluetoothOn(this)) PhoneControlManager.openBluetoothControls(this) })
        controls.addView(actionButton("Make a call") { try { PhoneControlManager.dial(this,null) } catch (_:Exception) {} })
        controls.addView(actionButton("Hang up call") { voiceStatus.text=PhoneControlManager.hangUpLimitation(); speak("Android does not currently allow a normal app to hang up calls.") })
        val lock=card(device); title(lock,"Lock-screen access","Your device security remains in control.")
        val lockStatus=TextView(this).apply { textSize=12f; setTextColor(uiColor("muted")) }; lock.addView(lockStatus)
        fun refreshLock() { lockStatus.text=(if(LockCredentialStore.hasCredential(this)) "PIN/password: saved securely" else "PIN/password: not configured")+"\nAccessibility: "+(if(LockCredentialStore.isAccessibilityEnabled(this)) "enabled" else "not enabled")+"\n"+LockCredentialStore.lastResult(this) }; refreshLock()
        lock.addView(actionButton("Set PIN / password securely") { showUnlockCredentialDialog(); refreshLock() })
        lock.addView(actionButton("Enable Abbie accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        lock.addView(actionButton("Unlock phone (normal Android prompt)") { PhoneControlManager.requestUnlock(this) { msg -> voiceStatus.text=msg; speak(msg); refreshLock() } })
        lock.addView(actionButton("Clear saved unlock credential") { LockCredentialStore.clear(this); refreshLock() })
        val monitor=card(device); title(monitor,"Device health & data","Readings supplied by Android.")
        val battery=TextView(this).apply { textSize=13f; setTextColor(uiColor("muted")) }; monitor.addView(battery)
        fun refreshBattery() { val b=PhoneControlManager.batterySnapshot(this); battery.text="Battery: "+(if(b.percent>=0) b.percent.toString()+"%" else "Unknown")+(if(b.charging) " · Charging" else " · Not charging")+"\nTemperature: "+(b.temperatureC?.toString() ?: "Unavailable")+" °C\nBattery health: "+b.health+"\nThermal status: "+b.thermalStatus }; refreshBattery()
        monitor.addView(actionButton("Refresh device health") { refreshBattery() })
        val usage=TextView(this).apply { textSize=12f; setTextColor(uiColor("muted")); text=if(PhoneControlManager.hasUsageAccess(this@MainActivity)) "Choose a period to inspect network use." else "Allow Usage Access to inspect total and per-app network use." }; monitor.addView(usage)
        monitor.addView(actionButton("Allow app usage and data access") { PhoneControlManager.openUsageSettings(this) })
        fun loadUsage(days:Int) { if(!PhoneControlManager.hasUsageAccess(this)) { usage.text="Usage Access is not enabled. Enable Abbie in Android settings, then return here."; return }; usage.text="Reading network statistics…"; worker.execute { val snap=try { PhoneControlManager.networkSnapshot(this,days,40) } catch (_:Exception) { null }; mainHandler.post { usage.text=if(snap==null) "Android could not return network statistics." else buildString { append(snap.periodLabel).append("\nMobile: ").append(PhoneControlManager.formatBytes(snap.mobileTotalBytes)); append("\nWi-Fi: ").append(PhoneControlManager.formatBytes(snap.wifiTotalBytes)).append("\n\nPer-app usage:\n"); snap.apps.forEach { app -> append(app.label).append(" · Mobile ").append(PhoneControlManager.formatBytes(app.mobileBytes)).append(" · Wi-Fi ").append(PhoneControlManager.formatBytes(app.wifiBytes)).append("\n") }; append("\nAndroid reports bucketed totals, not packet-level live capture.") } } } }
        val usageRow=LinearLayout(this).apply { orientation=0 }; monitor.addView(usageRow)
        tile(usageRow,"◷","24 hours","Usage") { loadUsage(1) }; tile(usageRow,"▦","7 days","Usage") { loadUsage(7) }; tile(usageRow,"▤","30 days","Usage") { loadUsage(30) }

        val themeCard=card(settings); title(themeCard,"Make Abbie yours","Choose the look you love.")
        listOf("professional" to "Clean & bright","dark" to "Modern purple","futuristic" to "Futuristic cyan","samsung" to "One UI style").forEach { p -> themeCard.addView(actionButton((if(selectedTheme==p.first) "✓  " else "")+p.second) { selectedTheme=p.first; getPreferences(MODE_PRIVATE).edit().putString("abbie_theme",p.first).apply(); render() }) }
        val permissions=card(settings); title(permissions,"Permissions & capabilities","Keep the permissions you choose. Abbie asks only when a feature needs access.")
        CapabilityRegistry.snapshot(this).forEach { cap ->
            val row=LinearLayout(this).apply { orientation=1; setPadding(0,dp(9),0,dp(9)) }
            val state=when(cap.state) { CapabilityRegistry.State.GRANTED -> "Available"; CapabilityRegistry.State.NEEDS_PERMISSION -> "Permission needed"; CapabilityRegistry.State.SETTINGS_REQUIRED -> "Settings approval needed"; CapabilityRegistry.State.NOT_IMPLEMENTED -> "Not available yet" }
            row.addView(TextView(this).apply { text=cap.title+" · "+state; textSize=14f; setTextColor(uiColor("text")); setTypeface(null,android.graphics.Typeface.BOLD) })
            row.addView(TextView(this).apply { text=cap.description; textSize=12f; setTextColor(uiColor("muted")); setPadding(0,dp(3),0,dp(5)) })
            if(cap.state!=CapabilityRegistry.State.GRANTED && cap.state!=CapabilityRegistry.State.NOT_IMPLEMENTED) row.addView(actionButton(cap.actionLabel) { openCapability(cap) })
            permissions.addView(row)
        }
        val about=card(settings); title(about,"About Abbie")
        about.addView(TextView(this).apply { text="Your personal assistant companion, connected to Spi_tech. Some controls depend on Android permissions and system restrictions. Abbie will be honest when a feature is not yet available."; textSize=12f; setTextColor(uiColor("muted")) })

        home.visibility=if(selectedTab=="home") View.VISIBLE else View.GONE
        activity.visibility=if(selectedTab=="activity") View.VISIBLE else View.GONE
        device.visibility=if(selectedTab=="device") View.VISIBLE else View.GONE
        settings.visibility=if(selectedTab=="settings") View.VISIBLE else View.GONE
        val shell=LinearLayout(this).apply { orientation=1; setBackgroundColor(uiColor("background")) }; shell.addView(page,LinearLayout.LayoutParams(-1,0,1f))
        val nav=LinearLayout(this).apply { orientation=0; setPadding(dp(7),dp(7),dp(7),dp(7)); setBackgroundColor(uiColor("surface")); elevation=dp(10).toFloat() }
        listOf("home" to "⌂\nHome","activity" to "◷\nActivity","device" to "▣\nDevice","settings" to "⚙\nSettings").forEach { p -> nav.addView(TextView(this).apply { text=p.second; textSize=11f; gravity=android.view.Gravity.CENTER; setPadding(dp(4),dp(7),dp(4),dp(7)); setTextColor(if(selectedTab==p.first) uiColor("accent") else uiColor("muted")); setTypeface(null,if(selectedTab==p.first) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL); setOnClickListener { selectedTab=p.first; getPreferences(MODE_PRIVATE).edit().putString("abbie_selected_tab",selectedTab).apply(); render() } },LinearLayout.LayoutParams(0,-2,1f)) }
        shell.addView(nav); setContentView(shell); refreshStatus()
        val id=getPreferences(MODE_PRIVATE).getString(PAIRED_DEVICE_ID,null); pairingStatus.text=if(id==null) "Phone pairing: not paired" else "Phone pairing: paired"; pairButton.isEnabled=id==null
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
            "dark" -> mapOf("background" to 0xFF101827.toInt(), "surface" to 0xFF1B2638.toInt(), "text" to 0xFFF3F5FA.toInt(), "muted" to 0xFFB0B9C9.toInt(), "accent" to 0xFF8B5CF6.toInt(), "border" to 0xFF344155.toInt(), "tile" to 0xFF26344A.toInt())
            "futuristic" -> mapOf("background" to 0xFF070B13.toInt(), "surface" to 0xFF111C2A.toInt(), "text" to 0xFFEAF7FF.toInt(), "muted" to 0xFF9DB6C8.toInt(), "accent" to 0xFF06B6D4.toInt(), "border" to 0xFF234052.toInt(), "tile" to 0xFF132A3A.toInt())
            "samsung" -> mapOf("background" to 0xFFF1F4FA.toInt(), "surface" to 0xFFFFFFFF.toInt(), "text" to 0xFF172033.toInt(), "muted" to 0xFF68758B.toInt(), "accent" to 0xFF4965D6.toInt(), "border" to 0xFFE1E6F0.toInt(), "tile" to 0xFFEFF2FF.toInt())
            else -> mapOf("background" to 0xFFF5F7FB.toInt(), "surface" to 0xFFFFFFFF.toInt(), "text" to 0xFF172033.toInt(), "muted" to 0xFF68758B.toInt(), "accent" to 0xFF2563EB.toInt(), "border" to 0xFFE2E8F0.toInt(), "tile" to 0xFFF1F0FF.toInt())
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
