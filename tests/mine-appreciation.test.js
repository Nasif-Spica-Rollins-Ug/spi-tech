import test from 'node:test';
import assert from 'node:assert/strict';
import {
  normalizeAppreciationMessage,
  appreciationFingerprint,
  isAppreciationTooSimilar,
  createAppreciationCandidate,
  sendMineAppreciationOnce
} from '../src/mine-appreciation.js';

test('appreciation normalization ignores emoji and punctuation changes', () => {
  assert.equal(
    normalizeAppreciationMessage('You matter to me 🥰❤️!'),
    normalizeAppreciationMessage('YOU matter to me.')
  );
  assert.equal(
    appreciationFingerprint('You matter to me 🥰❤️!'),
    appreciationFingerprint('YOU matter to me.')
  );
});

test('a previously used message and a trivial rewrite are rejected', () => {
  const sent = 'I wanted to pause for a moment and appreciate you 🥰. Your presence can bring warmth to an ordinary day. I hope today gives some of that goodness back to you.';
  assert.equal(isAppreciationTooSimilar(sent, [{ text: sent }]), true);
  assert.equal(isAppreciationTooSimilar(sent.replace('🥰', '❤️'), [{ text: sent }]), true);
});

test('the code-based generator selects a fresh authored composition', () => {
  let cursor = 0;
  const generated = createAppreciationCandidate([], {
    random: (limit) => {
      const value = cursor % limit;
      cursor += 1;
      return value;
    }
  });
  assert.equal(typeof generated, 'string');
  assert.ok(generated.length > 40);
  assert.equal(isAppreciationTooSimilar(generated, []), false);
});

test('the generator stops rather than reusing a message when its candidate space is exhausted', () => {
  const sent = 'I wanted to pause for a moment and appreciate you. Your presence can bring warmth to an ordinary day. I hope today gives some of that goodness back to you.';
  const generated = createAppreciationCandidate([{ text: sent }], {
    maxAttempts: 128,
    random: () => 0
  });
  assert.equal(generated, null);
});

test('delivery claims before sending and marks a successful send once', async () => {
  const calls = [];
  const result = await sendMineAppreciationOnce(
    { sendMessage: async (jid, payload) => calls.push({ jid, payload }) },
    'recipient@s.whatsapp.net',
    {
      getHistory: async () => [],
      claim: async (text) => ({ claimed: true, entry: { id: 'claim-1', text } }),
      markDelivered: async (id) => calls.push({ delivered: id }),
      recordEvent: async () => {}
    }
  );
  assert.equal(result.sent, true);
  assert.equal(calls[0].jid, 'recipient@s.whatsapp.net');
  assert.equal(typeof calls[0].payload.text, 'string');
  assert.deepEqual(calls[1], { delivered: 'claim-1' });
});

test('an uncertain WhatsApp send is not retried by the delivery helper', async () => {
  let claimed = false;
  let sends = 0;
  const dependencies = {
    getHistory: async () => claimed ? [{ text: 'I wanted to pause for a moment and appreciate you. Your presence can bring warmth to an ordinary day. I hope today gives some of that goodness back to you.' }] : [],
    claim: async (text) => {
      if (claimed) return { claimed: false, reason: 'duplicate_or_similar' };
      claimed = true;
      return { claimed: true, entry: { id: 'claim-2', text } };
    },
    markDelivered: async () => true,
    recordEvent: async () => {}
  };
  const sock = { sendMessage: async () => { sends += 1; throw new Error('connection lost'); } };
  const first = await sendMineAppreciationOnce(sock, 'recipient@s.whatsapp.net', dependencies);
  const second = await sendMineAppreciationOnce(sock, 'recipient@s.whatsapp.net', dependencies);
  assert.equal(first.reason, 'delivery_uncertain');
  assert.equal(second.sent, false);
  assert.equal(sends, 1);
});
