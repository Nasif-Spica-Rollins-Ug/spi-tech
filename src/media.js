import { downloadMediaMessage } from '@whiskeysockets/baileys';
import pino from 'pino';

const logger = pino({ level: 'silent' });
const MAX_IMAGE_BYTES = 6 * 1024 * 1024;
const MAX_AUDIO_BYTES = 8 * 1024 * 1024;
const MAX_STICKER_BYTES = 3 * 1024 * 1024;
const REQUEST_TIMEOUT_MS = 60000;
const DOWNLOAD_TIMEOUT_MS = 45000;
const MAX_PROVIDER_ATTEMPTS = 3;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function isRetryable(error) {
  return error?.name === 'AbortError'
    || error?.name === 'TimeoutError'
    || /fetch failed|network|temporar|timed? ?out/i.test(error?.message || '')
    || [408, 429, 500, 502, 503, 504].some((status) =>
      String(error?.message || '').includes(`HTTP ${status}`)
    );
}

function unwrap(message) {
  let content = message?.message || {};
  for (let depth = 0; depth < 5; depth += 1) {
    const wrapped =
      content.ephemeralMessage?.message ||
      content.viewOnceMessage?.message ||
      content.viewOnceMessageV2?.message ||
      content.viewOnceMessageV2Extension?.message ||
      content.documentWithCaptionMessage?.message ||
      content.deviceSentMessage?.message ||
      content.editedMessage?.message;
    if (!wrapped) break;
    content = wrapped;
  }
  return content;
}

function mediaKind(content) {
  if (content.imageMessage) return 'image';
  if (content.stickerMessage) return 'sticker';
  if (content.audioMessage) return 'audio';
  return null;
}

async function download(sock, message, maxBytes) {
  const downloadPromise = downloadMediaMessage(
    message,
    'buffer',
    {},
    { logger, reuploadRequest: (msg) => sock.updateMediaMessage(msg) }
  );
  let timeout;
  const buffer = await Promise.race([
    downloadPromise,
    new Promise((_, reject) => {
      timeout = setTimeout(() => reject(new Error('WhatsApp media download timed out after 45 seconds.')), DOWNLOAD_TIMEOUT_MS);
    })
  ]).finally(() => clearTimeout(timeout));
  const data = Buffer.isBuffer(buffer) ? buffer : Buffer.from(buffer);
  if (!data.length || data.length > maxBytes) {
    throw new Error('Media is empty or exceeds the supported size limit.');
  }
  return data;
}

async function askGeminiForMedia({ apiKey, model, mimeType, bytes, prompt }) {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;
  let lastError;
  for (let attempt = 1; attempt <= MAX_PROVIDER_ATTEMPTS; attempt += 1) {
    try {
      const response = await fetch(url, {
        method: 'POST',
        headers: {
          'content-type': 'application/json',
          'x-goog-api-key': apiKey
        },
        body: JSON.stringify({
          contents: [{
            role: 'user',
            parts: [
              { text: prompt },
              { inlineData: { mimeType, data: bytes.toString('base64') } }
            ]
          }],
          generationConfig: { maxOutputTokens: 500, temperature: 0.2 }
        }),
        signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS)
      });
      if (!response.ok) {
        const detail = await response.text().catch(() => '');
        throw new Error(`Gemini media request failed (HTTP ${response.status}): ${detail.slice(0, 240)}`);
      }
      const result = await response.json();
      const text = result.candidates?.[0]?.content?.parts
        ?.map((part) => part.text || '')
        .join('')
        .trim();
      if (!text) throw new Error('Gemini returned no media understanding text.');
      return text.slice(0, 2500);
    } catch (error) {
      lastError = error;
      const retry = attempt < MAX_PROVIDER_ATTEMPTS && isRetryable(error);
      console.warn(`Spi_tech Gemini media attempt ${attempt} failed:`, error.message);
      if (!retry) break;
      await sleep(1200 * (2 ** (attempt - 1)));
    }
  }
  if (lastError?.name === 'TimeoutError' || lastError?.name === 'AbortError'
      || /aborted due to timeout/i.test(lastError?.message || '')) {
    throw new Error('Gemini took too long to analyse the media after three attempts. Please try again shortly.');
  }
  throw lastError;
}

