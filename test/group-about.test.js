import test from 'node:test';
import assert from 'node:assert/strict';
import { GROUP_ABOUT_ANSWER, isGroupAboutQuestion } from '../src/group-about.js';

test('recognises direct questions about Spi_tech purpose in a group', () => {
  for (const question of [
    "Spi_tech, what's your use in our group?",
    'What do you do in this group?',
    'Why are you here?',
    'How can you help us?'
  ]) assert.equal(isGroupAboutQuestion(question), true, question);
});

test('does not mistake ordinary group conversation for an about question', () => {
  for (const message of ['Good morning everyone', 'What time is the meeting?', 'You are useful']) {
    assert.equal(isGroupAboutQuestion(message), false, message);
  }
});

test('explains that Spi_tech supports rather than replaces people', () => {
  assert.match(GROUP_ABOUT_ANSWER, /not replace its people or admins/i);
  assert.match(GROUP_ABOUT_ANSWER, /quiet time/i);
});
