import test from 'node:test';
import assert from 'node:assert/strict';
import { isLikelyEnglish } from '../src/local-engine.js';

test('accepts ordinary English messages', () => {
  assert.equal(isLikelyEnglish('I am doing fine, how are you?'), true);
});

test('accepts short common English greetings', () => {
  assert.equal(isLikelyEnglish('Good morning'), true);
  assert.equal(isLikelyEnglish('Hey bro'), true);
});

test('rejects common Luganda phrases', () => {
  assert.equal(isLikelyEnglish('Oli otya munange'), false);
  assert.equal(isLikelyEnglish('Kale, tugende'), false);
});

test('rejects mixed English and Luganda messages', () => {
  assert.equal(isLikelyEnglish('Hey bro, oli otya?'), false);
});

test('rejects messages with no reliable English signal', () => {
  assert.equal(isLikelyEnglish('xyz qwerty blabla'), false);
  assert.equal(isLikelyEnglish(''), false);
});
