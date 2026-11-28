import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { validateDevicePublicKey } from './device-gateway.js';

test('accepts an Android-compatible P-256 public key', () => {
  const { publicKey } = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const encoded = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
  const validated = validateDevicePublicKey(encoded);
  assert.match(validated, /BEGIN PUBLIC KEY/);
});

test('rejects RSA keys because the device protocol requires P-256', () => {
  const { publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const encoded = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
  assert.equal(validateDevicePublicKey(encoded), null);
});

test('rejects malformed, oversized and non-base64 public keys', () => {
  assert.equal(validateDevicePublicKey('not-a-key'), null);
  assert.equal(validateDevicePublicKey('A'.repeat(3000)), null);
  assert.equal(validateDevicePublicKey('!'.repeat(128)), null);
});