async function transcribeWithGroq(bytes, mimeType) {
  // Groq transcription is usage-billed. Keep it disabled unless the owner explicitly opts in.
  const apiKey = process.env.GROQ_API_KEY;
  if (process.env.GROQ_TRANSCRIPTION_ENABLED !== 'true' || !apiKey) return null;
  const extension = mimeType.includes('ogg') ? 'ogg'
    : mimeType.includes('mpeg') ? 'mp3'
      : mimeType.includes('mp4') ? 'm4a'
        : mimeType.includes('wav') ? 'wav'
          : mimeType.includes('amr') ? 'amr' : 'audio';
  const form = new FormData();
  form.append('file', new Blob([bytes], { type: mimeType }), `voice-note.${extension}`);
  form.append('model', process.env.GROQ_TRANSCRIPTION_MODEL || 'whisper-large-v3-turbo');
  form.append('response_format', 'json');
  form.append(
    'prompt',
    'Transcribe faithfully. Preserve the original language, Luganda words, English-Luganda code-switching, names and slang. Do not translate or invent missing words.'
  );
  const response = await fetch('https://api.groq.com/openai/v1/audio/transcriptions', {
    method: 'POST',
    headers: { authorization: `Bearer ${apiKey}` },
    body: form,
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS)
  });
  if (!response.ok) {
    const detail = await response.text().catch(() => '');
    throw new Error(`Groq transcription failed (HTTP ${response.status}): ${detail.slice(0, 240)}`);
  }
  const result = await response.json();
  const transcript = String(result.text || '').trim();
  return transcript || null;
}

/**
 * Transcribe with the normal multimodal model first, then switch to Google's
 * dedicated transcription model only after a transient provider failure.
 * This keeps image handling and the text-response model untouched.
 */
export async function transcribeWithGeminiFallback({ apiKey, mimeType, bytes, prompt }) {
  const primaryModel = process.env.GEMINI_MEDIA_MODEL || 'gemini-3.5-flash-lite';
  const fallbackModel = process.env.GEMINI_TRANSCRIPTION_MODEL || 'gemini-3.5-transcribe';

  try {
    return await askGeminiForMedia({
      apiKey, model: primaryModel, mimeType, bytes, prompt
    });
  } catch (primaryError) {
    if (!isRetryable(primaryError) || fallbackModel === primaryModel) {
      throw primaryError;
    }
    console.warn(
      `Spi_tech: Gemini voice model ${primaryModel} unavailable; trying dedicated transcription model ${fallbackModel}.`
    );
    try {
      return await askGeminiForMedia({
        apiKey, model: fallbackModel, mimeType, bytes, prompt
      });
    } catch (fallbackError) {
      throw new Error(
        `Gemini voice transcription failed on both models. Primary: ${primaryError.message}; fallback: ${fallbackError.message}`
      );
    }
  }
}

/**
 * Converts supported WhatsApp media into bounded text for the existing brain.
 * Errors are returned to the caller and never thrown into the message loop.
 */
