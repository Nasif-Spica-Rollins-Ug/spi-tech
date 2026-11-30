import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_IDLE_CONVERSATION_MS,
  DEFAULT_IDLE_COOLDOWN_MS,
  isIdleConversationEligible,
  shouldProcessGroupMessage
} from '../src/idle-policy.js';

test('the default proactive threshold is exactly two quiet minutes', () => {
  assert.equal(DEFAULT_IDLE_CONVERSATION_MS, 2 * 60 * 1000);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 1000, now: 121000 }), true);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 1000, now: 120999 }), false);
});

test('a new human message resets the idle window', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: 100000, now: 200000 }), false);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 100000, now: 220000 }), true);
});

test('the default one-hour proactive cooldown is enforced', () => {
  assert.equal(DEFAULT_IDLE_COOLDOWN_MS, 60 * 60 * 1000);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 0, lastProactiveAt: 1000, now: 3600999 }), false);
  assert.equal(isIdleConversationEligible({ lastActivityAt: 0, lastProactiveAt: 1000, now: 3601000 }), true);
});

test('invalid timestamps never trigger proactive messages', () => {
  assert.equal(isIdleConversationEligible({ lastActivityAt: NaN, now: 999999 }), false);
});

test('ordinary statements stay context-only without an active conversation', () => {
  assert.equal(shouldProcessGroupMessage(), false);
  assert.equal(shouldProcessGroupMessage({ questionDetected: true }), true);
});

test('questions, bot replies, mentions, and active direct threads are processed', () => {
  for (const input of [
    { explicitlyAddressed: true },
    { isReplyToBot: true },
    { inDirectConversation: true },
    { questionDetected: true },
    { voiceRequested: true },
    { isCommand: true }
  ]) assert.equal(shouldProcessGroupMessage(input), true);
});
