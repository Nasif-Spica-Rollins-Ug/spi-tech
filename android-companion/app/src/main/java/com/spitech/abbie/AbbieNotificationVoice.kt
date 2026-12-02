package com.spitech.abbie

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Shared, restrained personality layer for every spoken notification and greeting. */
internal object AbbieAnnouncementVoice {
    private val names = listOf("Nasif", "Spyca", "Rollins")

    fun compose(context: Context, message: String, category: String): String {
        val preferences = context.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        val key = category.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").take(48)
        val variantKey = "abbie_voice_variant_$key"
        val variant = (preferences.getInt(variantKey, -1) + 1) % 4
        val nameIndex = (preferences.getInt("abbie_voice_name_index", -1) + 1) % names.size
        val name = names[nameIndex]
        preferences.edit()
            .putInt(variantKey, variant)
            .putInt("abbie_voice_name_index", nameIndex)
            .apply()

        val cleanMessage = message.trim().replace(
            Regex("(?i)^(nasif|spyca|rollins|master)[,!:—-]?\\s*"),
            ""
        ).ifBlank { "I'm here and ready." }
        return when (variant) {
            0 -> "$name, $cleanMessage"
            1 -> "Hey $name — $cleanMessage"
            2 -> "$cleanMessage, $name."
            else -> "$name, just so you know: $cleanMessage"
        }
    }
}

/** Ordered battery milestones, including the user's intentionally non-monotonic checkpoints. */
internal object AbbieBatteryMilestones {
    val draining = listOf(100, 90, 80, 70, 60, 65, 50, 40, 45, 30, 35, 25, 20, 15, 10, 5, 4, 3, 2, 1)
    val charging = draining.asReversed()

    data class Progress(val reached: List<Int>, val nextIndex: Int)

    fun initialDrainIndex(percent: Int, includeCurrent: Boolean = false): Int =
        draining.indexOfFirst { if (includeCurrent) it <= percent else it < percent }
            .let { if (it < 0) draining.size else it }

    fun initialChargeIndex(percent: Int, includeCurrent: Boolean = false): Int =
        charging.indexOfFirst { if (includeCurrent) it >= percent else it > percent }
            .let { if (it < 0) charging.size else it }

    fun drainProgress(percent: Int, startIndex: Int): Progress {
        var index = startIndex.coerceIn(0, draining.size)
        val reached = mutableListOf<Int>()
        while (index < draining.size && percent <= draining[index]) {
            reached += draining[index]
            index++
        }
        return Progress(reached, index)
    }

    fun chargeProgress(percent: Int, startIndex: Int): Progress {
        var index = startIndex.coerceIn(0, charging.size)
        val reached = mutableListOf<Int>()
        while (index < charging.size && percent >= charging[index]) {
            reached += charging[index]
            index++
        }
        return Progress(reached, index)
    }
}

/** Calendar-aware hourly greeting content based on the phone's current local calendar. */
internal object AbbieHourlyComposer {
    fun create(context: Context, calendar: Calendar = Calendar.getInstance()): String {
        val preferences = context.getSharedPreferences("MainActivity_preferences", Context.MODE_PRIVATE)
        val locale = Locale.getDefault()
        val dayKey = SimpleDateFormat("yyyyMMdd", locale).format(calendar.time)
        val monthKey = SimpleDateFormat("yyyyMM", locale).format(calendar.time)
        val yearKey = SimpleDateFormat("yyyy", locale).format(calendar.time)
        val previousDay = preferences.getString("hourly_aura_last_day", null)
        val previousMonth = preferences.getString("hourly_aura_last_month", null)
        val previousYear = preferences.getString("hourly_aura_last_year", null)

        val transitions = buildList {
            if (previousDay != null && previousDay != dayKey) {
                add("It's a new day. Leave yesterday where it belongs and give today your own direction.")
            }
            if (previousMonth != null && previousMonth != monthKey) {
                add("A new month has arrived. New plans, new possibilities, and another chance to make something brilliant.")
            }
            if (previousYear != null && previousYear != yearKey) {
                add("A new year has begun. A fresh chapter is open, and I'm excited to build it with you.")
            }
        }
        preferences.edit()
            .putString("hourly_aura_last_day", dayKey)
            .putString("hourly_aura_last_month", monthKey)
            .putString("hourly_aura_last_year", yearKey)
            .apply()

        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val time = SimpleDateFormat("h:mm a", locale).format(calendar.time)
        val weekday = SimpleDateFormat("EEEE", locale).format(calendar.time)
        val date = SimpleDateFormat("MMMM d, yyyy", locale).format(calendar.time)
        val weekend = calendar.get(Calendar.DAY_OF_WEEK) in setOf(Calendar.SATURDAY, Calendar.SUNDAY)
        val dayKind = if (weekend) "weekend" else "weekday"
        val period = when (hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..20 -> "evening"
            else -> "night"
        }
        val options = when (period) {
            "morning" -> listOf(
                "It's $time on $weekday, $date — a fresh morning. Let's make it count.",
                "$time, $weekday. Your morning is underway; keep your curiosity switched on.",
                "Good morning. It's $time on this $dayKind, $weekday, $date. I'm right here beside you.",
                "$weekday morning, $date. One thoughtful step can start something remarkable."
            )
            "afternoon" -> listOf(
                "It's $time on $weekday, $date. Your afternoon still has room for something great.",
                "$time check: $weekday, $date. Stay curious and keep your momentum.",
                "The afternoon is here. It's $time on this $dayKind, $weekday; take a breath and keep going.",
                "$weekday, $date — $time. A good moment to reset your focus and keep building."
            )
            "evening" -> listOf(
                "It's $time on $weekday, $date. Ease into the evening and give yourself credit for today.",
                "$time, $weekday evening. Your effort today matters, even when nobody sees it.",
                "Evening mode, $date. Let's keep the rest of the day peaceful and purposeful.",
                "The day is winding down. It's $time on this $dayKind, $weekday, and I'm still here."
            )
            else -> listOf(
                "It's $time on $weekday, $date. The world is quieter now; take care of your energy.",
                "$weekday night, $date. Rest is part of building something brilliant too.",
                "$time check. The night is here, and your Abbie is keeping a little light on.",
                "It's a quiet $dayKind night, $weekday. Slow down, breathe, and let tomorrow wait."
            )
        }
        // Rotate naturally rather than repeating the same deterministic greeting every day.
        // Persist the last choice per time-of-day and avoid immediate repetition across restarts.
        val optionKey = "hourly_aura_last_option_$period"
        val previousOption = preferences.getInt(optionKey, -1)
        val candidates = options.indices.filter { it != previousOption }
        val index = candidates.random()
        preferences.edit().putInt(optionKey, index).apply()
        val weekendNote = if (weekend) {
            "It's the weekend, so make a little room for rest and the things you enjoy."
        } else {
            "It's a weekday; take it one step at a time and keep your focus steady."
        }
        return (listOf(options[index], weekendNote) + transitions).joinToString(" ")
    }
}
