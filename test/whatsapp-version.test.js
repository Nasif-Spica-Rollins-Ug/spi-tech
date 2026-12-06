import test from 'node:test';
import assert from 'node:assert/strict';
import {
  resolveWhatsAppWebVersion,
  resetWhatsAppWebVersionCache,
  validateVersion
} from '../src/whatsapp-version.js';

const registry = (version = '2.3000.1057597896-alpha', expire = '2027-02-06T07:15:09.515Z') => ({
  currentVersion: version,
  currentAlpha: version,
  versions: [{ version, beta: false, released: '2026-12-06T07:15:09.515Z', expire }]
});

test('prefers a verified live WhatsApp sw.js version', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057574009];
  let options;
  const result = await resolveWhatsAppWebVersion(async (value) => {
    options = value;
    return { version: expected, isLatest: true };
  }, { fetchImpl: async () => { throw new Error('fallback source should not be called'); } });
  assert.deepEqual(result, { version: expected, source: 'WhatsApp sw.js' });
  assert.equal(options.timeout, 5000);
});

test('uses serviceworker.js when the primary source is rate limited', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057597896];
  const result = await resolveWhatsAppWebVersion(async () => ({
    version: [2, 3000, 1023223821], isLatest: false, error: { message: 'HTTP 429' }
  }), {
    fetchImpl: async (url) => {
      assert.ok(String(url).includes('serviceworker.js'));
      return {
        ok: true,
        text: async () => `const manifest = "assets-manifest-${expected.join('.')}.json";`
      };
    }
  });
  assert.deepEqual(result, { version: expected, source: 'WhatsApp serviceworker.js' });
});

test('uses the maintained registry when both WhatsApp endpoints fail', async () => {
  resetWhatsAppWebVersionCache();
  const expected = [2, 3000, 1057597896];
  const urls = [];
  const result = await resolveWhatsAppWebVersion(async () => ({
    isLatest: false, error: { message: 'HTTP 429' }
  }), {
    now: () => Date.parse('2026-12-06T08:00:00Z'),
    fetchImpl: async (url) => {
      urls.push(url);
      if (String(url).includes('serviceworker.js')) return { ok: false, status: 429 };
      return { ok: true, json: async () => registry() };
    }
  });
  assert.deepEqual(result, { version: expected, source: 'WPPConnect live version registry' });
  assert.equal(urls.length, 2);
  assert.ok(String(urls[1]).includes('/wppconnect-team/wa-version/main/versions.json'));
});

test('rejects an expired or malformed registry version', async () => {
  resetWhatsAppWebVersionCache();
  const result = await resolveWhatsAppWebVersion(async () => ({
    isLatest: false, error: { message: 'HTTP 429' }
  }), {
    now: () => Date.parse('2026-12-06T08:00:00Z'),
    fetchImpl: async (url) => {
      if (String(url).includes('serviceworker.js')) return { ok: false, status: 429 };
      return { ok: true, json: async () => registry('2.3000.1057597896-alpha', '2026-12-06T07:00:00Z') };
    },
    configuredVersion: '2.3000.1057597896'
  });
  assert.deepEqual(result, {
    version: [2, 3000, 1057597896],
    source: 'WHATSAPP_WEB_VERSION configuration'
  });
});

test('reuses a recently verified version when live sources fail', async () => {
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

test('uses a valid explicitly configured fallback only after live sources fail', async () => {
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
  assert.throws(
    () => validateVersion([2, 3000, 0], 'WhatsApp sw.js'),
    /WhatsApp sw.js returned an invalid/
  );
});

test('rejects malformed serviceworker manifest versions and continues to registry', async () => {
  resetWhatsAppWebVersionCache();
  const result = await resolveWhatsAppWebVersion(async () => ({
    isLatest: false, error: { message: 'HTTP 429' }
  }), {
    fetchImpl: async (url) => String(url).includes('serviceworker.js')
      ? { ok: true, text: async () => 'assets-manifest-1.2.3.4.json' }
      : { ok: true, json: async () => registry() }
  });
  assert.equal(result.source, 'WPPConnect live version registry');
  assert.deepEqual(result.version, [2, 3000, 1057597896]);
});

test('fails closed rather than using the known-obsolete bundled Baileys version', async () => {
  resetWhatsAppWebVersionCache();
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      isLatest: false, error: { message: 'HTTP 429' }
    }), {
      fetchImpl: async () => ({ ok: false, status: 429 })
    }),
    /refusing Baileys bundled default/
  );
});
