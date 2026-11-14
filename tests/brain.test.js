import test from 'node:test';
import assert from 'node:assert/strict';
import {
  rememberBotReply,
  rememberGroupMessage,
  isAwaitingGroupReply,
  clearVolatileContext
} from '../src/brain.js';

test('a bot question opens a short-lived reply window', () => {
  const group = 'test-question-window@g.us';
  clearVolatileContext(group);
  rememberBotReply(group, 'How was your day?');
  assert.equal(isAwaitingGroupReply(group), true);
  clearVolatileContext(group);
  assert.equal(isAwaitingGroupReply(group), false);
});

test('a bot statement without a question closes the reply window', () => {
  const group = 'test-statement-window@g.us';
  clearVolatileContext(group);
  rememberBotReply(group, 'That sounds great.');
  assert.equal(isAwaitingGroupReply(group), false);
  clearVolatileContext(group);
});

test('human messages can be added while a reply window remains open', () => {
  const group = 'test-intervening-message@g.us';
  clearVolatileContext(group);
  rememberBotReply(group, 'What do you think?');
  rememberGroupMessage(group, 'The match starts at 8', 'Alex');
  assert.equal(isAwaitingGroupReply(group), true);
  clearVolatileContext(group);
});
