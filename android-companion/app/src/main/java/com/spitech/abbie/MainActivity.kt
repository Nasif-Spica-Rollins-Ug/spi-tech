package com.spitech.abbie

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 32)
        }
        root.addView(TextView(this).apply {
            text = "Abbie Companion"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Your phone stays under your control. Enable only the capabilities you want Abbie to use."
            textSize = 15f
            setPadding(0, 16, 0, 24)
        })
        status = TextView(this).apply { textSize = 14f }
        root.addView(status)
        root.addView(actionButton("Grant location access") {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), REQUEST_LOCATION)
        })
        root.addView(actionButton("Grant contacts access") {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
        })
        root.addView(actionButton("Grant camera access") {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        })
        root.addView(actionButton("Grant microphone access") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
        })
        root.addView(actionButton("Open notification access settings") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(actionButton("Open accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(actionButton("Open app battery settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(TextView(this).apply {
            text = "Remote pairing is not enabled in this foundation build. No phone data is uploaded. Secure pairing and the approval gateway will be added before remote actions are activated."
            textSize = 13f
            setPadding(0, 24, 0, 0)
        })
        setContentView(root)
        refreshStatus()
    }

    private fun actionButton(label: String, action: () -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action() } }

    private fun refreshStatus() {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        status.text = listOf(
            "Location: " + if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) "granted" else "not granted",
            "Contacts: " + if (granted(Manifest.permission.READ_CONTACTS)) "granted" else "not granted",
            "Camera: " + if (granted(Manifest.permission.CAMERA)) "granted" else "not granted",
            "Microphone: " + if (granted(Manifest.permission.RECORD_AUDIO)) "granted" else "not granted",
            "Android version: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        ).joinToString("\n")
    }

    companion object {
        private const val REQUEST_LOCATION = 100
        private const val REQUEST_CONTACTS = 101
        private const val REQUEST_CAMERA = 102
        private const val REQUEST_MICROPHONE = 103
    }
}
