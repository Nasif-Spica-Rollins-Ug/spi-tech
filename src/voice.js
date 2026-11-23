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

let cachedVoiceId = process.env.GEMINI_TTS_VOICE_ID || null;
let voiceCreationPromise = null;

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
    const detail = await response.text().catch(() => '');
    throw new Error(`Voice design failed (HTTP ${response.status}): ${detail.slice(0, 240)}`);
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

async function synthesizeWav(apiKey, voiceId, text) {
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
    const detail = await response.text().catch(() => '');
    throw new Error(`Speech generation failed (HTTP ${response.status}): ${detail.slice(0, 240)}`);
  }

  const result = await response.json();
  const audioData = extractAudioData(result);
  if (!audioData) {
    throw new Error('The speech service returned no audio data.');
  }

  const wav = Buffer.from(audioData, 'base64');
  if (wav.length < 44 || wav.toString('ascii', 0, 4) !== 'RIFF') {
    throw new Error('The speech service returned an invalid WAV file.');
  }
  return wav;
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
 * Creates a WhatsApp-ready OGG/Opus voice note using Spi_tech's saved,
 * custom-designed female East African voice. The voice is created only
 * after someone explicitly requests a spoken reply.
 */
export async function createVoiceNote(text) {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey) throw new Error('GEMINI_API_KEY is not configured.');

  const transcript = String(text || '').trim().slice(0, 1500);
  if (!transcript) throw new Error('There is no reply text to speak.');

  const voiceId = await getVoiceId(apiKey);
  const wav = await synthesizeWav(apiKey, voiceId, transcript);
  return convertWavToOggOpus(wav);
}
