package com.spitech.abbie

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Color
import android.graphics.Typeface

class MobileDataGuardActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(MobileDataGuardService.PREFS, MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var appList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) updateStatus()
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(Color.rgb(10, 12, 24))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            text = "MOBILE DATA GUARD"
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        content.addView(title)
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(190, 196, 216))
            setPadding(0, dp(12), 0, dp(12))
        }
        content.addView(status)
        val explanation = TextView(this).apply {
            text = "Hybrid firewall\nMobile data stays ON. Apps you approve bypass Abbie's local VPN; all other app traffic is blocked on this phone. No traffic is sent to Spi_tech."
            textSize = 14f
            setTextColor(Color.rgb(210, 214, 230))
            setPadding(0, 0, 0, dp(16))
        }
        content.addView(explanation)
        val start = Button(this).apply {
            text = "ENABLE FIREWALL"
            setOnClickListener { requestEnable() }
        }
        content.addView(start)
        val stop = Button(this).apply {
            text = "EMERGENCY UNLOCK · RESTORE INTERNET"
            setOnClickListener { stopFirewall() }
        }
        content.addView(stop)
        val heading = TextView(this).apply {
            text = "APP ALLOW-LIST"
            textSize = 16f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(22), 0, dp(8))
        }
        content.addView(heading)
        val hint = TextView(this).apply {
            text = "Tick only apps that should keep internet access while protection is active. Changes apply immediately when the firewall is running."
            textSize = 12f
            setTextColor(Color.LTGRAY)
        }
        content.addView(hint)
        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(appList)
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        populateApps()
        updateStatus()
    }

    private fun populateApps() {
        appList.removeAllViews()
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(launchIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION") packageManager.queryIntentActivities(launchIntent, 0)
        }.mapNotNull { info ->
            val app = info.activityInfo?.applicationInfo ?: return@mapNotNull null
            if (app.packageName == packageName) return@mapNotNull null
            app to (info.loadLabel(packageManager)?.toString() ?: app.packageName)
        }.distinctBy { it.first.packageName }.sortedBy { it.second.lowercase() }

        val allowed = prefs.getStringSet(MobileDataGuardService.KEY_ALLOWED_PACKAGES, emptySet()).orEmpty().toMutableSet()
        apps.forEach { (app, label) ->
            val check = CheckBox(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                isChecked = allowed.contains(app.packageName)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) allowed.add(app.packageName) else allowed.remove(app.packageName)
                    prefs.edit().putStringSet(MobileDataGuardService.KEY_ALLOWED_PACKAGES, allowed.toSet()).apply()
                    if (prefs.getBoolean(MobileDataGuardService.KEY_ENABLED, false)) {
                        val intent = Intent(this@MobileDataGuardActivity, MobileDataGuardService::class.java)
                            .setAction(MobileDataGuardService.ACTION_RECONFIGURE)
                        startServiceCompat(intent)
                    }
                }
            }
            appList.addView(check)
        }
    }

    private fun requestEnable() {
        val prepare = VpnService.prepare(this)
        if (prepare != null) startActivityForResult(prepare, REQUEST_VPN)
        else enableFirewall()
    }

    @Deprecated("Android VPN consent callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_VPN) {
            if (resultCode == RESULT_OK) enableFirewall()
            else updateStatus("VPN permission was not granted. Firewall remains OFF.")
        }
    }

    private fun enableFirewall() {
        prefs.edit().remove(MobileDataGuardService.KEY_ERROR).apply()
        val intent = Intent(this, MobileDataGuardService::class.java)
            .setAction(MobileDataGuardService.ACTION_ENABLE)
        startServiceCompat(intent)
        updateStatus("Starting firewall…")
    }

    private fun stopFirewall() {
        val intent = Intent(this, MobileDataGuardService::class.java)
            .setAction(MobileDataGuardService.ACTION_STOP)
        startServiceCompat(intent)
        prefs.edit().putBoolean(MobileDataGuardService.KEY_ENABLED, false).remove(MobileDataGuardService.KEY_ERROR).apply()
        updateStatus("Firewall stopped. Apps can use the normal internet connection.")
    }

    private fun startServiceCompat(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun updateStatus(message: String? = null) {
        if (!::status.isInitialized) return
        val error = prefs.getString(MobileDataGuardService.KEY_ERROR, null)
        val active = prefs.getBoolean(MobileDataGuardService.KEY_ENABLED, false)
        status.text = message ?: when {
            !error.isNullOrBlank() -> "FIREWALL STOPPED · $error"
            active -> "PROTECTION ACTIVE · Unapproved apps are blocked."
            else -> "PROTECTION OFF · All apps use the normal connection."
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object { private const val REQUEST_VPN = 731 }
}
