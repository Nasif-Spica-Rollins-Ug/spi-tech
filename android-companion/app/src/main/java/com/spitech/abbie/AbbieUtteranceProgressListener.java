package com.spitech.abbie;

import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

/**
 * Bridges Android's deprecated abstract TTS error callback to the modern error-code
 * callback so Kotlin listeners can implement only the current API.
 */
public abstract class AbbieUtteranceProgressListener extends UtteranceProgressListener {
    @Override
    @Deprecated
    public final void onError(String utteranceId) {
        onError(utteranceId, TextToSpeech.ERROR);
    }
}
