/**
 * Resolve the live WhatsApp Web protocol version.
 *
 * Do not use fetchLatestBaileysVersion here: Baileys 6.7.23 reads a
 * version JSON path that no longer exists upstream and silently returns
 * its bundled (potentially stale) fallback.
 */
export async function resolveWhatsAppWebVersion(fetchLatestWaWebVersion, {
  timeoutMs = 15000
} = {}) {
  if (typeof fetchLatestWaWebVersion !== 'function') {
    throw new TypeError('Baileys live WhatsApp Web version resolver is unavailable.');
  }

  // Baileys 6.7.23 does not add these headers itself. Newer Baileys
  // implementations use them specifically to avoid WhatsApp's anti-bot
  // filtering on the sw.js version endpoint.
  const result = await fetchLatestWaWebVersion({
    timeout: timeoutMs,
    headers: {
      'sec-fetch-site': 'none',
      'user-agent': 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'
    }
  });
  const version = result?.version;

  if (result?.isLatest !== true) {
    const reason = result?.error?.message;
    throw new Error(
      'Could not verify the live WhatsApp Web protocol version.' +
      (reason ? ` Resolver detail: ${String(reason).slice(0, 180)}` : '')
    );
  }

  if (!Array.isArray(version) ||
      version.length !== 3 ||
      !version.every((part) => Number.isSafeInteger(part) && part >= 0) ||
      version[0] !== 2 ||
      version[1] !== 3000 ||
      version[2] < 1) {
    throw new Error('Baileys returned an invalid live WhatsApp Web protocol version.');
  }

  return [...version];
}
