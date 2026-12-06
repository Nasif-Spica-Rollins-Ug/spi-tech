package com.spitech.abbie

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * Chooses only installed, on-device voices so the fallback never depends on mobile data.
 *
 * Keeping synthesis on-device means the same voice is available with or without
 * internet access. Network-only voices are offered only when the TTS engine has
 * no installed on-device voice at all.
 */
internal object AbbieVoiceSelector {
    fun orderedForPicker(tts: TextToSpeech): List<Voice> {
        val voices = tts.voices.orEmpty()
        val offline = voices.filterNot { it.isNetworkConnectionRequired }
        return offline.sortedWith(voiceComparator())
    }

    fun choose(tts: TextToSpeech, savedVoiceName: String?): Voice? {
        val voices = tts.voices.orEmpty()
        val offline = voices.filterNot { it.isNetworkConnectionRequired }
        val saved = offline.firstOrNull { it.name == savedVoiceName }
        if (saved != null) return saved
        return offline.sortedWith(voiceComparator()).firstOrNull()
    }

    private fun voiceComparator(): Comparator<Voice> {
        val preferredLanguage = Locale.getDefault().language
        val preferredCountry = Locale.getDefault().country
        return compareByDescending<Voice> { it.locale.language == preferredLanguage }
            .thenByDescending { preferredCountry.isNotBlank() && it.locale.country == preferredCountry }
            .thenByDescending { looksFeminine(it.name) }
            .thenByDescending { it.quality }
            .thenBy { it.latency }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    }

    private fun looksFeminine(name: String): Boolean {
        val value = name.lowercase(Locale.ROOT)
        return listOf("female", "woman", "feminine", "sfg", "female_").any(value::contains)
    }
}
