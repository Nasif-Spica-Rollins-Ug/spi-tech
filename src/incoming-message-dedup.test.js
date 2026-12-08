import test from 'node:test';
import assert from 'node:assert/strict';
import { createIncomingMessageDeduplicator } from './incoming-message-dedup.js';

test('duplicate inbound message IDs are processed only once per chat', () => {
  const dedup = createIncomingMessageDeduplicator();
  const message = { key: { remoteJid: 'group@g.us', id: 'ABC', fromMe: false } };
  assert.equal(dedup.isDuplicate(message), false);
  assert.equal(dedup.isDuplicate(message), true);
  assert.equal(dedup.isDuplicate({ key: { remoteJid: 'other@g.us', id: 'ABC', fromMe: false } }), false);
});

test('deduplication expires and ignores outbound or unidentified messages', () => {
  let now = 10;
  const dedup = createIncomingMessageDeduplicator({ ttlMs: 50, now: () => now });
  const message = { key: { remoteJid: 'chat@s.whatsapp.net', id: '1', fromMe: false } };
  assert.equal(dedup.isDuplicate(message), false);
  now = 61;
  assert.equal(dedup.isDuplicate(message), false);
  assert.equal(dedup.isDuplicate({ key: { remoteJid: 'chat@s.whatsapp.net', id: '2', fromMe: true } }), false);
  assert.equal(dedup.isDuplicate({ key: { remoteJid: 'chat@s.whatsapp.net' } }), false);
});
