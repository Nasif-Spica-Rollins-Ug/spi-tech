import { spawn } from 'node:child_process';
import ffmpegPath from 'ffmpeg-static';

const MODEL = '@cf/black-forest-labs/flux-2-klein-4b';
const REQUEST_TIMEOUT_MS = 120000;
const MAX_PROMPT_LENGTH = 1000;
const MAX_INPUT_BYTES = 6 * 1024 * 1024;
const MAX_OUTPUT_BYTES = 15 * 1024 * 1024;
const REQUEST_COOLDOWN_MS = 30 * 1000;
const lastRequests = new Map();

export function isGroupChatImageRequest(value) {
  const text = String(value || '').trim();
  if (!text) return false;
  const action = /\b(?:screenshot|screen\s*shot|recreat(?:e|ion)|generate|make|create|draw|render|show|picture|photo|image|visuali[sz]e)\b/i;
  const groupChat = /\b(?:(?:this|current|our|the)\s+){1,2}(?:(?:whatsapp|group)\s+){0,2}(?:group\s+)?(?:chat|conversation|messages)\b/i;
  const reverse = /\b(?:chat|conversation|messages)\b.{0,70}\b(?:screenshot|screen\s*shot|recreat(?:e|ion)|image|picture|photo|visuali[sz]e)\b/i;
  return (action.test(text) && groupChat.test(text)) || reverse.test(text);
}

export function parseGenerateCommand(value) {
  const original = String(value || '').trim();
  if (!original) return { matched: false, prompt: '' };
  // Keep the legacy exclamation-prefixed command namespace separate from natural-language requests.
  if (/^!generate\b/i.test(original)) return { matched: false, prompt: '' };
  if (isGroupChatImageRequest(original)) return { matched: true, prompt: '', kind: 'group_chat' };

  const withoutPoliteLead = original
    .replace(/^(?:(?:hey|okay|ok|please|kindly|spi[_ ]?tech|abbie)\b[\s,:-]*)+/i, '')
    .trim();
  if (/^(?:generate|create|draw|paint|illustrate|design|render)$/i.test(withoutPoliteLead)) {
    return { matched: true, prompt: '' };
  }

  const hasDirectImageVerb = /\b(?:generate|create|draw|paint|illustrate|design|render)\b/i.test(original);
  const hasMakeOrShowImage = /\b(?:make|show|give)\b.{0,55}\b(?:me\s+)?(?:an?\s+)?(?:image|picture|photo|illustration|drawing|artwork|wallpaper)\b/i.test(original)
    || /\b(?:make|show|give)\s+(?:me\s+)?(?:a|an)\s+(?!laugh|smile|speech|presentation|report|summary|plan|list|website|spreadsheet|document|essay|code|recipe)\w+/i.test(original);
  const explicitImageRequest = /\b(?:i\s+want|i\s+need|can\s+you|could\s+you|would\s+you|please|kindly)\b.{0,70}\b(?:image|picture|photo|illustration|drawing|artwork|wallpaper)\b/i.test(original);
  if (!hasDirectImageVerb && !hasMakeOrShowImage && !explicitImageRequest) return { matched: false, prompt: '' };

  let prompt = original
    .replace(/^(?:(?:hey|okay|ok|please|kindly|spi[_ ]?tech|abbie)\b[\s,:-]*)+/i, '')
    .replace(/^(?:can|could|would)\s+you\s+/i, '')
    .replace(/^i\s+(?:want|need)\s+(?:you\s+to\s+)?/i, '')
    .replace(/^(?:please|kindly)\s+/i, '')
    .replace(/^(?:generate|create|draw|paint|illustrate|design|render|make|show|give)\s+/i, '')
    .replace(/^(?:me\s+)?(?:an?\s+)?(?:image|picture|photo|illustration|drawing|artwork|wallpaper)\s+(?:of\s+)?/i, '')
    .replace(/^me\s+/i, '')
    .replace(/[?!.]+$/g, '')
    .trim();

  if (/^(?:a\s+)?(?:report|summary|plan|list|answer|explanation|essay|code|recipe|website|spreadsheet|document)\b/i.test(prompt)) {
    return { matched: false, prompt: '' };
  }
  return { matched: true, prompt };
}

export function isImageEditPrompt(value) {
  const text = String(value || '').trim();
  if (!text) return false;
  return /^(?:(?:please|kindly)\s+)?(?:(?:can|could|would)\s+you\s+)?(?:(?:please|kindly)\s+)?(?:edit|change|modify|transform|turn|make|replace|remove|add|put|swap|blur|crop|enhance|restore|colori[sz]e|redraw|reimagine|restyle|remove|erase)\b/i.test(text);
}

function configuredCredentials() {
  return {
    accountId: String(process.env.CLOUDFLARE_ACCOUNT_ID || '').trim(),
    apiToken: String(process.env.CLOUDFLARE_API_TOKEN || '').trim()
  };
}

