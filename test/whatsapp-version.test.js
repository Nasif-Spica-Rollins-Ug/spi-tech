import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveWhatsAppWebVersion } from '../src/whatsapp-version.js';

test('prefers a verified live WhatsApp sw.js version', async () => {
  const expected = [2, 3000, 1057574009];
  let options;
  const result = await resolveWhatsAppWebVersion(async (value) => {
    options = value;
    return { version: expected, isLatest: true };
  }, {
    fetchImpl: async () => {
      throw new Error('secondary source should not be called');
    }
  });

  assert.deepEqual(result, { version: expected, source: 'WhatsApp sw.js' });
  assert.equal(options.timeout, 15000);
  assert.equal(options.headers['sec-fetch-site'], 'none');
  assert.ok(options.headers['user-agent'].includes('Mozilla/5.0') && options.headers['user-agent'].includes('Chrome'));
});

test('uses the independent serviceworker.js live source when sw.js is rate limited', async () => {
  const expected = [2, 3000, 1057597896];
  let request;
  const result = await resolveWhatsAppWebVersion(async () => ({
    version: [2, 3000, 1023223821],
    isLatest: false,
    error: { message: 'Request failed with status code 429' }
  }), {
    fetchImpl: async (url, options) => {
      request = { url, options };
      return {
        ok: true,
        status: 200,
        text: async () => `const manifest = "assets-manifest-${expected.join('.')}.json";`
      };
    }
  });

  assert.deepEqual(result, { version: expected, source: 'WhatsApp serviceworker.js' });
  assert.equal(request.url, 'https://web.whatsapp.com/serviceworker.js');
  assert.equal(request.options.method, 'GET');
  assert.equal(request.options.headers['sec-fetch-mode'], 'navigate');
  assert.equal(request.options.headers['accept-language'], 'en-US,en;q=1');
  assert.equal(request.options.headers.cookie, 'wa_lang_pref=en');
});

test('rejects a canary-only manifest when no normal version is present', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      isLatest: false,
      error: { message: 'HTTP 429' }
    }), {
      fetchImpl: async () => ({
        ok: true,
        status: 200,
        text: async () => [
          'wa2.3000.1057600000.canary',
          'assets-manifest-2.3000.1057600000.json'
        ].join(' ')
      })
    }),
    /did not contain a normal assets-manifest version/
  );
});

test('rejects when both live WhatsApp version sources fail', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      version: [2, 3000, 1023223821],
      isLatest: false,
      error: { message: 'Request failed with status code 429' }
    }), {
      fetchImpl: async () => ({
        ok: false,
        status: 429,
        text: async () => ''
      })
    }),
    /sw.js: Request failed with status code 429; serviceworker.js: HTTP 429/
  );
});

test('rejects malformed serviceworker.js manifest versions', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      isLatest: false,
      error: { message: 'HTTP 429' }
    }), {
      fetchImpl: async () => ({
        ok: true,
        status: 200,
        text: async () => 'assets-manifest-1.2.3.4.json'
      })
    }),
    /invalid WhatsApp Web protocol version/
  );
});

test('rejects a live resolver result that does not explicitly confirm freshness', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      version: [2, 3000, 1056491763]
    }), {
      fetchImpl: async () => ({
        ok: false,
        status: 503,
        text: async () => ''
      })
    }),
    /Could not verify a live WhatsApp Web protocol version/
  );
});
