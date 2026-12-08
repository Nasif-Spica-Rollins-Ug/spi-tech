import test from 'node:test';
import assert from 'node:assert/strict';
import { createMemoryResetConfirmations } from './memory-reset.js';

test('reset requires a second confirmation from the same private sender', () => {
  let now = 1000;
  const flow = createMemoryResetConfirmations({ ttlMs: 120000, now: () => now });
  assert.equal(flow.request('123@s.whatsapp.net', '123@s.whatsapp.net'), true);
  assert.equal(flow.hasPending('123@s.whatsapp.net', '123@s.whatsapp.net'), true);
  assert.equal(flow.confirm('456@s.whatsapp.net', '456@s.whatsapp.net'), false);
  assert.equal(flow.confirm('123@s.whatsapp.net', '123@s.whatsapp.net'), true);
  assert.equal(flow.hasPending('123@s.whatsapp.net', '123@s.whatsapp.net'), false);
});

test('reset confirmation expires and cannot be reused', () => {
  let now = 1000;
  const flow = createMemoryResetConfirmations({ ttlMs: 100, now: () => now });
  flow.request('chat', 'sender');
  now = 1101;
  assert.equal(flow.confirm('chat', 'sender'), false);
  assert.equal(flow.confirm('chat', 'sender'), false);
});

test('a reset can be cancelled without clearing anything', () => {
  const flow = createMemoryResetConfirmations();
  flow.request('chat', 'sender');
  assert.equal(flow.cancel('chat', 'sender'), true);
  assert.equal(flow.confirm('chat', 'sender'), false);
});
