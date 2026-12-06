package com.spitech.abbie

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/**
 * Presents both installed offline voices and network-required voices from the
 * currently selected Android TTS engine. Offline voices remain the safe default.
 */
internal object AbbieVoiceSelector {
    fun orderedForPicker(tts: TextToSpeech, allowOnline: Boolean = true): List<Voice> {
        val voices = tts.voices.orEmpty().filter(::isReady)
        val candidates = if (allowOnline) voices else voices.filterNot { it.isNetworkConnectionRequired }
        return candidates.sortedWith(voiceComparator())
    }

    fun choose(
        tts: TextToSpeech,
        savedVoiceName: String?,
        allowOnline: Boolean = true
    ): Voice? {
        val candidates = orderedForPicker(tts, allowOnline)
        val saved = candidates.firstOrNull { it.name == savedVoiceName }
        if (saved != null) return saved
        return candidates.firstOrNull { !it.isNetworkConnectionRequired } ?: candidates.firstOrNull()
    }

    fun chooseOffline(tts: TextToSpeech): Voice? =
        tts.voices.orEmpty()
            .filter(::isReady)
            .filterNot { it.isNetworkConnectionRequired }
            .sortedWith(voiceComparator())
            .firstOrNull()

    private fun isReady(voice: Voice): Boolean =
        !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)

    private fun voiceComparator(): Comparator<Voice> {
        val preferredLanguage = Locale.getDefault().language
        val preferredCountry = Locale.getDefault().country
        return compareBy<Voice> { it.isNetworkConnectionRequired }
            .thenByDescending { it.locale.language == preferredLanguage }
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
