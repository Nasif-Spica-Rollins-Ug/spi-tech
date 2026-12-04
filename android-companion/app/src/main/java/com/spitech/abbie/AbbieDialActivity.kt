package com.spitech.abbie

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Minimal ACTION_DIAL entry point required when Abbie is selected as the default phone app. */
class AbbieDialActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val numberFromIntent = intent?.data?.schemeSpecificPart.orEmpty()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 32, 24, 32)
        }
        root.addView(TextView(this).apply {
            text = "Abbie Phone"
            textSize = 26f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))
        val number = EditText(this).apply {
            hint = "Enter phone number"
            textSize = 22f
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setText(numberFromIntent)
            setSelection(text.length)
        }
        root.addView(number, LinearLayout.LayoutParams(-1, -2))
        root.addView(Button(this).apply {
            text = "Call"
            setOnClickListener {
                val dial = number.text.toString().trim()
                if (dial.isNotBlank()) {
                    try {
                        val telecom = getSystemService(TelecomManager::class.java)
                            ?: throw IllegalStateException("Phone service unavailable")
                        telecom.placeCall(Uri.fromParts("tel", dial, null), Bundle())
                        finish()
                    } catch (_: SecurityException) {
                        android.widget.Toast.makeText(this@AbbieDialActivity, "Allow phone call access in Settings to place calls.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, LinearLayout.LayoutParams(-1, 56))
        root.addView(Button(this).apply {
            text = "Cancel"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, 52))
        setContentView(root)
    }
}
