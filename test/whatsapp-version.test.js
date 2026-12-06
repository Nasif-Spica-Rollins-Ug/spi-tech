import test from 'node:test';
import assert from 'node:assert/strict';
import {
  resolveWhatsAppWebVersion,
  resetWhatsAppWebVersionCache
} from '../src/whatsapp-version.js';

test('prefers a verified live WhatsApp sw.js version', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057574009];
  let options;
  const result = await resolveWhatsAppWebVersion(async (value) => {
    options = value;
    return { version: expected, isLatest: true };
  }, { fetchImpl: async () => { throw new Error('secondary source should not be called'); } });
  assert.deepEqual(result, { version: expected, source: 'WhatsApp sw.js' });
  assert.equal(options.timeout, 5000);
});

test('uses serviceworker.js when the primary source is rate limited', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057597896];
  const result = await resolveWhatsAppWebVersion(async () => ({
    version: [2, 3000, 1023223821], isLatest: false, error: { message: 'HTTP 429' }
  }), {
    fetchImpl: async () => ({
      ok: true,
      text: async () => `const manifest = "assets-manifest-${expected.join('.')}.json";`
    })
  });
  assert.deepEqual(result, { version: expected, source: 'WhatsApp serviceworker.js' });
});

test('falls back to the bundled Baileys default when both sources are rate limited', async () => {
  resetWhatsAppWebVersionCache();
  const result = await resolveWhatsAppWebVersion(async () => ({
    isLatest: false, error: { message: 'HTTP 429' }
  }), { fetchImpl: async () => ({ ok: false, status: 429 }) });
  assert.equal(result.version, null);
  assert.equal(result.source, 'Baileys bundled default');
});

test('reuses a recently verified version when both live sources fail', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057574009];
  await resolveWhatsAppWebVersion(async () => ({ version: expected, isLatest: true }), {
    now: () => 1000
  });
  const result = await resolveWhatsAppWebVersion(async () => {
    throw new Error('HTTP 429');
  }, {
    now: () => 2000,
    fetchImpl: async () => ({ ok: false, status: 429 })
  });
  assert.deepEqual(result, { version: expected, source: 'in-memory last-known-good cache' });
});

test('uses a valid explicitly configured fallback', async () => {
  resetWhatsAppWebVersionCache();
  const result = await resolveWhatsAppWebVersion(async () => ({ isLatest: false }), {
    configuredVersion: '2.3000.1057574009',
    fetchImpl: async () => ({ ok: false, status: 503 })
  });
  assert.deepEqual(result, {
    version: [2, 3000, 1057574009],
    source: 'WHATSAPP_WEB_VERSION configuration'
  });
});

test('rejects malformed configured and live versions', async () => {
  resetWhatsAppWebVersionCache();
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({ isLatest: false }), {
      configuredVersion: '2.3000.invalid',
      fetchImpl: async () => ({ ok: false, status: 503 })
    }),
    /WHATSAPP_WEB_VERSION returned an invalid/
  );
  resetWhatsAppWebVersionCache();
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({ version: [2, 3000, 0], isLatest: true }), {
      fetchImpl: async () => ({ ok: false, status: 503 })
    }),
    /WhatsApp sw.js returned an invalid/
  );
});

test('rejects malformed serviceworker manifest versions before fallback', async () => {
  resetWhatsAppWebVersionCache();
  const result = await resolveWhatsAppWebVersion(async () => ({
    isLatest: false, error: { message: 'HTTP 429' }
  }), {
    fetchImpl: async () => ({
      ok: true, text: async () => 'assets-manifest-1.2.3.4.json'
    })
  });
  assert.equal(result.source, 'Baileys bundled default');
  assert.equal(result.version, null);
});
