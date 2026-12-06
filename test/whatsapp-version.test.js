import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveWhatsAppWebVersion } from '../src/whatsapp-version.js';

test('uses a verified live WhatsApp Web version with anti-bot headers', async () => {
  const expected = [2, 3000, 1056491763];
  let options;
  const version = await resolveWhatsAppWebVersion(async (value) => {
    options = value;
    return { version: expected, isLatest: true };
  });

  assert.deepEqual(version, expected);
  assert.equal(options.timeout, 15000);
  assert.equal(options.headers['sec-fetch-site'], 'none');
  assert.match(options.headers['user-agent'], /Mozilla\/5\.0.*Chrome/);
});

test('rejects the stale bundled fallback when live lookup fails', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({
      version: [2, 3000, 1023223821],
      isLatest: false,
      error: { message: 'HTTP 404' }
    })),
    /Could not verify the live WhatsApp Web protocol version.*HTTP 404/
  );
});

test('rejects malformed or unexpected protocol versions', async () => {
  for (const version of [
    null,
    [2, 3000],
    [2, 3000, -1],
    [2, 3000, 1.5],
    [1, 3000, 123]
  ]) {
    await assert.rejects(
      resolveWhatsAppWebVersion(async () => ({ version, isLatest: true })),
      /invalid live WhatsApp Web protocol version/
    );
  }
});

test('rejects resolver results that do not explicitly confirm freshness', async () => {
  await assert.rejects(
    resolveWhatsAppWebVersion(async () => ({ version: [2, 3000, 1056491763] })),
    /Could not verify the live WhatsApp Web protocol version/
  );
});
