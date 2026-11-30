package com.spitech.abbie

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.AlarmClock
import android.Manifest
import android.os.Build

/**
 * Shared, permission-aware actions used by both offline voice and signed remote commands.
 * Calling deliberately opens the dialer for user confirmation; it never places a call silently.
 */
object PhoneActionExecutor {
    fun execute(context: Context, action: String, value: String = ""): Pair<Boolean, String> {
        return try {
            when (action) {
                "call_contact" -> callContact(context, value)
                "compose_sms" -> composeSms(context, value)
                "flashlight_on", "flashlight_off" -> flashlight(context, action == "flashlight_on")
                "open_app" -> openApp(context, value)
                "set_alarm" -> setAlarm(context, value)
                "set_timer" -> setTimer(context, value)
                "open_camera" -> {
                    context.startActivity(Intent("android.media.action.IMAGE_CAPTURE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true to "Opening the camera."
                }
                "open_wifi_settings" -> {
                    PhoneControlManager.openWifiControls(context)
                    true to "Opening internet settings."
                }
                "open_bluetooth_settings" -> {
                    PhoneControlManager.openBluetoothControls(context)
                    true to "Opening Bluetooth settings."
                }
                "open_mobile_data_settings" -> {
                    PhoneControlManager.openMobileDataControls(context)
                    true to "Opening mobile network settings."
                }
                else -> false to "That action is not supported."
            }
        } catch (error: SecurityException) {
            false to "Android permission is needed before I can do that."
        } catch (error: Exception) {
            false to (error.message ?: "Android could not complete that action.")
        }
    }

    private fun callContact(context: Context, requested: String): Pair<Boolean, String> {
        val name = requested.trim()
        if (name.isBlank()) return false to "Say the saved contact's name."
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return false to "Open Abbie and grant Contacts permission before asking me to call saved contacts."
        }
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val matches = mutableListOf<Pair<String, String>>()
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
        )
        if (cursor != null) {
            try {
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && matches.size < 8) {
                    val display = cursor.getString(nameIndex).orEmpty()
                    val number = cursor.getString(numberIndex).orEmpty()
                    if (number.isNotBlank()) matches.add(display to number)
                }
            } finally {
                cursor.close()
            }
        }
        val distinct = matches.distinctBy { it.second }
        val exact = distinct.filter { it.first.equals(name, ignoreCase = true) }
        val selected = when {
            exact.size == 1 -> exact.first()
            exact.size > 1 -> return false to "I found more than one number for $name. Please choose the contact in your phonebook."
            distinct.size == 1 -> distinct.first()
            distinct.isEmpty() -> return false to "I couldn't find a saved contact named $name."
            else -> return false to "I found several contacts matching $name. Please use the full saved name."
        }
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", selected.second, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true to "Opening the dialer for ${selected.first}. Review the number and tap call when ready."
    }

    private fun composeSms(context: Context, request: String): Pair<Boolean, String> {
        val parts = request.split("||", limit = 2)
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank())
            return false to "Say: text [contact] saying [message]."
        val name = parts[0].trim()
        val message = parts[1].trim().take(1600)
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return false to "Open Abbie and grant Contacts permission before composing a message to a saved contact."
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val matches = mutableListOf<Pair<String, String>>()
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
        )
        if (cursor != null) {
            try {
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && matches.size < 8) {
                    val display = cursor.getString(nameIndex).orEmpty()
                    val number = cursor.getString(numberIndex).orEmpty()
                    if (number.isNotBlank()) matches.add(display to number)
                }
            } finally {
                cursor.close()
            }
        }
        val distinct = matches.distinctBy { it.second }
        val exact = distinct.filter { it.first.equals(name, ignoreCase = true) }
        val selected = when {
            exact.size == 1 -> exact.first()
            exact.size > 1 -> return false to "I found more than one number for $name. Please choose the recipient in your phonebook."
            distinct.size == 1 -> distinct.first()
            distinct.isEmpty() -> return false to "I couldn't find a saved contact named $name."
            else -> return false to "I found several contacts matching $name. Please use the full saved name."
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", selected.second, null))
            .putExtra("sms_body", message)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true to "Opening a message to ${selected.first}. Review it and tap Send in your messaging app."
    }

    private fun flashlight(context: Context, enabled: Boolean): Pair<Boolean, String> {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return false to "Open Abbie and grant Camera permission before using the flashlight."
        }
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false to "This phone does not expose a camera flash."
        manager.setTorchMode(cameraId, enabled)
        return true to if (enabled) "Flashlight on." else "Flashlight off."
    }

    private fun openApp(context: Context, requested: String): Pair<Boolean, String> {
        val name = requested.trim()
        if (name.isBlank()) return false to "Tell me which app to open."
        val packageManager = context.packageManager
        val launcherQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcherQuery, 0).mapNotNull { resolved ->
            val info = resolved.activityInfo.applicationInfo
            val label = resolved.loadLabel(packageManager).toString()
            val launch = packageManager.getLaunchIntentForPackage(info.packageName)
            if (launch != null && label.contains(name, ignoreCase = true)) Triple(label, info.packageName, launch) else null
        }.distinctBy { it.second }
        val exact = matches.filter { it.first.equals(name, ignoreCase = true) }
        val selected = when {
            exact.size == 1 -> exact.first()
            exact.size > 1 -> return false to "More than one app is named $name. Please use its full app name."
            matches.size == 1 -> matches.first()
            matches.isEmpty() -> return false to "I couldn't find an app named $name."
            else -> return false to "Several apps match $name. Please say the full app name."
        }
        context.startActivity(selected.third.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true to "Opening ${selected.first}."
    }

    private fun setAlarm(context: Context, raw: String): Pair<Boolean, String> {
        val match = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?", RegexOption.IGNORE_CASE).find(raw)
            ?: return false to "Say the alarm time, for example seven thirty AM."
        var hour = match.groupValues[1].toInt().coerceIn(0, 23)
        val minute = match.groupValues[2].ifBlank { "0" }.toInt().coerceIn(0, 59)
        val meridiem = match.groupValues[3].lowercase()
        if (meridiem == "pm" && hour in 1..11) hour += 12
        if (meridiem == "am" && hour == 12) hour = 0
        context.startActivity(Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true to "Opening the alarm screen for your requested time. Confirm it there."
    }

    private fun setTimer(context: Context, raw: String): Pair<Boolean, String> {
        val match = Regex("(\\d+)\\s*(second|seconds|minute|minutes|hour|hours)", RegexOption.IGNORE_CASE).find(raw)
            ?: return false to "Say a duration, like ten minutes."
        val amount = match.groupValues[1].toIntOrNull()?.coerceIn(1, 86400)
            ?: return false to "That timer duration is not valid."
        val unit = match.groupValues[2].lowercase()
        val seconds = (amount.toLong() * when {
            unit.startsWith("hour") -> 3600L
            unit.startsWith("minute") -> 60L
            else -> 1L
        }).coerceAtMost(86400L).toInt()
        context.startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true to "Opening a $amount $unit timer. Confirm it there."
    }
}
