import test from 'node:test';
import assert from 'node:assert/strict';
import { createOutgoingMessageCache } from '../src/outgoing-message-cache.js';

test('remembers and retrieves an outgoing message by message key', () => {
  const cache = createOutgoingMessageCache({ now: () => 1000 });
  const message = { key: { id: 'msg-1', fromMe: true }, message: { conversation: 'hello' } };

  assert.equal(cache.remember(message), true);
  assert.deepEqual(cache.get({ id: 'msg-1' }), message.message);
  assert.equal(cache.size, 1);
});

test('does not cache incoming or empty messages', () => {
  const cache = createOutgoingMessageCache();
  assert.equal(cache.remember({ key: { id: 'incoming', fromMe: false }, message: { conversation: 'hi' } }), false);
  assert.equal(cache.remember({ key: { id: 'empty', fromMe: true }, message: null }), false);
  assert.equal(cache.size, 0);
});

test('expires messages after the configured retry window', () => {
  let now = 1000;
  const cache = createOutgoingMessageCache({ ttlMs: 500, now: () => now });
  cache.remember({ key: { id: 'msg-1', fromMe: true }, message: { conversation: 'hello' } });

  now = 1499;
  assert.deepEqual(cache.get({ id: 'msg-1' }), { conversation: 'hello' });
  now = 1500;
  assert.equal(cache.get({ id: 'msg-1' }), undefined);
  assert.equal(cache.size, 0);
});

test('evicts the least recently used message when the size cap is reached', () => {
  const cache = createOutgoingMessageCache({ maxEntries: 2 });
  const save = (id) => cache.remember({
    key: { id, fromMe: true },
    message: { conversation: id }
  });

  save('one');
  save('two');
  assert.deepEqual(cache.get({ id: 'one' }), { conversation: 'one' });
  save('three');

  assert.equal(cache.get({ id: 'two' }), undefined);
  assert.deepEqual(cache.get({ id: 'one' }), { conversation: 'one' });
  assert.deepEqual(cache.get({ id: 'three' }), { conversation: 'three' });
  assert.equal(cache.size, 2);
});
