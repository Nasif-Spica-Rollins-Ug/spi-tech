package com.spitech.abbie

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/** Shared, restrained personality layer for every spoken notification and greeting. */
internal object AbbieAnnouncementVoice {
    fun compose(context: Context, message: String, category: String): String =
        message.trim().ifBlank { "I'm here and ready." }
}

/** Ordered battery milestones, with every percentage in descending drain order. */
internal object AbbieBatteryMilestones {
    val draining = listOf(100, 90, 80, 70, 65, 60, 50, 45, 40, 35, 30, 25, 20, 15, 10, 5, 4, 3, 2, 1)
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

/** One short tick per observed percentage point; large missed jumps are safely capped. */
internal object AbbieBatteryTickPolicy {
    fun count(previousPercent: Int, currentPercent: Int): Int {
        if (previousPercent !in 0..100 || currentPercent !in 0..100) return 0
        return abs(currentPercent - previousPercent).coerceAtMost(3)
    }
}

/** Calendar-aware hourly greeting kept deliberately short for unobtrusive hourly updates. */
internal object AbbieHourlyComposer {
    fun create(context: Context, calendar: Calendar = Calendar.getInstance()): String =
        compose(calendar)

    internal fun compose(calendar: Calendar): String {
        val locale = Locale.getDefault()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val time = SimpleDateFormat("h:mm a", locale).format(calendar.time)
        val options = when (hour) {
            in 5..11 -> listOf(
                "Good morning. It's $time; let's make today count.",
                "Morning check-in: $time. Take today one step at a time."
            )
            in 12..16 -> listOf(
                "Good afternoon. It's $time; keep your momentum steady.",
                "Afternoon check-in: $time. Take a breath and keep going."
            )
            in 17..20 -> listOf(
                "Good evening. It's $time; give yourself credit for today.",
                "Evening check-in: $time. Let's keep the rest of today peaceful."
            )
            else -> listOf(
                "It's $time. Slow down, take care, and let tomorrow wait.",
                "Night check-in: $time. Rest is part of making progress."
            )
        }
        return options.random()
    }
}
