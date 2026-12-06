import { spawn } from 'node:child_process';
import ffmpegPath from 'ffmpeg-static';
import { getBotSettings, updateBotSettings } from './store.js';

const VOICE_DESIGN_MODEL = process.env.GEMINI_TTS_DESIGN_MODEL || 'gemini-3.8-flash-tts';
const SPEECH_MODEL = process.env.GEMINI_TTS_MODEL || 'gemini-3.8-flash-lite-tts';
const VOICE_DESIGN_PROMPT =
  'An adult woman from Kampala, Uganda, speaking fluent, natural East African English. ' +
  'Her accent should sound authentically Ugandan and East African, with natural local cadence and vowel quality, ' +
  'but remain clear and easy for international listeners to understand. She has a warm, youthful-adult, smooth, ' +
  'medium-pitched voice. Her personality is balanced: naturally warm and caring, lightly playful and expressive ' +
  'when appropriate, and confident and composed when explaining something. Avoid an exaggerated accent, ' +
  'stereotypes, an announcer style, or an artificial customer-service delivery.';

const AZURE_SPEECH_VOICE = 'en-KE-AsiliaNeural';
const AZURE_SPEECH_LOCALE = 'en-KE';

let cachedVoiceId = process.env.GEMINI_TTS_VOICE_ID || null;
let voiceCreationPromise = null;

export async function synthesizeWithFallback({ gemini, azure, logger = console }) {
  const errors = [];

  if (typeof gemini === 'function') {
    try {
      return await gemini();
    } catch {
      errors.push('Gemini');
      if (typeof azure === 'function') {
        logger.info('Spi_tech Gemini voice generation failed; using the Azure Speech backup.');
      }
    }
  }

  if (typeof azure === 'function') {
    try {
      return await azure();
    } catch {
      errors.push('Azure Speech');
    }
  }

  if (errors.length) {
    throw new Error(`${errors.join(' and ')} voice generation failed.`);
  }
  throw new Error('No voice provider is configured.');
}

