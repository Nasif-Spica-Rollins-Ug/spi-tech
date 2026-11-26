import test from 'node:test';
import assert from 'node:assert/strict';
import { isIdleConversationEligible } from '../src/idle-policy.js';

test('idle conversation becomes eligible after five quiet minutes', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: 1000, now: 301000 }), true);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 1000, now: 300999 }), false);
});

test('a human reply resets the idle window', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: 100000, now: 200000 }), false);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 100000, now: 400000 }), true);
});

test('the one-hour proactive cooldown is enforced', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: 0, lastProactiveAt: 1000, now: 3600999 }), false);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 0, lastProactiveAt: 1000, now: 3601000 }), true);
});

test('invalid timestamps never trigger proactive messages', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: NaN, now: 999999 }), false);
});
