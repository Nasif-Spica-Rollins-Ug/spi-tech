import test from 'node:test';
import assert from 'node:assert/strict';
import {
  extractPersonalStyleSignals,
  isPersonalLearningOwnerMessage,
  mergePersonalStyleSignals,
  normalizeLearningNumber,
  summarizePersonalLearning
} from '../src/personal-learning.js';

test('only the explicitly configured Creator number is a personal-learning source', () => {
  const owner = '256703294413';
  assert.equal(isPersonalLearningOwnerMessage({ key: { participant: '2560703294413@s.whatsapp.net' } }, owner), true);
  assert.equal(isPersonalLearningOwnerMessage({ key: { senderPn: owner } }, owner), true);
  assert.equal(isPersonalLearningOwnerMessage({ key: { participant: '256700000000@s.whatsapp.net' } }, owner), false);
  assert.equal(isPersonalLearningOwnerMessage({ key: { participant: '256703294413@g.us' } }, owner), true);
  assert.equal(isPersonalLearningOwnerMessage({ key: { participant: owner } }), false);
  assert.equal(normalizeLearningNumber('256703294413:12@s.whatsapp.net'), owner);
});
test('style extraction stores aggregate signals, not the original message', () => {
  const signals = extractPersonalStyleSignals('Hahaha 🤣 jst missed you dia, u shud mov at ur own pace!');
  assert.equal(signals.wordCount, 12);
  assert.equal(signals.hasEmoji, true);
  assert.equal(signals.hasExclamation, true);
  assert.ok(signals.categories.playful);
  assert.ok(signals.categories.affectionate);
  assert.ok(signals.categories.supportive);
  assert.ok(signals.shorthand.jst);
  assert.equal(Object.hasOwn(signals, 'text'), false);
});

test('learning accumulates durable behaviour statistics and creates a usable summary', () => {
  const first = mergePersonalStyleSignals({}, {
    wordCount: 8, hasEmoji: true, hasQuestion: false, hasExclamation: true,
    categories: { playful: 1 }, shorthand: { jst: 1 }
  }, '2026-11-19T00:00:00.000Z');
  const second = mergePersonalStyleSignals(first, {
    wordCount: 4, hasEmoji: false, hasQuestion: true, hasExclamation: false,
    categories: { supportive: 1 }, shorthand: { u: 2 }
  }, '2026-11-20T00:00:00.000Z');
  assert.equal(second.messageCount, 2);
  assert.equal(second.avgWords, 6);
  assert.equal(second.emojiMessages, 1);
  const summary = summarizePersonalLearning(second);
  assert.match(summary, /Observed 2 messages/);
  assert.match(summary, /jst/);
  assert.doesNotMatch(summary, /missed you/);
});

test('normalizes local Ugandan owner numbers to international format', () => {
  assert.equal(normalizeLearningNumber('0703294413'), '256703294413');
  assert.equal(normalizeLearningNumber('256703294413'), '256703294413');
});
