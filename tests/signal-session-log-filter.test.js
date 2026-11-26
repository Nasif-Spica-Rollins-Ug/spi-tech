import test from 'node:test';
import assert from 'node:assert/strict';
import { createSignalSessionLogFilter } from '../src/signal-session-log-filter.js';

test('keeps ordinary application logs', () => {
  const filter = createSignalSessionLogFilter();
  assert.equal(filter('Spi_tech WhatsApp connection: OPEN'), false);
  assert.equal(filter('Message handling failed: timeout'), false);
});

test('suppresses a multi-chunk Signal session dump until its braces close', () => {
  const filter = createSignalSessionLogFilter();
  assert.equal(filter('Closing session: SessionEntry {'), true);
  assert.equal(filter('  currentRatchet: {'), true);
  assert.equal(filter('    ephemeralKeyPair: {'), true);
  assert.equal(filter('      privKey: <Buffer 01 02 03>'), true);
  assert.equal(filter('    }'), true);
  assert.equal(filter('  }'), true);
  assert.equal(filter('}'), true);
  assert.equal(filter('Spi_tech WhatsApp connection: OPEN'), false);
});

test('suppresses closed-session removal dumps too', () => {
  const filter = createSignalSessionLogFilter();
  assert.equal(filter('Removing old closed session: SessionEntry { _chains: {} }'), true);
  assert.equal(filter('Normal log after dump'), false);
});