export async function processIncomingMedia(sock, message) {
  const content = unwrap(message);
  const kind = mediaKind(content);
  if (!kind) return null;

  let stage = 'validation';
  try {
    if (kind === 'image' || kind === 'sticker') {
      const meta = kind === 'sticker' ? content.stickerMessage : content.imageMessage;
      const mimeType = String(meta.mimetype || 'image/jpeg').toLowerCase();
      if (!['image/jpeg', 'image/png', 'image/webp'].includes(mimeType)) {
        throw new Error('This image format is not supported. Please send JPEG, PNG or WebP.');
      }
      const maxBytes = kind === 'sticker' ? MAX_STICKER_BYTES : MAX_IMAGE_BYTES;
      if (Number(meta.fileLength || 0) > maxBytes) {
        throw new Error(kind === 'sticker' ? 'That sticker is too large to inspect safely.' : 'That image is too large. Please send an image smaller than 6 MB.');
      }
      if (!process.env.GEMINI_API_KEY) {
        throw new Error('Image understanding is unavailable because the Gemini API key is not configured.');
      }
      stage = 'WhatsApp image download';
      const bytes = await download(sock, message, maxBytes);
      stage = kind === 'sticker' ? 'Gemini sticker safety analysis' : 'Gemini image analysis';
      const model = process.env.GEMINI_MEDIA_MODEL || 'gemini-3.5-flash-lite';
      if (kind === 'sticker') {
        const result = await askGeminiForMedia({
          apiKey: process.env.GEMINI_API_KEY,
          model,
          mimeType,
          bytes,
          prompt: 'You are a strict visual safety classifier. Inspect the sticker itself, not its filename. Return one JSON object only: {"explicitSexualContent": true or false, "confidence":"high"|"medium"|"low", "description":"short neutral description"}. Set explicitSexualContent=true with confidence=high ONLY when clearly visible exposed genitals, explicit sexual activity, or pornographic nudity is present. Suggestive jokes, clothed people, ordinary skin, cartoons without explicit anatomy, medical/educational content, and ambiguous images must be false. Do not omit any JSON field.'
        });
        try {
          const jsonText = result.match(/\{[\s\S]*\}/)?.[0];
          const parsed = JSON.parse(jsonText || '{}');
          const confidenceText = String(parsed.confidence || '').toLowerCase();
          const explicitPhrase = /\b(explicit nudity|exposed genitals|visible genitals|pornographic nudity|explicit sexual activity|sexual intercourse)\b/i.test(result);
          const explicitSexualContent = parsed.explicitSexualContent === true || explicitPhrase;
          const confidence = ['high', 'medium', 'low'].includes(confidenceText)
            ? confidenceText
            : (explicitPhrase ? 'high' : 'low');
          console.info('Spi_tech sticker moderation result:', {
            explicitSexualContent,
            confidence,
            structuredResult: typeof parsed.explicitSexualContent === 'boolean'
          });
          return {
            kind,
            text: String(parsed.description || (explicitSexualContent ? 'Potentially explicit sexual content.' : 'Sticker received.')).slice(0, 500),
            moderation: { explicitSexualContent, confidence }
          };
        } catch {
          const explicitPhrase = /\b(explicit nudity|exposed genitals|visible genitals|pornographic nudity|explicit sexual activity|sexual intercourse)\b/i.test(result);
          return {
            kind,
            text: explicitPhrase ? 'Potentially explicit sexual content.' : 'Sticker received; automatic safety classification was inconclusive.',
            moderation: { explicitSexualContent: explicitPhrase, confidence: explicitPhrase ? 'high' : 'low' }
          };
        }
      }
      const description = await askGeminiForMedia({
        apiKey: process.env.GEMINI_API_KEY,
        model,
        mimeType,
        bytes,
        prompt: 'Describe only what is visibly present in this image. Read visible text when legible. Do not identify real people or guess private attributes. Be concise and distinguish uncertainty.'
      });
      return { kind, text: description };
    }

    const meta = content.audioMessage;
    const mimeType = String(meta.mimetype || 'audio/ogg').split(';')[0].toLowerCase();
    if (!/^audio\//.test(mimeType)) throw new Error('The attached voice note has an unsupported audio type.');
    if (Number(meta.fileLength || 0) > MAX_AUDIO_BYTES) {
      throw new Error('That voice note is too large. Please send audio smaller than 8 MB.');
    }
    if (process.env.GROQ_TRANSCRIPTION_ENABLED !== 'true' && !process.env.GEMINI_API_KEY) {
      throw new Error('Voice transcription is unavailable because no free transcription provider is configured.');
    }
    stage = 'WhatsApp voice-note download';
    const bytes = await download(sock, message, MAX_AUDIO_BYTES);
    let transcript = null;
    try {
      stage = 'Groq voice transcription';
      transcript = await transcribeWithGroq(bytes, mimeType);
    } catch (error) {
      console.warn('Spi_tech Groq transcription unavailable:', error.message);
    }
    if (!transcript && process.env.GEMINI_API_KEY) {
      stage = 'Gemini voice transcription';
      transcript = await transcribeWithGeminiFallback({
        apiKey: process.env.GEMINI_API_KEY,
        mimeType,
        bytes,
        prompt: 'Transcribe this audio faithfully. Preserve Luganda, English, Swahili and code-switching as spoken. Do not translate, paraphrase, or invent words. Return only the transcript. If speech is unclear, mark the uncertain portion.'
      });
    }
    if (!transcript) throw new Error('I could not transcribe that voice note with the available free services.');
    return { kind, text: transcript };
  } catch (error) {
    console.error(`Spi_tech ${kind} processing error during ${stage}:`, error.message);
    return { kind, error: error.message };
  }
}
