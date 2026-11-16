import test from 'node:test';
import assert from 'node:assert/strict';
import { bluntComeback, localConversationReply } from '../src/local-engine.js';

test('recognises common insult variants without Gemini', () => {
  for (const phrase of ['Fuck you', 'Fuck u', 'Go to hell', 'Mother fucker', 'motherfucker', 'MOTHER-FUCKER', 'stfu', 'asshole']) {
    assert.ok(bluntComeback(phrase), phrase);
  }
});

test('normalises spacing and punctuation in profanity', () => {
  assert.ok(bluntComeback('m o t h e r   f u c k e r'));
  assert.ok(bluntComeback('FUCK!!! U'));
});

test('does not trigger on harmless substrings', () => {
  assert.equal(bluntComeback('This is a classic afternoon'), null);
});

test('local conversation replies work without an AI key', () => {
  assert.equal(localConversationReply('hello there'), 'How are you?');
  assert.equal(localConversationReply('Sorry'), 'All good.');
  assert.equal(localConversationReply('Yes'), 'Alright, go on.');
});
