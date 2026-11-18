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

test('accepts worldwide casual texting slang and abbreviations', () => {
  for (const message of [
    'lol', 'lmfao', 'imfao', 'rn', 'lyk', 'idk', 'ngl', 'bruh',
    'wyd', 'wya', 'hmu', 'fr', 'istg', '2moro', '4real',
    'bro wtf is happening rn', 'idk what u mean lol',
    'imfao thats crazy', 'gonna call u rn'
  ]) assert.equal(isLikelyEnglish(message), true, message);
});

test('allows ordinary English profanity', () => {
  assert.equal(isLikelyEnglish('what the fuck is going on'), true);
  assert.equal(isLikelyEnglish('this shit is crazy lol'), true);
  assert.equal(isLikelyEnglish('that was a damn good joke'), true);
});

test('does not require formal grammar or spelling', () => {
  assert.equal(isLikelyEnglish('u coming rn or nah'), true);
  assert.equal(isLikelyEnglish('im gonna lyk when im there'), true);
});
