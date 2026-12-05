package com.spitech.abbie

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean

object AbbieHourlyScheduler {
    const val ACTION_HOURLY_AURA = "com.spitech.abbie.ACTION_HOURLY_AURA"
    private const val REQUEST_CODE = 7409
    private const val PREFS = "MainActivity_preferences"
    private const val ENABLED = "hourly_aura_enabled"

    fun scheduleNext(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AbbieHourlyReceiver::class.java).setAction(ACTION_HOURLY_AURA)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true)) {
            alarm.cancel(pending)
            return
        }
        val nextHour = Calendar.getInstance().apply {
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.HOUR_OF_DAY, 1)
        }.timeInMillis
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
        } else {
            // Keep the hourly greeting alive even if exact-alarm access has not been granted.
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pending)
        }
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AbbieHourlyReceiver::class.java).setAction(ACTION_HOURLY_AURA)
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.cancel(pending)
        pending.cancel()
    }
}

class AbbieHourlyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AbbieHourlyScheduler.ACTION_HOURLY_AURA) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("hourly_aura_enabled", true)) return
        AbbieHourlyScheduler.scheduleNext(app)
        val hourKey = java.text.SimpleDateFormat("yyyyMMddHH", java.util.Locale.getDefault()).format(java.util.Date())
        if (prefs.getString("hourly_aura_last_delivered", null) == hourKey) return
        prefs.edit().putString("hourly_aura_last_delivered", hourKey).apply()

        val pending = goAsync()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        fun finish() {
            if (finished.compareAndSet(false, true)) {
                handler.removeCallbacksAndMessages(null)
                pending.finish()
            }
        }
        handler.postDelayed({ finish() }, 25_000L)
        val greeting = AbbieAnnouncementVoice.compose(
            app,
            AbbieHourlyComposer.create(app),
            "hourly_greeting"
        )
        AbbieSpeechCoordinator.speak(
            context = app,
            message = greeting,
            notification = true,
            category = "hourly_greeting",
            onComplete = { finish() }
        )
    }
}