async function resizeReferenceImage(image) {
  const bytes = Buffer.isBuffer(image?.bytes) ? image.bytes : Buffer.from(image?.bytes || []);
  if (!bytes.length || bytes.length > MAX_INPUT_BYTES) {
    throw new Error('Please send an image smaller than 6 MB.');
  }

  const width = Number(image.width || 0);
  const height = Number(image.height || 0);
  if (width > 0 && height > 0 && width <= 512 && height <= 512) {
    return { bytes, mimeType: image.mimeType || 'image/jpeg' };
  }
  if (!ffmpegPath) throw new Error('Image editing is temporarily unavailable because the image converter is missing.');

  return await new Promise((resolve, reject) => {
    const child = spawn(ffmpegPath, [
      '-hide_banner', '-loglevel', 'error',
      '-i', 'pipe:0',
      '-vf', 'scale=512:512:force_original_aspect_ratio=decrease',
      '-frames:v', '1',
      '-f', 'image2pipe', '-vcodec', 'png', 'pipe:1'
    ], { stdio: ['pipe', 'pipe', 'pipe'] });

    const output = [];
    const errors = [];
    let outputLength = 0;
    child.stdout.on('data', (chunk) => {
      outputLength += chunk.length;
      if (outputLength > 4 * 1024 * 1024) {
        child.kill('SIGKILL');
        reject(new Error('The uploaded image could not be prepared within the size limit.'));
        return;
      }
      output.push(chunk);
    });
    child.stderr.on('data', (chunk) => {
      if (Buffer.concat(errors).length < 3000) errors.push(chunk);
    });
    child.once('error', (error) => reject(new Error(`Image conversion failed: ${error.message}`)));
    child.once('close', (code) => {
      if (code !== 0 || !output.length) {
        reject(new Error(`I could not prepare that image for editing. ${Buffer.concat(errors).toString('utf8').slice(0, 300)}`));
        return;
      }
      resolve({ bytes: Buffer.concat(output), mimeType: 'image/png' });
    });
    child.stdin.on('error', () => {});
    child.stdin.end(bytes);
  });
}

export async function requestCloudflareImage({ prompt, image = null, fetchImpl = fetch, credentials = configuredCredentials() }) {
  const cleanPrompt = String(prompt || '').trim();
  if (!cleanPrompt) throw new Error('Add a description after generate.');
  if (cleanPrompt.length > MAX_PROMPT_LENGTH) {
    throw new Error(`Please keep image instructions under ${MAX_PROMPT_LENGTH} characters.`);
  }
  if (!credentials.accountId || !credentials.apiToken) {
    throw new Error('Image generation is not configured yet. Please ask the bot owner to finish the setup.');
  }

  const form = new FormData();
  form.append('prompt', cleanPrompt);
  form.append('width', '1024');
  form.append('height', '768');

  if (image) {
    const prepared = await resizeReferenceImage(image);
    form.append(
      'input_image_0',
      new Blob([prepared.bytes], { type: prepared.mimeType }),
      prepared.mimeType === 'image/png' ? 'reference.png' : 'reference.jpg'
    );
  }

  const url = `https://api.cloudflare.com/client/v4/accounts/${encodeURIComponent(credentials.accountId)}/ai/run/${MODEL}`;
  const response = await fetchImpl(url, {
    method: 'POST',
    headers: { authorization: `Bearer ${credentials.apiToken}` },
    body: form,
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS)
  });

  if (!response.ok) {
    const detail = await response.text().catch(() => '');
    const error = new Error(`Cloudflare image request failed (HTTP ${response.status}): ${detail.slice(0, 500)}`);
    error.status = response.status;
    throw error;
  }

  const contentType = String(response.headers.get('content-type') || '').toLowerCase();
  let output;
  if (contentType.startsWith('image/')) {
    output = Buffer.from(await response.arrayBuffer());
  } else {
    const payload = await response.json();
    const encoded = payload?.result?.image || payload?.image || payload?.result?.data;
    if (typeof encoded !== 'string' || !encoded.trim()) {
      const detail = payload?.errors?.map((item) => item.message).filter(Boolean).join('; ');
      throw new Error(detail || 'The image provider returned no image.');
    }
    const base64 = encoded.replace(/^data:image\/[^;]+;base64,/i, '');
    output = Buffer.from(base64, 'base64');
  }

  if (!output.length || output.length > MAX_OUTPUT_BYTES) {
    throw new Error('The image provider returned an empty or oversized image.');
  }
  return output;
}

export async function generateAndSendImage(sock, { remoteJid, sender, prompt, image = null }) {
  const { accountId, apiToken } = configuredCredentials();
  if (!accountId || !apiToken) {
    await sock.sendMessage(remoteJid, {
      text: 'Image generation is not configured yet. Please ask the bot owner to finish the setup.'
    });
    return false;
  }

  const requestKey = `${remoteJid}:${sender || remoteJid}`;
  const now = Date.now();
  const previous = lastRequests.get(requestKey) || 0;
  const remaining = REQUEST_COOLDOWN_MS - (now - previous);
  if (remaining > 0) {
    await sock.sendMessage(remoteJid, {
      text: `Please wait ${Math.ceil(remaining / 1000)} seconds before requesting another image.`
    });
    return false;
  }
  lastRequests.set(requestKey, now);
  if (lastRequests.size > 2000) {
    for (const [key, timestamp] of lastRequests) {
      if (now - timestamp > REQUEST_COOLDOWN_MS * 2) lastRequests.delete(key);
    }
  }

  await sock.sendMessage(remoteJid, {
    text: image ? '🎨 Editing your photo…' : '🎨 Generating your image…'
  });

  try {
    const bytes = await requestCloudflareImage({ prompt, image });
    await sock.sendMessage(remoteJid, {
      image: bytes,
      mimetype: 'image/png',
      caption: image ? 'Here’s your edited image.' : 'Here’s your generated image.'
    });
    return true;
  } catch (error) {
    console.error('Spi_tech image generation failed:', error.message);
    const message = [402, 403, 429].includes(error.status)
      ? 'The image service is unavailable or its free daily allowance has been reached. Please try again after it resets.'
      : 'I could not create that image just now. Please try a simpler prompt in a little while.';
    await sock.sendMessage(remoteJid, { text: message });
    return false;
  }
}
