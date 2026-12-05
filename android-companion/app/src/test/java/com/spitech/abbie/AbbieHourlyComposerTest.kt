package com.spitech.abbie

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AbbieHourlyComposerTest {
    @Test
    fun hourlyGreetingStaysShortAcrossDayParts() {
        val hours = listOf(7, 13, 19, 23)
        hours.forEach { hour ->
            val calendar = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour) }
            val words = AbbieHourlyComposer.compose(calendar).split(Regex("\\s+"))
            assertTrue("Greeting at $hour:00 should be at most 12 words", words.size <= 12)
        }
    }
}
