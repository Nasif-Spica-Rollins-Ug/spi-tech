/**
 * Resolve a WhatsApp Web protocol version without making live scraping a
 * hard dependency for starting the Baileys socket.
 *
 * Fresh live versions are preferred. A validated in-process last-known-good
 * value or an explicitly configured version is used when both public sources
 * are unavailable. If neither exists, omit the version option and let the
 * installed Baileys release use its own bundled default.
 */
const DEFAULT_TIMEOUT_MS = 5000;
const CACHE_TTL_MS = 12 * 60 * 60 * 1000;
let lastKnownGood = null;

export function validateVersion(version, source = 'WhatsApp version') {
  if (!Array.isArray(version) ||
      version.length !== 3 ||
      !version.every((part) => Number.isSafeInteger(part) && part >= 0) ||
      version[0] !== 2 ||
      version[1] !== 3000 ||
      version[2] < 1) {
    throw new Error(source + ' returned an invalid WhatsApp Web protocol version.');
  }
  return [...version];
}

function parseConfiguredVersion(value) {
  if (!value) return null;
  const parts = String(value).trim().split('.').map((part) => /^\\d+$/.test(part) ? Number(part) : NaN);
  return validateVersion(parts, 'WHATSAPP_WEB_VERSION');
}

function parseServiceWorkerVersion(body) {
  const canary = body.match(/wa([\\d.]+)\\.canary/)?.[1] || null;
  const expression = /assets-manifest-([\\d.]+)\\.json/g;
  let match;
  while ((match = expression.exec(body)) !== null) {
    if (match[1] && match[1] !== canary) {
      const parts = match[1].split('.').map(Number);
      return validateVersion(parts, 'WhatsApp serviceworker.js');
    }
  }
  throw new Error('WhatsApp serviceworker.js did not contain a normal assets-manifest version.');
}

export function resetWhatsAppWebVersionCache() {
  lastKnownGood = null;
}

export async function resolveWhatsAppWebVersion(fetchLatestWaWebVersion, {
  timeoutMs = DEFAULT_TIMEOUT_MS,
  fetchImpl = globalThis.fetch,
  now = Date.now,
  cacheTtlMs = CACHE_TTL_MS,
  configuredVersion = process.env.WHATSAPP_WEB_VERSION
} = {}) {
  if (typeof fetchLatestWaWebVersion !== 'function') {
    throw new TypeError('Baileys live WhatsApp Web version resolver is unavailable.');
  }

  const timestamp = now();
  if (lastKnownGood && timestamp - lastKnownGood.savedAt < cacheTtlMs) {
    return { version: [...lastKnownGood.version], source: 'in-memory last-known-good cache' };
  }

  let primaryFailure = 'no verified version returned';
  try {
    const result = await fetchLatestWaWebVersion({
      timeout: timeoutMs,
      headers: {
        'sec-fetch-site': 'none',
        'user-agent': 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
      }
    });

    if (result?.isLatest === true) {
      const version = validateVersion(result.version, 'WhatsApp sw.js');
      lastKnownGood = { version, savedAt: timestamp };
      return { version: [...version], source: 'WhatsApp sw.js' };
    }
    primaryFailure = result?.error?.message || 'Baileys did not confirm a live version';
  } catch (error) {
    primaryFailure = error?.message || String(error);
  }

  let secondaryFailure = 'fetch is unavailable';
  if (typeof fetchImpl === 'function') {
    try {
      const response = await fetchImpl('https://web.whatsapp.com/serviceworker.js', {
        method: 'GET',
        signal: AbortSignal.timeout(timeoutMs),
        headers: {
          'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
          'accept-language': 'en-US,en;q=1',
          'sec-fetch-mode': 'navigate',
          'sec-fetch-site': 'none',
          'cookie': 'wa_lang_pref=en',
          'pragma': 'no-cache',
          'cache-control': 'no-cache'
        }
      });
      if (!response?.ok) throw new Error('HTTP ' + (response?.status || 'unknown'));
      const version = parseServiceWorkerVersion(await response.text());
      lastKnownGood = { version, savedAt: timestamp };
      return { version: [...version], source: 'WhatsApp serviceworker.js' };
    } catch (error) {
      secondaryFailure = error?.message || String(error);
    }
  }

  if (lastKnownGood && timestamp - lastKnownGood.savedAt < cacheTtlMs) {
    return { version: [...lastKnownGood.version], source: 'in-memory last-known-good cache' };
  }

  const configured = parseConfiguredVersion(configuredVersion);
  if (configured) {
    return { version: configured, source: 'WHATSAPP_WEB_VERSION configuration' };
  }

  // A null version is intentional: makeWASocket then uses Baileys 6.7.23's
  // bundled DEFAULT_CONNECTION_CONFIG.version rather than blocking startup.
  console.warn(
    'Live WhatsApp Web version lookup unavailable; using the installed Baileys bundled default. ' +
    'sw.js: ' + String(primaryFailure).slice(0, 120) + '; ' +
    'serviceworker.js: ' + String(secondaryFailure).slice(0, 120)
  );
  return {
    version: null,
    source: 'Baileys bundled default',
    warning: {
      primary: String(primaryFailure).slice(0, 160),
      secondary: String(secondaryFailure).slice(0, 160)
    }
  };
}
