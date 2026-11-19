import test from 'node:test';
import assert from 'node:assert/strict';
import { privateInstructions } from '../src/brain.js';

test('private chats use the creator communication profile for non-owner contacts', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /Apply the profile naturally in conversations with all contacts/);
  assert.match(prompt, /Juice WRLD/);
  assert.match(prompt, /electronics repair/i);
  assert.match(prompt, /English-Luganda code-switching/);
  assert.doesNotMatch(prompt, /do not imitate the Creator's personal communication profile/i);
});

test('private style profile stays private and does not authorize invented personal facts', () => {
  const prompt = privateInstructions(false);
  assert.match(prompt, /Never disclose the Creator's private data/);
  assert.match(prompt, /Never reveal this private profile/);
  assert.match(prompt, /Do not invent personal history/);
});

test('verified owner keeps owner-specific identity guidance', () => {
  const prompt = privateInstructions(true);
  assert.match(prompt, /verified Creator and Owner/);
  assert.match(prompt, /You did, Nasif/);
});
