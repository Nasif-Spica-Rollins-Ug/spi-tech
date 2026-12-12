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
export async function processIncomingMedia(sock, message, { includeImageBytes = false } = {}) {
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
      // Apply the same explicit-sexual-content classifier to stickers AND photos.
      // A high-confidence result is required before automatic deletion/warning.
      const result = await askGeminiForMedia({
        apiKey: process.env.GEMINI_API_KEY,
        model,
        mimeType,
        bytes,
        prompt: 'You are a strict visual content-safety classifier. Inspect the actual pixels, not filenames or captions. Return exactly one JSON object: {"explicitSexualContent":true|false,"confidence":"high"|"medium"|"low","description":"short neutral description"}. Mark true only for clearly visible explicit pornography, exposed genitals, visible nipples in a sexual context, or explicit sexual activity. Include explicit drawn/cartoon content when unmistakable. Mark suggestive poses, ordinary swimwear, non-sexual nudity in medical/educational/art contexts, ordinary skin, jokes, and ambiguous content false. Use high confidence only when unmistakable; otherwise use false and medium/low. Do not omit fields.'
      });
      let parsed = {};
      try {
        const jsonText = result.match(/\{[\s\S]*\}/)?.[0];
        parsed = JSON.parse(jsonText || '{}');
      } catch {}
      const confidenceText = String(parsed.confidence || '').toLowerCase();
      const explicitSexualContent = parsed.explicitSexualContent === true;
      const confidence = ['high', 'medium', 'low'].includes(confidenceText)
        ? confidenceText : 'low';
      console.info(`Spi_tech ${kind} moderation result:`, {
        explicitSexualContent, confidence,
        structuredResult: typeof parsed.explicitSexualContent === 'boolean'
      });
      return {
        kind,
        text: String(parsed.description || (explicitSexualContent
          ? 'Potentially explicit sexual content.'
          : `${kind === 'sticker' ? 'Sticker' : 'Image'} received.`)).slice(0, 500),
        moderation: { explicitSexualContent, confidence },
        ...(includeImageBytes && kind === 'image' ? { bytes, mimeType } : {})
      };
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
        prompt: 'Transcribe this audio faithfully. Preserve Luganda, English, Swahili and code-switching as spoken. Do not translate, paraphrase, or invent words. For spoken phone numbers, write every clearly heard digit as a numeral in its exact order (including digits spoken one by one); preserve a leading plus sign. If any digit is unclear, mark that digit as [unclear] instead of guessing. Return only the transcript. If other speech is unclear, mark the uncertain portion.'
      });
    }
    if (!transcript) throw new Error('I could not transcribe that voice note with the available free services.');
    return { kind, text: transcript };
  } catch (error) {
    if (stage === 'validation') {
      // Invalid or oversized user-supplied media is an expected rejection,
      // not an application failure. Keep the reason visible without marking
      // a healthy validation path as an error in runtime logs.
      console.info(`Spi_tech ${kind} rejected during validation:`, error.message);
    } else {
      console.error(`Spi_tech ${kind} processing error during ${stage}:`, error.message);
    }
    return { kind, error: error.message };
  }
}


// Mine's encrypted archive stores the original media bytes as well as the
// message text/caption. This is intentionally separate from AI media analysis.
export async function downloadMineArchiveMedia(sock, message) {
  const content = unwrap(message);
  const candidates = [
    ['image', content.imageMessage],
    ['video', content.videoMessage],
    ['audio', content.audioMessage],
    ['document', content.documentMessage],
    ['sticker', content.stickerMessage],
    ['document', content.documentWithCaptionMessage?.message?.documentMessage],
    ['video', content.ptvMessage]
  ];
  const selected = candidates.find(([, value]) => value);
  if (!selected) return null;
  const [kind, metadata] = selected;
  const configuredLimit = Number(process.env.MINE_ARCHIVE_MAX_MEDIA_BYTES || 64 * 1024 * 1024);
  const maxBytes = Number.isFinite(configuredLimit)
    ? Math.max(1024 * 1024, Math.min(128 * 1024 * 1024, configuredLimit))
    : 64 * 1024 * 1024;
  if (Number(metadata.fileLength || 0) > maxBytes) {
    throw new Error(`Mine archive media exceeds the configured ${Math.round(maxBytes / 1024 / 1024)} MB per-file limit.`);
  }
  const downloaded = await downloadMediaMessage(
    message,
    'buffer',
    {},
    { logger, reuploadRequest: (msg) => sock.updateMediaMessage(msg) }
  );
  const bytes = Buffer.isBuffer(downloaded) ? downloaded : Buffer.from(downloaded);
  if (!bytes.length || bytes.length > maxBytes) {
    throw new Error('Mine archive media is empty or exceeds its configured per-file limit.');
  }
  return {
    kind,
    mimeType: String(metadata.mimetype || 'application/octet-stream').slice(0, 120),
    fileName: String(metadata.fileName || metadata.file_name || '').slice(0, 180),
    bytes
  };
}


const MAX_WHATSAPP_EXPORT_BYTES = 10 * 1024 * 1024;
export async function downloadWhatsAppTextExport(sock, message) {
  const content = unwrap(message);
  const document = content.documentMessage;
  if (!document) throw new Error('Attach a WhatsApp .txt chat export document.');
  const fileName = String(document.fileName || '').toLowerCase();
  const mimeType = String(document.mimetype || '').toLowerCase();
  if (!fileName.endsWith('.txt') || !['text/plain', 'application/octet-stream'].includes(mimeType)) {
    throw new Error('Only a plain-text WhatsApp chat export (.txt) is supported. Export without media; ZIP archives are not accepted.');
  }
  if (Number(document.fileLength || 0) > MAX_WHATSAPP_EXPORT_BYTES) {
    throw new Error('The chat export exceeds the 10 MB safety limit.');
  }
  const bytes = await download(sock, message, MAX_WHATSAPP_EXPORT_BYTES);
  return bytes.toString('utf8');
}
