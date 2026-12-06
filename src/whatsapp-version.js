/**
 * Resolve a current WhatsApp Web protocol version without ever accepting
 * Baileys' bundled fallback when a live lookup fails.
 *
 * Primary: Baileys' parser for WhatsApp's sw.js client_revision.
 * Secondary: WPPConnect's independently maintained parser for WhatsApp's
 * serviceworker.js assets-manifest version.
 */
function validateVersion(version, source) {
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

function parseServiceWorkerVersion(body) {
  // WPPConnect's maintained fetchCurrentVersion implementation extracts
  // the normal (non-canary) version from assets-manifest-<version>.json.
  const canary = body.match(/wa([\d.]+)\.canary/)?.[1] || null;
  const expression = /assets-manifest-([\d.]+)\.json/g;
  let match;
  while ((match = expression.exec(body)) !== null) {
    if (match[1] && match[1] !== canary) {
      const parts = match[1].split('.').map(Number);
      return validateVersion(parts, 'WhatsApp serviceworker.js');
    }
  }
  throw new Error('WhatsApp serviceworker.js did not contain a normal assets-manifest version.');
}

export async function resolveWhatsAppWebVersion(fetchLatestWaWebVersion, {
  timeoutMs = 15000,
  fetchImpl = globalThis.fetch
} = {}) {
  if (typeof fetchLatestWaWebVersion !== 'function') {
    throw new TypeError('Baileys live WhatsApp Web version resolver is unavailable.');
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
      return {
        version: validateVersion(result.version, 'WhatsApp sw.js'),
        source: 'WhatsApp sw.js'
      };
    }

    primaryFailure = result?.error?.message || 'Baileys did not confirm a live version';
  } catch (error) {
    primaryFailure = error?.message || String(error);
  }

  // Baileys 6.7.23's own repository-version fallback points to a file that
  // no longer exists on the current upstream branch and otherwise returns
  // its stale bundled version. Do not use that fallback. WPPConnect's
  // maintained implementation uses this separate live endpoint instead.
  if (typeof fetchImpl !== 'function') {
    throw new Error(
      'Could not verify a live WhatsApp Web protocol version. sw.js: ' +
      String(primaryFailure).slice(0, 160) +
      '; serviceworker.js: fetch is unavailable.'
    );
  }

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

    if (!response?.ok) {
      throw new Error('HTTP ' + (response?.status || 'unknown'));
    }

    const body = await response.text();
    return {
      version: parseServiceWorkerVersion(body),
      source: 'WhatsApp serviceworker.js'
    };
  } catch (error) {
    const secondaryFailure = error?.message || String(error);
    throw new Error(
      'Could not verify a live WhatsApp Web protocol version. ' +
      'sw.js: ' + String(primaryFailure).slice(0, 120) + '; ' +
      'serviceworker.js: ' + String(secondaryFailure).slice(0, 120)
    );
  }
}
