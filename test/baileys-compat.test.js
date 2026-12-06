import test from 'node:test';
import assert from 'node:assert/strict';
import * as baileys from '@whiskeysockets/baileys';

test('Baileys exposes the APIs required by Spi-tech', () => {
  const makeWASocket =
    typeof baileys.default === 'function'
      ? baileys.default
      : typeof baileys.default?.default === 'function'
        ? baileys.default.default
        : baileys.makeWASocket;

  assert.equal(typeof makeWASocket, 'function', 'makeWASocket must be available');
  assert.ok(baileys.DisconnectReason, 'DisconnectReason must be available');
  assert.equal(typeof baileys.fetchLatestBaileysVersion, 'function');
  assert.equal(typeof baileys.fetchLatestWaWebVersion, 'function');
  assert.equal(typeof baileys.makeCacheableSignalKeyStore, 'function');
  assert.equal(typeof baileys.useMultiFileAuthState, 'function');
});
