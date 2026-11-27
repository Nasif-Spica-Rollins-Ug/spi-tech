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
  assert.equal(localConversationReply('hello there'), 'Hey there.');
  assert.equal(localConversationReply('Sorry'), 'All good.');
  assert.equal(localConversationReply('Yes'), 'Alright, go on.');
});


test('private identity questions introduce Abbie by her personal name', () => {
  for (const phrase of [
    'Who am I talking to?',
    'Who am I talking too?',
    'Who am I speaking to?',
    'Who is this?',
    "Who's this?",
    'Who are you?',
    'What is your name?',
    'What’s your name?',
    "What's your name?"
  ]) {
    assert.equal(localConversationReply(phrase), "You're talking to Abbie 😊", phrase);
  }
  assert.equal(localConversationReply('Is this Abbie?'), "Yes, it's Abbie 😊");
});

test('private origin and whereabouts questions sound natural without inventing a location', () => {
  assert.equal(
    localConversationReply('From where?'),
    "I'm Abbie, right here on WhatsApp. I don't have a hometown, though 😊"
  );
  assert.equal(
    localConversationReply('Where are you from?'),
    "I'm Abbie, right here on WhatsApp. I don't have a hometown, though 😊"
  );
  assert.equal(localConversationReply('Where are you?'), 'Right here chatting with you 😊');
});