export function escapeSsmlText(value) {
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

async function createDesignedVoice(apiKey) {
  const response = await fetch('https://generativelanguage.googleapis.com/v1beta/voices', {
    method: 'POST',
    headers: {
      'content-type': 'application/json',
      'x-goog-api-key': apiKey
    },
    body: JSON.stringify({
      store: true,
      voice: {
        model: VOICE_DESIGN_MODEL,
        type: 'prompted',
        display_name: 'Spi_tech Female East African',
        gender: 'female',
        language_code: 'en',
        prompted: { input: VOICE_DESIGN_PROMPT }
      }
    }),
    signal: AbortSignal.timeout(90000)
  });

  if (!response.ok) {
    throw new Error(`Voice design failed (HTTP ${response.status}).`);
  }

  const result = await response.json();
  if (!result.id || !String(result.id).startsWith('voice_')) {
    throw new Error('Google did not return a usable Spi_tech voice ID.');
  }
  return result.id;
}

async function getVoiceId(apiKey) {
  if (cachedVoiceId) return cachedVoiceId;

  const settings = await getBotSettings();
  if (settings.ttsVoiceId) {
    cachedVoiceId = settings.ttsVoiceId;
    return cachedVoiceId;
  }

  if (!voiceCreationPromise) {
    voiceCreationPromise = createDesignedVoice(apiKey)
      .then(async (voiceId) => {
        cachedVoiceId = voiceId;
        try {
          await updateBotSettings((current) => ({ ...current, ttsVoiceId: voiceId }));
        } catch (error) {
          console.error('Spi_tech could not persist its designed voice ID:', error.message);
        }
        return voiceId;
      })
      .finally(() => {
        voiceCreationPromise = null;
      });
  }

  return voiceCreationPromise;
}

function extractAudioData(result) {
  if (result.output_audio?.data) return result.output_audio.data;

  for (const step of result.steps || []) {
    if (step.type !== 'model_output') continue;
    for (const part of step.content || []) {
      if (part.type === 'audio' && part.data) return part.data;
    }
  }
  return null;
}

async function synthesizeGeminiWav(apiKey, text) {
  const voiceId = await getVoiceId(apiKey);
  const response = await fetch('https://generativelanguage.googleapis.com/v1beta/interactions', {
    method: 'POST',
    headers: {
      'content-type': 'application/json',
      'x-goog-api-key': apiKey
    },
    body: JSON.stringify({
      model: SPEECH_MODEL,
      input: [{
        type: 'user_input',
        content: [{
          type: 'text',
          text,
          annotations: [{
            type: 'speech_metadata',
            style: 'Natural, warm, balanced and conversational. Sound friendly and expressive when appropriate, gently playful when the moment is light, and calm and confident when explaining. Use natural pauses and a relaxed speaking pace. Do not sound like a scripted announcer.'
          }]
        }]
      }],
      response_format: { type: 'audio' },
      generation_config: {
        speech_config: [{ voice: voiceId }]
      }
    }),
    signal: AbortSignal.timeout(90000)
  });

  if (!response.ok) {
    throw new Error(`Gemini speech generation failed (HTTP ${response.status}).`);
  }

  const result = await response.json();
  const audioData = extractAudioData(result);
  if (!audioData) {
    throw new Error('Gemini returned no audio data.');
  }

  const wav = Buffer.from(audioData, 'base64');
  if (wav.length < 44 || wav.toString('ascii', 0, 4) !== 'RIFF') {
    throw new Error('Gemini returned an invalid WAV file.');
  }
  return wav;
}

async function synthesizeAzureWav(text) {
  const key = process.env.AZURE_SPEECH_KEY;
  const region = String(process.env.AZURE_SPEECH_REGION || '').trim().toLowerCase();
  const f0OnlyEnabled = process.env.AZURE_SPEECH_F0_ONLY === 'true';

  if (!key || !region) {
    throw new Error('Azure Speech backup requires AZURE_SPEECH_KEY and AZURE_SPEECH_REGION.');
  }
  if (!f0OnlyEnabled) {
    throw new Error('Azure Speech backup is disabled until AZURE_SPEECH_F0_ONLY=true.');
  }
  if (!/^[a-z0-9-]+$/.test(region)) {
    throw new Error('Azure Speech region is invalid.');
  }

  const ssml = `<speak version="1.0" xml:lang="${AZURE_SPEECH_LOCALE}"><voice name="${AZURE_SPEECH_VOICE}">${escapeSsmlText(text)}</voice></speak>`;
  const response = await fetch(`https://${region}.tts.speech.microsoft.com/cognitiveservices/v1`, {
    method: 'POST',
    headers: {
      'Ocp-Apim-Subscription-Key': key,
      'Content-Type': 'application/ssml+xml',
      'X-Microsoft-OutputFormat': 'riff-24khz-16bit-mono-pcm',
      'User-Agent': 'Spi-tech'
    },
    body: ssml,
    signal: AbortSignal.timeout(30000)
  });

  if (!response.ok) {
    throw new Error(`Azure Speech synthesis failed (HTTP ${response.status}).`);
  }

  const wav = Buffer.from(await response.arrayBuffer());
  if (wav.length < 44 || wav.toString('ascii', 0, 4) !== 'RIFF') {
    throw new Error('Azure Speech returned an invalid WAV file.');
  }
  return wav;
}


export function createAzureSpeechSsml(text, ratePercent = 98, pitchPercent = 118) {
  const safeText = String(text || '').trim().slice(0, 1200);
  if (!safeText) throw new Error('There is no text to synthesize.');
  const rate = Math.max(-50, Math.min(50, Math.round(Number(ratePercent) - 100)));
  const pitch = Math.max(-50, Math.min(50, Math.round(Number(pitchPercent) - 100)));
  const signed = (value) => value > 0 ? '+' + value + '%' : value + '%';
  return '<speak version="1.0" xml:lang="' + AZURE_SPEECH_LOCALE + '"><voice name="' +
    AZURE_SPEECH_VOICE + '"><prosody rate="' + signed(rate) + '" pitch="' + signed(pitch) +
    '">' + escapeSsmlText(safeText) + '</prosody></voice></speak>';
}

export async function synthesizeAzureSpeechAudio(text, ratePercent = 98, pitchPercent = 118) {
  const key = process.env.AZURE_SPEECH_KEY;
  const region = String(process.env.AZURE_SPEECH_REGION || '').trim().toLowerCase();
  if (!key || !region || process.env.AZURE_SPEECH_F0_ONLY !== 'true') {
    throw new Error('Azure Speech F0 is not configured.');
  }
  if (!/^[a-z0-9-]+$/.test(region)) throw new Error('Azure Speech region is invalid.');
  const ssml = createAzureSpeechSsml(text, ratePercent, pitchPercent);
  const response = await fetch('https://' + region + '.tts.speech.microsoft.com/cognitiveservices/v1', {
    method: 'POST',
    headers: {
      'Ocp-Apim-Subscription-Key': key,
      'Content-Type': 'application/ssml+xml',
      'X-Microsoft-OutputFormat': 'ogg-24khz-16bit-mono-opus',
      'User-Agent': 'Spi-tech-Abbie'
    },
    body: ssml,
    signal: AbortSignal.timeout(30000)
  });
  if (!response.ok) throw new Error('Azure Speech synthesis failed (HTTP ' + response.status + ').');
  const audio = Buffer.from(await response.arrayBuffer());
  if (audio.length < 100 || audio.toString('ascii', 0, 4) !== 'OggS') {
    throw new Error('Azure Speech returned invalid OGG/Opus audio.');
  }
  return audio;
}

function convertWavToOggOpus(wav) {
  if (!ffmpegPath) {
    return Promise.reject(new Error('The audio encoder is unavailable on this server.'));
  }

  return new Promise((resolve, reject) => {
    const encoder = spawn(ffmpegPath, [
      '-hide_banner',
      '-loglevel', 'error',
      '-f', 'wav',
      '-i', 'pipe:0',
      '-vn',
      '-ac', '1',
      '-ar', '48000',
      '-c:a', 'libopus',
      '-b:a', '32k',
      '-vbr', 'on',
      '-application', 'voip',
      '-f', 'ogg',
      'pipe:1'
    ], { stdio: ['pipe', 'pipe', 'pipe'] });

    const output = [];
    let outputBytes = 0;
    let errorOutput = '';

    encoder.stdout.on('data', (chunk) => {
      outputBytes += chunk.length;
      if (outputBytes > 8 * 1024 * 1024) {
        encoder.kill('SIGKILL');
        reject(new Error('The generated voice note exceeded the WhatsApp size limit.'));
        return;
      }
      output.push(chunk);
    });
    encoder.stderr.on('data', (chunk) => {
      errorOutput += chunk.toString();
    });
    encoder.on('error', reject);
    encoder.on('close', (code) => {
      if (code !== 0) {
        reject(new Error(`Could not encode the WhatsApp voice note: ${errorOutput.slice(0, 200)}`));
        return;
      }
      const ogg = Buffer.concat(output);
      if (ogg.length < 100 || ogg.toString('ascii', 0, 4) !== 'OggS') {
        reject(new Error('The audio encoder returned an invalid voice note.'));
        return;
      }
      resolve(ogg);
    });
    encoder.stdin.on('error', reject);
    encoder.stdin.end(wav);
  });
}

/**
 * Creates a WhatsApp-ready OGG/Opus voice note. Gemini is the primary
 * provider; Azure Speech F0 is an optional backup. The reply pipeline sends
 * every conversational answer as text and then as a matching voice note.
 */
export function prepareSpeechText(text) {
  return String(text || '').trim().slice(0, 1500)
    .replace(/\bSpi_tech\b/gi, 'Spy-tech');
}

export async function createVoiceNote(text) {
  const transcript = prepareSpeechText(text);
  if (!transcript) throw new Error('There is no reply text to speak.');

  const apiKey = process.env.GEMINI_API_KEY;
  const hasAzureSettings = Boolean(
    process.env.AZURE_SPEECH_KEY || process.env.AZURE_SPEECH_REGION
  );

  const wav = await synthesizeWithFallback({
    gemini: apiKey ? () => synthesizeGeminiWav(apiKey, transcript) : null,
    azure: hasAzureSettings ? () => synthesizeAzureWav(transcript) : null
  });

  return convertWavToOggOpus(wav);
}
