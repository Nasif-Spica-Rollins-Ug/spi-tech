/**
 * Resolve a WhatsApp Web protocol version without ever silently using the
 * obsolete version bundled in Baileys 6.7.23.
 *
 * Source order:
 * 1. Baileys' live WhatsApp sw.js resolver.
 * 2. WhatsApp's serviceworker.js asset manifest.
 * 3. WPPConnect's maintained public version registry (GitHub raw JSON).
 * 4. An explicit operator override, only when all live sources are unavailable.
 */
const DEFAULT_TIMEOUT_MS = 5000;
const CACHE_TTL_MS = 60 * 60 * 1000;
const REGISTRY_URL = 'https://raw.githubusercontent.com/wppconnect-team/wa-version/main/versions.json';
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

function parseRegistryVersion(registry, timestamp) {
  if (!registry || typeof registry !== 'object' || !Array.isArray(registry.versions)) {
    throw new Error('WPPConnect version registry has an invalid structure.');
  }

  const candidates = [...new Set([registry.currentAlpha, registry.currentVersion].filter(Boolean))];
  for (const candidate of candidates) {
    const match = String(candidate).match(/^(2\\.3000\\.\\d+)(?:-alpha)?$/);
    if (!match) continue;
    const entry = registry.versions.find((item) => item?.version === candidate);
    if (!entry || !Number.isFinite(Date.parse(entry.expire)) || Date.parse(entry.expire) <= timestamp) {
      continue;
    }
    const version = validateVersion(match[1].split('.').map(Number), 'WPPConnect version registry');
    return version;
  }
  throw new Error('WPPConnect registry has no current, unexpired WhatsApp Web version.');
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

    let registryFailure = 'registry fetch was not attempted';
    try {
      const response = await fetchImpl(REGISTRY_URL, {
        method: 'GET',
        signal: AbortSignal.timeout(timeoutMs),
        headers: {
          'accept': 'application/json',
          'user-agent': 'Spi_tech WhatsApp version resolver'
        }
      });
      if (!response?.ok) throw new Error('HTTP ' + (response?.status || 'unknown'));
      const registry = typeof response.json === 'function'
        ? await response.json()
        : JSON.parse(await response.text());
      const version = parseRegistryVersion(registry, timestamp);
      lastKnownGood = { version, savedAt: timestamp };
      return { version: [...version], source: 'WPPConnect live version registry' };
    } catch (error) {
      registryFailure = error?.message || String(error);
    }

    if (lastKnownGood && timestamp - lastKnownGood.savedAt < cacheTtlMs) {
      return { version: [...lastKnownGood.version], source: 'in-memory last-known-good cache' };
    }

    const configured = parseConfiguredVersion(configuredVersion);
    if (configured) {
      return { version: configured, source: 'WHATSAPP_WEB_VERSION configuration' };
    }

    throw new Error(
      'No current WhatsApp Web version could be verified; refusing Baileys bundled default. ' +
      'sw.js: ' + String(primaryFailure).slice(0, 100) +
      '; serviceworker.js: ' + String(secondaryFailure).slice(0, 100) +
      '; registry: ' + String(registryFailure).slice(0, 100)
    );
  }

  const configured = parseConfiguredVersion(configuredVersion);
  if (configured) return { version: configured, source: 'WHATSAPP_WEB_VERSION configuration' };
  throw new Error('No current WhatsApp Web version source is available and no explicit fallback is configured.');
}
